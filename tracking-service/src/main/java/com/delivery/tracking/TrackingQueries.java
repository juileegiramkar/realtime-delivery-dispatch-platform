package com.delivery.tracking;

import com.delivery.common.event.GeoPoint;
import com.delivery.common.web.NotFoundException;
import com.delivery.tracking.DeliveryRepository.Delivery;
import com.delivery.tracking.DriverPositions.Position;
import com.delivery.tracking.TrackingView.DriverView;
import org.springframework.stereotype.Service;

import java.util.UUID;

@Service
class TrackingQueries {

    private final DeliveryRepository deliveries;
    private final DriverPositions positions;
    private final EtaEstimator eta;

    TrackingQueries(DeliveryRepository deliveries, DriverPositions positions, EtaEstimator eta) {
        this.deliveries = deliveries;
        this.positions = positions;
        this.eta = eta;
    }

    TrackingView get(UUID orderId) {
        Delivery delivery = deliveries.find(orderId)
                .orElseThrow(() -> new NotFoundException("Order " + orderId + " is not known yet"));
        // A driver is only visible while they work on this order.
        Position position = delivery.status().isActive()
                ? positions.find(delivery.driverId()).orElse(null)
                : null;
        GeoPoint location = position == null ? null : position.location();
        return new TrackingView(
                orderId,
                delivery.status(),
                driverView(delivery, position),
                eta.estimateMinutes(delivery.status(), location, delivery.pickup(), delivery.dropoff()),
                deliveries.findTimeline(orderId));
    }

    private static DriverView driverView(Delivery delivery, Position position) {
        if (delivery.driverId() == null) {
            return null;
        }
        return new DriverView(
                delivery.driverId(),
                delivery.driverName(),
                position == null ? null : position.location(),
                position == null ? null : position.reportedAt());
    }
}
