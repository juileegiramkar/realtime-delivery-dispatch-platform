#!/usr/bin/env bash
# Takes one order through the running platform, from creation to delivery, and checks every service on the way.
# Usage: docker compose up --build --wait && ./scripts/smoke-test.sh
set -euo pipefail

ORDERS=${ORDERS_URL:-http://localhost:8081}
DRIVERS=${DRIVERS_URL:-http://localhost:8082}
DISPATCH=${DISPATCH_URL:-http://localhost:8083}
TRACKING=${TRACKING_URL:-http://localhost:8084}

post() { curl -fsS --max-time 10 -X POST -H 'Content-Type: application/json' "${@:3}" "$1" -d "$2"; }

# wait_for <description> <expected> <url> <jq filter>
wait_for() {
  local actual=""
  for _ in $(seq 1 60); do
    actual=$(curl -fsS --max-time 10 "$3" 2>/dev/null | jq -r "$4") || true
    if [[ "$actual" == "$2" ]]; then
      echo "ok   $1: $actual"
      return
    fi
    sleep 0.5
  done
  echo "FAIL $1: expected $2, got $actual" >&2
  exit 1
}

stream_file=$(mktemp)
trap 'rm -f "$stream_file"; kill "${stream_pid:-}" 2>/dev/null || true' EXIT

# Drivers from earlier runs may still be online, so each run uses its own spot on the map.
lat=$(awk -v seed="$RANDOM$RANDOM" 'BEGIN { srand(seed); printf "%.4f", rand() * 100 - 50 }')
near() { awk -v lat="$lat" -v offset="$1" 'BEGIN { printf "%.4f", lat + offset }'; }

driver=$(post "$DRIVERS/api/drivers" \
  "{\"name\":\"Asha\",\"phone\":\"$(date +%s)$((RANDOM % 900 + 100))\",\"vehicleType\":\"SCOOTER\"}" | jq -r .id)
post "$DRIVERS/api/drivers/$driver/online" "{\"location\":{\"lat\":$(near 0.004),\"lng\":10.0}}" > /dev/null
echo "     driver $driver is online"

order=$(post "$ORDERS/api/orders" "{
  \"customerId\": \"smoke-test\",
  \"packageDescription\": \"Documents\",
  \"pickup\":  {\"address\": \"Pickup\",  \"location\": {\"lat\": $lat, \"lng\": 10.0}},
  \"dropoff\": {\"address\": \"Dropoff\", \"location\": {\"lat\": $(near 0.03), \"lng\": 10.0}}
}" -H "Idempotency-Key: smoke-$(date +%s%N)" | jq -r .id)
echo "     order $order is placed"

wait_for "dispatch"             ASSIGNED  "$DISPATCH/api/dispatches/$order" .status
wait_for "driver of the order"  "$driver" "$DISPATCH/api/dispatches/$order" .driverId
wait_for "order"                ASSIGNED  "$ORDERS/api/orders/$order"       .status
wait_for "driver"               BUSY      "$DRIVERS/api/drivers/$driver"    .driver.availability
wait_for "tracking"             ASSIGNED  "$TRACKING/api/tracking/$order"   .status

curl -fsSN --max-time 120 "$TRACKING/api/tracking/$order/stream" > "$stream_file" &
stream_pid=$!

post "$DISPATCH/api/dispatches/$order/pickup" "{\"driverId\":\"$driver\"}" > /dev/null
wait_for "tracking"             PICKED_UP "$TRACKING/api/tracking/$order"   .status

curl -fsS --max-time 10 -X PUT -H 'Content-Type: application/json' "$DRIVERS/api/drivers/$driver/location" \
  -d "{\"location\":{\"lat\":$(near 0.03),\"lng\":10.0}}"
wait_for "minutes to arrival"   0         "$TRACKING/api/tracking/$order"   .etaMinutes

post "$DISPATCH/api/dispatches/$order/complete" "{\"driverId\":\"$driver\"}" > /dev/null
wait_for "order"                DELIVERED "$ORDERS/api/orders/$order"       .status
wait_for "driver"               AVAILABLE "$DRIVERS/api/drivers/$driver"    .driver.availability
wait_for "tracking"             DELIVERED "$TRACKING/api/tracking/$order"   .status

wait "$stream_pid"
if ! grep -q '"status":"DELIVERED"' "$stream_file"; then
  echo "FAIL live stream: it did not report the delivery" >&2
  exit 1
fi
echo "ok   live stream: $(grep -c '^data:' "$stream_file") updates, closed after the delivery"

post "$DRIVERS/api/drivers/$driver/offline" '' > /dev/null
echo "The delivery went through all four services."
