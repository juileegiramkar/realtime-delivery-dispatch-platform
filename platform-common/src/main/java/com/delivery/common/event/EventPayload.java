package com.delivery.common.event;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

import java.util.UUID;

/**
 * Every event that crosses a service boundary. The constraints are checked when an event is written and again when
 * it is read, so a malformed event is stopped before it reaches business logic.
 */
public sealed interface EventPayload {

    /** The Kafka message key. Events with the same key keep their order. */
    UUID aggregateId();

    // ---- orders.events ----

    record OrderCreated(
            @NotNull UUID orderId,
            @NotBlank String customerId,
            @NotNull @Valid GeoPoint pickup,
            @NotNull @Valid GeoPoint dropoff) implements EventPayload {
        @Override
        public UUID aggregateId() {
            return orderId;
        }
    }

    record OrderCancelled(@NotNull UUID orderId, @NotBlank String reason) implements EventPayload {
        @Override
        public UUID aggregateId() {
            return orderId;
        }
    }

    // ---- drivers.events ----

    record DriverWentOnline(
            @NotNull UUID driverId,
            @NotBlank String name,
            @NotNull @Valid GeoPoint location) implements EventPayload {
        @Override
        public UUID aggregateId() {
            return driverId;
        }
    }

    record DriverWentOffline(@NotNull UUID driverId) implements EventPayload {
        @Override
        public UUID aggregateId() {
            return driverId;
        }
    }

    record DriverLocationUpdated(@NotNull UUID driverId, @NotNull @Valid GeoPoint location) implements EventPayload {
        @Override
        public UUID aggregateId() {
            return driverId;
        }
    }

    // ---- deliveries.events ----

    record DriverAssigned(
            @NotNull UUID orderId,
            @NotNull UUID driverId,
            @NotBlank String driverName,
            @NotNull @Valid GeoPoint driverLocation,
            @NotNull @PositiveOrZero Double distanceMeters) implements EventPayload {
        @Override
        public UUID aggregateId() {
            return orderId;
        }
    }

    /** The order was cancelled after a driver had been assigned, so the driver is free again. */
    record DriverReleased(@NotNull UUID orderId, @NotNull UUID driverId) implements EventPayload {
        @Override
        public UUID aggregateId() {
            return orderId;
        }
    }

    record DeliveryPickedUp(@NotNull UUID orderId, @NotNull UUID driverId) implements EventPayload {
        @Override
        public UUID aggregateId() {
            return orderId;
        }
    }

    record DeliveryCompleted(@NotNull UUID orderId, @NotNull UUID driverId) implements EventPayload {
        @Override
        public UUID aggregateId() {
            return orderId;
        }
    }

    /** No driver was found before the dispatch deadline. */
    record DispatchFailed(@NotNull UUID orderId, @NotBlank String reason) implements EventPayload {
        @Override
        public UUID aggregateId() {
            return orderId;
        }
    }

    /** The cancellation arrived after the driver had already picked the order up, so the delivery goes on. */
    record CancellationRejected(@NotNull UUID orderId, @NotNull DeliveryStage stage) implements EventPayload {
        @Override
        public UUID aggregateId() {
            return orderId;
        }
    }

    enum DeliveryStage {
        PICKED_UP,
        DELIVERED
    }
}
