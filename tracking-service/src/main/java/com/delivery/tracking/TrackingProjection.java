package com.delivery.tracking;

import com.delivery.common.consumer.ProcessedEvents;
import com.delivery.common.event.EventEnvelope;
import com.delivery.common.event.EventPayload.DriverAssigned;
import com.delivery.common.event.EventPayload.OrderCreated;
import com.delivery.tracking.DeliveryRepository.Delivery;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/** Builds the read model from the events of the other services. */
@Service
class TrackingProjection {

    private final DeliveryRepository deliveries;
    private final ProcessedEvents processedEvents;

    TrackingProjection(DeliveryRepository deliveries, ProcessedEvents processedEvents) {
        this.deliveries = deliveries;
        this.processedEvents = processedEvents;
    }

    @Transactional
    public void apply(EventEnvelope event) {
        if (!processedEvents.markProcessed(event)) {
            return;
        }
        UUID orderId = event.payload().aggregateId();
        Delivery delivery = deliveries.findOrCreateForUpdate(orderId);

        switch (event.payload()) {
            case OrderCreated e -> deliveries.updateStops(orderId, e.pickup(), e.dropoff());
            case DriverAssigned e -> deliveries.updateDriver(orderId, e.driverId(), e.driverName());
            default -> { }
        }
        TrackingStatus next = delivery.status().after(event.payload());
        if (next != delivery.status()) {
            deliveries.updateStatus(orderId, next);
        }
        deliveries.addTimelineEntry(orderId, event);
    }
}
