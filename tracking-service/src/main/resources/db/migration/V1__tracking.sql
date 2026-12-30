CREATE TABLE deliveries (
    order_id    UUID PRIMARY KEY,
    status      TEXT NOT NULL,
    pickup_lat  DOUBLE PRECISION,
    pickup_lng  DOUBLE PRECISION,
    dropoff_lat DOUBLE PRECISION,
    dropoff_lng DOUBLE PRECISION,
    driver_id   UUID,
    driver_name TEXT,

    CONSTRAINT deliveries_status_valid CHECK (status IN
        ('CREATED', 'ASSIGNED', 'PICKED_UP', 'DELIVERED', 'CANCELLED', 'UNASSIGNED'))
);

CREATE INDEX deliveries_active_by_driver ON deliveries (driver_id) WHERE status IN ('ASSIGNED', 'PICKED_UP');

CREATE TABLE timeline_entries (
    event_id    UUID PRIMARY KEY,
    order_id    UUID        NOT NULL REFERENCES deliveries (order_id),
    event_type  TEXT        NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX timeline_entries_by_order ON timeline_entries (order_id, occurred_at);
