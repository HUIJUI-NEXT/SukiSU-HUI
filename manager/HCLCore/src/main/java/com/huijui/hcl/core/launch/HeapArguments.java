package com.huijui.hcl.core.launch;

import java.util.List;
import java.util.Locale;

/** Resolves JVM heap precedence before the command is assembled. Never rewrites user arguments. */
public final class HeapArguments {
    private HeapArguments() { }

    public static Resolution resolve(List<String> arguments, Integer defaultMaxMiB, Integer defaultMinMiB) {
        Long userMax = null;
        Long userMin = null;
        for (String argument : arguments) {
            if (argument.startsWith("-Xmx")) userMax = parseBytes(argument.substring(4));
            if (argument.startsWith("-Xms")) userMin = parseBytes(argument.substring(4), true);
            if (argument.startsWith("-XX:MaxHeapSize="))
                userMax = parseBytes(argument.substring("-XX:MaxHeapSize=".length()));
            if (argument.startsWith("-XX:InitialHeapSize="))
                userMin = parseBytes(argument.substring("-XX:InitialHeapSize=".length()), true);
        }
        long max = userMax != null ? userMax : toBytes(defaultMaxMiB);
        long min = userMin != null ? userMin : toBytes(defaultMinMiB);
        if (userMax != null && userMin == null && min > max) min = max;
        if (max > 0 && min > max) {
            throw new IllegalArgumentException("初始内存 -Xms 大于最大内存 -Xmx，请检查实例 JVM 参数。");
        }
        // Suppress generated flags when users supplied the equivalent -XX option as well.
        Integer generatedMax = userMax == null ? defaultMaxMiB : null;
        Integer generatedMin = userMin == null && min > 0 ? (int) (min / 1048576) : null;
        return new Resolution(generatedMax, generatedMin, max, min, userMax != null);
    }

    private static long toBytes(Integer mib) {
        return mib != null && mib > 0 ? mib * 1048576L : 0;
    }

    static long parseBytes(String raw) {
        return parseBytes(raw, false);
    }

    private static long parseBytes(String raw, boolean allowZero) {
        if (raw.isEmpty()) throw new IllegalArgumentException("JVM 内存参数缺少数值。");
        String value = raw.toLowerCase(Locale.ROOT);
        long multiplier = 1;
        char last = value.charAt(value.length() - 1);
        if (last == 'k' || last == 'm' || last == 'g' || last == 't') {
            multiplier = last == 'k' ? 1024L : last == 'm' ? 1048576L
                    : last == 'g' ? 1073741824L : 1099511627776L;
            value = value.substring(0, value.length() - 1);
        }
        try {
            if (!value.matches("[0-9]+")) throw new NumberFormatException();
            long bytes = Math.multiplyExact(Long.parseLong(value), multiplier);
            if (bytes < 0 || (!allowZero && bytes == 0)) throw new NumberFormatException();
            return bytes;
        } catch (ArithmeticException | NumberFormatException ex) {
            throw new IllegalArgumentException("无效的 JVM 内存参数：" + raw, ex);
        }
    }

    public static final class Resolution {
        public final Integer generatedMaxMiB;
        public final Integer generatedMinMiB;
        public final long effectiveMaxBytes;
        public final long effectiveMinBytes;
        public final boolean userDefinedMax;

        private Resolution(Integer max, Integer min, long effectiveMax, long effectiveMin, boolean userDefined) {
            generatedMaxMiB = max;
            generatedMinMiB = min;
            effectiveMaxBytes = effectiveMax;
            effectiveMinBytes = effectiveMin;
            userDefinedMax = userDefined;
        }
    }
}
