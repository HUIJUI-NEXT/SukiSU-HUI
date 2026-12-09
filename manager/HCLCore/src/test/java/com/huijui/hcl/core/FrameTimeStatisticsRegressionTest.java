package com.huijui.hcl.core;

import com.huijui.hcl.core.diagnostics.FrameTimeStatistics;

import java.util.Arrays;

/** Host-runnable numeric and malformed-native-boundary regression tests. */
public final class FrameTimeStatisticsRegressionTest {
    private static int checks;

    public static void main(String[] args) {
        long[] fixed = new long[120];
        Arrays.fill(fixed, 16_666_667L);
        long[] raw = snapshot(fixed);
        long[] original = raw.clone();
        FrameTimeStatistics stats = FrameTimeStatistics.fromSnapshot(raw);
        near(stats.averageFps, 60, 0.00001, "60 FPS constant intervals");
        near(stats.onePercentLowFps, stats.averageFps, 0.00001, "constant low agrees with mean");
        near(stats.p50Millis, 16.666667, 0.000001, "nanoseconds become milliseconds");
        near(stats.durationSeconds, 2.00000004, 0.00000001, "coverage uses actual interval sum");
        check(stats.sampleCount == 120 && stats.hasSupportedSamples(), "sample count and supported state");
        check(Arrays.equals(raw, original), "analysis never sorts the caller native snapshot");

        long[] varied = new long[100];
        for (int i = 0; i < varied.length; i++) varied[i] = (100 - i) * 1_000_000L;
        stats = FrameTimeStatistics.fromSnapshot(snapshot(varied));
        near(stats.p50Millis, 50, 0, "nearest-rank median");
        near(stats.p95Millis, 95, 0, "nearest-rank p95");
        near(stats.p99Millis, 99, 0, "nearest-rank p99");
        near(stats.onePercentLowFps, 10, 0, "slowest one of 100 defines low");
        near(stats.averageFps, 100_000.0 / 5050, 0.000001, "mean is reciprocal of mean frame time");
        long[] uneven = new long[101];
        Arrays.fill(uneven, 10_000_000);
        uneven[99] = 100_000_000;
        uneven[100] = 200_000_000;
        stats = FrameTimeStatistics.fromSnapshot(snapshot(uneven));
        near(stats.onePercentLowFps, 2_000.0 / 300, 0.000001, "low uses ceil N percent, averaging two slowest");
        near(stats.p99Millis, 100, 0, "101-sample p99 rank is 100, distinct from one percent low");

        stats = FrameTimeStatistics.fromSnapshot(snapshot(5_000_000_000L));
        near(stats.averageFps, 0.2, 0, "five-second stall remains visible");
        near(stats.p99Millis, 5000, 0, "single-sample percentile does not underflow");
        stats = FrameTimeStatistics.fromSnapshot(snapshot());
        check(stats.sampleCount == 0 && !stats.hasSupportedSamples(), "empty is not a zero-FPS measurement");
        check(Double.isNaN(stats.averageFps) && Double.isNaN(stats.onePercentLowFps)
                && Double.isNaN(stats.p99Millis), "unmeasured metrics stay unavailable");

        long[] status = snapshot(1_000_000);
        status[1] = 0;
        status[3] = 3;
        status[5] = 6;
        status[6] = 7;
        status[7] = 8;
        stats = FrameTimeStatistics.fromSnapshot(status);
        check(!stats.enabled && stats.sourceMask == 3, "stopped sample and mixed source metadata survive");
        check(!stats.hasSupportedSamples(), "disabled historic samples cannot claim a live measurement");
        check(stats.overwritten == 6 && stats.contentionDrops == 7 && stats.invalidOrGapCount == 8,
                "separate overwrite/drop/gap counters survive");
        status[1] = 1;
        status[2] = 1;
        check(!FrameTimeStatistics.fromSnapshot(status).hasSupportedSamples(), "paused route cannot claim a live measurement");
        status[2] = 0;
        status[4] = 4;
        check(!FrameTimeStatistics.fromSnapshot(status).hasSupportedSamples(), "Vulkan route never treated as GL samples");

        long[] maximum = new long[FrameTimeStatistics.MAX_SAMPLES];
        Arrays.fill(maximum, 5_000_000_000L);
        stats = FrameTimeStatistics.fromSnapshot(snapshot(maximum));
        near(stats.durationSeconds, 10240, 0, "maximum bounded sum cannot overflow");
        near(stats.onePercentLowFps, 0.2, 0, "bounded slow-tail sum cannot overflow");

        reject(null, "null JNI result");
        reject(new long[8], "short header");
        for (int field : new int[]{0, 1, 2, 3, 4, 5, 6, 7, 8}) {
            long[] broken = snapshot(1);
            broken[field] = -1;
            reject(broken, "negative or unknown header field " + field);
        }
        long[] bad = snapshot(1);
        bad[0] = 2;
        reject(bad, "future protocol is not silently guessed");
        bad = snapshot(1);
        bad[1] = 2;
        reject(bad, "non-binary enabled");
        bad = snapshot(1);
        bad[2] = 2;
        reject(bad, "non-binary pause");
        bad = snapshot(1);
        bad[3] = 4;
        reject(bad, "unknown source bit");
        bad = snapshot(1);
        bad[3] = 0;
        reject(bad, "source-less samples");
        bad = snapshot(1);
        bad[4] = 8;
        reject(bad, "unknown unsupported bit");
        bad = snapshot(1);
        bad[8] = 2049;
        reject(bad, "oversized count");
        bad = snapshot(1);
        bad[8] = Long.MAX_VALUE;
        reject(bad, "count cannot narrow or overflow");
        bad = snapshot(1);
        bad[8] = 0;
        reject(bad, "extra trailing samples");
        bad = snapshot();
        bad[8] = 1;
        reject(bad, "truncated samples");
        reject(snapshot(0), "zero interval");
        reject(snapshot(-1), "negative interval");
        reject(snapshot(5_000_000_001L), "gap above native boundary");
        reject(snapshot(Long.MAX_VALUE), "huge interval cannot overflow sum");
        System.out.println("Frame time statistics regression passed: " + checks + " checks.");
    }

    private static long[] snapshot(long... intervals) {
        long[] result = new long[FrameTimeStatistics.SNAPSHOT_HEADER + intervals.length];
        result[0] = 1;
        result[1] = 1;
        result[3] = intervals.length == 0 ? 0 : 1;
        result[8] = intervals.length;
        System.arraycopy(intervals, 0, result, FrameTimeStatistics.SNAPSHOT_HEADER, intervals.length);
        return result;
    }

    private static void reject(long[] snapshot, String message) {
        boolean rejected = false;
        try { FrameTimeStatistics.fromSnapshot(snapshot); }
        catch (IllegalArgumentException expected) { rejected = true; }
        check(rejected, message);
    }

    private static void near(double actual, double expected, double tolerance, String message) {
        check(Double.isFinite(actual) && Math.abs(actual - expected) <= tolerance, message);
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
}
