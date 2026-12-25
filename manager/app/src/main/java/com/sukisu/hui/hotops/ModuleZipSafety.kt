package com.sukisu.hui.hotops

import java.io.File
import java.util.Locale
import java.util.zip.ZipFile

/**
 * Read-only safety checks for a module archive.
 *
 * The scan never extracts or executes archive content. It rejects ambiguous paths and resource
 * abuse before the installer creates a snapshot or asks ksud to write anything.
 */
object ModuleZipSafety {

    private const val MAX_ENTRIES = 8_192
    private const val MAX_ENTRY_BYTES = 64L * 1024 * 1024
    private const val MAX_TOTAL_BYTES = 256L * 1024 * 1024
    private const val MAX_COMPRESSION_RATIO = 1_000L

    enum class Severity { Warning, Blocked }

    data class Finding(
        val severity: Severity,
        val code: String,
        val detail: String,
    )

    data class Report(val findings: List<Finding>) {
        val blocked: Boolean get() = findings.any { it.severity == Severity.Blocked }
        val warnings: List<Finding> get() = findings.filter { it.severity == Severity.Warning }
    }

    fun scan(zip: File): Result<Report> = runCatching {
        require(zip.isFile) { "not a file: ${zip.absolutePath}" }

        ZipFile(zip).use { archive ->
            val findings = mutableListOf<Finding>()
            val entries = archive.entries().asSequence().toList()
            if (entries.size > MAX_ENTRIES) {
                findings += blocked("too_many_entries", "archive has ${entries.size} entries; limit is $MAX_ENTRIES")
            }

            val seen = HashSet<String>()
            var totalBytes = 0L
            entries.forEach { entry ->
                val normalized = normalize(entry.name)
                if (normalized == null) {
                    findings += blocked("unsafe_path", "unsafe ZIP path: ${entry.name}")
                } else if (!seen.add(normalized.lowercase(Locale.ROOT))) {
                    findings += blocked("duplicate_path", "duplicate ZIP path: $normalized")
                }

                val size = entry.size
                if (size >= 0L) {
                    totalBytes = (totalBytes + size).coerceAtMost(Long.MAX_VALUE)
                    if (size > MAX_ENTRY_BYTES) {
                        findings += blocked(
                            "entry_too_large",
                            "$normalized is ${size / (1024 * 1024)} MiB; limit is ${MAX_ENTRY_BYTES / (1024 * 1024)} MiB",
                        )
                    }

                    val compressed = entry.compressedSize
                    if (!entry.isDirectory && compressed > 0L && size > 1L * 1024 * 1024 &&
                        size / compressed > MAX_COMPRESSION_RATIO
                    ) {
                        findings += blocked(
                            "compression_ratio",
                            "$normalized has an excessive compression ratio",
                        )
                    }
                }
            }

            if (totalBytes > MAX_TOTAL_BYTES) {
                findings += blocked(
                    "archive_too_large",
                    "archive expands to ${totalBytes / (1024 * 1024)} MiB; limit is ${MAX_TOTAL_BYTES / (1024 * 1024)} MiB",
                )
            }

            entries.asSequence()
                .mapNotNull { normalize(it.name) }
                .filter { it.substringAfterLast('/').lowercase(Locale.ROOT) in SCRIPT_NAMES }
                .distinct()
                .forEach { path ->
                    findings += Finding(
                        Severity.Warning,
                        "script_entry",
                        "module contains an executable hook: $path",
                    )
                }

            Report(findings)
        }
    }

    private fun normalize(raw: String): String? {
        if (raw.isBlank() || raw.contains('\\') || raw.startsWith('/') ||
            Regex("^[A-Za-z]:").containsMatchIn(raw)
        ) return null

        val parts = raw.split('/')
        if (parts.any { it.isEmpty() || it == "." || it == ".." }) return null
        return parts.joinToString("/")
    }

    private fun blocked(code: String, detail: String) = Finding(Severity.Blocked, code, detail)

    private val SCRIPT_NAMES = setOf(
        "action.sh",
        "customize.sh",
        "post-fs-data.sh",
        "service.sh",
        "uninstall.sh",
        "boot-completed.sh",
    )
}
