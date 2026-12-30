package com.delivery.driver;

import java.time.Instant;
import java.util.UUID;

public record Driver(
        UUID id,
        String name,
        String phone,
        VehicleType vehicleType,
        boolean online,
        UUID currentOrderId,
        Instant createdAt,
        Instant updatedAt) {

    public enum VehicleType {
        BICYCLE,
        SCOOTER,
        CAR,
        VAN
    }

    public enum Availability {
        OFFLINE,
        AVAILABLE,
        BUSY
    }

    /** A driver who goes offline during a delivery stays busy until that delivery is finished. */
    public Availability availability() {
        if (currentOrderId != null) {
            return Availability.BUSY;
        }
        return online ? Availability.AVAILABLE : Availability.OFFLINE;
    }
}
