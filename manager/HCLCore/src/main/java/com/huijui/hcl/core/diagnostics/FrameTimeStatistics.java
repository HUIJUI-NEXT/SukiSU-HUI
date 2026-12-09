package com.huijui.hcl.core.diagnostics;

import java.util.Arrays;

/** Bounded statistics for CPU game-swap intervals, not display/GPU presentation events. */
public final class FrameTimeStatistics {
    public static final int SNAPSHOT_HEADER = 9;
    public static final int MAX_SAMPLES = 2048;
    public static final long MAX_INTERVAL_NS = 5_000_000_000L;

    public final boolean enabled;
    public final boolean paused;
    public final int sourceMask;
    public final int unsupportedMask;
    public final long overwritten;
    public final long contentionDrops;
    public final long invalidOrGapCount;
    public final int sampleCount;
    public final double durationSeconds;
    public final double averageFps;
    public final double p50Millis;
    public final double p95Millis;
    public final double p99Millis;
    public final double onePercentLowFps;

    private FrameTimeStatistics(long[] snapshot) {
        enabled = snapshot[1] == 1;
        paused = snapshot[2] == 1;
        sourceMask = (int) snapshot[3];
        unsupportedMask = (int) snapshot[4];
        overwritten = snapshot[5];
        contentionDrops = snapshot[6];
        invalidOrGapCount = snapshot[7];
        sampleCount = (int) snapshot[8];

        long[] intervals = Arrays.copyOfRange(snapshot, SNAPSHOT_HEADER, snapshot.length);
        long sum = 0;
        for (long interval : intervals) {
            if (interval <= 0 || interval > MAX_INTERVAL_NS) {
                throw new IllegalArgumentException("Invalid game-swap interval");
            }
            sum += interval; // At most 2048 * 5e9 ns; cannot overflow a long.
        }
        durationSeconds = sum / 1_000_000_000.0;
        if (sampleCount == 0) {
            averageFps = p50Millis = p95Millis = p99Millis = onePercentLowFps = Double.NaN;
            return;
        }
        Arrays.sort(intervals);
        averageFps = sampleCount * 1_000_000_000.0 / sum;
        p50Millis = percentile(intervals, 50) / 1_000_000.0;
        p95Millis = percentile(intervals, 95) / 1_000_000.0;
        p99Millis = percentile(intervals, 99) / 1_000_000.0;
        int slowCount = (sampleCount + 99) / 100;
        long slowSum = 0;
        for (int i = sampleCount - slowCount; i < sampleCount; i++) slowSum += intervals[i];
        onePercentLowFps = slowCount * 1_000_000_000.0 / slowSum;
    }

    /** Rejects malformed snapshots as a whole instead of silently inflating the measured FPS. */
    public static FrameTimeStatistics fromSnapshot(long[] snapshot) {
        if (snapshot == null || snapshot.length < SNAPSHOT_HEADER || snapshot[0] != 1
                || !binary(snapshot[1]) || !binary(snapshot[2])
                || snapshot[3] < 0 || (snapshot[3] & ~3L) != 0
                || snapshot[4] < 0 || (snapshot[4] & ~4L) != 0
                || snapshot[5] < 0 || snapshot[6] < 0 || snapshot[7] < 0
                || snapshot[8] < 0 || snapshot[8] > MAX_SAMPLES
                || snapshot.length != SNAPSHOT_HEADER + snapshot[8]) {
            throw new IllegalArgumentException("Unsupported or malformed frame snapshot");
        }
        if (snapshot[8] > 0 && snapshot[3] == 0) {
            throw new IllegalArgumentException("Frame samples have no game-swap source");
        }
        return new FrameTimeStatistics(snapshot);
    }

    /** A paused/unsupported route must never be presented as a current performance measurement. */
    public boolean hasSupportedSamples() {
        return enabled && sampleCount > 0 && !paused && unsupportedMask == 0;
    }

    private static boolean binary(long value) { return value == 0 || value == 1; }

    /** Nearest-rank percentile: ceil(percent * N / 100), with one-based ranks. */
    private static long percentile(long[] sorted, int percent) {
        return sorted[(percent * sorted.length + 99) / 100 - 1];
    }
}
