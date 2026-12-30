package com.delivery.order;

import java.util.Set;

public enum OrderStatus {

    CREATED,
    ASSIGNED,
    PICKED_UP,
    DELIVERED,
    CANCELLED,
    /** No driver could be found in time. */
    UNASSIGNED;

    private static final Set<OrderStatus> CANCELLABLE = Set.of(CREATED, ASSIGNED);

    public boolean isCancellable() {
        return CANCELLABLE.contains(this);
    }

    /**
     * Whether a delivery event may move the order to {@code next}. Progress only goes forward, so an event that
     * arrives late can never take an order back to an earlier state.
     */
    public boolean canAdvanceTo(OrderStatus next) {
        return switch (this) {
            case CREATED -> next == ASSIGNED || next == PICKED_UP || next == DELIVERED || next == UNASSIGNED;
            case ASSIGNED -> next == PICKED_UP || next == DELIVERED;
            case PICKED_UP -> next == DELIVERED;
            case DELIVERED, CANCELLED, UNASSIGNED -> false;
        };
    }
}
