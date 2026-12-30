package com.delivery.dispatch;

import com.delivery.common.event.Topics;
import com.delivery.dispatch.Dispatch.Status;
import com.delivery.testsupport.EventBus;
import com.delivery.testsupport.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.RestTestClient;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@IntegrationTest
class DispatchResilienceIT {

    @Autowired
    RestTestClient http;
    @Autowired
    EventBus bus;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    StringRedisTemplate redis;
    @Autowired
    DriverPool pool;
    @Autowired
    DispatchEngine engine;
    @Autowired
    DispatchRepository dispatches;

    DispatchScenario scenario;

    @BeforeEach
    void setUp() {
        scenario = new DispatchScenario(http, bus);
        bus.record(Topics.DELIVERIES);
    }

    @Test
    void ordersRacingForTheSameDriversNeverShareOne() throws Exception {
        int driverCount = 40;
        int orderCount = 60;
        IntStream.range(0, driverCount).forEach(i -> scenario.driverOnlineAt(100 + i));
        awaitInPool(driverCount);
        List<UUID> orders = pendingOrders(orderCount);

        // Two threads per order, as if two replicas worked on the same order at the same time.
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            Stream.concat(orders.stream(), orders.stream())
                    .forEach(order -> executor.submit(() -> engine.tryAssign(order)));
            executor.shutdown();
            assertThat(executor.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
        }

        // Orders that lost every race are picked up by the sweep.
        await().atMost(Duration.ofSeconds(20)).until(() -> assignedDrivers(orders).size() == driverCount);
        assertThat(assignedDrivers(orders)).doesNotHaveDuplicates();
        assertThat(orders.stream().filter(id -> scenario.get(id).status() == Status.PENDING))
                .hasSize(orderCount - driverCount);
    }

    @Test
    void poolIsRebuiltAfterRedisLosesItsData() {
        UUID driver = scenario.driverOnlineAt(100);
        awaitInPool(1);

        redis.execute((org.springframework.data.redis.core.RedisCallback<Void>) connection -> {
            connection.serverCommands().flushAll();
            return null;
        });

        awaitInPool(1);
        UUID order = scenario.newOrder();
        assertThat(scenario.awaitStatus(order, Status.ASSIGNED).driverId()).isEqualTo(driver);
    }

    @Test
    void databaseStopsADoubleAssignmentWhenRedisIsWrong() {
        UUID driver = scenario.driverOnlineAt(100);
        awaitInPool(1);
        UUID first = scenario.newOrder();
        scenario.awaitStatus(first, Status.ASSIGNED);
        List<UUID> second = pendingOrders(1);

        // Put the busy driver back into the pool by hand, as a lost claim would.
        pool.dropClaim(driver, first);
        pool.add(driver, scenario.pointAt(100), Instant.now());
        engine.tryAssign(second.getFirst());

        assertThat(scenario.get(second.getFirst()).status()).isEqualTo(Status.PENDING);
        assertThat(scenario.get(first).driverId()).isEqualTo(driver);
        awaitInPool(0);
    }

    private List<UUID> pendingOrders(int count) {
        Instant now = Instant.now();
        return Stream.generate(UUID::randomUUID).limit(count)
                .peek(id -> dispatches.insertPending(
                        id, scenario.pointAt(0), now, now.plusSeconds(2), now.plusSeconds(600)))
                .toList();
    }

    private List<UUID> assignedDrivers(List<UUID> orders) {
        return jdbc.sql("SELECT driver_id FROM dispatches WHERE order_id IN (:ids) AND status = 'ASSIGNED'")
                .param("ids", orders)
                .query(UUID.class)
                .list();
    }

    private void awaitInPool(int drivers) {
        await().atMost(Duration.ofSeconds(15))
                .until(() -> pool.nearest(scenario.pointAt(0), 10, 100).size() == drivers);
    }
}
