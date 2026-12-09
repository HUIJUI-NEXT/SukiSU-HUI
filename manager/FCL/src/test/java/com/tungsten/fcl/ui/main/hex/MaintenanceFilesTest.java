package com.tungsten.fcl.ui.main.hex;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Run restore edge cases against the same application classes consumed by the APK build. */
public class MaintenanceFilesTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    @Test
    public void restoringLongChineseWorldKeepsOriginalAndAndroidSafeBackup() throws Exception {
        restoreLongWorld("界".repeat(80));
    }

    @Test
    public void restoringLongEmojiWorldDoesNotSplitUnicodeCodePoints() throws Exception {
        restoreLongWorld("\uD83D\uDE00".repeat(60));
    }

    private void restoreLongWorld(String world) throws Exception {
        Path saves = temporary.newFolder("saves").toPath();
        Path existing = Files.createDirectory(saves.resolve(world));
        Files.write(existing.resolve("level.dat"), "old-world".getBytes(StandardCharsets.UTF_8));
        Path archive = temporary.getRoot().toPath().resolve("worlds.zip");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(archive))) {
            zip.putNextEntry(new ZipEntry(world + "/level.dat"));
            zip.write("restored-world".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }

        MaintenanceFiles.RestoreResult result = MaintenanceFiles.restoreWorlds(
                archive.toFile(), saves.toFile(), "20261202-112430");

        assertEquals(1, result.files);
        assertEquals(1, result.retainedWorlds.size());
        assertEquals("restored-world", read(saves.resolve(world).resolve("level.dat")));
        String backupName = result.retainedWorlds.get(0);
        assertTrue("Old-world backup must fit Android's UTF-8 filename limit",
                backupName.getBytes(StandardCharsets.UTF_8).length <= 255);
        assertTrue("Backup name must retain complete Unicode code points",
                StandardCharsets.UTF_8.newEncoder().canEncode(backupName));
        assertEquals("old-world", read(saves.resolve(backupName).resolve("level.dat")));
        try (java.util.stream.Stream<Path> children = Files.list(saves)) {
            assertEquals("Only restored and retained worlds remain", 2, children.count());
        }
    }

    private static String read(Path path) throws Exception {
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
    }
}
