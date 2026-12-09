package com.tungsten.fcl.ui.main.hex

import android.app.ActivityManager
import android.content.Context
import com.tungsten.fcllibrary.component.theme.ThemeEngine

/**
 * HCL 流畅模式（Light Mode）。
 *
 * 一条开关同时处理：关闭 3D 皮肤模型预览、关闭动态视频背景、缩短入场动画时长。
 * 低内存设备（< 6GB 或 Android low-RAM 标记）默认开启，减少界面资源消耗。
 */
object HexPerfMode {

    private const val PREFS = "launcher"
    private const val KEY_LIGHT = "hex_light_mode"
    private const val KEY_VIDEO = "hex_video_enabled"
    private const val KEY_PREVIOUS_SKIN = "hex_light_previous_skin"
    private const val KEY_PREVIOUS_ANIMATION = "hex_light_previous_animation"
    private const val THRESHOLD_MB = 6144L
    @Volatile private var detectedDefault: Boolean? = null

    @JvmStatic
    fun isLightMode(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // SharedPreferences defaults are evaluated eagerly: avoid querying ActivityManager on every draw.
        return if (prefs.contains(KEY_LIGHT)) prefs.getBoolean(KEY_LIGHT, false)
        else defaultLightMode(context)
    }

    @JvmStatic
    fun setLightMode(context: Context, on: Boolean) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val editor = prefs.edit().putBoolean(KEY_LIGHT, on)
        val engine = ThemeEngine.getInstance()
        engine.setupThemeEngine(context)
        val theme = engine.getTheme()
        if (on) {
            if (!prefs.contains(KEY_PREVIOUS_ANIMATION)) {
                editor.putBoolean(KEY_PREVIOUS_SKIN, theme.closeSkinModel)
                editor.putInt(KEY_PREVIOUS_ANIMATION, theme.animationSpeed)
            }
            editor.apply()
            engine.setCloseSkinModel(true)
            // Respect an existing preference for reduced or disabled motion.
            engine.setAnimationSpeed(minOf(theme.animationSpeed, 4))
        } else {
            if (prefs.contains(KEY_PREVIOUS_ANIMATION)) {
                // Do not overwrite settings the user changed while light mode was enabled.
                if (theme.closeSkinModel) engine.setCloseSkinModel(prefs.getBoolean(KEY_PREVIOUS_SKIN, true))
                val previous = prefs.getInt(KEY_PREVIOUS_ANIMATION, theme.animationSpeed)
                if (theme.animationSpeed == minOf(previous, 4)) engine.setAnimationSpeed(previous)
            }
            editor.remove(KEY_PREVIOUS_SKIN).remove(KEY_PREVIOUS_ANIMATION).apply()
        }
    }

    @JvmStatic
    fun isVideoEnabled(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_VIDEO, true) && !isLightMode(context)
    }

    @JvmStatic
    fun setVideoEnabled(context: Context, on: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_VIDEO, on).apply()
    }

    @JvmStatic
    fun totalRamMb(context: Context): Long {
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val info = ActivityManager.MemoryInfo()
        manager?.getMemoryInfo(info)
        return info.totalMem / (1024L * 1024L)
    }

    @JvmStatic
    fun defaultLightMode(context: Context): Boolean {
        detectedDefault?.let { return it }
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val total = totalRamMb(context)
        return (manager?.isLowRamDevice == true || total in 1 until THRESHOLD_MB).also { detectedDefault = it }
    }
}
