package com.mio.skin;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Deterministic ownership/scheduling regressions; these do not exercise a device EGL driver. */
public class SkinRenderLifecycleTest {
    @Test
    public void aBlockedOldWorkerMustFinishBeforeTheNewSurfaceStarts() {
        List<String> events = new ArrayList<>();
        SkinRenderLifecycle<String> lifecycle = new SkinRenderLifecycle<>(
                session -> events.add("start:" + session), session -> events.add("stop:" + session));
        lifecycle.request("old");
        lifecycle.stop("old");
        lifecycle.request("new");
        assertEquals(Arrays.asList("start:old", "stop:old"), events);
        lifecycle.finished("old");
        assertEquals(Arrays.asList("start:old", "stop:old", "start:new"), events);
        lifecycle.finished("old");
        lifecycle.stop("new");
        assertEquals(Arrays.asList("start:old", "stop:old", "start:new", "stop:new"), events);
    }

    @Test
    public void rapidRecreationKeepsOnlyTheNewestPendingSurface() {
        List<String> started = new ArrayList<>();
        List<String> stopped = new ArrayList<>();
        SkinRenderLifecycle<String> lifecycle = new SkinRenderLifecycle<>(started::add, stopped::add);
        lifecycle.request("old");
        lifecycle.request("intermediate");
        lifecycle.request("newest");
        assertEquals(Arrays.asList("old"), started);
        assertEquals(Arrays.asList("old", "intermediate"), stopped);
        lifecycle.finished("old");
        assertEquals(Arrays.asList("old", "newest"), started);
    }

    @Test
    public void destroyingThePendingSurfacePreventsItFromStarting() {
        List<String> started = new ArrayList<>();
        List<String> stopped = new ArrayList<>();
        SkinRenderLifecycle<String> lifecycle = new SkinRenderLifecycle<>(started::add, stopped::add);
        lifecycle.request("old");
        lifecycle.request("pending");
        lifecycle.stop("pending");
        lifecycle.finished("old");
        assertEquals(Arrays.asList("old"), started);
        assertEquals(Arrays.asList("old", "pending"), stopped);
        lifecycle.request("later");
        assertEquals(Arrays.asList("old", "later"), started);
    }

    @Test
    public void failedInitializationDoesNotReleaseAFrameworkOwnedSurfaceEarly() {
        AtomicInteger releases = new AtomicInteger();
        SkinRenderLifecycle.SurfaceLease lease = new SkinRenderLifecycle.SurfaceLease(releases::incrementAndGet);
        assertTrue(lease.tryStart());
        lease.finished();
        assertEquals(0, releases.get());
        lease.destroyed();
        lease.destroyed();
        lease.finished();
        assertEquals(1, releases.get());
    }

    @Test
    public void destroyingAnUnstartedSurfaceReleasesItAndForbidsStartup() {
        AtomicInteger releases = new AtomicInteger();
        SkinRenderLifecycle.SurfaceLease lease = new SkinRenderLifecycle.SurfaceLease(releases::incrementAndGet);
        lease.destroyed();
        assertEquals(1, releases.get());
        assertFalse(lease.tryStart());
        lease.finished();
        assertEquals(1, releases.get());
    }

    @Test
    public void surfaceReleaseWaitsForTheWorkerWithoutBlockingTheUi() throws Exception {
        AtomicInteger releases = new AtomicInteger();
        SkinRenderLifecycle.SurfaceLease lease = new SkinRenderLifecycle.SurfaceLease(releases::incrementAndGet);
        assertTrue(lease.tryStart());
        CountDownLatch blocked = new CountDownLatch(1);
        CountDownLatch allowCleanup = new CountDownLatch(1);
        Thread worker = new Thread(() -> {
            blocked.countDown();
            try { allowCleanup.await(); }
            catch (InterruptedException error) { Thread.currentThread().interrupt(); }
            finally { lease.finished(); }
        });
        worker.start();
        try {
            assertTrue(blocked.await(2, TimeUnit.SECONDS));
            lease.destroyed();
            assertEquals(0, releases.get());
            assertTrue(worker.isAlive());
        } finally {
            allowCleanup.countDown();
            worker.join(2000);
        }
        assertFalse(worker.isAlive());
        assertEquals(1, releases.get());
    }

    @Test
    public void surfaceDestroyAndWorkerFinishRaceStillReleaseExactlyOnce() throws Exception {
        for (int i = 0; i < 100; i++) {
            AtomicInteger releases = new AtomicInteger();
            SkinRenderLifecycle.SurfaceLease lease = new SkinRenderLifecycle.SurfaceLease(releases::incrementAndGet);
            assertTrue(lease.tryStart());
            CountDownLatch start = new CountDownLatch(1);
            Thread finish = new Thread(() -> {
                try { start.await(); }
                catch (InterruptedException error) { Thread.currentThread().interrupt(); }
                lease.finished();
            });
            finish.start();
            start.countDown();
            lease.destroyed();
            finish.join(2000);
            assertFalse(finish.isAlive());
            assertEquals(1, releases.get());
        }
    }
}
