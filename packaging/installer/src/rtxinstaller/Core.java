package rtxinstaller;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.lang.management.ManagementFactory;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;
import javax.management.ObjectName;

/** Everything the installer does that is not a window. Runs on Java 8 and newer without libraries. */
final class Core {
    static final String[] LOADERS = {"Fabric", "Forge", "NeoForge"};
    static final String DEFAULT_JAVA_ARGS =
            "-XX:+UnlockExperimentalVMOptions -XX:+UseG1GC -XX:G1NewSizePercent=20 -XX:G1ReservePercent=20 "
                    + "-XX:MaxGCPauseMillis=50 -XX:G1HeapRegionSize=32M";
    private static final String REPOSITORY = "millachorda/rtx-remix-minecraft";
    private static final String PAYLOAD = "RTX-Remix-runtime-win64.zip";
    private static final String FABRIC_META = "https://meta.fabricmc.net/v2/versions/";
    private static final String FABRIC_API = "https://maven.fabricmc.net/net/fabricmc/fabric-api/fabric-api/";
    private static final String FORGE = "https://maven.minecraftforge.net/net/minecraftforge/forge/";
    private static final String NEOFORGE = "https://maven.neoforged.net/releases/net/neoforged/neoforge/";
    /** NeoForge for 1.20.1 only, from when it was still a fork published under Forge's name. */
    private static final String NEOFORGE_1_20_1 = "https://maven.neoforged.net/releases/net/neoforged/forge/";
    /** A full JAR carries the native runtime; a smaller one needs {@link #PAYLOAD} merged in. */
    private static final long FULL_JAR_BYTES = 100L << 20;
    private static final long SHELL_BYTES = 100L << 10;
    private static final String STORE_LAUNCHER = "Microsoft.4297127D64EC6_8wekyb3d8bbwe";
    private static final long SPACE_PER_TARGET = 2L << 30;
    private static final String OS = System.getProperty("os.name").toLowerCase(Locale.ROOT);
    static final boolean WINDOWS = OS.startsWith("windows");
    private static final boolean MAC = OS.startsWith("mac");

    static Consumer<String> log = text -> { };
    static IntConsumer progress = percent -> { };
    private static String[] payloadAsset;

    /** One Minecraft version and loader pair, and whether a mod JAR exists for it. */
    static final class Target {
        final String minecraft;
        final String loader;
        /** Null when the loader does not exist for this version. */
        final String loaderVersion;
        /** A local path or https URL; null when there is no build yet. */
        String modSource;
        String modSha256;

        Target(String minecraft, String loader, String loaderVersion) {
            this.minecraft = minecraft;
            this.loader = loader;
            this.loaderVersion = loaderVersion;
        }

        String name() {
            return minecraft + "-" + loader;
        }

        String jarName() {
            return "RTX-Remix-" + name() + ".jar";
        }

        String profileKey() {
            return "rtx-remix-" + name().toLowerCase(Locale.ROOT);
        }

        String profileName() {
            return "RTX Remix " + minecraft + " " + loader;
        }
    }

    /** A problem the player can act on; its message is shown as it is. */
    static final class InstallException extends IOException {
        private static final long serialVersionUID = 1L;

        InstallException(String message) {
            super(message);
        }
    }

    private Core() {
    }

    // ---- Network ----

    private static HttpURLConnection open(String url) throws IOException {
        if (!url.startsWith("https://")) throw new InstallException(Tr.t("Dirección no segura: %s", "Unsafe address: %s", url));
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setRequestProperty("User-Agent", "rtx-remix-installer/1.0");
        connection.setConnectTimeout(30_000);
        connection.setReadTimeout(60_000);
        if (connection.getResponseCode() != 200) {
            throw new IOException("HTTP " + connection.getResponseCode() + " " + connection.getURL().getHost());
        }
        return connection;
    }

    private static String text(String url) throws IOException {
        try (InputStream in = open(url).getInputStream()) {
            return new String(bytes(in), StandardCharsets.UTF_8);
        }
    }

    private static byte[] bytes(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        copy(in, out, 0);
        return out.toByteArray();
    }

    private static long copy(InputStream in, OutputStream out, long total) throws IOException {
        byte[] buffer = new byte[1 << 17];
        long done = 0;
        for (int read; (read = in.read(buffer)) > 0; ) {
            out.write(buffer, 0, read);
            done += read;
            if (total > 0) progress.accept((int) (done * 100 / total));
        }
        return done;
    }

    /** Downloads beside the target, checks the hash when one is known, then moves the file into place. */
    private static void download(String url, File file, String algorithm, String hash) throws IOException {
        log.accept(Tr.t("Descargando %s", "Downloading %s", file.getName()));
        File partial = new File(file.getPath() + ".part");
        HttpURLConnection connection = open(url);
        long total = connection.getContentLengthLong();
        try (InputStream in = connection.getInputStream(); OutputStream out = new FileOutputStream(partial)) {
            long done = copy(in, out, total);
            if (total > 0 && done != total) throw new InstallException(Tr.t("Descarga incompleta: %s", "Incomplete download: %s", file.getName()));
        }
        if (hash != null && !matches(partial, algorithm, hash)) {
            partial.delete();
            throw new InstallException(Tr.t("La descarga no coincide con su huella: %s", "The download does not match its checksum: %s", file.getName()));
        }
        replace(partial, file);
    }

    private static boolean matches(File file, String algorithm, String hash) throws IOException {
        if (hash == null || !file.isFile()) return false;
        try (InputStream in = new FileInputStream(file)) {
            MessageDigest digest = MessageDigest.getInstance(algorithm);
            byte[] buffer = new byte[1 << 17];
            for (int read; (read = in.read(buffer)) > 0; ) digest.update(buffer, 0, read);
            StringBuilder hex = new StringBuilder();
            for (byte b : digest.digest()) hex.append(String.format("%02x", b));
            return hex.toString().equalsIgnoreCase(hash.trim());
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }

    private static void replace(File from, File to) throws IOException {
        Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    /** A Maven artifact, kept if the copy on disk already has the published SHA-1. */
    private static void mavenFile(String url, File file) throws IOException {
        String sha1 = text(url + ".sha1").trim().split("\\s")[0];
        if (!matches(file, "SHA-1", sha1)) download(url, file, "SHA-1", sha1);
    }

    // ---- Catalog ----

    /** Every release from 1.18 on, newest first, with the loaders that really exist for it. */
    static List<Target> catalog(File jars) throws IOException {
        List<String> versions = new ArrayList<>();
        Map<String, Object> manifest = Json.object(Json.parse(
                text("https://piston-meta.mojang.com/mc/game/version_manifest_v2.json")));
        for (Object item : Json.list(manifest.get("versions"))) {
            Map<String, Object> version = Json.object(item);
            if (!"release".equals(version.get("type"))) continue;
            versions.add((String) version.get("id"));
            if ("1.18".equals(version.get("id"))) break;
        }
        String fabric = null;
        for (Object item : Json.list(Json.parse(text(FABRIC_META + "loader")))) {
            if (fabric == null && Boolean.TRUE.equals(Json.object(item).get("stable"))) {
                fabric = (String) Json.object(item).get("version");
            }
        }
        Set<Object> fabricGames = new HashSet<>();
        for (Object item : Json.list(Json.parse(text(FABRIC_META + "game")))) {
            fabricGames.add(Json.object(item).get("version"));
        }
        List<String> forge = mavenVersions(FORGE);
        List<String> neo = mavenVersions(NEOFORGE);
        List<String> neoOld = mavenVersions(NEOFORGE_1_20_1);
        Map<String, String[]> published = published();
        List<Target> targets = new ArrayList<>();
        for (String mc : versions) {
            String neoVersion = mc.equals("1.20.1")
                    ? newest(neoOld, v -> v.startsWith("1.20.1-"))
                    : newest(neo, v -> v.startsWith(neoPrefix(mc)));
            targets.add(new Target(mc, "Fabric", fabricGames.contains(mc) ? fabric : null));
            targets.add(new Target(mc, "Forge", newest(forge, v -> v.startsWith(mc + "-"))));
            targets.add(new Target(mc, "NeoForge", neoVersion));
        }
        for (Target target : targets) {
            File local = new File(jars, target.jarName());
            String[] asset = published.get(target.jarName());
            if (target.loaderVersion == null) continue;
            if (local.isFile()) {
                target.modSource = local.getPath();
            } else if (asset != null) {
                target.modSource = asset[0];
                target.modSha256 = asset[1];
            }
        }
        return targets;
    }

    /** NeoForge drops the leading "1." of old versions and pads missing parts with 0. */
    static String neoPrefix(String mc) {
        String[] p = mc.split("\\.");
        if (p[0].equals("1")) return p[1] + "." + (p.length > 2 ? p[2] : "0") + ".";
        return p[0] + "." + p[1] + "." + (p.length > 2 ? p[2] : "0") + ".";
    }

    private static List<String> mavenVersions(String root) throws IOException {
        List<String> versions = new ArrayList<>();
        Matcher matcher = Pattern.compile("<version>(.*?)</version>").matcher(text(root + "maven-metadata.xml"));
        while (matcher.find()) versions.add(matcher.group(1));
        return versions;
    }

    /** The highest matching version by numeric parts; a stable one beats a beta of the same number. */
    static String newest(List<String> versions, Predicate<String> filter) {
        return versions.stream().filter(filter).max(Core::compareVersions).orElse(null);
    }

    private static int compareVersions(String a, String b) {
        int[] x = numbers(a);
        int[] y = numbers(b);
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int d = Integer.compare(i < x.length ? x[i] : 0, i < y.length ? y[i] : 0);
            if (d != 0) return d;
        }
        return Boolean.compare(b.contains("beta"), a.contains("beta"));
    }

    private static int[] numbers(String version) {
        return Stream.of(version.split("\\D+")).filter(s -> !s.isEmpty()).mapToInt(Integer::parseInt).toArray();
    }

    /** Files in this project's releases, newest release first: name to URL and SHA-256. */
    private static Map<String, String[]> published() {
        Map<String, String[]> found = new HashMap<>();
        try {
            for (Object release : Json.list(Json.parse(
                    text("https://api.github.com/repos/" + REPOSITORY + "/releases?per_page=100")))) {
                if (Boolean.TRUE.equals(Json.object(release).get("draft"))) continue;
                for (Object item : Json.list(Json.object(release).get("assets"))) {
                    Map<String, Object> asset = Json.object(item);
                    Object digest = asset.get("digest");
                    String sha = digest instanceof String && ((String) digest).startsWith("sha256:")
                            ? ((String) digest).substring(7) : null;
                    found.putIfAbsent((String) asset.get("name"),
                            new String[] {(String) asset.get("browser_download_url"), sha});
                }
            }
        } catch (IOException e) {
            log.accept(Tr.t("No se ha podido consultar GitHub (%s); solo se usan los JAR que haya junto al instalador.",
                    "Could not reach GitHub (%s); only JARs next to the installer are used.", e.getMessage()));
        }
        payloadAsset = found.get(PAYLOAD);
        return found;
    }

    // ---- Machine ----

    static File defaultMinecraftDir() {
        String home = System.getProperty("user.home");
        if (WINDOWS) return new File(System.getenv("APPDATA"), ".minecraft");
        return MAC ? new File(home, "Library/Application Support/minecraft") : new File(home, ".minecraft");
    }

    private static File cacheDir() throws IOException {
        String home = System.getProperty("user.home");
        File root = WINDOWS ? new File(System.getenv("LOCALAPPDATA"))
                : new File(home, MAC ? "Library/Caches" : ".cache");
        File dir = new File(root, "RTXRemixInstaller");
        Files.createDirectories(dir.toPath());
        return dir;
    }

    static int totalRamGb() {
        try {
            Number bytes = (Number) ManagementFactory.getPlatformMBeanServer().getAttribute(
                    new ObjectName("java.lang:type=OperatingSystem"), "TotalPhysicalMemorySize");
            return (int) Math.round(bytes.doubleValue() / (1L << 30));
        } catch (Exception e) {
            return 8;
        }
    }

    /**
     * Half the machine, at most 16 GB. The RTX runtime, textures and terrain buffers live outside this
     * heap, so giving Minecraft nearly everything makes the system swap to disk.
     */
    static int recommendedRamGb(int total) {
        return Math.max(3, Math.min(16, (total + 1) / 2));
    }

    /** Installed memory; Windows reports slightly less than the sticks add up to. */
    static int maxRamGb(int total) {
        return Math.max(4, (total + 1) / 2 * 2);
    }

    static String describeThisGpu() {
        if (!WINDOWS) {
            return Tr.t("RTX solo funciona en Windows: aquí el mod está hecho para apagarse y verías Minecraft normal.",
                    "RTX only works on Windows: here the mod is made to switch itself off and you would see normal Minecraft.");
        }
        return describeGpu(output("powershell", "-NoProfile", "-NonInteractive", "-Command",
                "Get-CimInstance Win32_VideoController | ForEach-Object Name"));
    }

    /** The same families the mod's GpuSupport accepts; the mod itself decides at launch. */
    static String describeGpu(List<String> names) {
        String experimental = null;
        for (String name : names) {
            String upper = name.toUpperCase(Locale.ROOT);
            if (Pattern.compile("\\bRTX\\s*[3-9]0\\d0\\b").matcher(upper).find()) return name + Tr.t(": RTX completo.", ": full RTX.");
            if (Pattern.compile("\\bRX\\s*[6-9]\\d{3}\\b").matcher(upper).find()
                    || Pattern.compile("\\bARC\\b.*\\b[AB]\\d{2,3}M?\\b").matcher(upper).find()) {
                experimental = name;
            }
        }
        if (experimental != null) return experimental + Tr.t(": RTX en modo experimental, sin DLSS.", ": experimental RTX, without DLSS.");
        return (names.isEmpty() ? Tr.t("Gráfica desconocida", "Unknown graphics card") : names.get(0))
                + Tr.t(": puede no ser compatible; el mod se apagaría y verías Minecraft normal.",
                        ": may not be supported; the mod would switch itself off and you would see normal Minecraft.");
    }

    /** A command's non-empty output lines, or none when it cannot run. */
    private static List<String> output(String... command) {
        try {
            Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
            process.getOutputStream().close();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), Charset.defaultCharset()))) {
                return reader.lines().map(String::trim).filter(s -> !s.isEmpty()).collect(Collectors.toList());
            }
        } catch (IOException e) {
            return new ArrayList<>();
        }
    }

    private static boolean launcherRunning() {
        if (!WINDOWS) return !output("pgrep", "-f", "[Mm]inecraft.?[Ll]auncher").isEmpty();
        return output("tasklist", "/NH", "/FI", "IMAGENAME eq MinecraftLauncher.exe").stream()
                .anyMatch(line -> line.startsWith("MinecraftLauncher.exe"));
    }

    // ---- Install ----

    /** The launcher's profile files; refuses to go on when there are none or the launcher would undo the change. */
    private static List<File> profileFiles(File dir) throws IOException {
        List<File> profiles = Stream.of("launcher_profiles.json", "launcher_profiles_microsoft_store.json")
                .map(name -> new File(dir, name)).filter(File::isFile).collect(Collectors.toList());
        if (profiles.isEmpty()) {
            throw new InstallException(Tr.t("No encuentro el launcher de Minecraft en %s. Ábrelo una vez y vuelve a probar.",
                    "Minecraft's launcher was not found in %s. Open it once and try again.", dir));
        }
        if (dir.equals(defaultMinecraftDir().getAbsoluteFile()) && launcherRunning()) {
            throw new InstallException(Tr.t("Cierra el launcher de Minecraft: si está abierto, borra los perfiles nuevos al cerrarse.",
                    "Close Minecraft's launcher: while open, it discards new profiles when it exits."));
        }
        return profiles;
    }

    static void install(List<Target> targets, File minecraftDir, int ramGb, String javaArgs) throws IOException {
        File dir = minecraftDir.getAbsoluteFile();
        List<File> profiles = profileFiles(dir);
        if (dir.getUsableSpace() < SPACE_PER_TARGET * targets.size()) {
            throw new InstallException(Tr.t("Falta espacio en disco: hacen falta unos %s GB.",
                    "Not enough disk space: about %s GB are needed.", 2 * targets.size()));
        }
        int number = 0;
        for (Target target : targets) {
            if (target.modSource == null) throw new InstallException(Tr.t("Todavía no hay mod para %s.", "There is no mod for %s yet.", target.name()));
            log.accept(Tr.t("%s %s (%s de %s)", "%s %s (%s of %s)", target.minecraft, target.loader, ++number, targets.size()));
            File gameDir = new File(dir, "rtx-remix/" + target.name());
            File mods = new File(gameDir, "mods");
            Files.createDirectories(mods.toPath());
            String versionId = installLoader(target, dir, profiles);
            installMod(target, mods);
            if (target.loader.equals("Fabric")) installFabricApi(target, mods);
            for (File file : profiles) writeProfile(file, target, versionId, gameDir, ramGb, javaArgs);
            log.accept(Tr.t("Listo: perfil \"%s\"", "Done: profile \"%s\"", target.profileName()));
        }
    }

    private static String installLoader(Target target, File dir, List<File> profiles) throws IOException {
        File versions = new File(dir, "versions");
        Files.createDirectories(versions.toPath());
        if (target.loader.equals("Fabric")) {
            String id = "fabric-loader-" + target.loaderVersion + "-" + target.minecraft;
            String json = text(FABRIC_META + "loader/" + target.minecraft + "/" + target.loaderVersion + "/profile/json");
            File folder = new File(versions, id);
            Files.createDirectories(folder.toPath());
            write(new File(folder, id + ".json"), json);
            return id;
        }
        String installed = findLoader(versions, target);
        if (installed != null) return installed;
        boolean forgeNamed = target.loader.equals("Forge") || target.minecraft.equals("1.20.1");
        String root = target.loader.equals("Forge") ? FORGE : forgeNamed ? NEOFORGE_1_20_1 : NEOFORGE;
        String name = (forgeNamed ? "forge-" : "neoforge-") + target.loaderVersion + "-installer.jar";
        File jar = new File(cacheDir(), name);
        mavenFile(root + target.loaderVersion + "/" + name, jar);
        log.accept(Tr.t("Instalando %s %s (puede tardar unos minutos)", "Installing %s %s (this can take a few minutes)",
                target.loader, target.loaderVersion));
        // These installers write a "forge" or "NeoForge" profile of their own, over one the player
        // may already have, so the profile files are put back as they were.
        Map<File, byte[]> before = new HashMap<>();
        for (File file : profiles) before.put(file, Files.readAllBytes(file.toPath()));
        try {
            run(findJava(dir).getPath(), "-Djava.awt.headless=true", "-jar", jar.getPath(),
                    forgeNamed ? "--installClient" : "--install-client", dir.getPath());
        } finally {
            for (Map.Entry<File, byte[]> file : before.entrySet()) Files.write(file.getKey().toPath(), file.getValue());
        }
        installed = findLoader(versions, target);
        if (installed == null) {
            throw new InstallException(Tr.t("El instalador de %s terminó sin crear su versión.",
                    "The %s installer finished without creating its version.", target.loader));
        }
        return installed;
    }

    /** The launcher version that inherits this Minecraft and names this exact loader build. */
    private static String findLoader(File versions, Target target) throws IOException {
        String build = target.loaderVersion.startsWith(target.minecraft + "-")
                ? target.loaderVersion.substring(target.minecraft.length() + 1) : target.loaderVersion;
        String[] ids = versions.list();
        if (ids == null) return null;
        for (String id : ids) {
            File json = new File(versions, id + "/" + id + ".json");
            if (!id.toLowerCase(Locale.ROOT).contains("forge") || !id.endsWith("-" + build) || !json.isFile()) continue;
            if (target.minecraft.equals(Json.object(Json.parse(read(json))).get("inheritsFrom"))) return id;
        }
        return null;
    }

    private static void run(String... command) throws IOException {
        Process process = new ProcessBuilder(command).directory(cacheDir()).redirectErrorStream(true).start();
        process.getOutputStream().close();
        String output;
        try (InputStream in = process.getInputStream()) {
            output = new String(bytes(in), Charset.defaultCharset());
        }
        try {
            if (process.waitFor() == 0) return;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        throw new InstallException(Tr.t("Ha fallado una instalación externa:\n", "An external installer failed:\n")
                + output.substring(Math.max(0, output.length() - 600)));
    }

    /** Java 17 or newer: this one, the launcher's, an installed one, or a private copy of Temurin 21. */
    private static File findJava(File minecraftDir) throws IOException {
        File current = new File(System.getProperty("java.home"));
        if (javaMajor(current) >= 17) return javaIn(current);
        File own = new File(cacheDir(), "jre");
        List<File> roots = new ArrayList<>(Arrays.asList(new File(minecraftDir, "runtime"), own));
        if (WINDOWS) {
            roots.add(new File(System.getenv("LOCALAPPDATA"),
                    "Packages/Microsoft.4297127D64EC6_8wekyb3d8bbwe/LocalCache/Local/runtime"));
            roots.add(new File(System.getenv("ProgramFiles(x86)"), "Minecraft Launcher/runtime"));
            roots.add(new File(System.getenv("ProgramFiles"), "Eclipse Adoptium"));
            roots.add(new File(System.getenv("ProgramFiles"), "Java"));
        } else {
            roots.add(new File(MAC ? "/Library/Java/JavaVirtualMachines" : "/usr/lib/jvm"));
        }
        for (File root : roots) {
            File java = javaUnder(root);
            if (java != null) return java;
        }
        log.accept(Tr.t("No hay Java 17 o superior; descargo uno solo para el instalador",
                "No Java 17 or newer here; downloading one just for the installer"));
        boolean arm = System.getProperty("os.arch").equals("aarch64");
        Map<String, Object> asset = Json.object(Json.list(Json.parse(text(
                "https://api.adoptium.net/v3/assets/latest/21/hotspot?image_type=jre&vendor=eclipse&architecture="
                        + (arm ? "aarch64" : "x64") + "&os=" + (WINDOWS ? "windows" : MAC ? "mac" : "linux")))).get(0));
        Map<String, Object> archive = Json.object(Json.object(asset.get("binary")).get("package"));
        File file = new File(cacheDir(), (String) archive.get("name"));
        download((String) archive.get("link"), file, "SHA-256", (String) archive.get("checksum"));
        Files.createDirectories(own.toPath());
        if (WINDOWS) unzip(file, own);
        else run("tar", "-xzf", file.getPath(), "-C", own.getPath());
        file.delete();
        File java = javaUnder(own);
        if (java == null) throw new InstallException(Tr.t("No se ha podido preparar Java.", "Java could not be set up."));
        return java;
    }

    private static File javaIn(File home) {
        return new File(home, WINDOWS ? "bin/java.exe" : "bin/java");
    }

    /** The major version a Java home states in its release file, or 0. */
    private static int javaMajor(File home) throws IOException {
        File release = new File(home, "release");
        if (!release.isFile() || !javaIn(home).isFile()) return 0;
        Matcher matcher = Pattern.compile("JAVA_VERSION=\"(\\d+)").matcher(read(release));
        return matcher.find() ? Integer.parseInt(matcher.group(1)) : 0;
    }

    private static File javaUnder(File root) throws IOException {
        if (!root.isDirectory()) return null;
        List<Path> releases;
        try (Stream<Path> walk = Files.walk(root.toPath(), 7)) {
            releases = walk.filter(p -> p.endsWith("release")).collect(Collectors.toList());
        } catch (java.io.UncheckedIOException e) {
            return null; // a folder this user cannot read
        }
        File best = null;
        int bestMajor = 16;
        for (Path release : releases) {
            File home = release.getParent().toFile();
            int major = javaMajor(home);
            if (major > bestMajor) {
                best = javaIn(home);
                bestMajor = major;
            }
        }
        return best;
    }

    private static void unzip(File zip, File into) throws IOException {
        Path root = into.toPath().toAbsolutePath().normalize();
        try (ZipInputStream in = new ZipInputStream(new FileInputStream(zip))) {
            for (ZipEntry entry; (entry = in.getNextEntry()) != null; ) {
                Path path = root.resolve(entry.getName()).normalize();
                if (!path.startsWith(root)) throw new IOException(Tr.t("Ruta no válida en %s", "Invalid path in %s", zip.getName()));
                if (entry.isDirectory()) {
                    Files.createDirectories(path);
                } else {
                    Files.createDirectories(path.getParent());
                    Files.copy(in, path, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }

    /** Puts in the Fabric API build this very mod was made and tested with, which its own metadata names. */
    private static void installFabricApi(Target target, File mods) throws IOException {
        String version = null;
        try (ZipFile jar = new ZipFile(new File(mods, target.jarName()))) {
            Map<String, Object> depends = Json.object(Json.object(Json.parse(new String(
                    bytes(jar.getInputStream(jar.getEntry("fabric.mod.json"))), StandardCharsets.UTF_8))).get("depends"));
            // Fabric API called itself "fabric" until the middle of 2022.
            for (String id : new String[] {"fabric-api", "fabric"}) {
                if (version == null && depends.get(id) instanceof String) version = ((String) depends.get(id)).replace(">=", "").trim();
            }
        }
        if (version == null) throw new InstallException(Tr.t("El mod de %s no dice qué Fabric API necesita.",
                "The mod for %s does not say which Fabric API it needs.", target.name()));
        String name = "fabric-api-" + version + ".jar";
        File file = new File(mods, name);
        for (File old : files(mods, "fabric-api-")) {
            if (!old.equals(file)) Files.delete(old.toPath());
        }
        if (file.length() >= SHELL_BYTES) return;
        mavenFile(FABRIC_API + version + "/" + name, file);
        if (file.length() >= SHELL_BYTES) return;
        // For 1.18 to 1.19.1 Maven only has an empty shell of a few KB; the complete JAR is on Modrinth.
        for (Object item : Json.list(Json.parse(text("https://api.modrinth.com/v2/project/fabric-api/version")))) {
            Map<String, Object> release = Json.object(item);
            if (!version.equals(release.get("version_number"))) continue;
            Map<String, Object> full = Json.object(Json.list(release.get("files")).get(0));
            download((String) full.get("url"), file, "SHA-1", (String) Json.object(full.get("hashes")).get("sha1"));
            return;
        }
        Files.delete(file.toPath());
        throw new InstallException(Tr.t("No encuentro Fabric API %s.", "Fabric API %s was not found.", version));
    }

    /**
     * Takes out what {@link #install} and the mod put in: the profile, the mod, its Fabric API and the unpacked
     * runtime. Everything else in the game folder may be the player's (worlds, screenshots, settings, other
     * mods, edited lights), so it stays.
     */
    static void uninstall(List<Target> targets, File minecraftDir) throws IOException {
        File dir = minecraftDir.getAbsoluteFile();
        List<File> profiles = profileFiles(dir);
        for (Target target : targets) {
            for (File file : profiles) {
                Map<String, Object> root = Json.object(Json.parse(read(file)));
                if (root.get("profiles") != null && Json.object(root.get("profiles")).remove(target.profileKey()) != null) {
                    write(file, Json.write(root));
                }
            }
            File gameDir = new File(dir, "rtx-remix/" + target.name());
            File mods = new File(gameDir, "mods");
            for (String prefix : target.loader.equals("Fabric") ? new String[] {"RTX-Remix-", "fabric-api-"} : new String[] {"RTX-Remix-"}) {
                for (File jar : files(mods, prefix)) Files.delete(jar.toPath());
            }
            for (String name : new String[] {"remix-sdk", "remix-sdk.staging", "java.dxvk-cache", ".rtx-remix-version"}) {
                deleteTree(new File(gameDir, name).toPath());
            }
            log.accept(Tr.t("Desinstalada: %s", "Uninstalled: %s", target.name()));
        }
    }

    /** Deletes a folder without following links out of it. */
    private static void deleteTree(Path root) throws IOException {
        if (!Files.exists(root, LinkOption.NOFOLLOW_LINKS)) return;
        Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult preVisitDirectory(Path folder, BasicFileAttributes attributes) throws IOException {
                // A Windows junction looks like a folder; deleting it removes the link, not what it points to.
                if (!attributes.isOther()) return FileVisitResult.CONTINUE;
                Files.delete(folder);
                return FileVisitResult.SKIP_SUBTREE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path folder, IOException failure) throws IOException {
                if (failure != null) throw failure;
                Files.delete(folder);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    /** Whether this version already has the mod in {@code minecraftDir}. */
    static boolean installed(Target target, File minecraftDir) {
        return !files(new File(minecraftDir, "rtx-remix/" + target.name() + "/mods"), "RTX-Remix-").isEmpty();
    }

    /** Starts Minecraft's own launcher; false when it is not where it is normally installed. */
    static boolean openLauncher() {
        List<String> command = null;
        if (WINDOWS) {
            File classic = new File(String.valueOf(System.getenv("ProgramFiles(x86)")), "Minecraft Launcher/MinecraftLauncher.exe");
            if (new File(System.getenv("LOCALAPPDATA"), "Packages/" + STORE_LAUNCHER).isDirectory()) {
                command = Arrays.asList("explorer.exe", "shell:AppsFolder\\" + STORE_LAUNCHER + "!Minecraft");
            } else if (classic.isFile()) {
                command = Arrays.asList(classic.getPath());
            }
        } else {
            command = MAC ? Arrays.asList("open", "-a", "Minecraft") : Arrays.asList("minecraft-launcher");
        }
        try {
            if (command != null) new ProcessBuilder(command).start();
            return command != null;
        } catch (IOException e) {
            return false;
        }
    }

    private static void installMod(Target target, File mods) throws IOException {
        File source = new File(target.modSource);
        if (target.modSource.startsWith("https://")) {
            source = new File(cacheDir(), target.jarName());
            if (!matches(source, "SHA-256", target.modSha256)) {
                download(target.modSource, source, "SHA-256", target.modSha256);
            }
        }
        log.accept(Tr.t("Copiando el mod", "Copying the mod"));
        File staged = new File(mods, target.jarName() + ".new");
        if (source.length() >= FULL_JAR_BYTES) {
            Files.copy(source.toPath(), staged.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } else {
            JarParts.merge(source, payload(source.getAbsoluteFile().getParentFile()), staged);
        }
        // Exactly one copy of the mod: with two, the loader may refuse to start or pick the old one.
        for (String prefix : new String[] {"RTX-Remix-", "rtx-remix-renderer"}) {
            for (File old : files(mods, prefix)) Files.delete(old.toPath());
        }
        replace(staged, new File(mods, target.jarName()));
    }

    private static List<File> files(File dir, String prefix) {
        File[] found = dir.listFiles((d, name) -> name.startsWith(prefix) && name.endsWith(".jar"));
        return found == null ? new ArrayList<>() : Arrays.asList(found);
    }

    /** The native runtime every build shares, downloaded once. */
    private static File payload(File nextTo) throws IOException {
        File local = new File(nextTo, PAYLOAD);
        File cached = new File(cacheDir(), PAYLOAD);
        if (local.isFile() && !local.equals(cached)) return local;
        if (payloadAsset == null) throw new InstallException(Tr.t("Falta %s junto a los JAR.", "%s is missing next to the JARs.", PAYLOAD));
        if (!matches(cached, "SHA-256", payloadAsset[1])) {
            download(payloadAsset[0], cached, "SHA-256", payloadAsset[1]);
        }
        return cached;
    }

    /** Adds or updates this target's own profile; every other profile is left as it is. */
    private static void writeProfile(File file, Target target, String versionId, File gameDir, int ramGb,
            String javaArgs) throws IOException {
        String text = read(file);
        Map<String, Object> root = Json.object(Json.parse(text));
        Map<String, Object> profiles = Json.object(root.computeIfAbsent("profiles", k -> new LinkedHashMap<>()));
        String now = Instant.now().truncatedTo(ChronoUnit.MILLIS).toString();
        Map<String, Object> profile = Json.object(profiles.computeIfAbsent(
                target.profileKey(), k -> new LinkedHashMap<>()));
        profile.putIfAbsent("created", now);
        profile.putIfAbsent("icon", "Redstone_Block");
        profile.put("name", target.profileName());
        profile.put("type", "custom");
        profile.put("lastUsed", now);
        profile.put("lastVersionId", versionId);
        profile.put("gameDir", gameDir.getPath());
        profile.put("javaArgs", ("-Xmx" + ramGb + "G -Xms" + Math.min(2, ramGb) + "G " + javaArgs.trim()).trim());
        File backup = new File(file.getPath() + ".antes-de-rtx-remix");
        if (!backup.exists()) Files.copy(file.toPath(), backup.toPath());
        write(file, Json.write(root));
    }

    private static String read(File file) throws IOException {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    private static void write(File file, String text) throws IOException {
        File staged = new File(file.getPath() + ".new");
        Files.write(staged.toPath(), text.getBytes(StandardCharsets.UTF_8));
        replace(staged, file);
    }
}
