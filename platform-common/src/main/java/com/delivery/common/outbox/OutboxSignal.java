package com.delivery.common.outbox;

import java.time.Duration;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/** Lets a commit wake the relay at once instead of leaving the event until the next poll. */
public class OutboxSignal {

    private final Semaphore permits = new Semaphore(0);

    public void raise() {
        permits.release();
    }

    /** Waits until the signal is raised or the timeout passes, then clears it. */
    public void await(Duration timeout) throws InterruptedException {
        if (permits.tryAcquire(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
            permits.drainPermits();
        }
    }
}
