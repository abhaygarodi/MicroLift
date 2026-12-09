#!/usr/bin/env bash
# Runs the k6 load test (tests/load/load.js) against the local stack, then checks that
# nothing was left behind: no event waiting in the outbox, no message waiting in a queue,
# no new message in a dead-letter queue. Exits non-zero if a k6 threshold or a check fails.
#
# Needs the stack running with the stand-in payment provider:
#   PAYMENT_GATEWAY=fake docker compose up -d --wait donation-service
#
# The gateway counts visitors by address, and every virtual user here shares one address,
# so the run raises the gateway's limits and puts them back afterwards. The limits
# themselves are tested elsewhere (GatewaySecurityIT, the smoke test).
#
# Restarting the gateway leaves it cold: a Java service compiles its code while it serves.
# The k6 script therefore warms the stack up first (WARMUP at WARMUP_RATE) and measures after.
#
# Settings (environment): WARMUP (1m), WARMUP_RATE (30 requests/s), DURATION (2m),
# BROWSE_RATE (100 page views/s), DONATE_RATE (5 donations/s), DONORS (20).
# shellcheck source=SCRIPTDIR/tools.sh
source "$(dirname "$0")/tools.sh"
cd "$REPO_ROOT" || exit 1

COMPOSE_NETWORK="${COMPOSE_NETWORK:-microlift_default}"

sql() {
  # The password stays inside the container; it is never printed.
  docker compose exec -T mysql sh -c 'mysql -uroot -p"$MYSQL_ROOT_PASSWORD" -N -B -e "$0" 2>/dev/null' "$1"
}

# Queue name and message count, one per line.
queues() {
  docker compose exec -T rabbitmq rabbitmqctl -q list_queues name messages | tr -d '\r'
}

dead_letters() {
  queues | awk '$1 ~ /\.dlq$/ { total += $2 } END { print total + 0 }'
}

if [ "$(docker compose exec -T donation-service printenv PAYMENT_GATEWAY | tr -d '\r')" != "fake" ]; then
  echo "The donation service is not using the stand-in payment provider. Start it with:" >&2
  echo "  PAYMENT_GATEWAY=fake docker compose up -d --wait donation-service" >&2
  exit 2
fi

# shellcheck disable=SC2329 # called by the EXIT trap below
restore_gateway() {
  echo "Putting the gateway's rate limits back"
  docker compose up -d --no-deps --wait api-gateway >/dev/null 2>&1
}
trap restore_gateway EXIT
echo "Raising the gateway's rate limits for the run"
RATE_LIMIT_PER_SECOND=100000 RATE_LIMIT_BURST=100000 RATE_LIMIT_LOGIN_PER_SECOND=1000 RATE_LIMIT_LOGIN_BURST=1000 \
  docker compose up -d --no-deps --wait api-gateway >/dev/null 2>&1

dead_before="$(dead_letters)"

status=0
docker run --rm --network "$COMPOSE_NETWORK" \
  -v "$(host_path "$REPO_ROOT/tests/load"):/scripts:ro" \
  -e BASE_URL="${BASE_URL:-http://api-gateway:8080}" \
  -e WARMUP="${WARMUP:-1m}" -e WARMUP_RATE="${WARMUP_RATE:-30}" \
  -e DURATION="${DURATION:-2m}" -e BROWSE_RATE="${BROWSE_RATE:-100}" -e DONATE_RATE="${DONATE_RATE:-5}" \
  -e DONORS="${DONORS:-20}" -e RUN_ID="$(date +%s)" \
  "$K6_IMAGE" run --quiet /scripts/load.js || status=$?

echo
echo "After the run:"
pending=""
for _ in $(seq 1 60); do
  pending="$(sql "SELECT COUNT(*) FROM microlift_donation.outbox_events WHERE published_at IS NULL" | tr -d '\r')"
  waiting="$(queues | awk '$1 !~ /\.dlq$/ { total += $2 } END { print total + 0 }')"
  [ "$pending" = "0" ] && [ "$waiting" = "0" ] && break
  sleep 1
done
dead_after="$(dead_letters)"

report() { printf '  %-44s %s\n' "$1" "$2"; }
report "events waiting in the outbox" "$pending"
report "messages waiting in queues" "$waiting"
report "messages added to dead-letter queues" "$((dead_after - dead_before))"
if [ "$pending" != "0" ] || [ "$waiting" != "0" ] || [ "$dead_after" != "$dead_before" ]; then
  echo "FAIL: the run left work behind" >&2
  status=1
fi
[ "$status" = "0" ] && echo "PASS" || echo "FAIL (exit $status)"
exit "$status"
