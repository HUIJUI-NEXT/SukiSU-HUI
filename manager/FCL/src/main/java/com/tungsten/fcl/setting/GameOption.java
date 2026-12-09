/*
 * Hello Minecraft! Launcher
 * Copyright (C) 2020  huangyuhui <huanghongxun2008@126.com> and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package com.tungsten.fcl.setting;

import android.os.FileObserver;

import androidx.annotation.Nullable;

import com.tungsten.fclcore.util.Logging;
import com.huijui.hcl.core.options.OptionsStore;

import java.io.File;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.logging.Level;

/**
 * From PojavLauncher
 */
public class GameOption implements AutoCloseable {

    private final OptionsStore store;
    private final Object listenerLock = new Object();
    private final ArrayList<WeakReference<GameOptionListener>> optionListeners = new ArrayList<>();
    private FileObserver fileObserver;
    private long observerGeneration;
    private boolean closed;

    public GameOption(String gameDir) {
        this.store = new OptionsStore(Paths.get(gameDir));
        reload();
    }

    public interface GameOptionListener {
        void onOptionChanged(boolean manually);
    }

    private boolean reload() {
        try { return store.reload(); }
        catch (IOException | RuntimeException error) {
            Logging.LOG.log(Level.WARNING, "Could not load options.txt; previous options retained", error);
            return false;
        }
    }

    public void remove(String key) { store.remove(key); }

    public void set(String key, String value) {
        store.set(key, value);
    }

    /** Set an array of String, instead of a simple value. Not supported on all options */
    public void set(String key, List<String> values) {
        store.set(key, values.toString());
    }

    @Nullable
    public String get(String key) {
        return store.get(key);
    }

    /** @return A list of values from an array stored as a string */
    public List<String> getAsList(String key) {
        String value = get(key);

        // Fallback if the value doesn't exist
        if (value == null) return new ArrayList<>();

        // Remove the edges
        value = value.replace("[", "").replace("]", "");
        if (value.isEmpty())
            return new ArrayList<>();

        return Arrays.asList(value.split(","));
    }

    public void save() {
        try { saveOrThrow(); }
        catch (IOException | RuntimeException error) {
            Logging.LOG.log(Level.WARNING, "Could not save options.txt; original file and pending changes retained", error);
        }
    }

    /** Checked entry point for callers that must abort when their options update cannot be applied. */
    public void saveOrThrow() throws IOException { store.save(); }

    /** @return The stored Minecraft GUI scale, also auto-computed if on auto-mode or improper setting */
    public int getGuiScale(int width, int height, int iscale) {
        String str = get("guiScale");
        int guiScale;
        try {
            guiScale = (str == null ? 4 : Integer.parseInt(str));
        } catch (NumberFormatException ignore) {
            guiScale = 4;
        }
        int scale = Math.max(Math.min(width / 320, height / 240), 1);
        if (scale < guiScale || guiScale == 0) {
            guiScale = scale;
        }

//        String lang = get("lang");
//        boolean isUnicode = lang != null && (lang.equals("zh_CN") || lang.equals("zh_cn"));
//        if (isUnicode && guiScale % 2 != 0 && guiScale != 1) {
//            --guiScale;
//        }

        return guiScale + iscale;
    }

    /** Add a file observer to reload options on file change
     * Listeners get notified of the change */
    private void startObserverLocked() {
        if (closed || fileObserver != null || optionListeners.isEmpty()) return;
        File directory = store.path().getParent().toFile();
        if (!directory.isDirectory()) return;
        long generation = ++observerGeneration;
        try {
            fileObserver = new OptionObserver(directory.getAbsolutePath(), this, generation);
            fileObserver.startWatching();
        }
        catch (RuntimeException error) {
            stopObserverLocked();
            Logging.LOG.log(Level.WARNING, "Could not watch game options directory", error);
        }
    }

    private void stopObserverLocked() {
        if (fileObserver == null) return;
        ++observerGeneration;
        FileObserver old = fileObserver;
        fileObserver = null;
        try { old.stopWatching(); }
        catch (RuntimeException error) { Logging.LOG.log(Level.FINE, "Options observer already stopped", error); }
    }

    private void pruneListenersLocked() {
        optionListeners.removeIf(reference -> reference.get() == null);
        if (optionListeners.isEmpty()) stopObserverLocked();
    }

    private void onFileEvent(long generation, int event, String path) {
        synchronized (listenerLock) {
            pruneListenersLocked();
            if (closed || fileObserver == null || generation != observerGeneration) return;
            if ((event & (FileObserver.DELETE_SELF | FileObserver.MOVE_SELF)) != 0) {
                stopObserverLocked();
                startObserverLocked();
                return;
            }
            if (!"options.txt".equals(path)) return;
        }
        // CLOSE_WRITE reads complete stream writes; MOVED_TO sees atomic file replacements.
        // Keep callbacks on the observing/calling thread, as existing callers expect.
        if (!reload()) return;
        synchronized (listenerLock) {
            if (!closed && generation == observerGeneration) notifyListenersLocked();
        }
    }

    /** Notify the option listeners */
    public void notifyListeners() {
        synchronized (listenerLock) { notifyListenersLocked(); }
    }

    private void notifyListenersLocked() {
        if (closed) return;
        pruneListenersLocked();
        for (WeakReference<GameOptionListener> reference : new ArrayList<>(optionListeners)) {
            GameOptionListener listener = reference.get();
            if (listener == null || !optionListeners.contains(reference)) continue;
            try { listener.onOptionChanged(false); }
            catch (RuntimeException error) { Logging.LOG.log(Level.WARNING, "Game options listener failed", error); }
        }
        pruneListenersLocked();
    }

    /** Add an option listener, notice how we don't have a reference to it */
    public void addGameOptionListener(GameOptionListener listener) {
        if (listener == null) return;
        synchronized (listenerLock) {
            if (closed) return;
            pruneListenersLocked();
            for (WeakReference<GameOptionListener> reference : optionListeners) {
                if (reference.get() == listener) return;
            }
            optionListeners.add(new WeakReference<>(listener));
            startObserverLocked();
        }
    }

    /** Remove a listener from existence, or at least, its reference here */
    public void removeGameOptionListener(GameOptionListener listener) {
        synchronized (listenerLock) {
            optionListeners.removeIf(reference -> reference.get() == null || reference.get() == listener);
            pruneListenersLocked();
        }
    }

    /** A completed removal/close waits for any currently executing callback and cancels stale events. */
    @Override
    public void close() {
        synchronized (listenerLock) {
            closed = true;
            optionListeners.clear();
            stopObserverLocked();
        }
    }

    private static final class OptionObserver extends FileObserver {
        private static final int EVENTS = CLOSE_WRITE | MOVED_TO | DELETE | MOVED_FROM | DELETE_SELF | MOVE_SELF;
        private final WeakReference<GameOption> owner;
        private final long generation;

        @SuppressWarnings("deprecation")
        OptionObserver(String directory, GameOption owner, long generation) {
            super(directory, EVENTS);
            this.owner = new WeakReference<>(owner);
            this.generation = generation;
        }

        @Override
        public void onEvent(int event, @Nullable String path) {
            GameOption option = owner.get();
            if (option == null) stopWatching();
            else option.onFileEvent(generation, event, path);
        }
    }
}
