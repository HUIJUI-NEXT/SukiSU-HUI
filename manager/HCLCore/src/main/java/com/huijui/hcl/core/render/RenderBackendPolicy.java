package com.huijui.hcl.core.render;

/** Platform-independent launch policy. Zink is OpenGL-on-Vulkan, never a native game backend. */
public final class RenderBackendPolicy {
    private RenderBackendPolicy() { }

    public enum Support { UNKNOWN, UNAVAILABLE, VULKAN_ONLY, NATIVE_READY }
    public enum Route { NATIVE_VULKAN, ZINK_TRANSLATION, OPENGL_COMPATIBILITY, BLOCKED, NEEDS_CHECK }

    public static final class Candidate {
        public final String id;
        public final boolean installed;
        public final boolean compatible;
        public Candidate(String id, boolean installed, boolean compatible) {
            this.id = id == null ? "" : id;
            this.installed = installed;
            this.compatible = compatible;
        }
        public boolean usable() { return installed && compatible && !id.isEmpty(); }
    }

    public static final class Decision {
        public final Route route;
        public final String gameBackend;
        public final String rendererId;
        public final String reason;
        public final boolean fallback;
        public final boolean requiresConfirmation;
        private Decision(Route route, String backend, String renderer, String reason, boolean fallback, boolean confirm) {
            this.route = route;
            this.gameBackend = backend;
            this.rendererId = renderer;
            this.reason = reason;
            this.fallback = fallback;
            this.requiresConfirmation = confirm;
        }
        public Decision withConfirmation(String reason) {
            return new Decision(route, gameBackend, rendererId, reason, true, true);
        }
        public boolean ready() { return route != Route.BLOCKED && route != Route.NEEDS_CHECK; }
        public String summary() { return route + "; backend=" + gameBackend + "; renderer=" + rendererId + "; reason=" + reason; }
    }

    public static boolean isAutomatic(String preference) {
        return preference == null || preference.isEmpty() || "auto".equals(preference) || "default".equals(preference);
    }

    public static String normalizePreference(String preference) {
        if (isAutomatic(preference)) return "auto";
        if ("vulkan".equals(preference) || "opengl".equals(preference)) return preference;
        return "auto";
    }

    public static Decision resolve(String preference, boolean nativeBackend, Support support,
                                   Candidate requested, Candidate zink, Candidate compatibility,
                                   boolean zinkBaselineReady) {
        String selected = normalizePreference(preference);
        String glBackend = nativeBackend ? "opengl" : "";
        // Zink still requires working Vulkan. It can never be an OpenGL-only fallback.
        Candidate gl = requested != null && requested.usable()
                && (zink == null || !requested.id.equals(zink.id)) ? requested : compatibility;
        if ("opengl".equals(selected)) {
            return compatibility(gl, glBackend, requested != gl, "EXPLICIT_COMPATIBILITY");
        }
        if (support == Support.UNKNOWN) {
            return new Decision(Route.NEEDS_CHECK, "", "", "VULKAN_PROBE_REQUIRED", false, false);
        }
        if (nativeBackend && support == Support.NATIVE_READY) {
            // Native Vulkan still needs an installed window/bootstrap bridge, but not its desktop GL version range.
            Candidate bootstrap = requested != null && requested.installed && (zink == null || !requested.id.equals(zink.id)) ? requested : compatibility;
            if (bootstrap == null || !bootstrap.installed) return blocked("BOOTSTRAP_LIBRARY_MISSING");
            return new Decision(Route.NATIVE_VULKAN, "vulkan", bootstrap.id, "NATIVE_VULKAN_READY", false, false);
        }
        if (support != Support.UNAVAILABLE && zink != null && zink.usable() && zinkBaselineReady) {
            // A native-capable game can also use its OpenGL frontend through Zink, but must
            // explicitly select that frontend rather than accidentally launching native Vulkan.
            return new Decision(Route.ZINK_TRANSLATION, glBackend, zink.id, "ZINK_TRANSLATION_REQUIRES_DEVICE_VALIDATION", false, true);
        }
        String failure = support == Support.UNAVAILABLE ? "VULKAN_OR_REQUESTED_DRIVER_UNAVAILABLE"
                : nativeBackend ? "NATIVE_VULKAN_REQUIREMENTS_MISSING"
                : zink == null || !zink.installed ? "ZINK_LIBRARIES_MISSING"
                : !zink.compatible ? "ZINK_VERSION_UNSUPPORTED" : "ZINK_BASELINE_FEATURES_MISSING";
        if ("vulkan".equals(selected)) return blocked(failure);
        return compatibility(gl, glBackend, true, failure);
    }

    private static Decision compatibility(Candidate renderer, String backend, boolean fallback, String reason) {
        if (renderer == null || !renderer.usable()) return blocked("COMPATIBLE_RENDERER_MISSING");
        return new Decision(Route.OPENGL_COMPATIBILITY, backend, renderer.id, reason, fallback, fallback);
    }

    private static Decision blocked(String reason) {
        return new Decision(Route.BLOCKED, "", "", reason, false, false);
    }
}
