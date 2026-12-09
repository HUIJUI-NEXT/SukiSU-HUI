package com.huijui.hcl.core.launch;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Read-only preflight for errors that would otherwise surface deep inside JNI. */
public final class LaunchPreflight {
    private LaunchPreflight() { }

    public static List<String> inspect(File javaHome, File jvmLibrary, File runDirectory,
                                       boolean hasRenderer, int width, int height) {
        List<String> errors = new ArrayList<>();
        if (javaHome == null || !javaHome.isDirectory()) errors.add("所选 Java 运行时不存在，请重新安装运行时。");
        else if (jvmLibrary == null || !jvmLibrary.isFile() || !jvmLibrary.canRead())
            errors.add("Java 运行时缺少可读的 libjvm.so，请修复运行时。");
        if (runDirectory == null || !runDirectory.isDirectory() || !runDirectory.canWrite())
            errors.add("游戏目录不存在或不可写，请检查存储权限和实例目录。");
        else if (runDirectory.getUsableSpace() > 0 && runDirectory.getUsableSpace() < 128 * 1048576L)
            errors.add("游戏目录可用空间不足 128 MiB，请先释放空间。");
        if (!hasRenderer) errors.add("所选渲染器不可用，请重新选择已安装的渲染器。");
        if (width <= 0 || height <= 0) errors.add("游戏分辨率无效，请检查分辨率与缩放设置。");
        return Collections.unmodifiableList(errors);
    }

    public static void requireReady(List<String> errors) throws IOException {
        if (!errors.isEmpty()) throw new IOException("HCL Pro 启动检查未通过：\n" + String.join("\n", errors));
    }
}
