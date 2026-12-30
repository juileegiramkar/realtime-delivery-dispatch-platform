package com.delivery.common.outbox;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;

/** The background thread that keeps moving events from the outbox table to Kafka. */
public class OutboxRelay implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);

    private final OutboxPublisher publisher;
    private final OutboxSignal signal;
    private final OutboxProperties properties;

    /** Set before the thread starts, because the thread checks it right away. */
    private volatile boolean running;
    private volatile Thread thread;

    public OutboxRelay(OutboxPublisher publisher, OutboxSignal signal, OutboxProperties properties) {
        this.publisher = publisher;
        this.signal = signal;
        this.properties = properties;
    }

    @Override
    public synchronized void start() {
        if (running) {
            return;
        }
        running = true;
        thread = Thread.ofPlatform().name("outbox-relay").daemon().start(this::run);
    }

    @Override
    public synchronized void stop() {
        if (!running) {
            return;
        }
        running = false;
        thread.interrupt();
        try {
            thread.join(properties.sendTimeout().toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    /** Whether events are really being moved, as opposed to {@link #isRunning()}, which says that they should be. */
    public boolean isAlive() {
        Thread current = thread;
        return current != null && current.isAlive();
    }

    private void run() {
        while (running) {
            try {
                signal.await(properties.pollInterval());
                publishAll();
            } catch (InterruptedException e) {
                return;
            } catch (Throwable e) {
                // Nothing may end this loop except stop(). Without it, the service would accept orders that
                // nobody ever hears about.
                if (!running) {
                    return;
                }
                log.warn("Outbox events could not be published and stay queued: {}", e.toString());
                pauseBeforeRetry();
            }
        }
    }

    private void publishAll() throws InterruptedException {
        int published;
        do {
            published = publisher.publishBatch();
        } while (published == properties.batchSize());
    }

    private void pauseBeforeRetry() {
        try {
            Thread.sleep(properties.retryDelay());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
