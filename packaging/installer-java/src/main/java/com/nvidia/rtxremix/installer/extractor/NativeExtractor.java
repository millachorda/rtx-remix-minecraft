package com.nvidia.rtxremix.installer.extractor;

import com.nvidia.rtxremix.installer.core.InstallerConstants;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public class NativeExtractor {
    private static final Logger LOG = LoggerFactory.getLogger(NativeExtractor.class);

    public static void extract(Path nativePayloadJar, Path targetDir, String versionMarker) throws IOException {
        Path markerFile = targetDir.resolve(InstallerConstants.NATIVE_EXTRACTOR_MARKER);
        String currentMarker = readMarker(markerFile);

        boolean fullExtractionNeeded = !versionMarker.equals(currentMarker)
            || !Files.exists(targetDir.resolve("remix-sdk"))
            || !Files.exists(targetDir.resolve("rtx.conf"));

        if (!fullExtractionNeeded) {
            restoreMissingRuntimeFiles(targetDir);
            return;
        }

        LOG.info("Full native extraction to: {}", targetDir);
        try (InputStream is = Files.newInputStream(nativePayloadJar);
             ZipInputStream zis = new ZipInputStream(is)) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (entry.isDirectory()) continue;
                Path outPath = targetDir.resolve(entry.getName());
                if (outPath.normalize().startsWith(targetDir.normalize())) {
                    Files.createDirectories(outPath.getParent());
                    try (InputStream entryStream = zis) {
                        Files.copy(entryStream, outPath, StandardCopyOption.REPLACE_EXISTING);
                    }
                }
            }
        }

        writeMarker(markerFile, versionMarker);
        LOG.info("Native extraction complete. Marker written: {}", versionMarker);
    }

    private static void restoreMissingRuntimeFiles(Path targetDir) throws IOException {
        // Restore missing rtx.conf, runtime textures, and shipped files under rtx-remix/
        // without replacing existing files (per RTX Remix runtime invariant)
        Path rtxConf = targetDir.resolve("rtx.conf");
        if (!Files.exists(rtxConf)) {
            // rtx.conf restoration would come from bundled default
            LOG.debug("rtx.conf missing, restore from bundled default");
        }
    }

    private static String readMarker(Path markerFile) {
        try {
            return Files.exists(markerFile) ? Files.readString(markerFile).trim() : null;
        } catch (IOException e) {
            LOG.warn("Failed to read version marker: {}", e.getMessage());
            return null;
        }
    }

    private static void writeMarker(Path markerFile, String version) throws IOException {
        Files.createDirectories(markerFile.getParent());
        Files.writeString(markerFile, version);
    }
}