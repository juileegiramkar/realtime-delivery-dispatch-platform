package com.delivery.dispatch;

import com.delivery.common.event.EventEnvelope;
import com.delivery.common.event.EventPayload.DriverWentOnline;
import com.delivery.common.event.EventPayload.OrderCreated;
import com.delivery.common.event.GeoPoint;
import com.delivery.testsupport.EventBus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.RestTestClient;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** One test's own part of the world, so that it never competes with another test for drivers. */
class DispatchScenario {

    private static final double METERS_PER_DEGREE = 111_195;

    private final RestTestClient http;
    private final EventBus bus;
    private final double lat = ThreadLocalRandom.current().nextDouble(-60, 60);
    private final double lng = ThreadLocalRandom.current().nextDouble(-170, 170);

    DispatchScenario(RestTestClient http, EventBus bus) {
        this.http = http;
        this.bus = bus;
    }

    GeoPoint pointAt(double metersNorth) {
        return new GeoPoint(lat + metersNorth / METERS_PER_DEGREE, lng);
    }

    UUID driverOnlineAt(double metersNorth) {
        return driverOnlineAt(metersNorth, Instant.now());
    }

    UUID driverOnlineAt(double metersNorth, Instant at) {
        UUID id = UUID.randomUUID();
        bus.send(EventEnvelope.of(new DriverWentOnline(id, "Driver " + id, pointAt(metersNorth)), at));
        return id;
    }

    static OrderCreated order(GeoPoint pickup) {
        return new OrderCreated(UUID.randomUUID(), "customer", pickup, pickup);
    }

    UUID newOrder() {
        OrderCreated order = order(pointAt(0));
        bus.send(order);
        return order.orderId();
    }

    Dispatch get(UUID orderId) {
        return http.get().uri("/api/dispatches/{id}", orderId).exchange()
                .expectStatus().isOk()
                .expectBody(Dispatch.class).returnResult().getResponseBody();
    }

    Dispatch awaitStatus(UUID orderId, Dispatch.Status status) {
        await().atMost(Duration.ofSeconds(20))
                .untilAsserted(() -> assertThat(get(orderId).status()).isEqualTo(status));
        return get(orderId);
    }

    RestTestClient.ResponseSpec report(UUID orderId, String step, UUID driverId) {
        return http.post().uri("/api/dispatches/{id}/{step}", orderId, step)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"driverId\": \"%s\"}".formatted(driverId))
                .exchange();
    }
}
