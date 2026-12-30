package com.delivery.driver;

import com.delivery.common.event.EventPayload.DeliveryCompleted;
import com.delivery.common.event.EventPayload.DriverAssigned;
import com.delivery.common.event.EventPayload.DriverLocationUpdated;
import com.delivery.common.event.EventPayload.DriverReleased;
import com.delivery.common.event.EventPayload.DriverWentOffline;
import com.delivery.common.event.EventPayload.DriverWentOnline;
import com.delivery.common.event.GeoPoint;
import com.delivery.common.event.Topics;
import com.delivery.driver.Driver.Availability;
import com.delivery.driver.DriverController.DriverDetails;
import com.delivery.driver.DriverController.DriverResponse;
import com.delivery.testsupport.EventBus;
import com.delivery.testsupport.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.RestTestClient;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@IntegrationTest
class DriverApiIT {

    private static final String LOCATION = "{\"location\": {\"lat\": 37.79, \"lng\": -122.39}}";

    @Autowired
    RestTestClient http;
    @Autowired
    EventBus bus;

    @BeforeEach
    void setUp() {
        bus.record(Topics.DRIVERS);
    }

    @Test
    void newDriverIsOffline() {
        UUID id = register(phone()).expectStatus().isCreated()
                .expectBody(DriverResponse.class).returnResult().getResponseBody().id();

        assertThat(get(id).driver().availability()).isEqualTo(Availability.OFFLINE);
        assertThat(get(id).location()).isNull();
    }

    @Test
    void phoneNumberCanBeRegisteredOnce() {
        String phone = phone();
        register(phone).expectStatus().isCreated();

        register(phone).expectStatus().isEqualTo(409);
    }

    @Test
    void rejectsInvalidRegistration() {
        post("/api/drivers", "{\"name\": \"\", \"phone\": \"abc\", \"vehicleType\": \"CAR\"}")
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.errors.name").exists()
                .jsonPath("$.errors.phone").exists();
    }

    @Test
    void goingOnlineAndOfflineIsPublished() {
        UUID id = onlineDriver();

        assertThat(get(id).driver().availability()).isEqualTo(Availability.AVAILABLE);
        assertThat(bus.awaitEvent(DriverWentOnline.class, id).location()).isEqualTo(new GeoPoint(37.79, -122.39));

        post("/api/drivers/" + id + "/offline", "").expectStatus().isOk();

        assertThat(get(id).driver().availability()).isEqualTo(Availability.OFFLINE);
        bus.awaitEvent(DriverWentOffline.class, id);
    }

    @Test
    void positionIsStoredAndPublished() {
        UUID id = onlineDriver();
        GeoPoint next = new GeoPoint(37.80, -122.40);

        move(id, next).expectStatus().isAccepted();

        assertThat(get(id).location()).isEqualTo(next);
        assertThat(bus.awaitEvent(DriverLocationUpdated.class, id).location()).isEqualTo(next);
    }

    @Test
    void offlineDriverCannotReportAPosition() {
        UUID id = register(phone()).expectBody(DriverResponse.class).returnResult().getResponseBody().id();

        move(id, new GeoPoint(37.80, -122.40)).expectStatus().isEqualTo(409);
        move(UUID.randomUUID(), new GeoPoint(37.80, -122.40)).expectStatus().isNotFound();
    }

    @Test
    void driverIsBusyFromAssignmentToDelivery() {
        UUID driver = onlineDriver();
        UUID order = UUID.randomUUID();

        bus.send(assigned(order, driver));
        awaitAvailability(driver, Availability.BUSY);
        assertThat(get(driver).driver().currentOrderId()).isEqualTo(order);

        bus.send(new DeliveryCompleted(order, driver));
        awaitAvailability(driver, Availability.AVAILABLE);
    }

    @Test
    void cancelledOrderFreesTheDriver() {
        UUID driver = onlineDriver();
        UUID order = UUID.randomUUID();
        bus.send(assigned(order, driver));
        awaitAvailability(driver, Availability.BUSY);

        bus.send(new DriverReleased(order, driver));

        awaitAvailability(driver, Availability.AVAILABLE);
    }

    @Test
    void lateEventAboutThePreviousOrderDoesNotFreeTheDriver() {
        UUID driver = onlineDriver();
        UUID previous = UUID.randomUUID();
        UUID current = UUID.randomUUID();
        bus.send(assigned(current, driver));
        awaitAvailability(driver, Availability.BUSY);

        bus.send(new DeliveryCompleted(previous, driver));

        await().during(Duration.ofSeconds(1)).atMost(Duration.ofSeconds(3))
                .until(() -> current.equals(get(driver).driver().currentOrderId()));
    }

    private UUID onlineDriver() {
        UUID id = register(phone()).expectBody(DriverResponse.class).returnResult().getResponseBody().id();
        post("/api/drivers/" + id + "/online", LOCATION).expectStatus().isOk();
        return id;
    }

    private RestTestClient.ResponseSpec register(String phone) {
        return post("/api/drivers",
                "{\"name\": \"Asha\", \"phone\": \"%s\", \"vehicleType\": \"SCOOTER\"}".formatted(phone));
    }

    private RestTestClient.ResponseSpec post(String path, String body) {
        return http.post().uri(path).contentType(MediaType.APPLICATION_JSON).body(body).exchange();
    }

    private RestTestClient.ResponseSpec move(UUID id, GeoPoint to) {
        return http.put().uri("/api/drivers/{id}/location", id).contentType(MediaType.APPLICATION_JSON)
                .body("{\"location\": {\"lat\": %s, \"lng\": %s}}".formatted(to.lat(), to.lng())).exchange();
    }

    private DriverDetails get(UUID id) {
        return http.get().uri("/api/drivers/{id}", id).exchange()
                .expectBody(DriverDetails.class).returnResult().getResponseBody();
    }

    private void awaitAvailability(UUID id, Availability availability) {
        await().atMost(Duration.ofSeconds(15))
                .untilAsserted(() -> assertThat(get(id).driver().availability()).isEqualTo(availability));
    }

    private static DriverAssigned assigned(UUID order, UUID driver) {
        return new DriverAssigned(order, driver, "Asha", new GeoPoint(37.79, -122.39), 120.0);
    }

    private static String phone() {
        return "408" + ThreadLocalRandom.current().nextLong(1_000_000_000L, 9_999_999_999L);
    }
}
