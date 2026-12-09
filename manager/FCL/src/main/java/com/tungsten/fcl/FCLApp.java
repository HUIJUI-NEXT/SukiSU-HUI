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

/**
 * HCL 的启动期初始化。
 *
 * 独立 APK 时代它就是 manifest 里的 android:name，onCreate 里装崩溃兜底并注册生命周期回调。
 * 合并进 HUI 之后整个 APK 只有一个 Application（{@code com.sukisu.hui.KernelSUApplication}），
 * 所以这里保留类本身，但把初始化收敛到 {@link #install(Context)}：
 * 由 KernelSUApplication 在 {@code :hcl} 进程里调用一次，HUI 进程完全不会碰这段代码。
 */
public class FCLApp extends Application implements Application.ActivityLifecycleCallbacks {
    /** 宿主 Context。合并后是 KernelSUApplication，独立安装时是自己。 */
    private static Context instance;
    private static WeakReference<Activity> currentActivity;
    private static ActivityTracker tracker;

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        // 独立安装时走这条路径，早于任何 Activity/ContentProvider
        instance = this;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        // 独立安装时由系统调用；合并进 HUI 时不执行（install 负责同一件事）
        if (instance == this) {
            bootstrap(this);
        }
    }

    /**
     * 合并进 HUI 后的初始化入口，由 KernelSUApplication 在 {@code :hcl} 进程调用。
     * 幂等：重复调用不会重复注册拦截器或生命周期回调。
     */
    public static synchronized void install(Context context) {
        Context app = context.getApplicationContext() != null
                ? context.getApplicationContext()
                : context;
        boolean first = instance != app;
        instance = app;
        if (first) {
            bootstrap(app);
        }
    }

    private static void bootstrap(Context context) {
        // 崩溃兜底要先于其它初始化
        com.tungsten.fcl.ui.main.hex.HexCrashHandler.install();
        if (tracker == null && context instanceof Application) {
            tracker = new ActivityTracker();
            ((Application) context).registerActivityLifecycleCallbacks(tracker);
        }
    }

    /** 独立安装时为 true；合并进 HUI 时在 :hcl 进程调用 install 之后为 true。 */
    public static boolean isInstalled() {
        return instance != null;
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

    private static void enabledStrictMode() {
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

    /** 合并进 HUI 后真正生效的生命周期跟踪器（Application 本身不会被实例化）。 */
    private static final class ActivityTracker implements Application.ActivityLifecycleCallbacks {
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
            currentActivity = new WeakReference<>(activity);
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

    // ---- 以下方法只在 FCLApp 自己作为 Application 时才会被系统调用 ----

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
