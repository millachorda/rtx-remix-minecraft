package com.nvidia.rtxremix.installer.download;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandler;
import java.net.http.HttpResponse.BodySubscriber;
import java.net.http.HttpResponse.BodySubscribers;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Flow;

/**
 * Async HTTP download manager.
 *
 * <p>Transport layer for {@link DownloadTask}. Provides:
 * <ul>
 *   <li>Progress callback (bytes downloaded / total)</li>
 *   <li>Retry with exponential backoff (3 attempts)</li>
 *   <li>403/404/410 mapped to actionable errors</li>
 * </ul>
 *
 * Hash verification is intentionally not done here; {@link VerifiedDownloader}
 * wraps this class and adds fail-closed SHA-256 verification.
 */
public final class DownloadManager {
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(30);
    private static final Duration RESPONSE_TIMEOUT = Duration.ofMinutes(10);
    private static final int BUFFER_SIZE = 8192;
    private static final int DEFAULT_MAX_RETRIES = 3;

    private final HttpClient client;
    private final int maxRetries;

    public DownloadManager(HttpClient client, int maxRetries) {
        this.client = client != null ? client : HttpClient.newBuilder()
                .connectTimeout(CONNECT_TIMEOUT)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        this.maxRetries = maxRetries < 0 ? DEFAULT_MAX_RETRIES : maxRetries;
    }

    public DownloadManager(HttpClient client) {
        this(client, DEFAULT_MAX_RETRIES);
    }

    public DownloadManager() {
        this(null, DEFAULT_MAX_RETRIES);
    }

    /**
     * Download a task to its destination, invoking the progress callback with
     * (bytes downloaded, total bytes or -1 if unknown).
     */
    public CompletableFuture<Path> download(DownloadTask task) {
        return download0(task, 0);
    }

    private CompletableFuture<Path> download0(DownloadTask task, int attempt) {
        if (attempt >= task.maxRetries()) {
            return CompletableFuture.failedFuture(
                    new DownloadException("Download failed after %d attempts from %s: %s"
                            .formatted(task.maxRetries(), task.url(), task.id())));
        }

        prepareDestination(task);

        HttpRequest request = HttpRequest.newBuilder()
                .uri(task.url())
                .timeout(RESPONSE_TIMEOUT)
                .GET()
                .build();

        long contentLengthHint = -1; // unknown until headers arrive

        return client.sendAsync(request, progressBodyHandler(task))
                .thenCompose(response -> {
                    int status = response.statusCode();
                    if (status == 403 || status == 404 || status == 410) {
                        return CompletableFuture.failedFuture(new DownloadException(
                                "Artifact not found or forbidden (HTTP %d) at %s. Check the pinned version is still published."
                                        .formatted(status, task.url())));
                    }
                    if (status < 200 || status >= 300) {
                        return CompletableFuture.failedFuture(new DownloadException(
                                "Unexpected HTTP %d from %s".formatted(status, task.url())));
                    }
                    return CompletableFuture.completedFuture(task.destination());
                })
                .exceptionallyCompose(ex -> {
                    Throwable cause = unwrap(ex);
                    long backoff = (long) Math.pow(2, attempt + 1);
                    System.err.println("Download attempt %d/%d failed for %s: %s; retrying in %d s..."
                            .formatted(attempt + 1, task.maxRetries(), task.url(), cause.getMessage(), backoff));
                    return delay(backoff * 1000)
                            .thenCompose(v -> download0(task, attempt + 1));
                });
    }

    private void prepareDestination(DownloadTask task) {
        try {
            Path parent = task.destination().getParent();
            if (parent != null && !Files.exists(parent)) {
                Files.createDirectories(parent);
            }
            if (Files.exists(task.destination())) {
                Files.deleteIfExists(task.destination());
            }
        } catch (IOException e) {
            throw new DownloadException("Could not prepare destination %s: %s"
                    .formatted(task.destination(), e.getMessage()), e);
        }
    }

    private BodyHandler<Path> progressBodyHandler(DownloadTask task) {
        return responseInfo -> new ProgressBodySubscriber(
                task.destination(), task.progressCallback());
    }

    private static CompletableFuture<Void> delay(long millis) {
        CompletableFuture<Void> future = new CompletableFuture<>();
        java.util.concurrent.Executors.newSingleThreadScheduledExecutor()
                .schedule(() -> future.complete(null), millis, java.util.concurrent.TimeUnit.MILLISECONDS);
        return future;
    }

    private static Throwable unwrap(Throwable t) {
        Throwable c = t.getCause();
        return c != null ? c : t;
    }

    /**
     * Body subscriber that streams the response to a file while reporting
     * progress (bytes downloaded / total) through the callback.
     */
    private static final class ProgressBodySubscriber implements BodySubscriber<Path> {
        private final Path destination;
        private final java.util.function.BiConsumer<Long, Long> callback;
        private OutputStream out;
        private Flow.Subscription subscription;
        private long totalBytes;
        private final CompletableFuture<Path> body = new CompletableFuture<>();

        ProgressBodySubscriber(Path destination, java.util.function.BiConsumer<Long, Long> callback) {
            this.destination = destination;
            this.callback = callback;
        }

        @Override
        public void onSubscribe(Flow.Subscription subscription) {
            this.subscription = subscription;
            try {
                out = new BufferedOutputStream(
                        Files.newOutputStream(destination,
                                StandardOpenOption.CREATE, StandardOpenOption.WRITE));
            } catch (IOException e) {
                subscription.cancel();
                throw new DownloadException("Could not open destination for writing: %s"
                        .formatted(destination), e);
            }
            subscription.request(1);
        }

        @Override
        public void onNext(List<ByteBuffer> buffers) {
            for (ByteBuffer buffer : buffers) {
                while (buffer.hasRemaining()) {
                    int chunk = Math.min(buffer.remaining(), BUFFER_SIZE);
                    byte[] bytes = new byte[chunk];
                    buffer.get(bytes);
                    try {
                        out.write(bytes);
                    } catch (IOException e) {
                        subscription.cancel();
                        throw new DownloadException("Write error: %s".formatted(e.getMessage()), e);
                    }
                    totalBytes += bytes.length;
                }
            }
            if (callback != null) {
                callback.accept(totalBytes, -1L);
            }
            subscription.request(1);
        }

        @Override
        public void onError(Throwable throwable) {
            closeQuietly();
        }

        @Override
        public void onComplete() {
            closeQuietly();
            body.complete(destination);
        }

        @Override
        public java.util.concurrent.CompletionStage<Path> getBody() {
            return body;
        }

        private void closeQuietly() {
            if (out != null) {
                try {
                    out.close();
                } catch (IOException ignored) {}
            }
        }
    }

    public static class DownloadException extends RuntimeException {
        public DownloadException(String message) { super(message); }
        public DownloadException(String message, Throwable cause) { super(message, cause); }
    }
}