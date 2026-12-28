@file:Suppress("UnstableApiUsage")

import com.google.protobuf.gradle.id
import java.net.HttpURLConnection
import java.net.URI
import java.security.KeyStore
import java.security.MessageDigest
import java.util.HexFormat
import org.gradle.api.provider.Provider

plugins {
    alias(libs.plugins.agp.app)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.lsplugin.apksign)
    alias(libs.plugins.protobuf)
    id("kotlin-parcelize")
}

val androidCompileSdkVersion = rootProject.extra["androidCompileSdkVersion"] as Int
val androidCompileSdkVersionMinor = rootProject.extra["androidCompileSdkVersionMinor"] as Int
val androidCompileNdkVersion = rootProject.extra["androidCompileNdkVersion"] as String
val androidBuildToolsVersion = rootProject.extra["androidBuildToolsVersion"] as String
val androidMinSdkVersion = rootProject.extra["androidMinSdkVersion"] as Int
val androidTargetSdkVersion = rootProject.extra["androidTargetSdkVersion"] as Int
val androidSourceCompatibility = rootProject.extra["androidSourceCompatibility"] as JavaVersion
val androidTargetCompatibility = rootProject.extra["androidTargetCompatibility"] as JavaVersion
val managerVersionCode = rootProject.extra["managerVersionCode"] as Int
val managerVersionName = rootProject.extra["managerVersionName"] as String

val isPrBuild = project.findProperty("IS_PR_BUILD")?.toString()?.toBoolean() ?: false
val defaultManagerPackageName = if (isPrBuild) "com.sukisu.hui.pr" else "com.sukisu.hui"
val defaultManagerName = if (isPrBuild) "SukiSU HUI PR" else "SukiSU HUI"
val managerPackageName = project.findProperty("KSU_PACKAGE_NAME")?.toString() ?: defaultManagerPackageName
val managerName = project.findProperty("KSU_NAME")?.toString() ?: defaultManagerName

apksign {
    storeFileProperty = "KEYSTORE_FILE"
    storePasswordProperty = "KEYSTORE_PASSWORD"
    keyAliasProperty = "KEY_ALIAS"
    keyPasswordProperty = "KEY_PASSWORD"
}

protobuf {
    protoc {
        // The Maven protoc artifact is a linux-x86_64 binary. On an arm64 host point
        // -Phui.protocPath at a native protoc (Termux ships one) instead of downloading it.
        val localProtoc = providers.gradleProperty("hui.protocPath").orNull
        if (localProtoc != null) {
            path = localProtoc
        } else {
            artifact = libs.protobuf.protoc.get().toString()
        }
    }
    generateProtoTasks {
        ofNonTest().forEach { task ->
            task.builtins {
                id("java") {
                    option("lite")
                }
                id("kotlin") {
                    option("lite")
                }
            }
        }
    }
}

val baseCFlags = listOf(
    "-Wall", "-Qunused-arguments", "-fvisibility=hidden", "-fvisibility-inlines-hidden",
    "-fno-exceptions", "-fno-stack-protector", "-fomit-frame-pointer",
    "-Wno-builtin-macro-redefined", "-Wno-unused-value", "-D__FILE__=__FILE_NAME__"
)
val baseCppFlags = baseCFlags + "-fno-rtti"

/**
 * On-device builds cannot run the NDK toolchain: the NDK ships linux-x86_64 clang only, and this
 * device is arm64. `-Phui.skipNative=true` drops the CMake build so the JVM half of the app can
 * be compiled and installed for UI work. The three native libraries are then missing at runtime,
 * so this is a development-only switch, never a release one.
 */
val skipNative = providers.gradleProperty("hui.skipNative").orNull?.toBoolean() ?: false
val releaseTaskRequested = gradle.startParameter.taskNames.any { taskName ->
    taskName.substringAfterLast(':').contains("release", ignoreCase = true)
}
if (skipNative && releaseTaskRequested) {
    throw GradleException("Release variants must include native libraries; remove -Phui.skipNative=true")
}
if (releaseTaskRequested) {
    val requiredReleaseSigningProperties = listOf(
        "KEYSTORE_FILE",
        "KEYSTORE_PASSWORD",
        "KEY_ALIAS",
        "KEY_PASSWORD",
    )
    val missingReleaseSigningProperties = requiredReleaseSigningProperties.filterNot { project.hasProperty(it) }
    if (missingReleaseSigningProperties.isNotEmpty()) {
        throw GradleException(
            "Formal Release requires signing properties: ${missingReleaseSigningProperties.joinToString()}. " +
                "Configure the HUI_RELEASE_* GitHub secrets or pass the corresponding ORG_GRADLE_PROJECT_* values.",
        )
    }
    val releaseKeystore = project.property("KEYSTORE_FILE").toString()
    if (!file(releaseKeystore).isFile) {
        throw GradleException("Formal Release keystore does not exist: $releaseKeystore")
    }
}

val verifyReleaseKernelPairing = tasks.register("verifyReleaseKernelPairing") {
    doLast {
        val storeFile = file(project.property("KEYSTORE_FILE").toString())
        val storePassword = project.property("KEYSTORE_PASSWORD").toString().toCharArray()
        val keystore = try {
            KeyStore.getInstance(storeFile, storePassword)
        } finally {
            storePassword.fill('\u0000')
        }
        val alias = project.property("KEY_ALIAS").toString()
        val cert = keystore.getCertificate(alias)
            ?: throw GradleException("Release signing alias has no certificate")
        val certHash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(cert.encoded))
        val kmiNames = setOf(
            "android12-5.10", "android13-5.10", "android13-5.15", "android14-5.15",
            "android14-6.1", "android15-6.6", "android16-6.12", "android17-6.18",
        )
        val expected = kmiNames.map { "${it}_arm64_kernelsu.ko" }.toSet()
        val modules = file("src/main/assets/kernel").listFiles { candidate ->
            candidate.isFile && candidate.extension == "ko"
        }.orEmpty()
        if (modules.map { it.name }.toSet() != expected) {
            throw GradleException("Release requires all eight freshly built arm64 HUI kernel modules")
        }
        for (module in modules) {
            val contents = module.readBytes().toString(Charsets.ISO_8859_1)
            if (!contents.startsWith("\u007fELF") ||
                !contents.contains("$managerPackageName\u0000") ||
                !contents.contains("$certHash\u0000")
            ) {
                throw GradleException("${module.name} does not target the Release package and signer; rebuild it")
            }
        }
        val helper = file("src/main/jniLibs/arm64-v8a/libksud.so")
        if (!helper.isFile || helper.length() == 0L) {
            throw GradleException("Release requires the matching HUI userspace helper at ${helper.relativeTo(projectDir)}")
        }
    }
}

tasks.matching { it.name == "preReleaseBuild" }.configureEach {
    dependsOn(verifyReleaseKernelPairing)
}

/**
 * KPM tools come from GitHub and a self-hosted mirror. Both are unreachable from some networks,
 * and both are needed only by KPM/kernel-patch flows, not by the UI. Default stays strict so a
 * release can never ship without them; `-Phui.allowMissingKpmTools=true` lets a debug build
 * proceed and prints exactly which features are degraded.
 */
val allowMissingKpmTools =
    providers.gradleProperty("hui.allowMissingKpmTools").orNull?.toBoolean() ?: false

android {
    namespace = "com.sukisu.hui"

    /**
     * 固定 debug 签名。
     *
     * 默认 AGP 会用 ~/.gradle/debug.keystore，那台机器一个、CI 一个，
     * 每次构建签名都不同。而 KSU 的 .allowlist 是按**证书**授权的：
     * 换一次签名就要重新 `ksud manager add`，否则 app 拿不到 root，
     * 所有 ksud 调用都会失败。
     *
     * 这里把 app/keystore/hui-debug.jks 提交进仓库，本地和 CI 都用它，
     * 签名稳定后装多少次都不用重新授权。
     *
     * 这把 key 只给 debug 用，口令和密钥都在仓库里公开，**绝不能用于 release**。
     * release 构建不绑定任何 signingConfig，仍然由发布流程单独签名。
     */
    signingConfigs {
        create("huiDebug") {
            storeFile = file("keystore/hui-debug.jks")
            storePassword = "hui-debug-build"
            keyAlias = "hui-debug"
            keyPassword = "hui-debug-build"
            enableV1Signing = true
            enableV2Signing = true
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("huiDebug")
            if (!skipNative) {
                externalNativeBuild {
                    cmake {
                        arguments += listOf("-DCMAKE_CXX_FLAGS_DEBUG=-Og", "-DCMAKE_C_FLAGS_DEBUG=-Og")
                    }
                }
            }
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            vcsInfo.include = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (!skipNative) {
            externalNativeBuild {
                cmake {
                    arguments += "-DDEBUG_SYMBOLS_PATH=${layout.buildDirectory.get().asFile.absolutePath}/symbols"
                    arguments += "-DCMAKE_BUILD_TYPE=Release"

                    val releaseFlags = listOf(
                        "-flto", "-ffunction-sections", "-fdata-sections", "-Wl,--gc-sections",
                        "-fno-unwind-tables", "-fno-asynchronous-unwind-tables", "-Wl,--exclude-libs,ALL"
                    )
                    val configFlags = listOf("-Oz", "-DNDEBUG").joinToString(" ")

                    cppFlags += releaseFlags
                    cFlags += releaseFlags

                    arguments += listOf(
                        "-DCMAKE_CXX_FLAGS_RELEASE=$configFlags",
                        "-DCMAKE_C_FLAGS_RELEASE=$configFlags",
                        "-DCMAKE_SHARED_LINKER_FLAGS=-Wl,--gc-sections -Wl,--exclude-libs,ALL -Wl,--icf=all -s -Wl,--hash-style=sysv -Wl,-z,norelro"
                    )
                }
            }
            }
        }
    }

    buildFeatures {
        aidl = true
        buildConfig = true
        resValues = true
        compose = true
        prefab = true
    }

    // 依赖库（bytehook / datastore / shadowhook）自带 armeabi-v7a、x86、x86_64 的 .so，
    // 会绕过 defaultConfig.ndk.abiFilters 一路打进 APK。本项目只支持 arm64-v8a，
    // 其余架构的产物既占体积又没有对应的 JNI，在那些设备上也起不来，直接裁掉。
    packaging {
        jniLibs {
            excludes += listOf(
                "lib/armeabi-v7a/**",
                "lib/x86/**",
                "lib/x86_64/**",
                "lib/riscv64/**",
            )
        }
    }

    packaging {
        dex {
            useLegacyPackaging = true
        }
        jniLibs {
            useLegacyPackaging = true
            keepDebugSymbols += "**/libksud.so"
            excludes += "lib/*/libandroidx.graphics.path.so"
        }
    }

    if (!skipNative) {
        externalNativeBuild {
            cmake {
                path = file("src/main/cpp/CMakeLists.txt")
            }
        }
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    androidResources {
        generateLocaleConfig = true
    }
    compileSdk {
        version =
            release(androidCompileSdkVersion) {
                minorApiLevel = androidCompileSdkVersionMinor
            }
    }
    buildToolsVersion = androidBuildToolsVersion
    // Declaring an NDK that is not installed makes AGP fail during configuration, so only
    // require it when the native half is actually being built.
    if (!skipNative) {
        ndkVersion = androidCompileNdkVersion
    }

    defaultConfig {
        minSdk = androidMinSdkVersion
        targetSdk = androidTargetSdkVersion
        versionCode = managerVersionCode
        versionName = managerVersionName
        applicationId = managerPackageName

        buildConfigField("boolean", "IS_PR_BUILD", isPrBuild.toString())
        // Same reasoning as the version helpers in the root script: no git must not break the build.
        val commit = runCatching {
            providers.exec { commandLine("git", "rev-parse", "HEAD") }.standardOutput.asText.get().trim()
        }.getOrDefault("")
        buildConfigField("String", "MANAGER_COMMIT", "\"${commit.ifEmpty { "unknown" }}\"")
        resValue("string", "app_name", managerName)

        if (!skipNative) {
            externalNativeBuild {
                cmake {
                    arguments += "-DANDROID_STL=none"
                    cFlags += baseCFlags + "-std=c2x"
                    cppFlags += baseCppFlags + "-std=c++2b"
                }
            }
        }

        // 只出 arm64-v8a：管理器自己的 JNI 是 arm64 编的，内置的启动器原生库
        // 也只有 arm64；再塞 armeabi-v7a / x86 / x86_64 只会让 APK 凭空多几 MB，
        // 而那些架构上应用本来就起不来。
        //
        // 这一条必须无条件生效。以前它写在 if (!skipNative) 里，结果
        // `-Phui.skipNative=true` 的本地构建和 CI 的全量构建走的是两套打包规则：
        // 跳过 native 的那次没有任何 ABI 过滤，反而把 jniLibs 全打进去了；
        // 全量构建那次设了 abiFilters，却只剩 CMake 自己的产物。
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = false
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = androidSourceCompatibility
        targetCompatibility = androidTargetCompatibility
    }
}

androidComponents {
    onVariants(selector().withBuildType("release")) {
        it.packaging.resources.excludes.addAll(listOf(
            "META-INF/**",
            "kotlin/**",
            "**.bin",
            // Strip protobuf source files bundled by the protobuf runtime jar
            "google/**",
            "src/**",
        ))
    }
}

base {
    archivesName.set(
        "${managerName.replace(" ", "_")}_${managerVersionName}_${managerVersionCode}"
    )
}

dependencies {
    // HCL-Pro 启动器：-PhclApp=true 时才把 FCL 框架并进同一个 APK
    if (providers.gradleProperty("hclApp").orNull?.toBoolean() == true) {
        implementation(project(":FCL"))
    }
    // java.time and java.nio.file are used throughout the manager but only exist
    // from Android 8.0; desugaring keeps them available on Android 7.
    coreLibraryDesugaring(libs.desugar.jdk.libs.nio)

    // Xposed API 只用于编译：运行时由 LSPosed 注入真实实现，
    // 打进 APK 会遮蔽框架类，导致 hook 失效。
    compileOnly(project(":xposed-stub"))
    implementation(libs.androidx.exifinterface)

    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.splashscreen)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.documentfile)

    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigationevent.compose)

    implementation(libs.com.github.topjohnwu.libsu.core)
    implementation(libs.com.github.topjohnwu.libsu.service)
    implementation(libs.com.github.topjohnwu.libsu.io)

    implementation(libs.dev.rikka.rikkax.parcelablelist)

    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)

    implementation(libs.commonmark)
    implementation(libs.commonmark.ext.gfm.tables)
    implementation(libs.commonmark.ext.gfm.strikethrough)
    implementation(libs.commonmark.ext.autolink)
    implementation(libs.commonmark.ext.task.list.items)

    implementation(libs.androidx.webkit)

    implementation(libs.lsposed.cxx)

    implementation(libs.hiddenapibypass)

    // Shizuku: optional root source when no kernel side is available.
    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)

    implementation(project(":core:designsystem"))
    implementation(project(":agent"))

    implementation(libs.miuix.ui)
    implementation(libs.miuix.icons)
    implementation(libs.miuix.nav)
    implementation(libs.miuix.preference)
    implementation(libs.miuix.blur)

    implementation(libs.reorderable)

    implementation(platform(libs.okhttp.bom))
    implementation(libs.okhttp)

    implementation(libs.material.kolor)

    implementation(libs.appiconloader)

    implementation(libs.commons.compress)
    implementation(libs.xz)
    implementation(libs.protobuf.kotlin.lite)
    implementation(libs.coil.compose)

    testImplementation(libs.junit)
}

kotlin {
    compilerOptions {
        freeCompilerArgs.addAll(
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api",
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3ExpressiveApi",
        )
    }
}

// Resolved lazily at execution time; using AGP's providers also honours local.properties.
val androidSdkDirectory = androidComponents.sdkComponents.sdkDirectory
// ndkDirectory is an eager provider: touching it when no ndkVersion is declared fails the whole
// build with "NDK is not installed". It is only read from inside the task action, so wrap it in a
// provider that tolerates the missing NDK — the task already skips stripping when there is none.
val androidNdkDirectory: Provider<Directory> = providers.provider {
    runCatching { androidComponents.sdkComponents.ndkDirectory.get() }.getOrNull()
}
val kpmToolsDir = layout.buildDirectory.dir("generated/kpmTools")
val downloadKpmTools = tasks.register("downloadKpmTools") {
    description = "Download the latest KPM tools to bundle in the APK"
    outputs.dir(kpmToolsDir)
    // Keep the downloaded tools in the build directory. Once both files are
    // present, subsequent builds use the local copies without contacting GitHub.
    outputs.upToDateWhen {
        val root = kpmToolsDir.get().asFile
        root.resolve("jniLibs/arm64-v8a/libkptools.so").isFile &&
            root.resolve("assets/kpm/kpimg").isFile
    }
    doLast {
        val root = kpmToolsDir.get().asFile
        val kptoolsOutput = root.resolve("jniLibs/arm64-v8a/libkptools.so")
        val kpimgOutput = root.resolve("assets/kpm/kpimg")

        // A pre-seeded copy wins: CI bakes the two files and copies them in after
        // `gradle clean`, because none of the sources below is reachable from every
        // builder. upToDateWhen only helps within a warm build directory, so check
        // the files here as well.
        if (kptoolsOutput.isFile && kpimgOutput.isFile &&
            kptoolsOutput.length() > 1024 && kpimgOutput.length() > 1024
        ) {
            logger.lifecycle("Using existing KPM tools in $root")
            return@doLast
        }

        // First entry wins: KPM_TOOLS_BASE_URL lets CI point at its own mirror, the
        // second is the release assets of the KernelPatch mirror, and the last is
        // upstream (raw.githubusercontent.com has no idea about repository
        // renames, so the old ShirkNeko path would 404 there).
        val baseUrls = buildList {
            System.getenv("KPM_TOOLS_BASE_URL")?.takeIf { it.isNotBlank() }?.let(::add)
            // Bump the version here when the bundled KPM tools are updated.
            add("https://git.zako.shirkneko.top:20004/shirkneko/SukiSU_KernelPatch_patch/releases/download/0.14.0")
            add("https://raw.githubusercontent.com/SukiSU-Nova/SukiSU_patch/main/kpm")
        }.distinct()

        fun download(name: String, baseUrl: String): File {
            val target = temporaryDir.resolve(name)
            target.delete()
            val url = "$baseUrl/$name"
            try {
                val connection = URI(url).toURL().openConnection() as HttpURLConnection
                try {
                    connection.connectTimeout = 10_000
                    connection.readTimeout = 20_000
                    connection.useCaches = false
                    connection.setRequestProperty("User-Agent", "SukiSU-Manager-build")
                    check(connection.responseCode == HttpURLConnection.HTTP_OK) {
                        "HTTP ${connection.responseCode}"
                    }
                    val expectedSize = connection.contentLengthLong
                    connection.inputStream.use { input ->
                        target.outputStream().use { input.copyTo(it) }
                    }
                    check(target.length() >= 1024 && (expectedSize < 0 || target.length() == expectedSize)) {
                        "incomplete download (${target.length()} of $expectedSize bytes)"
                    }
                } finally {
                    connection.disconnect()
                }
            } catch (networkError: Exception) {
                logger.warn("Java HTTPS download failed for $url (${networkError.message}); retrying with curl")
                val process = ProcessBuilder(
                    "curl", "--fail", "--location", "--retry", "3", "--silent", "--show-error",
                    "--output", target.absolutePath, url,
                ).redirectErrorStream(true).start()
                val output = process.inputStream.bufferedReader().use { it.readText() }
                check(process.waitFor() == 0 && target.length() >= 1024) {
                    "curl failed for $url: ${output.trim()}"
                }
            }
            return target
        }

        // Try each mirror in order; only the first one that yields both files wins.
        val sources = LinkedHashMap<String, File>()
        var lastError: Exception? = null
        for (baseUrl in baseUrls) {
            try {
                val kptools = download("kptools-android", baseUrl)
                val kpimg = download("kpimg", baseUrl)
                sources["kptools-android"] = kptools
                sources["kpimg"] = kpimg
                logger.lifecycle("Using KPM tools from $baseUrl")
                break
            } catch (e: Exception) {
                lastError = e
                logger.warn("KPM tools not available from $baseUrl: ${e.message}")
            }
        }
        check(sources.size == 2 || allowMissingKpmTools) {
            "Cannot download the KPM tools from any mirror: ${lastError?.message}"
        }
        if (sources.size != 2) {
            logger.warn(
                """
                ============================================================
                KPM tools could not be downloaded from any mirror.
                Proceeding because -Phui.allowMissingKpmTools=true.
                DEGRADED IN THIS BUILD:
                  - KPM module install / kernel patching that needs kptools
                  - boot image patching with the KPM payload
                Everything else (UI, module manager, superuser, SUSFS) is unaffected.
                Never ship this artifact; CI builds the full APK.
                ============================================================
                """.trimIndent()
            )
            // The two directories are registered as asset/jniLibs sources unconditionally, so
            // they must exist even when empty.
            root.resolve("assets/kpm").mkdirs()
            root.resolve("jniLibs/arm64-v8a").mkdirs()
            return@doLast
        }

        // Publish only after both downloads have passed validation.
        sources.forEach { (name, source) ->
            val relativePath =
                if (name == "kptools-android") "jniLibs/arm64-v8a/libkptools.so" else "assets/kpm/kpimg"
            val output = root.resolve(relativePath)
            check(output.parentFile.isDirectory || output.parentFile.mkdirs()) { "Cannot create $output" }
            source.copyTo(output, overwrite = true)
            if (name == "kptools-android") {
                // ELF magic plus e_machine: catching a wrong-architecture asset here is
                // much cheaper than finding out on a device.
                val header = output.inputStream().use { it.readNBytes(20) }
                check(
                    header.size >= 20 &&
                        header[0] == 0x7f.toByte() && header[1] == 'E'.code.toByte() &&
                        header[2] == 'L'.code.toByte() && header[3] == 'F'.code.toByte(),
                ) { "Downloaded kptools-android is not an ELF file" }
                val machine = (header[18].toInt() and 0xff) or ((header[19].toInt() and 0xff) shl 8)
                check(machine == 0xb7) {
                    "Downloaded kptools-android is not AArch64 (e_machine=0x${machine.toString(16)})"
                }

                val isWindows = System.getProperty("os.name").lowercase().contains("windows")
                val stripName = if (isWindows) "llvm-strip.exe" else "llvm-strip"
                // Prefer AGP's NDK location, then the SDK/NDK environment variables. Never build a
                // File from an empty string: an unset SDK simply means stripping is skipped.
                val ndkCandidates = buildList {
                    androidNdkDirectory.orNull?.asFile?.let(::add)
                    val sdkDir = androidSdkDirectory.orNull?.asFile
                        ?: System.getenv("ANDROID_HOME")?.takeIf { it.isNotBlank() }?.let { file(it) }
                        ?: System.getenv("ANDROID_SDK_ROOT")?.takeIf { it.isNotBlank() }?.let { file(it) }
                    if (sdkDir != null) {
                        add(sdkDir.resolve("ndk/$androidCompileNdkVersion"))
                        sdkDir.resolve("ndk").listFiles()?.filter { it.isDirectory }
                            ?.sortedByDescending { it.name }?.forEach(::add)
                        add(sdkDir.resolve("ndk-bundle"))
                    }
                    System.getenv("ANDROID_NDK_HOME")?.takeIf { it.isNotBlank() }?.let { file(it) }?.let(::add)
                }
                val stripExe = ndkCandidates.asSequence()
                    .filter { it.isDirectory }
                    .flatMap { ndk ->
                        val prebuilt = ndk.resolve("toolchains/llvm/prebuilt")
                        (prebuilt.listFiles() ?: emptyArray()).asSequence()
                            .filter { it.isDirectory }
                            .mapNotNull { it.resolve("bin/$stripName").takeIf { bin -> bin.isFile } }
                    }
                    .firstOrNull()
                // A pre-seeded copy is already stripped, and stripping twice is harmless
                // anyway, so this runs for both paths.
                val cmd = if (stripExe != null) {
                    listOf(stripExe.absolutePath, "--strip-all", output.absolutePath)
                } else {
                    listOf(stripName, "--strip-all", output.absolutePath)
                }
                runCatching {
                    val proc = ProcessBuilder(cmd).redirectErrorStream(true).start()
                    val procOutput = proc.inputStream.bufferedReader().use { it.readText() }
                    if (proc.waitFor() == 0) {
                        logger.lifecycle("Stripped $name: ${output.length()} bytes")
                    } else {
                        logger.warn("Strip failed on $name: $procOutput")
                    }
                }.onFailure {
                    logger.warn("Could not execute strip on $name", it)
                }
            }
        }
    }
}
android.sourceSets.getByName("main").apply {
    // The generated directories are populated by downloadKpmTools before preBuild.
    // Register them directly to avoid the deprecated srcDir(Any) overload.
    assets.directories.add(kpmToolsDir.get().dir("assets").asFile.toString())
    // Native libraries are extracted to an executable location by Android.
    jniLibs.directories.add(kpmToolsDir.get().dir("jniLibs").asFile.toString())
}
tasks.named("preBuild").configure { dependsOn(downloadKpmTools) }
