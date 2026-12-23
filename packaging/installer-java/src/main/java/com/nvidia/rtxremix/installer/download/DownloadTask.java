package com.nvidia.rtxremix.installer.download;

import java.net.URI;
import java.nio.file.Path;
import java.util.function.BiConsumer;

/**
 * A single download task with URL, expected SHA-256, and destination.
 */
public record DownloadTask(
    String id,
    URI url,
    Path destination,
    String expectedSha256,
    String checksumUrl,
    boolean skipHashCheck,
    BiConsumer<Long, Long> progressCallback,
    int maxRetries
) {
    public DownloadTask {
        if (url == null) throw new IllegalArgumentException("url cannot be null");
        if (destination == null) throw new IllegalArgumentException("destination cannot be null");
        if (id == null || id.isBlank()) throw new IllegalArgumentException("id cannot be blank");
        if (maxRetries < 0) throw new IllegalArgumentException("maxRetries cannot be negative");
    }

    public static Builder builder(String id, URI url, Path destination) {
        return new Builder(id, url, destination);
    }

    public static class Builder {
        private final String id;
        private final URI url;
        private final Path destination;
        private String expectedSha256;
        private String checksumUrl;
        private boolean skipHashCheck = false;
        private BiConsumer<Long, Long> progressCallback;
        private int maxRetries = 3;

        private Builder(String id, URI url, Path destination) {
            this.id = id;
            this.url = url;
            this.destination = destination;
        }

        public Builder expectedSha256(String expectedSha256) {
            this.expectedSha256 = expectedSha256;
            return this;
        }

        public Builder checksumUrl(String checksumUrl) {
            this.checksumUrl = checksumUrl;
            return this;
        }

        public Builder skipHashCheck(boolean skipHashCheck) {
            this.skipHashCheck = skipHashCheck;
            return this;
        }

        public Builder progressCallback(BiConsumer<Long, Long> progressCallback) {
            this.progressCallback = progressCallback;
            return this;
        }

        public Builder maxRetries(int maxRetries) {
            this.maxRetries = maxRetries;
            return this;
        }

        public DownloadTask build() {
            return new DownloadTask(id, url, destination, expectedSha256, checksumUrl, skipHashCheck, progressCallback, maxRetries);
        }
    }
}