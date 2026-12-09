package com.mio

import com.tungsten.fclauncher.utils.FCLPath
import com.tungsten.fclcore.game.JavaVersion
import com.tungsten.fclcore.game.Version
import com.tungsten.fclcore.util.Logging
import com.tungsten.fclcore.util.io.FileUtils
import java.io.File
import java.io.IOException
import java.util.logging.Level

object JavaManager {
    private var isInit = false

    @JvmField
    val NO_JAVA_FOUND = JavaVersion(false, "-1", "None")

    @JvmStatic
    val javaList: MutableList<JavaVersion> = mutableListOf()
        get() {
            if (!isInit) {
                init()
            }
            return field
        }

    @JvmStatic
    fun init() {
        isInit = true
        javaList.clear()
        javaList.add(JavaVersion.JAVA_AUTO)
        File(FCLPath.JAVA_PATH).listFiles()?.forEach {
            addToJavaVersion(it)
        }
    }

    @JvmStatic
    fun remove(name: String) {
        File(FCLPath.JAVA_PATH, name).let {
            if (it.exists()) {
                FileUtils.deleteDirectory(it)
            }
        }
        javaList.removeIf { it.name == name }
    }

    fun addToJavaVersion(javaDir: File): Boolean {
        if (javaDir.isDirectory && javaDir.resolve("release").isFile) {
            val release = try {
                javaDir.resolve("release").readText()
            } catch (e: IOException) {
                Logging.LOG.log(Level.WARNING, "Unable to read Java runtime release: $javaDir", e)
                return false
            }
            val version =
                Regex("(?m)^JAVA_VERSION=\"([^\"]+)\"\\s*$").find(release)
                    ?.let { match ->
                        match.groupValues[1]
                    } ?: return false
            if (JavaVersion.parseMajorVersion(version) < 0) return false
            javaList.removeIf { it.name == javaDir.name }
            javaList.add(JavaVersion(false, version, javaDir.name))
            return true
        }
        return false
    }

    @JvmStatic
    fun getJavaFromVersionName(name: String): JavaVersion {
        return javaList.find { it.name == name } ?: javaList.first()
    }

    @JvmStatic
    fun getSuitableJavaVersion(version: Version?): JavaVersion {
        return findExactOrNextGreater(version?.javaVersion?.majorVersion)
    }

    @JvmStatic
    fun getSuitableJavaVersion(version: Int): JavaVersion {
        return findExactOrNextGreater(version)
    }

    private fun findExactOrNextGreater(version: Int?): JavaVersion {
        return selectJavaVersion(version, javaList)
    }

    internal fun selectJavaVersion(version: Int?, candidates: List<JavaVersion>): JavaVersion {
        val minimum = version?.takeIf { it > 0 } ?: JavaVersion.JAVA_VERSION_8
        // Old versions have no javaVersion metadata. Prefer the bundled Java 8, while
        // keeping a real fallback if its installation is missing or damaged.
        if (version == null || version <= 0) {
            candidates.firstOrNull {
                !it.isAuto && it.name == "jre8" && it.getVersion() == minimum
            }?.let { return it }
        }
        return candidates.asSequence()
            .filter { !it.isAuto && it.getVersion() >= minimum }
            .minByOrNull { it.getVersion() } ?: NO_JAVA_FOUND
    }
}
