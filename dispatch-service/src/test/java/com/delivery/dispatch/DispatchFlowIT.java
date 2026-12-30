package com.delivery.dispatch;

import com.delivery.common.event.EventEnvelope;
import com.delivery.common.event.EventPayload.CancellationRejected;
import com.delivery.common.event.EventPayload.DeliveryCompleted;
import com.delivery.common.event.EventPayload.DeliveryPickedUp;
import com.delivery.common.event.EventPayload.DeliveryStage;
import com.delivery.common.event.EventPayload.DispatchFailed;
import com.delivery.common.event.EventPayload.DriverAssigned;
import com.delivery.common.event.EventPayload.DriverLocationUpdated;
import com.delivery.common.event.EventPayload.DriverReleased;
import com.delivery.common.event.EventPayload.DriverWentOffline;
import com.delivery.common.event.EventPayload.OrderCancelled;
import com.delivery.common.event.EventPayload.OrderCreated;
import com.delivery.common.event.Topics;
import com.delivery.dispatch.Dispatch.Status;
import com.delivery.testsupport.EventBus;
import com.delivery.testsupport.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.RestTestClient;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.awaitility.Awaitility.await;

@IntegrationTest
class DispatchFlowIT {

    @Autowired
    RestTestClient http;
    @Autowired
    EventBus bus;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    DriverPool pool;

    DispatchScenario scenario;

    @BeforeEach
    void setUp() {
        scenario = new DispatchScenario(http, bus);
        bus.record(Topics.DELIVERIES);
    }

    @Test
    void nearestDriverGetsTheOrder() {
        scenario.driverOnlineAt(3000);
        UUID nearest = scenario.driverOnlineAt(400);
        scenario.driverOnlineAt(1200);
        awaitInPool(3);

        UUID order = scenario.newOrder();

        Dispatch dispatch = scenario.awaitStatus(order, Status.ASSIGNED);
        assertThat(dispatch.driverId()).isEqualTo(nearest);
        assertThat(dispatch.distanceMeters()).isCloseTo(400, within(5.0));
        assertThat(bus.awaitEvent(DriverAssigned.class, order).driverId()).isEqualTo(nearest);
    }

    @Test
    void positionUpdatesChangeWhoIsNearest() {
        UUID parked = scenario.driverOnlineAt(800);
        UUID moving = scenario.driverOnlineAt(5000);
        awaitInPool(2);
        bus.send(new DriverLocationUpdated(moving, scenario.pointAt(100)));
        await().until(() -> pool.nearest(scenario.pointAt(0), 1, 10).size() == 2);

        UUID order = scenario.newOrder();

        assertThat(scenario.awaitStatus(order, Status.ASSIGNED).driverId()).isEqualTo(moving).isNotEqualTo(parked);
    }

    @Test
    void orderWaitsForTheNextDriver() {
        UUID order = scenario.newOrder();
        scenario.awaitStatus(order, Status.PENDING);

        UUID driver = scenario.driverOnlineAt(500);

        assertThat(scenario.awaitStatus(order, Status.ASSIGNED).driverId()).isEqualTo(driver);
    }

    @Test
    void driverOutsideTheRadiusIsNotUsed() {
        scenario.driverOnlineAt(50_000);
        UUID order = scenario.newOrder();

        scenario.awaitStatus(order, Status.PENDING);
        staysPending(order);
    }

    @Test
    void offlineAndSilentDriversAreNotUsed() {
        UUID offline = scenario.driverOnlineAt(100);
        awaitInPool(1);
        bus.send(new DriverWentOffline(offline));
        awaitInPool(0);
        scenario.driverOnlineAt(100, Instant.now().minus(Duration.ofHours(1)));

        UUID order = scenario.newOrder();

        scenario.awaitStatus(order, Status.PENDING);
        staysPending(order);
    }

    @Test
    void redeliveredOrderIsDispatchedOnce() {
        UUID first = scenario.driverOnlineAt(100);
        scenario.driverOnlineAt(200);
        awaitInPool(2);
        EventEnvelope created = EventEnvelope.of(DispatchScenario.order(scenario.pointAt(0)), Instant.now());

        bus.send(created);
        bus.send(created);
        bus.send(created);

        UUID order = created.payload().aggregateId();
        assertThat(scenario.awaitStatus(order, Status.ASSIGNED).driverId()).isEqualTo(first);
        await().during(Duration.ofSeconds(1)).atMost(Duration.ofSeconds(3))
                .until(() -> bus.events(DriverAssigned.class, order).size() <= 1);
        assertThat(pool.nearest(scenario.pointAt(0), 1, 10)).hasSize(1);
    }

    @Test
    void finishedDeliveryFreesTheDriverForTheNextOrder() {
        UUID driver = scenario.driverOnlineAt(100);
        awaitInPool(1);
        UUID first = scenario.newOrder();
        scenario.awaitStatus(first, Status.ASSIGNED);
        UUID second = scenario.newOrder();
        scenario.awaitStatus(second, Status.PENDING);

        scenario.report(first, "complete", driver).expectStatus().isEqualTo(409);
        scenario.report(first, "pickup", driver).expectStatus().isOk();
        scenario.report(first, "pickup", driver).expectStatus().isOk();
        scenario.report(first, "complete", driver).expectStatus().isOk();
        scenario.report(first, "complete", driver).expectStatus().isOk();

        assertThat(scenario.awaitStatus(second, Status.ASSIGNED).driverId()).isEqualTo(driver);
        bus.awaitEvent(DeliveryCompleted.class, first);
        assertThat(bus.events(DeliveryPickedUp.class, first)).hasSize(1);
        assertThat(bus.events(DeliveryCompleted.class, first)).hasSize(1);
    }

    @Test
    void onlyTheAssignedDriverCanReport() {
        scenario.driverOnlineAt(100);
        awaitInPool(1);
        UUID order = scenario.newOrder();
        scenario.awaitStatus(order, Status.ASSIGNED);

        scenario.report(order, "pickup", UUID.randomUUID()).expectStatus().isEqualTo(409);
        scenario.report(UUID.randomUUID(), "pickup", UUID.randomUUID()).expectStatus().isNotFound();
    }

    @Test
    void cancellationFreesTheDriver() {
        UUID driver = scenario.driverOnlineAt(100);
        awaitInPool(1);
        UUID order = scenario.newOrder();
        scenario.awaitStatus(order, Status.ASSIGNED);

        bus.send(new OrderCancelled(order, "Changed my mind"));

        scenario.awaitStatus(order, Status.CANCELLED);
        assertThat(bus.awaitEvent(DriverReleased.class, order).driverId()).isEqualTo(driver);
        awaitInPool(1);
    }

    @Test
    void cancellationAfterPickupIsRejected() {
        UUID driver = scenario.driverOnlineAt(100);
        awaitInPool(1);
        UUID order = scenario.newOrder();
        scenario.awaitStatus(order, Status.ASSIGNED);
        scenario.report(order, "pickup", driver).expectStatus().isOk();

        bus.send(new OrderCancelled(order, "Changed my mind"));

        assertThat(bus.awaitEvent(CancellationRejected.class, order).stage()).isEqualTo(DeliveryStage.PICKED_UP);
        assertThat(scenario.get(order).status()).isEqualTo(Status.PICKED_UP);
    }

    @Test
    void orderCancelledBeforeItArrivesIsNeverDispatched() {
        scenario.driverOnlineAt(100);
        awaitInPool(1);
        OrderCreated order = DispatchScenario.order(scenario.pointAt(0));

        bus.send(new OrderCancelled(order.orderId(), "Changed my mind"));
        bus.send(order);

        scenario.awaitStatus(order.orderId(), Status.CANCELLED);
        await().during(Duration.ofSeconds(1)).atMost(Duration.ofSeconds(3))
                .until(() -> scenario.get(order.orderId()).status() == Status.CANCELLED);
        awaitInPool(1);
    }

    @Test
    void orderFailsWhenItsTimeIsOver() {
        UUID order = scenario.newOrder();
        scenario.awaitStatus(order, Status.PENDING);

        jdbc.sql("UPDATE dispatches SET expires_at = now() WHERE order_id = :id").param("id", order).update();

        scenario.awaitStatus(order, Status.FAILED);
        bus.awaitEvent(DispatchFailed.class, order);
    }

    private void awaitInPool(int drivers) {
        await().atMost(Duration.ofSeconds(15))
                .until(() -> pool.nearest(scenario.pointAt(0), 10, 100).size() == drivers);
    }

    private void staysPending(UUID order) {
        await().during(Duration.ofSeconds(3)).atMost(Duration.ofSeconds(5))
                .until(() -> scenario.get(order).status() == Status.PENDING);
    }
}
