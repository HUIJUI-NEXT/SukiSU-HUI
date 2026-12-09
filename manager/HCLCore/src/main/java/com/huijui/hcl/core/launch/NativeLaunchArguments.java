package com.huijui.hcl.core.launch;

import java.util.Locale;

/** Native-bound argument and environment handling; independent of Android and JNI. */
public final class NativeLaunchArguments {
    private NativeLaunchArguments() { }

    public static String[] rebase(String javaHome, String[] source, String libraryPath,
                                  String glLibrary, String eglLibrary) {
        requireCString(javaHome, "Java home");
        requireCString(libraryPath, "native library path");
        requireCString(glLibrary, "GL library");
        requireCString(eglLibrary, "EGL library");
        if (source == null) throw new IllegalArgumentException("JVM arguments are missing");
        String[] result = new String[source.length + 1];
        result[0] = javaHome + "/bin/java";
        for (int i = 0; i < source.length; i++) {
            String value = source[i];
            requireCString(value, "JVM argument " + i);
            if (value.startsWith("-Djava.library.path=")) value = "-Djava.library.path=${natives_directory}";
            result[i + 1] = value.replace("${natives_directory}", libraryPath)
                    .replace("${gl_lib_name}", glLibrary).replace("${egl_lib_name}", eglLibrary);
        }
        return result;
    }

    public static void requireCString(String value, String label) {
        if (value == null || value.indexOf('\0') >= 0) {
            throw new IllegalArgumentException(label + " is null or contains NUL");
        }
    }

    /** Splits once, preserving empty values and further '=' characters. Null means malformed. */
    public static String[] environmentEntry(String line) {
        if (line == null || line.indexOf('\0') >= 0) return null;
        int equals = line.indexOf('=');
        if (equals <= 0) return null;
        String key = line.substring(0, equals).trim();
        if (key.isEmpty() || key.indexOf(' ') >= 0 || key.indexOf('\t') >= 0
                || key.indexOf('\r') >= 0 || key.indexOf('\n') >= 0) return null;
        return new String[]{key, line.substring(equals + 1)};
    }

    public static boolean isCredentialOption(String argument) {
        if (argument == null) return false;
        String option = argument.toLowerCase(Locale.ROOT);
        int equals = option.indexOf('=');
        if (equals >= 0) option = option.substring(0, equals);
        return option.equals("--accesstoken") || option.equals("--clienttoken")
                || option.equals("--password") || option.equals("--proxypass");
    }

    public static String redactInlineCredential(String argument) {
        if (isCredentialOption(argument) && argument.indexOf('=') >= 0) {
            return argument.substring(0, argument.indexOf('=') + 1) + "***";
        }
        return argument;
    }

    public static boolean isSensitiveEnvironmentKey(String key) {
        String name = key.toUpperCase(Locale.ROOT);
        return name.contains("TOKEN") || name.contains("PASSWORD") || name.contains("SECRET")
                || name.endsWith("API_KEY");
    }
}
