package com.tungsten.fcl.ui.main.hex;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;
import java.net.Socket;
import java.net.SocketAddress;
import java.net.SocketException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Deterministic blocked-connect cancellation; never contacts a real endpoint or Android Looper. */
public class NetBaselineCancellationTest {
    @Test public void lastSubscriberClosesConnectionAndSkipsRemainingSamples() throws Exception {
        BlockingSocket socket = new BlockingSocket();
        AtomicInteger created = new AtomicInteger();
        NetBaseline.Measurement measurement = new NetBaseline.Measurement(1200, () -> {
            created.incrementAndGet();
            return socket;
        });
        NetBaseline.Subscription subscription = NetBaseline.measureAsync(measurement, null);
        try {
            assertTrue("Probe must enter connect", socket.entered.await(2, TimeUnit.SECONDS));
            assertTrue(NetBaseline.isMeasuring());

            subscription.cancel();

            assertTrue("Cancellation closes the active socket", socket.closed.await(1, TimeUnit.SECONDS));
            assertFalse(NetBaseline.isMeasuring());
            assertTrue(socket.returned.await(1, TimeUnit.SECONDS));
            assertEquals("Cancelled measurement must not open another sample", 1, created.get());
        } finally {
            subscription.cancel();
            socket.close();
        }
    }

    @Test public void cancellingOneSubscriberPreservesSharedMeasurement() throws Exception {
        BlockingSocket socket = new BlockingSocket();
        NetBaseline.Subscription first = NetBaseline.measureAsync(new NetBaseline.Measurement(1200, () -> socket), null);
        NetBaseline.Subscription second = null;
        try {
            assertTrue(socket.entered.await(2, TimeUnit.SECONDS));
            second = NetBaseline.measureAsync(new NetBaseline.Measurement(1200, () -> {
                throw new AssertionError("Shared subscriber must not create another measurement");
            }), null);
            first.cancel();
            assertTrue(NetBaseline.isMeasuring());
            assertEquals("Remaining subscriber owns the active connection", 1L, socket.closed.getCount());

            second.cancel();
            assertTrue(socket.closed.await(1, TimeUnit.SECONDS));
            assertFalse(NetBaseline.isMeasuring());
        } finally {
            first.cancel();
            if (second != null) second.cancel();
            socket.close();
        }
    }

    @Test public void oldCompletionCannotCancelReplacementMeasurementOrCachePartialResult() throws Exception {
        long cachedBefore = NetBaseline.getCachedAt();
        BlockingSocket oldSocket = new BlockingSocket();
        BlockingSocket nextSocket = new BlockingSocket();
        NetBaseline.Subscription previous = NetBaseline.measureAsync(new NetBaseline.Measurement(1200, () -> oldSocket), null);
        NetBaseline.Subscription replacement = null;
        try {
            assertTrue(oldSocket.entered.await(2, TimeUnit.SECONDS));
            previous.cancel();
            replacement = NetBaseline.measureAsync(new NetBaseline.Measurement(1200, () -> nextSocket), null);
            assertTrue("Replacement starts after the cancelled worker exits", nextSocket.entered.await(2, TimeUnit.SECONDS));
            previous.cancel();

            assertTrue(NetBaseline.isMeasuring());
            assertEquals(1L, nextSocket.closed.getCount());
            assertEquals("Cancelled partial result must not replace the cache", cachedBefore, NetBaseline.getCachedAt());
        } finally {
            previous.cancel();
            if (replacement != null) replacement.cancel();
            oldSocket.close();
            nextSocket.close();
        }
    }

    @Test public void cancelledBeforeStartDoesNotCreateSocket() {
        NetBaseline.Measurement measurement = new NetBaseline.Measurement(1200, () -> {
            throw new AssertionError("Cancelled probe must not create a socket");
        });
        measurement.cancel();
        assertEquals(0, measurement.measure().attempts);
    }

    private static final class BlockingSocket extends Socket {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch closed = new CountDownLatch(1);
        final CountDownLatch returned = new CountDownLatch(1);

        @Override public void connect(SocketAddress address, int timeout) throws IOException {
            entered.countDown();
            try {
                if (!closed.await(5, TimeUnit.SECONDS)) throw new IOException("Test probe was not cancelled");
                throw new SocketException("closed");
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IOException(interrupted);
            } finally {
                returned.countDown();
            }
        }

        @Override public void close() {
            closed.countDown();
        }
    }
}
