plugins {
    alias(libs.plugins.agp.library)
}

/**
 * Xposed API 的编译期桩。
 *
 * 官方 Xposed API 不发布到 Maven（api.xposed.info 已 404、libxposed 也不在 Central），
 * 但编译模块只需要知道签名：运行时由 LSPosed 注入真实的 de.robv.android.xposed.*，
 * 所以这里只声明类型，不实现任何逻辑，并且以 compileOnly 方式依赖——
 * 打进 APK 反而会遮蔽框架的类，导致 hook 不生效。
 *
 * 签名按传统 API（v82 起稳定至今）书写，LSPosed 完全兼容这一套。
 */
val androidCompileSdkVersion = rootProject.extra["androidCompileSdkVersion"] as Int
val androidCompileSdkVersionMinor = rootProject.extra["androidCompileSdkVersionMinor"] as Int
val androidBuildToolsVersion = rootProject.extra["androidBuildToolsVersion"] as String
val androidMinSdkVersion = rootProject.extra["androidMinSdkVersion"] as Int

android {
    namespace = "de.robv.android.xposed.stub"

    compileSdk {
        version = release(androidCompileSdkVersion) {
            minorApiLevel = androidCompileSdkVersionMinor
        }
    }
    buildToolsVersion = androidBuildToolsVersion

    defaultConfig {
        minSdk = androidMinSdkVersion
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
}
