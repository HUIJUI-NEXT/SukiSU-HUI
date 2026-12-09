package com.huijui.hcl.core.launch;

/** Device and pressure aware heap budgeting; all inputs and outputs use MiB. */
public final class MemoryBudget {
    private MemoryBudget() { }

    public static Decision calculate(long totalMiB, long availableMiB, int requestedMiB,
                                     boolean automatic, boolean is32Bit) {
        long total = totalMiB > 0 ? totalMiB : 2048;
        // Java heap shares RAM with Android, the native renderer, textures and audio.
        long nativeReserve = Math.max(384, Math.min(1024, total / 8));
        long physicalLimit = Math.max(64, total - Math.max(1024, total / 3));
        long availableLimit = availableMiB >= 0
                ? Math.max(64, availableMiB - nativeReserve)
                : Math.min(1024, total / 3);
        long limit = Math.min(Math.min(physicalLimit, availableLimit), is32Bit ? 1024 : 8192);
        int safetyLimit = (int) Math.max(64, limit / 64 * 64);
        int target = automatic ? 4096 : Math.max(64, requestedMiB);
        int heap = Math.min(target, safetyLimit);
        return new Decision(heap, Math.min(256, heap), safetyLimit,
                heap < target, availableMiB >= 0 && availableMiB <= nativeReserve + 256);
    }

    public static final class Decision {
        public final int heapMiB;
        public final int initialHeapMiB;
        public final int safetyLimitMiB;
        public final boolean constrained;
        public final boolean lowMemory;

        private Decision(int heap, int initial, int limit, boolean constrained, boolean lowMemory) {
            this.heapMiB = heap;
            this.initialHeapMiB = initial;
            this.safetyLimitMiB = limit;
            this.constrained = constrained;
            this.lowMemory = lowMemory;
        }
    }
}
