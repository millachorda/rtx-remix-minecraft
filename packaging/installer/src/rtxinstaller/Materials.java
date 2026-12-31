package rtxinstaller;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** NVIDIA's RTX Remix Materials resource pack (CC BY 4.0), the look the renderer was made for. */
final class Materials {
    static final Pattern NAME = Pattern.compile("RTX-Remix-Materials-\\d+\\.\\d+\\.\\d+\\.zip");

    private Materials() {
    }

    /** Puts the pack in this game folder. It is turned on the first time only: one the player turned off stays off. */
    static void install(File pack, String name, File gameDir, String loader) throws IOException {
        File folder = new File(gameDir, "resourcepacks");
        boolean first = installed(gameDir).isEmpty();
        Files.createDirectories(folder.toPath());
        File staged = new File(folder, name + ".new");
        Files.copy(pack.toPath(), staged.toPath(), StandardCopyOption.REPLACE_EXISTING);
        Files.move(staged.toPath(), new File(folder, name).toPath(), StandardCopyOption.REPLACE_EXISTING);
        for (File old : installed(gameDir)) if (!old.getName().equals(name)) Files.delete(old.toPath());
        rewrite(gameDir, name, first, loader);
    }

    static void remove(File gameDir) throws IOException {
        List<File> packs = installed(gameDir);
        if (packs.isEmpty()) return;
        for (File pack : packs) Files.delete(pack.toPath());
        rewrite(gameDir, null, false, "");
    }

    private static List<File> installed(File gameDir) {
        List<File> found = new ArrayList<>();
        File[] files = new File(gameDir, "resourcepacks").listFiles((d, name) -> NAME.matcher(name).matches());
        if (files != null) for (File file : files) found.add(file);
        return found;
    }

    private static void rewrite(File gameDir, String name, boolean enable, String loader) throws IOException {
        File options = new File(gameDir, "options.txt");
        if (!options.isFile() && !enable) return;
        String text = options.isFile() ? new String(Files.readAllBytes(options.toPath()), StandardCharsets.UTF_8) : "";
        Files.write(options.toPath(), options(text, name, enable, loader).getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Minecraft's options with the pack above the built-in ones and below the player's own, or without it
     * when {@code name} is null. It was made for 1.21.1; the game drops a pack made for another version
     * unless it is also in the second list, where the player's own accepted packs are.
     */
    static String options(String text, String name, boolean enable, String loader) {
        List<String> packs = list(text, "resourcePacks");
        List<String> accepted = list(text, "incompatibleResourcePacks");
        int at = -1;
        for (int i = packs.size() - 1; i >= 0; i--) {
            if (!ours(packs.get(i))) continue;
            packs.remove(i);
            at = i;
        }
        accepted.removeIf(Materials::ours);
        if (name != null && (enable || at >= 0)) {
            if (at < 0) {
                List<String> below = new ArrayList<>();
                below.add("vanilla");
                below.add(loader.equals("Fabric") ? "fabric" : "mod_resources");
                if (loader.equals("Fabric")) below.add("rtx-remix-renderer:remix_textures");
                for (String pack : below) if (!packs.contains(pack)) packs.add(at = at < 0 ? 0 : at + 1, pack); else at = packs.indexOf(pack);
                at++;
            }
            packs.add(at, "file/" + name);
            accepted.add("file/" + name);
        }
        return with(with(text, "resourcePacks", packs), "incompatibleResourcePacks", accepted);
    }

    private static boolean ours(String pack) {
        return pack.startsWith("file/") && NAME.matcher(pack.substring(5)).matches();
    }

    private static List<String> list(String text, String key) {
        List<String> values = new ArrayList<>();
        Matcher line = Pattern.compile("(?m)^" + key + ":(\\[.*])\\s*$").matcher(text);
        if (line.find()) for (Object value : Json.list(Json.parse(line.group(1)))) values.add(String.valueOf(value));
        return values;
    }

    private static String with(String text, String key, List<String> values) {
        String line = key + ":" + Json.write(new ArrayList<Object>(values)).replaceAll("\\s*\\n\\s*", "");
        Matcher old = Pattern.compile("(?m)^" + key + ":.*$").matcher(text);
        if (old.find()) return old.replaceFirst(Matcher.quoteReplacement(line));
        return text + (text.isEmpty() || text.endsWith("\n") ? "" : "\n") + line + "\n";
    }
}
