package com.delivery.common.event;

import java.util.Arrays;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Ties each event name on the wire to its payload class and its topic. */
public enum EventType {

    ORDER_CREATED(EventPayload.OrderCreated.class, Topics.ORDERS),
    ORDER_CANCELLED(EventPayload.OrderCancelled.class, Topics.ORDERS),

    DRIVER_WENT_ONLINE(EventPayload.DriverWentOnline.class, Topics.DRIVERS),
    DRIVER_WENT_OFFLINE(EventPayload.DriverWentOffline.class, Topics.DRIVERS),
    DRIVER_LOCATION_UPDATED(EventPayload.DriverLocationUpdated.class, Topics.DRIVERS),

    DRIVER_ASSIGNED(EventPayload.DriverAssigned.class, Topics.DELIVERIES),
    DRIVER_RELEASED(EventPayload.DriverReleased.class, Topics.DELIVERIES),
    DELIVERY_PICKED_UP(EventPayload.DeliveryPickedUp.class, Topics.DELIVERIES),
    DELIVERY_COMPLETED(EventPayload.DeliveryCompleted.class, Topics.DELIVERIES),
    DISPATCH_FAILED(EventPayload.DispatchFailed.class, Topics.DELIVERIES),
    CANCELLATION_REJECTED(EventPayload.CancellationRejected.class, Topics.DELIVERIES);

    private static final Map<Class<? extends EventPayload>, EventType> BY_PAYLOAD = Arrays.stream(values())
            .collect(Collectors.toMap(EventType::payloadClass, Function.identity()));

    private final Class<? extends EventPayload> payloadClass;
    private final String topic;

    EventType(Class<? extends EventPayload> payloadClass, String topic) {
        this.payloadClass = payloadClass;
        this.topic = topic;
    }

    public static EventType of(EventPayload payload) {
        return BY_PAYLOAD.get(payload.getClass());
    }

    public Class<? extends EventPayload> payloadClass() {
        return payloadClass;
    }

    public String topic() {
        return topic;
    }
}
