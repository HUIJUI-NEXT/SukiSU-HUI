package com.tungsten.fcl.ui.main.hex;

import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.StatFs;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.TextView;
import android.widget.ProgressBar;
import android.widget.Toast;

import com.mio.data.Renderer;
import com.mio.manager.RendererManager;
import com.tungsten.fcl.R;
import com.tungsten.fcl.game.FCLGameRepository;
import com.tungsten.fcl.setting.Profile;
import com.tungsten.fcl.setting.Profiles;
import com.tungsten.fcl.setting.VersionSetting;
import com.tungsten.fclauncher.utils.FCLPath;
import com.tungsten.fclcore.util.platform.MemoryUtils;
import com.tungsten.fcllibrary.component.dialog.FCLAlertDialog;
import com.tungsten.fcllibrary.component.theme.ThemeEngine;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import java.util.Arrays;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

/**
 * 「体检 &amp; 修复」弹窗：启动前的 5 项稳定性自检。
 *
 * <p>体检项（后台线程逐项检测，结果回填到列表）：</p>
 * <ol>
 *     <li>Java 运行时：内置 JRE 8/17/21/25 是否解压完整；</li>
 *     <li>渲染器库：渲染器列表里的 native so 是否都能定位；</li>
 *     <li>存储空间：外置存储剩余空间；</li>
 *     <li>当前实例：选中版本、version json、最大内存是否合理；</li>
 *     <li>缓存体积：{@link FCLPath#CACHE_DIR} 下的临时文件占用。</li>
 * </ol>
 *
 * <p>两项修复操作均带二次确认：「清缓存」只删应用缓存目录内容，不会碰实例/存档；
 * 「重置当前实例设置」把该版本设置恢复为跟随全局。</p>
 */
public class HexHealthDialog extends Dialog {

    /** 缓存的清理阈值：超过 2GB 才提示可清理。 */
    private static final long CACHE_WARN_BYTES = 2L * 1024L * 1024L * 1024L;
    /** 存储空间阈值：1GB 危险，3GB 警告。 */
    private static final long STORAGE_BAD_MB = 1024L;
    private static final long STORAGE_WARN_MB = 3L * 1024L;

    private static final int LEVEL_OK = 0;
    private static final int LEVEL_WARN = 1;
    private static final int LEVEL_BAD = 2;

    /** 每一行的状态徽章 / 副标题 / 右侧文字，顺序与体检项一致。 */
    private static final int[] BADGE_IDS = {
            R.id.health_badge_java,
            R.id.health_badge_renderer,
            R.id.health_badge_storage,
            R.id.health_badge_instance,
            R.id.health_badge_cache
    };
    private static final int[] SUB_IDS = {
            R.id.health_sub_java,
            R.id.health_sub_renderer,
            R.id.health_sub_storage,
            R.id.health_sub_instance,
            R.id.health_sub_cache
    };
    private static final int[] VALUE_IDS = {
            R.id.health_value_java,
            R.id.health_value_renderer,
            R.id.health_value_storage,
            R.id.health_value_instance,
            R.id.health_value_cache
    };

    private final Context context;
    private Context paletteContext;
    private final Item[] displayedItems = new Item[BADGE_IDS.length];
    private final Runnable themeListener = this::refreshPalette;
    private boolean checking;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ThreadPoolExecutor executor = (ThreadPoolExecutor) Executors.newFixedThreadPool(1);
    private Future<?> checksTask;
    private final AtomicBoolean maintenanceRunning = new AtomicBoolean();
    /** 每次「重新检测」自增，旧的异步结果直接丢弃。 */
    private volatile int generation;
    private volatile boolean destroyed;

    public HexHealthDialog(Context context) {
        super(context);
        this.context = context;
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        setContentView(R.layout.dialog_hcl_health);
        setCanceledOnTouchOutside(true);
        setupWindow();
        bindViews();
        refreshPalette();
        runChecks();
    }

    private void setupWindow() {
        Window window = getWindow();
        if (window == null) {
            return;
        }
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        DisplayMetrics metrics = context.getResources().getDisplayMetrics();
        WindowManager.LayoutParams params = window.getAttributes();
        params.width = (int) (metrics.widthPixels * 0.92f);
        params.height = (int) (metrics.heightPixels * 0.86f);
        params.gravity = Gravity.CENTER;
        window.setAttributes(params);
    }

    private void bindViews() {
        View recheck = findViewById(R.id.health_recheck);
        if (recheck != null) {
            recheck.setOnClickListener(v -> runChecks());
        }
        View clearCache = findViewById(R.id.health_clear_cache);
        if (clearCache != null) {
            clearCache.setOnClickListener(v -> confirmClearCache());
        }
        View reset = findViewById(R.id.health_reset_instance);
        if (reset != null) {
            reset.setOnClickListener(v -> confirmResetInstance());
        }
        View close = findViewById(R.id.health_close);
        if (close != null) {
            close.setOnClickListener(v -> dismiss());
        }
    }

    // ---------------------------------------------------------------- 体检

    private void runChecks() {
        if (destroyed || maintenanceRunning.get() || checking) return;
        final int runId = ++generation;
        cancelChecks();
        checking = true;
        TextView recheck = findViewById(R.id.health_recheck);
        if (recheck != null) {
            recheck.setEnabled(false);
            recheck.setAlpha(0.5f);
            recheck.setText(R.string.hcl_health_running);
        }
        resetRows();
        try {
            checksTask = executor.submit(() -> {
                List<Supplier<Item>> checks = Arrays.asList(this::checkJavaRuntime, this::checkRenderers,
                        this::checkStorage, this::checkSelectedInstance, this::checkCache);
                for (int i = 0; i < checks.size(); i++) {
                    if (destroyed || runId != generation || Thread.currentThread().isInterrupted()) return;
                    Item result;
                    try { result = checks.get(i).get(); }
                    catch (Exception e) { result = new Item(LEVEL_WARN, "未知", "检测失败：" + describe(e)); }
                    if (destroyed || runId != generation || Thread.currentThread().isInterrupted()) return;
                    postResult(runId, i, result);
                }
            });
        } catch (RejectedExecutionException ignored) {
            checking = false;
            TextView summary = findViewById(R.id.hcl_health_summary);
            if (!destroyed && summary != null) summary.setText(R.string.hcl_health_check_error);
        }
    }

    private void cancelChecks() {
        if (checksTask != null) checksTask.cancel(true);
        // Remove obsolete queued FutureTasks instead of retaining repeated recheck taps.
        executor.purge();
    }

    private boolean beginMaintenance() {
        if (destroyed || !maintenanceRunning.compareAndSet(false, true)) return false;
        generation++;
        cancelChecks();
        checking = false;
        setMaintenanceControls(false);
        TextView summary = findViewById(R.id.hcl_health_summary);
        if (summary != null) summary.setText(R.string.hcl_health_maintenance);
        ProgressBar progress = findViewById(R.id.hcl_health_progress);
        if (progress != null) progress.setIndeterminate(true);
        return true;
    }

    private void finishMaintenance() {
        mainHandler.post(() -> {
            maintenanceRunning.set(false);
            if (!destroyed) {
                ProgressBar progress = findViewById(R.id.hcl_health_progress);
                if (progress != null) progress.setIndeterminate(false);
                setMaintenanceControls(true);
                runChecks();
            }
        });
    }

    private void setMaintenanceControls(boolean enabled) {
        int[] ids = {R.id.health_clear_cache, R.id.health_reset_instance, R.id.health_recheck};
        for (int id : ids) {
            View control = findViewById(id);
            if (control != null) { control.setEnabled(enabled); control.setAlpha(enabled ? 1f : 0.4f); }
        }
    }

    private void postResult(int runId, int index, Item item) {
        mainHandler.post(() -> {
            if (destroyed || runId != generation) {
                return;
            }
            displayedItems[index] = item;
            render(index, item);
            updateCheckProgress();
        });
    }

    private void resetRows() {
        Arrays.fill(displayedItems, null);
        for (int i = 0; i < BADGE_IDS.length; i++) {
            View badge = findViewById(BADGE_IDS[i]);
            TextView sub = findViewById(SUB_IDS[i]);
            TextView value = findViewById(VALUE_IDS[i]);
            if (badge != null) {
                setBadgeColor(badge, paletteContext.getColor(R.color.hcl_tools_secondary));
            }
            if (sub != null) {
                sub.setText("检测中…");
            }
            if (value != null) {
                value.setText("—");
                value.setTextColor(paletteContext.getColor(R.color.hcl_tools_secondary));
            }
        }
        updateCheckProgress();
    }

    private void render(int index, Item item) {
        if (index < 0 || index >= BADGE_IDS.length) {
            return;
        }
        View badge = findViewById(BADGE_IDS[index]);
        TextView sub = findViewById(SUB_IDS[index]);
        TextView value = findViewById(VALUE_IDS[index]);
        if (badge != null) {
            setBadgeColor(badge, levelColor(item.level));
        }
        if (sub != null) {
            sub.setText(item.subtitle);
        }
        if (value != null) {
            value.setText(item.value);
            value.setTextColor(levelColor(item.level));
        }
    }

    private void updateCheckProgress() {
        int complete = 0;
        int warnings = 0;
        int errors = 0;
        for (Item item : displayedItems) {
            if (item == null) continue;
            complete++;
            if (item.level == LEVEL_WARN) warnings++;
            if (item.level == LEVEL_BAD) errors++;
        }
        ProgressBar progress = findViewById(R.id.hcl_health_progress);
        if (progress != null) progress.setProgress(complete);
        TextView summary = findViewById(R.id.hcl_health_summary);
        if (summary != null) {
            if (complete < displayedItems.length) {
                summary.setText(context.getString(R.string.hcl_health_progress, complete, displayedItems.length));
            } else if (warnings == 0 && errors == 0) {
                summary.setText(context.getString(R.string.hcl_health_done_ok, complete));
            } else {
                summary.setText(context.getString(R.string.hcl_health_done_attention,
                        complete - warnings - errors, warnings, errors));
            }
        }
        if (complete == displayedItems.length) {
            checking = false;
            TextView recheck = findViewById(R.id.health_recheck);
            if (recheck != null) {
                recheck.setEnabled(!maintenanceRunning.get());
                recheck.setAlpha(1f);
                recheck.setText("重新检测");
            }
        }
    }

    private void setBadgeColor(View badge, int color) {
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(color);
        badge.setBackground(dot);
    }

    private void refreshPalette() {
        if (destroyed) return;
        Configuration configuration = new Configuration(context.getResources().getConfiguration());
        configuration.uiMode = (configuration.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                | (ThemeEngine.isNightMode(context) ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO);
        paletteContext = context.createConfigurationContext(configuration);
        applyPalette(findViewById(android.R.id.content));
        ProgressBar progress = findViewById(R.id.hcl_health_progress);
        if (progress != null) progress.setProgressTintList(ColorStateList.valueOf(paletteContext.getColor(R.color.hcl_tools_accent)));
        for (int i = 0; i < displayedItems.length; i++) {
            if (displayedItems[i] != null) render(i, displayedItems[i]);
            else {
                View badge = findViewById(BADGE_IDS[i]);
                if (badge != null) setBadgeColor(badge, paletteContext.getColor(R.color.hcl_tools_secondary));
            }
        }
    }

    private void applyPalette(View view) {
        if (view == null) return;
        String tag = String.valueOf(view.getTag());
        int background = 0;
        int color = R.color.hcl_tools_secondary;
        switch (tag) {
            case "surface": background = R.drawable.bg_hcl_tools_surface; break;
            case "card": background = R.drawable.bg_hcl_tools_card; break;
            case "action": background = R.drawable.bg_hcl_tools_action; color = R.color.hcl_tools_text; break;
            case "primary": background = R.drawable.bg_hcl_tools_primary; break;
            case "title": color = R.color.hcl_tools_text; break;
            case "accent": color = R.color.hcl_tools_accent; break;
            default: break;
        }
        if (background != 0) view.setBackground(paletteContext.getDrawable(background));
        if (view instanceof TextView) ((TextView) view).setTextColor("primary".equals(tag)
                ? Color.WHITE : paletteContext.getColor(color));
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) applyPalette(group.getChildAt(i));
        }
    }

    private Item checkJavaRuntime() {
        String[] labels = {"8", "11", "17", "21", "25"};
        String[] paths = {
                FCLPath.JAVA_8_PATH,
                FCLPath.JAVA_11_PATH,
                FCLPath.JAVA_17_PATH,
                FCLPath.JAVA_21_PATH,
                FCLPath.JAVA_25_PATH
        };
        List<String> ready = new ArrayList<>();
        for (int i = 0; i < paths.length; i++) {
            if (isJreReady(paths[i])) {
                ready.add(labels[i]);
            }
        }
        if (ready.isEmpty()) {
            return new Item(LEVEL_WARN, "未就绪",
                    "运行环境未解压完成，重新进入 App 或到设置页重新解压");
        }
        String joined = TextUtils.join("/", ready);
        if (ready.size() < labels.length) {
            return new Item(LEVEL_WARN, joined,
                    "运行环境未解压完成，重新进入 App 或到设置页重新解压");
        }
        return new Item(LEVEL_OK, joined, "JRE " + joined + " 就绪");
    }

    /** JRE 目录存在、非空，且能找到 bin/java 或 release 才算解压完成。 */
    private static boolean isJreReady(String path) {
        if (TextUtils.isEmpty(path)) {
            return false;
        }
        File dir = new File(path);
        if (!dir.isDirectory()) {
            return false;
        }
        File[] children = dir.listFiles();
        if (children == null || children.length == 0) {
            return false;
        }
        return new File(dir, "bin/java").exists() || new File(dir, "release").exists();
    }

    private Item checkRenderers() {
        List<Renderer> renderers;
        try {
            renderers = RendererManager.getRendererList();
        } catch (Throwable t) {
            renderers = null;
        }
        if (renderers == null || renderers.isEmpty()) {
            return new Item(LEVEL_WARN, "未发现",
                    "渲染器列表为空，请到设置页检查渲染器插件");
        }
        List<String> missing = new ArrayList<>();
        int available = 0;
        int total = 0;
        for (Renderer renderer : renderers) {
            if (renderer == null) {
                continue;
            }
            total++;
            if (hasRendererLibrary(renderer)) {
                available++;
            } else {
                missing.add(displayName(renderer));
            }
        }
        if (total == 0) {
            return new Item(LEVEL_WARN, "未发现",
                    "渲染器列表为空，请到设置页检查渲染器插件");
        }
        String value = "可用 " + available + "/" + total;
        if (missing.isEmpty()) {
            return new Item(LEVEL_OK, value, "渲染器 so 完整");
        }
        return new Item(LEVEL_WARN, value, "缺失：" + TextUtils.join("、", missing));
    }

    /** 在宿主 native 库目录 / 渲染器自带 path 下定位 glName 对应的 so。 */
    private boolean hasRendererLibrary(Renderer renderer) {
        String glName = safe(renderer.getGlName());
        if (glName.isEmpty()) {
            return false;
        }
        String mapped = glName.endsWith(".so") ? glName : System.mapLibraryName(glName);
        List<String> candidates = new ArrayList<>();

        String nativeDir = null;
        try {
            nativeDir = context.getApplicationInfo().nativeLibraryDir;
        } catch (Throwable ignored) {
            // nativeLibraryDir 在极少数机型上可能为空，后面还有 path / glPath 兜底
        }
        if (!TextUtils.isEmpty(nativeDir)) {
            candidates.add(new File(nativeDir, glName).getAbsolutePath());
            candidates.add(new File(nativeDir, mapped).getAbsolutePath());
        }

        String path = safe(renderer.getPath());
        if (!path.isEmpty()) {
            candidates.add(new File(path, glName).getAbsolutePath());
            candidates.add(new File(path, mapped).getAbsolutePath());
        }

        String glPath = safe(renderer.getGLPath());
        if (!glPath.isEmpty()) {
            candidates.add(glPath);
        }

        for (String candidate : candidates) {
            try {
                if (new File(candidate).isFile()) {
                    return true;
                }
            } catch (Throwable ignored) {
                // 非法路径直接跳过
            }
        }
        return false;
    }

    private static String displayName(Renderer renderer) {
        String name = safe(renderer.getName());
        if (!name.isEmpty()) {
            return name;
        }
        String id = safe(renderer.getId());
        return id.isEmpty() ? "未知渲染器" : id;
    }

    private Item checkStorage() {
        try {
            File target = new File(FCLPath.SHARED_COMMON_DIR);
            try {
                Profile profile = Profiles.getSelectedProfile();
                if (profile != null && profile.getGameDir() != null) target = profile.getGameDir();
            } catch (Exception ignored) { }
            while (!target.exists() && target.getParentFile() != null) target = target.getParentFile();
            StatFs statFs = new StatFs(target.getPath());
            long freeMb = statFs.getAvailableBytes() / 1024L / 1024L;
            String value = formatMb(freeMb);
            if (freeMb < STORAGE_BAD_MB) {
                return new Item(LEVEL_BAD, value, "剩余不足 1 GB，可能影响启动与更新，建议清理手机存储");
            }
            if (freeMb < STORAGE_WARN_MB) {
                return new Item(LEVEL_WARN, value, "剩余空间偏少，建议清理手机存储");
            }
            return new Item(LEVEL_OK, value, "存储空间充足");
        } catch (Throwable t) {
            return new Item(LEVEL_WARN, "未知", "无法读取存储空间");
        }
    }

    private Item checkSelectedInstance() {
        String id;
        try {
            id = Profiles.getSelectedVersion();
        } catch (Throwable t) {
            id = null;
        }
        if (TextUtils.isEmpty(id)) {
            return new Item(LEVEL_WARN, "未选择", "还没有选择版本，先去首页选一个版本");
        }
        try {
            Profile profile = Profiles.getSelectedProfile();
            FCLGameRepository repository = profile.getRepository();
            // 以磁盘上的 version json 为准：仓库异步刷新期间 hasVersion 可能瞬时为空，
            // 直接判「版本不存在」会误报，所以先看文件、再看内存里的版本表。
            File versionJson = repository.getVersionJson(id);
            boolean jsonExists = versionJson != null && versionJson.isFile();
            if (!jsonExists) {
                return new Item(LEVEL_BAD, "需修复", "版本文件缺失：" + id + ".json，请重新下载该版本");
            }
            if (!repository.hasVersion(id)) {
                return new Item(LEVEL_WARN, "读取中",
                        "版本列表可能正在刷新，点「重新检测」再试一次");
            }
            VersionSetting setting = repository.getVersionSetting(id);
            int maxMemory = setting == null ? 0 : setting.getMaxMemory();
            int totalMemory = MemoryUtils.getTotalDeviceMemory(context);
            if (setting != null && setting.isAutoMemory()) {
                return new Item(LEVEL_OK, "自动", "版本 " + id + " · 启动时自动预算内存");
            }
            if (maxMemory <= 0) {
                return new Item(LEVEL_WARN, "需修复",
                        "最大内存为 0，点下方「重置当前实例设置」修复");
            }
            if (totalMemory > 0 && maxMemory > totalMemory) {
                return new Item(LEVEL_WARN, "需修复",
                        "最大内存 " + maxMemory + "MB 超过设备 " + totalMemory
                                + "MB，点下方「重置当前实例设置」修复");
            }
            if (totalMemory > 0 && maxMemory > totalMemory * 3L / 4L) {
                return new Item(LEVEL_WARN, "内存偏高", "已配置 " + maxMemory
                        + "MB，建议为 Android、图形驱动和后台应用保留更多内存");
            }
            return new Item(LEVEL_OK, "正常",
                    "版本 " + id + " · 最大内存 " + maxMemory + "MB");
        } catch (Throwable t) {
            return new Item(LEVEL_BAD, "需修复", "读取实例配置失败：" + describe(t));
        }
    }

    private Item checkCache() {
        String cachePath = FCLPath.CACHE_DIR;
        if (TextUtils.isEmpty(cachePath)) {
            return new Item(LEVEL_WARN, "未知", "缓存目录未初始化");
        }
        try {
            long bytes = MaintenanceFiles.directorySize(new File(cachePath), null);
            String value = formatBytes(bytes);
            if (bytes > CACHE_WARN_BYTES) {
                return new Item(LEVEL_WARN, value, "缓存偏大，点「清缓存」释放空间（不影响存档）");
            }
            return new Item(LEVEL_OK, value, "临时文件占用正常");
        } catch (Throwable t) {
            return new Item(LEVEL_WARN, "未知", "无法统计缓存体积");
        }
    }

    // ---------------------------------------------------------------- 修复

    private void confirmClearCache() {
        new FCLAlertDialog.Builder(context)
                .setTitle("清缓存")
                .setMessage("只会清理临时缓存（下载残留、临时解压文件等），不会删除实例、存档或设置。")
                .setPositiveButton("清理", this::clearCache)
                .setNegativeButton("取消", null)
                .create()
                .show();
    }

    private void clearCache() {
        final String cachePath = FCLPath.CACHE_DIR;
        if (TextUtils.isEmpty(cachePath)) { toast("缓存目录不可用"); return; }
        if (!beginMaintenance()) return;
        try {
            executor.execute(() -> {
                try {
                    MaintenanceFiles.CleanupResult result = MaintenanceFiles.clearCache(
                            new File(cachePath), context.getCacheDir());
                    mainHandler.post(() -> {
                        if (!destroyed) toast("已释放 " + formatBytes(result.freedBytes)
                                + (result.failures > 0 ? "；" + result.failures + " 项未能清理，请稍后重试" : ""));
                    });
                } catch (IOException e) {
                    mainHandler.post(() -> { if (!destroyed) toast("清理未完成：" + describe(e)); });
                } finally {
                    finishMaintenance();
                }
            });
        } catch (RejectedExecutionException e) { finishMaintenance(); }
    }

    private void confirmResetInstance() {
        String id;
        try {
            id = Profiles.getSelectedVersion();
        } catch (Throwable t) {
            id = null;
        }
        if (TextUtils.isEmpty(id)) {
            toast("还没有选择版本");
            return;
        }
        final String versionId = id;
        final FCLGameRepository repository;
        try { repository = Profiles.getSelectedProfile().getRepository(); }
        catch (Exception e) { toast("无法读取当前实例"); return; }
        new FCLAlertDialog.Builder(context)
                .setTitle("重置当前实例设置")
                .setMessage("将把「" + versionId
                        + "」的内存、渲染器等设置恢复为跟随全局，不会删除存档和模组。")
                .setPositiveButton("重置", () -> resetInstance(repository, versionId))
                .setNegativeButton("取消", null)
                .create()
                .show();
    }

    private void resetInstance(final FCLGameRepository repository, final String versionId) {
        if (!beginMaintenance()) return;
        try {
            executor.execute(() -> {
                String message;
                try {
                    if (!repository.hasVersion(versionId)) {
                        message = "版本已不存在，无法重置";
                    } else {
                        repository.globalizeVersionSetting(versionId);
                        repository.saveVersionSetting(versionId);
                        message = "已恢复为跟随全局设置";
                    }
                } catch (Throwable t) {
                    message = "重置失败：" + describe(t);
                }
                final String finalMessage = message;
                mainHandler.post(() -> {
                    if (destroyed) {
                        return;
                    }
                    toast(finalMessage);
                });
                finishMaintenance();
            });
        } catch (RejectedExecutionException ignored) { finishMaintenance(); }
    }

    // ---------------------------------------------------------------- 工具

    private int levelColor(int level) {
        switch (level) {
            case LEVEL_OK:
                return paletteContext.getColor(R.color.hcl_tools_ok);
            case LEVEL_BAD:
                return paletteContext.getColor(R.color.hcl_tools_bad);
            case LEVEL_WARN:
            default:
                return paletteContext.getColor(R.color.hcl_tools_warn);
        }
    }

    private void toast(String text) {
        try {
            Toast.makeText(context, text, Toast.LENGTH_SHORT).show();
        } catch (Throwable ignored) {
            // Toast 在极端情况下会因窗口 token 失效抛异常，体检本身不应因此中断
        }
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }

    private static String describe(Throwable t) {
        String message = t.getMessage();
        return TextUtils.isEmpty(message) ? t.getClass().getSimpleName() : message;
    }

    private static String formatMb(long mb) {
        if (mb >= 1024L) {
            return String.format(Locale.US, "%.1f GB", mb / 1024.0);
        }
        return mb + " MB";
    }

    private static String formatBytes(long bytes) {
        if (bytes <= 0) {
            return "0 B";
        }
        if (bytes < 1024L) {
            return bytes + " B";
        }
        double kb = bytes / 1024.0;
        if (kb < 1024.0) {
            return String.format(Locale.US, "%.0f KB", kb);
        }
        double mb = kb / 1024.0;
        if (mb < 1024.0) {
            return String.format(Locale.US, "%.1f MB", mb);
        }
        return String.format(Locale.US, "%.2f GB", mb / 1024.0);
    }

    @Override
    protected void onStart() {
        super.onStart();
        ThemeEngine.getInstance().addRefreshListener(themeListener);
        refreshPalette();
    }

    @Override
    protected void onStop() {
        destroyed = true;
        ThemeEngine.getInstance().removeRefreshListener(themeListener);
        generation++;
        cancelChecks();
        mainHandler.removeCallbacksAndMessages(null);
        try {
            executor.shutdownNow();
        } catch (Throwable ignored) {
            // ignore
        }
        super.onStop();
    }

    public static void show(Context context) {
        new HexHealthDialog(context).show();
    }

    /** 单项体检结果：状态等级 + 右侧短文字 + 副标题。 */
    private static final class Item {
        final int level;
        final String value;
        final String subtitle;

        Item(int level, String value, String subtitle) {
            this.level = level;
            this.value = value;
            this.subtitle = subtitle;
        }
    }
}
