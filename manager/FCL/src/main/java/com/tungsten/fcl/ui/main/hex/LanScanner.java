package com.tungsten.fcl.ui.main.hex;

import android.content.Context;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.Looper;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.NetworkInterface;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Minecraft LAN 组播发现。每轮扫描都有独立代次，stop() 后旧线程和旧测速不能回写。
 * LAN 与直连测速共用 ServerPing 的有界线程池，避免两套 8 线程叠加。
 */
public class LanScanner {

    public interface Listener {
        void onUpdated(List<LanServer> servers);
    }

    public static final int LATENCY_UNKNOWN = 0;
    public static final int LATENCY_PENDING = 1;
    public static final int LATENCY_OK = 2;
    public static final int LATENCY_FAILED = 3;

    public static class LanServer {
        public String motd = "";
        public String host = "";
        public int port;
        /** 对外展示的墙钟时间；失效判断使用内部单调时钟。 */
        public long foundAt;
        public long firstSeenAt;
        public volatile long latencyMs = -1L;
        public volatile int latencyState = LATENCY_UNKNOWN;
        private long lastSeenNanos;
        private long lastPingNanos;

        public String address() {
            return new ServerPing.Address(host, port).address();
        }

        public boolean hasLatency() {
            return latencyState == LATENCY_OK && latencyMs >= 0L;
        }

        private LanServer copy() {
            LanServer copy = new LanServer();
            copy.host = host;
            copy.port = port;
            copy.motd = motd;
            copy.foundAt = foundAt;
            copy.firstSeenAt = firstSeenAt;
            copy.latencyMs = latencyMs;
            copy.latencyState = latencyState;
            return copy;
        }
    }

    public static final int LAN_PORT = 4445;
    private static final String GROUP_V4 = "224.0.0.167";
    private static final String GROUP_V6 = "ff75:230::60";
    private static final int MAX_SERVERS = 20;
    private static final int RECEIVE_TIMEOUT_MS = 1000;
    private static final int RETRY_DELAY_MS = 1500;
    private static final int MAX_PACKET_SIZE = 2048;
    private static final long SERVER_EXPIRY_MS = 20000L;
    private static final long PING_REFRESH_NANOS = TimeUnit.SECONDS.toNanos(15);
    private static final long PING_RETRY_NANOS = TimeUnit.SECONDS.toNanos(5);

    private final Listener listener;
    private final Context context;
    private final Handler mainHandler;
    /** 所有集合与生命周期变更由 this 保护。 */
    private final Map<String, LanServer> servers = new LinkedHashMap<>();
    private final Map<String, ServerPing.Query> queries = new LinkedHashMap<>();
    private final AtomicBoolean notifyPending = new AtomicBoolean();
    private volatile boolean running;
    private volatile int generation;
    private MulticastSocket socket;
    private Thread worker;
    private WifiManager.MulticastLock multicastLock;
    private final Runnable notifier = () -> {
        notifyPending.set(false);
        notifyListener();
    };

    public LanScanner(Listener listener) {
        this(listener, null);
    }

    public LanScanner(Listener listener, Context context) {
        this.listener = listener;
        this.context = context == null ? null : context.getApplicationContext();
        mainHandler = new Handler(Looper.getMainLooper());
    }

    public synchronized void start() {
        if (running) return;
        running = true;
        final int gen = ++generation;
        expireStaleServers();
        acquireMulticastLock();
        // 上轮关闭时未完成的任务与过时 RTT 均重新测量。
        for (LanServer server : servers.values()) {
            server.latencyState = LATENCY_UNKNOWN;
            server.latencyMs = -1L;
            schedulePing(server, gen);
        }
        worker = new Thread(() -> loop(gen), "HCL-Pro-LanScanner");
        worker.setDaemon(true);
        worker.start();
        postNotify();
    }

    public synchronized void stop() {
        running = false;
        generation++;
        closeQuietly(socket);
        socket = null;
        Thread old = worker;
        worker = null;
        if (old != null && old != Thread.currentThread()) old.interrupt();
        for (ServerPing.Query query : queries.values()) query.cancel();
        queries.clear();
        for (LanServer server : servers.values()) {
            if (server.latencyState == LATENCY_PENDING) server.latencyState = LATENCY_UNKNOWN;
        }
        releaseMulticastLock();
        mainHandler.removeCallbacks(notifier);
        notifyPending.set(false);
    }

    public boolean isRunning() {
        return running;
    }

    private boolean isCurrent(int gen) {
        return running && generation == gen && !Thread.currentThread().isInterrupted();
    }

    private void loop(int gen) {
        while (isCurrent(gen)) {
            MulticastSocket current = null;
            try {
                current = openSocket();
                synchronized (this) {
                    if (!isCurrent(gen)) return;
                    socket = current;
                }
                receive(current, gen);
            } catch (IOException | RuntimeException ignored) {
                // 网络切换时有限频率重试，不在 UI 线程阻塞。
            } finally {
                synchronized (this) {
                    if (socket == current) socket = null;
                }
                closeQuietly(current);
            }
            if (!isCurrent(gen)) return;
            if (expireStaleServers()) postNotify();
            try {
                Thread.sleep(RETRY_DELAY_MS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private MulticastSocket openSocket() throws IOException {
        MulticastSocket created = new MulticastSocket(null);
        try {
            created.setReuseAddress(true);
            created.bind(new InetSocketAddress(LAN_PORT));
            created.setSoTimeout(RECEIVE_TIMEOUT_MS);
            joinGroups(created);
            return created;
        } catch (IOException | RuntimeException failed) {
            closeQuietly(created);
            throw failed;
        }
    }

    private void joinGroups(MulticastSocket target) throws IOException {
        InetAddress v4 = InetAddress.getByName(GROUP_V4);
        InetAddress v6 = InetAddress.getByName(GROUP_V6);
        boolean joined = false;
        Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
        if (interfaces != null) {
            while (interfaces.hasMoreElements()) {
                NetworkInterface network = interfaces.nextElement();
                try {
                    if (!network.isUp() || network.isLoopback() || !network.supportsMulticast()) continue;
                    joined |= tryJoin(target, v4, network);
                    joined |= tryJoin(target, v6, network);
                } catch (IOException | RuntimeException ignored) {
                    // 部分 Android 虚拟网卡不允许查询属性。
                }
            }
        }
        if (!joined) {
            target.joinGroup(v4);
        }
    }

    private boolean tryJoin(MulticastSocket target, InetAddress group, NetworkInterface network) {
        try {
            target.joinGroup(new InetSocketAddress(group, LAN_PORT), network);
            return true;
        } catch (IOException | RuntimeException unsupported) {
            return false;
        }
    }

    private void receive(MulticastSocket target, int gen) throws IOException {
        byte[] buffer = new byte[MAX_PACKET_SIZE];
        DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
        long nextMaintenance = System.nanoTime();
        while (isCurrent(gen)) {
            packet.setLength(buffer.length);
            try {
                target.receive(packet);
                if (packet.getAddress() != null) {
                    LanServer parsed = parseAdvertisement(
                            new String(packet.getData(), packet.getOffset(), packet.getLength(), StandardCharsets.UTF_8),
                            packet.getAddress().getHostAddress());
                    if (parsed != null) addServer(parsed, gen);
                }
            } catch (SocketTimeoutException ignored) {
                // 即使没有广播也定期清理。
            }
            long now = System.nanoTime();
            // 持续收到广播时同样执行维护，防止房间因流量不停而永不超时。
            if (now >= nextMaintenance) {
                if (expireStaleServers()) postNotify();
                nextMaintenance = now + TimeUnit.SECONDS.toNanos(1);
            }
        }
    }

    /** 纯解析函数，便于测试；不信任广播中的主机，只使用实际报文来源。 */
    static LanServer parseAdvertisement(String text, String host) {
        if (text == null || host == null || host.isEmpty()) return null;
        int motdStart = text.indexOf("[MOTD]");
        int motdEnd = text.indexOf("[/MOTD]", Math.max(0, motdStart + 6));
        int adStart = text.indexOf("[AD]", Math.max(0, motdEnd + 7));
        int adEnd = text.indexOf("[/AD]", Math.max(0, adStart + 4));
        if (motdStart < 0 || motdEnd < motdStart + 6 || adStart < motdEnd + 7 || adEnd < adStart + 5) {
            return null;
        }
        String portText = text.substring(adStart + 4, adEnd).trim();
        if (portText.length() > 5) return null;
        for (int i = 0; i < portText.length(); i++) {
            if (portText.charAt(i) < '0' || portText.charAt(i) > '9') return null;
        }
        try {
            int port = Integer.parseInt(portText);
            if (port <= 0 || port > 65535) return null;
            LanServer server = new LanServer();
            server.host = host;
            server.port = port;
            server.motd = cleanMotd(text.substring(motdStart + 6, motdEnd));
            return server;
        } catch (NumberFormatException invalid) {
            return null;
        }
    }

    private synchronized void addServer(LanServer incoming, int gen) {
        if (!isCurrent(gen)) return;
        String key = incoming.address();
        LanServer server = servers.get(key);
        boolean changed = server == null;
        if (server == null) {
            server = incoming;
            server.firstSeenAt = System.currentTimeMillis();
            servers.put(key, server);
        } else if (!server.motd.equals(incoming.motd)) {
            changed = true;
            server.motd = incoming.motd;
        }
        server.foundAt = System.currentTimeMillis();
        server.lastSeenNanos = System.nanoTime();
        while (servers.size() > MAX_SERVERS) {
            String oldest = null;
            long oldestTime = Long.MAX_VALUE;
            for (Map.Entry<String, LanServer> entry : servers.entrySet()) {
                if (!key.equals(entry.getKey()) && entry.getValue().lastSeenNanos < oldestTime) {
                    oldest = entry.getKey();
                    oldestTime = entry.getValue().lastSeenNanos;
                }
            }
            if (oldest == null) break;
            servers.remove(oldest);
            cancelQuery(oldest);
        }
        if (changed) postNotify();
        long refresh = server.latencyState == LATENCY_FAILED ? PING_RETRY_NANOS : PING_REFRESH_NANOS;
        if (server.latencyState == LATENCY_UNKNOWN || server.lastSeenNanos - server.lastPingNanos >= refresh) {
            schedulePing(server, gen);
        }
    }

    private synchronized void schedulePing(LanServer server, int gen) {
        String key = server.address();
        if (!isCurrent(gen) || queries.containsKey(key)) return;
        server.latencyState = LATENCY_PENDING;
        server.lastPingNanos = System.nanoTime();
        postNotify();
        ServerPing.Query query = ServerPing.pingAsync(server.host, server.port, ServerPing.PING_TIMEOUT_MS,
                result -> applyPingResult(gen, server, result));
        queries.put(key, query);
    }

    private void applyPingResult(int gen, LanServer server, ServerPing.Result result) {
        synchronized (this) {
            if (!isCurrent(gen) || servers.get(server.address()) != server) return;
            queries.remove(server.address());
            if (result != null && result.ok && result.latencyMs >= 0) {
                server.latencyMs = result.latencyMs;
                server.latencyState = LATENCY_OK;
            } else {
                server.latencyMs = -1L;
                server.latencyState = LATENCY_FAILED;
            }
        }
        postNotify();
    }

    private synchronized boolean expireStaleServers() {
        long deadline = System.nanoTime() - TimeUnit.MILLISECONDS.toNanos(SERVER_EXPIRY_MS);
        boolean changed = false;
        Iterator<Map.Entry<String, LanServer>> iterator = servers.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<String, LanServer> entry = iterator.next();
            if (entry.getValue().lastSeenNanos < deadline) {
                iterator.remove();
                cancelQuery(entry.getKey());
                changed = true;
            }
        }
        return changed;
    }

    private void cancelQuery(String key) {
        ServerPing.Query query = queries.remove(key);
        if (query != null) query.cancel();
    }

    private void postNotify() {
        if (running && listener != null && notifyPending.compareAndSet(false, true)) {
            // 有变化才推送，并合并同一批结果，避免广播洪泛反复重建卡片。
            mainHandler.postDelayed(notifier, 100L);
        }
    }

    private void notifyListener() {
        List<LanServer> snapshot = new ArrayList<>();
        synchronized (this) {
            if (!running || listener == null) return;
            for (LanServer server : servers.values()) snapshot.add(server.copy());
        }
        snapshot.sort(Comparator.comparingLong((LanServer server) -> server.firstSeenAt).reversed());
        try {
            listener.onUpdated(Collections.unmodifiableList(snapshot));
        } catch (RuntimeException ignored) {
            // UI 异常不影响网络线程。
        }
    }

    static String cleanMotd(String text) {
        return ServerPing.stripColors(text).trim();
    }

    private void acquireMulticastLock() {
        if (context == null || multicastLock != null) return;
        try {
            WifiManager manager = (WifiManager) context.getSystemService(Context.WIFI_SERVICE);
            if (manager == null) return;
            WifiManager.MulticastLock lock = manager.createMulticastLock("hcl_pro_lan_scanner");
            lock.setReferenceCounted(false);
            lock.acquire();
            multicastLock = lock;
        } catch (RuntimeException ignored) { }
    }

    private void releaseMulticastLock() {
        WifiManager.MulticastLock old = multicastLock;
        multicastLock = null;
        if (old != null) {
            try { old.release(); } catch (RuntimeException ignored) { }
        }
    }

    private static void closeQuietly(MulticastSocket target) {
        if (target != null) {
            try { target.close(); } catch (RuntimeException ignored) { }
        }
    }
}
