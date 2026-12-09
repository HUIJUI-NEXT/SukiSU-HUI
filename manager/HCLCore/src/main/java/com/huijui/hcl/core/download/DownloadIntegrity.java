/*
 * Download integrity policy, derived in part from Hello Minecraft! Launcher.
 * Copyright (C) 2020 huangyuhui <huanghongxun2008@126.com> and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.huijui.hcl.core.download;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Platform-independent redirect integrity and verified-file publication policy. */
public final class DownloadIntegrity {
    private DownloadIntegrity() { }

    /** Invalid values are ignored; all valid values, including repeated headers, must agree. */
    public static String resolveBmclapiSha1(List<Map<String, List<String>>> redirects,
                                           Map<String, List<String>> finalHeaders) throws IOException {
        String result = null;
        if (redirects != null) {
            for (Map<String, List<String>> headers : redirects) result = collect(result, headers);
        }
        return collect(result, finalHeaders);
    }

    private static String collect(String current, Map<String, List<String>> headers) throws IOException {
        if (headers == null) return current;
        for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
            if (!"x-bmclapi-hash".equalsIgnoreCase(entry.getKey()) || entry.getValue() == null) continue;
            for (String value : entry.getValue()) {
                if (!isSha1(value)) continue;
                if (current != null && !current.equalsIgnoreCase(value)) {
                    throw new IOException("Conflicting BMCLAPI hashes in redirect chain: " + current + " vs " + value);
                }
                if (current == null) current = value;
            }
        }
        return current;
    }

    private static boolean isSha1(String value) {
        if (value == null || value.length() != 40) return false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (!(c >= '0' && c <= '9') && !(c >= 'a' && c <= 'f') && !(c >= 'A' && c <= 'F')) return false;
        }
        return true;
    }

    public static void verify(String algorithm, String expected, MessageDigest digest) throws Mismatch {
        Objects.requireNonNull(algorithm, "algorithm");
        Objects.requireNonNull(expected, "expected");
        byte[] bytes = Objects.requireNonNull(digest, "digest").digest();
        char[] hex = new char[bytes.length * 2];
        char[] alphabet = "0123456789abcdef".toCharArray();
        for (int i = 0; i < bytes.length; i++) {
            hex[i * 2] = alphabet[(bytes[i] & 255) >>> 4];
            hex[i * 2 + 1] = alphabet[bytes[i] & 15];
        }
        String actual = new String(hex);
        if (!expected.equalsIgnoreCase(actual)) throw new Mismatch(algorithm, expected, actual);
    }

    @FunctionalInterface
    public interface Verifier {
        void verify(Path downloadedFile) throws IOException;
    }

    /**
     * Stage a complete sibling, verify those exact bytes, then replace the destination.
     * Atomic rename is used where supported; otherwise a same-directory replacement is used.
     * The caller retains ownership of the original temporary file and must clean it up.
     */
    public static void publishVerified(Path temporary, Path destination, Verifier verifier) throws IOException {
        Path source = Objects.requireNonNull(temporary, "temporary").toAbsolutePath().normalize();
        Path target = Objects.requireNonNull(destination, "destination").toAbsolutePath().normalize();
        if (source.equals(target)) throw new IOException("Downloaded temporary file must differ from destination");
        if (!Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Missing downloaded temporary file");
        Objects.requireNonNull(verifier, "verifier");
        Files.createDirectories(target.getParent());
        Path pending = Files.createTempFile(target.getParent(), ".hcl-download-", ".part");
        try {
            Files.copy(source, pending, StandardCopyOption.REPLACE_EXISTING);
            verifier.verify(pending);
            try {
                Files.move(pending, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(pending, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException | RuntimeException failure) {
            try { Files.deleteIfExists(pending); }
            catch (IOException cleanup) { failure.addSuppressed(cleanup); }
            throw failure;
        }
    }

    /** Independent error translated to the launcher's existing checksum exception by its adapter. */
    public static final class Mismatch extends IOException {
        private final String algorithm;
        private final String expected;
        private final String actual;

        private Mismatch(String algorithm, String expected, String actual) {
            super("Incorrect checksum (" + algorithm + "), expected: " + expected + ", actual: " + actual);
            this.algorithm = algorithm;
            this.expected = expected;
            this.actual = actual;
        }

        public String getAlgorithm() { return algorithm; }
        public String getExpected() { return expected; }
        public String getActual() { return actual; }
    }
}
