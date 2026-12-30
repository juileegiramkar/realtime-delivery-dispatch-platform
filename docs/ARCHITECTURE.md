# Architecture

## Services and events

Every service owns its data and publishes what happened to it. No service calls another one over HTTP, so a service that is down delays the others but never breaks them.

| Topic | Key | Published by | Events |
|---|---|---|---|
| `orders.events` | order id | order-service | `ORDER_CREATED`, `ORDER_CANCELLED` |
| `drivers.events` | driver id | driver-service | `DRIVER_WENT_ONLINE`, `DRIVER_WENT_OFFLINE`, `DRIVER_LOCATION_UPDATED` |
| `deliveries.events` | order id | dispatch-service | `DRIVER_ASSIGNED`, `DRIVER_RELEASED`, `DELIVERY_PICKED_UP`, `DELIVERY_COMPLETED`, `DISPATCH_FAILED`, `CANCELLATION_REJECTED` |

The key decides the partition, and Kafka keeps the order within a partition. So all events of one order in one topic arrive in the order they happened.

An event looks like this:

```json
{
  "eventId": "5b1f0c0e-3a52-4c0b-a2a3-0d2d5b0f7d11",
  "eventType": "DRIVER_ASSIGNED",
  "schemaVersion": 1,
  "occurredAt": "2026-01-15T10:15:30.123456Z",
  "payload": { "orderId": "…", "driverId": "…", "driverName": "Asha", "driverLocation": { "lat": 37.79, "lng": -122.39 }, "distanceMeters": 412.7 }
}
```

`EventCodec` checks every event when it is written and again when it is read. Unknown fields are ignored, so a producer can add fields without breaking older consumers.

## One order, step by step

```mermaid
sequenceDiagram
    participant C as Customer
    participant O as order-service
    participant K as Kafka
    participant D as dispatch-service
    participant R as Redis
    participant T as tracking-service

    C->>O: POST /api/orders
    O->>O: save order + event in one transaction
    O-->>C: 201 Created
    O->>K: ORDER_CREATED
    K->>D: ORDER_CREATED
    D->>R: nearest free drivers?
    D->>R: claim the nearest (Lua script)
    D->>D: save assignment + event in one transaction
    D->>K: DRIVER_ASSIGNED
    K->>O: status ASSIGNED
    K->>T: status ASSIGNED
    T-->>C: live stream: driver, position, arrival time
```

## Decisions

### Transactional outbox

**Problem.** A service must save an order and publish an event. If it does one after the other and crashes in between, the order exists but nobody hears about it, or the other way round.

**Solution.** The event is written to an `outbox_events` table in the same database transaction as the order. A background thread, `OutboxRelay`, sends it to Kafka and marks it as published once Kafka has confirmed it. A commit wakes the thread, so an event normally leaves within milliseconds and does not wait for the next poll.

**Cost.** If the process stops after Kafka confirmed but before the row is marked, the event is sent again. Delivery is *at least once*, so consumers must be able to handle duplicates.

Only one replica publishes at a time, using a PostgreSQL advisory lock. Several at once could send `ORDER_CANCELLED` before `ORDER_CREATED`.

The relay is the one part whose failure nobody would notice, because the API would go on accepting orders. `/actuator/health` therefore reports `DOWN` if the thread is gone or an event has waited for more than a minute.

### Idempotent consumers

Each service stores the ids of handled events in `processed_events`, in the same transaction as the changes the event causes. If the transaction fails, the id is not stored and the retry starts from a clean state. If the event comes again, the insert finds the id and the event is skipped.

Driver positions are the exception. A position says where a driver was at a given time, so each update carries its time and an older one never replaces a newer one. Applying it twice does nothing, and this saves an extra write for the most frequent event.

### Retries and dead letters

When a listener throws, Spring Kafka retries the record up to four times, starting at 200 ms and tripling the pause. After that the record goes to a dead-letter topic such as `deliveries.events.order-service.dlt`, together with the exception, and the partition moves on. An event that breaks the contract goes there at once, since a retry cannot repair it.

To look at the dead letters of one service:

```bash
docker compose exec kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server kafka:9092 \
  --topic deliveries.events.order-service.dlt --from-beginning --property print.headers=true
```

The metric `platform_events_dead_lettered_total` counts them, so an alert can watch it.

"No driver is free" is not an error and does not use this mechanism. Blocking a partition for minutes would hold up every other order in it. Waiting orders are kept in the database with the time of their next attempt.

### Giving each driver only one order

Several orders, on several threads and replicas, look for drivers at the same time. Two layers keep a driver from getting two orders:

1. **Redis** holds the free drivers in a geo index. `claim_driver.lua` removes a driver from it and records who claimed them. Redis runs a script as one step, so exactly one order succeeds, and the others move on to the next nearest driver.
2. **PostgreSQL** has a unique index on the driver of every active dispatch. It has the final word, even if Redis has lost its data or is out of date.

Redis is fast and settles nearly every race. PostgreSQL makes it correct.

If dispatch-service stops between the two steps, the driver is in neither place. `DriverRoster.reconcile` compares Redis with the database every 30 seconds and repairs the difference. The same job rebuilds everything after Redis was emptied.

### Events that arrive in the wrong order

Kafka orders events within a partition, but not between topics. Tracking-service can see `DRIVER_ASSIGNED` before `ORDER_CREATED`. So a status only ever moves forward, and any event may be the first one for an order. `TrackingStatusTest` tries every possible way to interleave the topics and expects the same result each time.

The hard case is a customer who cancels while the driver picks the order up. Order-service does not know about the pickup yet and accepts the cancellation. Dispatch-service knows both and decides: the pickup wins, and it publishes `CANCELLATION_REJECTED`, which returns the order to `PICKED_UP`.

### Positions do not go through the outbox

Drivers report their position every few seconds. That call writes to Redis and Kafka and not to driver-service's database. If one position is lost, the next one replaces it, so the guarantee of the outbox would cost more than it is worth.

### Live tracking across replicas

A customer's stream is open on one replica of tracking-service, while the event may be read by another. Each change is announced through Redis pub/sub, and the replica that holds the stream sends the update.

### No virtual threads on Java 21

`spring.threads.virtual.enabled` is off on purpose. In Java 21, a virtual thread that blocks inside `synchronized` code keeps the operating system thread it runs on, and the Kafka client does that while it reconnects. With virtual threads on and 4 CPU cores, dispatch-service with its six consumers froze completely, HTTP included, in 2 of 7 Kafka restarts. With them off, no service froze in 14 restarts. Java 24 removed this limitation, so the setting is worth another look after an upgrade.

## Settings worth knowing

| Setting | Default | Why |
|---|---|---|
| `session.timeout.ms` | 10 s | After a crash, Kafka waits this long before it hands the partitions to another instance. Its own default of 45 s would stop dispatch for too long. |
| `dispatch.search-radius-km` | 10 | How far away a driver may be |
| `dispatch.give-up-after` | 10 min | How long an order waits for a driver |
| `dispatch.driver-stale-after` | 10 min | A driver whose app stopped reporting gets no new orders |

## Metrics

Every service has Prometheus metrics at `/actuator/prometheus`. The most useful ones:

| Metric | Meaning |
|---|---|
| `dispatch_assignment_latency_seconds` | Time from the order to the assignment |
| `dispatch_orders_waiting` | Orders without a driver |
| `dispatch_claims_lost_total` | Drivers that another order took first |
| `platform_events_dead_lettered_total` | Events that could not be processed |
