#!/usr/bin/env bash
# Tries the Helm chart in a throwaway Kubernetes cluster on this machine: k3s in Docker, the
# images built by ci/scripts/build-image.sh with the tag "local", installed as an environment
# would install them, in a namespace that enforces the "restricted" Pod Security Standard.
# The NetworkPolicies are enforced too. MySQL, Redis, RabbitMQ, storage and Mailpit are the
# compose stack's; the services' own compose containers are stopped, and the web app and the
# gateway are forwarded to the same addresses (http://localhost:3000 and :8080), so the live
# checks and the browser tests run against the cluster unchanged. Payments are fake.
#
# Needs: bash, Docker, Python 3, .env (as for compose), and the six images:
#   for s in api-gateway auth-service campaign-service donation-service media-service web; do
#     ci/scripts/build-image.sh $s local; done
# Usage: deploy/helm/local-cluster/up.sh    (again to redeploy; down.sh removes the cluster)
source "$(dirname "$0")/../../../ci/scripts/tools.sh"

K3S_IMAGE="rancher/k3s:v1.35.11-k3s1@sha256:3bbeca94f0c61095d6426f42985d54f0d287bdacb24234041df12533a2ce133e"
cluster=microlift-k3s
here="$REPO_ROOT/deploy/helm/local-cluster"
state="$REPO_ROOT/build/local-cluster"
backing=(mysql redis rabbitmq storage mailpit)
mkdir -p "$state"
in_cluster() { docker exec -i "$cluster" "$@"; }

step "compose: backing services only"
(cd "$REPO_ROOT" && docker compose stop web api-gateway auth-service campaign-service donation-service media-service \
  && docker compose up -d --wait "${backing[@]}")

if ! docker container inspect "$cluster" >/dev/null 2>&1; then
  step "k3s: start the cluster"
  network="$(docker inspect microlift-mysql-1 --format '{{range $name, $_ := .NetworkSettings.Networks}}{{$name}}{{end}}')"
  docker run -d --name "$cluster" --privileged --tmpfs /run --tmpfs /var/run --network "$network" \
    -p 127.0.0.1:6443:6443 -p 127.0.0.1:3000:3000 -p 127.0.0.1:8080:8080 \
    "$K3S_IMAGE" server --disable traefik --disable servicelb --disable metrics-server \
    --tls-san 127.0.0.1 --write-kubeconfig-mode 644 >/dev/null
fi
until in_cluster kubectl get nodes 2>/dev/null | grep -q ' Ready'; do sleep 2; done
in_cluster cat /etc/rancher/k3s/k3s.yaml > "$state/kubeconfig"

step "k3s: load the images"
for service in $(services); do
  docker save "microlift/$service:local" | in_cluster ctr -n k8s.io images import - >/dev/null
  echo "microlift/$service:local"
done

step "k3s: namespace, the compose services by name, and the Secrets from .env"
{
  cat "$here/cluster.yaml"
  for pair in mysql:3306 redis:6379 rabbitmq:5672 storage:9000 mailpit:1025; do
    name="${pair%%:*}"
    port="${pair##*:}"
    address="$(docker inspect "microlift-$name-1" \
      --format '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}')"
    printf -- '---\napiVersion: v1\nkind: Service\nmetadata: {name: %s, namespace: microlift}\n' "$name"
    printf 'spec:\n  ports: [{name: tcp, port: %s, protocol: TCP}]\n' "$port"
    printf -- '---\napiVersion: discovery.k8s.io/v1\nkind: EndpointSlice\n'
    printf 'metadata: {name: %s-compose, namespace: microlift, labels: {kubernetes.io/service-name: %s}}\n' "$name" "$name"
    printf 'addressType: IPv4\nports: [{name: tcp, port: %s, protocol: TCP}]\n' "$port"
    printf 'endpoints: [{addresses: ["%s"]}]\n' "$address"
  done
} | in_cluster kubectl apply -f - >/dev/null
# The values never leave the pipe: Python reads .env, kubectl reads its standard input.
python "$(host_path "$here/secrets-from-env.py")" "$(host_path "$REPO_ROOT/.env")" \
  | in_cluster kubectl apply -f - >/dev/null

step "helm: install every service"
for service in $(services); do
  values=(-f "deploy/helm/services/$service.yaml" -f deploy/helm/local-cluster/values/local.yaml)
  [[ -f "$here/values/$service.yaml" ]] && values+=(-f "deploy/helm/local-cluster/values/$service.yaml")
  docker run --rm --network "container:$cluster" -e KUBECONFIG=/state/kubeconfig \
    -v "$(host_path "$REPO_ROOT"):/src:ro" -v "$(host_path "$state"):/state:ro" -w /src "$HELM_IMAGE" \
    upgrade --install "$service" deploy/helm/microlift-service --namespace microlift \
    "${values[@]}" --set "image.repository=microlift/$service" | grep -E '^(NAME|STATUS|REVISION):' | tr '\n' ' '
  echo
done
for service in $(services); do
  in_cluster kubectl -n microlift rollout status "deployment/$service" --timeout=5m
done

step "forward http://localhost:3000 (web) and :8080 (gateway) to the cluster"
# Earlier forwards are stopped first (by their command line: kubectl is the k3s binary itself).
in_cluster sh -c "ps -o pid,args | grep '[p]ort-forward' | awk '{print \$1}' | xargs -r kill" || true
docker exec -d "$cluster" kubectl -n microlift port-forward --address 0.0.0.0 svc/web 3000:3000
docker exec -d "$cluster" kubectl -n microlift port-forward --address 0.0.0.0 svc/api-gateway 8080:8080
until curl -fsS http://localhost:8080/actuator/health/readiness >/dev/null 2>&1 \
  && curl -fsS http://localhost:3000/healthz >/dev/null 2>&1; do sleep 1; done

in_cluster kubectl -n microlift get pods
cat <<DONE

The cluster runs MicroLift. Next:
  python tests/smoke/live_check.py      # and: cd tests/e2e && npm test
  kubectl --kubeconfig build/local-cluster/kubeconfig -n microlift get pods
A forward stops when the pod behind it is replaced: run up.sh again.
Remove the cluster with deploy/helm/local-cluster/down.sh.
DONE
