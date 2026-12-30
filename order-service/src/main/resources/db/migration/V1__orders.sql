CREATE TABLE orders (
    id                  UUID PRIMARY KEY,
    customer_id         TEXT             NOT NULL,
    package_description TEXT             NOT NULL,
    pickup_address      TEXT             NOT NULL,
    pickup_lat          DOUBLE PRECISION NOT NULL,
    pickup_lng          DOUBLE PRECISION NOT NULL,
    dropoff_address     TEXT             NOT NULL,
    dropoff_lat         DOUBLE PRECISION NOT NULL,
    dropoff_lng         DOUBLE PRECISION NOT NULL,
    status              TEXT             NOT NULL,
    driver_id           UUID,
    idempotency_key     TEXT             NOT NULL,
    created_at          TIMESTAMPTZ      NOT NULL,
    updated_at          TIMESTAMPTZ      NOT NULL,

    CONSTRAINT orders_status_valid CHECK (status IN
        ('CREATED', 'ASSIGNED', 'PICKED_UP', 'DELIVERED', 'CANCELLED', 'UNASSIGNED')),

    -- Two requests with the same key can never create two orders, even when they arrive at the same moment.
    CONSTRAINT orders_idempotency UNIQUE (customer_id, idempotency_key)
);

CREATE INDEX orders_by_customer ON orders (customer_id, created_at DESC);
