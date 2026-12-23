package com.nvidia.rtxremix.installer;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/**
 * Plain-Java launcher with no JavaFX dependency. Extracts the bundled JavaFX
 * modular jars to a temp dir and re-launches this jar with
 * {@code --module-path} pointing at them, so plain {@code java -jar} works.
 * The {@code --rtx-remix-launched} flag prevents re-extraction on the second
 * pass; then the real {@link Main} (which extends Application) runs.
 */
public class Launcher {
    private static final String[] JAVAFX_MODULES = {
        "javafx.base", "javafx.controls", "javafx.fxml",
        "javafx.graphics", "javafx.web"
    };
    private static final String[] JAVAFX_JARS = {
        "javafx-base-21.0.3-win.jar",
        "javafx-controls-21.0.3-win.jar",
        "javafx-fxml-21.0.3-win.jar",
        "javafx-graphics-21.0.3-win.jar",
        "javafx-web-21.0.3-win.jar"
    };

    public static void main(String[] args) {
        try {
            run(args);
        } catch (Exception e) {
            System.err.println("Could not launch: " + e.getMessage());
            e.printStackTrace();
            System.exit(1);
        }
    }

    private static void run(String[] args) throws Exception {
        boolean launched = false;
        for (String a : args) {
            if ("--rtx-remix-launched".equals(a)) { launched = true; break; }
        }
        if (launched) {
            runMain(args);
            return;
        }
        // Fat-JAR mode: JavaFX classes are flattened onto this jar's classpath,
        // so everything needed is already available. Launch Main directly.
        List<Path> fxJars = extractJavaFX();
        if (fxJars.isEmpty()) {
            runMain(args);
            return;
        }
        try {
            List<String> cmd = new ArrayList<>();
            cmd.add(System.getProperty("java.home") + "/bin/java.exe");
            cmd.add("--module-path");
            cmd.add(String.join(java.io.File.pathSeparator,
                    fxJars.stream().map(Path::toString).toArray(String[]::new)));
            cmd.add("--add-modules");
            cmd.add(String.join(",", JAVAFX_MODULES));
            cmd.add("-jar");
            cmd.add(Launcher.class.getProtectionDomain().getCodeSource().getLocation().toURI().getPath());
            cmd.add("--rtx-remix-launched");
            new ProcessBuilder(cmd).inheritIO().start().waitFor();
        } catch (Exception e) {
            System.err.println("Could not launch JavaFX: " + e.getMessage());
            e.printStackTrace();
            System.exit(1);
        }
    }

    private static void runMain(String[] args) throws Exception {
        Class<?> appClass = Class.forName("javafx.application.Application");
        Class<?> mainClass = Class.forName("com.nvidia.rtxremix.installer.Main");
        appClass.getMethod("launch", Class.class, String[].class)
                .invoke(null, mainClass, (Object) args);
    }

    private static List<String> toList(String[] arr) {
        List<String> list = new ArrayList<>();
        for (String s : arr) list.add(s);
        return list;
    }

    private static List<Path> extractJavaFX() throws IOException {
        List<Path> out = new ArrayList<>();
        Path temp = Files.createTempDirectory("rtx-remix-javafx");
        for (String jarName : JAVAFX_JARS) {
            String res = "/lib/javafx/" + jarName;
            try (InputStream in = Launcher.class.getResourceAsStream(res)) {
                if (in == null) {
                    // Not bundled (fat-JAR flattens JavaFX onto classpath); skip.
                    return List.of();
                }
                Path target = temp.resolve(jarName);
                Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
                out.add(target);
            }
        }
        return out;
    }
}
