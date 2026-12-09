package com.huijui.hcl.launch;

import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/** A foreground-only sampler with one worker and at most one pending UI delivery. */
public final class ForegroundMonitor<T> implements AutoCloseable {
    private static final Logger LOG = Logger.getLogger(ForegroundMonitor.class.getName());
    private final Executor ui;
    private final ScheduledThreadPoolExecutor worker;
    private ScheduledFuture<?> task;
    private long generation;
    private boolean deliveryQueued;
    private boolean closed;
    private T latest;

    public ForegroundMonitor(Executor ui) {
        this.ui = Objects.requireNonNull(ui, "UI executor");
        worker = new ScheduledThreadPoolExecutor(1, runnable -> {
            Thread thread = new Thread(runnable, "HCL-Game-Overlay");
            thread.setDaemon(true);
            return thread;
        });
        worker.setRemoveOnCancelPolicy(true);
        worker.setKeepAliveTime(1, TimeUnit.SECONDS);
        worker.allowCoreThreadTimeOut(true);
        worker.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
    }

    /** Repeated starts are idempotent. Stop first when the enabled statistics change. */
    public synchronized void start(Supplier<T> sample, Consumer<T> publish) {
        if (closed) throw new IllegalStateException("Monitor is closed");
        if (task != null) return;
        Objects.requireNonNull(sample, "Sampler");
        Objects.requireNonNull(publish, "Publisher");
        long token = ++generation;
        AtomicBoolean failureReported = new AtomicBoolean();
        task = worker.scheduleWithFixedDelay(() -> {
            T value;
            try {
                value = sample.get();
            } catch (RuntimeException | LinkageError unavailable) {
                reportFailure(failureReported, unavailable);
                return; // An individual probe must not cancel the periodic ScheduledFuture.
            }
            synchronized (this) {
                if (token != generation || task == null) return;
                latest = value;
                if (deliveryQueued) return;
                deliveryQueued = true;
            }
            try {
                ui.execute(() -> {
                    synchronized (this) {
                        if (token != generation || task == null) return;
                        deliveryQueued = false;
                        T current = latest;
                        latest = null;
                        try {
                            publish.accept(current);
                            failureReported.set(false);
                        } catch (RuntimeException | LinkageError unavailable) {
                            reportFailure(failureReported, unavailable);
                        }
                    }
                });
            } catch (RuntimeException | LinkageError unavailable) {
                synchronized (this) {
                    if (token == generation) {
                        deliveryQueued = false;
                        latest = null;
                    }
                }
                reportFailure(failureReported, unavailable);
            }
        }, 0, 1, TimeUnit.SECONDS);
    }

    private static void reportFailure(AtomicBoolean reported, Throwable failure) {
        // One diagnostic per failure streak, rather than a new stack trace every second.
        if (reported.compareAndSet(false, true)) {
            LOG.log(Level.WARNING, "Game overlay sampling temporarily unavailable", failure);
        }
    }

    /** Invalidate both an in-flight sample and UI work already queued before pausing. */
    public synchronized void stop() {
        generation++;
        if (task != null) task.cancel(true);
        task = null;
        deliveryQueued = false;
        latest = null;
    }

    @Override
    public synchronized void close() {
        if (closed) return;
        closed = true;
        stop();
        worker.shutdownNow();
    }
}
