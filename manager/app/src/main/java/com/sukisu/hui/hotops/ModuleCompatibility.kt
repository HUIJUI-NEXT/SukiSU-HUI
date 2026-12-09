package com.sukisu.hui.hotops

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/**
 * What a module archive says about itself, independent of anything on the device.
 *
 * [requires] and [conflicts] are plain module ids, already split and de-duplicated, so the UI can
 * render them without re-parsing the property text.
 *
 * [versionCode] is parsed because `module.prop` carries it and callers will want it, but it sits
 * last with a default so the seven-field shape above stays constructible positionally.
 */
data class ModuleMeta(
    val id: String,
    val name: String,
    val version: String,
    val author: String,
    val description: String,
    val requires: List<String>,
    val conflicts: List<String>,
    val versionCode: Long = 0L,
)

/**
 * A module that is on disk right now.
 *
 * [enabled] is the absence of the `disable` marker; [pendingRemoval] is the presence of the
 * `remove` marker, which means the module is still mounted and still answers to its id until the
 * next boot.
 */
data class InstalledModule(
    val meta: ModuleMeta,
    val enabled: Boolean,
    val pendingRemoval: Boolean,
)

/**
 * The verdict of [ModuleCompat.check].
 *
 * The split is deliberate: only a declared conflict stops an install ([blocked]). A missing
 * requirement or an upgrade that other modules depend on is reported ([hasWarnings]) and the
 * install proceeds, because the user can install the dependency afterwards and undoing a
 * successful install is more expensive than a warning.
 */
data class CompatibilityReport(
    val replacesInstalled: Boolean,
    val missingRequirements: List<String>,
    val hardConflicts: List<String>,
    val softConflicts: List<String>,
) {
    val blocked: Boolean get() = hardConflicts.isNotEmpty()
    val hasWarnings: Boolean get() = missingRequirements.isNotEmpty() || softConflicts.isNotEmpty()
}

/**
 * Dependency and conflict pre-check for a module archive.
 *
 * Everything here is read-only: the archive is inspected through [ZipFile] without extraction,
 * the installed set is scanned under [DEFAULT_MODULE_DIR], and [check] is pure arithmetic over the
 * two. Nothing is mounted, copied or executed.
 *
 * Parsing rules, in one place so they can be reasoned about:
 *  - keys are `id`, `name`, `version`, `versionCode`, `author`, `description`, `requires`,
 *    `depends` (alias of `requires`) and `conflicts`; anything else is ignored;
 *  - a line without `=` is ignored, as is a line whose first non-space character is `#`;
 *  - the value is everything after the first `=`, so a description may contain `=`;
 *  - a scalar is overwritten only by a later non-blank value, so a stray `name=` cannot erase it;
 *  - list values split on commas, semicolons and whitespace, and are unioned across repeats;
 *  - `name` falls back to `id` when absent.
 */
object ModuleCompat {

    /** Where the module manager materialises installed modules. */
    const val DEFAULT_MODULE_DIR: String = "/data/adb/modules"

    private const val PROP_NAME = "module.prop"
    private const val DISABLE_MARKER = "disable"
    private const val REMOVE_MARKER = "remove"

    // ------------------------------------------------------------------ parsing

    /**
     * Parse `module.prop` text.
     *
     * Deterministic and side-effect free: the same text always yields the same [ModuleMeta].
     * Tolerates CRLF, a UTF-8 BOM, `key = value` spacing and comment lines.
     */
    fun parseProps(text: String): ModuleMeta {
        var id = ""
        var name = ""
        var version = ""
        var versionCode = 0L
        var author = ""
        var description = ""
        val requires = LinkedHashSet<String>()
        val conflicts = LinkedHashSet<String>()

        text.removePrefix("\uFEFF").lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) return@forEach

            val separator = line.indexOf('=')
            if (separator <= 0) return@forEach

            val key = line.substring(0, separator).trim().lowercase()
            val value = line.substring(separator + 1).trim()

            when (key) {
                "id" -> id = value.ifBlank { id }
                "name" -> name = value.ifBlank { name }
                "version" -> version = value.ifBlank { version }
                "versioncode" -> versionCode = value.toLongOrNull() ?: versionCode
                "author" -> author = value.ifBlank { author }
                "description" -> description = value.ifBlank { description }
                "requires", "depends" -> requires += splitIds(value)
                "conflicts" -> conflicts += splitIds(value)
            }
        }

        return ModuleMeta(
            id = id,
            name = name.ifBlank { id },
            version = version,
            author = author,
            description = description,
            requires = requires.toList(),
            conflicts = conflicts.toList(),
            versionCode = versionCode,
        )
    }

    /**
     * Read `module.prop` out of [zip] without extracting anything.
     *
     * The entry may sit at any depth; when several copies exist the shallowest one wins, with the
     * entry name breaking ties, so the result does not depend on archive iteration order.
     */
    fun readFromZip(zip: File): Result<ModuleMeta> = runCatching {
        require(zip.isFile) { "not a file: ${zip.absolutePath}" }

        ZipFile(zip).use { archive ->
            val entry = archive.entries().asSequence()
                .filter { !it.isDirectory }
                .filter { it.name == PROP_NAME || it.name.endsWith("/$PROP_NAME") }
                .minWithOrNull(compareBy<ZipEntry>({ it.name.count { c -> c == '/' } }, { it.name }))
                ?: error("no $PROP_NAME in ${zip.name}; this is not a module archive")

            val meta = parseProps(archive.getInputStream(entry).bufferedReader().readText())
            require(meta.id.isNotBlank()) { "$PROP_NAME has no id" }
            meta
        }
    }

    private fun splitIds(raw: String): List<String> =
        raw.split(',', ';', ' ', '\t')
            .map { it.trim().trim('"', '\'') }
            .filter { it.isNotEmpty() }

    // ------------------------------------------------------------------ device scan

    /**
     * Scan [DEFAULT_MODULE_DIR] for installed modules.
     *
     * Never throws and never fails a caller: an unreadable directory is an empty list, a module
     * whose `module.prop` cannot be read keeps its directory name as its id, and a module the app
     * cannot stat is dropped. A dependency check that throws is worse than one that reports
     * nothing.
     */
    suspend fun installed(): List<InstalledModule> = installedIn(File(DEFAULT_MODULE_DIR))

    /** [installed] against an explicit directory; the seam every test uses. */
    suspend fun installedIn(root: File): List<InstalledModule> = withContext(Dispatchers.IO) {
        val children = runCatching { root.listFiles() }.getOrNull()
            ?: return@withContext emptyList<InstalledModule>()
        children
            .asSequence()
            .filter { it.isDirectory && it.name.isNotBlank() && !it.name.startsWith(".") }
            .sortedBy { it.name }
            .mapNotNull { dir -> runCatching { readInstalled(dir) }.getOrNull() }
            .toList()
    }

    private fun readInstalled(dir: File): InstalledModule {
        val text = runCatching {
            File(dir, PROP_NAME).takeIf { it.isFile }?.readText()
        }.getOrNull().orEmpty()

        val parsed = parseProps(text)
        val meta = if (parsed.id.isBlank()) {
            parsed.copy(id = dir.name, name = parsed.name.ifBlank { dir.name })
        } else {
            parsed
        }

        return InstalledModule(
            meta = meta,
            enabled = !File(dir, DISABLE_MARKER).exists(),
            pendingRemoval = File(dir, REMOVE_MARKER).exists(),
        )
    }

    // ------------------------------------------------------------------ verdict

    /**
     * Compare [candidate] against [installed].
     *
     *  - same id as an installed module: [CompatibilityReport.replacesInstalled], an upgrade, not
     *    a problem;
     *  - a required id that is absent or present-but-disabled: `missingRequirements`. A module
     *    carrying the `remove` marker still counts as present, because the removal has not run
     *    yet and the dependency still resolves right now;
     *  - a conflicting id that is installed at all, disabled included: `hardConflicts`. A disabled
     *    module can be re-enabled in one tap, so the collision is real either way;
     *  - an installed module that requires the id being upgraded: `softConflicts`, naming the
     *    dependants whose expectation of the replaced module may no longer hold.
     *
     * Self-references in `requires` and `conflicts` are ignored; otherwise a module that lists its
     * own id would block its own upgrade.
     */
    fun check(candidate: ModuleMeta, installed: List<InstalledModule>): CompatibilityReport {
        val candidateId = candidate.id.trim()

        val byId = LinkedHashMap<String, InstalledModule>()
        installed.forEach { module ->
            val id = module.meta.id.trim()
            if (id.isNotEmpty() && id !in byId) byId[id] = module
        }

        val replaces = candidateId.isNotEmpty() && candidateId in byId
        val requirements = idsOf(candidate.requires).filter { it != candidateId }
        val conflicts = idsOf(candidate.conflicts).filter { it != candidateId }

        val dependants = if (!replaces) {
            emptyList<String>()
        } else {
            installed
                .asSequence()
                .map { it.meta }
                .filter { it.id.trim() != candidateId }
                .filter { owner -> idsOf(owner.requires).contains(candidateId) }
                .map { it.id.trim() }
                .distinct()
                .toList()
        }

        return CompatibilityReport(
            replacesInstalled = replaces,
            missingRequirements = requirements.filter { byId[it]?.enabled != true },
            hardConflicts = conflicts.filter { it in byId },
            softConflicts = dependants,
        )
    }

    private fun idsOf(raw: List<String>): List<String> =
        raw.asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .toList()
}
