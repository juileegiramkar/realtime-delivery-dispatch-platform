package com.delivery.order;

import com.delivery.common.event.GeoPoint;

import java.time.Instant;
import java.util.UUID;

public record Order(
        UUID id,
        String customerId,
        String packageDescription,
        Stop pickup,
        Stop dropoff,
        OrderStatus status,
        UUID driverId,
        Instant createdAt,
        Instant updatedAt) {

    public record Stop(String address, GeoPoint location) {
    }

    /** True if both orders were placed with the same details, whatever has happened to them since. */
    boolean hasSameDetailsAs(Order other) {
        return customerId.equals(other.customerId)
                && packageDescription.equals(other.packageDescription)
                && pickup.equals(other.pickup)
                && dropoff.equals(other.dropoff);
    }
}
