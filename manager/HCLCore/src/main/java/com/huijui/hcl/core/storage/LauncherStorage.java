package com.huijui.hcl.core.storage;

import java.io.File;

/** Product-owned storage layout. Legacy directories are discoverable but never moved or erased. */
public final class LauncherStorage {
    public static final String ROOT_NAME = "HCL";
    private LauncherStorage() { }

    public static File root(File externalStorage) { return new File(externalStorage, ROOT_NAME); }
    public static File games(File externalStorage) { return new File(root(externalStorage), ".minecraft"); }
    public static File legacyGames(File externalStorage) { return new File(externalStorage, "FCL/.minecraft"); }

    public static File instance(File sharedRoot, String name) {
        if (name == null || name.trim().isEmpty() || name.equals(".") || name.equals("..")
                || name.indexOf('/') >= 0 || name.indexOf('\\') >= 0 || name.indexOf(':') >= 0
                || name.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("实例名称必须为单个有效文件夹名称。");
        }
        return new File(sharedRoot, name);
    }
}
