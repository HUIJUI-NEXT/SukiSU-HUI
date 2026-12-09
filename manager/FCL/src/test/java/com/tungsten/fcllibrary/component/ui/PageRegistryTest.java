package com.tungsten.fcllibrary.component.ui;

import com.tungsten.fcl.ui.SelectedPageLifecycle;

import org.junit.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

public class PageRegistryTest {
    @Test
    public void recyclingOldHolderCannotUnregisterOrPauseAMovedVisiblePage() {
        PageRegistry<Object> registry = new PageRegistry<>();
        Object page = new Object();
        Object oldHolder = new Object();
        Object visibleHolder = new Object();
        AtomicInteger pauses = new AtomicInteger();
        SelectedPageLifecycle<Object> lifecycle = new SelectedPageLifecycle<>(
                ignored -> { }, ignored -> pauses.incrementAndGet());
        lifecycle.setForeground(true);
        registry.set(0, page);
        registry.bind(0, oldHolder);
        lifecycle.select(page);
        // ViewPager rebinds the same page into a newer container before retiring the old one.
        registry.bind(0, visibleHolder);
        lifecycle.remove(registry.recycle(0, oldHolder));
        assertSame(page, registry.get(0));
        assertSame(page, lifecycle.getSelected());
        assertEquals(0, pauses.get());
        lifecycle.remove(registry.recycle(0, visibleHolder));
        assertNull(registry.get(0));
        assertNull(lifecycle.getSelected());
        assertEquals(1, pauses.get());
    }

    @Test
    public void delayedOldHolderCannotRemoveANewPageAtTheSamePosition() {
        PageRegistry<Object> registry = new PageRegistry<>();
        Object oldHolder = new Object();
        Object newHolder = new Object();
        registry.set(3, new Object());
        registry.bind(3, oldHolder);
        registry.remove(3);
        Object replacement = new Object();
        registry.set(3, replacement);
        registry.bind(3, newHolder);
        assertNull(registry.recycle(3, oldHolder));
        assertSame(replacement, registry.get(3));
        assertSame(replacement, registry.recycle(3, newHolder));
    }

    @Test
    public void replacingAPageInvalidatesItsOldBindingBeforeItIsAttached() {
        PageRegistry<Object> registry = new PageRegistry<>();
        Object holder = new Object();
        registry.set(1, new Object());
        registry.bind(1, holder);
        Object replacement = new Object();
        registry.set(1, replacement);
        assertNull(registry.recycle(1, holder));
        assertSame(replacement, registry.get(1));
    }

    @Test
    public void repeatedAndUnboundRecycleAreHarmless() {
        PageRegistry<Object> registry = new PageRegistry<>();
        Object holder = new Object();
        assertNull(registry.recycle(-1, holder));
        assertNull(registry.recycle(20, holder));
        registry.set(0, new Object());
        assertNull(registry.recycle(0, null));
        registry.bind(0, holder);
        registry.recycle(0, holder);
        assertNull(registry.recycle(0, holder));
        assertEquals(0, registry.snapshot().size());
    }

    @Test
    public void pageLookupUsesIdentityAndIterationHasAStableSnapshot() {
        PageRegistry<String> registry = new PageRegistry<>();
        String first = new String("same");
        String second = new String("same");
        registry.set(0, first);
        registry.set(2, second);
        assertEquals(0, registry.indexOf(first));
        assertEquals(2, registry.indexOf(second));
        assertEquals(-1, registry.indexOf(new String("same")));
        List<String> created = registry.snapshot();
        registry.remove(0);
        registry.set(4, "other");
        assertEquals(2, created.size());
        assertSame(first, created.get(0));
        assertSame(second, created.get(1));
    }
}
