plugins {
    alias(libs.plugins.agp.app) apply false
    alias(libs.plugins.agp.library) apply false
    alias(libs.plugins.kotlin) apply false
    alias(libs.plugins.compose.compiler) apply false
}

extra["androidMinSdkVersion"] = 24
extra["androidTargetSdkVersion"] = 37
extra["androidCompileSdkVersion"] = 37
extra["androidCompileSdkVersionMinor"] = 0
extra["androidBuildToolsVersion"] = "37.0.0"
extra["androidCompileNdkVersion"] = libs.versions.ndk.get()
extra["androidSourceCompatibility"] = JavaVersion.VERSION_21
extra["androidTargetCompatibility"] = JavaVersion.VERSION_21
extra["managerVersionCode"] = getVersionCode()
extra["managerVersionName"] = getVersionName()

/**
 * Version derivation must survive a checkout without git: release tarballs, CI source drops and
 * on-device builds have no .git, and a hard crash at configuration time makes the whole project
 * unbuildable there. Both helpers fall back instead of throwing.
 */
fun getGitCommitCount(): Int = runCatching {
    val process = Runtime.getRuntime().exec(arrayOf("git", "rev-list", "--count", "HEAD"))
    val text = process.inputStream.bufferedReader().use { it.readText().trim() }
    require(process.waitFor() == 0) { "git rev-list exited ${process.exitValue()}" }
    text.toInt()
}.getOrDefault(0)

private fun git(vararg args: String): String = runCatching {
    val process = Runtime.getRuntime().exec(arrayOf("git") + args)
    val text = process.inputStream.bufferedReader().use { it.readText().trim() }
    require(process.waitFor() == 0) { "git ${args.firstOrNull().orEmpty()} failed" }
    text
}.getOrDefault("")

fun getGitDescribe(): String {
    // Only version tags. The repository also carries the rolling `manager-ci`
    // tag, and without the pattern it becomes the version name, so every APK
    // was called SukiSU_Nova_manager-ci_<code>-<abi>-release.apk.
    val described = git("describe", "--tags", "--always", "--abbrev=0", "--match", "v[0-9]*")
    // --always falls back to a commit hash when no version tag is reachable, and a
    // hash in the file name is noise: use the newest version tag instead.
    if (described.isNotEmpty() && !described.matches(Regex("^[0-9a-f]{7,40}$"))) {
        return described
    }
    return git("tag", "--list", "v*", "--sort=-v:refname")
        .lineSequence()
        .map { it.trim() }
        .firstOrNull { it.isNotEmpty() }
        ?: "dev"
}

fun getVersionCode(): Int {
    // major*1000000 + minor*10000 + patch*100 + commitCount(0..99)
    // 之前的 major*10000 + commitCount 在没有 git 时恒为 20000，
    // 导致任何要求更高管理器版本的主题包都被判定为“需要更新管理器”。
    val commitCount = getGitCommitCount().coerceIn(0, 99)
    val major = 2
    val minor = 5
    val patch = 0
    return major * 1_000_000 + minor * 10_000 + patch * 100 + commitCount
}

fun getVersionName(): String {
    // HUI 的主版本独立于上游 Nova 的编号：同一版本号不能对应两种不同代码。
    // 没有 git 时（源码包/本机构建）落到固定值，而不是 "dev"。
    val described = getGitDescribe()
    return if (described == "dev" || described.isBlank()) "2.5.0" else described.removePrefix("v")
}
/**
 * 移植模块（ZipFileSystem / Terracotta / FCL）在各自 build 脚本里声明 buildToolsVersion，
 * 原因：AGP 9 的 newDsl 只注册 LibraryExtensionImpl，root 里按接口 configure 会直接失败。
 */
