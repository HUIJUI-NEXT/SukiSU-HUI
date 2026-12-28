@file:Suppress("UnstableApiUsage")

enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

pluginManagement {
    repositories {
        gradlePluginPortal()
        google()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io")
    }
}

rootProject.name = "SukiSU-HUI"
include(":app")
include(":core:designsystem")
include(":xposed-stub")
include(":agent")

// HCL-Pro (MC launcher framework) is opt-in: -Phcl=true pulls the three support
// modules in. They are plain libraries, so the host APK keeps building unchanged
// while :hcl is still being ported off com.android.application.
val hclEnabled = providers.gradleProperty("hcl").orNull?.toBoolean() ?: false
if (hclEnabled) {
    include(":ZipFileSystem")
    include(":HCLCore")
    include(":Terracotta")
    include(":gamepad")
    include(":lwjgl-glfw")
    // :FCL still uses com.android.application and needs its own SDK/NDK review,
    // so it stays behind a second flag until the port lands.
    val hclAppEnabled = providers.gradleProperty("hclApp").orNull?.toBoolean() ?: false
    if (hclAppEnabled && file("FCL/build.gradle.kts").isFile) {
        include(":FCL")
    }
}
