package com.delivery.common;

import com.delivery.common.consumer.ProcessedEvents;
import com.delivery.common.event.EventCodec;
import com.delivery.common.kafka.ConsumerErrorConfiguration;
import com.delivery.common.kafka.TopicConfiguration;
import com.delivery.common.outbox.EventTableCleanup;
import com.delivery.common.outbox.Outbox;
import com.delivery.common.outbox.OutboxHealthIndicator;
import com.delivery.common.outbox.OutboxProperties;
import com.delivery.common.outbox.OutboxPublisher;
import com.delivery.common.outbox.OutboxRelay;
import com.delivery.common.outbox.OutboxSignal;
import com.delivery.common.web.ApiExceptionHandler;
import jakarta.validation.Validator;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;

/** Gives every service that depends on this module the same event handling, without any code of its own. */
@AutoConfiguration
@EnableScheduling
@EnableConfigurationProperties(OutboxProperties.class)
@Import({TopicConfiguration.class, ConsumerErrorConfiguration.class, ApiExceptionHandler.class})
public class PlatformAutoConfiguration {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    EventCodec eventCodec(JsonMapper mapper, Validator validator) {
        return new EventCodec(mapper, validator);
    }

    @Bean
    ProcessedEvents processedEvents(JdbcClient jdbc) {
        return new ProcessedEvents(jdbc);
    }

    @Bean
    OutboxSignal outboxSignal() {
        return new OutboxSignal();
    }

    @Bean
    Outbox outbox(JdbcClient jdbc, EventCodec codec, Clock clock, OutboxSignal signal) {
        return new Outbox(jdbc, codec, clock, signal);
    }

    @Bean
    OutboxPublisher outboxPublisher(
            JdbcClient jdbc, KafkaTemplate<String, String> kafka, OutboxProperties properties) {
        return new OutboxPublisher(jdbc, kafka, properties);
    }

    @Bean
    OutboxRelay outboxRelay(OutboxPublisher publisher, OutboxSignal signal, OutboxProperties properties) {
        return new OutboxRelay(publisher, signal, properties);
    }

    @Bean
    OutboxHealthIndicator outboxHealthIndicator(OutboxRelay relay, OutboxPublisher publisher) {
        return new OutboxHealthIndicator(relay, publisher);
    }

    @Bean
    EventTableCleanup eventTableCleanup(OutboxPublisher publisher, ProcessedEvents processedEvents) {
        return new EventTableCleanup(publisher, processedEvents);
    }
}
