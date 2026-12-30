package com.delivery.dispatch;

import com.delivery.common.event.GeoPoint;
import com.delivery.dispatch.Assignments.Result;
import com.delivery.dispatch.DriverPool.Candidate;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.TransientDataAccessResourceException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class DispatchEngineTest {

    private static final Instant NOW = Instant.parse("2026-01-15T10:00:00Z");
    private static final UUID ORDER = UUID.randomUUID();
    private static final Candidate NEAR = new Candidate(UUID.randomUUID(), 100);
    private static final Candidate FAR = new Candidate(UUID.randomUUID(), 900);

    @Mock
    DispatchRepository dispatches;
    @Mock
    DriverPool pool;
    @Mock
    DriverRoster roster;
    @Mock
    Assignments assignments;

    SimpleMeterRegistry meters = new SimpleMeterRegistry();
    DispatchEngine engine;

    @BeforeEach
    void setUp() {
        var properties = new DispatchProperties(10, 10, Duration.ofMinutes(10), Duration.ofMinutes(10),
                Duration.ofSeconds(30), Duration.ofSeconds(2), Duration.ofSeconds(30));
        engine = new DispatchEngine(dispatches, pool, roster, assignments, properties,
                Clock.fixed(NOW, ZoneOffset.UTC), meters);
        orderIs(Dispatch.Status.PENDING);
        when(pool.nearest(any(), anyDouble(), anyInt())).thenReturn(List.of(NEAR, FAR));
        when(pool.claim(any(), any(), any(), any())).thenReturn(true);
        when(assignments.save(any(), any(), any())).thenReturn(Result.ASSIGNED);
    }

    @Test
    void takesTheNearestDriverAndMeasuresTheWait() {
        assertThat(engine.tryAssign(ORDER)).isTrue();

        verify(assignments).save(ORDER, NEAR, NOW);
        verify(pool, never()).claim(eq(FAR.driverId()), any(), any(), any());
        assertThat(meters.get("dispatch.assignment.latency").timer().totalTime(java.util.concurrent.TimeUnit.SECONDS))
                .isEqualTo(3);
    }

    @Test
    void movesOnWhenAnotherOrderClaimedTheDriverFirst() {
        when(pool.claim(eq(NEAR.driverId()), any(), any(), any())).thenReturn(false);

        assertThat(engine.tryAssign(ORDER)).isTrue();

        verify(assignments).save(ORDER, FAR, NOW);
        assertThat(meters.get("dispatch.claims.lost").counter().count()).isEqualTo(1);
    }

    @Test
    void movesOnWhenTheDatabaseSaysTheDriverIsBusy() {
        when(assignments.save(ORDER, NEAR, NOW)).thenThrow(new DuplicateKeyException("one active order per driver"));

        assertThat(engine.tryAssign(ORDER)).isTrue();

        verify(pool).dropClaim(NEAR.driverId(), ORDER);
        verify(assignments).save(ORDER, FAR, NOW);
    }

    @Test
    void returnsTheDriverWhenTheOrderIsGone() {
        when(assignments.save(ORDER, NEAR, NOW)).thenReturn(Result.ORDER_NOT_WAITING);

        assertThat(engine.tryAssign(ORDER)).isFalse();

        verify(roster).release(NEAR.driverId(), ORDER);
        verify(assignments, never()).save(ORDER, FAR, NOW);
    }

    @Test
    void returnsTheDriverWhenTheDatabaseFails() {
        when(assignments.save(ORDER, NEAR, NOW)).thenThrow(new TransientDataAccessResourceException("down"));

        assertThatThrownBy(() -> engine.tryAssign(ORDER)).isInstanceOf(TransientDataAccessResourceException.class);

        verify(roster).release(NEAR.driverId(), ORDER);
    }

    @Test
    void searchesAgainWhenEveryCandidateWasTaken() {
        Candidate next = new Candidate(UUID.randomUUID(), 1500);
        when(pool.nearest(any(), anyDouble(), anyInt())).thenReturn(List.of(NEAR, FAR), List.of(next));
        when(pool.claim(eq(NEAR.driverId()), any(), any(), any())).thenReturn(false);
        when(pool.claim(eq(FAR.driverId()), any(), any(), any())).thenReturn(false);

        assertThat(engine.tryAssign(ORDER)).isTrue();

        verify(assignments).save(ORDER, next, NOW);
    }

    @Test
    void reportsWhenNobodyIsNear() {
        when(pool.nearest(any(), anyDouble(), anyInt())).thenReturn(List.of());

        assertThat(engine.tryAssign(ORDER)).isFalse();
    }

    @Test
    void leavesACancelledOrderAlone() {
        orderIs(Dispatch.Status.CANCELLED);

        assertThat(engine.tryAssign(ORDER)).isFalse();

        verifyNoInteractions(pool, assignments);
    }

    private void orderIs(Dispatch.Status status) {
        when(dispatches.find(ORDER)).thenReturn(Optional.of(new Dispatch(
                ORDER, status, new GeoPoint(37.79, -122.39), null, null, 0, NOW.minusSeconds(3), null, null, null)));
    }
}
