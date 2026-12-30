package com.delivery.common.kafka;

import com.delivery.common.event.Topics;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaAdmin;

/** Creates the topics on startup. Services that share a topic all declare it the same way, so start order is free. */
@Configuration(proxyBeanMethods = false)
public class TopicConfiguration {

    @Bean
    KafkaAdmin.NewTopics platformTopics(
            @Value("${platform.kafka.partitions:6}") int partitions,
            @Value("${platform.kafka.replicas:1}") int replicas) {
        return new KafkaAdmin.NewTopics(
                TopicBuilder.name(Topics.ORDERS).partitions(partitions).replicas(replicas).build(),
                TopicBuilder.name(Topics.DRIVERS).partitions(partitions).replicas(replicas).build(),
                TopicBuilder.name(Topics.DELIVERIES).partitions(partitions).replicas(replicas).build());
    }
}
