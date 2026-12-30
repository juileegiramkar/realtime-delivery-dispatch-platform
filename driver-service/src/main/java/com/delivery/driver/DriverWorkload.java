package com.delivery.driver;

import com.delivery.common.consumer.ProcessedEvents;
import com.delivery.common.event.EventEnvelope;
import com.delivery.common.event.EventPayload.DeliveryCompleted;
import com.delivery.common.event.EventPayload.DriverAssigned;
import com.delivery.common.event.EventPayload.DriverReleased;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;

/** Follows which order each driver is working on. */
@Service
class DriverWorkload {

    private static final Logger log = LoggerFactory.getLogger(DriverWorkload.class);

    private final DriverRepository drivers;
    private final ProcessedEvents processedEvents;
    private final Clock clock;

    DriverWorkload(DriverRepository drivers, ProcessedEvents processedEvents, Clock clock) {
        this.drivers = drivers;
        this.processedEvents = processedEvents;
        this.clock = clock;
    }

    @Transactional
    public void apply(EventEnvelope event) {
        if (!processedEvents.markProcessed(event)) {
            log.info("Skipping event {}, it was processed before", event.eventId());
            return;
        }
        switch (event.payload()) {
            case DriverAssigned e -> drivers.setCurrentOrder(e.driverId(), e.orderId(), clock.instant());
            case DeliveryCompleted e -> drivers.clearCurrentOrder(e.driverId(), e.orderId(), clock.instant());
            case DriverReleased e -> drivers.clearCurrentOrder(e.driverId(), e.orderId(), clock.instant());
            default -> log.debug("{} does not change a driver", event.eventType());
        }
    }
}
