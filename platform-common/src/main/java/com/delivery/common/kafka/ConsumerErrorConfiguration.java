package com.delivery.common.kafka;

import com.delivery.common.event.InvalidEventException;
import com.delivery.common.event.Topics;
import io.micrometer.core.instrument.MeterRegistry;
import org.apache.kafka.common.TopicPartition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.ExponentialBackOffWithMaxRetries;

/**
 * What happens when a listener throws: the record is retried with growing pauses, and if it still fails it is moved
 * to the group's dead-letter topic so that the records behind it can go on. An event that breaks the contract skips
 * the retries, because trying again cannot fix it.
 */
@Configuration(proxyBeanMethods = false)
public class ConsumerErrorConfiguration {

    private static final Logger log = LoggerFactory.getLogger(ConsumerErrorConfiguration.class);

    private static final int LET_THE_PRODUCER_CHOOSE = -1;

    @Bean
    DefaultErrorHandler kafkaErrorHandler(
            KafkaTemplate<String, String> kafka,
            MeterRegistry meters,
            @Value("${spring.kafka.consumer.group-id}") String group,
            @Value("${platform.kafka.max-retries:4}") int maxRetries,
            @Value("${platform.kafka.initial-backoff-ms:200}") long initialBackoffMs) {
        var recoverer = new DeadLetterPublishingRecoverer(kafka, (record, exception) -> {
            log.error("Moving {}-{}@{} to the dead-letter topic: {}",
                    record.topic(), record.partition(), record.offset(), rootMessage(exception));
            meters.counter("platform.events.dead.lettered", "topic", record.topic()).increment();
            return new TopicPartition(Topics.deadLetter(record.topic(), group), LET_THE_PRODUCER_CHOOSE);
        });

        var backOff = new ExponentialBackOffWithMaxRetries(maxRetries);
        backOff.setInitialInterval(initialBackoffMs);
        backOff.setMultiplier(3);
        backOff.setMaxInterval(10_000);

        var handler = new DefaultErrorHandler(recoverer, backOff);
        handler.addNotRetryableExceptions(InvalidEventException.class);
        return handler;
    }

    private static String rootMessage(Throwable exception) {
        Throwable root = exception;
        while (root.getCause() != null) {
            root = root.getCause();
        }
        return root.getClass().getSimpleName() + ": " + root.getMessage();
    }
}
