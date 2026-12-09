package com.mio.skin

import com.tungsten.fcl.game.TexturesLoader
import com.tungsten.fclcore.auth.Account
import com.tungsten.fclcore.auth.yggdrasil.TextureModel
import com.tungsten.fclcore.fakefx.beans.InvalidationListener
import com.tungsten.fclcore.fakefx.beans.binding.ObjectBinding
import com.tungsten.fclcore.task.Schedulers
import com.tungsten.fclcore.task.Task

/**
 * 皮肤纹理加载器：替代原先基于 fakefx ObjectBinding/AsyncMappedBinding 的加载链
 * （那条链跨三个线程回调，异步结果与页面重建之间存在覆盖竞态，曾导致模型概率性停在默认皮肤）。
 *
 * 现为明确的回调式加载：IO 线程执行 [TexturesLoader.loadSkinAndCape]，结果统一投递到主线程，
 * 代际号保证只有最新一次请求的结果生效；textures 属性（微软/正版账户 profile 需异步加载）
 * 就绪后自动重载。
 *
 * 线程契约：[load] / [release] 必须在主线程调用。
 */
class SkinTextureLoader(private val renderer: SkinRenderer) {

    private var generation = 0

    /** 当前有效请求的账户；null 也可以是一次明确的默认皮肤请求。 */
    private var lastAccount: Account? = null
    private var requestActive = false

    /** 监听 textures 属性变化（profile 异步就绪后触发重载），账户切换/释放时解绑 */
    private var texturesBinding: ObjectBinding<*>? = null
    private var texturesListener: InvalidationListener? = null

    /**
     * 加载 [account] 的皮肤到渲染器；同账户且非强制时跳过。
     * [force] 用于皮肤文件变更/账户刷新后的强制重载。
     */
    fun load(account: Account?, force: Boolean) {
        if (requestActive && account === lastAccount && !force) {
            return
        }
        generation++
        val gen = generation
        unbindTexturesListener()
        lastAccount = account
        requestActive = true
        if (account == null) {
            renderer.updateTexture(TexturesLoader.getDefaultSkin(TextureModel.ALEX).image(), null, true)
            return
        }
        val binding = account.textures
        val listener = InvalidationListener {
            // Profile caches can invalidate on their IO thread. All request state and
            // listener changes belong to the UI thread, including this generation check.
            Schedulers.androidUIThread().execute {
                if (gen == generation) load(account, true)
            }
        }
        binding.addListener(listener)
        texturesBinding = binding
        texturesListener = listener

        val task: Task<TexturesLoader.SkinAndCape> = Task.supplyAsync { TexturesLoader.loadSkinAndCape(account) }
        task.whenComplete(Schedulers.androidUIThread()) { result, exception ->
            if (gen == generation) {
                if (exception != null || result == null) {
                    // A failed request must not suppress a later non-forced retry.
                    requestActive = false
                } else {
                    renderer.updateTexture(result.skin(), result.cape(), result.model()?.let { it == TextureModel.ALEX })
                }
            }
        }.start()
    }

    /** 页面 detach 时调用：解绑监听并使在答回调失效 */
    fun release() {
        generation++
        // Reattaching the same account needs a fresh request and profile listener.
        // Keep the renderer's last texture until the replacement request completes.
        requestActive = false
        lastAccount = null
        unbindTexturesListener()
    }

    private fun unbindTexturesListener() {
        val listener = texturesListener
        val binding = texturesBinding
        if (listener != null && binding != null) {
            binding.removeListener(listener)
        }
        texturesListener = null
        texturesBinding = null
    }
}
