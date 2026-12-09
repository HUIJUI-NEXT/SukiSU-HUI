package com.mio.skin;

import java.util.Objects;
import java.util.function.Consumer;

/** Main-thread handoff: one renderer owner and at most one not-yet-started surface. */
public final class SkinRenderLifecycle<T> {
    private final Consumer<T> start;
    private final Consumer<T> stop;
    private T active;
    private T pending;
    private boolean stopping;

    public SkinRenderLifecycle(Consumer<T> start, Consumer<T> stop) {
        this.start = Objects.requireNonNull(start);
        this.stop = Objects.requireNonNull(stop);
    }

    public void request(T session) {
        Objects.requireNonNull(session);
        if (active == session || pending == session) return;
        T discarded = pending;
        pending = session;
        if (discarded != null) stop.accept(discarded);
        if (active == null) startNext();
        else stop(active);
    }

    public void stop(T session) {
        if (pending == session) {
            pending = null;
            stop.accept(session);
        } else if (active == session && !stopping) {
            stopping = true;
            stop.accept(session);
        }
    }

    /** Called only after that worker has finished all renderer and EGL access. */
    public void finished(T session) {
        if (active != session) return;
        active = null;
        stopping = false;
        startNext();
    }

    private void startNext() {
        if (pending == null) return;
        active = pending;
        pending = null;
        start.accept(active);
    }

    /** A destroyed TextureView transfers release to its worker until EGL teardown finishes. */
    public static final class SurfaceLease {
        private final Runnable release;
        private boolean started;
        private boolean finished;
        private boolean destroyed;
        private boolean released;

        public SurfaceLease(Runnable release) {
            this.release = Objects.requireNonNull(release);
        }

        public synchronized boolean tryStart() {
            if (started || destroyed) return false;
            started = true;
            return true;
        }

        public void destroyed() {
            boolean releaseNow;
            synchronized (this) {
                destroyed = true;
                releaseNow = claimRelease();
            }
            if (releaseNow) release.run();
        }

        public void finished() {
            boolean releaseNow;
            synchronized (this) {
                finished = true;
                releaseNow = claimRelease();
            }
            if (releaseNow) release.run();
        }

        private boolean claimRelease() {
            if (released || !destroyed || started && !finished) return false;
            released = true;
            return true;
        }
    }
}
