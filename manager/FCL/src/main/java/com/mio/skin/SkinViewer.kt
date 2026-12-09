package com.mio.skin

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.AttributeSet
import android.view.Choreographer
import android.view.MotionEvent
import android.view.TextureView
import android.view.ViewConfiguration
import com.tungsten.fclcore.util.Logging
import java.util.IdentityHashMap
import kotlin.math.sqrt

/**
 * 皮肤 3D 预览容器（TextureView + EGL14 + 独立渲染线程），
 * 替代旧 GLSurfaceView 实现：setOpaque(false) 参与视图层级透明合成，
 * Choreographer 驱动 vsync 步进的连续渲染（等价 RENDERMODE_CONTINUOUSLY）。
 *
 * 生命周期：onResume/onPause 控制帧循环（surface 未就绪时记忆状态）；
 * surface 销毁时转交渲染线程在 EGL 释放后回收；新 surface 等旧会话结束后才接管渲染器。
 * 手势：单指拖动旋转、双指捏合缩放（0.7~2.0）、单击压扁（带音效）、松手回正、双指点击弹设置；
 */
class SkinViewer @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : TextureView(context, attrs), TextureView.SurfaceTextureListener {

    private var renderer: SkinRenderer? = null
    private var density = 1f

    /** 双指点击模型回调（UI 线程，SAM 接口便于 Java 侧 lambda 调用） */
    fun interface OnTwoFingerTapListener {
        fun onTwoFingerTap()
    }

    var onTwoFingerTap: OnTwoFingerTapListener? = null

    // 触摸状态（仅 UI 线程访问）
    private var previousX = 0f
    private var previousY = 0f

    /** 多指手势刚结束（第二指抬起）后的首个 MOVE 仅作基准复位，不参与旋转，避免 dx 跳变导致模型猛转 */
    private var skipNextRotate = false
    private var primaryPointerId = 0
    private var secondaryPointerId = 0
    private var pinchStartDistance = 0.0
    private var pinchStartScale = 1f
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    // 双指点击检测：双指按下后短时间抬起且未移动即视为点击（与捏合缩放共存）
    private var twoFingerGesture = false
    private var twoFingerMoved = false
    private var twoFingerDownTime = 0L
    private var heldPointerStartX = 0f
    private var heldPointerStartY = 0f
    private var newPointerStartX = 0f
    private var newPointerStartY = 0f

    // 本次按下的起点（单击压扁的位移判定）
    private var downX = 0f
    private var downY = 0f

    // Only the UI thread changes session selection. Worker completion is marshalled back here.
    private val mainHandler = Handler(Looper.getMainLooper())
    private val surfaceSessions = IdentityHashMap<SurfaceTexture, RenderSession>()
    private var visibleSession: RenderSession? = null
    private val renderSessions = SkinRenderLifecycle<RenderSession>({ it.start() }, { it.stop() })

    @Volatile
    private var resumeRequested = false

    init {
        isOpaque = false
        isClickable = true
        surfaceTextureListener = this
        SkinTapSound.preload(context)
    }

    /** 绑定渲染器与手势密度（须在 surface 可用前调用） */
    fun setRenderer(renderer: SkinRenderer, density: Float) {
        this.renderer = renderer
        this.density = density
    }

    fun onResume() {
        resumeRequested = true
        visibleSession?.resume()
    }

    fun onPause() {
        resumeRequested = false
        visibleSession?.pause()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        try {
            if (event.pointerCount == 1) {
                val x = event.x
                val y = event.y
                if (event.action == MotionEvent.ACTION_DOWN) {
                    downX = x
                    downY = y
                }
                if (event.action == MotionEvent.ACTION_MOVE) {
                    if (skipNextRotate) {
                        skipNextRotate = false
                    } else {
                        renderer?.rotateStep((x - previousX) / density, (y - previousY) / density)
                    }
                }
                if (event.actionMasked == MotionEvent.ACTION_UP) {
                    if (twoFingerGesture) {
                        // 双指手势收尾：短按且未移动判定为双指点击，不触发单击压扁
                        if (!twoFingerMoved && event.eventTime - twoFingerDownTime < TAP_INTERVAL) {
                            onTwoFingerTap?.onTwoFingerTap()
                        }
                        twoFingerGesture = false
                    } else {
                        // 单击（短按未拖动）触发点按压扁与音效；无论是否拖动，手势结束都开始回正
                        val dx = x - downX
                        val dy = y - downY
                        if (event.eventTime - event.downTime < TAP_INTERVAL &&
                            dx * dx + dy * dy < touchSlop * touchSlop
                        ) {
                            renderer?.squashTap()
                            SkinTapSound.play()
                        }
                    }
                    renderer?.onDragEnd()
                }
                if (event.actionMasked == MotionEvent.ACTION_CANCEL) {
                    twoFingerGesture = false
                }
                previousX = x
                previousY = y
            } else if (event.pointerCount == 2) {
                if (event.actionMasked == MotionEvent.ACTION_POINTER_UP) {
                    // 第二指抬起后恢复单指旋转时，previous 基准已过期
                    skipNextRotate = true
                }
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN ->
                        primaryPointerId = event.getPointerId(event.actionIndex)

                    MotionEvent.ACTION_POINTER_DOWN -> {
                        secondaryPointerId = event.getPointerId(event.actionIndex)
                        // 进入双指手势：记录按压时刻与两指起点，供双指点击判定
                        twoFingerGesture = true
                        twoFingerMoved = false
                        twoFingerDownTime = event.eventTime
                        newPointerStartX = event.getX(event.actionIndex)
                        newPointerStartY = event.getY(event.actionIndex)
                        val heldIndex = event.findPointerIndex(primaryPointerId)
                        heldPointerStartX = event.getX(heldIndex)
                        heldPointerStartY = event.getY(heldIndex)
                        val deltaX = event.getX(heldIndex) - newPointerStartX
                        val deltaY = event.getY(heldIndex) - newPointerStartY
                        pinchStartDistance = sqrt((deltaX * deltaX + deltaY * deltaY).toDouble())
                        pinchStartScale = renderer?.getScale() ?: 1f
                    }

                    MotionEvent.ACTION_MOVE -> {
                        val heldIndex = event.findPointerIndex(primaryPointerId)
                        val newIndex = event.findPointerIndex(secondaryPointerId)
                        if (!twoFingerMoved && heldIndex >= 0 && newIndex >= 0) {
                            // 任一指相对起点位移超 touchSlop 即视为捏合/双指平移，取消双指点击判定
                            val dx0 = event.getX(heldIndex) - heldPointerStartX
                            val dy0 = event.getY(heldIndex) - heldPointerStartY
                            val dx1 = event.getX(newIndex) - newPointerStartX
                            val dy1 = event.getY(newIndex) - newPointerStartY
                            val slopSq = touchSlop * touchSlop
                            if (dx0 * dx0 + dy0 * dy0 > slopSq || dx1 * dx1 + dy1 * dy1 > slopSq) {
                                twoFingerMoved = true
                            }
                        }
                        val deltaX = event.getX(heldIndex) -
                                event.getX(newIndex)
                        val deltaY = event.getY(heldIndex) -
                                event.getY(newIndex)
                        val distance = sqrt((deltaX * deltaX + deltaY * deltaY).toDouble())
                        val delta = (distance - pinchStartDistance).toFloat()
                        val diagonal = sqrt((width * width + height * height).toDouble()).toFloat()
                        renderer?.setScale(pinchStartScale + delta / diagonal)
                    }
                }
            }
        } catch (_: Throwable) {
        }
        return true
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        surfaceSessions[surface]?.let {
            it.resize(width, height)
            return
        }
        val session = RenderSession(surface, width, height)
        surfaceSessions[surface] = session
        visibleSession = session
        renderSessions.request(session)
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
        surfaceSessions[surface]?.resize(width, height)
    }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        val session = surfaceSessions.remove(surface)
        if (visibleSession === session) visibleSession = null
        if (session == null) surface.release()
        else {
            session.surfaceDestroyed()
            renderSessions.stop(session)
        }
        // A slow driver must never make the UI release a SurfaceTexture still used by EGL.
        return false
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {
    }

    // ---- Each surface owns its worker, EGL objects and vsync callbacks. ----

    private inner class RenderSession(
        private val surface: SurfaceTexture,
        private var width: Int,
        private var height: Int,
    ) {
        private val skinRenderer = renderer
        private val surfaceLease = SkinRenderLifecycle.SurfaceLease { surface.release() }
        private var renderThread: HandlerThread? = null
        private var renderHandler: Handler? = null
        private var choreographer: Choreographer? = null
        private var frameCallback: Choreographer.FrameCallback? = null
        private var lastFrameNanos = 0L
        private var frameLoopRunning = false
        private var closed = false

        @Volatile
        private var stopRequested = false

        // No later session can read or destroy these handles.
        private var eglDisplay = EGL14.EGL_NO_DISPLAY
        private var eglContext = EGL14.EGL_NO_CONTEXT
        private var eglSurface = EGL14.EGL_NO_SURFACE

        fun start() {
            if (!surfaceLease.tryStart()) {
                mainHandler.post { renderSessions.finished(this) }
                return
            }
            val initialWidth = width
            val initialHeight = height
            val thread = HandlerThread("SkinRenderThread")
            renderThread = thread
            try {
                thread.start()
                val handler = Handler(thread.looper)
                renderHandler = handler
                if (!handler.post {
                        try {
                            if (stopRequested || !initEGL(surface)) {
                                if (!stopRequested) Logging.LOG.warning("SkinViewer: EGL init failed")
                                finish()
                                return@post
                            }
                            if (stopRequested) {
                                finish()
                                return@post
                            }
                            skinRenderer?.onSurfaceCreated()
                            skinRenderer?.onSurfaceChanged(initialWidth, initialHeight)
                            setupFrameLoop()
                            if (resumeRequested) startFrameLoop()
                        } catch (error: Throwable) {
                            Logging.LOG.warning("SkinViewer: render initialization failed: $error")
                            finish()
                        }
                    }) {
                    closed = true
                    complete()
                }
            } catch (error: RuntimeException) {
                Logging.LOG.warning("SkinViewer: unable to start render worker: $error")
                closed = true
                complete()
            }
        }

        fun stop() {
            stopRequested = true
            renderHandler?.post { finish() }
        }

        fun surfaceDestroyed() {
            surfaceLease.destroyed()
        }

        fun resume() {
            renderHandler?.post { startFrameLoop() }
        }

        fun pause() {
            renderHandler?.post { stopFrameLoop() }
        }

        fun resize(width: Int, height: Int) {
            this.width = width
            this.height = height
            renderHandler?.post {
                if (!closed && !stopRequested) {
                    try { skinRenderer?.onSurfaceChanged(width, height) }
                    catch (error: Throwable) {
                        Logging.LOG.warning("SkinViewer: resizing the preview failed: $error")
                        finish()
                    }
                }
            }
        }

        /** Render-thread-only teardown; never touches another session's thread or EGL handles. */
        private fun finish() {
            if (closed) return
            closed = true
            try { stopFrameLoop() }
            finally {
                try { releaseEGL() }
                finally { complete() }
            }
        }

        private fun complete() {
            try { surfaceLease.finished() }
            finally {
                renderThread?.quitSafely()
                // The next session may now enter SkinRenderer, even if this Looper is still exiting.
                mainHandler.post { renderSessions.finished(this) }
            }
        }

        private fun initEGL(surface: SurfaceTexture): Boolean {
            eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            if (eglDisplay == EGL14.EGL_NO_DISPLAY) {
                return false
            }
            val version = IntArray(2)
            if (!EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) {
                return false
            }
            val configAttribs = intArrayOf(
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_DEPTH_SIZE, 16,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_NONE
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val counts = IntArray(1)
            if (!EGL14.eglChooseConfig(
                    eglDisplay,
                    configAttribs,
                    0,
                    configs,
                    0,
                    1,
                    counts,
                    0
                ) || counts[0] == 0
            ) {
                return false
            }
            val contextAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
            eglContext =
                EGL14.eglCreateContext(eglDisplay, configs[0], EGL14.EGL_NO_CONTEXT, contextAttribs, 0)
            if (eglContext == EGL14.EGL_NO_CONTEXT) {
                return false
            }
            eglSurface = EGL14.eglCreateWindowSurface(
                eglDisplay,
                configs[0],
                surface,
                intArrayOf(EGL14.EGL_NONE),
                0
            )
            if (eglSurface == EGL14.EGL_NO_SURFACE) {
                return false
            }
            return EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)
        }

        private fun releaseEGL() {
            if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(
                    eglDisplay,
                    EGL14.EGL_NO_SURFACE,
                    EGL14.EGL_NO_SURFACE,
                    EGL14.EGL_NO_CONTEXT
                )
                if (eglSurface != EGL14.EGL_NO_SURFACE) {
                    EGL14.eglDestroySurface(eglDisplay, eglSurface)
                }
                if (eglContext != EGL14.EGL_NO_CONTEXT) {
                    EGL14.eglDestroyContext(eglDisplay, eglContext)
                }
            }
            eglSurface = EGL14.EGL_NO_SURFACE
            eglContext = EGL14.EGL_NO_CONTEXT
            EGL14.eglReleaseThread()
            eglDisplay = EGL14.EGL_NO_DISPLAY
        }

        // ---- 帧循环（渲染线程） ----

        private fun setupFrameLoop() {
            val choreographer = Choreographer.getInstance()
            this.choreographer = choreographer
            val callback = object : Choreographer.FrameCallback {
                override fun doFrame(frameTimeNanos: Long) {
                    if (stopRequested || !resumeRequested || closed) {
                        stopFrameLoop()
                        return
                    }
                    if (frameLoopRunning) {
                        // 帧率上限 60：距上一渲染帧不足帧间隔时跳过本次 vsync（高刷新率屏幕下生效）
                        if (lastFrameNanos == 0L || frameTimeNanos - lastFrameNanos >= FRAME_INTERVAL_NANOS) {
                            val delta = if (lastFrameNanos == 0L) {
                                1f / 60f
                            } else {
                                (frameTimeNanos - lastFrameNanos) / 1_000_000_000f
                            }
                            lastFrameNanos = frameTimeNanos
                            try {
                                skinRenderer?.onDrawFrame(delta)
                                if (!EGL14.eglSwapBuffers(eglDisplay, eglSurface)) {
                                    finish()
                                    return
                                }
                            } catch (e: Throwable) {
                                Logging.LOG.warning("SkinViewer: render frame failed: $e")
                                finish()
                                return
                            }
                        }
                        if (frameLoopRunning) {
                            choreographer.postFrameCallback(this)
                        }
                    }
                }
            }
            frameCallback = callback
        }

        private fun startFrameLoop() {
            if (closed || stopRequested || !resumeRequested) return
            val callback = frameCallback ?: return
            if (frameLoopRunning) {
                return
            }
            frameLoopRunning = true
            lastFrameNanos = 0L
            choreographer?.postFrameCallback(callback)
        }

        private fun stopFrameLoop() {
            frameLoopRunning = false
            frameCallback?.let { choreographer?.removeFrameCallback(it) }
        }

    }

    companion object {
        /** 双指点击/单击压扁的按压时长上限（毫秒） */
        private const val TAP_INTERVAL = 250L

        /** 帧率上限 60fps 的帧间隔（略低于 16.67ms，容忍 vsync 时间戳抖动） */
        private const val FRAME_INTERVAL_NANOS = 16_000_000L
    }
}
