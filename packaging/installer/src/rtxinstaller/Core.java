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
import java.io.RandomAccessFile;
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
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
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
    private static Map<String, String[]> assets = new HashMap<>();
    private static Map<String, Object> fabricProfiles = new HashMap<>();
    private static final String INDEX = "https://github.com/" + REPOSITORY + "/releases/download/mods/index.json";
    /** The shared runtime once checked, so that its 470 MB are not hashed again for every version. */
    private static File checkedPayload;
    /** Has most of the third-party libraries, at the same path as in the loaders' own servers. */
    private static final String MAVEN_CENTRAL = "https://repo1.maven.org/maven2/";
    private static final int ATTEMPTS = 3;
    /** Names the Fabric API this installer put among the player's mods. */
    private static final String OUR_API = ".rtx-remix-fabric-api";
    private static final String FINISHED = "rtx-remix-installed";
    private static final int CONNECTIONS = 6;
    private static final long LARGE_BYTES = 32L << 20;

    /** One Minecraft version and loader pair, and whether a mod JAR exists for it. */
    static final class Target {
        final String minecraft;
        final String loader;
        /** Null when the loader does not exist for this version. */
        final String loaderVersion;
        /** A local path or https URL; null when there is no build yet. */
        String modSource;
        /** Published, but nobody has opened this build in the game yet. */
        boolean untested;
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

    /** A server that answered, but not with the file. */
    private static final class HttpException extends IOException {
        private static final long serialVersionUID = 1L;

        HttpException(int code, String host) {
            super("HTTP " + code + " " + host);
        }
    }

    private Core() {
    }

    /** What went wrong, in words the player can act on. */
    static String explain(Throwable e) {
        if (e instanceof InstallException) return e.getMessage();
        if (e instanceof java.net.UnknownHostException || e instanceof java.net.ConnectException || e instanceof java.net.NoRouteToHostException) {
            return Tr.t("No hay conexión con %s. Comprueba internet y vuelve a probar.", "No connection to %s. Check your internet and try again.", e.getMessage());
        }
        if (e instanceof java.net.SocketException || e instanceof java.net.SocketTimeoutException) {
            return Tr.t("La conexión se ha cortado. Pulsa Instalar otra vez: lo ya descargado no se pierde.",
                    "The connection dropped. Press Install again: what was downloaded is kept.");
        }
        if (e instanceof javax.net.ssl.SSLException) {
            return Tr.t("No se ha podido abrir una conexión segura. Suele ser un Java muy antiguo o un antivirus: instala Java 21 y vuelve a probar.",
                    "A secure connection could not be made. It is usually a very old Java or an antivirus: install Java 21 and try again.");
        }
        if (e instanceof java.nio.file.FileSystemException) {
            return Tr.t("Windows no deja escribir en %s. Cierra Minecraft y su launcher y vuelve a probar; si sigue, mira el antivirus.",
                    "The system does not allow writing to %s. Close Minecraft and its launcher and try again; if it goes on, check your antivirus.",
                    ((java.nio.file.FileSystemException) e).getFile());
        }
        if (e instanceof HttpException) {
            return Tr.t("Un servidor no responde bien ahora mismo (%s). Espera unos minutos y vuelve a probar.",
                    "A server is not answering properly right now (%s). Wait a few minutes and try again.", e.getMessage());
        }
        return Tr.t("No se ha podido terminar: %s", "Could not finish: %s", e);
    }

    // ---- Network ----

    private static HttpURLConnection open(String url) throws IOException {
        return open(url, null);
    }

    /** With a range such as {@code bytes=0-99}, the answer must be exactly that part. */
    private static HttpURLConnection open(String url, String range) throws IOException {
        if (!url.startsWith("https://")) throw new InstallException(Tr.t("Dirección no segura: %s", "Unsafe address: %s", url));
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setRequestProperty("User-Agent", "rtx-remix-installer/1.0");
        connection.setConnectTimeout(30_000);
        connection.setReadTimeout(60_000);
        if (range != null) connection.setRequestProperty("Range", range);
        try {
            connection.connect();
        } catch (java.net.UnknownHostException | java.net.ConnectException | java.net.NoRouteToHostException e) {
            throw new java.net.ConnectException(connection.getURL().getHost());
        }
        if (connection.getResponseCode() != (range == null ? 200 : 206)) {
            throw new HttpException(connection.getResponseCode(), connection.getURL().getHost());
        }
        return connection;
    }

    private static String text(String url) throws IOException {
        for (int attempt = 1; ; attempt++) {
            try (InputStream in = open(url).getInputStream()) {
                return new String(bytes(in), StandardCharsets.UTF_8);
            } catch (java.io.FileNotFoundException e) {
                throw e;
            } catch (IOException e) {
                if (attempt == ATTEMPTS) throw e;
            }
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
            if (total >= LARGE_BYTES) progress.accept((int) (done * 100 / total));
        }
        return done;
    }

    /**
     * Downloads beside the target, checks the hash when one is known, then moves the file into place.
     * If the original server keeps failing, a copy in this project's releases is used.
     */
    private static void download(String url, File file, String algorithm, String hash) throws IOException {
        try {
            downloadFrom(url, file, algorithm, hash);
        } catch (IOException e) {
            String[] copy = assets.get(file.getName());
            if (copy == null || copy[0].equals(url) || copy[1] == null) throw e;
            downloadFrom(copy[0], file, "SHA-256", copy[1]);
        }
    }

    private static void downloadFrom(String url, File file, String algorithm, String hash) throws IOException {
        log.accept(Tr.t("Descargando %s", "Downloading %s", file.getName()));
        File partial = new File(file.getPath() + ".part");
        for (int attempt = 1; ; attempt++) {
            try {
                HttpURLConnection connection = open(url);
                long total = connection.getContentLengthLong();
                if (attempt == 1 && total >= LARGE_BYTES && hash != null) {
                    connection.disconnect();
                    downloadInParts(connection.getURL().toString(), partial, total);
                } else {
                    try (InputStream in = connection.getInputStream(); OutputStream out = new FileOutputStream(partial)) {
                        long done = copy(in, out, total);
                        if (total > 0 && done != total) throw new InstallException(Tr.t("Descarga incompleta: %s", "Incomplete download: %s", file.getName()));
                    }
                }
                if (hash != null && !matches(partial, algorithm, hash)) {
                    partial.delete();
                    throw new InstallException(Tr.t("La descarga no coincide con su huella: %s", "The download does not match its checksum: %s", file.getName()));
                }
                break;
            } catch (IOException e) {
                if (attempt == ATTEMPTS) throw e;
            }
        }
        replace(partial, file);
    }

    /** One connection to GitHub is often much slower than the player's line; several fill it. */
    private static void downloadInParts(String url, File file, long total) throws IOException {
        java.util.concurrent.atomic.AtomicLong done = new java.util.concurrent.atomic.AtomicLong();
        try (RandomAccessFile out = new RandomAccessFile(file, "rw")) {
            out.setLength(total);
        }
        List<Callable<Void>> parts = new ArrayList<>();
        long size = (total + CONNECTIONS - 1) / CONNECTIONS;
        for (long from = 0; from < total; from += size) {
            long start = from;
            long end = Math.min(total, from + size);
            parts.add(() -> {
                try (InputStream in = open(url, "bytes=" + start + "-" + (end - 1)).getInputStream();
                     RandomAccessFile out = new RandomAccessFile(file, "rw")) {
                    out.seek(start);
                    byte[] buffer = new byte[1 << 17];
                    long left = end - start;
                    for (int read; left > 0 && (read = in.read(buffer, 0, (int) Math.min(buffer.length, left))) > 0; left -= read) {
                        out.write(buffer, 0, read);
                        progress.accept((int) (done.addAndGet(read) * 100 / total));
                    }
                    if (left > 0) throw new IOException("incomplete part");
                }
                return null;
            });
        }
        together(parts);
    }

    /** Runs the tasks at the same time and waits for all; the first failure is thrown. */
    private static void together(List<Callable<Void>> tasks) throws IOException {
        ExecutorService pool = Executors.newFixedThreadPool(CONNECTIONS, Core::daemon);
        try {
            List<Future<Void>> running = new ArrayList<>();
            for (Callable<Void> task : tasks) running.add(pool.submit(task));
            for (Future<Void> task : running) await(task);
        } finally {
            pool.shutdownNow();
        }
    }

    private static Thread daemon(Runnable task) {
        Thread thread = new Thread(task, "download");
        thread.setDaemon(true);
        return thread;
    }

    private static void await(Future<?> task) throws IOException {
        try {
            task.get();
        } catch (ExecutionException e) {
            if (e.getCause() instanceof IOException) throw (IOException) e.getCause();
            throw new IOException(e.getCause());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException(e);
        }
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
        String sha1;
        try {
            sha1 = text(url + ".sha1").trim().split("\\s")[0];
        } catch (IOException e) {
            String[] copy = assets.get(file.getName());
            if (copy == null || copy[1] == null) throw e;
            if (!matches(file, "SHA-256", copy[1])) downloadFrom(copy[0], file, "SHA-256", copy[1]);
            return;
        }
        if (!matches(file, "SHA-1", sha1)) download(url, file, "SHA-1", sha1);
    }

    // ---- Catalog ----

    /** Every release from 1.18 on, newest first, with the loaders that really exist for it. */
    static List<Target> catalog(File jars) throws IOException {
        List<Target> targets;
        try {
            targets = indexed();
        } catch (IOException | RuntimeException e) {
            log.accept(Tr.t("No se ha podido leer la lista del proyecto (%s); la busco en cada servidor",
                    "The project's list could not be read (%s); asking each server instead", e));
            targets = searched();
        }
        for (Target target : targets) {
            File local = new File(jars, target.jarName());
            String[] asset = assets.get(target.jarName());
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

    /**
     * The list published with the mods. It names the loader versions they were tested with, so a loader
     * released later cannot break an install, and one plain file has no request limit like GitHub's API.
     */
    private static List<Target> indexed() throws IOException {
        Map<String, Object> index = Json.object(Json.parse(text(INDEX)));
        Map<String, String[]> found = new HashMap<>();
        for (Map.Entry<String, Object> file : Json.object(index.get("files")).entrySet()) {
            found.put(file.getKey(), new String[] {
                    "https://github.com/" + REPOSITORY + "/releases/download/mods/" + file.getKey(), (String) file.getValue()});
        }
        List<Target> targets = new ArrayList<>();
        Set<Object> untested = index.get("untested") == null ? new HashSet<>() : new HashSet<>(Json.list(index.get("untested")));
        for (Object item : Json.list(index.get("versions"))) {
            Map<String, Object> version = Json.object(item);
            for (String loader : LOADERS) {
                Target target = new Target((String) version.get("minecraft"), loader, (String) version.get(loader));
                target.untested = untested.contains(target.minecraft + "-" + loader);
                targets.add(target);
            }
        }
        if (targets.isEmpty()) throw new IOException("empty index");
        fabricProfiles = Json.object(index.get("fabricProfiles"));
        assets = found;
        // The runtime is published under a new name each time, so the one in use never disappears.
        Object runtime = index.get("runtime");
        payloadAsset = found.get(runtime instanceof String ? (String) runtime : PAYLOAD);
        return targets;
    }

    private static List<Target> searched() throws IOException {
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
        assets = published();
        List<Target> targets = new ArrayList<>();
        for (String mc : versions) {
            String neoVersion = mc.equals("1.20.1")
                    ? newest(neoOld, v -> v.startsWith("1.20.1-"))
                    : newest(neo, v -> v.startsWith(neoPrefix(mc)));
            targets.add(new Target(mc, "Fabric", fabricGames.contains(mc) ? fabric : null));
            targets.add(new Target(mc, "Forge", newest(forge, v -> v.startsWith(mc + "-"))));
            targets.add(new Target(mc, "NeoForge", neoVersion));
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

    private static File localAppData() {
        String folder = System.getenv("LOCALAPPDATA");
        return folder != null ? new File(folder) : new File(System.getProperty("user.home"), "AppData/Local");
    }

    private static File cacheDir() throws IOException {
        String home = System.getProperty("user.home");
        File root = WINDOWS ? localAppData()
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
    private static List<File> officialProfiles(File dir) {
        return Stream.of("launcher_profiles.json", "launcher_profiles_microsoft_store.json")
                .map(name -> new File(dir, name)).filter(File::isFile).collect(Collectors.toList());
    }

    private static List<File> profileFiles(File dir) throws IOException {
        List<File> profiles = officialProfiles(dir);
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

    /**
     * The mod goes into the "mods" folder the player already uses, beside the other mods. With
     * {@code separate}, each version gets a game folder of its own, which only the official launcher knows.
     */
    static void install(List<Target> targets, File minecraftDir, int ramGb, String javaArgs, boolean separate) throws IOException {
        try (RandomAccessFile file = new RandomAccessFile(new File(cacheDir(), "installing.lock"), "rw");
             java.nio.channels.FileLock lock = file.getChannel().tryLock()) {
            if (lock == null) throw new InstallException(Tr.t("Ya hay otro instalador trabajando. Espera a que termine.",
                    "Another installer is already working. Wait until it finishes."));
            installAll(targets, minecraftDir, ramGb, javaArgs, separate);
        }
    }

    private static void installAll(List<Target> targets, File minecraftDir, int ramGb, String javaArgs, boolean separate) throws IOException {
        movedMods.clear();
        File chosen = minecraftDir.getAbsoluteFile();
        boolean official = !otherLauncher(chosen);
        boolean own = separate && official;
        File dir = official ? chosen : gameFolder(chosen);
        String[] content = dir.list();
        // An instance has its loader already; a folder with "versions", or a new empty one, needs it too.
        boolean needsLoader = official || content == null || content.length == 0 || new File(dir, "versions").isDirectory();
        if (!own && targets.size() != 1) {
            throw new InstallException(Tr.t("La carpeta \"mods\" solo sirve para una versión a la vez. Marca una sola.",
                    "The \"mods\" folder works for one version at a time. Tick just one."));
        }
        List<File> profiles = official ? profileFiles(dir) : new ArrayList<>();
        for (File file : profiles) replaceIfBroken(file);
        if (dir.getUsableSpace() < SPACE_PER_TARGET * targets.size() || cacheDir().getUsableSpace() < 1L << 30) {
            throw new InstallException(Tr.t("Falta espacio en disco: hacen falta unos %s GB.",
                    "Not enough disk space: about %s GB are needed.", 2 * targets.size()));
        }
        for (Target target : targets) {
            if (target.modSource == null) throw new InstallException(Tr.t("Todavía no hay mod para %s.", "There is no mod for %s yet.", target.name()));
        }
        // The mods download while the loaders install.
        ExecutorService background = Executors.newSingleThreadExecutor(Core::daemon);
        Future<Void> modFiles = background.submit(() -> {
            for (Target target : targets) {
                File source = modFile(target);
                if (source.length() < FULL_JAR_BYTES) payload(source.getAbsoluteFile().getParentFile());
            }
            return null;
        });
        background.shutdown();
        int number = 0;
        for (Target target : targets) {
            log.accept(Tr.t("%s %s (%s de %s)", "%s %s (%s of %s)", target.minecraft, target.loader, ++number, targets.size()));
            File gameDir = own ? new File(dir, "rtx-remix/" + target.name()) : dir;
            File mods = new File(gameDir, "mods");
            Files.createDirectories(mods.toPath());
            String versionId = !needsLoader ? null : official ? installLoader(target, dir, profiles) : installLoaderAlone(target, dir);
            await(modFiles);
            if (!own) forgetOtherVersions(dir, target);
            installMod(target, mods);
            installMaterials(target, gameDir);
            List<String> moved = Conflicts.setAside(mods);
            if (!moved.isEmpty()) {
                movedMods.addAll(moved);
                log.accept(Tr.t("Apartados porque chocan con RTX Remix (están en %s): %s", "Set aside because they conflict with RTX Remix (they are in %s): %s",
                        new File(gameDir, Conflicts.ASIDE), String.join(", ", moved)));
            }
            if (!own && versionId != null) nameVersion(target, dir, versionId);
            if (target.loader.equals("Fabric")) {
                if (!own) movedMods.addAll(Conflicts.setAsideOldFabricApi(mods, target.minecraft));
                // The Fabric API already there may be the one the other mods need.
                if (own || files(mods, "fabric-api").isEmpty()) {
                    installFabricApi(target, mods);
                    if (!own) Files.write(new File(dir, OUR_API).toPath(), files(mods, "fabric-api-").get(0).getName().getBytes(StandardCharsets.UTF_8));
                }
            }
            if (needsOwnWindow(target)) {
                Path config = new File(gameDir, "config/fml.toml").toPath();
                Files.createDirectories(config.getParent());
                String old = Files.isRegularFile(config) ? new String(Files.readAllBytes(config), StandardCharsets.UTF_8) : "";
                Files.write(config, withoutEarlyWindow(old).getBytes(StandardCharsets.UTF_8));
            }
            for (File file : profiles) writeProfile(file, target, versionId, gameDir, ramGb, javaArgs);
            log.accept(!own ? whatToChoose(target, dir)
                    : Tr.t("Listo: perfil \"%s\"", "Done: profile \"%s\"", target.profileName()));
        }
    }

    /**
     * NeoForge's loading window in these versions asks for OpenGL 3.2 or 3.3 and Minecraft keeps it, but
     * the mod needs 4.4. Without that window, the mod opens Minecraft's own with 4.6.
     */
    private static boolean needsOwnWindow(Target target) {
        return target.loader.equals("NeoForge") && compareVersions(target.minecraft, "1.21.6") >= 0
                && compareVersions(target.minecraft, "26.2") <= 0;
    }

    static String withoutEarlyWindow(String toml) {
        String line = "earlyWindowControl = false";
        java.util.regex.Matcher set = Pattern.compile("(?m)^[ \\t]*earlyWindowControl[ \\t]*=.*$").matcher(toml);
        return set.find() ? set.replaceAll(line) : line + "\n" + toml;
    }

    private static File namedVersion(Target target, File dir) {
        String id = "RTX-Remix-" + target.name();
        return new File(dir, "versions/" + id + "/" + id + ".json");
    }

    /** The loader's version again, under a name the player will recognise in any launcher's list. */
    private static void nameVersion(Target target, File dir, String versionId) throws IOException {
        Map<String, Object> version = Json.object(Json.parse(read(new File(dir, "versions/" + versionId + "/" + versionId + ".json"))));
        File named = namedVersion(target, dir);
        version.put("id", named.getParentFile().getName());
        Files.createDirectories(named.getParentFile().toPath());
        write(named, Json.write(version));
    }

    /** What to pick in a launcher that does not read the official profiles. */
    static String whatToChoose(Target target, File minecraftDir) {
        boolean official = !otherLauncher(minecraftDir);
        File named = namedVersion(target, official ? minecraftDir : gameFolder(minecraftDir));
        String id = named.getParentFile().getName();
        if (!named.isFile()) {
            return Tr.t("Instalado en tu instancia. Tiene que usar Minecraft %s con %s %s.", "Installed in your instance. It must use Minecraft %s with %s %s.",
                    target.minecraft, target.loader, target.loaderVersion);
        }
        return official ? Tr.t("Instalado en tu carpeta \"mods\". Elige el perfil \"%s\" (en otros launchers, la versión %s).",
                "Installed in your \"mods\" folder. Choose the \"%s\" profile (in other launchers, the version %s).", target.profileName(), id)
                : Tr.t("Instalado. En tu launcher elige la versión \"%s\".", "Installed. In your launcher, choose the version \"%s\".", id);
    }

    /** One "mods" folder holds one version of the mod, so the profile of the one being replaced goes too. */
    private static void forgetOtherVersions(File dir, Target target) throws IOException {
        for (File jar : files(new File(dir, "mods"), "RTX-Remix-")) {
            if (jar.getName().equals(target.jarName())) continue;
            forget(dir, jar.getName().replaceAll("^RTX-Remix-|\\.jar$", ""));
            removeOurFabricApi(dir);
        }
    }

    /** Fabric API goes with the mod only if this installer brought it. */
    private static void removeOurFabricApi(File gameDir) throws IOException {
        Path note = new File(gameDir, OUR_API).toPath();
        if (!Files.isRegularFile(note)) return;
        String name = new String(Files.readAllBytes(note), StandardCharsets.UTF_8).trim();
        for (File jar : files(new File(gameDir, "mods"), "fabric-api-")) if (jar.getName().equals(name)) Files.delete(jar.toPath());
        Files.delete(note);
    }

    /** Takes a version's profile and its named launcher entry away. */
    private static void forget(File dir, String name) throws IOException {
        String key = "rtx-remix-" + name.toLowerCase(Locale.ROOT);
        for (File file : officialProfiles(dir)) {
            Map<String, Object> root = Json.object(Json.parse(read(file)));
            if (root.get("profiles") != null && Json.object(root.get("profiles")).remove(key) != null) write(file, Json.write(root));
        }
        deleteTree(new File(dir, "versions/RTX-Remix-" + name).toPath());
    }

    /** Whether installs bring NVIDIA's materials pack; unticking it takes the pack out. */
    static boolean materials = true;

    static boolean hasMaterials() {
        return assets.keySet().stream().anyMatch(file -> Materials.NAME.matcher(file).matches());
    }

    private static void installMaterials(Target target, File gameDir) throws IOException {
        if (!materials) {
            Materials.remove(gameDir);
            return;
        }
        String name = assets.keySet().stream().filter(file -> Materials.NAME.matcher(file).matches()).max(Core::compareVersions).orElse(null);
        if (name == null) return;
        String[] asset = assets.get(name);
        File pack = new File(cacheDir(), name);
        if (!matches(pack, "SHA-256", asset[1])) download(asset[0], pack, "SHA-256", asset[1]);
        Materials.install(pack, name, gameDir, target.loader);
    }

    /** The mods the last install set aside. */
    static final List<String> movedMods = new ArrayList<>();

    /** The game folders where mods were set aside and can be put back. */
    static List<File> undoable(List<Target> targets, File minecraftDir) {
        File dir = minecraftDir.getAbsoluteFile();
        List<File> folders = new ArrayList<>();
        folders.add(otherLauncher(dir) ? gameFolder(dir) : dir);
        for (Target target : targets) folders.add(new File(dir, "rtx-remix/" + target.name()));
        folders.removeIf(folder -> Conflicts.waiting(folder).isEmpty());
        return folders;
    }

    /** Puts the mods set aside back and takes RTX Remix out, since both cannot run together. */
    static void undo(List<File> folders) throws IOException {
        for (File folder : folders) {
            for (File jar : files(new File(folder, "mods"), "RTX-Remix-")) {
                Files.delete(jar.toPath());
                forget(folder, jar.getName().replaceAll("^RTX-Remix-|\\.jar$", ""));
            }
            Materials.remove(folder);
            removeOurFabricApi(folder);
            Conflicts.restore(folder);
            log.accept(Tr.t("Devueltos los mods de %s", "Mods put back in %s", folder));
        }
    }

    /** A game folder without the official launcher's profiles: an instance of some other launcher. */
    static boolean otherLauncher(File dir) {
        return dir.isDirectory() && officialProfiles(dir).isEmpty();
    }

    /** Some launchers keep the game's files one folder inside the instance. */
    private static File gameFolder(File dir) {
        for (String inside : new String[] {".minecraft", "minecraft"}) {
            File folder = new File(dir, inside);
            if (folder.isDirectory()) return folder;
        }
        return dir;
    }

    /** Forge's installer refuses a folder without the official profile file, so it gets an empty one meanwhile. */
    private static String installLoaderAlone(Target target, File dir) throws IOException {
        File profile = new File(dir, "launcher_profiles.json");
        write(profile, "{\"profiles\":{}}");
        try {
            return installLoader(target, dir, new ArrayList<>());
        } finally {
            Files.deleteIfExists(profile.toPath());
        }
    }

    private static String installLoader(Target target, File dir, List<File> profiles) throws IOException {
        File versions = new File(dir, "versions");
        Files.createDirectories(versions.toPath());
        if (target.loader.equals("Fabric")) {
            String id = "fabric-loader-" + target.loaderVersion + "-" + target.minecraft;
            Object known = fabricProfiles.get(target.minecraft);
            String json = known instanceof String ? (String) known
                    : text(FABRIC_META + "loader/" + target.minecraft + "/" + target.loaderVersion + "/profile/json");
            File folder = new File(versions, id);
            Files.createDirectories(folder.toPath());
            write(new File(folder, id + ".json"), json);
            return id;
        }
        String installed = findLoader(versions, target);
        // A loader's installer writes its version before it finishes, so only this mark says it did.
        if (installed != null && new File(versions, installed + "/" + FINISHED).isFile()) return installed;
        boolean forgeNamed = target.loader.equals("Forge") || target.minecraft.equals("1.20.1");
        String root = target.loader.equals("Forge") ? FORGE : forgeNamed ? NEOFORGE_1_20_1 : NEOFORGE;
        String name = (forgeNamed ? "forge-" : "neoforge-") + target.loaderVersion + "-installer.jar";
        File jar = new File(cacheDir(), name);
        mavenFile(root + target.loaderVersion + "/" + name, jar);
        log.accept(Tr.t("Instalando %s %s (puede tardar unos minutos)", "Installing %s %s (this can take a few minutes)",
                target.loader, target.loaderVersion));
        fetchLibraries(jar, new File(dir, "libraries"));
        // These installers write a "forge" or "NeoForge" profile of their own, over one the player
        // may already have, so the profile files are put back as they were.
        Map<File, byte[]> before = new HashMap<>();
        for (File file : profiles) before.put(file, Files.readAllBytes(file.toPath()));
        try {
            String java = findJava(dir).getPath();
            for (int attempt = 1; ; attempt++) {
                try {
                    run(target.loader, java, "-Djava.awt.headless=true", "-Djava.net.useSystemProxies=true", "-jar", jar.getPath(),
                            forgeNamed ? "--installClient" : "--install-client", dir.getPath());
                    break;
                } catch (InstallException e) {
                    if (attempt == ATTEMPTS) throw e;
                    log.accept(Tr.t("No ha terminado bien; lo intento otra vez (%s de %s)", "It did not finish; trying again (%s of %s)",
                            attempt + 1, ATTEMPTS));
                }
            }
        } finally {
            for (Map.Entry<File, byte[]> file : before.entrySet()) Files.write(file.getKey().toPath(), file.getValue());
        }
        installed = findLoader(versions, target);
        if (installed == null) {
            throw new InstallException(Tr.t("El instalador de %s terminó sin crear su versión.",
                    "The %s installer finished without creating its version.", target.loader));
        }
        Files.write(new File(versions, installed + "/" + FINISHED).toPath(), new byte[0]);
        return installed;
    }

    /** The launcher version that inherits this Minecraft and names this exact loader build. */
    /**
     * The loader's installer fetches its libraries one by one and gives up on a slow server, so they are
     * put in place first: several at once, with retries and, for Forge's own, a copy in this project's
     * releases. The installer keeps a file with the right SHA-1. One still missing is left to it.
     */
    private static void fetchLibraries(File installer, File libraries) throws IOException {
        Map<File, String[]> wanted = new LinkedHashMap<>();
        try (ZipFile zip = new ZipFile(installer)) {
            for (String name : new String[] {"version.json", "install_profile.json"}) {
                ZipEntry entry = zip.getEntry(name);
                if (entry == null) continue;
                Object list = Json.object(Json.parse(new String(bytes(zip.getInputStream(entry)), StandardCharsets.UTF_8))).get("libraries");
                if (list == null) continue;
                for (Object item : Json.list(list)) {
                    Object downloads = Json.object(item).get("downloads");
                    Object artifact = downloads == null ? null : Json.object(downloads).get("artifact");
                    if (artifact == null) continue;
                    Map<String, Object> a = Json.object(artifact);
                    if (!(a.get("path") instanceof String) || !(a.get("url") instanceof String) || !(a.get("sha1") instanceof String)
                            || !((String) a.get("url")).startsWith("https://")) continue;
                    Path path = libraries.toPath().resolve((String) a.get("path")).normalize();
                    if (path.startsWith(libraries.toPath())) wanted.put(path.toFile(), new String[] {(String) a.get("url"), (String) a.get("sha1")});
                }
            }
        }
        List<Callable<Void>> tasks = new ArrayList<>();
        for (Map.Entry<File, String[]> library : wanted.entrySet()) {
            File file = library.getKey();
            String sha1 = library.getValue()[1];
            tasks.add(() -> {
                if (matches(file, "SHA-1", sha1)) return null;
                Files.createDirectories(file.getParentFile().toPath());
                String[] copy = assets.get(file.getName());
                String path = libraries.toPath().relativize(file.toPath()).toString().replace('\\', '/');
                for (String url : new String[] {copy != null ? copy[0] : null, library.getValue()[0], MAVEN_CENTRAL + path}) {
                    if (url == null) continue;
                    try {
                        downloadFrom(url, file, "SHA-1", sha1);
                        return null;
                    } catch (IOException e) {
                        log.accept(file.getName() + ": " + e);
                    }
                }
                return null;
            });
        }
        together(tasks);
    }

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

    private static void run(String name, String... command) throws IOException {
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
        log.accept(output);
        throw new InstallException(Tr.t("La instalación de %s no ha terminado. Suele ser su servidor o la conexión: espera un poco y pulsa Instalar otra vez. "
                        + "Lo ya descargado no se pierde. El motivo está en Detalles.",
                "Installing %s did not finish. It is usually its server or the connection: wait a little and press Install again. "
                        + "What was downloaded is kept. The reason is under Details.", name));
    }

    /** Java 17 or newer: this one, the launcher's, an installed one, or a private copy of Temurin 21. */
    private static File findJava(File minecraftDir) throws IOException {
        File current = new File(System.getProperty("java.home"));
        if (javaMajor(current) >= 17) return javaIn(current);
        File own = new File(cacheDir(), "jre");
        List<File> roots = new ArrayList<>(Arrays.asList(new File(minecraftDir, "runtime"), own));
        if (WINDOWS) {
            roots.add(new File(localAppData(),
                    "Packages/Microsoft.4297127D64EC6_8wekyb3d8bbwe/LocalCache/Local/runtime"));
            for (String variable : new String[] {"ProgramFiles(x86)", "ProgramFiles"}) {
                String programs = System.getenv(variable);
                if (programs == null) continue;
                for (String folder : new String[] {"Minecraft Launcher/runtime", "Eclipse Adoptium", "Java"}) {
                    roots.add(new File(programs, folder));
                }
            }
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
        else run("tar", "tar", "-xzf", file.getPath(), "-C", own.getPath());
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
        String kept = saveFabricApi(target, mods);
        for (File old : files(mods, "fabric-api-")) {
            if (!old.getName().equals(kept)) Files.delete(old.toPath());
        }
    }

    /** Puts the Fabric API this mod's JAR asks for beside it, and leaves every other file alone. */
    private static String saveFabricApi(Target target, File mods) throws IOException {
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
        if (file.length() >= SHELL_BYTES) return name;
        mavenFile(FABRIC_API + version + "/" + name, file);
        if (file.length() >= SHELL_BYTES) return name;
        // For 1.18 to 1.19.1 Maven only has an empty shell of a few KB; the complete JAR is on Modrinth.
        for (Object item : Json.list(Json.parse(text("https://api.modrinth.com/v2/project/fabric-api/version")))) {
            Map<String, Object> release = Json.object(item);
            if (!version.equals(release.get("version_number"))) continue;
            Map<String, Object> full = Json.object(Json.list(release.get("files")).get(0));
            download((String) full.get("url"), file, "SHA-1", (String) Json.object(full.get("hashes")).get("sha1"));
            return name;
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
        File chosen = minecraftDir.getAbsoluteFile();
        boolean official = !otherLauncher(chosen);
        File dir = official ? chosen : gameFolder(chosen);
        if (official) profileFiles(dir);
        for (Target target : targets) {
            forget(dir, target.name());
            File own = new File(dir, "rtx-remix/" + target.name());
            if (own.isDirectory()) {
                if (target.loader.equals("Fabric")) for (File jar : files(new File(own, "mods"), "fabric-api-")) Files.delete(jar.toPath());
                removeMod(own);
            }
            if (new File(dir, "mods/" + target.jarName()).isFile()) removeMod(dir);
            log.accept(Tr.t("Desinstalada: %s", "Uninstalled: %s", target.name()));
        }
    }

    /** Everything the mod put in a game folder, and back in place what it had set aside. */
    private static void removeMod(File gameDir) throws IOException {
        for (File jar : files(new File(gameDir, "mods"), "RTX-Remix-")) Files.delete(jar.toPath());
        Materials.remove(gameDir);
        for (String name : new String[] {"remix-sdk", "remix-sdk.staging", "java.dxvk-cache", ".rtx-remix-version"}) {
            deleteTree(new File(gameDir, name).toPath());
        }
        removeOurFabricApi(gameDir);
        Conflicts.restore(gameDir);
    }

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
        File dir = otherLauncher(minecraftDir) ? gameFolder(minecraftDir) : minecraftDir;
        return new File(dir, "mods/" + target.jarName()).isFile()
                || !files(new File(dir, "rtx-remix/" + target.name() + "/mods"), "RTX-Remix-").isEmpty();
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

    private static File modFile(Target target) throws IOException {
        if (!target.modSource.startsWith("https://")) return new File(target.modSource);
        File file = new File(cacheDir(), target.jarName());
        if (!matches(file, "SHA-256", target.modSha256)) download(target.modSource, file, "SHA-256", target.modSha256);
        return file;
    }

    /** The complete mod as one JAR, beside its final place so that a failure leaves nothing half written there. */
    private static File stage(Target target, File folder) throws IOException {
        File source = modFile(target);
        File staged = new File(folder, target.jarName() + ".new");
        if (source.length() >= FULL_JAR_BYTES) {
            Files.copy(source.toPath(), staged.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } else {
            JarParts.merge(source, payload(source.getAbsoluteFile().getParentFile()), staged);
        }
        return staged;
    }

    static File downloads() {
        File home = new File(System.getProperty("user.home"));
        File folder = new File(home, "Downloads");
        return folder.isDirectory() ? folder : home;
    }

    /** Saves the mod for a player who puts mods in place by hand, and says what else it needs. */
    static String saveJar(Target target, File folder) throws IOException {
        if (folder.getUsableSpace() < 1L << 30) {
            throw new InstallException(Tr.t("Falta espacio en %s: hace falta 1 GB.", "Not enough space in %s: 1 GB is needed.", folder));
        }
        Files.createDirectories(folder.toPath());
        log.accept(Tr.t("Preparando %s", "Preparing %s", target.jarName()));
        replace(stage(target, folder), new File(folder, target.jarName()));
        String text = Tr.t("Guardado en %s. Necesita Minecraft %s con %s %s", "Saved in %s. It needs Minecraft %s with %s %s",
                folder.getName(), target.minecraft, target.loader, target.loaderVersion);
        if (target.loader.equals("Fabric")) {
            saveFabricApi(target, folder);
            text += Tr.t(" y la Fabric API que he guardado al lado", " and the Fabric API saved beside it");
        }
        if (needsOwnWindow(target)) {
            text += Tr.t(". En config/fml.toml pon earlyWindowControl = false", ". In config/fml.toml, set earlyWindowControl = false");
        }
        text += Tr.t(". Quita Sodium e Iris de esa carpeta de mods: con ellos el juego se cierra", ". Take Sodium and Iris out of that mods folder: the game closes with them");
        log.accept(text + ".");
        return text + ".";
    }

    private static void installMod(Target target, File mods) throws IOException {
        log.accept(Tr.t("Copiando el mod", "Copying the mod"));
        File staged = stage(target, mods);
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
        if (cached.equals(checkedPayload) && cached.isFile()) return cached;
        if (!matches(cached, "SHA-256", payloadAsset[1])) {
            download(payloadAsset[0], cached, "SHA-256", payloadAsset[1]);
        }
        checkedPayload = cached;
        return cached;
    }

    /** Adds or updates this target's own profile; every other profile is left as it is. */
    /** The launcher ignores a damaged profile file too; it is kept aside and a new one started. */
    private static void replaceIfBroken(File file) throws IOException {
        try {
            Object profiles = Json.object(Json.parse(read(file))).get("profiles");
            if (profiles != null) Json.object(profiles);
        } catch (RuntimeException e) {
            File aside = new File(file.getPath() + ".damaged-" + System.currentTimeMillis());
            replace(file, aside);
            write(file, "{\"profiles\":{}}");
            log.accept(Tr.t("El fichero de perfiles del launcher estaba dañado; lo he guardado como %s", "The launcher's profile file was damaged; it was kept as %s", aside.getName()));
        }
    }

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
