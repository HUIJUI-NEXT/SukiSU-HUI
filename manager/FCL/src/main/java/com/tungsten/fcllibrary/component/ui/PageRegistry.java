package com.tungsten.fcllibrary.component.ui;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Main-thread page storage. Only a page's latest holder may recycle its registry entry. */
public final class PageRegistry<T> {
    private final List<T> pages = new ArrayList<>();
    private final List<Object> owners = new ArrayList<>();

    public T get(int position) {
        if (position < 0) throw new IndexOutOfBoundsException("Negative page position");
        return position < pages.size() ? pages.get(position) : null;
    }

    public void set(int position, T page) {
        Objects.requireNonNull(page, "page");
        if (position < 0) throw new IndexOutOfBoundsException("Negative page position");
        while (pages.size() <= position) {
            pages.add(null);
            owners.add(null);
        }
        pages.set(position, page);
        owners.set(position, null);
    }

    public int indexOf(T page) {
        if (page == null) return -1;
        for (int i = 0; i < pages.size(); i++) {
            if (pages.get(i) == page) return i;
        }
        return -1;
    }

    public void bind(int position, Object holder) {
        if (get(position) == null) throw new IllegalStateException("Page is not registered");
        owners.set(position, Objects.requireNonNull(holder, "holder"));
    }

    public T recycle(int position, Object holder) {
        if (position < 0 || position >= pages.size() || holder == null
                || owners.get(position) != holder) return null;
        return remove(position);
    }

    public T remove(int position) {
        T page = get(position);
        if (position < pages.size()) {
            pages.set(position, null);
            owners.set(position, null);
        }
        return page;
    }

    public List<T> snapshot() {
        List<T> result = new ArrayList<>();
        for (T page : pages) {
            if (page != null) result.add(page);
        }
        return result;
    }
}
