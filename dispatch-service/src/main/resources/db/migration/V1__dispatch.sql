CREATE TABLE dispatches (
    order_id        UUID PRIMARY KEY,
    status          TEXT        NOT NULL,
    pickup_lat      DOUBLE PRECISION,
    pickup_lng      DOUBLE PRECISION,
    driver_id       UUID,
    distance_meters DOUBLE PRECISION,
    attempts        INT         NOT NULL DEFAULT 0,
    requested_at    TIMESTAMPTZ NOT NULL,
    next_attempt_at TIMESTAMPTZ NOT NULL,
    expires_at      TIMESTAMPTZ NOT NULL,
    assigned_at     TIMESTAMPTZ,
    picked_up_at    TIMESTAMPTZ,
    completed_at    TIMESTAMPTZ,

    CONSTRAINT dispatches_status_valid CHECK (status IN
        ('PENDING', 'ASSIGNED', 'PICKED_UP', 'DELIVERED', 'CANCELLED', 'FAILED')),

    -- Only an order that was cancelled before it was ever seen has no pickup point.
    CONSTRAINT dispatches_pickup_known CHECK
        (status = 'CANCELLED' OR (pickup_lat IS NOT NULL AND pickup_lng IS NOT NULL))
);

-- The final guard against giving one driver two orders. It holds even if Redis loses its data.
CREATE UNIQUE INDEX dispatches_one_active_per_driver ON dispatches (driver_id)
    WHERE status IN ('ASSIGNED', 'PICKED_UP');

CREATE INDEX dispatches_pending ON dispatches (next_attempt_at) WHERE status = 'PENDING';

-- What this service knows about drivers, built from drivers.events. The Redis pool can be rebuilt from it.
CREATE TABLE driver_states (
    driver_id         UUID PRIMARY KEY,
    name              TEXT             NOT NULL,
    online            BOOLEAN          NOT NULL,
    lat               DOUBLE PRECISION NOT NULL,
    lng               DOUBLE PRECISION NOT NULL,
    status_changed_at TIMESTAMPTZ      NOT NULL,
    located_at        TIMESTAMPTZ      NOT NULL
);
