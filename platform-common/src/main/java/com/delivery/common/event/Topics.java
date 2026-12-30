package com.delivery.common.event;

public final class Topics {

    /** Keyed by order id. Produced by order-service. */
    public static final String ORDERS = "orders.events";

    /** Keyed by driver id. Produced by driver-service. */
    public static final String DRIVERS = "drivers.events";

    /** Keyed by order id. Produced by dispatch-service. */
    public static final String DELIVERIES = "deliveries.events";

    private Topics() {
    }

    /** Each consumer group has its own dead-letter topic, so one group's failures never reach another's. */
    public static String deadLetter(String topic, String consumerGroup) {
        return topic + "." + consumerGroup + ".dlt";
    }
}
