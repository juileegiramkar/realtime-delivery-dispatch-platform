package com.delivery.driver;

import com.delivery.common.event.EventCodec;
import com.delivery.common.event.Topics;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
class DeliveryEventListener {

    private final EventCodec codec;
    private final DriverWorkload workload;

    DeliveryEventListener(EventCodec codec, DriverWorkload workload) {
        this.codec = codec;
        this.workload = workload;
    }

    @KafkaListener(topics = Topics.DELIVERIES)
    void onMessage(String message) {
        workload.apply(codec.decode(message));
    }
}
