package com.huijui.hcl.core;

import com.huijui.hcl.core.download.DownloadIntegrity;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/** Pure JDK integrity checks. No Android classes, HTTP servers, FCL helpers or real downloads. */
public final class DownloadIntegrityRegressionTest {
    private static final String A = "a".repeat(40);
    private static final String B = "b".repeat(40);
    private static int checks;

    public static void main(String[] args) throws Exception {
        check(DownloadIntegrity.resolveBmclapiSha1(null, null) == null, "no hash is valid for non-BMCLAPI responses");
        Map<String, List<String>> headers = new LinkedHashMap<>();
        headers.put(null, List.of("HTTP/1.1 200 OK"));
        headers.put("X-BMCLAPI-Hash", Arrays.asList(null, "invalid", A));
        headers.put("x-bmclapi-hash", List.of(A.toUpperCase()));
        check(A.equals(DownloadIntegrity.resolveBmclapiSha1(List.of(headers), null)), "later valid value is considered and first valid casing retained");
        headers.put("x-bmclapi-hash", List.of(B));
        expectFailure(() -> DownloadIntegrity.resolveBmclapiSha1(null, headers), "case-variant header conflict blocked");
        expectFailure(() -> DownloadIntegrity.resolveBmclapiSha1(null, Map.of("x-bmclapi-hash", List.of(A, B))), "repeated value conflict blocked");
        expectFailure(() -> DownloadIntegrity.resolveBmclapiSha1(List.of(Map.of("x-bmclapi-hash", List.of(A))),
                Map.of("x-bmclapi-hash", List.of(B))), "redirect-final conflict blocked");
        check(DownloadIntegrity.resolveBmclapiSha1(Collections.singletonList(null), Map.of("x-bmclapi-hash", List.of(" " + A, "g".repeat(40)))) == null,
                "null header blocks and malformed SHA-1 values are ignored");

        byte[] good = "verified-download".getBytes(StandardCharsets.UTF_8);
        String sha256 = java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(good));
        DownloadIntegrity.verify("SHA-256", sha256.toUpperCase(), digest(good));
        check(true, "matching digest accepts uppercase expected value");
        try {
            DownloadIntegrity.verify("SHA-256", "0".repeat(64), digest(good));
            throw new AssertionError("mismatch expected");
        } catch (DownloadIntegrity.Mismatch mismatch) {
            check(mismatch.getAlgorithm().equals("SHA-256"), "algorithm is preserved for adapter errors");
            check(mismatch.getExpected().equals("0".repeat(64)), "expected value is preserved");
            check(mismatch.getActual().equals(sha256), "actual digest is exposed independently of FCL");
        }

        Path directory = Files.createTempDirectory("hcl-download-integrity-");
        try {
            Path input = directory.resolve("download.tmp");
            Path target = directory.resolve("installed.jar");
            Files.write(input, good);
            Files.writeString(target, "old-valid-file");
            expectFailure(() -> DownloadIntegrity.publishVerified(input, target, pending -> {
                check(Files.readString(target).equals("old-valid-file"), "target untouched during verification");
                throw new IOException("checksum mismatch");
            }), "verification failure stops publication");
            check(Files.readString(target).equals("old-valid-file"), "failed verification preserves original file");
            check(Files.exists(input), "caller still owns rejected temporary input");
            check(noPending(directory), "failed verification cleans up the staging file");

            DownloadIntegrity.publishVerified(input, target, pending -> DownloadIntegrity.verify("SHA-256", sha256,
                    digest(Files.readAllBytes(pending))));
            check(Arrays.equals(good, Files.readAllBytes(target)), "valid bytes replace old target completely");
            check(Files.exists(input), "caller retains temporary input on success too");
            check(noPending(directory), "successful rename leaves no sibling staging file");

            DownloadIntegrity.publishVerified(input, target, pending -> {
                check(!pending.equals(input.toAbsolutePath()), "verifier receives the independent publication snapshot");
                Files.writeString(input, "source changed after snapshot");
                DownloadIntegrity.verify("SHA-256", sha256, digest(Files.readAllBytes(pending)));
            });
            check(Arrays.equals(good, Files.readAllBytes(target)), "changing shared cache cannot replace the verified snapshot");
            check(Files.readString(input).equals("source changed after snapshot"), "source remains caller-owned during verification");
            Files.write(input, good);

            Path nested = directory.resolve("new-parent/new-file.jar");
            DownloadIntegrity.publishVerified(input, nested, pending -> { });
            check(Arrays.equals(good, Files.readAllBytes(nested)), "verified output creates parent only when needed");

            expectFailure(() -> DownloadIntegrity.publishVerified(input, target, Files::delete), "deleted publication snapshot cannot be committed");
            check(Arrays.equals(good, Files.readAllBytes(target)), "missing snapshot preserves existing target");
            check(noPending(directory), "missing snapshot cleans up only its own staging file");
            Files.write(input, good);
            expectFailure(() -> DownloadIntegrity.publishVerified(input, input, pending -> { }), "self replacement rejected");
            check(Arrays.equals(good, Files.readAllBytes(input)), "self rejection keeps the input");

            Path occupied = directory.resolve("occupied");
            Files.createDirectory(occupied);
            Files.writeString(occupied.resolve("keep"), "untouched");
            expectFailure(() -> DownloadIntegrity.publishVerified(input, occupied, pending -> { }), "directory target cannot be replaced");
            check(Files.readString(occupied.resolve("keep")).equals("untouched"), "failed commit keeps existing directory contents");
            check(noPending(directory), "commit failure removes sibling staging file");
        } finally {
            try (Stream<Path> paths = Files.walk(directory)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
            }
        }
        System.out.println("Download integrity: " + checks + " checks passed; no real network exercised.");
    }

    private static MessageDigest digest(byte[] bytes) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(bytes);
            return digest;
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IOException(impossible);
        }
    }

    private static boolean noPending(Path directory) throws IOException {
        try (Stream<Path> files = Files.list(directory)) {
            return files.noneMatch(path -> path.getFileName().toString().startsWith(".hcl-download-"));
        }
    }

    private static void check(boolean result, String message) {
        checks++;
        if (!result) throw new AssertionError(message);
    }

    private static void expectFailure(Action action, String message) throws Exception {
        try {
            action.run();
            throw new AssertionError(message);
        } catch (IOException expected) {
            checks++;
        }
    }

    @FunctionalInterface
    private interface Action { void run() throws Exception; }
}
