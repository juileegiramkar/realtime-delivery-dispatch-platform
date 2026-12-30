#!/usr/bin/env bash
# Breaks parts of the running platform on purpose and checks that no order is lost.
# Usage: docker compose up --build --wait && ./scripts/fault-drill.sh
set -euo pipefail
cd "$(dirname "$0")/.."

ORDERS=http://localhost:8081
DRIVERS=http://localhost:8082
DISPATCH=http://localhost:8083

post() { curl -fsS --max-time 10 -X POST -H 'Content-Type: application/json' "${@:3}" "$1" -d "$2"; }

lat=$(awk -v seed="$RANDOM$RANDOM" 'BEGIN { srand(seed); printf "%.4f", rand() * 100 - 50 }')

online_driver() {
  local id
  id=$(post "$DRIVERS/api/drivers" \
    "{\"name\":\"Drill\",\"phone\":\"$(date +%s)$((RANDOM % 90000 + 10000))\",\"vehicleType\":\"CAR\"}" | jq -r .id)
  post "$DRIVERS/api/drivers/$id/online" "{\"location\":{\"lat\":$lat,\"lng\":20.0}}" > /dev/null
}

place_order() {
  local stop="{\"address\":\"Drill\",\"location\":{\"lat\":$lat,\"lng\":20.0}}"
  post "$ORDERS/api/orders" \
    "{\"customerId\":\"drill\",\"packageDescription\":\"Box\",\"pickup\":$stop,\"dropoff\":$stop}" \
    -H "Idempotency-Key: drill-$(date +%s%N)" | jq -r .id
}

await_assigned() {
  for _ in $(seq 1 120); do
    if [[ $(curl -fsS --max-time 10 "$DISPATCH/api/dispatches/$1" 2>/dev/null | jq -r .status) == ASSIGNED ]]; then
      return
    fi
    sleep 0.5
  done
  echo "FAIL order $1 was not assigned" >&2
  exit 1
}

for _ in 1 2 3; do online_driver; done
sleep 2

echo "1. Kafka is down while an order is placed"
docker compose stop kafka > /dev/null 2>&1
order=$(place_order)
echo "     order-service accepted order $order"
docker compose start kafka > /dev/null 2>&1
await_assigned "$order"
echo "ok   the order was published and assigned after Kafka came back"

echo "2. dispatch-service is killed while an order is placed"
docker compose kill dispatch-service > /dev/null 2>&1
order=$(place_order)
docker compose start dispatch-service > /dev/null 2>&1
await_assigned "$order"
echo "ok   the order was assigned after dispatch-service came back"

echo "3. Redis loses all its data"
docker compose exec -T redis redis-cli FLUSHALL > /dev/null
order=$(place_order)
await_assigned "$order"
echo "ok   the driver pool was rebuilt from PostgreSQL and the order was assigned"
