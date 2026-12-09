package com.huijui.hcl.core.launch;

import java.util.concurrent.atomic.AtomicReference;

/** A bridge is single-use; native and Java exit paths share one terminal transition. */
public final class LaunchLifecycle {
    private enum State { NEW, RUNNING, EXITED }
    private final AtomicReference<State> state = new AtomicReference<>(State.NEW);

    public boolean tryStart() {
        return state.compareAndSet(State.NEW, State.RUNNING);
    }

    public boolean tryExit() {
        return state.getAndSet(State.EXITED) != State.EXITED;
    }

    public boolean isExited() {
        return state.get() == State.EXITED;
    }

    public boolean isNew() {
        return state.get() == State.NEW;
    }
}
