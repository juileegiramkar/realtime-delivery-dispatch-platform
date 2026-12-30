package com.delivery.testsupport;

import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Starts the whole service on a random port, connected to real PostgreSQL, Kafka and Redis containers. */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "platform.kafka.initial-backoff-ms=50",
        "dispatch.reconcile-initial-delay=1s",
        "dispatch.reconcile-interval=1s"})
@AutoConfigureRestTestClient
@Import(PlatformContainers.class)
public @interface IntegrationTest {
}
