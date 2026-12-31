package rtxinstaller;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Mods that replace Minecraft's renderer, as this one does: they are set aside, never deleted. */
final class Conflicts {
    /** Beside "mods", where no loader looks. */
    static final String ASIDE = "mods-set-aside-by-rtx-remix";

    private static final Set<String> IDS = new HashSet<>(Arrays.asList(
            "sodium", "embeddium", "rubidium", "magnesium", "iris", "oculus", "optifabric", "optifine",
            "indium", "canvas", "nvidium", "vulkanmod"));
    private static final Pattern TOML_ID = Pattern.compile("(?m)^\\s*modId\\s*=\\s*[\"']([^\"']+)[\"']");
    private static final Pattern TOML_OPTIONAL = Pattern.compile("(?m)^\\s*(mandatory\\s*=\\s*false|type\\s*=\\s*[\"'](?!required))");

    private Conflicts() {
    }

    /** What a JAR says about itself. */
    private static final class Mod {
        final Set<String> ids = new HashSet<>();
        final Set<String> needs = new HashSet<>();
    }

    /** Moves the conflicting mods, and those that cannot start without them, out of {@code mods}. */
    static List<String> setAside(File mods) throws IOException {
        List<File> jars = jars(mods);
        List<Mod> all = new ArrayList<>();
        for (File jar : jars) all.add(read(jar));
        Set<String> gone = new HashSet<>(IDS);
        Set<File> moving = new HashSet<>();
        for (boolean more = true; more; ) {
            more = false;
            for (int i = 0; i < jars.size(); i++) {
                Mod mod = all.get(i);
                boolean conflicts = mod.ids.stream().anyMatch(IDS::contains);
                if (!conflicts && (mod.needs.stream().noneMatch(gone::contains) || provided(mod, all, moving, jars))) continue;
                if (moving.add(jars.get(i))) {
                    gone.addAll(mod.ids);
                    more = true;
                }
            }
        }
        return move(mods, jars.stream().filter(moving::contains).collect(java.util.stream.Collectors.toList()));
    }

    /** Fabric API names the Minecraft it is for after a plus sign; one for another version stops the game. */
    static List<String> setAsideOldFabricApi(File mods, String minecraft) throws IOException {
        List<File> old = new ArrayList<>();
        for (File jar : jars(mods)) {
            Matcher name = Pattern.compile("fabric-api-.*\\+(\\d[\\d.]*)\\.jar").matcher(jar.getName());
            if (name.matches() && !name.group(1).equals(minecraft) && !minecraft.startsWith(name.group(1) + ".")) old.add(jar);
        }
        return move(mods, old);
    }

    private static List<String> move(File mods, List<File> jars) throws IOException {
        List<String> names = new ArrayList<>();
        File aside = new File(mods.getParentFile(), ASIDE);
        for (File jar : jars) {
            Files.createDirectories(aside.toPath());
            Files.move(jar.toPath(), free(aside, jar.getName()).toPath());
            names.add(jar.getName());
        }
        return names;
    }

    /** Whether everything this mod needs is still in a JAR that stays. */
    private static boolean provided(Mod mod, List<Mod> all, Set<File> moving, List<File> jars) {
        Set<String> staying = new HashSet<>();
        for (int i = 0; i < jars.size(); i++) {
            if (!moving.contains(jars.get(i)) && all.get(i).ids.stream().noneMatch(IDS::contains)) staying.addAll(all.get(i).ids);
        }
        // Only what this installer took away counts; a mod already missing is not its business.
        Set<String> present = new HashSet<>();
        for (Mod other : all) present.addAll(other.ids);
        return mod.needs.stream().filter(present::contains).allMatch(staying::contains);
    }

    static List<String> waiting(File gameDir) {
        List<String> names = new ArrayList<>();
        for (File jar : jars(new File(gameDir, ASIDE))) names.add(jar.getName());
        return names;
    }

    /** Puts every mod back. RTX Remix must be out of the folder first. */
    static void restore(File gameDir) throws IOException {
        File aside = new File(gameDir, ASIDE);
        File mods = new File(gameDir, "mods");
        for (File jar : jars(aside)) Files.move(jar.toPath(), free(mods, jar.getName()).toPath());
        String[] left = aside.list();
        if (left != null && left.length == 0) Files.delete(aside.toPath());
    }

    /** Never over a file that is already there. */
    private static File free(File folder, String name) {
        File file = new File(folder, name);
        for (int i = 2; file.exists(); i++) file = new File(folder, name.substring(0, name.length() - 4) + "-" + i + ".jar");
        return file;
    }

    private static List<File> jars(File folder) {
        File[] found = folder.listFiles((d, name) -> name.toLowerCase(Locale.ROOT).endsWith(".jar"));
        if (found == null) return new ArrayList<>();
        Arrays.sort(found);
        return Arrays.asList(found);
    }

    private static Mod read(File jar) {
        Mod mod = new Mod();
        if (jar.getName().toLowerCase(Locale.ROOT).startsWith("optifine")) mod.ids.add("optifine");
        try (ZipFile zip = new ZipFile(jar)) {
            String fabric = text(zip, "fabric.mod.json");
            if (fabric != null) {
                Map<String, Object> root = Json.object(Json.parse(fabric));
                mod.ids.add(String.valueOf(root.get("id")));
                if (root.get("provides") != null) for (Object id : Json.list(root.get("provides"))) mod.ids.add(String.valueOf(id));
                if (root.get("depends") != null) mod.needs.addAll(Json.object(root.get("depends")).keySet());
            }
            for (String name : new String[] {"META-INF/mods.toml", "META-INF/neoforge.mods.toml"}) {
                String toml = text(zip, name);
                if (toml != null) readToml(toml, mod);
            }
        } catch (IOException | RuntimeException e) {
            // Not a mod this can read: it stays where it is.
            Core.log.accept(jar.getName() + ": " + e);
        }
        return mod;
    }

    private static void readToml(String toml, Mod mod) {
        for (String block : toml.replaceAll("(?m)^\\s*#.*$", "").split("(?m)^\\s*(?=\\[\\[)")) {
            Matcher id = TOML_ID.matcher(block);
            if (!id.find()) continue;
            if (block.startsWith("[[mods]]")) mod.ids.add(id.group(1));
            else if (block.startsWith("[[dependencies") && !TOML_OPTIONAL.matcher(block).find()) mod.needs.add(id.group(1));
        }
    }

    private static String text(ZipFile zip, String name) throws IOException {
        ZipEntry entry = zip.getEntry(name);
        if (entry == null) return null;
        try (InputStream in = zip.getInputStream(entry)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            for (int read; (read = in.read(buffer)) > 0; ) out.write(buffer, 0, read);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
