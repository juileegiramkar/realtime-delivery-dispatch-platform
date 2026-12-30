package com.delivery.tracking;

import com.delivery.common.event.EventCodec;
import com.delivery.common.event.EventEnvelope;
import com.delivery.common.event.EventPayload.DriverAssigned;
import com.delivery.common.event.EventPayload.DriverLocationUpdated;
import com.delivery.common.event.EventPayload.DriverWentOnline;
import com.delivery.common.event.Topics;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
class TrackingEventListener {

    private final EventCodec codec;
    private final TrackingProjection projection;
    private final DriverPositions positions;
    private final DeliveryRepository deliveries;
    private final LiveUpdates liveUpdates;

    TrackingEventListener(EventCodec codec, TrackingProjection projection, DriverPositions positions,
                          DeliveryRepository deliveries, LiveUpdates liveUpdates) {
        this.codec = codec;
        this.projection = projection;
        this.positions = positions;
        this.deliveries = deliveries;
        this.liveUpdates = liveUpdates;
    }

    @KafkaListener(id = "status", idIsGroup = false, topics = {Topics.ORDERS, Topics.DELIVERIES})
    void onStatusEvent(String message) {
        EventEnvelope event = codec.decode(message);
        if (event.payload() instanceof DriverAssigned e && positions.find(e.driverId()).isEmpty()) {
            positions.save(e.driverId(), e.driverLocation(), event.occurredAt());
        }
        projection.apply(event);
        liveUpdates.announce(event.payload().aggregateId());
    }

    @KafkaListener(id = "locations", idIsGroup = false, topics = Topics.DRIVERS)
    void onDriverEvent(String message) {
        EventEnvelope event = codec.decode(message);
        switch (event.payload()) {
            case DriverWentOnline e -> positions.save(e.driverId(), e.location(), event.occurredAt());
            case DriverLocationUpdated e -> {
                positions.save(e.driverId(), e.location(), event.occurredAt());
                deliveries.findActiveOrdersOf(e.driverId()).forEach(liveUpdates::announce);
            }
            default -> { }
        }
    }
}
