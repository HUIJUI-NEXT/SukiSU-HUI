package com.tungsten.fcl.ui.main.hex;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.tungsten.fcl.R;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 「联机大厅」弹窗：局域网自动扫描 + 自动测延迟 + 直连批量测速 + 网络基线。
 *
 * <p>只依赖 android 原生控件与本包内资源，不引用任何 com.tungsten.* 业务类。</p>
 *
 * <p>线程模型：{@link LanScanner}、{@link ServerPing}、{@link NetBaseline} 的回调
 * 都在主线程，本类里不做任何网络操作；{@link ServerPing#ping} 是阻塞调用，只在后台线程执行。</p>
 */
public class MultiplayerHallDialog extends Dialog {

    /** 由宿主页面接线的回调。 */
    public interface Callback {
        /** 用户点了「加入」，address 形如 host:port。 */
        void onJoinRequested(String address);

        /** 用户点了「打开联机设置」。 */
        void onOpenMultiplayerSettings();
    }

    private static final int COLOR_TEXT_PRIMARY = 0xFFFFFFFF;
    private static final int COLOR_TEXT_SECONDARY = 0x99FFFFFF;
    private static final int COLOR_TEXT_MUTED = 0x66FFFFFF;

    private static final int COLOR_LATENCY_GREEN = 0xFF3DD68C;
    private static final int COLOR_LATENCY_YELLOW = 0xFFFFC94D;
    private static final int COLOR_LATENCY_RED = 0xFFFF6B6B;
    private static final int COLOR_LATENCY_MUTED = 0x66FFFFFF;

    /** 延迟徽章状态（与 LanScanner.LATENCY_* 解耦，直接测速结果也复用）。 */
    private static final int BADGE_UNKNOWN = 0;
    private static final int BADGE_PENDING = 1;
    private static final int BADGE_OK = 2;
    private static final int BADGE_FAILED = 3;

    /** 分区索引。 */
    private static final int TAB_LAN = 0;
    private static final int TAB_DIRECT = 1;
    private static final int TAB_FAV = 2;

    /** 收藏星标颜色（品牌紫）与未收藏态。 */
    private static final int COLOR_BRAND_PURPLE = 0xFF7C5CFF;

    /** 延迟历史环形数组容量，与折线图一致。 */
    private static final int HISTORY_CAPACITY = LatencyHistoryView.MAX_SAMPLES;

    /** 超过这个延迟才在加入前二次确认。 */
    private static final long HIGH_LATENCY_MS = 200L;
    /** 直连批量测速的单地址超时。 */
    private static final int DIRECT_BATCH_TIMEOUT_MS = 2500;
    private static final int MAX_BATCH_TARGETS = 16;
    /** 网络基线单次 connect 超时。 */
    private static final int BASELINE_TIMEOUT_MS = 1200;

    private final Callback callback;
    private final String versionId;
    private final LanScanner lanScanner;

    private TextView versionView;
    private TextView baselineView;
    private TextView tabLan;
    private TextView tabDirect;
    private TextView tabFav;
    private View sectionLan;
    private View sectionDirect;
    private View sectionFav;
    private TextView sortLatencyChip;
    private TextView sortFoundChip;
    private TextView lanCountView;
    private ScrollView lanScroll;
    private LinearLayout lanListContainer;
    private TextView lanEmptyView;
    private EditText directInput;
    private TextView pingButton;
    private View resultCard;
    private TextView resultMotd;
    private TextView resultInfo;
    private TextView resultError;
    private TextView resultJoinButton;
    private TextView resultStarButton;
    private ScrollView directResultsScroll;
    private LinearLayout directResultsContainer;
    private ScrollView favScroll;
    private LinearLayout favListContainer;
    private TextView favEmptyView;
    private LatencyHistoryView latencyChart;
    private TextView statsView;
    private TextView closeButton;
    private TextView settingsButton;

    /** 当前分区，见 {@link #TAB_LAN} 等。 */
    private int currentTab = TAB_LAN;

    /** 默认按延迟升序。 */
    private boolean sortByLatency = true;
    private String lastLanSignature = "";
    private final List<String> lastLanOrder = new ArrayList<>();
    private final List<LanScanner.LanServer> latestServers = new ArrayList<>();

    private String lastPingedAddress = "";
    private String lastPingMotd = "";
    private long lastPingLatencyMs = -1L;
    private boolean lastPingOk;
    private boolean pingBusy;
    private int singleGeneration;

    /** 收藏夹内存副本：只在 reloadFavorites() 时读盘，渲染时不再每行走 SharedPreferences。 */
    private final List<HexServerFavorites.Entry> favorites = new ArrayList<>();

    /** 最近 20 次基线 avg RTT 的环形数组。 */
    private final int[] latencyRing = new int[HISTORY_CAPACITY];
    private int latencyRingCount;
    private int latencyRingNext;

    /** 最近一次成功基线的 avg，-1 表示未知，用于底部统计。 */
    private long lastBaselineAvgMs = -1L;

    private final List<ServerPing.Address> batchTargets = new ArrayList<>();
    private final Map<String, ServerPing.Result> batchResults = new LinkedHashMap<>();
    private int batchGeneration;
    private int sessionGeneration;
    private ServerPing.Query singleQuery;
    private final List<ServerPing.Query> batchQueries = new ArrayList<>();
    private NetBaseline.Subscription baselineSubscription;
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private boolean batchRenderPending;
    private final Runnable batchRenderer = () -> {
        batchRenderPending = false;
        if (isShowing()) renderBatchResults();
    };

    private AlertDialog confirmDialog;

    public MultiplayerHallDialog(Context context, String currentVersionId) {
        this(context, currentVersionId, null);
    }

    public MultiplayerHallDialog(Context context, String currentVersionId, Callback callback) {
        super(context);
        this.versionId = currentVersionId == null ? "" : currentVersionId;
        this.callback = callback;

        initWindow();
        setContentView(R.layout.dialog_hex_multiplayer);
        bindViews();
        lanScanner = new LanScanner(this::onLanUpdated, context);
        setupTabs();
        setupActions();
    }

    // ------------------------------------------------------------------
    // 初始化
    // ------------------------------------------------------------------

    private void initWindow() {
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        Window window = getWindow();
        if (window == null) {
            return;
        }
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        window.setDimAmount(0.6f);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    }

    private void bindViews() {
        versionView = findViewById(R.id.tv_hex_version);
        baselineView = findViewById(R.id.btn_baseline);
        latencyChart = findViewById(R.id.chart_latency);
        tabLan = findViewById(R.id.tab_lan);
        tabDirect = findViewById(R.id.tab_direct);
        tabFav = findViewById(R.id.tab_fav);
        sectionLan = findViewById(R.id.section_lan);
        sectionDirect = findViewById(R.id.section_direct);
        sectionFav = findViewById(R.id.section_fav);
        sortLatencyChip = findViewById(R.id.chip_sort_latency);
        sortFoundChip = findViewById(R.id.chip_sort_found);
        lanCountView = findViewById(R.id.tv_lan_count);
        lanScroll = findViewById(R.id.scroll_lan);
        lanListContainer = findViewById(R.id.list_lan);
        lanEmptyView = findViewById(R.id.tv_lan_empty);
        directInput = findViewById(R.id.edit_direct);
        pingButton = findViewById(R.id.btn_ping);
        resultCard = findViewById(R.id.card_result);
        resultMotd = findViewById(R.id.tv_result_motd);
        resultInfo = findViewById(R.id.tv_result_info);
        resultError = findViewById(R.id.tv_result_error);
        resultJoinButton = findViewById(R.id.btn_join_result);
        resultStarButton = findViewById(R.id.btn_fav_result);
        directResultsScroll = findViewById(R.id.scroll_direct_results);
        directResultsContainer = findViewById(R.id.list_direct_results);
        favScroll = findViewById(R.id.scroll_fav);
        favListContainer = findViewById(R.id.list_fav);
        favEmptyView = findViewById(R.id.tv_fav_empty);
        statsView = findViewById(R.id.tv_hex_stats);
        closeButton = findViewById(R.id.btn_close);
        settingsButton = findViewById(R.id.btn_settings);

        versionView.setText(versionId.isEmpty() ? "未选择版本" : "版本 " + versionId);
        styleSortChips();
    }

    private void setupTabs() {
        tabLan.setOnClickListener(v -> selectTab(TAB_LAN));
        tabDirect.setOnClickListener(v -> selectTab(TAB_DIRECT));
        if (tabFav != null) {
            tabFav.setOnClickListener(v -> selectTab(TAB_FAV));
        }
        selectTab(TAB_LAN);
    }

    private void setupActions() {
        pingButton.setOnClickListener(v -> doPing());
        directInput.setOnEditorActionListener((v, actionId, event) -> {
            // 只有 IME 的「Go」等动作才提交；硬件回车留给多行输入换行
            if (actionId != 0) {
                doPing();
                return true;
            }
            return false;
        });
        resultJoinButton.setOnClickListener(v -> join(lastPingedAddress, lastPingOk ? lastPingLatencyMs : -1L));
        if (resultStarButton != null) {
            resultStarButton.setOnClickListener(v -> toggleFavorite(lastPingedAddress, lastPingMotd,
                    lastPingOk ? lastPingLatencyMs : -1L));
        }
        closeButton.setOnClickListener(v -> dismiss());
        settingsButton.setOnClickListener(v -> {
            if (callback != null) {
                callback.onOpenMultiplayerSettings();
            }
            dismiss();
        });

        if (baselineView != null) {
            baselineView.setOnClickListener(v -> measureBaseline());
        }
        if (sortLatencyChip != null) {
            sortLatencyChip.setOnClickListener(v -> setSortByLatency(true));
        }
        if (sortFoundChip != null) {
            sortFoundChip.setOnClickListener(v -> setSortByLatency(false));
        }
    }

    // ------------------------------------------------------------------
    // 生命周期
    // ------------------------------------------------------------------

    @Override
    public void show() {
        if (isShowing()) return;
        try {
            super.show();
            applyWindowLayout();
            resetTransientState();
            reloadFavorites();
            clearLatencyHistory();
            stopScannerSafely();
            if (currentTab == TAB_LAN) lanScanner.start();
            renderLanList(Collections.emptyList());
            renderFavorites();
            refreshStats();
            refreshBaseline();
        } catch (RuntimeException ignored) {
            stopScannerSafely();
            stopNetworkTasks();
            // Activity 已销毁等极端情况：不崩
        }
    }

    @Override
    public void dismiss() {
        stopScannerSafely();
        stopNetworkTasks();
        dismissConfirmDialog();
        // 延迟历史只活在这一次弹窗里，关掉就清空
        clearLatencyHistory();
        try {
            super.dismiss();
        } catch (RuntimeException ignored) {
            // 忽略
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        stopScannerSafely();
        stopNetworkTasks();
        dismissConfirmDialog();
    }

    private void stopScannerSafely() {
        try {
            lanScanner.stop();
        } catch (RuntimeException ignored) {
            // 忽略
        }
    }

    private void cancelDirectQueries() {
        singleGeneration++;
        batchGeneration++;
        if (singleQuery != null) singleQuery.cancel();
        singleQuery = null;
        for (ServerPing.Query query : batchQueries) query.cancel();
        batchQueries.clear();
        uiHandler.removeCallbacks(batchRenderer);
        batchRenderPending = false;
        pingBusy = false;
        updatePingBusyUi();
    }

    private void stopNetworkTasks() {
        sessionGeneration++;
        cancelDirectQueries();
        if (baselineSubscription != null) baselineSubscription.cancel();
        baselineSubscription = null;
    }

    /** 每次打开都从干净状态开始，避免上一次的 Ping 状态残留。 */
    private void resetTransientState() {
        stopNetworkTasks();
        pingBusy = false;
        batchTargets.clear();
        batchResults.clear();
        lastPingedAddress = "";
        lastPingMotd = "";
        lastPingOk = false;
        lastPingLatencyMs = -1L;
        lastLanSignature = "";
        lastLanOrder.clear();
        latestServers.clear();
        if (pingButton != null) {
            updatePingBusyUi();
        }
        if (resultCard != null) {
            resultCard.setVisibility(View.GONE);
        }
        if (resultStarButton != null) {
            resultStarButton.setVisibility(View.GONE);
        }
        if (directResultsContainer != null) {
            directResultsContainer.removeAllViews();
        }
        if (directResultsScroll != null) {
            directResultsScroll.setVisibility(View.GONE);
        }
        refreshStats();
    }

    private void applyWindowLayout() {
        Window window = getWindow();
        if (window == null) {
            return;
        }
        DisplayMetrics metrics = getContext().getResources().getDisplayMetrics();
        int width = Math.min(dp(760), (int) (metrics.widthPixels * 0.92f));
        window.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    // ------------------------------------------------------------------
    // Tab / 排序切换
    // ------------------------------------------------------------------

    private void selectTab(int tab) {
        if (tab < TAB_LAN || tab > TAB_FAV) {
            tab = TAB_LAN;
        }
        currentTab = tab;
        if (sectionLan != null) {
            sectionLan.setVisibility(tab == TAB_LAN ? View.VISIBLE : View.GONE);
        }
        if (sectionDirect != null) {
            sectionDirect.setVisibility(tab == TAB_DIRECT ? View.VISIBLE : View.GONE);
        }
        if (sectionFav != null) {
            sectionFav.setVisibility(tab == TAB_FAV ? View.VISIBLE : View.GONE);
        }
        styleTab(tabLan, tab == TAB_LAN);
        styleTab(tabDirect, tab == TAB_DIRECT);
        styleTab(tabFav, tab == TAB_FAV);
        if (tab == TAB_LAN && isShowing()) {
            // 回到局域网区时确保扫描仍在进行
            try {
                lanScanner.start();
            } catch (RuntimeException ignored) {
                // 忽略
            }
        } else if (lanScanner != null) {
            stopScannerSafely();
        }
        if (tab == TAB_FAV) {
            reloadFavorites();
            renderFavorites();
        }
        refreshStats();
    }

    private void styleTab(TextView tab, boolean selected) {
        if (tab == null) {
            return;
        }
        tab.setBackgroundResource(selected ? R.drawable.bg_hex_chip : 0);
        tab.setTextColor(selected ? COLOR_TEXT_PRIMARY : COLOR_TEXT_SECONDARY);
        tab.setTypeface(null, selected ? Typeface.BOLD : Typeface.NORMAL);
    }

    private void setSortByLatency(boolean latencyFirst) {
        if (sortByLatency == latencyFirst) {
            return;
        }
        sortByLatency = latencyFirst;
        styleSortChips();
        // 强制重排
        lastLanSignature = "";
        renderLanList(latestServers);
    }

    private void styleSortChips() {
        styleTab(sortLatencyChip, sortByLatency);
        styleTab(sortFoundChip, !sortByLatency);
    }

    // ------------------------------------------------------------------
    // 网络基线
    // ------------------------------------------------------------------

    private void refreshBaseline() {
        if (baselineView == null) {
            return;
        }
        NetBaseline.Result cached = NetBaseline.getCachedResult();
        // 只复用成功的结果；上次失败就重新测一次，别把「--」缓存 5 分钟
        if (cached != null && cached.ok && NetBaseline.isCacheFresh()) {
            applyBaseline(cached);
            // 复用缓存时补一个样本，避免图上明明有基线却显示「暂无延迟记录」
            if (latencyRingCount == 0) {
                pushLatencySample(cached.avgMs);
            }
        } else {
            measureBaseline();
        }
    }

    private void measureBaseline() {
        if (baselineView == null) {
            return;
        }
        if (baselineSubscription != null) return;
        baselineView.setText("TCP 基线 · 测量中…");
        final int session = sessionGeneration;
        baselineSubscription = NetBaseline.measureAsync(BASELINE_TIMEOUT_MS, result -> {
            if (session != sessionGeneration || !isShowing()) {
                return;
            }
            baselineSubscription = null;
            applyBaseline(result);
            // 只有真正测过才推进历史；复用缓存不算新样本
            if (result != null && result.ok) {
                pushLatencySample(result.avgMs);
            }
        });
    }

    private void applyBaseline(NetBaseline.Result result) {
        if (baselineView == null) {
            return;
        }
        if (result == null) {
            baselineView.setText("TCP 基线 · --");
            lastBaselineAvgMs = -1L;
            refreshStats();
            return;
        }
        if (!result.ok) {
            baselineView.setText("TCP 基线 · 无法连接 · 失败 " + result.lossPercent + "%");
            lastBaselineAvgMs = -1L;
            refreshStats();
            return;
        }
        baselineView.setText(result.summary());
        lastBaselineAvgMs = result.avgMs;
        refreshStats();
    }

    // ------------------------------------------------------------------
    // 延迟历史曲线（仅内存，弹窗关闭即清空）
    // ------------------------------------------------------------------

    private void pushLatencySample(long avgMs) {
        if (avgMs < 0L) {
            return;
        }
        int value = (int) Math.min(Integer.MAX_VALUE / 2L, avgMs);
        latencyRing[latencyRingNext] = value;
        latencyRingNext = (latencyRingNext + 1) % HISTORY_CAPACITY;
        if (latencyRingCount < HISTORY_CAPACITY) {
            latencyRingCount++;
        }
        if (latencyChart != null) {
            latencyChart.setSamples(snapshotLatencySamples());
        }
    }

    private int[] snapshotLatencySamples() {
        int[] out = new int[latencyRingCount];
        int start = (latencyRingNext - latencyRingCount + HISTORY_CAPACITY) % HISTORY_CAPACITY;
        for (int i = 0; i < latencyRingCount; i++) {
            out[i] = latencyRing[(start + i) % HISTORY_CAPACITY];
        }
        return out;
    }

    private void clearLatencyHistory() {
        latencyRingCount = 0;
        latencyRingNext = 0;
        if (latencyChart != null) {
            latencyChart.setSamples(new int[0]);
        }
    }

    // ------------------------------------------------------------------
    // 局域网列表
    // ------------------------------------------------------------------

    /** 由 LanScanner 在主线程回调。 */
    private void onLanUpdated(List<LanScanner.LanServer> servers) {
        try {
            if (!isShowing()) {
                return;
            }
            latestServers.clear();
            if (servers != null) {
                latestServers.addAll(servers);
            }
            renderLanList(latestServers);
        } catch (RuntimeException ignored) {
            // 忽略
        }
    }

    private void renderLanList(List<LanScanner.LanServer> servers) {
        if (lanListContainer == null) {
            return;
        }
        List<LanScanner.LanServer> sorted = sortLanServers(servers);
        String signature = buildLanSignature(sorted);
        if (!sorted.isEmpty() && signature.equals(lastLanSignature)
                && lanListContainer.getChildCount() > 0) {
            // 内容没变，不重建（避免广播每 1.5 秒闪一下）
            if (lanCountView != null) {
                lanCountView.setText(sorted.size() + " 个房间");
            }
            return;
        }
        lastLanSignature = signature;

        int oldScroll = lanScroll != null ? lanScroll.getScrollY() : 0;
        List<String> previousOrder = new ArrayList<>(lastLanOrder);
        lastLanOrder.clear();
        lanListContainer.removeAllViews();

        if (sorted.isEmpty()) {
            addEmptyView("正在扫描…");
            if (lanCountView != null) {
                lanCountView.setText("0 个房间");
            }
            refreshStats();
            return;
        }

        for (LanScanner.LanServer server : sorted) {
            lastLanOrder.add(server.address());
            lanListContainer.addView(createServerRow(server));
        }
        if (lanCountView != null) {
            lanCountView.setText(sorted.size() + " 个房间");
        }
        refreshStats();
        if (lanScroll != null && previousOrder.equals(lastLanOrder)) {
            final int y = oldScroll;
            lanScroll.post(() -> lanScroll.scrollTo(0, y));
        }
    }

    private List<LanScanner.LanServer> sortLanServers(List<LanScanner.LanServer> servers) {
        List<LanScanner.LanServer> result = new ArrayList<>();
        if (servers != null) {
            for (LanScanner.LanServer server : servers) {
                if (server != null) {
                    result.add(server);
                }
            }
        }
        if (sortByLatency) {
            result.sort(this::compareByLatency);
        } else {
            result.sort((a, b) -> Long.compare(a.firstSeenAt, b.firstSeenAt));
        }
        return result;
    }

    /** 有延迟的按升序在前，未测出 / 超时排后面；同延迟时先发现的在前。 */
    private int compareByLatency(LanScanner.LanServer a, LanScanner.LanServer b) {
        boolean aOk = a.latencyState == LanScanner.LATENCY_OK && a.latencyMs >= 0L;
        boolean bOk = b.latencyState == LanScanner.LATENCY_OK && b.latencyMs >= 0L;
        if (aOk != bOk) {
            return aOk ? -1 : 1;
        }
        if (aOk) {
            int byLatency = Long.compare(a.latencyMs, b.latencyMs);
            if (byLatency != 0) {
                return byLatency;
            }
        }
        return Long.compare(a.firstSeenAt, b.firstSeenAt);
    }

    private String buildLanSignature(List<LanScanner.LanServer> sorted) {
        StringBuilder builder = new StringBuilder();
        for (LanScanner.LanServer server : sorted) {
            builder.append(server.address())
                    .append('#').append(server.latencyState)
                    .append('#').append(server.latencyMs)
                    .append('#').append(server.motd)
                    .append(';');
        }
        return builder.toString();
    }

    private void addEmptyView(String text) {
        if (lanEmptyView == null || lanListContainer == null) {
            return;
        }
        lanEmptyView.setText(text);
        lanEmptyView.setTextColor(COLOR_TEXT_MUTED);
        lanListContainer.addView(lanEmptyView);
    }

    private View createServerRow(final LanScanner.LanServer server) {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundResource(R.drawable.bg_hex_row);
        row.setPadding(dp(12), dp(10), dp(12), dp(10));
        row.setClickable(true);
        row.setFocusable(true);

        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowParams.bottomMargin = dp(8);
        row.setLayoutParams(rowParams);

        LinearLayout textContainer = new LinearLayout(getContext());
        textContainer.setOrientation(LinearLayout.VERTICAL);
        textContainer.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(textContainer);

        TextView motdView = new TextView(getContext());
        motdView.setText(TextUtils.isEmpty(server.motd) ? "Minecraft 服务器" : server.motd);
        motdView.setTextColor(COLOR_TEXT_PRIMARY);
        motdView.setTextSize(14f);
        motdView.setMaxLines(2);
        motdView.setEllipsize(TextUtils.TruncateAt.END);
        textContainer.addView(motdView);

        TextView addressView = new TextView(getContext());
        addressView.setText(server.address());
        addressView.setTextColor(COLOR_TEXT_SECONDARY);
        addressView.setTextSize(11f);
        addressView.setSingleLine(true);
        addressView.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams addressParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        addressParams.topMargin = dp(2);
        addressView.setLayoutParams(addressParams);
        textContainer.addView(addressView);

        TextView badge = createLatencyBadge(badgeStateOf(server), server.latencyMs);
        LinearLayout.LayoutParams badgeParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        badgeParams.leftMargin = dp(8);
        badge.setLayoutParams(badgeParams);
        row.addView(badge);

        // ☆ / ★ 收藏：把 motd + 当前延迟一起存进收藏夹
        TextView star = createStarButton(server.address(),
                TextUtils.isEmpty(server.motd) ? "" : server.motd,
                server.latencyState == LanScanner.LATENCY_OK ? server.latencyMs : -1L);
        LinearLayout.LayoutParams starParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        starParams.leftMargin = dp(2);
        star.setLayoutParams(starParams);
        row.addView(star);

        TextView joinView = new TextView(getContext());
        joinView.setText("加入");
        joinView.setTextColor(COLOR_TEXT_PRIMARY);
        joinView.setTextSize(12f);
        joinView.setGravity(Gravity.CENTER);
        joinView.setBackgroundResource(R.drawable.bg_hex_chip);
        joinView.setPadding(dp(14), dp(5), dp(14), dp(5));
        LinearLayout.LayoutParams joinParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        joinParams.leftMargin = dp(8);
        joinView.setLayoutParams(joinParams);
        joinView.setOnClickListener(v -> join(server.address(),
                server.latencyState == LanScanner.LATENCY_OK ? server.latencyMs : -1L));
        row.addView(joinView);

        // 点整行 = 复制地址
        row.setOnClickListener(v -> copyAddress(server.address()));
        return row;
    }

    // ------------------------------------------------------------------
    // 直连 Ping / 批量测速
    // ------------------------------------------------------------------

    private void doPing() {
        if (pingBusy) {
            cancelDirectQueries();
            if (batchTargets.isEmpty()) {
                showResultError("测速已取消");
            } else {
                for (ServerPing.Address address : batchTargets) {
                    if (!batchResults.containsKey(address.address())) {
                        ServerPing.Result cancelled = new ServerPing.Result();
                        cancelled.error = "已取消";
                        batchResults.put(address.address(), cancelled);
                    }
                }
                renderBatchResults();
            }
            return;
        }
        List<String> lines = splitAddressLines(directInput.getText().toString());
        if (lines.isEmpty()) {
            hideBatchResults();
            showResultError("请输入服务器地址，例如 192.168.1.2:25565");
            return;
        }
        if (lines.size() > MAX_BATCH_TARGETS) {
            showResultError("每批最多测试 " + MAX_BATCH_TARGETS + " 个不同地址，请分批测速");
            return;
        }
        if (lines.size() == 1) {
            pingSingle(lines.get(0));
        } else {
            pingBatch(lines);
        }
    }

    /** 按行拆分输入，去掉空白行并按 host:port 去重。 */
    private List<String> splitAddressLines(String raw) {
        List<String> lines = new ArrayList<>();
        if (TextUtils.isEmpty(raw)) {
            return lines;
        }
        Set<String> seen = new LinkedHashSet<>();
        for (String piece : raw.split("\n")) {
            String line = piece == null ? "" : piece.trim();
            if (line.isEmpty()) {
                continue;
            }
            ServerPing.Address address = ServerPing.parseAddress(line);
            if (address.host.isEmpty()) {
                continue;
            }
            if (seen.add(address.address())) {
                lines.add(line);
                if (lines.size() > MAX_BATCH_TARGETS) break;
            }
        }
        return lines;
    }

    private void pingSingle(String rawAddress) {
        ServerPing.Address address = ServerPing.parseAddress(rawAddress);
        if (address.host.isEmpty()) {
            showResultError("请输入服务器地址，例如 192.168.1.2:25565");
            return;
        }
        cancelDirectQueries();
        hideBatchResults();

        pingBusy = true;
        lastPingedAddress = address.address();
        lastPingMotd = "";
        lastPingOk = false;
        lastPingLatencyMs = -1L;
        updatePingBusyUi();

        resultCard.setVisibility(View.VISIBLE);
        resultJoinButton.setVisibility(View.GONE);
        if (resultStarButton != null) {
            resultStarButton.setVisibility(View.GONE);
        }
        resultMotd.setText("Ping 中…");
        resultInfo.setText(lastPingedAddress);
        resultError.setVisibility(View.GONE);

        final int gen = ++singleGeneration;
        final int session = sessionGeneration;
        singleQuery = ServerPing.pingAsync(address.host, address.port, result -> {
            if (gen != singleGeneration || session != sessionGeneration || !isShowing()) {
                return;
            }
            singleQuery = null;
            applyPingResult(result);
        });
    }

    private void applyPingResult(ServerPing.Result result) {
        try {
            pingBusy = false;
            updatePingBusyUi();

            if (!isShowing()) {
                return;
            }

            if (result == null || !result.ok) {
                lastPingOk = false;
                lastPingMotd = "";
                lastPingLatencyMs = -1L;
                resultJoinButton.setVisibility(View.GONE);
                if (resultStarButton != null) {
                    resultStarButton.setVisibility(View.GONE);
                }
                resultMotd.setText("无法连接");
                resultInfo.setText(lastPingedAddress);
                String message = result == null || TextUtils.isEmpty(result.error) ? "Ping 失败" : result.error;
                showResultError(message);
                return;
            }

            lastPingOk = true;
            lastPingLatencyMs = result.latencyMs;
            lastPingMotd = TextUtils.isEmpty(result.motd) ? "" : result.motd;
            resultError.setVisibility(View.GONE);
            resultMotd.setText(TextUtils.isEmpty(result.motd) ? "（无描述）" : result.motd);

            StringBuilder info = new StringBuilder();
            info.append("在线 ").append(result.online).append("/").append(result.max);
            if (result.latencyMs >= 0) {
                info.append(result.pongVerified ? " · RTT " : " · TCP 建连 ")
                        .append(result.latencyMs).append(" ms");
            }
            if (!TextUtils.isEmpty(result.versionName)) {
                info.append(" · ").append(result.versionName);
            }
            resultInfo.setText(info.toString());

            resultCard.setVisibility(View.VISIBLE);
            resultJoinButton.setVisibility(View.VISIBLE);
            refreshResultStar();
        } catch (RuntimeException ignored) {
            // 弹窗已销毁等极端情况
        }
    }

    private void pingBatch(List<String> lines) {
        cancelDirectQueries();
        final int gen = batchGeneration;
        final int session = sessionGeneration;
        batchTargets.clear();
        batchResults.clear();
        Set<String> seen = new LinkedHashSet<>();
        for (String line : lines) {
            ServerPing.Address address = ServerPing.parseAddress(line);
            if (address.host.isEmpty()) {
                continue;
            }
            if (seen.add(address.address())) {
                batchTargets.add(address);
            }
        }
        if (batchTargets.isEmpty()) {
            hideBatchResults();
            showResultError("没有可测试的地址");
            return;
        }

        pingBusy = true;
        lastPingedAddress = "";
        lastPingOk = false;
        lastPingLatencyMs = -1L;
        updatePingBusyUi();

        resultCard.setVisibility(View.GONE);
        resultError.setVisibility(View.GONE);
        if (directResultsScroll != null) {
            directResultsScroll.setVisibility(View.VISIBLE);
        }
        renderBatchResults();

        final int total = batchTargets.size();
        for (ServerPing.Address address : new ArrayList<>(batchTargets)) {
            batchQueries.add(ServerPing.pingAsync(address.host, address.port, DIRECT_BATCH_TIMEOUT_MS, result -> {
                if (gen != batchGeneration || session != sessionGeneration || !isShowing()) {
                    return;
                }
                batchResults.put(address.address(), result == null ? new ServerPing.Result() : result);
                scheduleBatchRender();
                if (batchResults.size() >= total) {
                    pingBusy = false;
                    batchQueries.clear();
                    updatePingBusyUi();
                }
            }));
        }
    }

    private void hideBatchResults() {
        batchGeneration++;
        for (ServerPing.Query query : batchQueries) query.cancel();
        batchQueries.clear();
        uiHandler.removeCallbacks(batchRenderer);
        batchRenderPending = false;
        batchTargets.clear();
        batchResults.clear();
        if (directResultsContainer != null) {
            directResultsContainer.removeAllViews();
        }
        if (directResultsScroll != null) {
            directResultsScroll.setVisibility(View.GONE);
        }
    }

    private void renderBatchResults() {
        if (directResultsContainer == null) {
            return;
        }
        directResultsContainer.removeAllViews();
        List<ServerPing.Address> sorted = new ArrayList<>(batchTargets);
        sorted.sort(this::compareBatch);
        for (ServerPing.Address address : sorted) {
            directResultsContainer.addView(createBatchRow(address, batchResults.get(address.address())));
        }
    }

    private void scheduleBatchRender() {
        if (!batchRenderPending) {
            batchRenderPending = true;
            uiHandler.postDelayed(batchRenderer, 100L);
        }
    }

    /** 测出的按延迟升序，失败次之，仍在测的排最后。 */
    private int compareBatch(ServerPing.Address a, ServerPing.Address b) {
        ServerPing.Result ra = batchResults.get(a.address());
        ServerPing.Result rb = batchResults.get(b.address());
        int rankA = batchRank(ra);
        int rankB = batchRank(rb);
        if (rankA != rankB) {
            return rankA - rankB;
        }
        if (rankA == 0) {
            int byLatency = Long.compare(ra.latencyMs, rb.latencyMs);
            if (byLatency != 0) {
                return byLatency;
            }
        }
        return Integer.compare(batchTargets.indexOf(a), batchTargets.indexOf(b));
    }

    private static int batchRank(ServerPing.Result result) {
        if (result == null) {
            return 2; // 还在测
        }
        return result.ok ? 0 : 1;
    }

    private View createBatchRow(final ServerPing.Address address, final ServerPing.Result result) {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundResource(R.drawable.bg_hex_row);
        row.setPadding(dp(12), dp(9), dp(12), dp(9));

        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowParams.bottomMargin = dp(8);
        row.setLayoutParams(rowParams);

        LinearLayout textContainer = new LinearLayout(getContext());
        textContainer.setOrientation(LinearLayout.VERTICAL);
        textContainer.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(textContainer);

        TextView motdView = new TextView(getContext());
        if (result == null) {
            motdView.setText("测速中…");
        } else if (!result.ok) {
            motdView.setText("已取消".equals(result.error) ? "已取消" : "无法连接");
        } else {
            motdView.setText(TextUtils.isEmpty(result.motd) ? "（无描述）" : result.motd);
        }
        motdView.setTextColor(COLOR_TEXT_PRIMARY);
        motdView.setTextSize(13f);
        motdView.setMaxLines(2);
        motdView.setEllipsize(TextUtils.TruncateAt.END);
        textContainer.addView(motdView);

        TextView infoView = new TextView(getContext());
        infoView.setTextSize(11f);
        infoView.setTextColor(COLOR_TEXT_SECONDARY);
        infoView.setSingleLine(true);
        infoView.setEllipsize(TextUtils.TruncateAt.END);
        if (result != null && result.ok) {
            infoView.setText("在线 " + result.online + "/" + result.max + " · " + address.address());
        } else {
            infoView.setText(address.address() + (result != null && !TextUtils.isEmpty(result.error)
                    ? " · " + result.error : ""));
        }
        LinearLayout.LayoutParams infoParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        infoParams.topMargin = dp(2);
        infoView.setLayoutParams(infoParams);
        textContainer.addView(infoView);

        TextView badge = createLatencyBadge(
                result == null ? BADGE_PENDING : (result.ok ? BADGE_OK : BADGE_FAILED),
                result == null ? -1L : result.latencyMs);
        LinearLayout.LayoutParams badgeParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        badgeParams.leftMargin = dp(8);
        badge.setLayoutParams(badgeParams);
        row.addView(badge);

        // ☆ / ★ 收藏：直连批量结果同样可收藏（未知结果也能先收藏地址）
        TextView star = createStarButton(address.address(),
                result != null && result.ok ? result.motd : "",
                result != null && result.ok ? result.latencyMs : -1L);
        LinearLayout.LayoutParams starParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        starParams.leftMargin = dp(2);
        star.setLayoutParams(starParams);
        row.addView(star);

        TextView joinView = new TextView(getContext());
        joinView.setText("加入");
        joinView.setTextColor(COLOR_TEXT_PRIMARY);
        joinView.setTextSize(12f);
        joinView.setGravity(Gravity.CENTER);
        joinView.setBackgroundResource(R.drawable.bg_hex_chip);
        joinView.setPadding(dp(14), dp(5), dp(14), dp(5));
        LinearLayout.LayoutParams joinParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        joinParams.leftMargin = dp(8);
        joinView.setLayoutParams(joinParams);
        joinView.setOnClickListener(v -> join(address.address(),
                result != null && result.ok ? result.latencyMs : -1L));
        row.addView(joinView);

        row.setOnClickListener(v -> copyAddress(address.address()));
        return row;
    }

    private void updatePingBusyUi() {
        if (pingButton == null) {
            return;
        }
        if (pingBusy) {
            pingButton.setText("取消测速");
            pingButton.setEnabled(true);
            pingButton.setAlpha(1f);
        } else {
            pingButton.setText("测速");
            pingButton.setEnabled(true);
            pingButton.setAlpha(1f);
        }
    }

    private void showResultError(String message) {
        try {
            resultCard.setVisibility(View.VISIBLE);
            resultJoinButton.setVisibility(View.GONE);
            if (resultStarButton != null) {
                resultStarButton.setVisibility(View.GONE);
            }
            resultError.setText(message);
            resultError.setVisibility(View.VISIBLE);
        } catch (RuntimeException ignored) {
            // 忽略
        }
    }

    // ------------------------------------------------------------------
    // 延迟徽章
    // ------------------------------------------------------------------

    private static int badgeStateOf(LanScanner.LanServer server) {
        if (server.latencyState == LanScanner.LATENCY_OK && server.latencyMs >= 0L) {
            return BADGE_OK;
        }
        if (server.latencyState == LanScanner.LATENCY_PENDING) {
            return BADGE_PENDING;
        }
        if (server.latencyState == LanScanner.LATENCY_FAILED) {
            return BADGE_FAILED;
        }
        return BADGE_UNKNOWN;
    }

    private TextView createLatencyBadge(int state, long latencyMs) {
        TextView badge = new TextView(getContext());
        badge.setTextSize(11f);
        badge.setGravity(Gravity.CENTER);
        badge.setSingleLine(true);
        badge.setPadding(dp(8), dp(3), dp(8), dp(3));
        bindLatencyBadge(badge, state, latencyMs);
        return badge;
    }

    private void bindLatencyBadge(TextView badge, int state, long latencyMs) {
        if (badge == null) {
            return;
        }
        if (state == BADGE_FAILED) {
            badge.setText("超时");
            badge.setTextColor(COLOR_LATENCY_MUTED);
            badge.setBackgroundResource(R.drawable.bg_hex_latency_gray);
            return;
        }
        if (state == BADGE_PENDING || state == BADGE_UNKNOWN || latencyMs < 0L) {
            badge.setText("测速中");
            badge.setTextColor(COLOR_LATENCY_MUTED);
            badge.setBackgroundResource(R.drawable.bg_hex_latency_gray);
            return;
        }
        badge.setText(latencyMs + "ms");
        if (latencyMs < 60L) {
            badge.setTextColor(COLOR_LATENCY_GREEN);
            badge.setBackgroundResource(R.drawable.bg_hex_latency_green);
        } else if (latencyMs <= 150L) {
            badge.setTextColor(COLOR_LATENCY_YELLOW);
            badge.setBackgroundResource(R.drawable.bg_hex_latency_yellow);
        } else {
            badge.setTextColor(COLOR_LATENCY_RED);
            badge.setBackgroundResource(R.drawable.bg_hex_latency_red);
        }
    }

    // ------------------------------------------------------------------
    // 收藏夹
    // ------------------------------------------------------------------

    /** 从 SharedPreferences 重新读一遍收藏（只在打开弹窗 / 收藏动作后调用，渲染时不读盘）。 */
    private void reloadFavorites() {
        favorites.clear();
        try {
            favorites.addAll(HexServerFavorites.load(getContext()));
        } catch (RuntimeException ignored) {
            // 存储异常时当作空收藏，不影响大厅使用
        }
    }

    /** 是否已收藏，语义等价于 {@link HexServerFavorites#contains}，只是走内存副本。 */
    private boolean isFavorite(String address) {
        if (TextUtils.isEmpty(address)) {
            return false;
        }
        String target = address.trim();
        for (HexServerFavorites.Entry entry : favorites) {
            if (entry != null && entry.address != null && entry.address.equalsIgnoreCase(target)) {
                return true;
            }
        }
        return false;
    }

    /** 点 ☆ / ★：收藏或取消收藏，并立刻同步所有列表的星标状态。 */
    private void toggleFavorite(String address, String motd, long latencyMs) {
        if (TextUtils.isEmpty(address)) {
            return;
        }
        String target = address.trim();
        boolean existed = isFavorite(target);
        try {
            if (existed) {
                HexServerFavorites.remove(getContext(), target);
            } else {
                HexServerFavorites.addOrUpdate(getContext(), target, motd, latencyMs);
            }
        } catch (RuntimeException e) {
            toast("收藏操作失败");
            return;
        }
        syncFavoriteViews();
        toast(existed ? "已取消收藏 " + target : "已收藏 " + target);
    }

    /** 从收藏列表里移除一条。 */
    private void removeFavorite(String address) {
        if (TextUtils.isEmpty(address)) {
            return;
        }
        String target = address.trim();
        try {
            HexServerFavorites.remove(getContext(), target);
        } catch (RuntimeException ignored) {
            // 存储异常时仍然重绘，界面保持一致
        }
        syncFavoriteViews();
        toast("已取消收藏 " + target);
    }

    /** 收藏数据变了以后，把三个列表的 ☆ / ★ 与计数统一刷一遍。 */
    private void syncFavoriteViews() {
        reloadFavorites();
        lastLanSignature = "";
        renderLanList(latestServers);
        renderBatchResults();
        refreshResultStar();
        renderFavorites();
        refreshStats();
    }

    private void refreshResultStar() {
        if (resultStarButton == null) {
            return;
        }
        boolean visible = lastPingOk && !TextUtils.isEmpty(lastPingedAddress);
        resultStarButton.setVisibility(visible ? View.VISIBLE : View.GONE);
        if (visible) {
            applyStarState(resultStarButton, isFavorite(lastPingedAddress));
        }
    }

    /** 局域网 / 直连结果行右侧的 ☆ 按钮。 */
    private TextView createStarButton(final String address, final String motd, final long latencyMs) {
        TextView star = new TextView(getContext());
        star.setTextSize(18f);
        star.setGravity(Gravity.CENTER);
        star.setSingleLine(true);
        star.setMinWidth(dp(30));
        star.setPadding(dp(5), dp(2), dp(5), dp(2));
        applyStarState(star, isFavorite(address));
        star.setOnClickListener(v -> toggleFavorite(address, motd, latencyMs));
        return star;
    }

    private void applyStarState(TextView star, boolean favorited) {
        if (star == null) {
            return;
        }
        star.setText(favorited ? "★" : "☆");
        star.setTextColor(favorited ? COLOR_BRAND_PURPLE : COLOR_TEXT_MUTED);
        star.setContentDescription(favorited ? "取消收藏" : "收藏");
    }

    /** 收藏分区列表。 */
    private void renderFavorites() {
        if (favListContainer == null) {
            return;
        }
        favListContainer.removeAllViews();
        if (favorites.isEmpty()) {
            if (favEmptyView != null) {
                favEmptyView.setText("还没有收藏的服务器\n在局域网或直连结果里点 ☆ 收藏");
                favListContainer.addView(favEmptyView);
            }
            return;
        }
        List<HexServerFavorites.Entry> snapshot = new ArrayList<>(favorites);
        for (HexServerFavorites.Entry entry : snapshot) {
            if (entry == null || TextUtils.isEmpty(entry.address)) {
                continue;
            }
            favListContainer.addView(createFavoriteRow(entry));
        }
    }

    private View createFavoriteRow(final HexServerFavorites.Entry entry) {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundResource(R.drawable.bg_hex_fav_row);
        row.setPadding(dp(12), dp(10), dp(12), dp(10));
        row.setClickable(true);
        row.setFocusable(true);

        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowParams.bottomMargin = dp(8);
        row.setLayoutParams(rowParams);

        LinearLayout textContainer = new LinearLayout(getContext());
        textContainer.setOrientation(LinearLayout.VERTICAL);
        textContainer.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(textContainer);

        TextView motdView = new TextView(getContext());
        motdView.setText(TextUtils.isEmpty(entry.motd) ? "（无描述）" : entry.motd);
        motdView.setTextColor(COLOR_TEXT_PRIMARY);
        motdView.setTextSize(14f);
        motdView.setMaxLines(2);
        motdView.setEllipsize(TextUtils.TruncateAt.END);
        textContainer.addView(motdView);

        TextView addressView = new TextView(getContext());
        addressView.setText(entry.address);
        addressView.setTextColor(COLOR_TEXT_SECONDARY);
        addressView.setTextSize(11f);
        addressView.setSingleLine(true);
        addressView.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams addressParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        addressParams.topMargin = dp(2);
        addressView.setLayoutParams(addressParams);
        textContainer.addView(addressView);

        if (!TextUtils.isEmpty(entry.note)) {
            TextView noteView = new TextView(getContext());
            noteView.setText(entry.note);
            noteView.setTextColor(COLOR_TEXT_MUTED);
            noteView.setTextSize(11f);
            noteView.setSingleLine(true);
            noteView.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams noteParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            noteParams.topMargin = dp(2);
            noteView.setLayoutParams(noteParams);
            textContainer.addView(noteView);
        }

        TextView badge;
        if (entry.lastLatencyMs >= 0L) {
            badge = createLatencyBadge(BADGE_OK, entry.lastLatencyMs);
        } else {
            badge = new TextView(getContext());
            badge.setText("未测");
            badge.setTextColor(COLOR_TEXT_MUTED);
            badge.setTextSize(11f);
            badge.setGravity(Gravity.CENTER);
            badge.setSingleLine(true);
            badge.setPadding(dp(8), dp(3), dp(8), dp(3));
            badge.setBackgroundResource(R.drawable.bg_hex_latency_gray);
        }
        LinearLayout.LayoutParams badgeParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        badgeParams.leftMargin = dp(8);
        badge.setLayoutParams(badgeParams);
        row.addView(badge);

        TextView joinView = new TextView(getContext());
        joinView.setText("加入");
        joinView.setTextColor(COLOR_TEXT_PRIMARY);
        joinView.setTextSize(12f);
        joinView.setGravity(Gravity.CENTER);
        joinView.setBackgroundResource(R.drawable.bg_hex_chip);
        joinView.setPadding(dp(12), dp(5), dp(12), dp(5));
        LinearLayout.LayoutParams joinParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        joinParams.leftMargin = dp(8);
        joinView.setLayoutParams(joinParams);
        joinView.setOnClickListener(v -> join(entry.address,
                entry.lastLatencyMs >= 0L ? entry.lastLatencyMs : -1L));
        row.addView(joinView);

        TextView cancelView = new TextView(getContext());
        cancelView.setText("取消收藏");
        cancelView.setTextColor(COLOR_TEXT_MUTED);
        cancelView.setTextSize(11f);
        cancelView.setGravity(Gravity.CENTER);
        cancelView.setSingleLine(true);
        cancelView.setPadding(dp(6), dp(6), 0, dp(6));
        LinearLayout.LayoutParams cancelParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cancelParams.leftMargin = dp(4);
        cancelView.setLayoutParams(cancelParams);
        cancelView.setOnClickListener(v -> removeFavorite(entry.address));
        row.addView(cancelView);

        // 点整行 = 复制地址
        row.setOnClickListener(v -> copyAddress(entry.address));
        return row;
    }

    /** 底部统计：局域网 x 个 · 收藏 y 个 · 基线 z ms。 */
    private void refreshStats() {
        if (statsView == null) {
            return;
        }
        String baseline = lastBaselineAvgMs >= 0L ? lastBaselineAvgMs + " ms" : "--";
        statsView.setText("局域网 " + latestServers.size() + " 个 · 收藏 " + favorites.size()
                + " 个 · 基线 " + baseline);
    }

    private void toast(String message) {
        try {
            Toast.makeText(getContext(), message, Toast.LENGTH_SHORT).show();
        } catch (RuntimeException ignored) {
            // 弹窗已销毁
        }
    }

    // ------------------------------------------------------------------
    // 用户动作
    // ------------------------------------------------------------------

    private void join(String address, long latencyMs) {
        if (TextUtils.isEmpty(address)) {
            return;
        }
        if (latencyMs > HIGH_LATENCY_MS && isShowing()) {
            confirmHighLatencyJoin(address, latencyMs);
            return;
        }
        performJoin(address);
    }

    private void performJoin(String address) {
        if (callback != null) {
            try {
                callback.onJoinRequested(address);
            } catch (RuntimeException ignored) {
                // 宿主异常不应影响弹窗关闭
            }
        }
        dismiss();
    }

    private void confirmHighLatencyJoin(final String address, long latencyMs) {
        dismissConfirmDialog();
        try {
            confirmDialog = new AlertDialog.Builder(getContext())
                    .setMessage("延迟较高（" + latencyMs + " ms），仍要加入吗？")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("仍要加入", (dialog, which) -> performJoin(address))
                    .create();
            confirmDialog.show();
        } catch (RuntimeException e) {
            // 主题不支持时直接加入，别卡住用户
            performJoin(address);
        }
    }

    private void dismissConfirmDialog() {
        AlertDialog dialog = confirmDialog;
        confirmDialog = null;
        if (dialog != null) {
            try {
                dialog.dismiss();
            } catch (RuntimeException ignored) {
                // 已关闭
            }
        }
    }

    private void copyAddress(String address) {
        if (TextUtils.isEmpty(address)) {
            return;
        }
        try {
            ClipboardManager manager = (ClipboardManager) getContext().getSystemService(Context.CLIPBOARD_SERVICE);
            if (manager != null) {
                manager.setPrimaryClip(ClipData.newPlainText("server", address));
            }
            Toast.makeText(getContext(), "已复制 " + address, Toast.LENGTH_SHORT).show();
        } catch (RuntimeException ignored) {
            // 剪贴板不可用时不崩
        }
    }

    private int dp(float value) {
        return (int) (value * getContext().getResources().getDisplayMetrics().density + 0.5f);
    }
}
