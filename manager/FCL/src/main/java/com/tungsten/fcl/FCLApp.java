package com.tungsten.fcl;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.os.Bundle;
import android.os.StrictMode;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.jetbrains.annotations.NotNull;

import java.lang.ref.WeakReference;

public class FCLApp extends Application implements Application.ActivityLifecycleCallbacks {
    private static Context instance;
    private static WeakReference<Activity> currentActivity;

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        // 在 attachBaseContext 赋值，早于任何 Activity/ContentProvider，保证全局可用
        instance = this;
    }

    @Override
    public void onCreate() {
        // enabledStrictMode();
        super.onCreate();
        // HCL：崩溃兜底日志（先装处理器，再干别的）
        com.tungsten.fcl.ui.main.hex.HexCrashHandler.install();
        this.registerActivityLifecycleCallbacks(this);
//        PerfUtil.install();
    }

    /** 合并进 HUI 后的初始化入口：由 KernelSUApplication 在 :hcl 进程调用一次。 */
    public static void install(Context context) {
        Context app = context.getApplicationContext() != null
                ? context.getApplicationContext() : context;
        instance = app;
        try {
            com.tungsten.fcl.ui.main.hex.HexCrashHandler.install();
        } catch (Throwable ignored) {
        }
        if (app instanceof Application) {
            ((Application) app).registerActivityLifecycleCallbacks(new ActivityTracker());
        }
    }

    /** 合并后 FCLApp 本身不会被系统实例化，生命周期跟踪交给这个静态内部类。 */
    private static final class ActivityTracker implements Application.ActivityLifecycleCallbacks {
        public void onActivityCreated(@NonNull Activity a, @Nullable Bundle b) { currentActivity = new WeakReference<>(a); }
        public void onActivityStarted(@NonNull Activity a) { currentActivity = new WeakReference<>(a); }
        public void onActivityResumed(@NonNull Activity a) { }
        public void onActivityPaused(@NonNull Activity a) { }
        public void onActivityStopped(@NonNull Activity a) { }
        public void onActivitySaveInstanceState(@NonNull Activity a, @NonNull Bundle b) { }
        public void onActivityDestroyed(@NonNull Activity a) {
            if (currentActivity != null && currentActivity.get() == a) currentActivity = null;
        }
    }

    @NotNull
    public static Context getAppContext() {
        if (instance == null) {
            throw new IllegalStateException("FCLApp is not initialized");
        }
        return instance;
    }

    public static Activity getActivity() {
        if (currentActivity != null) {
            return currentActivity.get();
        }
        return null;
    }

    private void enabledStrictMode() {
        StrictMode.setThreadPolicy(new StrictMode.ThreadPolicy.Builder().detectNetwork()
                .detectCustomSlowCalls()
                .detectDiskReads()
                .detectDiskWrites()
                .detectAll()
                .penaltyLog()
                .build());

        StrictMode.setVmPolicy(new StrictMode.VmPolicy.Builder().detectLeakedSqlLiteObjects()
                .detectLeakedClosableObjects()
                .detectActivityLeaks()
                .detectAll()
                .penaltyLog()
                .build());
    }

    @Override
    public void onActivityCreated(@NonNull Activity activity, @Nullable Bundle bundle) {
        currentActivity = new WeakReference<>(activity);
    }

    @Override
    public void onActivityStarted(@NonNull Activity activity) {
        currentActivity = new WeakReference<>(activity);
    }

    @Override
    public void onActivityResumed(@NonNull Activity activity) {

    }

    @Override
    public void onActivityPaused(@NonNull Activity activity) {

    }

    @Override
    public void onActivityStopped(@NonNull Activity activity) {

    }

    @Override
    public void onActivitySaveInstanceState(@NonNull Activity activity, @NonNull Bundle bundle) {

    }

    @Override
    public void onActivityDestroyed(@NonNull Activity activity) {
        if (currentActivity != null && currentActivity.get() == activity) {
            currentActivity = null;
        }
    }
}