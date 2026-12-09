package com.huijui.hcl.launch;

import android.content.Context;
import android.os.Build;
import android.view.Display;
import android.view.WindowManager;

/** Derives a game frame cap from the display, without device-name or resolution changes. */
public final class GameFrameTarget {
    /** Vanilla options historically cap the configurable frame limit at 260. */
    private static final int MAX_GAME_FPS = 260;

    private GameFrameTarget() { }

    /**
     * Highest advertised refresh rate at the associated display's current physical resolution.
     * Examples: 59.94 -> 60, 119.88 -> 120, 143.9 -> 144, 164.9 -> 165, 184.9 -> 185.
     * Displays above 260 Hz retain their display mode but the vanilla game target is capped at 260.
     * A frame target is not a promise that the device can render the selected game at that rate.
     */
    public static int detect(Context context) {
        try {
            Display.Mode mode = highestMode(display(context));
            return mode == null ? 60 : normalize(mode.getRefreshRate());
        } catch (RuntimeException ignored) {
            return 60;
        }
    }

    /** Associated display first; non-visual application contexts may use the default display. */
    @SuppressWarnings("deprecation")
    public static Display display(Context context) {
        if (context == null) return null;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                Display associated = context.getDisplay();
                if (associated != null) return associated;
            } catch (RuntimeException ignored) {
                // Application contexts and a display removed during a window move may reject this.
            }
        }
        try {
            WindowManager manager = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
            return manager == null ? null : manager.getDefaultDisplay();
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    /** Shared with the game window policy so its mode request agrees with frame-target detection. */
    public static Display.Mode highestMode(Display display) {
        if (display == null) return null;
        try {
            Display.Mode current = display.getMode();
            if (current == null) return null;
            Display.Mode best = validRate(current.getRefreshRate()) ? current : null;
            Display.Mode[] supported = display.getSupportedModes();
            if (supported != null) for (Display.Mode mode : supported) {
                if (mode != null && mode.getPhysicalWidth() == current.getPhysicalWidth()
                        && mode.getPhysicalHeight() == current.getPhysicalHeight()
                        && validRate(mode.getRefreshRate())
                        && (best == null || mode.getRefreshRate() > best.getRefreshRate())) {
                    best = mode;
                }
            }
            return best;
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    static int normalize(float refreshRate) {
        if (!validRate(refreshRate)) return 60;
        return Math.max(60, Math.min(MAX_GAME_FPS, Math.round(refreshRate)));
    }

    private static boolean validRate(float refreshRate) {
        return Float.isFinite(refreshRate) && refreshRate > 0f;
    }
}
