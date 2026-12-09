package com.tungsten.fcl.ui.main.hex;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Minecraft Java 版 Server List Ping 实现（纯 Android，无第三方依赖）。
 *
 * 流程：TCP 连接 -> Handshake(0x00) -> Status Request(0x00) -> 读状态 JSON -> 可选 Ping(0x01) 测真实延迟。
 */
public final class ServerPing {

    public static final int DEFAULT_PORT = 25565;
    /** 状态查询的握手协议号；服务端通常会返回自己的版本。 */
    public static final int PROTOCOL_VERSION = 767;

    /** 列表自动测速用的超时：2 秒内没回应就算超时。 */
    public static final int PING_TIMEOUT_MS = 2000;
    /** 同时进行的 ping 上限，避免批量测速时开太多 socket。 */
    public static final int MAX_CONCURRENCY = 8;

    private static final int DEFAULT_TIMEOUT_MS = 4000;
    private static final int MAX_STRING_BYTES = 32767 * 4;
    private static final int MAX_PACKET_BYTES = 2 * 1024 * 1024;

    /** 固定 8 线程：批量测速时并发不会超过 {@link #MAX_CONCURRENCY}。 */
    private static final ThreadPoolExecutor POOL = new ThreadPoolExecutor(
            MAX_CONCURRENCY, MAX_CONCURRENCY, 30L, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(64), runnable -> {
        Thread thread = new Thread(runnable, "HCL-Pro-ServerPing");
        thread.setDaemon(true);
        return thread;
    }, new ThreadPoolExecutor.AbortPolicy());

    static {
        POOL.allowCoreThreadTimeOut(true);
    }

    /** 延迟创建主线程 Handler，避免类初始化时就触碰 Looper。 */
    private static final class MainHolder {
        private static final Handler INSTANCE = new Handler(Looper.getMainLooper());
    }

    private static Handler mainHandler() {
        return MainHolder.INSTANCE;
    }

    private ServerPing() {
    }

    /** Ping 结果模型。 */
    public static final class Result {
        public boolean ok;
        public String error = "";
        public String motd = "";
        public int online;
        public int max;
        public String versionName = "";
        public long latencyMs = -1L;
        /** true 表示延迟来自校验通过的 Pong；否则是 TCP 连接耗时近似值。 */
        public boolean pongVerified;
        public String json = "";
    }

    /** 解析后的服务器地址。 */
    public static final class Address {
        public final String host;
        public final int port;

        public Address(String host, int port) {
            this.host = host == null ? "" : host;
            this.port = port;
        }

        public String address() {
            return (host.indexOf(':') >= 0 ? "[" + host + "]" : host) + ":" + port;
        }
    }

    /**
     * 解析 "1.2.3.4:25565"、"host"、"host:port"、"[::1]:25565"。
     * 不带端口时使用 25565。
     */
    public static Address parseAddress(String raw) {
        String text = raw == null ? "" : raw.trim();
        if (text.isEmpty() || text.indexOf('/') >= 0 || text.indexOf('?') >= 0 || text.indexOf('#') >= 0) {
            return new Address("", DEFAULT_PORT);
        }
        // IPv6 带方括号：[::1]:25565
        if (text.startsWith("[")) {
            int end = text.indexOf(']');
            if (end > 1 && (end == text.length() - 1 || text.charAt(end + 1) == ':')) {
                String host = text.substring(1, end);
                int port = DEFAULT_PORT;
                if (end + 1 < text.length() && text.charAt(end + 1) == ':') {
                    port = parsePort(text.substring(end + 2), -1);
                }
                return validAddress(host, port);
            }
            return new Address("", DEFAULT_PORT);
        }
        int first = text.indexOf(':');
        int last = text.lastIndexOf(':');
        if (first >= 0 && first == last) {
            return validAddress(text.substring(0, first).trim(), parsePort(text.substring(first + 1), -1));
        }
        // 没有端口，或未加括号的裸 IPv6 地址
        return validAddress(text, DEFAULT_PORT);
    }

    private static Address validAddress(String host, int port) {
        if (host.isEmpty() || host.length() > 255 || port <= 0 || port > 65535
                || host.indexOf('[') >= 0 || host.indexOf(']') >= 0) {
            return new Address("", DEFAULT_PORT);
        }
        for (int i = 0; i < host.length(); i++) {
            if (Character.isWhitespace(host.charAt(i)) || Character.isISOControl(host.charAt(i))) {
                return new Address("", DEFAULT_PORT);
            }
        }
        return new Address(host, port);
    }

    private static int parsePort(String raw, int fallback) {
        try {
            if (raw.isEmpty()) return fallback;
            for (int i = 0; i < raw.length(); i++) {
                if (raw.charAt(i) < '0' || raw.charAt(i) > '9') return fallback;
            }
            int port = Integer.parseInt(raw.trim());
            return port > 0 && port <= 65535 ? port : fallback;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    // ------------------------------------------------------------------
    // 同步 Ping
    // ------------------------------------------------------------------

    /**
     * 阻塞调用，调用方需自行放在子线程。
     */
    public static Result ping(String host, int port, int timeoutMs) {
        return perform(new Query(host, port, timeoutMs, null));
    }

    private static Result perform(Query query) {
        Result result = new Result();
        String targetHost = query.host;
        int port = query.port;
        if (validAddress(targetHost, port).host.isEmpty()) {
            result.error = "服务器地址或端口无效";
            return result;
        }
        Socket socket = new Socket();
        try {
            if (!query.attach(socket)) throw new IOException("测速已取消");
            // DNS 由系统解析器处理；解析完成后重新检查截止时间，取消后不再连接。
            InetSocketAddress endpoint = new InetSocketAddress(targetHost, port);
            query.remainingMs();
            long connectStart = System.nanoTime();
            socket.connect(endpoint, query.remainingMs());
            socket.setTcpNoDelay(true);
            result.latencyMs = Math.max(0L, (System.nanoTime() - connectStart) / 1_000_000L);

            OutputStream out = socket.getOutputStream();
            InputStream in = new FilterInputStream(socket.getInputStream()) {
                @Override
                public int read() throws IOException {
                    socket.setSoTimeout(query.remainingMs());
                    return in.read();
                }

                @Override
                public int read(byte[] bytes, int offset, int count) throws IOException {
                    socket.setSoTimeout(query.remainingMs());
                    return in.read(bytes, offset, count);
                }
            };

            writePacket(out, buildHandshake(targetHost, port));
            writePacket(out, new byte[]{0x00});
            out.flush();

            PacketReader reader = new PacketReader(readPacket(in));
            int packetId = reader.readVarInt();
            if (packetId != 0x00) {
                throw new IOException("未知的数据包类型：" + packetId);
            }
            String json = reader.readString();
            if (reader.remaining() != 0) throw new IOException("状态数据包包含多余内容");
            result.json = json == null ? "" : json;
            parseJson(result, result.json);
            result.ok = true;

            // 可选：再发一次 ping，用往返时间作为真实延迟，失败则保留握手阶段测到的值
            try {
                long pingStart = System.nanoTime();
                long payload = pingStart;
                writePacket(out, buildPing(payload));
                out.flush();
                PacketReader pong = new PacketReader(readPacket(in));
                if (pong.readVarInt() != 0x01 || pong.remaining() != 8 || pong.readLong() != payload) {
                    throw new IOException("服务器返回了无效的 Pong");
                }
                long roundTrip = (System.nanoTime() - pingStart) / 1_000_000L;
                if (roundTrip >= 0) {
                    result.latencyMs = roundTrip;
                    result.pongVerified = true;
                }
            } catch (IOException | RuntimeException ignored) {
                // 部分服务端/代理不回应 ping，忽略
            }
        } catch (Exception e) {
            result.ok = false;
            result.error = describe(e);
        } finally {
            query.detach(socket);
            try {
                socket.close();
            } catch (IOException ignored) {
                // 忽略
            }
        }
        return result;
    }

    /** 子线程 Ping，回调派发到主线程。使用默认 4 秒超时。 */
    public static Query pingAsync(String host, int port, Consumer<Result> callback) {
        return pingAsync(host, port, DEFAULT_TIMEOUT_MS, callback);
    }

    /**
     * 子线程 Ping，回调派发到主线程。
     *
     * <p>并发由内部固定大小线程池（{@link #MAX_CONCURRENCY}）限制，超时参数透传给
     * {@link #ping(String, int, int)}；传 0 或负数时回落到默认 4 秒。</p>
     */
    public static Query pingAsync(String host, int port, int timeoutMs, Consumer<Result> callback) {
        Query query = new Query(host, port, timeoutMs, callback);
        try {
            POOL.execute(query);
        } catch (RejectedExecutionException rejected) {
            Result result = new Result();
            result.error = "测速任务较多，请稍后重试";
            query.deliver(result);
        }
        return query;
    }

    /** 可取消的测速；取消会移除排队任务、关闭活动 socket，并抑制尚未投递的回调。 */
    public static final class Query implements Runnable {
        private final String host;
        private final int port;
        private final Consumer<Result> callback;
        private final long deadlineNanos;
        private final AtomicBoolean cancelled = new AtomicBoolean();
        private Socket socket;

        private Query(String host, int port, int timeoutMs, Consumer<Result> callback) {
            this.host = host == null ? "" : host.trim();
            this.port = port;
            this.callback = callback;
            int timeout = timeoutMs <= 0 ? DEFAULT_TIMEOUT_MS : timeoutMs;
            deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeout);
        }

        public void cancel() {
            cancelled.set(true);
            POOL.remove(this);
            synchronized (this) {
                if (socket != null) {
                    try { socket.close(); } catch (IOException ignored) { }
                    socket = null;
                }
            }
        }

        public boolean isCancelled() {
            return cancelled.get();
        }

        private synchronized boolean attach(Socket target) {
            if (cancelled.get()) return false;
            socket = target;
            return true;
        }

        private synchronized void detach(Socket target) {
            if (socket == target) socket = null;
        }

        private int remainingMs() throws IOException {
            if (cancelled.get() || Thread.currentThread().isInterrupted()) throw new IOException("测速已取消");
            long left = deadlineNanos - System.nanoTime();
            if (left <= 0) throw new SocketTimeoutException("测速超时");
            return (int) Math.max(1L, Math.min(Integer.MAX_VALUE, TimeUnit.NANOSECONDS.toMillis(left)));
        }

        @Override
        public void run() {
            if (!cancelled.get()) deliver(perform(this));
        }

        private void deliver(Result result) {
            if (callback == null || cancelled.get()) {
                return;
            }
            mainHandler().post(() -> {
                if (cancelled.get()) return;
                try {
                    callback.accept(result);
                } catch (RuntimeException ignored) {
                    // 回调异常不应影响线程池
                }
            });
        }
    }

    // ------------------------------------------------------------------
    // 协议编解码
    // ------------------------------------------------------------------

    private static byte[] buildHandshake(String host, int port) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        writeVarInt(buffer, 0x00);
        writeVarInt(buffer, PROTOCOL_VERSION);
        writeString(buffer, host);
        buffer.write((port >> 8) & 0xFF);
        buffer.write(port & 0xFF);
        writeVarInt(buffer, 1);
        return buffer.toByteArray();
    }

    private static byte[] buildPing(long payload) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        writeVarInt(buffer, 0x01);
        for (int shift = 56; shift >= 0; shift -= 8) {
            buffer.write((int) ((payload >> shift) & 0xFF));
        }
        return buffer.toByteArray();
    }

    private static void writePacket(OutputStream out, byte[] body) throws IOException {
        writeVarInt(out, body.length);
        out.write(body);
    }

    private static void writeVarInt(OutputStream out, int value) throws IOException {
        int remaining = value;
        while (true) {
            int part = remaining & 0x7F;
            remaining >>>= 7;
            if (remaining != 0) {
                out.write(part | 0x80);
            } else {
                out.write(part);
                return;
            }
        }
    }

    private static void writeVarInt(ByteArrayOutputStream out, int value) {
        int remaining = value;
        while (true) {
            int part = remaining & 0x7F;
            remaining >>>= 7;
            if (remaining != 0) {
                out.write(part | 0x80);
            } else {
                out.write(part);
                return;
            }
        }
    }

    private static void writeString(ByteArrayOutputStream out, String value) throws IOException {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_STRING_BYTES) {
            throw new IOException("服务器地址过长");
        }
        writeVarInt(out, bytes.length);
        out.write(bytes);
    }

    private static int readVarInt(InputStream in) throws IOException {
        int value = 0;
        for (int i = 0; i < 5; i++) {
            int b = in.read();
            if (b < 0) {
                throw new IOException("连接已被服务器关闭");
            }
            if (i == 4 && (b & 0xF0) != 0) throw new IOException("VarInt 数值溢出");
            value |= (b & 0x7F) << (7 * i);
            if ((b & 0x80) == 0) {
                return value;
            }
        }
        throw new IOException("VarInt 长度超过 5 字节");
    }

    private static byte[] readPacket(InputStream in) throws IOException {
        int length = readVarInt(in);
        if (length <= 0 || length > MAX_PACKET_BYTES) {
            throw new IOException("数据包长度非法：" + length);
        }
        byte[] body = new byte[length];
        int read = 0;
        while (read < length) {
            int count = in.read(body, read, length - read);
            if (count < 0) {
                throw new IOException("连接已被服务器关闭");
            }
            read += count;
        }
        return body;
    }

    /** 在已读出的数据包字节上顺序解码。 */
    private static final class PacketReader {
        private final byte[] data;
        private int offset;

        PacketReader(byte[] data) {
            this.data = data;
        }

        int readVarInt() throws IOException {
            int value = 0;
            for (int i = 0; i < 5; i++) {
                if (offset >= data.length) {
                    throw new IOException("数据包不完整");
                }
                int b = data[offset++] & 0xFF;
                if (i == 4 && (b & 0xF0) != 0) throw new IOException("VarInt 数值溢出");
                value |= (b & 0x7F) << (7 * i);
                if ((b & 0x80) == 0) {
                    return value;
                }
            }
            throw new IOException("VarInt 长度超过 5 字节");
        }

        String readString() throws IOException {
            int length = readVarInt();
            if (length < 0 || length > MAX_STRING_BYTES || length > data.length - offset) {
                throw new IOException("字符串长度非法：" + length);
            }
            String value = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(data, offset, length)).toString();
            offset += length;
            return value;
        }

        int remaining() {
            return data.length - offset;
        }

        long readLong() throws IOException {
            if (remaining() < 8) throw new IOException("Pong 数据包不完整");
            long value = 0;
            for (int i = 0; i < 8; i++) value = (value << 8) | (data[offset++] & 0xFFL);
            return value;
        }
    }

    // ------------------------------------------------------------------
    // JSON 解析
    // ------------------------------------------------------------------

    private static void parseJson(Result result, String json) throws IOException {
        try {
            validateJsonDepth(json);
            JSONObject root = new JSONObject(json);
            JSONObject version = root.optJSONObject("version");
            if (version != null) {
                result.versionName = version.optString("name", "");
            }
            JSONObject players = root.optJSONObject("players");
            if (players != null) {
                result.online = players.optInt("online", 0);
                result.max = players.optInt("max", 0);
            }
            result.motd = componentText(root.opt("description")).trim();
        } catch (JSONException invalid) {
            throw new IOException("服务器状态不是有效的 JSON", invalid);
        }
    }

    private static void validateJsonDepth(String json) throws IOException {
        boolean quoted = false;
        boolean escaped = false;
        int depth = 0;
        for (int i = 0; i < json.length(); i++) {
            char c = json.charAt(i);
            if (quoted) {
                if (escaped) escaped = false;
                else if (c == '\\') escaped = true;
                else if (c == '"') quoted = false;
            } else if (c == '"') quoted = true;
            else if (c == '{' || c == '[') {
                if (++depth > 64) throw new IOException("服务器状态嵌套过深");
            } else if (c == '}' || c == ']') depth--;
        }
    }

    /** description 可能是字符串，也可能是聊天组件对象。 */
    private static String componentText(Object description) {
        if (description == null || description == JSONObject.NULL) {
            return "";
        }
        if (description instanceof String) {
            return stripColors((String) description);
        }
        if (description instanceof JSONObject) {
            return stripColors(componentText((JSONObject) description));
        }
        if (description instanceof JSONArray) {
            return stripColors(componentText((JSONArray) description));
        }
        return stripColors(String.valueOf(description));
    }

    private static String componentText(JSONObject component) {
        if (component == null) {
            return "";
        }
        StringBuilder builder = new StringBuilder();
        String text = component.optString("text", "");
        if (!text.isEmpty()) {
            builder.append(text);
        } else if (component.has("translate")) {
            // 没有 text 时退化成翻译键，总比空白好
            builder.append(component.optString("translate", ""));
        }
        JSONArray extra = component.optJSONArray("extra");
        if (extra != null) {
            builder.append(componentText(extra));
        }
        return builder.toString();
    }

    private static String componentText(JSONArray array) {
        if (array == null) {
            return "";
        }
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < array.length(); i++) {
            Object item = array.opt(i);
            builder.append(componentText(item));
        }
        return builder.toString();
    }

    /** 去掉 MC 的 §x 颜色/格式符。 */
    static String stripColors(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        StringBuilder builder = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\u00a7') {
                i++;
                continue;
            }
            builder.append(c);
        }
        return builder.toString();
    }

    private static String describe(Throwable throwable) {
        String message = throwable.getMessage();
        if (message != null && !message.isEmpty()) {
            return message;
        }
        return throwable.getClass().getSimpleName();
    }
}
