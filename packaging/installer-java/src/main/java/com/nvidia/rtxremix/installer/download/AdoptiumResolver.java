package com.nvidia.rtxremix.installer.download;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/**
 * Resolves an Adoptium Temurin JDK download URL and its pinned SHA-256 from the
 * Adoptium v3 API, mirroring installer.ps1 {@code Install-ManagedJdk}.
 *
 * <p>Endpoints:
 * <ul>
 *   <li>Assets metadata (for SHA-256):
 *       {@code https://api.adoptium.net/v3/assets/latest/{target}/hotspot?architecture={arch}&image_type=jdk&os=windows&vendor=eclipse}</li>
 *   <li>Binary download:
 *       {@code https://api.adoptium.net/v3/binary/latest/{target}/ga/windows/{arch}/jdk/hotspot/normal/eclipse}</li>
 * </ul>
 */
public final class AdoptiumResolver {
    private static final String BASE = "https://api.adoptium.net/v3";
    private static final String VENDOR = "eclipse";
    private static final String IMAGE_TYPE = "jdk";
    private static final String OS = "windows";
    private static final String USER_AGENT = "RtxRemixMinecraft-Installer";
    private static final Duration TIMEOUT = Duration.ofSeconds(30);

    private final HttpClient client;
    private final ObjectMapper mapper;
    private final int javaTarget;
    private final String arch;

    public AdoptiumResolver(HttpClient client, ObjectMapper mapper, int javaTarget, String arch) {
        this.client = client != null ? client : HttpClient.newBuilder()
                .connectTimeout(TIMEOUT)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        this.mapper = mapper != null ? mapper : new ObjectMapper();
        this.javaTarget = javaTarget;
        this.arch = arch;
    }

    public AdoptiumResolver(int javaTarget, String arch) {
        this(null, null, javaTarget, arch);
    }

    public AdoptiumResolver() {
        this(21, defaultArch());
    }

    /**
     * Resolve the JDK binary download URL and expected SHA-256 for the configured
     * target/arch.
     */
    public CompletableFuture<AdoptiumResult> resolve() {
        String assetsUrl = "%s/assets/latest/%d/hotspot?architecture=%s&image_type=%s&os=%s&vendor=%s"
                .formatted(BASE, javaTarget, arch, IMAGE_TYPE, OS, VENDOR);

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(assetsUrl))
                .timeout(TIMEOUT)
                .header("User-Agent", USER_AGENT)
                .GET()
                .build();

        return client.sendAsync(request, HttpResponse.BodyHandlers.ofString())
                .thenApply(response -> {
                    int status = response.statusCode();
                    if (status < 200 || status >= 300) {
                        throw new AdoptiumException("Adoptium assets API returned HTTP %d from %s"
                                .formatted(status, assetsUrl));
                    }
                    return response.body();
                })
                .thenCompose(body -> parseAssets(body, assetsUrl));
    }

    private CompletableFuture<AdoptiumResult> parseAssets(String body, String assetsUrl) {
        try {
            JsonNode root = mapper.readTree(body);
            if (!root.isArray()) {
                return CompletableFuture.failedFuture(
                        new AdoptiumException("Unexpected Adoptium assets response: expected JSON array"));
            }
            for (JsonNode entry : root) {
                JsonNode binary = entry.path("binary");
                if (binary.path("image_type").asText("").equalsIgnoreCase(IMAGE_TYPE)
                        && binary.path("os").asText("").equalsIgnoreCase(OS)
                        && binary.path("architecture").asText("").equalsIgnoreCase(arch)) {
                    JsonNode pkg = binary.path("package");
                    String checksum = pkg.path("checksum").asText(null);
                    if (checksum != null && !checksum.matches("^[0-9a-fA-F]{64}$")) {
                        checksum = null;
                    }
                    String binaryUrl = "%s/binary/latest/%d/ga/windows/%s/jdk/hotspot/normal/eclipse"
                            .formatted(BASE, javaTarget, arch);
                    return CompletableFuture.completedFuture(new AdoptiumResult(
                            URI.create(binaryUrl), checksum, javaTarget, arch));
                }
            }
            return CompletableFuture.failedFuture(
                    new AdoptiumException("No Adoptium asset matched jdk/%s/windows/%s in %s"
                            .formatted(IMAGE_TYPE, arch, assetsUrl)));
        } catch (IOException e) {
            return CompletableFuture.failedFuture(
                    new AdoptiumException("Could not parse Adoptium assets response from %s".formatted(assetsUrl), e));
        }
    }

    /**
     * Build a {@link DownloadTask} for this resolution, pointing at the given
     * destination.
     */
    public CompletableFuture<DownloadTask> task(Path destination, String id) {
        return resolve().thenApply(result -> DownloadTask.builder(id, result.binaryUrl(), destination)
                .expectedSha256(result.sha256())
                .maxRetries(3)
                .build());
    }

    private static String defaultArch() {
        String osArch = System.getProperty("os.arch").toLowerCase(Locale.ROOT);
        return osArch.contains("aarch64") || osArch.contains("arm64") ? "aarch64" : "x64";
    }

    public record AdoptiumResult(URI binaryUrl, String sha256, int javaTarget, String arch) {}

    public static class AdoptiumException extends RuntimeException {
        public AdoptiumException(String message) { super(message); }
        public AdoptiumException(String message, Throwable cause) { super(message, cause); }
    }
}