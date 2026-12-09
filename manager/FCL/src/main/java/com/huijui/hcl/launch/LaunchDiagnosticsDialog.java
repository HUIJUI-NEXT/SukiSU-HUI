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

import com.huijui.hcl.core.launch.LaunchTrace;
import com.tungsten.fcl.R;
import com.tungsten.fclauncher.utils.FCLPath;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Shows the HCLCore report without doing disk IO on the main thread. */
public final class LaunchDiagnosticsDialog {
    private static final ThreadPoolExecutor IO = new ThreadPoolExecutor(0, 1, 15, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(4), runnable -> {
                Thread thread = new Thread(runnable, "HCL-Pro-Diagnostics");
                thread.setDaemon(true);
                return thread;
            });
    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Future<?> pending;

    public LaunchDiagnosticsDialog(Context context) { this.context = context; }

    public void show() {
        if (context instanceof Activity && (((Activity) context).isFinishing() || ((Activity) context).isDestroyed())) return;
        TextView reportView = new TextView(context);
        int padding = (int) (20 * context.getResources().getDisplayMetrics().density);
        reportView.setPadding(padding, padding, padding, padding);
        reportView.setTextSize(13);
        reportView.setTypeface(Typeface.MONOSPACE);
        reportView.setTextIsSelectable(true);
        reportView.setText(R.string.hcl_diagnostics_loading);
        ScrollView scroll = new ScrollView(context);
        scroll.addView(reportView);
        AlertDialog dialog = new AlertDialog.Builder(context)
                .setTitle(R.string.hcl_launch_diagnostics)
                .setView(scroll)
                .setPositiveButton(android.R.string.ok, null)
                .setNeutralButton(R.string.hcl_diagnostics_copy, null)
                .create();
        dialog.setOnDismissListener(ignored -> {
            if (pending != null) pending.cancel(true);
            main.removeCallbacksAndMessages(null);
        });
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setEnabled(false);
        try {
            pending = IO.submit(() -> {
                String report = readReport();
                main.post(() -> {
                    if (!dialog.isShowing()) return;
                    reportView.setText(report);
                    dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setEnabled(true);
                    dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
                        ClipboardManager clipboard = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
                        if (clipboard != null) clipboard.setPrimaryClip(ClipData.newPlainText("HCL Pro launch diagnostics", report));
                        Toast.makeText(context, R.string.hcl_diagnostics_copied, Toast.LENGTH_SHORT).show();
                    });
                });
            });
        } catch (RejectedExecutionException ignored) {
            reportView.setText(R.string.hcl_diagnostics_empty);
        }
    }

    private String readReport() {
        if (FCLPath.LOG_DIR == null) return context.getString(R.string.hcl_diagnostics_empty);
        File report = new File(FCLPath.LOG_DIR, LaunchTrace.REPORT_FILE);
        try (FileInputStream input = new FileInputStream(report);
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[2048];
            int remaining = 32768;
            int count;
            while (remaining > 0 && !Thread.currentThread().isInterrupted()
                    && (count = input.read(buffer, 0, Math.min(buffer.length, remaining))) != -1) {
                output.write(buffer, 0, count);
                remaining -= count;
            }
            return new String(output.toByteArray(), StandardCharsets.UTF_8);
        } catch (IOException | SecurityException ignored) {
            return context.getString(R.string.hcl_diagnostics_empty);
        }
    }
}
