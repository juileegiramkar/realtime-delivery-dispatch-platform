package com.delivery.order;

import com.delivery.common.event.EventCodec;
import com.delivery.common.event.Topics;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
class DeliveryEventListener {

    private final EventCodec codec;
    private final OrderProgress progress;

    DeliveryEventListener(EventCodec codec, OrderProgress progress) {
        this.codec = codec;
        this.progress = progress;
    }

    @KafkaListener(topics = Topics.DELIVERIES)
    void onMessage(String message) {
        progress.apply(codec.decode(message));
    }
}
