package com.huijui.hcl.launch;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.huijui.hcl.core.diagnostics.FrameTimeStatistics;
import com.tungsten.fcl.R;
import com.tungsten.fclauncher.bridge.FCLBridge;

/** Live, memory-only game-swap diagnostics. The host dismisses this on pause/exit. */
public final class FrameDiagnosticsDialog {
    private final Activity activity;
    private final FCLBridge bridge;
    private final Handler main = new Handler(Looper.getMainLooper());
    private AlertDialog dialog;
    private TextView reportView;
    private String report = "";
    private boolean sampling;

    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            if (dialog == null || !dialog.isShowing()) return;
            if (activity.isFinishing() || activity.isDestroyed()) {
                dismiss();
                return;
            }
            updateReport();
            if (sampling) main.postDelayed(this, 1000);
        }
    };

    public FrameDiagnosticsDialog(Activity activity, FCLBridge bridge) {
        this.activity = activity;
        this.bridge = bridge;
    }

    public void show() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post(this::show);
            return;
        }
        // Wait for a pending OnDismiss callback before reusing this instance.
        if (dialog != null) return;
        if (activity.isFinishing() || activity.isDestroyed()) return;
        reportView = new TextView(activity);
        int padding = (int) (20 * activity.getResources().getDisplayMetrics().density);
        reportView.setPadding(padding, padding, padding, padding);
        reportView.setTextSize(13);
        reportView.setTypeface(Typeface.MONOSPACE);
        reportView.setTextIsSelectable(true);
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(reportView);
        dialog = new AlertDialog.Builder(activity)
                .setTitle(R.string.hcl_frame_diagnostics_title)
                .setView(scroll)
                .setPositiveButton(android.R.string.ok, null)
                .setNegativeButton(R.string.hcl_frame_diagnostics_reset, null)
                .setNeutralButton(R.string.hcl_diagnostics_copy, null)
                .create();
        dialog.setOnDismissListener(ignored -> {
            main.removeCallbacks(refresh);
            stopSampling();
            dialog = null;
            reportView = null;
        });
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(v -> restartSampling());
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
            ClipboardManager clipboard = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
            if (clipboard != null) {
                clipboard.setPrimaryClip(ClipData.newPlainText("HCL Pro game-swap diagnostics", report));
                Toast.makeText(activity, R.string.hcl_diagnostics_copied, Toast.LENGTH_SHORT).show();
            }
        });
        restartSampling();
    }

    /** Called from GameMenu.onPause/onExit; sampling never continues invisibly in the background. */
    public void dismiss() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post(this::dismiss);
            return;
        }
        main.removeCallbacks(refresh);
        if (dialog != null) dialog.dismiss();
        else stopSampling();
    }

    private void restartSampling() {
        main.removeCallbacks(refresh);
        stopSampling();
        if (bridge == null || !bridge.isFrameSamplingSupported()) {
            setReport(activity.getString(R.string.hcl_frame_diagnostics_unsupported));
            return;
        }
        try {
            FCLBridge.nativeSetFrameSamplingEnabled(true); // A disabled -> enabled transition clears old samples.
            sampling = true;
            refresh.run();
        } catch (RuntimeException | LinkageError unavailable) {
            stopSampling();
            setReport(activity.getString(R.string.hcl_frame_diagnostics_unavailable));
        }
    }

    private void stopSampling() {
        if (!sampling) return;
        sampling = false;
        try { FCLBridge.nativeSetFrameSamplingEnabled(false); }
        catch (RuntimeException | LinkageError ignored) { /* Old/mismatched native libraries cannot keep this UI alive. */ }
    }

    private void updateReport() {
        try {
            FrameTimeStatistics stats = FrameTimeStatistics.fromSnapshot(FCLBridge.nativeSnapshotFrameSamples(false));
            String content;
            if (stats.unsupportedMask != 0) {
                content = activity.getString(R.string.hcl_frame_diagnostics_unsupported);
            } else if (stats.paused) {
                content = activity.getString(R.string.hcl_frame_diagnostics_paused);
            } else if (!stats.hasSupportedSamples()) {
                content = activity.getString(R.string.hcl_frame_diagnostics_waiting);
            } else {
                String source = stats.sourceMask == 1 ? "GLFW" : stats.sourceMask == 2 ? "SDL/EGL" : "GLFW + SDL/EGL";
                content = activity.getString(R.string.hcl_frame_diagnostics_metrics,
                        source, stats.sampleCount, stats.durationSeconds, stats.averageFps,
                        stats.p50Millis, stats.p95Millis, stats.p99Millis, stats.onePercentLowFps);
            }
            content += "\n\n" + activity.getString(R.string.hcl_frame_diagnostics_counters,
                    stats.overwritten, stats.contentionDrops, stats.invalidOrGapCount);
            setReport(content);
        } catch (RuntimeException | LinkageError unavailable) {
            stopSampling();
            setReport(activity.getString(R.string.hcl_frame_diagnostics_unavailable));
        }
    }

    private void setReport(String content) {
        report = activity.getString(R.string.hcl_frame_diagnostics_title) + "\n\n" + content
                + "\n\n" + activity.getString(R.string.hcl_frame_diagnostics_scope);
        if (reportView != null) reportView.setText(report);
    }
}
