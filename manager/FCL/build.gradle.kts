import com.android.build.api.variant.FilterConfiguration.FilterType.ABI
import com.android.build.gradle.tasks.MergeSourceSetFolders
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.HexFormat
import java.util.Properties
import java.nio.file.Files
import java.util.jar.Attributes
import java.util.jar.JarOutputStream
import java.util.jar.Manifest
import org.gradle.api.tasks.testing.Test
import org.gradle.api.tasks.ClasspathNormalizer

plugins {
    // 移植自 HCL-Pro：原本是独立 APK（com.android.application）。
    // 合并进 HUI 后必须降级为 library，由 :app 统一产出签名 APK。
    // AGP 9 起内置 Kotlin 支持，不再需要 org.jetbrains.kotlin.android。
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    id("checkstyle")
}

checkstyle {
    // 规则集 config/checkstyle/checkstyle.xml 与 Android Studio 默认格式对齐，仅检查 Java 代码
    toolVersion = "10.12.5"
    configFile = rootProject.file("config/checkstyle/checkstyle.xml")
}

// AGP 不提供 Java 插件的 SourceSetContainer，checkstyle 插件不会自动创建任务，
// 因此手动注册 checkstyle 任务，检查范围为主源码目录的 Java 文件
tasks.register<Checkstyle>("checkstyle") {
    description = "Run checkstyle on the FCL Java sources."
    group = "verification"
    source(layout.projectDirectory.dir("src/main/java"))
    include("**/*.java")
    classpath = files()
    maxErrors = 0
    maxWarnings = 0
}

android {
    buildToolsVersion = rootProject.extra["androidBuildToolsVersion"] as String
    namespace = "com.tungsten.fcl"
    compileSdk = libs.versions.compileSdk.get().toInt()

    var localProperty: Properties? = null
    if (file("${rootDir}/local.properties").exists()) {
        localProperty = Properties()
        file("${rootDir}/local.properties").inputStream().use { localProperty.load(it) }
    }
    val signingProperty = Properties().apply {
        rootProject.file("signing.properties").takeIf { it.isFile }?.inputStream()?.use { load(it) }
    }
    fun signingValue(environment: String, property: String): String? =
        System.getenv(environment)?.takeIf { it.isNotBlank() }
            ?: signingProperty.getProperty(property)?.takeIf { it.isNotBlank() }
    val releaseStoreFile = signingValue("HCL_KEYSTORE_PATH", "storeFile")
    val releaseStorePassword = signingValue("HCL_KEYSTORE_PASSWORD", "storePassword")
    val releaseKeyAlias = signingValue("HCL_KEY_ALIAS", "keyAlias")
    val releaseKeyPassword = signingValue("HCL_KEY_PASSWORD", "keyPassword")
    val curseApiKey = System.getenv("CURSE_API_KEY") ?: localProperty?.getProperty("curse.api.key")
    val oauthApiKey = System.getenv("OAUTH_API_KEY") ?: localProperty?.getProperty("oauth.api.key")
    // 命令行 -Darch 优先；local.properties 仅在命令行未指定时生效
    if (System.getProperty("arch") == null && localProperty != null && localProperty.getProperty(
            "arch",
            "all"
        ) == "arm64"
    )
        System.setProperty("arch", "arm64")

    // 合并进 HUI 主 APK：library 没有 applicationId / versionCode / 签名，
    // 这些全部由 :app 决定，FCL 只提供代码、资源与 Manifest 合并项。
    defaultConfig {
        // 与宿主 :app 的 minSdk 对齐，否则 manifest 合并会因 uses-sdk 冲突直接失败
        minSdk = 24
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // library 变体不会生成 BuildConfig.VERSION_NAME，而 HCL 的界面会读它
        buildConfigField("String", "VERSION_NAME", "\"1.28.4\"")
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
        }
        getByName("debug") {
            isMinifyEnabled = false
        }
        // 原来在 fordebug 变体里注入的 resValue 移到这里：宿主只有 debug/release 两个变体
        configureEach {
            resValue("string", "file_browser_provider", "com.sukisu.hui.hcl.provider")
            resValue("string", "app_version", "1.28.4")
            resValue("string", "curse_api_key", curseApiKey ?: "")
            resValue("string", "oauth_api_key", oauthApiKey ?: "")
        }
    }



    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        // core library desugaring：java.time / java.util.stream / Optional 等脱糖到 minSdk 26 可用
        isCoreLibraryDesugaringEnabled = true
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
            pickFirsts += listOf("**/*.so")
        }
    }

    lint {
        checkReleaseBuilds = false
        abortOnError = false
        checkDependencies = false
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
        resValues = true
    }


    // 合并进 HUI：ABI 拆分交给 :app（splits 是 application 专属），library 不再声明
}

/**
 * 按 -Darch 过滤 JRE 压缩包，生成当前架构需要的资产目录。
 * 非 all 构建只保留 version、universal 和 bin-<arch>.tar.xz（运行时两者都需要，见 RuntimeUtils#installJava）。
 */
abstract class FilterJreAssets : Sync() {
    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty
}

val filterJreAssets = tasks.register<FilterJreAssets>("filterJreAssets") {
    val arch = System.getProperty("arch", "all")
    // Copy/Sync 的 up-to-date 检查不包含 copy spec 的过滤规则，必须显式声明 arch 输入，
    // 否则切换架构时任务不会重跑，产物会残留上一架构的 JRE 包
    inputs.property("arch", arch)
    from(layout.projectDirectory.dir("src/main/jreAssets"))
    into(outputDir)
    if (arch != "all") {
        exclude { it.name.startsWith("bin-") && it.name != "bin-$arch.tar.xz" }
    }
}

/**
 * 为 assets/game 下随启动解包的内置 jar 生成同名 .sha1 校验文件（内容为小写十六进制哈希），
 * 运行时与本地已释放文件比对，一致则跳过重复解包。
 * 产物位于 src/main/assets 源目录内，故不声明输入输出——声明输出会让 lintVitalAnalyze 等隐式消费方
 * 触发 Gradle 依赖校验错误；无输出任务每次构建都执行，内容不变时不落盘。
 */
val updateBuiltinJarSha1 = tasks.register("updateBuiltinJarSha1") {
    val gameAssetsDir = layout.projectDirectory.dir("src/main/assets/game")
    val builtinJars = listOf("MioLibPatcher.jar", "MioLaunchWrapper.jar")
    doLast {
        builtinJars.forEach { name ->
            val sha1File = gameAssetsDir.file("$name.sha1").asFile
            val sha1 = HexFormat.of()
                .formatHex(MessageDigest.getInstance("SHA-1").digest(gameAssetsDir.file(name).asFile.readBytes()))
            if (sha1File.takeIf { it.isFile }?.readText() != sha1) sha1File.writeText(sha1)
        }
    }
}

// 内置 jar 更新后自动续期 .sha1，避免包内校验值过期导致比对恒不一致、每次启动都重复解包
tasks.matching { it.name.matches(Regex("merge.*Assets")) }.configureEach {
    dependsOn(updateBuiltinJarSha1)
}

androidComponents {
    onVariants { variant ->
        // 合并进 HUI 后不再产出独立 APK，输出文件名由 :app 决定。

        // JRE 资产不放在 src/main/assets 里（AGP 的 mergeAssets 不应用 source set 的 exclude 过滤），
        // 而是按架构注册为生成源；arch 变化会让 Sync 任务重新执行，mergeAssets 随之重跑，避免产物残留旧架构文件。
        if (System.getProperty("arch", "all") != "all") {
            variant.sources.assets?.addGeneratedSourceDirectory(filterJreAssets) { it.outputDir }
        } else {
            variant.sources.assets?.addStaticSourceDirectory("src/main/jreAssets")
        }

        // LWJGL natives 打包在 lwjgl-*-natives aar 的 assets/app_runtime/lwjgl/<版本>/natives/<abi> 下，
        // JNA natives 在 assets/app_runtime/jna/<版本>/natives/<abi> 下，
        // 均不走 AGP 的 abiFilters，需在 mergeAssets 后手动按架构删除其他 ABI 的 natives 目录。
        val variantName = variant.name.replaceFirstChar { it.uppercaseChar() }
        afterEvaluate {
            val mergeAssets =
                tasks.named("merge${variantName}Assets", MergeSourceSetFolders::class.java)
            val arch = System.getProperty("arch", "all")
            // 显式声明 arch 输入，arch 变化时任务重跑，避免产物残留上一架构的 natives
            mergeAssets.configure { inputs.property("lwjglArch", arch) }
            mergeAssets.configure {
                doLast {
                    if (arch == "all") return@doLast
                    val abi = when (arch) {
                        "arm" -> "armeabi-v7a"
                        "arm64" -> "arm64-v8a"
                        "x86" -> "x86"
                        "x86_64" -> "x86_64"
                        else -> return@doLast
                    }
                    val assetsDir = outputDir.get().asFile
                    // 版本列表从 libs 下的 lwjgl-*-natives-release.aar 文件名推导，避免新增版本时忘记同步
                    val lwjglVersions = project.file("libs").listFiles { f ->
                        f.name.matches(Regex("lwjgl-\\d+\\.\\d+\\.\\d+-natives-release\\.aar"))
                    }
                        ?.map { Regex("lwjgl-(\\d+\\.\\d+\\.\\d+)-natives-release\\.aar").find(it.name)!!.groupValues[1] }
                        ?: emptyList()
                    lwjglVersions.forEach { version ->
                        val nativesDir = File(assetsDir, "app_runtime/lwjgl/$version/natives")
                        if (nativesDir.isDirectory) {
                            nativesDir.listFiles()?.forEach { dir ->
                                if (dir.isDirectory && dir.name != abi) {
                                    logger.lifecycle("删除非目标架构 natives: $dir")
                                    dir.deleteRecursively()
                                }
                            }
                        }
                    }
                    // JNA natives 在 assets/app_runtime/jna/<版本>/natives/<abi> 下，同样按架构裁剪
                    File(assetsDir, "app_runtime/jna").listFiles()?.forEach { versionDir ->
                        val nativesDir = File(versionDir, "natives")
                        if (nativesDir.isDirectory) {
                            nativesDir.listFiles()?.forEach { dir ->
                                if (dir.isDirectory && dir.name != abi) {
                                    logger.lifecycle("删除非目标架构 natives: $dir")
                                    dir.deleteRecursively()
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

// Room schema 导出（收藏库用，为将来迁移留底）
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(project(":HCLCore"))
    coreLibraryDesugaring(libs.desugar.jdk.libs)
    implementation(fileTree(mapOf("dir" to "libs", "include" to listOf("*.jar", "*.aar"))))
    implementation(project(":ZipFileSystem"))
    implementation(project(":Terracotta"))
    implementation(libs.commons.io)
    implementation(libs.jelf)
    implementation(libs.nanohttpd)
    implementation(libs.commons.compress)
    implementation(libs.xz)
    implementation(libs.lz4)
    implementation(libs.gson)
    implementation(libs.tomlj)
    implementation(libs.constant.pool.scanner)
    implementation(libs.jsoup)
    implementation(libs.chardet)
    implementation(libs.junrar)
    implementation(libs.bytehook)
    implementation(libs.appcompat)
    implementation(libs.androidx.viewpager2)
    implementation(libs.core.splashscreen)
    implementation(libs.material)
    implementation(libs.constraintlayout)
    implementation(libs.core.ktx)
    implementation(libs.lifecycle.runtime.ktx)
    implementation(libs.lifecycle.viewmodel)
    implementation(libs.lifecycle.viewmodel.ktx)
    implementation(libs.recyclerview)
    implementation(libs.coroutines.android)
    implementation(libs.glide)
    implementation(libs.touchcontroller)
    implementation(libs.palette.ktx)
    implementation(project(":gamepad"))
    // 必须进 dex：:hcl 进程在 JVM 起来之前就要用 org.lwjgl.glfw.CallbackBridge。
    // 其中所有 native 方法在 lwjgl-glfw 里都改成了 Java 兜底实现，
    // libpojavexec 加载后由 RegisterNatives 覆盖成真 native，两条路都不会崩。
    implementation(project(":lwjgl-glfw"))
    implementation(libs.datastore)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
}

// GameVersionNumber loads these production tables as /assets/game/... resources from the APK.
// JVM unit tests do not expose Android assets automatically. Extend their existing Java-resource
// Sync task with just the two tables, retaining the APK paths and normal incremental inputs.
tasks.withType<Sync>().matching { it.name.matches(Regex("process.*UnitTestJavaRes")) }.configureEach {
    from(layout.projectDirectory.dir("src/main")) {
        include("assets/game/versions.txt", "assets/game/version-alias.csv")
    }
}

// Windows Java launchers can decode Gradle's UTF-8 @argfile using the local ANSI code page.
// Keep the complete runtime classpath as ASCII file URIs in a manifest, so Chinese project
// directories work without relocating sources or changing JVM/source-file encodings.
tasks.withType<Test>().configureEach {
    val unitTestTask = this
    if (System.getProperty("os.name").startsWith("Windows", ignoreCase = true)) {
        // Resolve once after AGP configures the task, then retain the original collection even
        // after the launch-only bridge replaces Test.classpath. Production changes remain inputs.
        val originalRuntimeClasspath by lazy { unitTestTask.classpath }
        inputs.files(provider { originalRuntimeClasspath })
            .withPropertyName("hclOriginalRuntimeClasspath")
            .withNormalizer(ClasspathNormalizer::class.java)
        doFirst {
            val runtimeEntries = originalRuntimeClasspath.files.toList()
            if (runtimeEntries.any { entry -> entry.absolutePath.any { it.code > 127 } }) {
                val manifest = Manifest().apply {
                    mainAttributes[Attributes.Name.MANIFEST_VERSION] = "1.0"
                    mainAttributes[Attributes.Name.CLASS_PATH] =
                        runtimeEntries.joinToString(" ") { it.toURI().toASCIIString() }
                }
                val bridgeRoot = File(
                    providers.gradleProperty("hclTestTempDir").orNull
                        ?: System.getProperty("java.io.tmpdir")
                )
                require(bridgeRoot.isAbsolute && bridgeRoot.absolutePath.all { it.code <= 127 }) {
                    "Use an absolute ASCII test temp path, e.g. -PhclTestTempDir=C:/hcl-test-tmp"
                }
                require(bridgeRoot.isDirectory || bridgeRoot.mkdirs()) {
                    "Cannot create test temp directory $bridgeRoot; choose -PhclTestTempDir=C:/hcl-test-tmp"
                }
                val bridgeDirectory =
                    Files.createTempDirectory(bridgeRoot.toPath(), "hcl-test-classpath-").toFile()
                val bridgeJar = File(bridgeDirectory, "classpath.jar")
                bridgeDirectory.deleteOnExit()
                bridgeJar.deleteOnExit()
                JarOutputStream(bridgeJar.outputStream(), manifest).use { }
                unitTestTask.classpath = project.files(bridgeJar)
                logger.lifecycle("HCL test classpath bridge: ${runtimeEntries.size} original entries")
            }
        }
    }
}

// 合并进 HUI 后版本号由宿主 :app 管理，这个 HCL 独立发布用的版本表改写任务不再适用。
