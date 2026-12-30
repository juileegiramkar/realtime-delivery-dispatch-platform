package com.delivery.order;

import com.delivery.common.event.EventPayload.OrderCancelled;
import com.delivery.common.event.EventPayload.OrderCreated;
import com.delivery.common.event.Topics;
import com.delivery.testsupport.EventBus;
import com.delivery.testsupport.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.RestTestClient;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

@IntegrationTest
class OrderApiIT {

    @Autowired
    RestTestClient http;
    @Autowired
    EventBus bus;

    OrderRequests orders;

    @BeforeEach
    void setUp() {
        orders = new OrderRequests(http);
        bus.record(Topics.ORDERS);
    }

    @Test
    void createsAnOrderAndPublishesIt() {
        Order order = orders.create();

        assertThat(order.status()).isEqualTo(OrderStatus.CREATED);
        assertThat(orders.get(order.id())).isEqualTo(order);
        OrderCreated event = bus.awaitEvent(OrderCreated.class, order.id());
        assertThat(event.customerId()).isEqualTo(order.customerId());
        assertThat(event.pickup()).isEqualTo(order.pickup().location());
    }

    @Test
    void repeatedRequestReturnsTheFirstOrder() {
        String key = UUID.randomUUID().toString();
        String body = OrderRequests.body("repeat-" + key, "Flowers");

        Order first = orders.post(key, body).expectStatus().isCreated()
                .expectBody(Order.class).returnResult().getResponseBody();
        Order second = orders.post(key, body).expectStatus().isOk()
                .expectBody(Order.class).returnResult().getResponseBody();

        assertThat(second).isEqualTo(first);
    }

    @Test
    void simultaneousRequestsWithOneKeyCreateOneOrder() throws Exception {
        String key = UUID.randomUUID().toString();
        String body = OrderRequests.body("race-" + key, "Flowers");
        Callable<UUID> request = () -> orders.post(key, body)
                .expectBody(Order.class).returnResult().getResponseBody().id();

        Set<UUID> ids;
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<UUID>> results = executor.invokeAll(IntStream.range(0, 20).mapToObj(i -> request).toList());
            ids = results.stream().map(Future::resultNow).collect(Collectors.toSet());
        }

        assertThat(ids).hasSize(1);
        UUID id = ids.iterator().next();
        bus.awaitEvent(OrderCreated.class, id);
        assertThat(bus.events(OrderCreated.class, id)).hasSize(1);
    }

    @Test
    void keyCannotBeReusedForADifferentOrder() {
        String key = UUID.randomUUID().toString();
        orders.post(key, OrderRequests.body("c-" + key, "Flowers")).expectStatus().isCreated();

        orders.post(key, OrderRequests.body("c-" + key, "A piano")).expectStatus().isEqualTo(409);
    }

    @Test
    void namesTheInvalidFields() {
        orders.post("key", """
                        {"customerId": " ", "packageDescription": "Box",
                         "pickup": {"address": "A", "location": {"lat": 123, "lng": 0}}}
                        """)
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.errors.customerId").exists()
                .jsonPath("$.errors['pickup.location.lat']").exists()
                .jsonPath("$.errors.dropoff").exists();
    }

    @Test
    void needsAnIdempotencyKey() {
        http.post().uri("/api/orders").contentType(MediaType.APPLICATION_JSON)
                .body(OrderRequests.body("c", "Box")).exchange()
                .expectStatus().isBadRequest();
    }

    @Test
    void namesAnInvalidQueryParameter() {
        http.get().uri("/api/orders?customerId=c&limit=1000").exchange()
                .expectStatus().isBadRequest()
                .expectBody().jsonPath("$.errors.limit").exists();
    }

    @Test
    void healthCoversTheOutbox() {
        http.get().uri("/actuator/health").exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.components.outbox.status").isEqualTo("UP")
                .jsonPath("$.components.outbox.details.relayAlive").isEqualTo(true);
    }

    @Test
    void unknownOrderIsNotFound() {
        http.get().uri("/api/orders/{id}", UUID.randomUUID()).exchange()
                .expectStatus().isNotFound()
                .expectBody().jsonPath("$.detail").exists();
    }

    @Test
    void listsOnlyTheOrdersOfOneCustomer() {
        Order order = orders.create();
        orders.create();

        http.get().uri("/api/orders?customerId={id}", order.customerId()).exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.length()").isEqualTo(1)
                .jsonPath("$[0].id").isEqualTo(order.id().toString());
    }

    @Test
    void cancellingTwicePublishesOneEvent() {
        Order order = orders.create();

        orders.cancel(order.id()).expectStatus().isOk();
        orders.cancel(order.id()).expectStatus().isOk();

        assertThat(orders.get(order.id()).status()).isEqualTo(OrderStatus.CANCELLED);
        bus.awaitEvent(OrderCancelled.class, order.id());
        assertThat(bus.events(OrderCancelled.class, order.id())).hasSize(1);
    }
}
