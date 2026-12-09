package com.huijui.hcl.core;

import com.huijui.hcl.core.render.RenderBackendPolicy;
import com.huijui.hcl.core.render.RenderBackendPolicy.Candidate;
import com.huijui.hcl.core.render.RenderBackendPolicy.Decision;
import com.huijui.hcl.core.render.RenderBackendPolicy.Route;
import com.huijui.hcl.core.render.RenderBackendPolicy.Support;

public final class RenderBackendPolicyRegressionTest {
    private static int checks;
    public static void main(String[] args) {
        Candidate gl = new Candidate("compat", true, true);
        Candidate zink = new Candidate("zink", true, true);
        for (String preference : new String[]{null, "", "auto", "default", "opengl", "vulkan", "invalid"}) {
            for (boolean nativeBackend : new boolean[]{false, true}) {
                for (Support support : Support.values()) {
                    for (boolean installed : new boolean[]{false, true}) {
                        for (boolean compatible : new boolean[]{false, true}) {
                            for (boolean baseline : new boolean[]{false, true}) {
                                Candidate candidate = new Candidate("zink", installed, compatible);
                                Decision decision = RenderBackendPolicy.resolve(preference, nativeBackend, support,
                                        gl, candidate, gl, baseline);
                                check(!decision.gameBackend.equals("auto") && !decision.gameBackend.equals("default"), "policy values never become game options");
                                if (decision.route == Route.NATIVE_VULKAN) {
                                    check(nativeBackend && support == Support.NATIVE_READY, "native route requires native backend and tested device");
                                    check(decision.gameBackend.equals("vulkan"), "native writes actual Vulkan option");
                                }
                                if (decision.route == Route.ZINK_TRANSLATION) {
                                    check(support != Support.UNKNOWN && support != Support.UNAVAILABLE,
                                            "translation is not mislabeled as native");
                                    check(installed && compatible && baseline, "translation checks hardware, library and version");
                                    check(decision.gameBackend.equals(nativeBackend ? "opengl" : "") && decision.requiresConfirmation,
                                            "translation selects the GL frontend only for games that implement the backend option");
                                }
                                if ("vulkan".equals(preference)) check(decision.route != Route.OPENGL_COMPATIBILITY, "forced Vulkan never silently falls back");
                                if ("opengl".equals(preference)) check(decision.route == Route.OPENGL_COMPATIBILITY, "manual compatibility is preserved");
                                if (!nativeBackend) check(decision.gameBackend.isEmpty(), "old games never get a backend they do not implement");
                            }
                        }
                    }
                }
            }
        }
        Decision fallback = RenderBackendPolicy.resolve("auto", true, Support.UNAVAILABLE, gl, zink, gl, true);
        check(fallback.fallback && fallback.requiresConfirmation && fallback.gameBackend.equals("opengl"), "automatic fallback is explained and requires consent");
        Decision missing = RenderBackendPolicy.resolve("vulkan", true, Support.NATIVE_READY, null, zink, null, true);
        check(!missing.ready(), "native rendering still requires an installed window/bootstrap bridge");
        Decision bootstrap = RenderBackendPolicy.resolve("auto", true, Support.NATIVE_READY, zink, zink, gl, true);
        check(bootstrap.rendererId.equals("compat"), "native Vulkan does not unnecessarily bootstrap through Zink");
        Decision noGl = RenderBackendPolicy.resolve("opengl", false, Support.UNAVAILABLE, null, zink, null, false);
        check(!noGl.ready(), "missing compatibility libraries are not invented");
        Decision consent = bootstrap.withConfirmation("SYSTEM_DRIVER_WITH_CONSENT");
        check(consent.ready() && consent.requiresConfirmation && consent.fallback, "driver changes need explicit confirmation");
        check(RenderBackendPolicy.normalizePreference("garbage").equals("auto"), "invalid saved preferences normalize safely");
        for (String preference : new String[]{"auto", "opengl"}) {
            Decision zinkUnavailable = RenderBackendPolicy.resolve(preference, false, Support.UNAVAILABLE,
                    zink, zink, gl, false);
            check(zinkUnavailable.route == Route.OPENGL_COMPATIBILITY && zinkUnavailable.rendererId.equals("compat"),
                    "an unavailable Vulkan driver never reappears through a requested Zink fallback");
        }
        Decision zinkNativeGame = RenderBackendPolicy.resolve("vulkan", true, Support.VULKAN_ONLY,
                gl, zink, gl, true);
        check(zinkNativeGame.route == Route.ZINK_TRANSLATION && zinkNativeGame.gameBackend.equals("opengl"),
                "a game whose native requirements fail can explicitly use its GL frontend via validated Zink");
        Decision unsupported = RenderBackendPolicy.resolve("vulkan", true, Support.VULKAN_ONLY,
                gl, new Candidate("zink", true, false), gl, true);
        check(!unsupported.ready(), "native-capable game translation still enforces Zink version limits");
        Decision nativeFirst = RenderBackendPolicy.resolve("vulkan", true, Support.NATIVE_READY, gl, zink, gl, true);
        check(nativeFirst.route == Route.NATIVE_VULKAN, "available native Vulkan takes priority over translation");
        System.out.println("PASS " + checks + " rendering policy assertions");
    }
    private static void check(boolean condition, String description) {
        if (!condition) throw new AssertionError(description);
        checks++;
    }
}
