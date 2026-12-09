package com.sukisu.hui.hotops

import java.io.File
import java.util.zip.ZipFile

/**
 * Decides what a module zip actually touches, so the install flow can say "this takes effect
 * now" or "this needs a framework restart" instead of the usual blanket "please reboot".
 *
 * The heuristic reads the archive only; nothing is extracted or executed here.
 */
object ModuleLevelDetector {

    data class Analysis(
        val id: String,
        val name: String,
        val version: String,
        val level: ChangeKind,
        /** Concrete reasons, shown in the install sheet. */
        val reasons: List<String>,
        val entryCount: Int,
        val uncompressedBytes: Long,
    ) {
        val rebootLevel: RebootLevel get() = RebootPolicy.minimalLevel(level)
    }

    private val INIT_HOOKS = setOf(
        "post-fs-data.sh",
        "post-fs-data.d",
        "service.sh",
        "service.d",
        "boot-completed.sh",
        "uninstall.sh",
        "preinit.sh",
    )

    fun analyze(zip: File): Result<Analysis> = runCatching {
        require(zip.isFile) { "not a file: ${zip.absolutePath}" }

        ZipFile(zip).use { archive ->
            val entries = archive.entries().toList()
            require(entries.isNotEmpty()) { "archive is empty" }

            val names = entries.map { it.name }
            require(names.any { it == "module.prop" || it.endsWith("/module.prop") }) {
                "module.prop not found; this is not a KernelSU module"
            }

            val prefix = names.firstOrNull { it.endsWith("module.prop") }
                ?.removeSuffix("module.prop")
                .orEmpty()

            val props = archive.getInputStream(archive.getEntry("${prefix}module.prop"))
                .bufferedReader()
                .readText()

            val id = props.lineSequence().firstOrNull { it.startsWith("id=") }?.substringAfter('=')?.trim()
                .orEmpty()
            val name = props.lineSequence().firstOrNull { it.startsWith("name=") }?.substringAfter('=')?.trim()
                .orEmpty()
            val version = props.lineSequence().firstOrNull { it.startsWith("version=") }?.substringAfter('=')?.trim()
                .orEmpty()

            require(id.isNotBlank()) { "module.prop has no id" }

            val rel = names.map { it.removePrefix(prefix) }
            val reasons = mutableListOf<String>()
            var kind = ChangeKind.UserspaceOnly

            // Escalate by the restart level the kind actually requires, not by enum ordinal:
            // FrameworkClass sits after InitStage in the enum but needs only L3, so ordinal
            // comparison would downgrade a module that also ships post-fs-data hooks.
            fun escalate(next: ChangeKind) {
                if (RebootPolicy.minimalLevel(next).rank > RebootPolicy.minimalLevel(kind).rank) {
                    kind = next
                }
            }

            if (rel.any { it == ".replace" || it.contains("/.replace") }) {
                escalate(ChangeKind.InitStage)
                reasons += ".replace marker: the whole partition is replaced at post-fs-data"
            }
            if (rel.any { it in INIT_HOOKS }) {
                escalate(ChangeKind.InitStage)
                reasons += "ships init-stage hooks (post-fs-data / service / boot-completed)"
            }
            if (rel.any { it.startsWith("zygisk/") || it.startsWith("system/framework/") }) {
                escalate(ChangeKind.FrameworkClass)
                reasons += "injects into zygote or replaces framework classes"
            }
            if (rel.any { it.endsWith(".ko") }) {
                escalate(ChangeKind.KernelModule)
                reasons += "loads a kernel module (.ko)"
            }
            if (rel.any { it.startsWith("system/") }) {
                escalate(ChangeKind.SystemFiles)
                reasons += "replaces files under system/"
            }
            if (reasons.isEmpty()) {
                reasons += "only ships userspace assets; nothing is mounted into the system tree"
            }

            Analysis(
                id = id,
                name = name.ifBlank { id },
                version = version,
                level = kind,
                reasons = reasons,
                entryCount = entries.size,
                uncompressedBytes = entries.sumOf { it.size.coerceAtLeast(0) },
            )
        }
    }
}
