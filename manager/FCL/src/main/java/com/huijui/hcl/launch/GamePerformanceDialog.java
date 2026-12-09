package com.huijui.hcl.launch;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import com.huijui.hcl.core.launch.LaunchCoordinator;
import com.huijui.hcl.core.launch.PerformanceOptions;
import com.tungsten.fcl.R;
import com.tungsten.fcl.activity.JVMActivity;
import com.tungsten.fcl.setting.Profile;
import com.tungsten.fcl.setting.Profiles;
import com.tungsten.fcl.ui.main.hex.HexPerfMode;
import com.tungsten.fclcore.util.Logging;
import com.tungsten.fcllibrary.component.dialog.FCLAlertDialog;

import java.nio.file.Path;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;

/** Explicit options tuning for the selected run directory; no shader/mod installation. */
public final class GamePerformanceDialog {
    private static final AtomicBoolean BUSY = new AtomicBoolean();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService IO = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "HCL-GameOptions");
        thread.setDaemon(true);
        return thread;
    });

    private GamePerformanceDialog() { }

    public static void show(Context context) {
        Profile profile = Profiles.getSelectedProfile();
        String id = profile == null ? null : profile.getSelectedVersion();
        if (id == null || !profile.getRepository().hasVersion(id)) {
            toast(context, R.string.hcl_home_select_first);
            return;
        }
        // Freeze the actual directory; a later UI selection cannot redirect this action.
        Path directory = profile.getRepository().getRunDirectory(id).toPath();
        String version = profile.getRepository().getGameVersion(id).orElse("");
        long ram = HexPerfMode.totalRamMb(context);
        int targetFps = GameFrameTarget.detect(context);
        new FCLAlertDialog.Builder(context)
                .setTitle(context.getString(R.string.hcl_performance_title))
                .setMessage(context.getString(PerformanceOptions.usesLegacyOptions(version)
                                ? R.string.hcl_performance_legacy_body : R.string.hcl_performance_body,
                        id, PerformanceOptions.renderDistance(ram), directory.toString(), targetFps))
                .setPositiveButton(context.getString(R.string.hcl_performance_apply), () ->
                        execute(context, () -> {
                            PerformanceOptions.Change change = PerformanceOptions.apply(directory, version, ram, targetFps);
                            MAIN.post(() -> showResult(context, change));
                        }))
                .setNegativeButton(null).create().show();
    }

    private static void showResult(Context context, PerformanceOptions.Change change) {
        if (!alive(context)) return;
        FCLAlertDialog.Builder result = new FCLAlertDialog.Builder(context)
                .setTitle(context.getString(R.string.hcl_performance_title))
                .setMessage(context.getString(change.backup == null ? R.string.hcl_performance_unchanged
                        : R.string.hcl_performance_applied, change.backup == null ? "" : change.backup.toString()))
                .setPositiveButton(null);
        if (change.backup != null) {
            result.setNeutralButton(context.getString(R.string.hcl_performance_undo), () ->
                    execute(context, () -> {
                        change.undo();
                        MAIN.post(() -> toast(context, R.string.hcl_performance_restored));
                    }));
        }
        result.create().show();
    }

    private static void execute(Context context, Operation operation) {
        if (!BUSY.compareAndSet(false, true)) { toast(context, R.string.hcl_performance_busy); return; }
        LaunchCoordinator.Lease lease = LaunchCoordinator.tryAcquire();
        if (lease == null || JVMActivity.hasActiveGameSession()) {
            if (lease != null) lease.close();
            BUSY.set(false);
            toast(context, R.string.hcl_performance_busy);
            return;
        }
        IO.execute(() -> {
            try {
                operation.run();
            } catch (Exception e) {
                Logging.LOG.log(Level.WARNING, "HCL Pro game workload options were not applied", e);
                MAIN.post(() -> toast(context, R.string.hcl_performance_failed));
            } finally {
                lease.close();
                BUSY.set(false);
            }
        });
    }

    private static boolean alive(Context context) {
        return !(context instanceof Activity) || !((Activity) context).isFinishing() && !((Activity) context).isDestroyed();
    }

    private static void toast(Context context, int resource) {
        if (alive(context)) Toast.makeText(context, resource, Toast.LENGTH_LONG).show();
    }

    private interface Operation { void run() throws Exception; }
}
