package com.delivery.tracking;

import com.delivery.common.event.GeoPoint;
import com.delivery.tracking.EtaEstimator.EtaProperties;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class EtaEstimatorTest {

    // One hundredth of a degree of latitude is about 1112 m.
    private static final GeoPoint DRIVER = new GeoPoint(37.00, -122.0);
    private static final GeoPoint PICKUP = new GeoPoint(37.01, -122.0);
    private static final GeoPoint DROPOFF = new GeoPoint(37.04, -122.0);

    private final EtaEstimator estimator = new EtaEstimator(new EtaProperties(30, 1.0));

    @Test
    void countsBothLegsBeforePickup() {
        // 1112 m + 3336 m at 500 m per minute
        assertThat(estimator.estimateMinutes(TrackingStatus.ASSIGNED, DRIVER, PICKUP, DROPOFF)).isEqualTo(9);
    }

    @Test
    void countsOnlyTheWayToTheCustomerAfterPickup() {
        assertThat(estimator.estimateMinutes(TrackingStatus.PICKED_UP, PICKUP, PICKUP, DROPOFF)).isEqualTo(7);
    }

    @Test
    void isUnknownWithoutADriverOrAfterTheDelivery() {
        assertThat(estimator.estimateMinutes(TrackingStatus.ASSIGNED, null, PICKUP, DROPOFF)).isNull();
        assertThat(estimator.estimateMinutes(TrackingStatus.CREATED, DRIVER, PICKUP, DROPOFF)).isNull();
        assertThat(estimator.estimateMinutes(TrackingStatus.DELIVERED, DRIVER, PICKUP, DROPOFF)).isNull();
    }
}
