package com.tungsten.fcl.ui;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

public class SelectedPageLifecycleTest {
    private final List<String> events = new ArrayList<>();
    private final SelectedPageLifecycle<String> lifecycle = new SelectedPageLifecycle<>(
            page -> events.add("resume:" + page), page -> events.add("pause:" + page));

    @Test
    public void enteringAnotherPagePausesThePreviousPageFirst() {
        lifecycle.setForeground(true);
        lifecycle.select("home");
        lifecycle.select("downloads");
        assertEquals(Arrays.asList("resume:home", "pause:home", "resume:downloads"), events);
    }

    @Test
    public void hostResumeDoesNotWakeAnUnselectedAttachedPage() {
        lifecycle.setForeground(true);
        lifecycle.select("home");
        lifecycle.select("settings");
        lifecycle.setForeground(false);
        lifecycle.setForeground(true);
        assertEquals(Arrays.asList("resume:home", "pause:home", "resume:settings",
                "pause:settings", "resume:settings"), events);
    }

    @Test
    public void pagesCreatedOrSelectedWhileBackgroundedWaitForResume() {
        lifecycle.select("home");
        lifecycle.select("settings");
        assertEquals(0, events.size());
        lifecycle.setForeground(true);
        assertEquals(Arrays.asList("resume:settings"), events);
    }

    @Test
    public void duplicatePageAndHostCallbacksAreIdempotent() {
        lifecycle.setForeground(true);
        lifecycle.select("home");
        lifecycle.select("home");
        lifecycle.setForeground(true);
        lifecycle.setForeground(false);
        lifecycle.setForeground(false);
        assertEquals(Arrays.asList("resume:home", "pause:home"), events);
    }

    @Test
    public void recyclingAnInactivePageDoesNotPauseTheCurrentPage() {
        lifecycle.setForeground(true);
        lifecycle.select("home");
        lifecycle.select("downloads");
        lifecycle.remove("home");
        assertEquals("downloads", lifecycle.getSelected());
        assertEquals(3, events.size());
    }

    @Test
    public void recyclingTheSelectedPagePreventsResumingAStaleView() {
        lifecycle.setForeground(true);
        lifecycle.select("home");
        lifecycle.remove("home");
        lifecycle.setForeground(false);
        lifecycle.setForeground(true);
        assertNull(lifecycle.getSelected());
        assertEquals(Arrays.asList("resume:home", "pause:home"), events);
    }

    @Test
    public void lifecycleTracksViewIdentityRatherThanEquals() {
        String oldPage = new String("home");
        String newPage = new String("home");
        lifecycle.setForeground(true);
        lifecycle.select(oldPage);
        lifecycle.select(newPage);
        lifecycle.remove(oldPage);
        assertSame(newPage, lifecycle.getSelected());
        assertEquals(Arrays.asList("resume:home", "pause:home", "resume:home"), events);
    }
}
