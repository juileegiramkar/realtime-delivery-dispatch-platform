package com.delivery.order;

import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.RestTestClient;

import java.util.UUID;

/** The HTTP calls that the order tests share. */
class OrderRequests {

    private final RestTestClient http;

    OrderRequests(RestTestClient http) {
        this.http = http;
    }

    static String body(String customerId, String description) {
        return """
                {
                  "customerId": "%s",
                  "packageDescription": "%s",
                  "pickup":  {"address": "1 Market St", "location": {"lat": 37.7936, "lng": -122.3950}},
                  "dropoff": {"address": "500 Castro St", "location": {"lat": 37.7609, "lng": -122.4350}}
                }
                """.formatted(customerId, description);
    }

    RestTestClient.ResponseSpec post(String idempotencyKey, String body) {
        return http.post().uri("/api/orders")
                .header("Idempotency-Key", idempotencyKey)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .exchange();
    }

    Order create() {
        return post(UUID.randomUUID().toString(), body("customer-" + UUID.randomUUID(), "Documents"))
                .expectStatus().isCreated()
                .expectBody(Order.class).returnResult().getResponseBody();
    }

    Order get(UUID id) {
        return http.get().uri("/api/orders/{id}", id).exchange()
                .expectStatus().isOk()
                .expectBody(Order.class).returnResult().getResponseBody();
    }

    RestTestClient.ResponseSpec cancel(UUID id) {
        return http.post().uri("/api/orders/{id}/cancel", id)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"reason\": \"Changed my mind\"}")
                .exchange();
    }
}
