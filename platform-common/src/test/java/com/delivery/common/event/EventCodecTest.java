package com.delivery.common.event;

import com.delivery.common.event.EventPayload.OrderCreated;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EventCodecTest {

    private static final UUID ORDER = UUID.fromString("0b7f3d2e-51a4-4f0e-9a39-3f0f5b1c2d11");
    private static final UUID DRIVER = UUID.fromString("7c0f8a70-7a43-4c55-8a28-0a6d1e6f9b22");
    private static final GeoPoint POINT = new GeoPoint(37.7749, -122.4194);

    private final EventCodec codec = new EventCodec(
            JsonMapper.builder().build(),
            Validation.buildDefaultValidatorFactory().getValidator());

    @ParameterizedTest
    @EnumSource(EventType.class)
    void everyEventTypeSurvivesARoundTrip(EventType type) {
        EventEnvelope event = EventEnvelope.of(sample(type), Instant.parse("2026-01-15T10:15:30.123456Z"));

        EventEnvelope decoded = codec.decode(codec.encode(event));

        assertThat(decoded).isEqualTo(event);
        assertThat(decoded.eventType()).isEqualTo(type);
    }

    @Test
    void ignoresFieldsAddedByANewerProducer() {
        String json = json("ORDER_CANCELLED", "{\"orderId\":\"%s\",\"reason\":\"late\",\"refund\":true}".formatted(ORDER));

        assertThat(codec.decode(json).payload()).isEqualTo(new EventPayload.OrderCancelled(ORDER, "late"));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "   ", "not json", "[]", "{}", "{\"eventId\":\"x\"}"})
    void rejectsMessagesThatAreNotEvents(String json) {
        assertThatThrownBy(() -> codec.decode(json)).isInstanceOf(InvalidEventException.class);
    }

    @Test
    void rejectsAnUnknownEventType() {
        assertThatThrownBy(() -> codec.decode(json("ORDER_EATEN", "{}")))
                .isInstanceOf(InvalidEventException.class)
                .hasMessageContaining("ORDER_EATEN");
    }

    @Test
    void rejectsAnUnsupportedSchemaVersion() {
        String json = json("ORDER_CANCELLED", "{\"orderId\":\"%s\",\"reason\":\"late\"}".formatted(ORDER))
                .replace("\"schemaVersion\":1", "\"schemaVersion\":9");

        assertThatThrownBy(() -> codec.decode(json))
                .isInstanceOf(InvalidEventException.class)
                .hasMessageContaining("schemaVersion");
    }

    @ParameterizedTest
    @CsvSource({"91, 0, pickup.lat", "0, 181, pickup.lng"})
    void namesTheFieldThatBreaksAConstraint(double lat, double lng, String field) {
        String json = json("ORDER_CREATED", """
                {"orderId":"%s","customerId":"c1","pickup":{"lat":%s,"lng":%s},"dropoff":{"lat":1,"lng":1}}
                """.formatted(ORDER, lat, lng));

        assertThatThrownBy(() -> codec.decode(json))
                .isInstanceOf(InvalidEventException.class)
                .hasMessageContaining(field);
    }

    @Test
    void refusesToEncodeAnInvalidEvent() {
        EventEnvelope event = EventEnvelope.of(new OrderCreated(ORDER, "", POINT, null), Instant.now());

        assertThatThrownBy(() -> codec.encode(event))
                .isInstanceOf(InvalidEventException.class)
                .hasMessageContaining("customerId")
                .hasMessageContaining("dropoff");
    }

    private static String json(String type, String payload) {
        return """
                {"eventId":"%s","eventType":"%s","schemaVersion":1,"occurredAt":"2026-01-15T10:15:30Z","payload":%s}
                """.formatted(UUID.randomUUID(), type, payload);
    }

    private static EventPayload sample(EventType type) {
        return switch (type) {
            case ORDER_CREATED -> new OrderCreated(ORDER, "customer-1", POINT, new GeoPoint(37.78, -122.41));
            case ORDER_CANCELLED -> new EventPayload.OrderCancelled(ORDER, "changed my mind");
            case DRIVER_WENT_ONLINE -> new EventPayload.DriverWentOnline(DRIVER, "Asha", POINT);
            case DRIVER_WENT_OFFLINE -> new EventPayload.DriverWentOffline(DRIVER);
            case DRIVER_LOCATION_UPDATED -> new EventPayload.DriverLocationUpdated(DRIVER, POINT);
            case DRIVER_ASSIGNED -> new EventPayload.DriverAssigned(ORDER, DRIVER, "Asha", POINT, 420.5);
            case DRIVER_RELEASED -> new EventPayload.DriverReleased(ORDER, DRIVER);
            case DELIVERY_PICKED_UP -> new EventPayload.DeliveryPickedUp(ORDER, DRIVER);
            case DELIVERY_COMPLETED -> new EventPayload.DeliveryCompleted(ORDER, DRIVER);
            case DISPATCH_FAILED -> new EventPayload.DispatchFailed(ORDER, "no driver");
            case CANCELLATION_REJECTED ->
                    new EventPayload.CancellationRejected(ORDER, EventPayload.DeliveryStage.PICKED_UP);
        };
    }
}
