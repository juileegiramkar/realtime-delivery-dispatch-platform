package com.delivery.common.event;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Turns events into JSON and back, and refuses anything that breaks the contract in either direction. */
public class EventCodec {

    private final JsonMapper mapper;
    private final Validator validator;

    public EventCodec(JsonMapper mapper, Validator validator) {
        this.mapper = mapper;
        this.validator = validator;
    }

    public String encode(EventEnvelope event) {
        validate(event.payload());
        return mapper.writeValueAsString(event);
    }

    public EventEnvelope decode(String json) {
        JsonNode root = parse(json);
        UUID eventId = readEventId(root);
        EventType type = readType(root);
        int schemaVersion = readSchemaVersion(root);
        Instant occurredAt = readOccurredAt(root);
        EventPayload payload = readPayload(root, type);
        validate(payload);
        return new EventEnvelope(eventId, type, schemaVersion, occurredAt, payload);
    }

    private JsonNode parse(String json) {
        if (json == null || json.isBlank()) {
            throw new InvalidEventException("Event is empty");
        }
        try {
            JsonNode root = mapper.readTree(json);
            if (!root.isObject()) {
                throw new InvalidEventException("Event is not a JSON object");
            }
            return root;
        } catch (JacksonException e) {
            throw new InvalidEventException("Event is not valid JSON", e);
        }
    }

    private UUID readEventId(JsonNode root) {
        String value = readText(root, "eventId");
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            throw new InvalidEventException("eventId is not a UUID: " + value, e);
        }
    }

    private EventType readType(JsonNode root) {
        String value = readText(root, "eventType");
        try {
            return EventType.valueOf(value);
        } catch (IllegalArgumentException e) {
            throw new InvalidEventException("Unknown eventType: " + value, e);
        }
    }

    private int readSchemaVersion(JsonNode root) {
        JsonNode node = root.path("schemaVersion");
        if (!node.isInt() || node.intValue() != EventEnvelope.CURRENT_SCHEMA_VERSION) {
            throw new InvalidEventException("Unsupported schemaVersion: " + node);
        }
        return node.intValue();
    }

    private Instant readOccurredAt(JsonNode root) {
        String value = readText(root, "occurredAt");
        try {
            return Instant.parse(value);
        } catch (DateTimeParseException e) {
            throw new InvalidEventException("occurredAt is not an ISO-8601 instant: " + value, e);
        }
    }

    private EventPayload readPayload(JsonNode root, EventType type) {
        JsonNode node = root.path("payload");
        if (!node.isObject()) {
            throw new InvalidEventException("payload is missing");
        }
        try {
            return mapper.treeToValue(node, type.payloadClass());
        } catch (JacksonException e) {
            throw new InvalidEventException("payload does not match " + type, e);
        }
    }

    private static String readText(JsonNode root, String field) {
        JsonNode node = root.path(field);
        if (!node.isString()) {
            throw new InvalidEventException(field + " is missing");
        }
        return node.stringValue();
    }

    private void validate(EventPayload payload) {
        Set<ConstraintViolation<EventPayload>> violations = validator.validate(payload);
        if (!violations.isEmpty()) {
            String details = violations.stream()
                    .map(v -> v.getPropertyPath() + " " + v.getMessage())
                    .sorted()
                    .collect(Collectors.joining(", "));
            throw new InvalidEventException("Invalid " + EventType.of(payload) + ": " + details);
        }
    }
}
