plugins {
    `java-library`
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(17)
}

val verifyEngine by tasks.registering(JavaExec::class) {
    group = "verification"
    description = "Run the platform-independent HCL Pro engine regression suite."
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.huijui.hcl.core.EngineRegressionTest")
}

val verifyNativeRuntime by tasks.registering(JavaExec::class) {
    group = "verification"
    description = "Verify runtime file, argument and concurrent bridge lifecycle contracts."
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.huijui.hcl.core.NativeRuntimeRegressionTest")
}

tasks.check { dependsOn(verifyEngine, verifyNativeRuntime) }

val verifyRendering by tasks.registering(JavaExec::class) {
    group = "verification"
    description = "Verify native Vulkan, Zink translation and compatibility routing contracts."
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.huijui.hcl.core.RenderBackendPolicyRegressionTest")
}
val verifyLegacyImport by tasks.registering(JavaExec::class) {
    group = "verification"
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.huijui.hcl.core.LegacyImportRegressionTest")
}
tasks.check { dependsOn(verifyRendering, verifyLegacyImport) }

val verifyPerformance by tasks.registering(JavaExec::class) {
    group = "verification"
    description = "Verify reversible game workload targets and original options preservation."
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.huijui.hcl.core.PerformanceOptionsRegressionTest")
}
tasks.check { dependsOn(verifyPerformance) }

val verifyOptionsStore by tasks.registering(JavaExec::class) {
    group = "verification"
    description = "Verify merged game options updates, concurrent writers and failed commits."
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.huijui.hcl.core.options.OptionsStoreRegressionTest")
}

val verifyDownloads by tasks.registering(JavaExec::class) {
    group = "verification"
    description = "Verify redirect checksums and complete download publication."
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.huijui.hcl.core.DownloadIntegrityRegressionTest")
}

tasks.check { dependsOn(verifyOptionsStore, verifyDownloads) }

val verifyFrameStatistics by tasks.registering(JavaExec::class) {
    group = "verification"
    description = "Verify bounded frame snapshots, percentiles and slowest-one-percent statistics."
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.huijui.hcl.core.FrameTimeStatisticsRegressionTest")
}

tasks.check { dependsOn(verifyFrameStatistics) }
