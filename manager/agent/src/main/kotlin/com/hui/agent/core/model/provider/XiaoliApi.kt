package com.hui.agent.core.model.provider

/**
 * 内置小栎 API（OpenAI 兼容中转站）。
 *
 * 参考 D:\DSH\eta 的 Eta 内置供应商：
 *  - 站点根：https://www.xiaoyue.homes
 *  - OpenAI 兼容 base：https://www.xiaoyue.homes/v1
 *  - Key 在「模型」页点「设置 Key」保存（Android Keystore 加密，不落明文）
 *  - 未配置 Key 时路由会自动跳过它，不会影响其它供应商的回退链
 */
object XiaoliApi {
    const val ID = "xiaoli"
    const val NAME = "小栎 API"
    const val HOST = "https://www.xiaoyue.homes"
    const val BASE_URL = "$HOST/v1"
    const val DEFAULT_MODEL = "deepseek-v4.1-flash-1214"
    const val KEY_URL = "$HOST/register"
    const val CONTEXT_WINDOW = 128_000

    fun displayName(providerId: String): String = if (providerId == ID) NAME else providerId
}
