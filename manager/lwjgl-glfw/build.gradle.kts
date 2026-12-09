plugins {
    `java-library`
}

/**
 * HCL-Pro（FCL）的 GLFW 桥接层：GLFW.java / CallbackBridge.java / GLFWNative* 等 35 个源文件。
 *
 * 上游把这段代码放在 :LWJGL:lwjgl-3.3.3 里，并用 Java 8 toolchain + jar 合并任务产出运行时资产。
 * 合并任务需要 JDK 8 和 30 MB 的 LWJGL jar，本机没有 JDK 8，且 HUI 侧只需要这些类能编译并通过
 * 编译期检查：真正的 LWJGL 运行时由 FCL 启动时从 assets/app_runtime/lwjgl/<版本> 安装。
 * 因此这里单独成一个纯 Java 模块，只在本机编译期引用官方 jar。
 */
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

// CallbackBridge 的 native 方法要挂 dalvik.annotation.optimization.CriticalNative，
// 那是 Android 的隐藏注解，纯 java 模块得自己把 android.jar 拉进编译期 classpath。
val androidJar = (System.getenv("ANDROID_HOME") ?: "/data/local/tmp/android-sdk") + "/platforms/android-37/android.jar"

dependencies {
    compileOnly(files(androidJar))
    compileOnly(fileTree(mapOf("dir" to "libs", "include" to listOf("*.jar"))))
    // org.lwjgl.util.mapped 的字节码重写在编译期需要 ASM（上游放在 LWJGL/compileOnly）
    compileOnly(fileTree(mapOf("dir" to "compileOnly", "include" to listOf("*.jar"))))
}
