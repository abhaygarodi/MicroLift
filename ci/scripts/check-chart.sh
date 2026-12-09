#!/usr/bin/env bash
# Checks the Helm chart with each service's values and the Dockerfiles:
#   1. helm lint --strict, which also checks the values against values.schema.json;
#   2. the rendered objects against the Kubernetes API schema (kubeconform, strict);
#   3. Trivy's misconfiguration checks on the rendered objects and on both Dockerfiles.
# Fails on any lint or schema error and on any HIGH or CRITICAL misconfiguration.
# The rendered objects are kept in build/ci/chart for review.
# Usage: ci/scripts/check-chart.sh
source "$(dirname "$0")/tools.sh"

chart=deploy/helm/microlift-service
rendered="$CI_OUT/chart"
rm -rf "$rendered"
mkdir -p "$rendered"

for service in $(services); do
  values=(-f "deploy/helm/services/$service.yaml" -f deploy/helm/check-values.yaml)
  # The two services behind the load balancer also have an Ingress and autoscaling.
  case "$service" in
    api-gateway | web) values+=(-f deploy/helm/check-values-public.yaml) ;;
  esac
  step "helm lint: $service"
  run_tool "$HELM_IMAGE" lint --strict "$chart" "${values[@]}"
  run_tool "$HELM_IMAGE" template "$service" "$chart" --namespace microlift "${values[@]}" \
    > "$rendered/$service.yaml"
done

step "Kubernetes $KUBERNETES_VERSION schema (kubeconform)"
run_tool "$KUBECONFORM_IMAGE" -strict -summary -kubernetes-version "$KUBERNETES_VERSION" build/ci/chart

step "Trivy misconfiguration checks: rendered objects"
trivy config --quiet --exit-code 1 --severity HIGH,CRITICAL /out/chart

step "Trivy misconfiguration checks: Dockerfiles"
# Copied out first: walking the whole repository (node_modules included) is slow, and these
# are the only Dockerfiles.
rm -rf "$CI_OUT/dockerfiles"
for dockerfile in backend/Dockerfile web/Dockerfile; do
  mkdir -p "$CI_OUT/dockerfiles/$(dirname "$dockerfile")"
  cp "$REPO_ROOT/$dockerfile" "$CI_OUT/dockerfiles/$dockerfile"
done
trivy config --quiet --exit-code 1 --severity HIGH,CRITICAL /out/dockerfiles

step "Chart checks passed"
