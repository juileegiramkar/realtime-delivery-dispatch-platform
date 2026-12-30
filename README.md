# Real-Time Delivery & Dispatch Platform

Four Spring Boot services that take a delivery from order to doorstep: a customer places an order, the nearest free driver gets it, usually within milliseconds, and the customer follows the driver live. The services talk to each other only through Kafka, and they keep working, without losing an order, when one of them, Kafka or Redis fails.

**Java 21 · Spring Boot 4 · Kafka · Redis · PostgreSQL · Docker · Testcontainers · GitHub Actions · Terraform (AWS)**

```mermaid
flowchart LR
    customer([Customer]) --> order[order-service]
    driver([Driver app]) --> drivers[driver-service]
    driver --> dispatch
    customer --> tracking

    order -- orders.events --> kafka{{Kafka}}
    drivers -- drivers.events --> kafka
    kafka --> dispatch[dispatch-service]
    dispatch -- deliveries.events --> kafka
    kafka --> tracking[tracking-service]

    dispatch <--> redis[(Redis<br/>free drivers by position)]
    tracking <--> redis2[(Redis<br/>live positions, pub/sub)]
```

Order-service and driver-service also read `deliveries.events`, to keep their own status up to date. Each service has its own PostgreSQL database.

| Service | Port | What it does |
|---|---|---|
| order-service | 8081 | Creates, lists and cancels orders |
| driver-service | 8082 | Registers drivers, tracks who is online or busy, takes position updates |
| dispatch-service | 8083 | Finds the nearest free driver, retries when there is none, records pickup and delivery |
| tracking-service | 8084 | Status, timeline, driver position and arrival time of a delivery, also as a live stream |

## Run it

You need Docker, and `curl` and `jq` for the scripts.

```bash
docker compose up --build --wait
./scripts/smoke-test.sh
```

The smoke test takes one order through all four services. Every service has an interactive API page at `/swagger-ui.html`, for example <http://localhost:8081/swagger-ui.html>.

To try it by hand, bring a driver online, then place an order next to them:

```bash
DRIVER=$(curl -s localhost:8082/api/drivers -H 'Content-Type: application/json' \
  -d '{"name":"Asha","phone":"4085550100","vehicleType":"SCOOTER"}' | jq -r .id)

curl -s localhost:8082/api/drivers/$DRIVER/online -H 'Content-Type: application/json' \
  -d '{"location":{"lat":37.7955,"lng":-122.3937}}'

ORDER=$(curl -s localhost:8081/api/orders -H 'Content-Type: application/json' -H 'Idempotency-Key: my-first-order' \
  -d '{"customerId":"me","packageDescription":"Documents",
       "pickup":{"address":"1 Market St","location":{"lat":37.7936,"lng":-122.3950}},
       "dropoff":{"address":"500 Castro St","location":{"lat":37.7609,"lng":-122.4350}}}' | jq -r .id)

sleep 1   # tracking-service hears about the order a moment later
curl -N localhost:8084/api/tracking/$ORDER/stream
```

## What happens when something fails

| Failure | What the platform does | Checked by |
|---|---|---|
| A client sends the same order twice | The `Idempotency-Key` returns the first order. A database constraint holds even for simultaneous requests. | `OrderApiIT` |
| Kafka is down | Orders are still accepted. Events wait in an outbox table and are sent when Kafka returns. | `FailureHandlingIT`, `fault-drill.sh` |
| Kafka delivers an event twice | Each service records the ids of the events it has handled, in the same transaction as their effects. | `DeliveryEventsIT`, `DispatchFlowIT`, `TrackingIT` |
| Handling an event fails for a moment | The event is retried up to four times with growing pauses. | `FailureHandlingIT` |
| An event is malformed or keeps failing | It moves to a dead-letter topic, and the events behind it go on. | `DeliveryEventsIT`, `FailureHandlingIT` |
| Many orders want the same driver | A Lua script in Redis lets exactly one of them have the driver. A unique index in PostgreSQL backs it up. | `DispatchResilienceIT`, `load-test.py` |
| No driver is near | The order is tried again with growing pauses, and at once when a driver becomes free. After 10 minutes it is marked `UNASSIGNED`. | `DispatchFlowIT` |
| Redis loses its data | Dispatch-service rebuilds the pool of free drivers from PostgreSQL within 30 seconds. | `DispatchResilienceIT`, `fault-drill.sh` |
| dispatch-service crashes | Its events stay in Kafka and are handled after the restart. | `fault-drill.sh` |
| A cancellation and a pickup happen at the same time | The pickup wins, and the order goes back from `CANCELLED` to `PICKED_UP`. | `DeliveryEventsIT`, `TrackingStatusTest` |

`fault-drill.sh` stops Kafka, kills dispatch-service and empties Redis in the running platform, and checks after each one that a new order still finds a driver:

```bash
./scripts/fault-drill.sh
```

[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) explains the design and the reasons behind it.

## Tests

```bash
./mvnw test      # unit tests, no Docker needed
./mvnw verify    # also the integration tests, against real PostgreSQL, Kafka and Redis containers
```

You need Java 21. There are 56 unit tests and 47 integration tests. GitHub Actions runs all of them on every push, and then starts the whole platform and runs the smoke test and the fault drill.

## Speed

`scripts/load-test.py` places orders at a fixed rate and measures how long each one waits for its driver:

| 1,000 orders at 50 per second, 1,000 drivers | p50 | p95 | p99 |
|---|---|---|---|
| Order created → driver assigned | 10 ms | 17 ms | 27 ms |
| `POST /api/orders` | 3 ms | 7 ms | 11 ms |

All orders got a driver, and no driver got two orders. Everything ran on one machine with 4 CPU cores, including the load generator. These numbers are from a second run: right after a start, while Java is still warming up, the first run is several times slower.

```bash
python3 scripts/load-test.py --drivers 1000 --orders 1000 --rate 50
```

## Deployment to AWS

[infra/aws](infra/aws/README.md) has Terraform for a small, single-server setup (EC2, ECR, IAM, Parameter Store) and a GitHub Actions workflow that deploys to it without stored AWS keys.

## Limits

- **No login.** Anyone who can reach the APIs can use them. A real product would put an API gateway with OAuth in front.
- **One Kafka broker and one database server.** The services can run as several replicas, but the infrastructure in `docker-compose.yml` cannot fail over.
- **Arrival times are rough.** They use straight-line distance and an average speed, without roads or traffic.

## Project layout

```
platform-common/        event contracts, outbox, idempotent consumption, retries and dead letters
platform-test-support/  Testcontainers setup and Kafka helpers for the integration tests
order-service/          driver-service/          dispatch-service/          tracking-service/
scripts/                smoke test, fault drill, load test
infra/aws/              Terraform
```
