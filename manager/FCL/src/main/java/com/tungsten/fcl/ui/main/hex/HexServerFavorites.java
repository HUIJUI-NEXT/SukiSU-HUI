package com.tungsten.fcl.ui.main.hex;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * 联机大厅的「服务器收藏夹」，持久化在 {@link #PREFS_NAME} 里的一段 JSON 数组。
 *
 * <p>不依赖 gson 等第三方库，只用 Android 自带的 org.json。存盘格式：</p>
 *
 * <pre>[{"address":"192.168.1.2:25565","motd":"…","lastLatencyMs":42,"lastSeenAt":1690000000000,"note":""}]</pre>
 *
 * <p>设计说明：真正的读写在 {@link #load(Context)} / {@link #save(Context, List)} 里，
 * 而编解码、去重、合并都是不碰 Android 的纯静态方法（{@link #encode(List)}、
 * {@link #decode(String)}、{@link #upsert(List, String, String, long)}、
 * {@link #drop(List, String)}），方便在桌面 JVM 上跑单测。</p>
 *
 * <p>线程模型：SharedPreferences 的读只在调用线程做一次小 JSON 解析，本项目只在主线程调用，
 * 量很小（最多 {@link #MAX_ENTRIES} 条），不需要额外线程。</p>
 */
public final class HexServerFavorites {

    /** SharedPreferences 文件名。 */
    public static final String PREFS_NAME = "hcl_servers";
    /** 存 JSON 数组的 key。 */
    public static final String KEY_ENTRIES = "entries";
    /** 最多保留的收藏条数，超出按「最久没见到」淘汰。 */
    public static final int MAX_ENTRIES = 60;

    private HexServerFavorites() {
    }

    /** 一条收藏记录。 */
    public static final class Entry {
        /** host:port，作为唯一键（去重时不区分大小写）。 */
        public String address = "";
        /** 收藏时的 MOTD，可能为空。 */
        public String motd = "";
        /** 收藏时/最近一次测到的延迟，-1 表示未知。 */
        public long lastLatencyMs = -1L;
        /** 最近一次收藏或刷新的时间戳。 */
        public long lastSeenAt = 0L;
        /** 预留备注，UI 目前只在非空时显示。 */
        public String note = "";

        public Entry() {
        }

        public Entry(String address, String motd, long lastLatencyMs, long lastSeenAt, String note) {
            this.address = normalizeAddress(address);
            this.motd = motd == null ? "" : motd;
            this.lastLatencyMs = lastLatencyMs;
            this.lastSeenAt = lastSeenAt;
            this.note = note == null ? "" : note;
        }

        JSONObject toJson() {
            JSONObject object = new JSONObject();
            try {
                object.put("address", address == null ? "" : address);
                object.put("motd", motd == null ? "" : motd);
                object.put("lastLatencyMs", lastLatencyMs);
                object.put("lastSeenAt", lastSeenAt);
                object.put("note", note == null ? "" : note);
            } catch (JSONException ignored) {
                // 只写入字符串 / long，理论上不会发生
            }
            return object;
        }

        static Entry fromJson(JSONObject object) {
            Entry entry = new Entry();
            entry.address = normalizeAddress(readString(object, "address", ""));
            entry.motd = readString(object, "motd", "");
            entry.lastLatencyMs = readLong(object, "lastLatencyMs", -1L);
            entry.lastSeenAt = readLong(object, "lastSeenAt", 0L);
            entry.note = readString(object, "note", "");
            return entry;
        }
    }

    // ------------------------------------------------------------------
    // 对外 API（带 Context）
    // ------------------------------------------------------------------

    /** 读取全部收藏，按收藏/刷新时间倒序；损坏的数据会退化成空列表，不抛异常。 */
    public static List<Entry> load(Context context) {
        try {
            SharedPreferences preferences = prefs(context);
            if (preferences == null) {
                return new ArrayList<>();
            }
            return decode(preferences.getString(KEY_ENTRIES, ""));
        } catch (RuntimeException e) {
            return new ArrayList<>();
        }
    }

    /** 整体覆盖保存。 */
    public static void save(Context context, List<Entry> entries) {
        try {
            SharedPreferences preferences = prefs(context);
            if (preferences == null) {
                return;
            }
            preferences.edit().putString(KEY_ENTRIES, encode(entries)).apply();
        } catch (RuntimeException ignored) {
            // 存储不可用时静默失败，不影响弹窗使用
        }
    }

    /**
     * 按 address 去重写入：已存在则刷新 motd / 延迟 / 时间并移到最前，不存在则新建。
     * motd 为空时不清掉旧值，latencyMs &lt; 0 时不清掉旧延迟。
     */
    public static void addOrUpdate(Context context, String address, String motd, long latencyMs) {
        List<Entry> entries = load(context);
        if (upsert(entries, address, motd, latencyMs)) {
            save(context, entries);
        }
    }

    /** 取消收藏，不存在时什么也不做。 */
    public static void remove(Context context, String address) {
        List<Entry> entries = load(context);
        if (drop(entries, address)) {
            save(context, entries);
        }
    }

    /** 是否已收藏（按 address）。 */
    public static boolean contains(Context context, String address) {
        return find(load(context), address) != null;
    }

    /** 查找单条收藏，找不到返回 null。 */
    public static Entry find(Context context, String address) {
        return find(load(context), address);
    }

    // ------------------------------------------------------------------
    // 纯逻辑（不依赖 Android，供自测）
    // ------------------------------------------------------------------

    /** 列表 → JSON 字符串。 */
    static String encode(List<Entry> entries) {
        JSONArray array = new JSONArray();
        if (entries != null) {
            for (Entry entry : entries) {
                if (entry == null || normalizeAddress(entry.address).isEmpty()) {
                    continue;
                }
                Entry copy = new Entry(entry.address, entry.motd, entry.lastLatencyMs,
                        entry.lastSeenAt, entry.note);
                array.put(copy.toJson());
            }
        }
        return array.toString();
    }

    /** JSON 字符串 → 列表；解析失败返回空列表，重复 address 只留第一条。 */
    static List<Entry> decode(String raw) {
        List<Entry> entries = new ArrayList<>();
        if (raw == null) {
            return entries;
        }
        String text = raw.trim();
        if (text.isEmpty()) {
            return entries;
        }
        try {
            JSONArray array = new JSONArray(text);
            for (int i = 0; i < array.length() && entries.size() < MAX_ENTRIES; i++) {
                JSONObject object = array.optJSONObject(i);
                if (object == null) {
                    continue;
                }
                Entry entry = Entry.fromJson(object);
                if (entry.address.isEmpty() || find(entries, entry.address) != null) {
                    continue;
                }
                entries.add(entry);
            }
        } catch (JSONException | RuntimeException ignored) {
            // 数据损坏：当作空收藏
        }
        return entries;
    }

    /** 按 address 查列表里的条目，比较时忽略大小写。 */
    static Entry find(List<Entry> entries, String address) {
        if (entries == null) {
            return null;
        }
        String target = normalizeAddress(address);
        if (target.isEmpty()) {
            return null;
        }
        for (Entry entry : entries) {
            if (entry != null && entry.address != null && entry.address.equalsIgnoreCase(target)) {
                return entry;
            }
        }
        return null;
    }

    /** 去重写入并维护排序 / 上限，返回是否有改动。 */
    static boolean upsert(List<Entry> entries, String address, String motd, long latencyMs) {
        if (entries == null) {
            return false;
        }
        String target = normalizeAddress(address);
        if (target.isEmpty()) {
            return false;
        }
        String cleanMotd = motd == null ? "" : motd.trim();
        Entry existing = find(entries, target);
        if (existing != null) {
            if (!cleanMotd.isEmpty()) {
                existing.motd = cleanMotd;
            }
            if (latencyMs >= 0L) {
                existing.lastLatencyMs = latencyMs;
            }
            existing.lastSeenAt = System.currentTimeMillis();
            // 最近用过的排最前
            entries.remove(existing);
            entries.add(0, existing);
            return true;
        }
        Entry entry = new Entry(target, cleanMotd, latencyMs, System.currentTimeMillis(), "");
        entries.add(0, entry);
        while (entries.size() > MAX_ENTRIES) {
            entries.remove(entries.size() - 1);
        }
        return true;
    }

    /** 删除一条，返回是否真的删掉了。 */
    static boolean drop(List<Entry> entries, String address) {
        Entry entry = find(entries, address);
        if (entry == null) {
            return false;
        }
        return entries.remove(entry);
    }

    /** 去掉首尾空白；空地址原样返回空串。 */
    static String normalizeAddress(String raw) {
        return raw == null ? "" : raw.trim();
    }

    // ------------------------------------------------------------------
    // 内部工具
    // ------------------------------------------------------------------

    private static SharedPreferences prefs(Context context) {
        if (context == null) {
            return null;
        }
        Context target = context;
        try {
            Context application = context.getApplicationContext();
            if (application != null) {
                target = application;
            }
        } catch (RuntimeException ignored) {
            // 极端情况下拿不到 application context，用原 context
        }
        return target.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    private static String readString(JSONObject object, String key, String fallback) {
        if (object == null || !object.has(key)) {
            return fallback;
        }
        String value = object.optString(key);
        return value == null ? fallback : value;
    }

    private static long readLong(JSONObject object, String key, long fallback) {
        if (object == null || !object.has(key)) {
            return fallback;
        }
        return object.optLong(key, fallback);
    }
}
