package com.tungsten.fcl.ui;

import java.util.Objects;
import java.util.function.Consumer;

/** Main-thread lifecycle for the selected page; attached/preloaded pages stay paused. */
public final class SelectedPageLifecycle<T> {
    private final Consumer<T> resume;
    private final Consumer<T> pause;
    private T selected;
    private boolean foreground;

    public SelectedPageLifecycle(Consumer<T> resume, Consumer<T> pause) {
        this.resume = Objects.requireNonNull(resume);
        this.pause = Objects.requireNonNull(pause);
    }

    public T getSelected() {
        return selected;
    }

    public void select(T page) {
        if (selected == page) return;
        T previous = selected;
        selected = page;
        if (!foreground) return;
        if (previous != null) pause.accept(previous);
        if (selected != null) resume.accept(selected);
    }

    public void setForeground(boolean foreground) {
        if (this.foreground == foreground) return;
        this.foreground = foreground;
        if (selected != null) {
            if (foreground) resume.accept(selected);
            else pause.accept(selected);
        }
    }

    public void remove(T page) {
        if (selected == page) select(null);
    }
}
