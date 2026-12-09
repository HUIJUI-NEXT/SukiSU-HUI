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
        // 只看瞬时 availMem 会把大内存设备饿死：Android 在收到内存压力时会回收页缓存，
        // 8 GB 以上的机器按 total/4 兜底更贴近真实可用量（否则 12 GB 设备上开个大型整
        // 合包，会拿到 512 MiB 的堆然后直接 OutOfMemoryError）。
        long generous = Math.max(1024, total / 4);
        long availableLimit = availableMiB >= 0
                ? Math.max(generous, availableMiB - nativeReserve)
                : generous;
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
