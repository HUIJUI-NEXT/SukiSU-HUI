package com.tungsten.fclcore.util.io;

import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry;
import org.apache.commons.compress.archivers.sevenz.SevenZMethod;
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.*;

/** Real archive extraction regressions; no filesystem or archive-reader mocks. */
public class ArchiveExtractionTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    @Test
    public void zipTraversalCannotOverwriteSiblingFile() throws Exception {
        Path root = temporary.newFolder("zip-root").toPath();
        Path outside = root.getParent().resolve("outside.txt");
        Files.write(outside, bytes("keep original"));
        Path archive = zip("traversal.zip", "../outside.txt", "malicious replacement");
        expectRejected(() -> CompressingUtils.extractZip(archive.toFile(), root.toFile()));
        assertEquals("keep original", read(outside));
    }

    @Test
    public void sevenZTraversalCannotOverwriteSiblingFile() throws Exception {
        Path root = temporary.newFolder("seven-root").toPath();
        Path outside = root.getParent().resolve("outside.txt");
        Files.write(outside, bytes("keep original"));
        Path archive = sevenZ("traversal.7z", "../outside.txt", "malicious replacement");
        expectRejected(() -> CompressingUtils.extract7z(archive.toFile(), root.toFile()));
        assertEquals("keep original", read(outside));
    }

    @Test
    public void backslashTraversalIsRejectedOnEveryHost() throws Exception {
        Path root = temporary.newFolder("backslash-root").toPath();
        Path outside = root.getParent().resolve("outside.txt");
        Files.write(outside, bytes("keep original"));
        Path archive = zip("backslash.zip", "..\\outside.txt", "malicious replacement");
        expectRejected(() -> CompressingUtils.extractZip(archive.toFile(), root.toFile()));
        assertEquals("keep original", read(outside));
    }

    @Test
    public void zipCannotWriteThroughDirectoryOrFileSymlinks() throws Exception {
        Path root = temporary.newFolder("link-root").toPath();
        Path outside = temporary.newFolder("outside").toPath();
        Path victim = outside.resolve("keep.txt");
        Files.write(victim, bytes("keep original"));
        Files.createSymbolicLink(root.resolve("linked-directory"), outside);
        Files.createSymbolicLink(root.resolve("linked-file"), victim);
        Path nested = zip("directory-link.zip", "linked-directory/keep.txt", "replacement");
        expectRejected(() -> CompressingUtils.extractZip(nested.toFile(), root.toFile()));
        assertEquals("keep original", read(victim));
        Path direct = zip("file-link.zip", "linked-file", "replacement");
        expectRejected(() -> CompressingUtils.extractZip(direct.toFile(), root.toFile()));
        assertEquals("keep original", read(victim));
    }

    @Test
    public void nestedUnicodeFilesExtractNormallyInBothFormats() throws Exception {
        Path zipRoot = temporary.newFolder("normal-zip").toPath();
        Path sevenRoot = temporary.newFolder("normal-seven").toPath();
        String name = "实例/config/设置.txt";
        Path zip = zip("normal.zip", name, "完整配置");
        Path seven = sevenZ("normal.7z", name, "完整配置");
        CompressingUtils.extractZip(zip.toFile(), zipRoot.toFile());
        CompressingUtils.extract7z(seven.toFile(), sevenRoot.toFile());
        assertEquals("完整配置", read(zipRoot.resolve(name)));
        assertEquals("完整配置", read(sevenRoot.resolve(name)));
    }

    @Test
    public void absoluteAndDriveQualifiedArchivePathsAreRejected() throws Exception {
        Path root = temporary.newFolder("absolute-root").toPath();
        String[] names = {"/outside.txt", "C:/outside.txt", "C:outside.txt", "//server/share/file"};
        int index = 0;
        for (String name : names) {
            Path archive = zip("absolute-" + index++ + ".zip", name, "replacement");
            expectRejected(() -> CompressingUtils.extractZip(archive.toFile(), root.toFile()));
        }
        try (java.util.stream.Stream<Path> entries = Files.list(root)) { assertEquals(0, entries.count()); }
    }

    @Test
    public void archiveCannotCreateDirectoryOutsideDestination() throws Exception {
        Path root = temporary.newFolder("directory-root").toPath();
        Path outside = root.getParent().resolve("unexpected-directory");
        Path archive = zip("directory-traversal.zip", "../unexpected-directory/", "");
        expectRejected(() -> CompressingUtils.extractZip(archive.toFile(), root.toFile()));
        assertFalse(Files.exists(outside));
    }

    @Test
    public void extractionDestinationItselfCannotBeASymlink() throws Exception {
        Path outside = temporary.newFolder("root-link-outside").toPath();
        Path root = temporary.getRoot().toPath().resolve("linked-root");
        Files.createSymbolicLink(root, outside);
        Path archive = zip("root-link.zip", "file.txt", "replacement");
        expectRejected(() -> CompressingUtils.extractZip(archive.toFile(), root.toFile()));
        assertFalse(Files.exists(outside.resolve("file.txt")));
    }

    @Test
    public void windowsSeparatorsExtractIntoNormalDirectories() throws Exception {
        Path root = temporary.newFolder("windows-normal").toPath();
        Path archive = sevenZ("windows-normal.7z", "instance\\config\\settings.txt", "complete settings");
        CompressingUtils.extract7z(archive.toFile(), root.toFile());
        assertEquals("complete settings", read(root.resolve("instance/config/settings.txt")));
    }

    @Test
    public void regularExistingFilesRetainSupportedReplacementBehavior() throws Exception {
        Path root = temporary.newFolder("replace-root").toPath();
        Path target = root.resolve("options.txt");
        Files.write(target, bytes("old settings"));
        Path archive = zip("replace.zip", "options.txt", "new settings");
        CompressingUtils.extractZip(archive.toFile(), root.toFile());
        assertEquals("new settings", read(target));
    }

    @Test
    public void malformedArchivesDoNotCreateAnInstallationDirectory() throws Exception {
        Path archive = temporary.newFile("malformed.bin").toPath();
        Files.write(archive, bytes("not an archive"));
        Path zipRoot = temporary.getRoot().toPath().resolve("missing-zip-root");
        Path sevenRoot = temporary.getRoot().toPath().resolve("missing-seven-root");
        expectRejected(() -> CompressingUtils.extractZip(archive.toFile(), zipRoot.toFile()));
        expectRejected(() -> CompressingUtils.extract7z(archive.toFile(), sevenRoot.toFile()));
        assertFalse(Files.exists(zipRoot));
        assertFalse(Files.exists(sevenRoot));
    }

    private Path zip(String name, String entry, String value) throws IOException {
        Path archive = temporary.getRoot().toPath().resolve(name);
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(archive))) {
            out.putNextEntry(new ZipEntry(entry));
            out.write(bytes(value));
            out.closeEntry();
        }
        return archive;
    }

    private Path sevenZ(String name, String entryName, String value) throws IOException {
        Path archive = temporary.getRoot().toPath().resolve(name);
        try (SevenZOutputFile out = new SevenZOutputFile(archive.toFile())) {
            out.setContentCompression(SevenZMethod.COPY);
            SevenZArchiveEntry entry = new SevenZArchiveEntry();
            entry.setName(entryName);
            out.putArchiveEntry(entry);
            out.write(bytes(value));
            out.closeArchiveEntry();
        }
        return archive;
    }

    private interface IOAction { void run() throws IOException; }
    private void expectRejected(IOAction action) throws IOException {
        try { action.run(); fail("Unsafe archive path must be rejected"); }
        catch (IOException expected) { /* Expected; existing files are asserted separately. */ }
    }
    private static byte[] bytes(String text) { return text.getBytes(StandardCharsets.UTF_8); }
    private static String read(Path file) throws IOException { return new String(Files.readAllBytes(file), StandardCharsets.UTF_8); }
}
