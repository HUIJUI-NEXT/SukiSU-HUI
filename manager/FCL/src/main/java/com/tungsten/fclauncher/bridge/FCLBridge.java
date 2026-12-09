package com.tungsten.fclauncher.bridge;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.SurfaceTexture;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Surface;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.FileProvider;

import com.huijui.hcl.core.launch.LaunchLifecycle;
import com.tungsten.fcl.FCLApp;
import com.tungsten.fcl.control.OpenFolderDialog;
import com.tungsten.fcl.setting.MenuSetting;
import com.tungsten.fclauncher.keycodes.LwjglGlfwKeycode;

import org.lwjgl.glfw.CallbackBridge;

import com.tungsten.fcllibrary.component.FCLActivity;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Objects;
import java.util.concurrent.locks.LockSupport;

public class FCLBridge {
    public static volatile boolean FORCE_RESOLUTION = false;
    public static volatile float FORCE_RESOLUTION_SCALE = -1;
    public static volatile int FORCE_RESOLUTION_WIDTH = 1920;
    public static volatile int FORCE_RESOLUTION_HEIGHT = 1080;
    public static volatile int FORCE_RESOLUTION_START_SIZE = -1;

    public static final int DEFAULT_WIDTH = 1280;
    public static final int DEFAULT_HEIGHT = 720;

    public static final int KeyPress = 2;
    public static final int KeyRelease = 3;
    public static final int ButtonPress = 4;
    public static final int ButtonRelease = 5;
    public static final int MotionNotify = 6;
    public static final int KeyChar = 7;
    public static final int ConfigureNotify = 22;
    public static final int FCLMessage = 37;

    public static final int Button1 = LwjglGlfwKeycode.GLFW_MOUSE_BUTTON_1;
    public static final int Button2 = LwjglGlfwKeycode.GLFW_MOUSE_BUTTON_2;
    public static final int Button3 = LwjglGlfwKeycode.GLFW_MOUSE_BUTTON_3;
    public static final int Button4 = LwjglGlfwKeycode.GLFW_MOUSE_BUTTON_4;
    public static final int Button5 = LwjglGlfwKeycode.GLFW_MOUSE_BUTTON_5;
    public static final int Button6 = LwjglGlfwKeycode.GLFW_MOUSE_BUTTON_6;
    public static final int Button7 = LwjglGlfwKeycode.GLFW_MOUSE_BUTTON_7;

    public static final int CursorEnabled = 1;
    public static final int CursorDisabled = 0;

    private volatile FCLBridgeCallback callback;
    private final LaunchLifecycle lifecycle = new LaunchLifecycle();
    private volatile Thread awtRendererThread;

    private volatile double scaleFactor = 1f;
    private String controller = "Default";
    private String gameDir;
    private String logPath;
    private String renderer;
    private String graphicsBackend = "";
    private String java;
    private volatile Surface surface;
    private volatile boolean surfaceDestroyed;
    private Handler handler;
    private volatile Thread thread;
    private volatile SurfaceTexture surfaceTexture;
    private String modSummary;
    // 内置的 TouchController（虚拟按键/摇杆）不依赖任何 mod，默认就该可用；
    // 之前默认 false 且只在检测到 touchcontroller mod 时才置 true，
    // 结果没装那个 mod 的实例进去既没有虚拟按键、全屏触摸又被 disableFullscreenInput 关着，
    // 表现就是"点了完全没反应"。
    private boolean hasTouchController = false;
    /** 当前实例是否安装 Cleanroom，随启动设置，execute 时同步进 CallbackBridge */
    private volatile boolean cleanroomActive = false;

    public void setCleanroomActive(boolean cleanroomActive) {
        this.cleanroomActive = cleanroomActive;
    }

    static {
        System.loadLibrary("fcl");
        // 合并进 HUI 后 APK 里同时存在 libpojavexec.so 与 libpojavexec_awt.so，
        // 后者不再 DT_NEEDED 前者，getJavaVMPointer()/executeBinary() 这些符号就没人注册，
        // 启动 JVM 时会报 "No implementation found ... FCLBridge.getJavaVMPointer"。
        // 这里显式按依赖顺序加载。
        System.loadLibrary("pojavexec");
        System.loadLibrary("pojavexec_awt");
    }

    public FCLBridge() {
    }

    public static native void nativeClipboardReceived(String data, String mimeTypeSub);

    public native int[] renderAWTScreenFrame();

    public native void nativeSendData(int type, int i1, int i2, int i3, int i4);

    public native void nativeMoveWindow(int x, int y);

    public native int redirectStdio(String path);

    public native int chdir(String path);

    public native void setenv(String key, String value);

    public native long dlopen(String path);

    public native void setLdLibraryPath(String path);

    public native void setupExitTrap(FCLBridge bridge);
    public static native void initializeHooks();

    /**
     * 返回当前（Dalvik/ART）JavaVM 指针，供游戏 JVM 侧原生代码经环境变量 attach 回安卓运行时
     */
    public static native long getJavaVMPointer();

    /**
     * 为对象创建全局引用并以十六进制字符串返回其地址，配合 {@link #getJavaVMPointer()} 注入环境变量
     */
    @Nullable
    public static native String jObjectToString(@Nullable Object object);

    public synchronized void setThread(Thread thread) {
        if (!lifecycle.isNew()) throw new IllegalStateException("Cannot replace an executing JVM thread");
        this.thread = Objects.requireNonNull(thread, "JVM launch thread");
    }

    public Thread getThread() {
        return thread;
    }

    public SurfaceTexture getSurfaceTexture() {
        return surfaceTexture;
    }

    public void setSurfaceTexture(SurfaceTexture surfaceTexture) {
        this.surfaceTexture = surfaceTexture;
    }

    public FCLBridgeCallback getCallback() {
        return callback;
    }

    /** One bridge owns one JVM start. Setup is marshalled to the Android UI Looper. */
    public void execute(Surface surface, FCLBridgeCallback callback) {
        Objects.requireNonNull(callback, "JVM callback");
        synchronized (this) {
            if (!lifecycle.tryStart()) return;
            handler = new Handler(Looper.getMainLooper());
            this.callback = callback;
            this.surface = surface;
            surfaceDestroyed = surface == null;
        }
        Runnable start = () -> {
            if (lifecycle.isExited()) return;
            try {
                Thread launchThread = thread;
                if (launchThread == null || launchThread.getState() != Thread.State.NEW) {
                    throw new IllegalStateException("JVM launch thread is missing or has already started");
                }
                if (getLogPath() == null || getLogPath().isEmpty()) {
                    throw new IllegalStateException("JVM log path is missing");
                }
                File logDirectory = new File(getLogPath()).getParentFile();
                if (logDirectory != null && !logDirectory.isDirectory()
                        && !logDirectory.mkdirs() && !logDirectory.isDirectory()) {
                    throw new IllegalStateException("Cannot create JVM log directory: " + logDirectory);
                }
                CallbackBridge.setFCLBridge(this);
                // CallbackBridge must first load on this main Looper. Its JNI_OnLoad uses it.
                // Set the route before the game/bootstrap thread can submit any frames.
                try {
                    nativeSetFrameSamplingEnabled(false);
                    nativeSetFrameSamplingPaused(false);
                    nativeSetFrameSamplingRoute("vulkan".equals(graphicsBackend) ? 4 : 0);
                } catch (RuntimeException | LinkageError diagnosticError) {
                    Log.w("HCL-JVM", "Optional game-frame sampling is unavailable", diagnosticError);
                }
                CallbackBridge.setCleanroomActive(cleanroomActive);
                receiveLog("==================== Before Start ====================\n");
                int errorCode = redirectStdio(getLogPath());
                if (errorCode != 0) receiveLog("Unable to redirect JVM output. Error code: " + errorCode + "\n");
                if (surface != null) {
                    if (!surface.isValid()) throw new IllegalStateException("JVM rendering surface is no longer valid");
                    handleWindow();
                }
                if (!lifecycle.isExited()) launchThread.start();
            } catch (RuntimeException | LinkageError e) {
                Log.e("HCL-JVM", "Unable to start JVM bridge", e);
                receiveLog("HCL Pro: unable to start JVM bridge: " + e + "\n");
                onExit(-1);
            }
        };
        if (Looper.myLooper() == Looper.getMainLooper()) start.run();
        else if (!handler.post(start)) onExit(-1);
    }

    public void pushEventMouseButton(int button, boolean press) {
        switch (button) {
            case Button4:
                if (press) {
                    CallbackBridge.sendScroll(0, 1d);
                }
                break;
            case Button5:
                if (press) {
                    CallbackBridge.sendScroll(0, -1d);
                }
                break;
            default:
                CallbackBridge.sendMouseButton(button, press);
        }
    }

    /**
     * 屏幕→游戏坐标换算收敛在此处，全程 float 透传（取整交给 native 侧统一处理）：
     * - 普通模式：游戏窗口 = 屏幕 × windowScale，输入乘 scaleFactor 换算；
     * - 强制分辨率：游戏窗口为固定 WxH（windowScale 不参与），屏幕内容按
     *   FORCE_RESOLUTION_SCALE 等比拉伸并水平居中，输入按 letterbox 逆变换换算。
     */
    public void pushEventPointer(float x, float y) {
        if (!Float.isFinite(x) || !Float.isFinite(y)) return;
        if (FORCE_RESOLUTION) {
            float scale = FORCE_RESOLUTION_SCALE;
            if (!Float.isFinite(scale) || scale <= 0f) return;
            x = (x - FORCE_RESOLUTION_START_SIZE) / scale;
            y = y / scale;
        } else {
            x *= (float) scaleFactor;
            y *= (float) scaleFactor;
        }
        CallbackBridge.sendCursorPos(x, y);
    }

    /**
     * 捕获态视角增量统一出口：各来源（触摸 1:1、外置鼠标乘 windowScale、陀螺仪角速度增量）
     * 按各自标定传入屏幕坐标增量，强制分辨率下屏幕内容被拉伸，统一除以 FORCE_RESOLUTION_SCALE
     * 换算回游戏坐标，各来源标定不受影响。
     */
    public static void pushEventLookDelta(float x, float y) {
        if (!Float.isFinite(x) || !Float.isFinite(y)) return;
        if (FORCE_RESOLUTION) {
            float scale = FORCE_RESOLUTION_SCALE;
            if (!Float.isFinite(scale) || scale <= 0f) return;
            x /= scale;
            y /= scale;
        }
        CallbackBridge.sendCursorDelta(x, y);
    }

    /**
     * 从菜单设置同步强制分辨率静态配置，启动流程与游戏内实时修改共用；
     * menuSetting 为 null（menu_setting.json 缺失或损坏）时回落关闭状态
     */
    public static void initForceResolution(@Nullable MenuSetting menuSetting) {
        FORCE_RESOLUTION = menuSetting != null && menuSetting.isForceResolution();
        FORCE_RESOLUTION_WIDTH = menuSetting != null ? menuSetting.getForceResolutionWidth() : 1920;
        FORCE_RESOLUTION_HEIGHT = menuSetting != null ? menuSetting.getForceResolutionHeight() : 1080;
    }

    public void pushEventKey(int keyCode, int keyChar, boolean press) {
        CallbackBridge.sendKeycode(keyCode, (char) keyChar, 0, CallbackBridge.getCurrentMods(), press);
    }

    public void pushEventChar(char keyChar) {
        CallbackBridge.sendChar(keyChar, 0);
    }

    public void pushEventWindow(int width, int height) {
        if (width > 0 && height > 0) CallbackBridge.sendUpdateWindowSize(width, height);
    }

    // FCLBridge callbacks
    public void onExit(int code) {
        // The native exit trap and VMLauncher return path can race. Deliver terminal work once.
        if (!lifecycle.tryExit()) return;
        setSurfaceDestroyed(true);
        FCLBridgeCallback listener = callback;
        if (listener != null) {
            try {
                listener.onLog("\nOpenJDK exited with code: " + code + "\n");
            } catch (RuntimeException e) {
                Log.e("HCL-JVM", "Unable to log JVM exit", e);
            }
            listener.onExit(code);
        }
    }

    public void setCursorMode(int mode) {
        FCLBridgeCallback listener = callback;
        if (listener != null && !lifecycle.isExited()) listener.onCursorModeChange(mode);
    }

    public void setPrimaryClipString(String string) {
        ClipboardManager clipboard = (ClipboardManager) FCLApp.getAppContext().getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard != null) clipboard.setPrimaryClip(ClipData.newPlainText("HCL Clipboard", string == null ? "" : string));
    }

    public String getPrimaryClipString() {
        ClipboardManager clipboard = (ClipboardManager) FCLApp.getAppContext().getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard == null) return null;
        ClipData clip = clipboard.getPrimaryClip();
        if (clip == null || clip.getItemCount() == 0) return null;
        CharSequence text = clip.getItemAt(0).getText();
        return text == null ? null : text.toString();
    }

    public static void openLink(final String link) {
        Activity activity = FCLApp.getActivity();
        if (activity == null || activity.isFinishing() || activity.isDestroyed() || link == null || link.trim().isEmpty()) return;
        activity.runOnUiThread(() -> {
            if (activity.isFinishing() || activity.isDestroyed()) return;
            try {
                Uri uri = Uri.parse(link);
                String scheme = uri.getScheme();
                Intent intent = new Intent(Intent.ACTION_VIEW);
                if ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme)) {
                    // A wildcard MIME type prevents Android browsers from resolving otherwise valid web links.
                    intent.setData(uri);
                } else if ("content".equalsIgnoreCase(scheme)) {
                    intent.setDataAndType(uri, activity.getContentResolver().getType(uri));
                    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                } else {
                    Path path = Paths.get("file".equalsIgnoreCase(scheme)
                            ? Objects.requireNonNull(uri.getPath()) : link).normalize().toAbsolutePath();
                    if (Files.isDirectory(path) && activity instanceof FCLActivity) {
                        new OpenFolderDialog((FCLActivity) activity, path.toString()).show();
                        return;
                    }
                    uri = FileProvider.getUriForFile(activity, activity.getApplication().getPackageName() + ".provider", path.toFile());
                    String type = activity.getContentResolver().getType(uri);
                    intent.setDataAndType(uri, type == null ? "*/*" : type);
                    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                }
                activity.startActivity(Intent.createChooser(intent, ""));
            } catch (Exception e) {
                Log.e("HCL-JVM", "Unable to open requested link", e);
            }
        });
    }

    public static void querySystemClipboard() {
        Activity activity = FCLApp.getActivity();
        if (activity == null) {
            return;
        }
        ClipboardManager clipboard = (ClipboardManager) FCLApp.getAppContext().getSystemService(Context.CLIPBOARD_SERVICE);
        activity.runOnUiThread(() -> {
            ClipData clipData = clipboard == null ? null : clipboard.getPrimaryClip();
            if (clipData == null || clipData.getItemCount() == 0) {
                nativeClipboardReceived(null, null);
                return;
            }
            ClipData.Item firstClipItem = clipData.getItemAt(0);
            //TODO: coerce to HTML if the clip item is styled
            CharSequence clipItemText = firstClipItem.getText();
            if (clipItemText == null) {
                nativeClipboardReceived(null, null);
                return;
            }
            nativeClipboardReceived(clipItemText.toString(), "plain");
        });
    }

    public static void putClipboardData(String data, String mimeType) {
        Activity activity = FCLApp.getActivity();
        if (activity == null) {
            return;
        }
        activity.runOnUiThread(() -> {
            ClipboardManager clipboard = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
            ClipData clipData = null;
            if (clipboard == null) return;
            switch (mimeType == null ? "text/plain" : mimeType) {
                case "text/plain":
                    clipData = ClipData.newPlainText("AWT Paste", data == null ? "" : data);
                    break;
                case "text/html":
                    clipData = ClipData.newHtmlText("AWT Paste", data == null ? "" : data, data == null ? "" : data);
            }
            if (clipData != null) clipboard.setPrimaryClip(clipData);
        });
    }

    public void setScaleFactor(double scaleFactor) {
        this.scaleFactor = Double.isFinite(scaleFactor) && scaleFactor > 0 ? scaleFactor : 1d;
    }

    public double getScaleFactor() {
        return scaleFactor;
    }

    public void setController(String controller) {
        this.controller = controller;
    }

    public String getController() {
        return controller;
    }

    public void setGameDir(String gameDir) {
        this.gameDir = gameDir;
    }

    @Nullable
    public String getGameDir() {
        return gameDir;
    }

    public void setRenderer(String renderer) {
        this.renderer = renderer;
    }

    @Nullable
    public String getRenderer() {
        return renderer;
    }

    public void setGraphicsBackend(String backend) {
        graphicsBackend = backend == null ? "" : backend;
    }

    public String getGraphicsBackend() { return graphicsBackend; }

    /** Native Vulkan presentation is not intercepted by the GL swap hooks. */
    public boolean isFrameSamplingSupported() { return !"vulkan".equals(graphicsBackend); }

    public static native void nativeSetFrameSamplingEnabled(boolean enabled);
    public static native void nativeSetFrameSamplingPaused(boolean paused);
    public static native void nativeSetFrameSamplingRoute(int unsupportedMask);
    /** Header: [1, enabled, paused, sourceMask, unsupportedMask, overwritten,
     * contentionDrops, invalidOrGapCount, sampleCount], followed by ns intervals.
     * Source bits: GLFW=1, SDL_EGL=2; unsupported native Vulkan=4. */
    public static native long[] nativeSnapshotFrameSamples(boolean clear);

    public void setJava(String java) {
        this.java = java;
    }

    public String getJava() {
        return java;
    }

    public void setSurfaceDestroyed(boolean surfaceDestroyed) {
        this.surfaceDestroyed = surfaceDestroyed;
        updateFrameSamplingPause(surfaceDestroyed);
        Thread rendererThread = awtRendererThread;
        if (surfaceDestroyed && rendererThread != null && rendererThread != Thread.currentThread()) rendererThread.interrupt();
    }

    public boolean isSurfaceDestroyed() {
        return surfaceDestroyed;
    }

    /** Rebind a recreated window without starting a second game JVM. */
    public synchronized void replaceRenderingSurface(Surface replacement) {
        surface = Objects.requireNonNull(replacement, "rendering surface");
        surfaceDestroyed = false;
        updateFrameSamplingPause(false);
        Thread oldRenderer = awtRendererThread;
        if (oldRenderer != null) oldRenderer.interrupt();
        if (!lifecycle.isNew() && !lifecycle.isExited()) handleWindow();
    }

    private static void updateFrameSamplingPause(boolean paused) {
        try { nativeSetFrameSamplingPaused(paused); }
        catch (RuntimeException | LinkageError ignored) { /* Diagnostics cannot block a surface lifecycle event. */ }
    }

    @NonNull
    public String getLogPath() {
        return logPath;
    }

    public void setLogPath(String logPath) {
        this.logPath = logPath;
    }

    public void receiveLog(String log) {
        FCLBridgeCallback listener = callback;
        if (listener != null) {
            try {
                listener.onLog(log);
            } catch (RuntimeException e) {
                Log.e("HCL-JVM", "JVM log callback failed", e);
            }
        }
    }

    private synchronized void handleWindow() {
        Surface renderSurface = surface;
        if (renderSurface == null || surfaceDestroyed || lifecycle.isExited()) return;
        if (gameDir != null) {
            receiveLog("invoke setFCLNativeWindow\n");
            CallbackBridge.setupBridgeWindow(renderSurface);
            return;
        }
        // A replacement waits for the old JNI/Canvas work to finish before taking over.
        if (awtRendererThread != null) return;
        receiveLog("start Android AWT Renderer thread\n");
        Thread rendererThread = new Thread(() -> {
            Bitmap bitmap = null;
            boolean invalidFrameLogged = false;
            final long frameInterval = 1_000_000_000L / 30L;
            try {
                bitmap = Bitmap.createBitmap(DEFAULT_WIDTH, DEFAULT_HEIGHT, Bitmap.Config.ARGB_8888);
                Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
                while (surface == renderSurface && !surfaceDestroyed && !lifecycle.isExited() && !Thread.currentThread().isInterrupted()
                        && renderSurface.isValid()) {
                    long start = System.nanoTime();
                    // JNI/bitmap work must complete before holding the platform Canvas lock.
                    int[] pixels = renderAWTScreenFrame();
                    if (pixels != null && pixels.length >= DEFAULT_WIDTH * DEFAULT_HEIGHT) {
                        bitmap.setPixels(pixels, 0, DEFAULT_WIDTH, 0, 0, DEFAULT_WIDTH, DEFAULT_HEIGHT);
                    } else if (pixels != null && !invalidFrameLogged) {
                        invalidFrameLogged = true;
                        receiveLog("Ignoring undersized AWT pixel buffer: " + pixels.length + "\n");
                    }
                    if (surface != renderSurface || surfaceDestroyed || lifecycle.isExited() || !renderSurface.isValid()) break;
                    Canvas canvas = null;
                    try {
                        canvas = renderSurface.lockCanvas(null);
                        if (canvas != null) {
                            canvas.drawRGB(0, 0, 0);
                            canvas.drawBitmap(bitmap, 0, 0, paint);
                        }
                    } finally {
                        if (canvas != null) renderSurface.unlockCanvasAndPost(canvas);
                    }
                    long remaining = frameInterval - (System.nanoTime() - start);
                    if (remaining > 0) LockSupport.parkNanos(remaining);
                }
            } catch (RuntimeException | LinkageError e) {
                if (!surfaceDestroyed && !lifecycle.isExited()) receiveLog("AWT renderer stopped: " + e + "\n");
            } finally {
                if (bitmap != null && !bitmap.isRecycled()) bitmap.recycle();
                try {
                    renderSurface.release();
                } catch (RuntimeException e) {
                    Log.w("HCL-JVM", "AWT surface was already released", e);
                }
                synchronized (FCLBridge.this) {
                    if (awtRendererThread == Thread.currentThread()) {
                        awtRendererThread = null;
                        if (surface != renderSurface && !surfaceDestroyed && !lifecycle.isExited()) handleWindow();
                    }
                }
            }
        }, "HCL-AWT-Renderer");
        awtRendererThread = rendererThread;
        rendererThread.start();
    }

    public static int getFps() {
        return CallbackBridge.getFps();
    }

    public String getModSummary() {
        return modSummary;
    }

    public void setModSummary(String modSummary) {
        this.modSummary = modSummary;
    }

    public boolean hasTouchController() {
        return hasTouchController;
    }

    public void setHasTouchController(boolean hasTouchController) {
        this.hasTouchController = hasTouchController;
    }
}
