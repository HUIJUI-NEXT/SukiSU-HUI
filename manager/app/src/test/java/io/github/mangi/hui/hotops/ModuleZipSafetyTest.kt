package io.github.mangi.hui.hotops

import com.sukisu.hui.hotops.ModuleZipSafety
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ModuleZipSafetyTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun acceptsNormalModuleAndReportsHooks() {
        val zip = zip(
            "module.prop" to "id=demo\nname=Demo\n",
            "service.sh" to "echo ok\n",
        )

        val report = ModuleZipSafety.scan(zip).getOrThrow()

        assertFalse(report.blocked)
        assertTrue(report.warnings.any { it.code == "script_entry" })
    }

    @Test
    fun blocksTraversalPath() {
        val zip = zip(
            "module.prop" to "id=demo\n",
            "../escape" to "bad\n",
        )

        val report = ModuleZipSafety.scan(zip).getOrThrow()

        assertTrue(report.blocked)
        assertTrue(report.findings.any { it.code == "unsafe_path" })
    }

    @Test
    fun blocksDuplicateNormalizedPath() {
        val zip = zip(
            "module.prop" to "id=demo\n",
            "a" to "one\n",
            "A" to "two\n",
        )

        val report = ModuleZipSafety.scan(zip).getOrThrow()

        assertTrue(report.blocked)
        assertTrue(report.findings.any { it.code == "duplicate_path" })
    }

    private fun zip(vararg entries: Pair<String, String>): File {
        val file = temp.newFile("module.zip")
        ZipOutputStream(file.outputStream()).use { output ->
            entries.forEach { (name, content) ->
                output.putNextEntry(ZipEntry(name))
                output.write(content.toByteArray())
                output.closeEntry()
            }
        }
        return file
    }
}
