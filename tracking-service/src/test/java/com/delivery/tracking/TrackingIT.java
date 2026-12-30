package com.delivery.tracking;

import com.delivery.common.event.EventEnvelope;
import com.delivery.common.event.EventPayload.DeliveryCompleted;
import com.delivery.common.event.EventPayload.DeliveryPickedUp;
import com.delivery.common.event.EventPayload.DriverAssigned;
import com.delivery.common.event.EventPayload.DriverLocationUpdated;
import com.delivery.common.event.EventPayload.OrderCreated;
import com.delivery.common.event.EventType;
import com.delivery.common.event.GeoPoint;
import com.delivery.testsupport.EventBus;
import com.delivery.testsupport.IntegrationTest;
import com.delivery.tracking.TrackingView.TimelineEntry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.web.servlet.client.RestTestClient;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@IntegrationTest
class TrackingIT {

    private static final GeoPoint PICKUP = new GeoPoint(37.7936, -122.3950);
    private static final GeoPoint DROPOFF = new GeoPoint(37.7609, -122.4350);
    private static final GeoPoint START = new GeoPoint(37.7990, -122.4000);

    @Autowired
    RestTestClient http;
    @Autowired
    EventBus bus;
    @Autowired
    JsonMapper mapper;
    @LocalServerPort
    int port;

    private final UUID order = UUID.randomUUID();
    private final UUID driver = UUID.randomUUID();

    @Test
    void showsStatusDriverAndArrivalTime() {
        bus.send(new OrderCreated(order, "customer", PICKUP, DROPOFF));
        assertThat(awaitStatus(TrackingStatus.CREATED).driver()).isNull();

        bus.send(new DriverAssigned(order, driver, "Asha", START, 700.0));
        TrackingView assigned = awaitStatus(TrackingStatus.ASSIGNED);
        assertThat(assigned.driver().name()).isEqualTo("Asha");
        assertThat(assigned.driver().location()).isEqualTo(START);
        assertThat(assigned.etaMinutes()).isPositive();

        bus.send(new DeliveryPickedUp(order, driver));
        awaitStatus(TrackingStatus.PICKED_UP);
        bus.send(new DriverLocationUpdated(driver, DROPOFF));
        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> assertThat(get().etaMinutes()).isZero());

        bus.send(new DeliveryCompleted(order, driver));
        TrackingView delivered = awaitStatus(TrackingStatus.DELIVERED);
        assertThat(delivered.driver().location()).as("a driver is not followed after the delivery").isNull();
        assertThat(delivered.timeline()).extracting(TimelineEntry::event).containsExactly(
                EventType.ORDER_CREATED, EventType.DRIVER_ASSIGNED,
                EventType.DELIVERY_PICKED_UP, EventType.DELIVERY_COMPLETED);
    }

    @Test
    void acceptsEventsInTheWrongOrderAndMoreThanOnce() {
        Instant start = Instant.now();
        EventEnvelope created = EventEnvelope.of(new OrderCreated(order, "customer", PICKUP, DROPOFF), start);
        EventEnvelope assigned = EventEnvelope.of(
                new DriverAssigned(order, driver, "Asha", START, 700.0), start.plusMillis(50));

        bus.send(assigned);
        awaitStatus(TrackingStatus.ASSIGNED);
        bus.send(assigned);
        bus.send(created);

        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> assertThat(get().timeline())
                .extracting(TimelineEntry::event)
                .containsExactly(EventType.ORDER_CREATED, EventType.DRIVER_ASSIGNED));
        assertThat(get().status()).isEqualTo(TrackingStatus.ASSIGNED);
        assertThat(get().etaMinutes()).isPositive();
    }

    @Test
    void streamsEveryChangeUntilTheDeliveryEnds() {
        bus.send(new OrderCreated(order, "customer", PICKUP, DROPOFF));
        awaitStatus(TrackingStatus.CREATED);

        Queue<TrackingView> received = new ConcurrentLinkedQueue<>();
        CompletableFuture<Void> stream = openStream(received);
        await().atMost(Duration.ofSeconds(10)).until(() -> last(received) == TrackingStatus.CREATED);

        bus.send(new DriverAssigned(order, driver, "Asha", START, 700.0));
        await().atMost(Duration.ofSeconds(10)).until(() -> last(received) == TrackingStatus.ASSIGNED);

        bus.send(new DriverLocationUpdated(driver, PICKUP));
        await().atMost(Duration.ofSeconds(10))
                .until(() -> received.stream().anyMatch(v -> v.driver() != null && PICKUP.equals(v.driver().location())));

        bus.send(new DeliveryPickedUp(order, driver));
        bus.send(new DeliveryCompleted(order, driver));
        await().atMost(Duration.ofSeconds(10)).until(stream::isDone);
        assertThat(last(received)).isEqualTo(TrackingStatus.DELIVERED);
    }

    @Test
    void unknownOrderIsNotFound() {
        http.get().uri("/api/tracking/{id}", order).exchange().expectStatus().isNotFound();
        http.get().uri("/api/tracking/{id}/stream", order).exchange().expectStatus().isNotFound();
    }

    private CompletableFuture<Void> openStream(Queue<TrackingView> received) {
        var request = HttpRequest.newBuilder(
                URI.create("http://localhost:%d/api/tracking/%s/stream".formatted(port, order))).build();
        return HttpClient.newHttpClient()
                .sendAsync(request, HttpResponse.BodyHandlers.ofLines())
                .thenAcceptAsync(response -> response.body()
                        .filter(line -> line.startsWith("data:"))
                        .map(line -> mapper.readValue(line.substring(5), TrackingView.class))
                        .forEach(received::add));
    }

    private static TrackingStatus last(Queue<TrackingView> received) {
        List<TrackingView> views = List.copyOf(received);
        return views.isEmpty() ? null : views.getLast().status();
    }

    private TrackingView get() {
        return http.get().uri("/api/tracking/{id}", order).exchange()
                .expectStatus().isOk()
                .expectBody(TrackingView.class).returnResult().getResponseBody();
    }

    private TrackingView awaitStatus(TrackingStatus status) {
        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> assertThat(get().status()).isEqualTo(status));
        return get();
    }
}
