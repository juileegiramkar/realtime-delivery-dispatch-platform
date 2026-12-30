package com.delivery.driver;

import com.delivery.driver.Driver.Availability;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class DriverTest {

    @Test
    void availabilityComesFromBeingOnlineAndHavingAnOrder() {
        assertThat(driver(false, null).availability()).isEqualTo(Availability.OFFLINE);
        assertThat(driver(true, null).availability()).isEqualTo(Availability.AVAILABLE);
        assertThat(driver(true, UUID.randomUUID()).availability()).isEqualTo(Availability.BUSY);
    }

    @Test
    void driverWhoGoesOfflineDuringADeliveryIsStillBusy() {
        assertThat(driver(false, UUID.randomUUID()).availability()).isEqualTo(Availability.BUSY);
    }

    private static Driver driver(boolean online, UUID orderId) {
        Instant now = Instant.now();
        return new Driver(UUID.randomUUID(), "Asha", "4085550100", Driver.VehicleType.CAR, online, orderId, now, now);
    }
}
