package com.delivery.dispatch;

import com.delivery.common.event.GeoPoint;

import java.time.Instant;
import java.util.UUID;

public record Dispatch(
        UUID orderId,
        Status status,
        GeoPoint pickup,
        UUID driverId,
        Double distanceMeters,
        int attempts,
        Instant requestedAt,
        Instant assignedAt,
        Instant pickedUpAt,
        Instant completedAt) {

    public enum Status {
        /** Waiting for a driver. */
        PENDING,
        ASSIGNED,
        PICKED_UP,
        DELIVERED,
        CANCELLED,
        /** No driver was found in time. */
        FAILED
    }
}
