package org.lwjgl.glfw;

import dalvik.annotation.optimization.CriticalNative;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;

/**
 * HCL-Pro 输入桥的 Java 侧（org.lwjgl.glfw.CallbackBridge）。
 *
 * 上游 FCL 只公开了一个精简版本，HCL-Pro 的 FCL 源码用到了完整输入桥：修饰键状态、
 * 窗口尺寸、手柄直通缓冲、SDL 复位、帧率读取等。
 *
 * 契约来源：
 *   1. FCL/src/main/jni/input_bridge_v3.c 的 critical_fcns[] / noncritical_fcns[]
 *      —— 这些方法必须声明成 native，RegisterNatives 只会绑定 native 方法，
 *         写成普通 Java 方法会直接 NoSuchMethodError 并且 JNI 侧 ABORT；
 *   2. libpojavexec.so 的导出符号（getFps / nativeClipboard / nativeSetGrabbing /
 *      nativeSetInputReady / nativeNotifyLauncher / nativeSetWindowAttrib /
 *      setupBridgeWindow）—— 同样声明成 native 才能命中；
 *   3. FCL 源码里所有 CallbackBridge.* 调用点。
 *
 * 前提：libpojavexec.so 必须在第一次调用这些方法之前加载完成（见 FCLBridge 的静态块）。
 */
public class CallbackBridge {
    public static final int CLIPBOARD_COPY = 2000;
    public static final int CLIPBOARD_PASTE = 2001;

    public static final int EVENT_TYPE_CHAR = 1000;
    public static final int EVENT_TYPE_CHAR_MODS = 1001;
    public static final int EVENT_TYPE_CURSOR_ENTER = 1002;
    public static final int EVENT_TYPE_CURSOR_POS = 1003;
    public static final int EVENT_TYPE_FRAMEBUFFER_SIZE = 1004;
    public static final int EVENT_TYPE_KEY = 1005;
    public static final int EVENT_TYPE_MOUSE_BUTTON = 1006;
    public static final int EVENT_TYPE_SCROLL = 1007;
    public static final int EVENT_TYPE_WINDOW_SIZE = 1008;

    public static final int ANDROID_TYPE_GRAB_STATE = 0;

    public static final boolean INPUT_DEBUG_ENABLED;

    /** 窗口逻辑尺寸，JVMActivity 在 surface 变化时写入。 */
    public static volatile int windowWidth = 0;
    public static volatile int windowHeight = 0;

    /** 修饰键状态，EfficientAndroidLWJGLKeycode 每次分发按键前刷新。 */
    public static volatile boolean holdingAlt = false;
    public static volatile boolean holdingCapslock = false;
    public static volatile boolean holdingCtrl = false;
    public static volatile boolean holdingNumlock = false;
    public static volatile boolean holdingShift = false;

    /** 手柄直通模式；DirectGamepad 只有在它为 true 时才把事件写进下面的缓冲区。 */
    public static volatile boolean sGamepadDirectInput = false;

    private static final int GAMEPAD_BUTTON_SLOTS = 16;
    private static final int GAMEPAD_AXIS_SLOTS = 8;

    public static final ByteBuffer sGamepadButtonBuffer = allocateByte(GAMEPAD_BUTTON_SLOTS);
    public static final FloatBuffer sGamepadAxisBuffer = allocateFloat(GAMEPAD_AXIS_SLOTS);

    private static volatile boolean cleanroomActive = false;
    private static volatile Object fclBridge;

    static {
        INPUT_DEBUG_ENABLED = Boolean.parseBoolean(System.getProperty("glfwstub.debugInput", "false"));
        // 尽早把输入桥拉起来：RegisterNatives 的目标就是这个类，
        // 类初始化时加载能保证后续任何一次 native 调用都已经绑定好。
        // 加载失败也不能让类初始化炸掉，所以吞掉异常。
        try {
            System.loadLibrary("pojavexec");
        } catch (Throwable ignored) {
        }
    }

    /** 按钮缓冲必须按 byte 存放：DirectGamepad 用的是 GLFW_PRESS/RELEASE 的 Byte 常量。 */
    private static ByteBuffer allocateByte(int slots) {
        return ByteBuffer.allocateDirect(slots).order(ByteOrder.nativeOrder());
    }

    private static FloatBuffer allocateFloat(int slots) {
        ByteBuffer buffer = ByteBuffer.allocateDirect(slots * Float.BYTES).order(ByteOrder.nativeOrder());
        return buffer.asFloatBuffer();
    }

    // ---------------------------------------------------------------- 发送侧

    public static void sendData(int type, String data) {
        nativeSendData(false, type, data);
    }

    public static void sendChar(char keyChar, int mods) {
        nativeSendCharMods(keyChar, mods);
    }

    /** 单键快速点按（EfficientAndroidLWJGLKeycode#execKeyIndex 使用）。 */
    public static void sendKeyPress(short key) {
        sendKeyPress(key, '\u0000', 0, 0, true);
        sendKeyPress(key, '\u0000', 0, 0, false);
    }

    public static void sendKeyPress(short key, char keyChar, int scancode, int mods, boolean press) {
        sendKeycode(key, keyChar, scancode, mods, press);
    }

    public static void sendKeycode(int keycode, char keyChar, int scancode, int mods, boolean press) {
        nativeSendKey(keycode, scancode, mods, press ? 1 : 0);
        if (press && keyChar != '\u0000') {
            nativeSendCharMods(keyChar, mods);
        }
        setModifiers(keycode, press);
    }

    public static void setModifiers(int keycode, boolean press) {
        switch (keycode) {
            case GLFW.GLFW_KEY_LEFT_SHIFT, GLFW.GLFW_KEY_RIGHT_SHIFT -> holdingShift = press;
            case GLFW.GLFW_KEY_LEFT_CONTROL, GLFW.GLFW_KEY_RIGHT_CONTROL -> holdingCtrl = press;
            case GLFW.GLFW_KEY_LEFT_ALT, GLFW.GLFW_KEY_RIGHT_ALT -> holdingAlt = press;
            default -> { }
        }
    }

    public static int getCurrentMods() {
        int mods = 0;
        if (holdingShift) mods |= GLFW.GLFW_MOD_SHIFT;
        if (holdingCtrl) mods |= GLFW.GLFW_MOD_CONTROL;
        if (holdingAlt) mods |= GLFW.GLFW_MOD_ALT;
        if (holdingCapslock) mods |= GLFW.GLFW_MOD_CAPS_LOCK;
        if (holdingNumlock) mods |= GLFW.GLFW_MOD_NUM_LOCK;
        return mods;
    }

    public static void sendCursorPos(float x, float y) {
        if (Boolean.getBoolean("hui.inputDebug")) System.err.println("[HUI-INPUT] cursor " + x + "," + y);
        nativeSendCursorPos(x, y);
    }

    public static void sendCursorDelta(float dx, float dy) {
        nativeSendCursorPos(dx, dy);
    }

    public static void sendMouseButton(int button, boolean press) {
        if (Boolean.getBoolean("hui.inputDebug")) System.err.println("[HUI-INPUT] button " + button + " press=" + press);
        nativeSendMouseButton(button, press ? 1 : 0, 0);
    }

    public static void sendScroll(double x, double y) {
        nativeSendScroll(x, y);
    }

    public static void sendUpdateWindowSize(int width, int height) {
        windowWidth = width;
        windowHeight = height;
        nativeSendScreenSize(width, height);
    }

    public static void sendGrabbing(boolean grabbing, int x, int y) {
        nativeSetGrabbing(grabbing);
        if (grabbing) nativeSendCursorPos(x, y);
    }

    public static void resetInputState() {
        holdingAlt = holdingCapslock = holdingCtrl = holdingNumlock = holdingShift = false;
        sGamepadDirectInput = false;
        nativeResetInputState();
    }

    public static void setFCLBridge(Object bridge) {
        fclBridge = bridge;
    }

    public static boolean isCleanroomActive() {
        return cleanroomActive;
    }

    public static void setCleanroomActive(boolean active) {
        cleanroomActive = active;
    }

    /** SDL 桥接复位。CallbackBridge 自身不做输入状态缓存，保持幂等空实现。 */
    public static void clearSdlBridgeState() {
        sGamepadDirectInput = false;
    }

    // ------------------------------------------------ native（libpojavexec 提供）
    //
    // 下面这批要么由 input_bridge_v3.c 的 RegisterNatives 动态绑定，要么是
    // libpojavexec.so 的导出符号，两者都要求 Java 侧声明成 native。

    public static native void nativeSendData(boolean isAndroid, int type, String data);

    public static native boolean nativeSetInputReady(boolean ready);

    public static native String nativeClipboard(int action, byte[] copy);

    public static native void nativeSetGrabbing(boolean grab);

    public static native boolean nativeNotifyLauncher(int type, int[] action);

        @CriticalNative
    public static native void nativeSetUseInputStackQueue(boolean useStackQueue);

        @CriticalNative
    public static native boolean nativeSendChar(char code);

        @CriticalNative
    public static native boolean nativeSendCharMods(char code, int mods);

        @CriticalNative
    public static native void nativeSendKey(int key, int scancode, int mods, int press);

        @CriticalNative
    public static native void nativeSendCursorPos(float x, float y);

        @CriticalNative
    public static native void nativeSendMouseButton(int button, int state, int mods);

        @CriticalNative
    public static native void nativeResetInputState();

        @CriticalNative
    public static native void nativeSendScroll(double x, double y);

        @CriticalNative
    public static native void nativeSendScreenSize(int width, int height);

    public static native int getFps();

    public static native void nativeSetWindowAttrib(int attrib, int value);

    /** 由 FCLBridge 在渲染 surface 就绪时调用。C 侧按 jobject 接参，Java 侧用 Object 即可。 */
    public static native void setupBridgeWindow(Object surface);

    // ------------------------------------------- native → Java 回调（被 C 侧调用）

    /** C 侧通过 GetStaticMethodID 查找：(ILjava/lang/String;)Ljava/lang/String; */
    public static String accessAndroidClipboard(int action, String text) {
        return text;
    }

    /** C 侧回调：(Z)V */
    public static void onGrabStateChanged(boolean grabbing) {
        // 抓取状态由 Activity 侧监听，这里不额外分发
    }

    /** C 侧回调：()V */
    public static void onDirectInputEnable() {
        sGamepadDirectInput = true;
    }

    /** C 侧回调：(I[I)Z */
    public static boolean notifyLauncher(int type, int[] action) {
        return false;
    }
}
