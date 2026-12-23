package com.nvidia.rtxremix.installer.bundle;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

/**
 * Builds a single fat JAR from compiled installer classes, dependency JARs,
 * and embedded assets. Equivalent to Gradle ShadowJar / Maven Shade: all
 * classes and all dependency contents are merged into one output JAR with a
 * manifest naming the installer main class.
 * <p>
 * Usage:
 * {@code new FatJarBundler(classesDir, libDir, assetsDir, outputJar).bundle();}
 */
public class FatJarBundler {

    private static final String MAIN_CLASS = "com.nvidia.rtxremix.installer.Launcher";

    private final Path classesDir;
    private final Path libDir;
    private final Path assetsDir;
    private final Path outputJar;

    public FatJarBundler(Path classesDir, Path libDir, Path assetsDir, Path outputJar) {
        this.classesDir = classesDir;
        this.libDir = libDir;
        this.assetsDir = assetsDir;
        this.outputJar = outputJar;
    }

    public void bundle() throws IOException {
        Files.createDirectories(outputJar.getParent());
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        manifest.getMainAttributes().put(Attributes.Name.MAIN_CLASS, MAIN_CLASS);

        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(outputJar), manifest)) {
            Set<String> written = new HashSet<>();
            addDirectory(classesDir, "", out, written);
            if (Files.isDirectory(libDir)) {
                try (DirectoryStream<Path> jars = Files.newDirectoryStream(libDir, "*.jar")) {
                    for (Path jar : jars) {
                        String name = jar.getFileName().toString();
                        if (name.startsWith("javafx-")) {
                            // Keep JavaFX modular jars whole under lib/javafx/ so
                            // Main can extract them to temp and put them on
                            // --module-path at launch.
                            addWholeJar(jar, "lib/javafx/" + name, out, written);
                        } else {
                            addJar(jar, out, written);
                        }
                    }
                }
            }
            if (Files.isDirectory(assetsDir)) {
                addAssets(assetsDir, out, written);
            }
        }
    }

    private void addDirectory(Path dir, String prefix, JarOutputStream out, Set<String> written) throws IOException {
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(dir)) {
            for (Path entry : entries) {
                String name = prefix + entry.getFileName();
                if (Files.isDirectory(entry)) {
                    addDirectory(entry, name + "/", out, written);
                } else if (written.add(name)) {
                    JarEntry entryOut = new JarEntry(name);
                    out.putNextEntry(entryOut);
                    Files.copy(entry, out);
                    out.closeEntry();
                }
            }
        }
    }

    private void addWholeJar(Path jar, String entryName, JarOutputStream out, Set<String> written) throws IOException {
        if (!written.add(entryName)) return;
        JarEntry entryOut = new JarEntry(entryName);
        out.putNextEntry(entryOut);
        try (InputStream in = Files.newInputStream(jar)) {
            in.transferTo(out);
        }
        out.closeEntry();
    }

    private void addJar(Path jar, JarOutputStream out, Set<String> written) throws IOException {
        try (JarFile in = new JarFile(jar.toFile())) {
            java.util.Enumeration<JarEntry> entries = in.entries();
            while (entries.hasMoreElements()) {
                JarEntry src = entries.nextElement();
                String name = src.getName();
                // Skip the source jar's own manifest and signature files; the
                // fat JAR carries its own manifest. Skip directory entries and
                // module-info.class so JavaFX modular jars flatten onto the
                // class path and plain `java -jar` works.
                if (name.equals("META-INF/MANIFEST.MF") || name.startsWith("META-INF/")) {
                    continue;
                }
                if (src.isDirectory()) {
                    continue;
                }
                if (name.equals("module-info.class")) {
                    continue;
                }
                if (!written.add(name)) {
                    continue;
                }
                JarEntry entryOut = new JarEntry(name);
                out.putNextEntry(entryOut);
                try (InputStream inStream = in.getInputStream(src)) {
                    inStream.transferTo(out);
                }
                out.closeEntry();
            }
        }
    }

    private void addJarAt(Path jar, String prefix, JarOutputStream out, Set<String> written) throws IOException {
        try (JarFile in = new JarFile(jar.toFile())) {
            java.util.Enumeration<JarEntry> entries = in.entries();
            while (entries.hasMoreElements()) {
                JarEntry src = entries.nextElement();
                String name = prefix.isEmpty() ? src.getName() : prefix + "/" + src.getName();
                if (name.endsWith("/META-INF/MANIFEST.MF") || name.contains("/META-INF/")) {
                    continue;
                }
                if (src.isDirectory()) {
                    continue;
                }
                if (!written.add(name)) {
                    continue;
                }
                JarEntry entryOut = new JarEntry(name);
                out.putNextEntry(entryOut);
                try (InputStream inStream = in.getInputStream(src)) {
                    inStream.transferTo(out);
                }
                out.closeEntry();
            }
        }
    }

    private void addAssets(Path assetsDir, JarOutputStream out, Set<String> written) throws IOException {
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(assetsDir)) {
            for (Path entry : entries) {
                String name = "assets/" + entry.getFileName();
                if (Files.isDirectory(entry)) {
                    addAssetsDirectory(entry, name + "/", out, written);
                } else if (written.add(name)) {
                    JarEntry entryOut = new JarEntry(name);
                    out.putNextEntry(entryOut);
                    Files.copy(entry, out);
                    out.closeEntry();
                }
            }
        }
    }

    private void addAssetsDirectory(Path dir, String prefix, JarOutputStream out, Set<String> written) throws IOException {
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(dir)) {
            for (Path entry : entries) {
                String name = prefix + entry.getFileName();
                if (Files.isDirectory(entry)) {
                    addAssetsDirectory(entry, name + "/", out, written);
                } else if (written.add(name)) {
                    JarEntry entryOut = new JarEntry(name);
                    out.putNextEntry(entryOut);
                    Files.copy(entry, out);
                    out.closeEntry();
                }
            }
        }
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) != -1) {
            out.write(buf, 0, n);
        }
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 4) {
            System.err.println("Usage: FatJarBundler <classesDir> <libDir> <assetsDir> <outputJar>");
            System.exit(1);
        }
        new FatJarBundler(
                Path.of(args[0]),
                Path.of(args[1]),
                Path.of(args[2]),
                Path.of(args[3])
        ).bundle();
    }
}