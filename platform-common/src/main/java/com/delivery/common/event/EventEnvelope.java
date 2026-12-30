package com.delivery.common.event;

import java.time.Instant;
import java.util.UUID;

/**
 * What goes on the wire. The event id stays the same when a message is sent again, which is how consumers recognise
 * a duplicate.
 */
public record EventEnvelope(
        UUID eventId,
        EventType eventType,
        int schemaVersion,
        Instant occurredAt,
        EventPayload payload) {

    public static final int CURRENT_SCHEMA_VERSION = 1;

    public static EventEnvelope of(EventPayload payload, Instant occurredAt) {
        return new EventEnvelope(
                UUID.randomUUID(), EventType.of(payload), CURRENT_SCHEMA_VERSION, occurredAt, payload);
    }
}
