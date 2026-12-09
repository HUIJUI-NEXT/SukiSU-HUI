package org.lwjgl.glfw;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;

/**
 * HCL-Pro 输入桥的 Java 侧（org.lwjgl.glfw.CallbackBridge）。
 *
 * 上游 FCL 只公开了一个 60 行的精简版本，而 HCL-Pro 的 FCL 源码用到了完整输入桥：
 * 修饰键状态、窗口尺寸、手柄直通缓冲、SDL 复位、帧率读取等。HCL-Pro 的 LWJGL 模块
 * 未随仓库公开，这里按三处权威来源把契约补全，保证编译期符号一致：
 *
 *   1. FCL/src/main/jni/input_bridge_v3.c 的 critical_fcns[] / noncritical_fcns[]
 *      → 本类必须声明的 native 方法与精确 JNI 签名；
 *   2. 同一文件的 GetStaticMethodID 段
 *      → native 反过来回调的 Java 方法（accessAndroidClipboard 等）；
 *   3. FCL 源码里所有 CallbackBridge.* 调用点
 *      → 静态字段与方法签名。
 *
 * 运行期真正的输入注入由 libpojavexec 完成，本类只做状态缓存与转发。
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

    /** GLFW 手柄按钮/轴数量上限，缓冲开得比实际用到的 15/6 大一号，避免越界。 */
    private static final int GAMEPAD_BUTTON_SLOTS = 16;
    private static final int GAMEPAD_AXIS_SLOTS = 8;

    public static final ByteBuffer sGamepadButtonBuffer = allocateByte(GAMEPAD_BUTTON_SLOTS);
    public static final FloatBuffer sGamepadAxisBuffer = allocateFloat(GAMEPAD_AXIS_SLOTS);

    private static volatile boolean cleanroomActive = false;
    private static volatile Object fclBridge;
    private static volatile int fps = 0;

    static {
        INPUT_DEBUG_ENABLED = Boolean.parseBoolean(System.getProperty("glfwstub.debugInput", "false"));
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
        nativeSendCursorPos(x, y);
    }

    public static void sendCursorDelta(float dx, float dy) {
        nativeSendCursorPos(dx, dy);
    }

    public static void sendMouseButton(int button, boolean press) {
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

    /** 由 FCLBridge 在渲染 surface 就绪时调用；纯 Java 侧只记录尺寸变化。 */
    public static void setupBridgeWindow(Object surface) {
        // surface 由 JVMActivity/FCLBridge 持有，回调到 native 侧通过 sendUpdateWindowSize 完成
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

    /** 帧率由 native 帧统计写入；没有写入方时如实返回 0，不伪造数值。 */
    public static int getFps() {
        return fps;
    }

    public static void setFps(int value) {
        fps = value;
    }

    /**
     * HCL 用它恢复窗口的 FOCUSED/HOVERED 属性。上游 GLFW.java 没有 glfwSetWindowAttrib，
     * 这里保持空实现：窗口属性在 JVMActivity 重建 surface 时已由 GLFW 自身处理。
     */
    public static void nativeSetWindowAttrib(int attrib, int value) {
        // no-op: 见方法注释
    }

    public static void clearSdlBridgeState() {
        // 状态由 SdlBridge / SDLSurface 持有，这里只保证复位幂等
        sGamepadDirectInput = false;
    }

    // ------------------------------------------------------- native 注入点

    public static native void nativeSendData(boolean isAndroid, int type, String data);

    public static native boolean nativeSetInputReady(boolean ready);

    public static native String nativeClipboard(int action, byte[] copy);

    public static native void nativeSetGrabbing(boolean grab);

    public static native boolean nativeNotifyLauncher(int type, int[] action);

    // input_bridge_v3.c 的 RegisterNatives 表（critical / noncritical 共用签名）
    public static native void nativeSetUseInputStackQueue(boolean useStackQueue);

    public static native boolean nativeSendChar(char code);

    public static native boolean nativeSendCharMods(char code, int mods);

    public static native void nativeSendKey(int key, int scancode, int mods, int press);

    public static native void nativeSendCursorPos(float x, float y);

    public static native void nativeSendMouseButton(int button, int state, int mods);

    public static native void nativeResetInputState();

    public static native void nativeSendScroll(double x, double y);

    public static native void nativeSendScreenSize(int width, int height);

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
