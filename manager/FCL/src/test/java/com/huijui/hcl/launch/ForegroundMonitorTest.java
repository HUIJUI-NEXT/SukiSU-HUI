package com.huijui.hcl.launch;

import org.junit.Test;

import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class ForegroundMonitorTest {
    @Test
    public void queuedUiWorkCannotUpdateAPausedView() throws Exception {
        BlockingQueue<Runnable> ui = new LinkedBlockingQueue<>();
        AtomicInteger published = new AtomicInteger();
        try (ForegroundMonitor<Integer> monitor = new ForegroundMonitor<>(ui::add)) {
            monitor.start(() -> 7, published::set);
            Runnable stale = next(ui);
            monitor.stop();
            stale.run();
            assertEquals(0, published.get());
        }
    }

    @Test
    public void rapidOffOnDiscardsThePreviousGeneration() throws Exception {
        BlockingQueue<Runnable> ui = new LinkedBlockingQueue<>();
        AtomicInteger published = new AtomicInteger();
        try (ForegroundMonitor<Integer> monitor = new ForegroundMonitor<>(ui::add)) {
            monitor.start(() -> 1, published::set);
            Runnable old = next(ui);
            monitor.stop();
            monitor.start(() -> 2, published::set);
            Runnable current = next(ui);
            old.run();
            assertEquals(0, published.get());
            current.run();
            assertEquals(2, published.get());
        }
    }

    @Test
    public void repeatedStartKeepsTheExistingSampler() throws Exception {
        BlockingQueue<Runnable> ui = new LinkedBlockingQueue<>();
        AtomicInteger published = new AtomicInteger();
        AtomicInteger duplicateSamples = new AtomicInteger();
        try (ForegroundMonitor<Integer> monitor = new ForegroundMonitor<>(ui::add)) {
            monitor.start(() -> 1, published::set);
            monitor.start(duplicateSamples::incrementAndGet, ignored -> fail("Duplicate publisher"));
            next(ui).run();
            assertEquals(1, published.get());
            assertEquals(0, duplicateSamples.get());
        }
    }

    @Test
    public void aSlowUiReceivesOnlyTheLatestSample() throws Exception {
        BlockingQueue<Runnable> ui = new LinkedBlockingQueue<>();
        AtomicInteger samples = new AtomicInteger();
        AtomicInteger published = new AtomicInteger();
        CountDownLatch thirdSample = new CountDownLatch(1);
        try (ForegroundMonitor<Integer> monitor = new ForegroundMonitor<>(ui::add)) {
            monitor.start(() -> {
                int value = samples.incrementAndGet();
                if (value == 3) {
                    // Reaching a new periodic invocation means the previous result has
                    // already been coalesced; hold this invocation outside the monitor.
                    thirdSample.countDown();
                    try { new CountDownLatch(1).await(); }
                    catch (InterruptedException expected) { Thread.currentThread().interrupt(); }
                }
                return value;
            }, published::set);
            Runnable delivery = next(ui);
            assertTrue("Second sample completed", thirdSample.await(4, TimeUnit.SECONDS));
            delivery.run();
            assertEquals(2, published.get());
            assertTrue("Only one pending UI callback", ui.isEmpty());
        }
    }

    @Test
    public void stoppingInterruptsInflightWorkAndNeverPublishesItsLateResult() throws Exception {
        BlockingQueue<Runnable> ui = new LinkedBlockingQueue<>();
        CountDownLatch sampling = new CountDownLatch(1);
        CountDownLatch interrupted = new CountDownLatch(1);
        AtomicInteger published = new AtomicInteger();
        try (ForegroundMonitor<Integer> monitor = new ForegroundMonitor<>(ui::add)) {
            monitor.start(() -> {
                sampling.countDown();
                try {
                    new CountDownLatch(1).await();
                    throw new AssertionError("Sampler should be interrupted");
                } catch (InterruptedException expected) {
                    interrupted.countDown();
                    return 1;
                }
            }, published::set);
            assertTrue("Sampler started", sampling.await(3, TimeUnit.SECONDS));
            monitor.stop();
            monitor.start(() -> 2, published::set);
            assertTrue("Stopped sampler interrupted", interrupted.await(3, TimeUnit.SECONDS));
            next(ui).run();
            assertEquals(2, published.get());
            assertTrue(ui.isEmpty());
        }
    }

    @Test
    public void destructionDiscardsPendingUiAndPermanentlyClosesTheMonitor() throws Exception {
        BlockingQueue<Runnable> ui = new LinkedBlockingQueue<>();
        AtomicInteger published = new AtomicInteger();
        ForegroundMonitor<Integer> monitor = new ForegroundMonitor<>(ui::add);
        monitor.start(() -> 1, published::set);
        Runnable stale = next(ui);
        monitor.close();
        monitor.close();
        stale.run();
        assertEquals(0, published.get());
        try {
            monitor.start(() -> 2, published::set);
            fail("A destroyed monitor cannot restart");
        } catch (IllegalStateException expected) { }
    }

    @Test
    public void aFailedProbeDoesNotPermanentlyDisableLaterSamples() throws Exception {
        BlockingQueue<Runnable> ui = new LinkedBlockingQueue<>();
        AtomicInteger probes = new AtomicInteger();
        AtomicInteger published = new AtomicInteger();
        try (ForegroundMonitor<Integer> monitor = new ForegroundMonitor<>(ui::add)) {
            monitor.start(() -> {
                if (probes.incrementAndGet() == 1) throw new IllegalStateException("memory probe failed");
                return 7;
            }, published::set);
            next(ui).run();
            assertEquals(7, published.get());
            assertTrue("Sampler recovered without stop/start", probes.get() >= 2);
        }
    }

    @Test
    public void aNativeLinkFailureDoesNotTerminateTheOverlayWorker() throws Exception {
        BlockingQueue<Runnable> ui = new LinkedBlockingQueue<>();
        AtomicInteger probes = new AtomicInteger();
        AtomicInteger published = new AtomicInteger();
        try (ForegroundMonitor<Integer> monitor = new ForegroundMonitor<>(ui::add)) {
            monitor.start(() -> {
                if (probes.incrementAndGet() == 1) throw new UnsatisfiedLinkError("native probe unavailable");
                return 9;
            }, published::set);
            next(ui).run();
            assertEquals(9, published.get());
        }
    }

    @Test
    public void rejectedUiDeliveryReleasesTheQueueAndSamplingRecovers() throws Exception {
        BlockingQueue<Runnable> ui = new LinkedBlockingQueue<>();
        AtomicInteger deliveries = new AtomicInteger();
        AtomicInteger published = new AtomicInteger();
        try (ForegroundMonitor<Integer> monitor = new ForegroundMonitor<>(command -> {
            if (deliveries.incrementAndGet() == 1) throw new RejectedExecutionException("UI queue unavailable");
            ui.add(command);
        })) {
            monitor.start(() -> 11, published::set);
            next(ui).run();
            assertEquals(11, published.get());
            assertTrue("Another UI delivery attempted", deliveries.get() >= 2);
        }
    }

    @Test
    public void aPublisherFailureCannotCrashTheUiOrStopLaterUpdates() throws Exception {
        BlockingQueue<Runnable> ui = new LinkedBlockingQueue<>();
        AtomicInteger deliveries = new AtomicInteger();
        AtomicInteger published = new AtomicInteger();
        try (ForegroundMonitor<Integer> monitor = new ForegroundMonitor<>(ui::add)) {
            monitor.start(() -> 13, value -> {
                if (deliveries.incrementAndGet() == 1) throw new IllegalStateException("view unavailable");
                published.set(value);
            });
            next(ui).run();
            next(ui).run();
            assertEquals(13, published.get());
        }
    }

    private static Runnable next(BlockingQueue<Runnable> queue) throws Exception {
        Runnable result = queue.poll(3, TimeUnit.SECONDS);
        assertNotNull("UI delivery", result);
        return result;
    }
}
