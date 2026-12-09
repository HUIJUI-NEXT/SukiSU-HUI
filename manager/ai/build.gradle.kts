@file:Suppress("UnstableApiUsage")

import java.util.Base64
import java.util.Properties

plugins {
    alias(libs.plugins.agp.library)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
}

val androidCompileSdkVersion = rootProject.extra["androidCompileSdkVersion"] as Int
val androidCompileSdkVersionMinor = rootProject.extra["androidCompileSdkVersionMinor"] as Int
val androidBuildToolsVersion = rootProject.extra["androidBuildToolsVersion"] as String
val androidMinSdkVersion = rootProject.extra["androidMinSdkVersion"] as Int
val androidSourceCompatibility = rootProject.extra["androidSourceCompatibility"] as JavaVersion
val androidTargetCompatibility = rootProject.extra["androidTargetCompatibility"] as JavaVersion

/**
 * The assistant endpoint, key and model are build inputs, not source constants.
 *
 * Read order: -Pai.endpoint / -Pai.key / -Pai.model, then ai.properties at the
 * manager root (git-ignored). Both default to empty: the published source ships no
 * endpoint, no key and no model, because a key in a public repository is drained by
 * everyone who reads it. Values land in BuildConfig only for a build that injects
 * its own, and anything saved in the assistant settings wins at runtime.
 */
val aiProperties = Properties().apply {
    val file = rootProject.file("ai.properties")
    if (file.isFile) file.inputStream().use { load(it) }
}
fun aiValue(property: String, fileKey: String): String =
    (project.findProperty(property)?.toString() ?: aiProperties.getProperty(fileKey) ?: "").trim()

val aiEndpoint = aiValue("ai.endpoint", "ai_endpoint")
val aiApiKey = aiValue("ai.key", "ai_key")
val aiModel = aiValue("ai.model", "ai_model")

/**
 * The key must not sit in the APK as a readable literal.
 *
 * BuildConfig is a plain string table, so an injected key would otherwise show up
 * in `strings classes.dex`. It is therefore XOR-obfuscated against a fixed salt and
 * Base64-encoded at build time, and decoded in memory at runtime. This is not
 * cryptography against a determined reverse engineer — the salt ships with the app —
 * but it keeps the key out of grep, out of copy-paste dumps and out of casual
 * scraping. The published source still contains no key.
 */
fun obfuscateKey(value: String): String {
    if (value.isEmpty()) return ""
    val salt = "hui.ai.v1".toByteArray(Charsets.UTF_8)
    val bytes = value.toByteArray(Charsets.UTF_8)
    val mixed = ByteArray(bytes.size) { index ->
        (bytes[index].toInt() xor salt[index % salt.size].toInt()).toByte()
    }
    return Base64.getEncoder().encodeToString(mixed)
}

val aiKeyObfuscated = obfuscateKey(aiApiKey)

android {
    namespace = "com.sukisu.hui.ai"

    compileSdk {
        version =
            release(androidCompileSdkVersion) {
                minorApiLevel = androidCompileSdkVersionMinor
            }
    }
    buildToolsVersion = androidBuildToolsVersion

    defaultConfig {
        minSdk = androidMinSdkVersion
        consumerProguardFiles("consumer-rules.pro")
        buildConfigField("String", "AI_ENDPOINT", "\"$aiEndpoint\"")
        buildConfigField("String", "AI_API_KEY_OBFUSCATED", "\"$aiKeyObfuscated\"")
        buildConfigField("String", "AI_MODEL", "\"$aiModel\"")
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = androidSourceCompatibility
        targetCompatibility = androidTargetCompatibility
    }

    lint {
        disable.add("UnusedMaterial3ScaffoldPaddingParameter")
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
    }
}

dependencies {
    implementation(project(":ai-api"))
    implementation(project(":core:designsystem"))
    // The offline cache only has this core-ktx line; pinning it keeps the
    // transitive 1.2.0 requirement from lifecycle from breaking the build.
    implementation("androidx.core:core-ktx:1.18.0")
    // 文件选择需要 ActivityResult API。activity-compose 会带一个 1.0.0 的
    // navigationevent-compose，而本机缓存只有 1.1.2，显式声明让 Gradle 选高版本，
    // 否则离线构建会因为 1.0.0 缺失而失败。
    implementation(libs.androidx.activity.compose)
    implementation("androidx.navigationevent:navigationevent-compose:1.1.2")
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    implementation(platform(libs.okhttp.bom))
    implementation(libs.okhttp)
}
