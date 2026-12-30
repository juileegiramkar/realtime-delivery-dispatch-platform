CREATE TABLE drivers (
    id               UUID PRIMARY KEY,
    name             TEXT        NOT NULL,
    phone            TEXT        NOT NULL UNIQUE,
    vehicle_type     TEXT        NOT NULL,
    online           BOOLEAN     NOT NULL DEFAULT FALSE,
    current_order_id UUID,
    created_at       TIMESTAMPTZ NOT NULL,
    updated_at       TIMESTAMPTZ NOT NULL,

    CONSTRAINT drivers_vehicle_valid CHECK (vehicle_type IN ('BICYCLE', 'SCOOTER', 'CAR', 'VAN'))
);

CREATE INDEX drivers_online ON drivers (online) WHERE online;
