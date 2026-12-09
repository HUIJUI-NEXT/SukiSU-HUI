package com.tungsten.fclcore.game

import com.mio.JavaManager
import com.tungsten.fclauncher.utils.FCLPath

class JavaVersion(val isAuto: Boolean, val versionName: String, val name: String) {

    fun getJavaPath(version: Version?): String {
        val javaVersion = if (isAuto) JavaManager.getSuitableJavaVersion(version) else this
        return "${FCLPath.JAVA_PATH}/${javaVersion.name}"
    }

    fun getVersion(): Int {
        return parseMajorVersion(versionName)
    }

    companion object {
        private val MAJOR_VERSION = Regex("^(?:1\\.)?([0-9]+)(?:$|[._+\\-])")

        /** Supports both legacy 1.8.0_* and modern 25-ea / 25.0.1+* release versions. */
        @JvmStatic
        fun parseMajorVersion(versionName: String): Int =
            MAJOR_VERSION.find(versionName)?.groupValues?.get(1)?.toIntOrNull()
                ?.takeIf { it > 0 } ?: -1

        const val JAVA_VERSION_8: Int = 8
        const val JAVA_VERSION_11: Int = 11
        const val JAVA_VERSION_17: Int = 17
        const val JAVA_VERSION_21: Int = 21
        const val JAVA_VERSION_25: Int = 25

        @JvmField
        val JAVA_AUTO: JavaVersion = JavaVersion(true, "1.8", "Auto")
    }

    override fun equals(other: Any?): Boolean {
        return if (other !is JavaVersion) false
        else name == other.name
    }

    override fun hashCode(): Int {
        return name.hashCode()
    }
}
