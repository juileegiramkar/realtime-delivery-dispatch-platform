package com.delivery.tracking;

import com.delivery.common.event.EventPayload;
import com.delivery.common.event.EventPayload.CancellationRejected;
import com.delivery.common.event.EventPayload.DeliveryCompleted;
import com.delivery.common.event.EventPayload.DeliveryPickedUp;
import com.delivery.common.event.EventPayload.DeliveryStage;
import com.delivery.common.event.EventPayload.DispatchFailed;
import com.delivery.common.event.EventPayload.DriverAssigned;
import com.delivery.common.event.EventPayload.DriverReleased;
import com.delivery.common.event.EventPayload.OrderCancelled;
import com.delivery.common.event.EventPayload.OrderCreated;
import com.delivery.common.event.GeoPoint;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TrackingStatusTest {

    private static final java.util.UUID ORDER = java.util.UUID.randomUUID();
    private static final java.util.UUID DRIVER = java.util.UUID.randomUUID();
    private static final GeoPoint POINT = new GeoPoint(37.79, -122.39);

    private static final EventPayload CREATED = new OrderCreated(ORDER, "c", POINT, POINT);
    private static final EventPayload CANCELLED = new OrderCancelled(ORDER, "Changed my mind");
    private static final EventPayload ASSIGNED = new DriverAssigned(ORDER, DRIVER, "Asha", POINT, 1.0);
    private static final EventPayload RELEASED = new DriverReleased(ORDER, DRIVER);
    private static final EventPayload PICKED_UP = new DeliveryPickedUp(ORDER, DRIVER);
    private static final EventPayload COMPLETED = new DeliveryCompleted(ORDER, DRIVER);
    private static final EventPayload FAILED = new DispatchFailed(ORDER, "No driver");
    private static final EventPayload REJECTED = new CancellationRejected(ORDER, DeliveryStage.PICKED_UP);

    @Test
    void deliveredWhicheverTopicIsReadFirst() {
        assertAlwaysEndsAs(TrackingStatus.DELIVERED,
                List.of(CREATED),
                List.of(ASSIGNED, PICKED_UP, COMPLETED));
    }

    @Test
    void cancelledWhicheverTopicIsReadFirst() {
        assertAlwaysEndsAs(TrackingStatus.CANCELLED,
                List.of(CREATED, CANCELLED),
                List.of(ASSIGNED, RELEASED));
    }

    @Test
    void rejectedCancellationNeverStopsADelivery() {
        assertAlwaysEndsAs(TrackingStatus.DELIVERED,
                List.of(CREATED, CANCELLED),
                List.of(ASSIGNED, PICKED_UP, REJECTED, COMPLETED));
    }

    @Test
    void unassignedWhenNoDriverIsFound() {
        assertAlwaysEndsAs(TrackingStatus.UNASSIGNED, List.of(CREATED), List.of(FAILED));
    }

    /** Kafka keeps the order within each topic, but the two topics can be interleaved in any way. */
    private static void assertAlwaysEndsAs(
            TrackingStatus expected, List<EventPayload> orders, List<EventPayload> deliveries) {
        for (List<EventPayload> events : interleavings(orders, deliveries)) {
            TrackingStatus status = TrackingStatus.CREATED;
            for (EventPayload event : events) {
                status = status.after(event);
            }
            assertThat(status)
                    .as(() -> events.stream().map(e -> e.getClass().getSimpleName()).toList().toString())
                    .isEqualTo(expected);
        }
    }

    private static <T> List<List<T>> interleavings(List<T> a, List<T> b) {
        if (a.isEmpty() || b.isEmpty()) {
            List<T> rest = new ArrayList<>(a);
            rest.addAll(b);
            return List.of(rest);
        }
        List<List<T>> result = new ArrayList<>();
        interleavings(a.subList(1, a.size()), b).forEach(tail -> result.add(prepend(a.getFirst(), tail)));
        interleavings(a, b.subList(1, b.size())).forEach(tail -> result.add(prepend(b.getFirst(), tail)));
        return result;
    }

    private static <T> List<T> prepend(T head, List<T> tail) {
        List<T> list = new ArrayList<>(tail);
        list.addFirst(head);
        return list;
    }
}
