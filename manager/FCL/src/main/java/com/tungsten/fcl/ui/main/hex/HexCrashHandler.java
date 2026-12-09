package com.tungsten.fcl.ui.main.hex;

import android.content.Context;
import android.os.Build;

import com.tungsten.fcl.FCLApp;
import com.tungsten.fclauncher.utils.FCLPath;

import java.io.File;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * HCL 崩溃兜底：捕获未处理异常，落一份可读日志后再交给原处理器（保持原有崩溃界面/行为）。
 *
 * <p>日志写到 FCL 的日志目录下的 {@code hcl_crash_yyyyMMdd_HHmmss.txt}，
 * 方便用户反馈时直接发文件，不用抓 logcat。</p>
 */
public final class HexCrashHandler implements Thread.UncaughtExceptionHandler {

    private final Thread.UncaughtExceptionHandler previous;

    private HexCrashHandler(Thread.UncaughtExceptionHandler previous) {
        this.previous = previous;
    }

    public static void install() {
        Thread.UncaughtExceptionHandler current = Thread.getDefaultUncaughtExceptionHandler();
        if (current instanceof HexCrashHandler) {
            return;
        }
        Thread.setDefaultUncaughtExceptionHandler(new HexCrashHandler(current));
    }

    @Override
    public void uncaughtException(Thread thread, Throwable throwable) {
        try {
            writeCrashLog(thread, throwable);
        } catch (Throwable ignored) {
            // 兜底日志本身失败绝不能影响原崩溃流程
        }
        if (previous != null) {
            previous.uncaughtException(thread, throwable);
        }
    }

    private void writeCrashLog(Thread thread, Throwable throwable) throws Exception {
        Context context = FCLApp.getAppContext();
        String dirPath = FCLPath.LOG_DIR;
        File dir = dirPath != null && !dirPath.isEmpty() ? new File(dirPath) : new File(context.getFilesDir(), "logs");
        if (!dir.exists() && !dir.mkdirs()) {
            dir = new File(context.getFilesDir(), "logs");
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        File file = new File(dir, "hcl_crash_" + stamp + ".txt");

        StringWriter stack = new StringWriter();
        PrintWriter writer = new PrintWriter(stack);
        throwable.printStackTrace(writer);
        writer.flush();

        try (FileWriter out = new FileWriter(file, true)) {
            out.write("HCL crash report\n");
            out.write("time    : " + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date()) + "\n");
            out.write("thread  : " + thread.getName() + "\n");
            out.write("device  : " + Build.MANUFACTURER + " " + Build.MODEL + " (" + Build.DEVICE + ")\n");
            out.write("android : " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")\n");
            out.write("abis    : " + String.join(",", Build.SUPPORTED_ABIS) + "\n");
            out.write("----------\n");
            out.write(stack.toString());
        }
    }
}
