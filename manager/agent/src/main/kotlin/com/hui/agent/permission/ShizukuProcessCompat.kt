package com.hui.agent.permission

import java.io.File

/**
 * 多版本兼容的 Shizuku 进程启动（唯一反射点）。
 *
 * 背景：`rikka.shizuku.Shizuku.newProcess(String[] cmd, String[] env, String dir)` 在 13.x 的各小版本中
 * 可能是 `(String[], String[], String)`，也可能带额外的 varargs 参数。为避免编译期签名不匹配，
 * 这里用反射依次尝试已知签名；全部失败时降级到 `ProcessBuilder`（无 Binder 特权，但会由上层
 * `TerminalService`/命令失败信息如实暴露，不会假装成功）。
 */
object ShizukuProcessCompat {

    fun newProcess(argv: Array<String>, env: Array<String>?, cwd: String?): Process? {
        val cls = runCatching { Class.forName("rikka.shizuku.Shizuku") }.getOrNull() ?: return null
        val strArr = arrayOf<String>().javaClass
        val strArr2 = arrayOf<Array<String>>().javaClass
        val stringCls = String::class.java
        val candidates: List<() -> Any?> = listOf(
            // 13.x 主签名
            { cls.getMethod("newProcess", strArr, strArr, stringCls).invoke(null, argv, env, cwd) },
            // 带 varargs 的变体（String[]...）
            { cls.getMethod("newProcess", strArr, strArr, stringCls, strArr2).invoke(null, argv, env, cwd, emptyArray<Array<String>>()) },
        )
        for (c in candidates) {
            val r = runCatching { c() }.getOrNull()
            if (r is Process) return r
        }
        return null
    }

    /** 最终降级：本地 ProcessBuilder。环境变量按 KEY=VALUE 解析。 */
    fun fallbackProcess(argv: Array<String>, env: Array<String>?, cwd: String?): Process? = try {
        ProcessBuilder(*argv).apply {
            cwd?.let { directory(File(it)) }
            if (!env.isNullOrEmpty()) {
                val m = environment()
                for (s in env) {
                    val i = s.indexOf('=')
                    if (i > 0) m[s.substring(0, i)] = s.substring(i + 1)
                }
            }
        }.start()
    } catch (e: Exception) {
        null
    }
}
