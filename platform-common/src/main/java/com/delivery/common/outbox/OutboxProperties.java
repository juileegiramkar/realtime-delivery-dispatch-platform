package com.delivery.common.outbox;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * @param pollInterval how often to look for unpublished events when no commit has raised the signal
 * @param retryDelay   how long to wait after Kafka could not be reached
 */
@ConfigurationProperties("platform.outbox")
public record OutboxProperties(
        @DefaultValue("200") int batchSize,
        @DefaultValue("500ms") Duration pollInterval,
        @DefaultValue("2s") Duration retryDelay,
        @DefaultValue("15s") Duration sendTimeout) {
}
