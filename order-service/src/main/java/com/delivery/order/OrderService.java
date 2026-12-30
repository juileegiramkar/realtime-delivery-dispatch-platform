package com.delivery.order;

import com.delivery.common.event.EventPayload.OrderCancelled;
import com.delivery.common.event.EventPayload.OrderCreated;
import com.delivery.common.outbox.Outbox;
import com.delivery.common.web.ConflictException;
import com.delivery.common.web.NotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

@Service
public class OrderService {

    private final OrderRepository orders;
    private final Outbox outbox;
    private final Clock clock;

    OrderService(OrderRepository orders, Outbox outbox, Clock clock) {
        this.orders = orders;
        this.outbox = outbox;
        this.clock = clock;
    }

    public record Placement(Order order, boolean created) {
    }

    /**
     * Creates the order, or returns the one that an earlier request with the same key created. A client that got no
     * answer can therefore send the request again without ordering twice.
     */
    @Transactional
    public Placement place(
            String idempotencyKey, String customerId, String description, Order.Stop pickup, Order.Stop dropoff) {
        // PostgreSQL stores microseconds, so cutting here makes the first response equal to every later one.
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        Order order = new Order(
                UUID.randomUUID(), customerId, description, pickup, dropoff, OrderStatus.CREATED, null, now, now);

        if (!orders.insertIfNew(order, idempotencyKey)) {
            return new Placement(findEarlierOrder(idempotencyKey, order), false);
        }
        outbox.append(new OrderCreated(order.id(), customerId, pickup.location(), dropoff.location()));
        return new Placement(order, true);
    }

    private Order findEarlierOrder(String idempotencyKey, Order requested) {
        Order earlier = orders.findByIdempotencyKey(requested.customerId(), idempotencyKey).orElseThrow();
        if (!earlier.hasSameDetailsAs(requested)) {
            throw new ConflictException("This Idempotency-Key was already used for a different order");
        }
        return earlier;
    }

    @Transactional(readOnly = true)
    public Order get(UUID id) {
        return orders.find(id).orElseThrow(() -> new NotFoundException("Order " + id + " does not exist"));
    }

    @Transactional(readOnly = true)
    public List<Order> listForCustomer(String customerId, int limit) {
        return orders.findByCustomer(customerId, limit);
    }

    /** Cancelling an order that is already cancelled succeeds and changes nothing. */
    @Transactional
    public Order cancel(UUID id, String reason) {
        Order order = orders.findForUpdate(id)
                .orElseThrow(() -> new NotFoundException("Order " + id + " does not exist"));
        if (order.status() == OrderStatus.CANCELLED) {
            return order;
        }
        if (!order.status().isCancellable()) {
            throw new ConflictException("An order that is " + order.status() + " cannot be cancelled");
        }
        orders.updateStatus(id, OrderStatus.CANCELLED, null, clock.instant());
        outbox.append(new OrderCancelled(id, reason));
        return get(id);
    }
}
