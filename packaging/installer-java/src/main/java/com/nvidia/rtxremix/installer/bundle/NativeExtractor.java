package com.nvidia.rtxremix.installer.bundle;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.jar.JarFile;

/**
 * Extracts bundled natives on first run. Reads embedded {@code natives/}
 * resources from the installer JAR, extracts them to
 * {@code %TEMP%/rtx-remix/natives/{arch}/}, points
 * {@code java.library.path} at the extracted directory (so
 * {@link System#loadLibrary} can find the DLLs), and re-extracts when the
 * installer version changed (version marker check).
 * <p>
 * Native classes that need the extracted DLLs call {@code #ensureNatives()}
 * before loading the library.
 */
public final class NativeExtractor {

    private static final String TEMP_SUBDIR = "rtx-remix";
    private static final String NATIVES_SUBDIR = "natives";
    private static final String VERSION_MARKER = ".rtx-remix-version";

    private final String installerVersion;
    private final String arch;

    private NativeExtractor(String installerVersion, String arch) {
        this.installerVersion = installerVersion;
        this.arch = arch;
    }

    /**
     * Ensure natives for {@code arch} are extracted and {@code java.library.path}
     * points at the extracted directory. Idempotent: skips when the marker matches
     * the current installer version and the directory already exists.
     *
     * @param installerVersion current installer version, compared against the marker
     * @param arch             target architecture, e.g. {@code windows-x64}
     */
    public static void ensureNatives(String installerVersion, String arch) {
        new NativeExtractor(installerVersion, arch).extractIfNeeded();
    }

    /**
     * Extract natives (if needed) and append the extracted directory to
     * {@code java.library.path} so {@link System#loadLibrary} can load the bundled
     * DLLs. Must be called before any native library that depends on them is
     * loaded.
     *
     * @return the extracted natives directory path
     */
    public static Path setLibraryPath(String installerVersion, String arch) {
        ensureNatives(installerVersion, arch);
        Path nativesDir = nativesDir(arch);
        setLibraryPath(nativesDir);
        return nativesDir;
    }

    private Path nativesDir() {
        return nativesDir(arch);
    }

    private static Path nativesDir(String arch) {
        Path temp = Path.of(System.getProperty("java.io.tmpdir"));
        return temp.resolve(TEMP_SUBDIR).resolve(NATIVES_SUBDIR).resolve(arch);
    }

    private void extractIfNeeded() throws NativeExtractionException {
        Path nativesDir = nativesDir();
        Path marker = nativesDir.resolve(VERSION_MARKER);

        if (Files.exists(nativesDir)) {
            try {
                String recorded = Files.readString(marker).trim();
                if (installerVersion.equals(recorded)) {
                    // Already extracted for this version; nothing to do.
                    return;
                }
            } catch (IOException ignored) {
                // Marker unreadable; fall through and re-extract.
            }
        }

        extractNatives();
        writeMarker();
    }

    private void extractNatives() throws NativeExtractionException {
        Path dest = nativesDir();
        try {
            Files.createDirectories(dest);

            String sourcePrefix = BundledAssets.NATIVES_WINDOWS_X64;
            String prefix = sourcePrefix.substring(1); // strip leading '/'

            try (JarFile jar = new JarFile(
                    NativeExtractor.class.getProtectionDomain()
                            .getCodeSource().getLocation().getFile())) {
                jar.stream()
                        .filter(entry -> !entry.isDirectory()
                                && entry.getName().startsWith(prefix)
                                && entry.getName().endsWith(".dll"))
                        .forEach(entry -> {
                            try (InputStream in = jar.getInputStream(entry)) {
                                Path out = dest.resolve(
                                        entry.getName().substring(prefix.length()));
                                Files.copy(in, out, StandardCopyOption.REPLACE_EXISTING);
                            } catch (IOException e) {
                                throw new NativeExtractionException(
                                        "Failed to extract native " + entry.getName(), e);
                            }
                        });
            }

            try (DirectoryStream<Path> files = Files.newDirectoryStream(dest, "*.dll")) {
                for (Path dll : files) {
                    dll.toFile().setReadable(true, false);
                    dll.toFile().setExecutable(true, false);
                }
            }
        } catch (NativeExtractionException e) {
            throw e;
        } catch (IOException e) {
            throw new NativeExtractionException("Failed to extract natives to " + dest, e);
        }
    }

    private void writeMarker() throws NativeExtractionException {
        Path marker = nativesDir().resolve(VERSION_MARKER);
        try {
            Files.createDirectories(nativesDir());
            Files.writeString(marker, installerVersion);
        } catch (IOException e) {
            throw new NativeExtractionException("Failed to write native version marker", e);
        }
    }

    /**
     * Appends {@code nativesDir} to {@code java.library.path} and clears the
     * class loader's cached native path so {@link System#loadLibrary} looks there.
     * Simply setting the {@code java.library.path} system property after JVM start
     * does not affect already-initialized class loaders, so the cache is cleared
     * via reflection.
     */
    private static void setLibraryPath(Path nativesDir) {
        String path = nativesDir.toAbsolutePath().toString();
        String existing = System.getProperty("java.library.path");
        String next = path + (existing == null || existing.isEmpty()
                ? "" : System.getProperty("path.separator") + existing);
        System.setProperty("java.library.path", next);

        try {
            Field sysPaths = ClassLoader.class.getDeclaredField("sys_paths");
            sysPaths.setAccessible(true);
            sysPaths.set(null, null);
        } catch (ReflectiveOperationException e) {
            throw new NativeExtractionException(
                    "Cannot clear class loader native path cache", e);
        }
    }

    /** Thrown when bundled natives cannot be extracted or made loadable. */
    public static class NativeExtractionException extends RuntimeException {
        NativeExtractionException(String message, Throwable cause) {
            super(message, cause);
        }

        NativeExtractionException(String message) {
            super(message);
        }
    }
}