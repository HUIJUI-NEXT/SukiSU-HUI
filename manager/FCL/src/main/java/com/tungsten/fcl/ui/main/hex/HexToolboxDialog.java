package com.tungsten.fcl.ui.main.hex;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.TextView;
import android.widget.Toast;

import com.tungsten.fcl.R;
import com.tungsten.fcl.game.FCLGameRepository;
import com.tungsten.fcl.setting.Profile;
import com.tungsten.fcl.setting.Profiles;
import com.tungsten.fclauncher.utils.FCLPath;
import com.tungsten.fcllibrary.component.theme.ThemeEngine;

import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.UUID;

/**
 * 「实用工具箱」弹窗：存档备份 / 还原、实例导出、日志与诊断。
 *
 * <p>三个工具卡片，所有文件 IO 都丢到单个后台线程执行，结果回到主线程更新界面：</p>
 * <ol>
 *     <li><b>存档备份 / 还原</b>：把 saves/ 下每个世界（含 level.dat）打包成
 *         {@code 备份目录/<世界名>-yyyyMMdd_HHmmss.zip}；还原时先把同名世界重命名为
 *         {@code <名>.pre-restore-时间戳}，再解压，绝不直接删用户数据。</li>
 *     <li><b>实例导出</b>：把当前选中版本的实例目录（json / jar / fclversion.cfg 等）
 *         打包，跳过 natives/、logs/、crash-reports/ 这类可重建的大目录。</li>
 *     <li><b>日志与诊断</b>：复制日志目录路径、在弹窗内查看最近一次崩溃日志前 200 行、
 *         复制设备信息。</li>
 * </ol>
 *
 * <p>存档目录优先取当前 Profile 的实例运行目录，其次游戏根目录，最后退化为
 * {@link FCLPath#SHARED_COMMON_DIR} + {@code /saves}。备份目录优先
 * {@code /sdcard/HCL/backups/}，创建失败回退到应用外部私有目录。</p>
 */
public class HexToolboxDialog extends Dialog {

    /** 1 MB，日志/体积换算用。 */
    private static final long MB = 1024L * 1024L;
    /** 崩溃日志最多展示多少行。 */
    private static final int MAX_CRASH_LINES = 200;
    /** 还原候选列表最多列出多少个备份。 */
    private static final int MAX_RESTORE_ZIPS = 30;
    private static final String CRASH_PREFIX = "hcl_crash_";
    private static final String CRASH_SUFFIX = ".txt";
    /** 导出实例时跳过的大目录（都能重新生成）。 */
    private static final Set<String> EXPORT_SKIP =
            new HashSet<>(Arrays.asList("natives", "logs", "crash-reports"));

    private final Context context;
    private Context paletteContext;
    private final Runnable themeListener = this::refreshPalette;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private volatile boolean destroyed;
    private final AtomicBoolean operationRunning = new AtomicBoolean();
    private final AtomicBoolean overviewRequested = new AtomicBoolean();
    private volatile boolean hasInstanceForExport;

    private TextView statusView;
    private TextView savesCountView;
    private TextView savesSubView;
    private TextView exportBadgeView;
    private TextView exportSubView;
    private TextView exportButtonView;
    private TextView logSubView;
    private TextView logBadgeView;
    private View crashPanel;
    private TextView crashTitleView;
    private TextView crashTextView;
    private volatile int worldCount;
    private volatile boolean hasCrashLog;

    /** 最近一次导出的 zip 绝对路径（「复制导出路径」用）。 */
    private volatile String lastExportPath;

    public HexToolboxDialog(Context context) {
        super(context);
        this.context = context;
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        setContentView(R.layout.dialog_hcl_tools);
        setCanceledOnTouchOutside(true);

        Window window = getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            WindowManager.LayoutParams params = window.getAttributes();
            DisplayMetrics metrics = context.getResources().getDisplayMetrics();
            params.width = (int) (metrics.widthPixels * 0.92f);
            params.height = (int) (metrics.heightPixels * 0.86f);
            params.gravity = Gravity.CENTER;
            window.setAttributes(params);
        }

        statusView = findViewById(R.id.toolbox_status);
        savesCountView = findViewById(R.id.toolbox_saves_count);
        savesSubView = findViewById(R.id.toolbox_saves_sub);
        exportBadgeView = findViewById(R.id.toolbox_export_badge);
        exportSubView = findViewById(R.id.toolbox_export_sub);
        exportButtonView = findViewById(R.id.toolbox_export_btn);
        logSubView = findViewById(R.id.toolbox_log_sub);
        logBadgeView = findViewById(R.id.toolbox_log_badge);
        crashPanel = findViewById(R.id.toolbox_crash_panel);
        crashTitleView = findViewById(R.id.toolbox_crash_title);
        crashTextView = findViewById(R.id.toolbox_crash_text);

        bind(R.id.toolbox_saves_backup, this::backupAllWorlds);
        bind(R.id.toolbox_saves_restore, this::showRestorePicker);
        bind(R.id.toolbox_saves_open, this::copySavesBackupPath);
        bind(R.id.toolbox_export_btn, this::exportInstance);
        bind(R.id.toolbox_export_open, this::copyExportPath);
        bind(R.id.toolbox_log_open, this::copyLogDirPath);
        bind(R.id.toolbox_crash_view, this::showCrashLog);
        bind(R.id.toolbox_device_copy, this::copyDeviceInfo);
        bind(R.id.toolbox_crash_close, () -> showCrashPanel(false));
        bind(R.id.toolbox_close, this::dismiss);

        refreshPalette();
        refreshOverview();
    }

    // ------------------------------------------------------------ 界面辅助

    private void bind(int id, Runnable action) {
        View view = findViewById(id);
        if (view != null) {
            view.setOnClickListener(v -> {
                try {
                    action.run();
                } catch (Throwable t) {
                    toast("操作失败：" + readable(t));
                }
            });
        }
    }

    private void setStatus(final String text) {
        runOnMain(() -> {
            if (statusView != null) {
                statusView.setText(text);
            }
        });
    }

    private void toast(final String text) {
        runOnMain(() -> {
            try {
                Toast.makeText(context, text, Toast.LENGTH_SHORT).show();
            } catch (Throwable ignored) {
                // 弹窗已销毁或系统 Toast 不可用时不打扰用户
            }
        });
    }

    private void runOnMain(Runnable action) {
        if (destroyed) {
            return;
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action.run();
        } else {
            mainHandler.post(() -> {
                if (!destroyed) {
                    action.run();
                }
            });
        }
    }

    /**
     * 后台执行 + 主线程兜底错误 Toast。
     *
     * @param progress 执行前写进顶部状态胶囊的短文案，可为 null
     */
    private interface BackgroundTask {
        void run() throws Exception;
    }

    private void runAsync(String progress, BackgroundTask task) {
        if (destroyed) return;
        if (!operationRunning.compareAndSet(false, true)) {
            toast("请等待当前操作完成，关闭工具箱可取消操作");
            return;
        }
        if (!TextUtils.isEmpty(progress)) setStatus(progress);
        setActionsBusy(true);
        try {
            executor.execute(() -> {
                try {
                    MaintenanceFiles.checkCancelled();
                    task.run();
                    if (overviewRequested.getAndSet(false) && !destroyed) loadOverview();
                } catch (Exception e) {
                    if (!destroyed) {
                        toast("操作失败：" + readable(e));
                        setStatus("出错");
                    }
                } finally {
                    operationRunning.set(false);
                    setActionsBusy(false);
                }
            });
        } catch (RejectedExecutionException e) {
            operationRunning.set(false);
            setActionsBusy(false);
        }
    }

    private void setActionsBusy(boolean busy) {
        runOnMain(() -> {
            View hint = findViewById(R.id.hcl_tools_busy_hint);
            if (hint != null) hint.setVisibility(busy ? View.VISIBLE : View.GONE);
            int[] actions = { R.id.toolbox_saves_backup, R.id.toolbox_saves_restore,
                    R.id.toolbox_saves_open, R.id.toolbox_export_btn, R.id.toolbox_export_open,
                    R.id.toolbox_log_open, R.id.toolbox_crash_view, R.id.toolbox_device_copy };
            for (int id : actions) {
                View action = findViewById(id);
                if (action != null) {
                    boolean enabled = !busy && (id != R.id.toolbox_export_btn || hasInstanceForExport);
                    action.setEnabled(enabled);
                    action.setAlpha(enabled ? 1f : 0.4f);
                }
            }
        });
    }

    private void showCrashPanel(boolean visible) {
        if (crashPanel != null) crashPanel.setVisibility(visible ? View.VISIBLE : View.GONE);
        View tools = findViewById(R.id.hcl_tools_content);
        if (tools != null) tools.setVisibility(visible ? View.GONE : View.VISIBLE);
    }

    private void refreshPalette() {
        if (destroyed) return;
        Configuration configuration = new Configuration(context.getResources().getConfiguration());
        configuration.uiMode = (configuration.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                | (ThemeEngine.isNightMode(context) ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO);
        paletteContext = context.createConfigurationContext(configuration);
        applyPalette(findViewById(android.R.id.content));
        if (savesCountView != null) {
            savesCountView.setBackgroundColor(Color.TRANSPARENT);
            savesCountView.setTextColor(paletteContext.getColor(worldCount > 0 ? R.color.hcl_tools_ok : R.color.hcl_tools_secondary));
        }
        if (exportBadgeView != null) {
            exportBadgeView.setBackgroundColor(Color.TRANSPARENT);
            exportBadgeView.setTextColor(paletteContext.getColor(hasInstanceForExport ? R.color.hcl_tools_accent : R.color.hcl_tools_secondary));
        }
        if (logBadgeView != null) {
            logBadgeView.setBackgroundColor(Color.TRANSPARENT);
            logBadgeView.setTextColor(paletteContext.getColor(hasCrashLog ? R.color.hcl_tools_warn : R.color.hcl_tools_ok));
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

    private static String readable(Throwable t) {
        if (t == null) {
            return "未知错误";
        }
        String message = t.getMessage();
        if (TextUtils.isEmpty(message)) {
            message = t.getClass().getSimpleName();
        }
        return message;
    }

    // ------------------------------------------------------------ 概览刷新

    private void refreshOverview() {
        if (operationRunning.get()) {
            overviewRequested.set(true);
            return;
        }
        runAsync("正在统计…", this::loadOverview);
    }

    private void loadOverview() throws IOException {
        MaintenanceFiles.checkCancelled();
        // ① 存档
        File savesDir = resolveSavesDir();
        List<File> worlds = listWorlds(savesDir);
        long savesBytes = 0;
        for (File world : worlds) {
            savesBytes += dirSize(world);
        }
        worldCount = worlds.size();
        final String savesLine = savesDir.getAbsolutePath() + "\n合计 " + formatSize(savesBytes);

        // ② 实例
        String id = selectedVersion();
        File versionRoot = null;
        if (!TextUtils.isEmpty(id)) {
            try {
                versionRoot = Profiles.getSelectedProfile().getRepository().getVersionRoot(id);
            } catch (Throwable ignored) {
                versionRoot = null;
            }
        }
        final boolean hasInstance = versionRoot != null && versionRoot.isDirectory();
        hasInstanceForExport = hasInstance;
        final long instanceBytes = hasInstance ? dirSizeSkipping(versionRoot, EXPORT_SKIP) : 0L;
        final String instanceLine = hasInstance
                ? "当前实例：" + id
                : "还没有选择版本，请先在主界面选一个实例";
        final String instanceBadge = hasInstance ? "约 " + formatSize(instanceBytes) : "无实例";

        // ③ 日志
        File latestCrash = latestCrashLog();
        hasCrashLog = latestCrash != null;
        final String latestCrashName = latestCrash == null ? null : latestCrash.getName();
        final String logLine = (TextUtils.isEmpty(FCLPath.LOG_DIR) ? "日志目录不可用" : FCLPath.LOG_DIR)
                + (latestCrashName == null ? "\n暂无崩溃日志，很好" : "\n最近崩溃：" + latestCrashName);

        runOnMain(() -> {
            if (destroyed) {
                return;
            }
            if (statusView != null && "正在统计…".contentEquals(statusView.getText())) {
                statusView.setText("就绪");
            }
            if (savesCountView != null) {
                savesCountView.setText(worldCount + " 个世界");
            }
            if (savesSubView != null) {
                savesSubView.setText(savesLine);
            }
            if (exportBadgeView != null) {
                exportBadgeView.setText(instanceBadge);
            }
            if (exportSubView != null) {
                exportSubView.setText(instanceLine);
            }
            if (exportButtonView != null) {
                boolean enabled = hasInstance && !operationRunning.get();
                exportButtonView.setEnabled(enabled);
                exportButtonView.setAlpha(enabled ? 1f : 0.4f);
                exportButtonView.setText(hasInstance ? "导出 ZIP" : "无可用实例");
            }
            if (logSubView != null) {
                logSubView.setText(logLine);
            }
            if (logBadgeView != null) {
                logBadgeView.setText(latestCrashName == null ? "暂无崩溃日志" : "有崩溃日志");
            }
            refreshPalette();
        });
    }

    // ------------------------------------------------------------ ① 存档备份 / 还原

    /**
     * 始终使用当前实例的实际运行目录，目录尚不存在也不能退到其他实例的存档。
     * 解析已选实例失败时停止维护操作，避免读写到猜测的全局目录。
     */
    private File resolveSavesDir() throws IOException {
        try {
            Profile profile = Profiles.getSelectedProfile();
            if (profile != null) {
                String id = profile.getSelectedVersion();
                File runDir = TextUtils.isEmpty(id) ? profile.getGameDir()
                        : profile.getRepository().getRunDirectory(id);
                if (runDir == null) throw new IOException("当前实例运行目录不可用");
                return new File(runDir, "saves");
            }
        } catch (RuntimeException e) {
            throw new IOException("无法确定当前实例的存档目录，请重新选择实例后重试", e);
        }
        String shared = TextUtils.isEmpty(FCLPath.SHARED_COMMON_DIR)
                ? com.huijui.hcl.core.storage.LauncherStorage.games(Environment.getExternalStorageDirectory()).getAbsolutePath()
                : FCLPath.SHARED_COMMON_DIR;
        return new File(shared, "saves");
    }

    /**
     * 备份 / 导出根目录：优先 {@code /sdcard/HCL/backups/<sub>}，
     * 建不出来就用应用外部私有目录。
     */
    private File resolveBackupRoot(String sub) {
        File backupRoot = TextUtils.isEmpty(FCLPath.BACKUP_DIR)
                ? new File(com.huijui.hcl.core.storage.LauncherStorage.root(Environment.getExternalStorageDirectory()), "backups")
                : new File(FCLPath.BACKUP_DIR);
        File base = new File(backupRoot, sub);
        if (base.isDirectory() || base.mkdirs()) {
            return base;
        }
        File external = context.getExternalFilesDir("backups");
        File fallbackBase = external == null ? new File(context.getFilesDir(), "backups") : external;
        File fallback = new File(fallbackBase, sub);
        if (!fallback.isDirectory()) {
            // 失败也返回路径，调用方会提示无法创建
            //noinspection ResultOfMethodCallIgnored
            fallback.mkdirs();
        }
        return fallback;
    }

    private List<File> listWorlds(File savesDir) {
        List<File> worlds = new ArrayList<>();
        if (savesDir == null || !savesDir.isDirectory()) {
            return worlds;
        }
        File[] children = savesDir.listFiles();
        if (children == null) {
            return worlds;
        }
        for (File child : children) {
            if (!java.nio.file.Files.isSymbolicLink(child.toPath())
                    && child.isDirectory() && new File(child, "level.dat").isFile()
                    && !child.getName().contains(".pre-restore-")) {
                worlds.add(child);
            }
        }
        Collections.sort(worlds, Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));
        return worlds;
    }

    private void backupAllWorlds() {
        runAsync("正在备份存档…", () -> {
            File savesDir = resolveSavesDir();
            List<File> worlds = listWorlds(savesDir);
            if (worlds.isEmpty()) {
                toast("存档目录里没有可备份的世界\n" + savesDir.getAbsolutePath());
                setStatus("就绪");
                return;
            }
            File backupDir = resolveBackupRoot("saves");
            if (!backupDir.isDirectory() && !backupDir.mkdirs()) {
                toast("无法创建备份目录：" + backupDir.getAbsolutePath());
                setStatus("出错");
                return;
            }
            toast("正在备份 " + worlds.size() + " 个世界…");
            final String stamp = timestamp();
            int ok = 0;
            int failed = 0;
            long bytes = 0;
            for (File world : worlds) {
                MaintenanceFiles.checkCancelled();
                setStatus("备份 " + (ok + failed + 1) + "/" + worlds.size() + " · " + world.getName());
                File zip = new File(backupDir, safeName(world.getName()) + "-" + stamp + "-"
                        + UUID.randomUUID().toString().substring(0, 8) + ".zip");
                try {
                    zipDirectory(world, zip, world.getName(), null);
                    ok++;
                    bytes += zip.length();
                } catch (java.io.InterruptedIOException e) {
                    throw e;
                } catch (IOException e) {
                    failed++;
                    // The helper removes only its private .part file; existing backups are untouched.
                }
            }
            StringBuilder message = new StringBuilder();
            if (ok > 0) {
                message.append("已备份 ").append(ok).append(" 个世界 · ").append(formatSize(bytes));
            } else {
                message.append("备份失败，没有生成任何 zip");
            }
            if (failed > 0) {
                message.append("（").append(failed).append(" 个失败）");
            }
            toast(message.toString());
            setStatus(ok > 0 ? "已备份 " + ok + " 个" : "备份失败");
            refreshOverview();
        });
    }

    private void copySavesBackupPath() {
        runAsync("正在读取备份目录…", () -> {
            File dir = resolveBackupRoot("saves");
            setStatus("就绪");
            copyText("备份目录", dir.getAbsolutePath(), "备份目录已复制：" + dir.getAbsolutePath());
        });
    }

    private void showRestorePicker() {
        runAsync("正在扫描备份…", () -> {
            File backupDir = resolveBackupRoot("saves");
            File savesDir = resolveSavesDir();
            List<File> roots = new ArrayList<>();
            roots.add(backupDir);
            roots.add(new File(Environment.getExternalStorageDirectory(), "FCL/backups/saves"));
            File external = context.getExternalFilesDir("backups");
            if (external != null) roots.add(new File(external, "saves"));
            roots.add(new File(context.getFilesDir(), "backups/saves"));
            List<File> zips = new ArrayList<>();
            Set<String> seen = new HashSet<>();
            // Legacy backups are discovered read-only; never migrate or remove them implicitly.
            for (File root : roots) {
                MaintenanceFiles.checkCancelled();
                File[] files = root.listFiles();
                if (files == null) continue;
                for (File file : files) {
                    if (file.isFile() && file.getName().toLowerCase(Locale.ROOT).endsWith(".zip")
                            && seen.add(file.getCanonicalPath())) zips.add(file);
                }
            }
            Collections.sort(zips, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
            if (zips.size() > MAX_RESTORE_ZIPS) {
                zips = new ArrayList<>(zips.subList(0, MAX_RESTORE_ZIPS));
            }
            final List<File> candidates = zips;
            final String dirPath = backupDir.getAbsolutePath();
            runOnMain(() -> {
                setStatus("就绪");
                if (candidates.isEmpty()) {
                    toast("备份目录里还没有 zip 备份\n" + dirPath);
                    return;
                }
                showRestoreChooser(candidates, savesDir);
            });
        });
    }

    private void showRestoreChooser(final List<File> zips, final File savesDir) {
        final String[] labels = new String[zips.size()];
        for (int i = 0; i < zips.size(); i++) {
            File zip = zips.get(i);
            boolean legacy = zip.getAbsolutePath().startsWith(
                    new File(Environment.getExternalStorageDirectory(), "FCL/backups").getAbsolutePath() + File.separator);
            labels[i] = (legacy ? "[旧版] " : "") + zip.getName().replace(".zip", "")
                    + " · " + formatSize(zip.length());
        }
        try {
            new AlertDialog.Builder(context)
                    .setTitle("选择要还原的备份")
                    .setItems(labels, (dialog, which) -> confirmRestore(zips.get(which), savesDir))
                    .setNegativeButton("取消", null)
                    .create()
                    .show();
        } catch (RuntimeException e) {
            toast("无法打开备份列表：" + readable(e));
        }
    }

    private void confirmRestore(final File zip, final File savesDir) {
        try {
            new AlertDialog.Builder(context)
                    .setTitle("还原存档")
                    .setMessage("将把「" + zip.getName() + "」解压回以下存档目录：\n"
                            + savesDir.getAbsolutePath() + "\n\n"
                            + "将先完整校验备份，再保留同名旧世界并还原。\n"
                            + "请先退出正在运行的世界；关闭工具箱可取消校验与解压。\n\n是否继续？")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("继续还原", (dialog, which) -> restoreWorlds(zip, savesDir))
                    .create()
                    .show();
        } catch (RuntimeException e) {
            toast("无法弹出确认框：" + readable(e));
        }
    }

    private void restoreWorlds(final File zip, final File savesDir) {
        runAsync("正在校验并还原存档…", () -> {
            MaintenanceFiles.RestoreResult restored = MaintenanceFiles.restoreWorlds(zip, savesDir, timestamp());
            String message = "已还原 " + restored.files + " 个文件";
            if (!restored.retainedWorlds.isEmpty()) {
                message += "\n旧世界已保留：" + TextUtils.join("、", restored.retainedWorlds);
            }
            toast(message);
            setStatus("还原完成");
            refreshOverview();
        });
    }

    // ------------------------------------------------------------ ② 实例导出

    private void exportInstance() {
        final String id;
        final FCLGameRepository repository;
        try {
            Profile profile = Profiles.getSelectedProfile();
            id = profile == null ? null : profile.getSelectedVersion();
            repository = profile == null ? null : profile.getRepository();
        } catch (RuntimeException e) {
            toast("读取实例目录失败：" + readable(e));
            return;
        }
        if (TextUtils.isEmpty(id) || repository == null) {
            toast("还没有选择版本，先在主界面选一个实例");
            return;
        }
        runAsync("正在导出实例…", () -> {
            File versionRoot;
            try {
                if (!repository.hasVersion(id)) {
                    toast("实例已不存在：" + id);
                    setStatus("出错");
                    return;
                }
                versionRoot = repository.getVersionRoot(id);
            } catch (Throwable t) {
                toast("读取实例目录失败：" + readable(t));
                setStatus("出错");
                return;
            }
            if (versionRoot == null || !versionRoot.isDirectory()) {
                toast("实例目录不存在：" + id);
                setStatus("出错");
                return;
            }
            File exportDir = resolveBackupRoot("versions");
            if (!exportDir.isDirectory() && !exportDir.mkdirs()) {
                toast("无法创建导出目录：" + exportDir.getAbsolutePath());
                setStatus("出错");
                return;
            }
            File zip = new File(exportDir, safeName(id) + "-" + timestamp() + "-"
                    + UUID.randomUUID().toString().substring(0, 8) + ".zip");
            toast("正在打包实例「" + id + "」…");
            try {
                // 版本根目录里已含 fclversion.cfg（repository 里那个 getter 是 private，
                // 所以直接取 <versionRoot>/fclversion.cfg，整目录打包时自然带上），
                // natives/、logs/、crash-reports/ 跳过。
                long files = zipDirectory(versionRoot, zip, safeName(id), EXPORT_SKIP);
                lastExportPath = zip.getAbsolutePath();
                toast("已导出 " + files + " 个文件 · " + formatSize(zip.length())
                        + "\n" + zip.getAbsolutePath());
                setStatus("导出完成");
            } catch (Throwable t) {
                toast("导出失败：" + readable(t));
                setStatus("出错");
            }
        });
    }

    private void copyExportPath() {
        runAsync("正在读取导出目录…", () -> {
            String path = lastExportPath;
            File exportDir = resolveBackupRoot("versions");
            if (TextUtils.isEmpty(path) || !new File(path).exists()) {
                path = exportDir.getAbsolutePath();
            }
            setStatus("就绪");
            copyText("导出目录", path, "导出路径已复制：" + path);
        });
    }

    // ------------------------------------------------------------ ③ 日志与诊断

    private void copyLogDirPath() {
        String logDir = TextUtils.isEmpty(FCLPath.LOG_DIR)
                ? new File(com.huijui.hcl.core.storage.LauncherStorage.root(Environment.getExternalStorageDirectory()), "log").getAbsolutePath()
                : FCLPath.LOG_DIR;
        copyText("日志目录", logDir, "日志目录已复制：" + logDir);
    }

    private File latestCrashLog() {
        String logDirPath = FCLPath.LOG_DIR;
        if (TextUtils.isEmpty(logDirPath)) {
            return null;
        }
        File dir = new File(logDirPath);
        File[] files = dir.listFiles();
        if (files == null) {
            return null;
        }
        File latest = null;
        for (File file : files) {
            String name = file.getName();
            if (file.isFile() && name.startsWith(CRASH_PREFIX) && name.endsWith(CRASH_SUFFIX)) {
                if (latest == null || file.lastModified() > latest.lastModified()) {
                    latest = file;
                }
            }
        }
        return latest;
    }

    private void showCrashLog() {
        runAsync("正在读取崩溃日志…", () -> {
            File latest = latestCrashLog();
            String title;
            String text;
            if (latest == null) {
                title = "崩溃日志";
                text = "暂无崩溃日志。";
            } else {
                title = latest.getName() + " · 前 " + MAX_CRASH_LINES + " 行";
                try {
                    text = readHead(latest, MAX_CRASH_LINES);
                    if (TextUtils.isEmpty(text)) {
                        text = "（日志是空的）";
                    }
                } catch (Throwable t) {
                    text = "读取失败：" + readable(t);
                }
            }
            final String finalTitle = title;
            final String finalText = text;
            runOnMain(() -> {
                setStatus("就绪");
                if (crashTitleView != null) {
                    crashTitleView.setText(finalTitle);
                }
                if (crashTextView != null) {
                    crashTextView.setText(finalText);
                }
                if (crashPanel != null) {
                    showCrashPanel(true);
                }
            });
        });
    }

    private void copyDeviceInfo() {
        runAsync("正在读取设备信息…", () -> {
            final String info = buildDeviceInfo();
            setStatus("就绪");
            copyText("HCL Pro 设备信息", info, "设备信息已复制，可直接粘贴到反馈里");
        });
    }

    private String buildDeviceInfo() throws IOException {
        String versionName = "未知";
        try {
            versionName = context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0).versionName;
        } catch (Throwable ignored) {
            // 取不到版本号不影响其余信息
        }
        StringBuilder builder = new StringBuilder();
        builder.append("HCL Pro 设备诊断信息\n");
        builder.append("品牌：").append(safe(Build.MANUFACTURER)).append('\n');
        builder.append("型号：").append(safe(Build.MODEL)).append('\n');
        builder.append("Android：").append(safe(Build.VERSION.RELEASE))
                .append("（API ").append(Build.VERSION.SDK_INT).append("）\n");
        builder.append("ABI：").append(TextUtils.join(", ", Build.SUPPORTED_ABIS)).append('\n');
        builder.append("HCL Pro 版本：").append(versionName).append('\n');
        builder.append("存档目录：").append(resolveSavesDir().getAbsolutePath()).append('\n');
        builder.append("设备内存：").append(HexPerfMode.totalRamMb(context)).append(" MB\n");
        builder.append("流畅模式：").append(HexPerfMode.isLightMode(context) ? "开启" : "关闭").append('\n');
        return builder.toString();
    }

    private void copyText(String label, String text, String toastText) {
        try {
            ClipboardManager manager =
                    (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
            if (manager != null) {
                manager.setPrimaryClip(ClipData.newPlainText(label, text));
                toast(toastText);
            } else {
                toast(context.getString(R.string.hcl_tools_copy_unavailable));
            }
        } catch (Throwable t) {
            toast("复制失败：" + readable(t));
        }
    }

    // ------------------------------------------------------------ 文件工具

    /**
     * 把目录打包成 zip。
     *
     * @param source       要打包的目录
     * @param zipFile      目标 zip（已存在会被覆盖）
     * @param entryPrefix  zip 内的顶层目录名
     * @param skipTopNames 顶层需要跳过的目录名，可为 null
     * @return 写入的文件数量
     */
    private long zipDirectory(File source, File zipFile, String entryPrefix, Set<String> skipTopNames)
            throws IOException {
        return MaintenanceFiles.archiveDirectory(source, zipFile, entryPrefix, skipTopNames);
    }

    private static long dirSize(File dir) throws IOException {
        return dirSizeSkipping(dir, null);
    }

    private static long dirSizeSkipping(File dir, Set<String> skipTopNames) throws IOException {
        return dir == null ? 0L : MaintenanceFiles.directorySize(dir, skipTopNames);
    }

    private static String readHead(File file, int maxLines) throws IOException {
        // A single unbroken log line can be megabytes; a line count alone is not a memory bound.
        return MaintenanceFiles.readHead(file, maxLines, 64 * 1024);
    }

    private String selectedVersion() {
        try {
            return Profiles.getSelectedVersion();
        } catch (Throwable t) {
            return null;
        }
    }

    private static String timestamp() {
        return new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.CHINA).format(new Date());
    }

    /** 文件名安全化：替换 {@code \ / : * ? " < > |} 并截断过长名字。 */
    private static String safeName(String raw) {
        if (TextUtils.isEmpty(raw)) {
            return "unknown";
        }
        String name = raw.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
        if (name.isEmpty()) {
            return "unknown";
        }
        if (name.length() > 48) {
            name = name.substring(0, 48);
        }
        return name;
    }

    private static String safe(String value) {
        return TextUtils.isEmpty(value) ? "未知" : value;
    }

    private static String formatSize(long bytes) {
        if (bytes <= 0) {
            return "0 MB";
        }
        double mb = bytes / (double) MB;
        if (mb >= 1d) {
            return String.format(Locale.CHINA, "%.1f MB", mb);
        }
        return String.format(Locale.CHINA, "%.0f KB", bytes / 1024d);
    }

    // ------------------------------------------------------------ 生命周期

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
        mainHandler.removeCallbacksAndMessages(null);
        try {
            executor.shutdownNow();
        } catch (Throwable ignored) {
            // 关线程池失败不影响退出
        }
        super.onStop();
    }

    public static void show(Context context) {
        new HexToolboxDialog(context).show();
    }
}
