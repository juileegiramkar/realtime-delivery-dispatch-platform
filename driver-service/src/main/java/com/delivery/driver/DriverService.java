package com.delivery.driver;

import com.delivery.common.event.EventCodec;
import com.delivery.common.event.EventEnvelope;
import com.delivery.common.event.EventPayload.DriverLocationUpdated;
import com.delivery.common.event.EventPayload.DriverWentOffline;
import com.delivery.common.event.EventPayload.DriverWentOnline;
import com.delivery.common.event.GeoPoint;
import com.delivery.common.event.Topics;
import com.delivery.common.outbox.Outbox;
import com.delivery.common.web.ConflictException;
import com.delivery.common.web.NotFoundException;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class DriverService {

    private final DriverRepository drivers;
    private final LivePositions positions;
    private final Outbox outbox;
    private final EventCodec codec;
    private final KafkaTemplate<String, String> kafka;
    private final Clock clock;

    DriverService(DriverRepository drivers, LivePositions positions, Outbox outbox, EventCodec codec,
                  KafkaTemplate<String, String> kafka, Clock clock) {
        this.drivers = drivers;
        this.positions = positions;
        this.outbox = outbox;
        this.codec = codec;
        this.kafka = kafka;
        this.clock = clock;
    }

    @Transactional
    public Driver register(String name, String phone, Driver.VehicleType vehicleType) {
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        Driver driver = new Driver(UUID.randomUUID(), name, phone, vehicleType, false, null, now, now);
        if (!drivers.insertIfNew(driver)) {
            throw new ConflictException("A driver with this phone number is already registered");
        }
        return driver;
    }

    @Transactional(readOnly = true)
    public Driver get(UUID id) {
        return drivers.find(id).orElseThrow(() -> unknown(id));
    }

    @Transactional(readOnly = true)
    public List<Driver> list(boolean onlyAvailable, int limit) {
        return onlyAvailable ? drivers.findAvailable(limit) : drivers.findAll(limit);
    }

    public Optional<LivePositions.Position> position(UUID id) {
        return positions.find(id);
    }

    @Transactional
    public Driver goOnline(UUID id, GeoPoint location) {
        Driver driver = drivers.setOnline(id, true, clock.instant()).orElseThrow(() -> unknown(id));
        outbox.append(new DriverWentOnline(id, driver.name(), location));
        positions.save(id, location, clock.instant());
        return driver;
    }

    @Transactional
    public Driver goOffline(UUID id) {
        Driver driver = drivers.setOnline(id, false, clock.instant()).orElseThrow(() -> unknown(id));
        outbox.append(new DriverWentOffline(id));
        if (driver.currentOrderId() == null) {
            positions.remove(id);
        }
        return driver;
    }

    /**
     * The busiest call in the platform, so it touches only Redis and Kafka. It skips the outbox on purpose: if a
     * position is lost, the next one replaces it a few seconds later.
     */
    public void updateLocation(UUID id, GeoPoint location) {
        if (!positions.contains(id)) {
            requireOnDuty(id);
        }
        Instant now = clock.instant();
        positions.save(id, location, now);
        EventEnvelope event = EventEnvelope.of(new DriverLocationUpdated(id, location), now);
        kafka.send(Topics.DRIVERS, id.toString(), codec.encode(event));
    }

    private void requireOnDuty(UUID id) {
        Driver driver = get(id);
        if (driver.availability() == Driver.Availability.OFFLINE) {
            throw new ConflictException("Driver " + id + " is offline");
        }
    }

    private static NotFoundException unknown(UUID id) {
        return new NotFoundException("Driver " + id + " does not exist");
    }
}
