#!/usr/bin/env bash
# Checks the monitoring configuration in deploy/observability, each file with its own tool, in
# the version compose.yaml runs:
#   1. Prometheus: the configuration and alert rules (promtool check config), and the rules'
#      unit tests (promtool test rules, prometheus/tests);
#   2. Alertmanager (amtool check-config), Loki (-verify-config), Alloy (validate, and its
#      canonical format) and Jaeger (validate);
#   3. the Grafana dashboards: valid JSON, data sources that exist, and every Prometheus query
#      a valid PromQL expression (checked as recording rules by promtool).
# Fails on the first error.
# Usage: ci/scripts/check-observability.sh
source "$(dirname "$0")/tools.sh"

obs="$REPO_ROOT/deploy/observability"
out="$CI_OUT/observability"
rm -rf "$out"
mkdir -p "$out"

# image_of NAME: the image for NAME in compose.yaml; fails if it is not there.
image_of() {
  local image
  image="$(compose_image "$1")"
  [[ -n "$image" ]] || { echo "No image for $1 in compose.yaml" >&2; exit 1; }
  printf '%s' "$image"
}
prometheus="$(image_of prom/prometheus)"
alertmanager="$(image_of prom/alertmanager)"
loki="$(image_of grafana/loki)"
alloy="$(image_of grafana/alloy)"
jaeger="$(image_of jaegertracing/jaeger)"

# with FOLDER:MOUNT IMAGE ENTRYPOINT ARGS...: runs a tool with one folder mounted read-only.
with() {
  local mount="$1" image="$2" entrypoint="$3"
  shift 3
  docker run --rm -v "$(host_path "${mount%%:*}"):${mount#*:}:ro" --entrypoint "$entrypoint" "$image" "$@"
}

step "Prometheus: configuration and alert rules"
with "$obs/prometheus:/etc/prometheus" "$prometheus" /bin/promtool check config /etc/prometheus/prometheus.yml

step "Prometheus: alert rule tests"
with "$obs/prometheus:/etc/prometheus" "$prometheus" /bin/promtool test rules /etc/prometheus/tests/alerts-test.yml

step "Alertmanager"
with "$obs/alertmanager:/etc/alertmanager" "$alertmanager" /bin/amtool check-config /etc/alertmanager/alertmanager.yml

step "Loki"
with "$obs/loki:/etc/loki" "$loki" /usr/bin/loki -config.file=/etc/loki/loki.yml -verify-config
echo "valid"

step "Alloy"
with "$obs/alloy:/etc/alloy" "$alloy" /bin/alloy validate /etc/alloy/config.alloy
with "$obs/alloy:/etc/alloy" "$alloy" /bin/alloy fmt /etc/alloy/config.alloy > "$out/config.alloy"
if ! diff -u "$obs/alloy/config.alloy" "$out/config.alloy"; then
  echo "config.alloy is not in Alloy's format; replace it with $out/config.alloy" >&2
  exit 1
fi
echo "valid, formatted"

step "Jaeger"
with "$obs/jaeger:/etc/jaeger" "$jaeger" /cmd/jaeger/jaeger-linux validate --config=file:/etc/jaeger/config.yml
echo "valid"

step "Grafana dashboards"
# The data sources the dashboards may use: the UIDs provisioned in datasources.yml.
known="$(awk '$1 == "uid:" { print $2 }' "$obs/grafana/provisioning/datasources/datasources.yml" | sort -u | tr '\n' ' ')"
for dashboard in "$obs"/grafana/dashboards/*.json; do
  name="$(basename "$dashboard" .json)"
  # Fails here if the file is not valid JSON.
  used="$(with "$obs/grafana/dashboards:/d" "$JQ_IMAGE" /jq -r \
    '[.. | objects | .datasource? | objects | .uid] | unique | .[]' "/d/$name.json" | tr -d '\r')"
  for uid in $used; do
    [[ " $known" == *" $uid "* ]] || { echo "$name.json uses data source '$uid', which is not provisioned" >&2; exit 1; }
  done
  # Each Prometheus query becomes a recording rule, with Grafana's variables filled in.
  {
    echo "groups:"
    echo "  - name: $name"
    echo "    rules:"
    with "$obs/grafana/dashboards:/d" "$JQ_IMAGE" /jq -r '
      [.panels[] | (.targets // [])[] | select(.datasource.type == "prometheus") | .expr]
      | to_entries[]
      | "      - record: dashboard:query_\(.key)\n        expr: \(.value
          | gsub("[$]service"; ".+") | gsub("[$]__rate_interval"; "1m")
          | gsub("[$]__interval"; "1m") | gsub("[$]__range"; "1h") | tojson)"' "/d/$name.json" | tr -d '\r'
  } > "$out/$name-queries.yml"
  queries="$(grep -c 'record:' "$out/$name-queries.yml" || true)"
  with "$out:/q" "$prometheus" /bin/promtool check rules "/q/$name-queries.yml" > /dev/null
  echo "$name.json: valid, data sources: $(echo $used), $queries Prometheus queries parse"
done
