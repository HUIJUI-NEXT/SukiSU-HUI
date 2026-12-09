package com.tungsten.fcl.ui.main.hex;

import android.os.Handler;
import android.os.Looper;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

/**
 * TCP 连接基线：测量到指定公共端点的 TCP 建连耗时。
 * 连接失败率不是 ICMP 丢包率，结果也不等于实际游戏服务器 RTT。
 */
public final class NetBaseline {

    public static final String TARGET_HOST = "223.5.5.5";
    public static final int TARGET_PORT = 443;
    public static final int DEFAULT_ATTEMPTS = 5;
    public static final int DEFAULT_TIMEOUT_MS = 1200;
    public static final long CACHE_TTL_MS = 5 * 60 * 1000L;

    public interface Listener {
        void onResult(Result result);
    }

    public static final class Result {
        public boolean ok;
        public int attempts = DEFAULT_ATTEMPTS;
        public int success;
        /** TCP 连接失败率，0-100；保留字段名以兼容旧调用方，不代表真实丢包率。 */
        public int lossPercent;
        public long minMs = -1L;
        public long avgMs = -1L;
        public long maxMs = -1L;
        /** 相邻成功样本的绝对差均值；成功样本不足两次时无法估计，返回 -1。 */
        public long jitterMs = -1L;
        public long measuredAt;

        public String summary() {
            if (!ok) return "TCP 基线 · 无法连接";
            return "TCP 基线 · " + avgMs + "ms · 波动 "
                    + (jitterMs < 0 ? "--" : jitterMs) + "ms · 连接失败 " + lossPercent + "%";
        }

        private Result copy() {
            Result copy = new Result();
            copy.ok = ok;
            copy.attempts = attempts;
            copy.success = success;
            copy.lossPercent = lossPercent;
            copy.minMs = minMs;
            copy.avgMs = avgMs;
            copy.maxMs = maxMs;
            copy.jitterMs = jitterMs;
            copy.measuredAt = measuredAt;
            return copy;
        }
    }

    /** 其他页面仍可共享测量；最后一个订阅取消时立即关闭探测连接。 */
    public static final class Subscription {
        private final Listener listener;
        private final AtomicBoolean cancelled = new AtomicBoolean();

        private Subscription(Listener listener) {
            this.listener = listener;
        }

        public void cancel() {
            cancelled.set(true);
            synchronized (LOCK) {
                WAITERS.remove(this);
                if (WAITERS.isEmpty() && activeMeasurement != null) {
                    Measurement previous = activeMeasurement;
                    activeMeasurement = null;
                    MEASURING.set(false);
                    previous.cancel();
                }
            }
        }

        private void deliver(Result result) {
            if (listener == null || cancelled.get()) return;
            MainHolder.INSTANCE.post(() -> {
                if (cancelled.get()) return;
                try {
                    listener.onResult(result.copy());
                } catch (RuntimeException ignored) { }
            });
        }
    }

    private static final ExecutorService POOL = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "HCL-Pro-NetBaseline");
        thread.setDaemon(true);
        return thread;
    });

    private static final class MainHolder {
        private static final Handler INSTANCE = new Handler(Looper.getMainLooper());
    }

    private static final Object LOCK = new Object();
    private static final List<Subscription> WAITERS = new ArrayList<>();
    private static final AtomicBoolean MEASURING = new AtomicBoolean();
    private static volatile Result cachedResult;
    private static volatile long cachedAt;
    private static volatile long cachedAtNanos;
    private static Measurement activeMeasurement;

    private NetBaseline() { }

    public static boolean isMeasuring() {
        return MEASURING.get();
    }

    public static Result getCachedResult() {
        Result result = cachedResult;
        return result == null ? null : result.copy();
    }

    public static long getCachedAt() {
        return cachedAt;
    }

    public static long getCacheTtlMs() {
        return CACHE_TTL_MS;
    }

    public static boolean isCacheFresh() {
        return cachedResult != null
                && System.nanoTime() - cachedAtNanos < TimeUnit.MILLISECONDS.toNanos(CACHE_TTL_MS);
    }

    /** 阻塞测量，必须从后台线程调用。线程中断时停止剩余连接。 */
    public static Result measureBlocking(int timeoutMs) {
        return new Measurement(timeoutMs).measure();
    }

    /** 共享进行中的测量，所有订阅者均收到结果，不再静默丢弃后来的回调。 */
    public static Subscription measureAsync(int timeoutMs, Listener listener) {
        return measureAsync(new Measurement(timeoutMs), listener);
    }

    static Subscription measureAsync(Measurement measurement, Listener listener) {
        Subscription subscription = new Subscription(listener);
        synchronized (LOCK) {
            WAITERS.add(subscription);
            if (!MEASURING.compareAndSet(false, true)) return subscription;
            activeMeasurement = measurement;
        }
        try {
            POOL.execute(() -> {
                Result measured;
                try {
                    measured = measurement.measure();
                } catch (RuntimeException failed) {
                    measured = failedResult();
                }
                complete(measurement, measured);
            });
        } catch (RejectedExecutionException closed) {
            complete(measurement, failedResult());
        }
        return subscription;
    }

    private static void complete(Measurement measurement, Result measured) {
        List<Subscription> listeners;
        synchronized (LOCK) {
            // 已取消的旧任务不得发布半次结果或清除后来新建任务的订阅。
            if (activeMeasurement != measurement) return;
            activeMeasurement = null;
            cachedResult = measured.copy();
            cachedAt = measured.measuredAt;
            cachedAtNanos = System.nanoTime();
            listeners = new ArrayList<>(WAITERS);
            WAITERS.clear();
            // 先发布缓存再撤销 measuring，避免新页面看见“已完成但无结果”。
            MEASURING.set(false);
        }
        for (Subscription subscription : listeners) subscription.deliver(measured);
    }

    /** 仅用于进程退出；关闭活动 socket，避免 shutdownNow 仍等待 connect 超时。 */
    public static void shutdown() {
        synchronized (LOCK) {
            for (Subscription subscription : WAITERS) subscription.cancelled.set(true);
            WAITERS.clear();
            if (activeMeasurement != null) activeMeasurement.cancel();
            activeMeasurement = null;
            MEASURING.set(false);
        }
        POOL.shutdownNow();
    }

    /** 每轮独占活动 socket，避免旧轮次取消时误关后来轮次的连接。 */
    static final class Measurement {
        private final int timeoutMs;
        private final Supplier<Socket> sockets;
        private volatile boolean cancelled;
        private Socket activeSocket;

        Measurement(int timeoutMs) {
            this(timeoutMs, Socket::new);
        }

        Measurement(int timeoutMs, Supplier<Socket> sockets) {
            this.timeoutMs = timeoutMs <= 0 ? DEFAULT_TIMEOUT_MS : timeoutMs;
            this.sockets = sockets;
        }

        synchronized void cancel() {
            cancelled = true;
            if (activeSocket != null) {
                try { activeSocket.close(); } catch (IOException ignored) { }
            }
        }

        Result measure() {
            long[] samples = new long[DEFAULT_ATTEMPTS];
            int completed = 0;
            for (int i = 0; i < DEFAULT_ATTEMPTS; i++) {
                if (cancelled || Thread.currentThread().isInterrupted()) break;
                samples[completed++] = connectOnce();
            }
            long[] finished = new long[completed];
            System.arraycopy(samples, 0, finished, 0, completed);
            return summarizeSamples(finished, System.currentTimeMillis());
        }

        private long connectOnce() {
            Socket socket = sockets.get();
            try {
                synchronized (this) {
                    if (cancelled || Thread.currentThread().isInterrupted()) return -1L;
                    activeSocket = socket;
                }
                long start = System.nanoTime();
                socket.connect(new InetSocketAddress(TARGET_HOST, TARGET_PORT), timeoutMs);
                return Math.max(0L, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
            } catch (IOException | RuntimeException failed) {
                return -1L;
            } finally {
                synchronized (this) {
                    if (activeSocket == socket) activeSocket = null;
                }
                try { socket.close(); } catch (IOException ignored) { }
            }
        }
    }

    /** 纯统计函数：失败样本为 -1，供本地回归测试使用。 */
    static Result summarizeSamples(long[] samples, long measuredAt) {
        Result result = new Result();
        result.attempts = samples.length;
        result.measuredAt = measuredAt;
        long sum = 0L;
        long min = Long.MAX_VALUE;
        long max = -1L;
        long previous = -1L;
        long jitterSum = 0L;
        int jitterCount = 0;
        for (long sample : samples) {
            if (sample < 0L) continue;
            result.success++;
            sum += sample;
            min = Math.min(min, sample);
            max = Math.max(max, sample);
            if (previous >= 0L) {
                jitterSum += Math.abs(sample - previous);
                jitterCount++;
            }
            previous = sample;
        }
        result.ok = result.success > 0;
        result.lossPercent = samples.length == 0 ? 100
                : Math.round((samples.length - result.success) * 100f / samples.length);
        if (result.ok) {
            result.minMs = min;
            result.maxMs = max;
            result.avgMs = Math.round((double) sum / result.success);
            result.jitterMs = jitterCount == 0 ? -1L : Math.round((double) jitterSum / jitterCount);
        }
        return result;
    }

    private static Result failedResult() {
        return summarizeSamples(new long[]{-1L, -1L, -1L, -1L, -1L}, System.currentTimeMillis());
    }
}
