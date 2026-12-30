package com.delivery.order;

import com.delivery.common.event.EventPayload.OrderCreated;
import com.delivery.common.event.EventPayload.DeliveryPickedUp;
import com.delivery.common.event.Topics;
import com.delivery.testsupport.EventBus;
import com.delivery.testsupport.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.TransientDataAccessResourceException;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.kafka.KafkaContainer;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@IntegrationTest
class FailureHandlingIT {

    private static final UUID DRIVER = UUID.randomUUID();

    @Autowired
    RestTestClient http;
    @Autowired
    EventBus bus;
    @Autowired
    KafkaContainer kafka;
    @MockitoSpyBean
    OrderProgress progress;

    OrderRequests orders;

    @BeforeEach
    void setUp() {
        orders = new OrderRequests(http);
        bus.record(Topics.ORDERS);
    }

    @Test
    void temporaryFailureIsRetriedUntilItSucceeds() {
        UUID id = orders.create().id();
        doThrow(new TransientDataAccessResourceException("database is restarting"))
                .doThrow(new TransientDataAccessResourceException("database is restarting"))
                .doCallRealMethod()
                .when(progress).apply(argThat(event -> event != null && event.payload().aggregateId().equals(id)));

        bus.send(new DeliveryPickedUp(id, DRIVER));

        await().atMost(Duration.ofSeconds(15))
                .untilAsserted(() -> assertThat(orders.get(id).status()).isEqualTo(OrderStatus.PICKED_UP));
        verify(progress, times(3)).apply(argThat(event -> event.payload().aggregateId().equals(id)));
    }

    @Test
    void lastingFailureEndsInTheDeadLetterTopic() {
        UUID id = orders.create().id();
        doThrow(new IllegalStateException("bug"))
                .when(progress).apply(argThat(event -> event != null && event.payload().aggregateId().equals(id)));

        bus.send(new DeliveryPickedUp(id, DRIVER));

        bus.awaitRecord(Topics.deadLetter(Topics.DELIVERIES, "order-service"), id.toString());
        verify(progress, times(5)).apply(argThat(event -> event.payload().aggregateId().equals(id)));
    }

    @Test
    void ordersAreAcceptedWhileKafkaIsDownAndPublishedAfterwards() throws Exception {
        var docker = DockerClientFactory.instance().client();
        UUID id;
        docker.pauseContainerCmd(kafka.getContainerId()).exec();
        try {
            id = orders.create().id();
            Thread.sleep(Duration.ofSeconds(2));
            assertThat(bus.events(OrderCreated.class, id)).isEmpty();
        } finally {
            docker.unpauseContainerCmd(kafka.getContainerId()).exec();
        }

        bus.awaitEvent(OrderCreated.class, id);
    }
}
