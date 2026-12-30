package com.delivery.order;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static com.delivery.order.OrderStatus.ASSIGNED;
import static com.delivery.order.OrderStatus.CANCELLED;
import static com.delivery.order.OrderStatus.CREATED;
import static com.delivery.order.OrderStatus.DELIVERED;
import static com.delivery.order.OrderStatus.PICKED_UP;
import static com.delivery.order.OrderStatus.UNASSIGNED;
import static org.assertj.core.api.Assertions.assertThat;

class OrderStatusTest {

    @Test
    void followsTheNormalPath() {
        assertThat(CREATED.canAdvanceTo(ASSIGNED)).isTrue();
        assertThat(ASSIGNED.canAdvanceTo(PICKED_UP)).isTrue();
        assertThat(PICKED_UP.canAdvanceTo(DELIVERED)).isTrue();
    }

    @Test
    void neverGoesBack() {
        assertThat(PICKED_UP.canAdvanceTo(ASSIGNED)).isFalse();
        assertThat(ASSIGNED.canAdvanceTo(UNASSIGNED)).isFalse();
    }

    @ParameterizedTest
    @EnumSource(OrderStatus.class)
    void finalStatesStayAsTheyAre(OrderStatus next) {
        assertThat(DELIVERED.canAdvanceTo(next)).isFalse();
        assertThat(CANCELLED.canAdvanceTo(next)).isFalse();
        assertThat(UNASSIGNED.canAdvanceTo(next)).isFalse();
    }

    @Test
    void canBeCancelledUntilPickup() {
        assertThat(CREATED.isCancellable()).isTrue();
        assertThat(ASSIGNED.isCancellable()).isTrue();
        assertThat(PICKED_UP.isCancellable()).isFalse();
        assertThat(DELIVERED.isCancellable()).isFalse();
    }
}
