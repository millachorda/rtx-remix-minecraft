package com.nvidia.rtxremix.installer.download;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/**
 * Verified downloader: downloads via {@link DownloadManager} then verifies
 * SHA-256 after download, failing closed on mismatch.
 */
public final class VerifiedDownloader {
    private static final String HASH_ALGORITHM = "SHA-256";
    private static final int BUFFER_SIZE = 8192;

    private final DownloadManager transport;
    private final boolean unattended;

    public VerifiedDownloader(DownloadManager transport, boolean unattended) {
        this.transport = transport != null ? transport : new DownloadManager();
        this.unattended = unattended;
    }

    public CompletableFuture<Path> download(DownloadTask task) {
        return transport.download(task)
                .thenCompose(destination -> verifyHash(task, destination));
    }

    private CompletableFuture<Path> verifyHash(DownloadTask task, Path destination) {
        if (task.skipHashCheck()) {
            System.err.println("skipHashCheck set; " + task.url() + " was NOT integrity-verified.");
            return CompletableFuture.completedFuture(destination);
        }

        String expected = task.expectedSha256();
        if (expected == null || expected.isBlank()) {
            if (unattended) {
                return CompletableFuture.failedFuture(new VerifiedDownloader.DownloadException(
                        "Refusing to accept %s in unattended mode without integrity verification (no hash provided)."
                                .formatted(task.url())));
            }
            System.err.println(task.url() + " downloaded without integrity verification (no checksum source available).");
            return CompletableFuture.completedFuture(destination);
        }

        String actual;
        try {
            actual = sha256File(destination);
        } catch (IOException e) {
            return CompletableFuture.failedFuture(new VerifiedDownloader.DownloadException(
                    "Could not hash downloaded file %s: %s".formatted(destination, e.getMessage()), e));
        }

        if (!actual.equalsIgnoreCase(expected)) {
            try { Files.deleteIfExists(destination); } catch (IOException ignored) {}
            return CompletableFuture.failedFuture(new VerifiedDownloader.DownloadException(
                    "SHA-256 mismatch on %s%n  expected: %s%n  actual:   %s%nAborting to avoid running untrusted code."
                            .formatted(task.url(), expected, actual)));
        }

        return CompletableFuture.completedFuture(destination);
    }

    private static String sha256File(Path path) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance(HASH_ALGORITHM);
            try (var in = Files.newInputStream(path)) {
                byte[] buffer = new byte[BUFFER_SIZE];
                int read;
                while ((read = in.read(buffer)) > 0) {
                    digest.update(buffer, 0, read);
                }
            }
            byte[] hash = digest.digest();
            StringBuilder hex = new StringBuilder(64);
            for (byte b : hash) {
                hex.append(String.format(Locale.ROOT, "%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IOException("SHA-256 algorithm not available", e);
        }
    }

    public static class DownloadException extends RuntimeException {
        public DownloadException(String message) { super(message); }
        public DownloadException(String message, Throwable cause) { super(message, cause); }
    }
}