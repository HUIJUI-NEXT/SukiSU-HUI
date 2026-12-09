package com.huijui.hcl.core.launch;

import java.util.concurrent.atomic.AtomicReference;

/** Serializes preparation that still touches process-wide native/renderer state. */
public final class LaunchCoordinator {
    private static final AtomicReference<Lease> ACTIVE = new AtomicReference<>();
    private LaunchCoordinator() { }

    public static Lease tryAcquire() {
        Lease lease = new Lease();
        return ACTIVE.compareAndSet(null, lease) ? lease : null;
    }

    public static final class Lease implements AutoCloseable {
        private Lease() { }
        @Override public void close() { ACTIVE.compareAndSet(this, null); }
    }
}
