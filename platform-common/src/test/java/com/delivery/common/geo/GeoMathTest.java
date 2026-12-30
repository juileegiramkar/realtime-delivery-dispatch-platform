package com.delivery.common.geo;

import com.delivery.common.event.GeoPoint;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class GeoMathTest {

    @Test
    void matchesAKnownDistance() {
        GeoPoint sanFrancisco = new GeoPoint(37.7749, -122.4194);
        GeoPoint sanJose = new GeoPoint(37.3382, -121.8863);

        assertThat(GeoMath.distanceMeters(sanFrancisco, sanJose)).isCloseTo(67_600, within(500.0));
        assertThat(GeoMath.distanceMeters(sanJose, sanFrancisco)).isCloseTo(67_600, within(500.0));
    }

    @Test
    void isZeroForTheSamePoint() {
        GeoPoint point = new GeoPoint(12.97, 77.59);

        assertThat(GeoMath.distanceMeters(point, point)).isZero();
    }
}
