package com.delivery.order;

import com.delivery.common.event.EventEnvelope;
import com.delivery.common.event.EventPayload.CancellationRejected;
import com.delivery.common.event.EventPayload.DeliveryCompleted;
import com.delivery.common.event.EventPayload.DeliveryPickedUp;
import com.delivery.common.event.EventPayload.DeliveryStage;
import com.delivery.common.event.EventPayload.DispatchFailed;
import com.delivery.common.event.EventPayload.DriverAssigned;
import com.delivery.common.event.GeoPoint;
import com.delivery.common.event.Topics;
import com.delivery.testsupport.EventBus;
import com.delivery.testsupport.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.client.RestTestClient;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@IntegrationTest
class DeliveryEventsIT {

    private static final UUID DRIVER = UUID.randomUUID();

    @Autowired
    RestTestClient http;
    @Autowired
    EventBus bus;

    OrderRequests orders;

    @BeforeEach
    void setUp() {
        orders = new OrderRequests(http);
    }

    @Test
    void orderFollowsItsDelivery() {
        UUID id = orders.create().id();

        bus.send(assigned(id));
        awaitStatus(id, OrderStatus.ASSIGNED);
        assertThat(orders.get(id).driverId()).isEqualTo(DRIVER);

        bus.send(new DeliveryPickedUp(id, DRIVER));
        awaitStatus(id, OrderStatus.PICKED_UP);
        orders.cancel(id).expectStatus().isEqualTo(409);

        bus.send(new DeliveryCompleted(id, DRIVER));
        awaitStatus(id, OrderStatus.DELIVERED);
    }

    @Test
    void redeliveredEventChangesNothing() {
        UUID id = orders.create().id();
        EventEnvelope assigned = bus.send(assigned(id));
        bus.send(new DeliveryPickedUp(id, DRIVER));
        awaitStatus(id, OrderStatus.PICKED_UP);

        bus.send(assigned);
        bus.send(new DeliveryCompleted(id, DRIVER));

        awaitStatus(id, OrderStatus.DELIVERED);
    }

    @Test
    void orderWithoutADriverIsMarked() {
        UUID id = orders.create().id();

        bus.send(new DispatchFailed(id, "No driver was available in time"));

        awaitStatus(id, OrderStatus.UNASSIGNED);
    }

    @Test
    void pickupThatBeatsTheCancellationWins() {
        UUID id = orders.create().id();
        orders.cancel(id).expectStatus().isOk();

        bus.send(new DeliveryPickedUp(id, DRIVER));
        bus.send(new CancellationRejected(id, DeliveryStage.PICKED_UP));

        awaitStatus(id, OrderStatus.PICKED_UP);
    }

    @Test
    void malformedEventIsSetAsideAndTheNextOneIsProcessed() {
        UUID id = orders.create().id();
        String broken = "{\"eventType\": \"DRIVER_ASSIGNED\"}";

        // The same key puts both on one partition, so the second can only succeed if the first does not block it.
        bus.sendRaw(Topics.DELIVERIES, id.toString(), broken);
        bus.send(assigned(id));

        awaitStatus(id, OrderStatus.ASSIGNED);
        var dead = bus.awaitRecord(Topics.deadLetter(Topics.DELIVERIES, "order-service"), id.toString());
        assertThat(dead.value()).isEqualTo(broken);
    }

    private void awaitStatus(UUID id, OrderStatus status) {
        await().atMost(Duration.ofSeconds(15))
                .untilAsserted(() -> assertThat(orders.get(id).status()).isEqualTo(status));
    }

    private static DriverAssigned assigned(UUID orderId) {
        return new DriverAssigned(orderId, DRIVER, "Asha", new GeoPoint(37.79, -122.39), 350.0);
    }
}
