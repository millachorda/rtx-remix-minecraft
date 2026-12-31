package rtxinstaller;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Rectangle;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSlider;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.Scrollable;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;

/** The installer's window and its command line. */
public final class Main {
    private final File jars;
    final JFrame frame = new JFrame("RTX Remix para Minecraft");
    private final Map<Ui.Pill, Core.Target> pills = new LinkedHashMap<>();
    private final JPanel list = new Tall();
    private final JScrollPane versions = Ui.scroll(list);
    private final List<Ui.Fold> folds = new ArrayList<>();
    private final JTextArea gpu = Ui.paragraph("Mirando tu gráfica...", Ui.text(13), Ui.DIM);
    private final JSlider ram;
    private final JTextField javaArgs = Ui.field(Core.DEFAULT_JAVA_ARGS, "Opciones de Java");
    private final JTextField folder = Ui.field(Core.defaultMinecraftDir().getPath(), "Carpeta de Minecraft");
    private final JTextArea log = Ui.paragraph("", Ui.text(12), Ui.DIM);
    private final JTextArea status = Ui.paragraph("Buscando versiones...", Ui.text(13), Ui.DIM);
    private final Ui.Bar progress = new Ui.Bar();
    private final Ui.Button install = new Ui.Button("Instalar", true);
    private final Ui.Button launch = new Ui.Button("Abrir el launcher", false);
    private boolean busy;

    /** A column as wide as the scroll pane around it. */
    private static final class Tall extends JPanel implements Scrollable {
        Tall() {
            setLayout(new javax.swing.BoxLayout(this, javax.swing.BoxLayout.Y_AXIS));
            setOpaque(false);
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle visible, int orientation, int direction) {
            return 44;
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle visible, int orientation, int direction) {
            return visible.height - 44;
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return false;
        }
    }

    Main(File jars) {
        this.jars = jars;
        int total = Core.totalRamGb();
        int max = Core.maxRamGb(total);
        int recommended = Math.min(Core.recommendedRamGb(total), max);
        ram = Ui.slider(3, max, recommended, recommended);
        ram.getAccessibleContext().setAccessibleName("Memoria RAM para Minecraft, en GB");

        JPanel content = new JPanel(new BorderLayout(0, 16));
        content.setBackground(Ui.BACK);
        content.setBorder(BorderFactory.createEmptyBorder(28, 32, 24, 32));
        JPanel heading = new JPanel(new BorderLayout(0, 6));
        heading.setOpaque(false);
        heading.add(Ui.label("Elige qué instalar", Ui.sign(28), Ui.INK), BorderLayout.NORTH);
        heading.add(Ui.paragraph("Puedes marcar varias. Cada una va en su propia carpeta: no toca tus mundos ni tus otros mods.",
                Ui.text(13), Ui.DIM), BorderLayout.CENTER);
        content.add(heading, BorderLayout.NORTH);
        list.add(Ui.label("Buscando versiones...", Ui.text(14), Ui.DIM));
        content.add(versions, BorderLayout.CENTER);
        content.add(Ui.column(memory(max, recommended), Ui.gap(8), advanced(), Ui.gap(12), footer()), BorderLayout.SOUTH);

        JPanel logo = Ui.column(new Ui.Logo());
        logo.setBorder(BorderFactory.createEmptyBorder(28, 32, 0, 32));
        JPanel card = Ui.column(Ui.label("Tu gráfica", Ui.strong(15), Ui.INK), Ui.gap(4), gpu);
        card.setBorder(BorderFactory.createEmptyBorder(8, 32, 28, 32));
        JPanel picture = new JPanel(new BorderLayout());
        picture.setBackground(Ui.SIDE);
        picture.setPreferredSize(new Dimension(400, 100));
        picture.add(logo, BorderLayout.NORTH);
        picture.add(new Ui.Island(), BorderLayout.CENTER);
        picture.add(card, BorderLayout.SOUTH);

        JPanel page = new JPanel(new BorderLayout());
        page.add(picture, BorderLayout.WEST);
        page.add(content, BorderLayout.CENTER);
        frame.setContentPane(page);
        frame.setIconImages(Ui.icons());
        frame.setSize(1160, 790);
        frame.setMinimumSize(new Dimension(1100, 660));
        frame.setLocationRelativeTo(null);
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);

        Core.log = text -> SwingUtilities.invokeLater(() -> {
            log.append(text + "\n");
            log.setCaretPosition(log.getDocument().getLength());
            if (busy) say(text, Ui.DIM);
        });
        Core.progress = percent -> SwingUtilities.invokeLater(() -> progress.set(percent));
        work("Buscando versiones...", () -> {
            String text = Core.describeThisGpu();
            SwingUtilities.invokeLater(() -> gpu.setText(text));
            List<Core.Target> targets = Core.catalog(jars);
            SwingUtilities.invokeLater(() -> show(targets));
        }, this::summary);
    }

    // ---- Versions ----

    private void show(List<Core.Target> targets) {
        Map<String, List<Core.Target>> versions = new LinkedHashMap<>();
        for (Core.Target t : targets) versions.computeIfAbsent(t.minecraft, k -> new ArrayList<>()).add(t);
        list.removeAll();
        String family = "";
        for (Map.Entry<String, List<Core.Target>> version : versions.entrySet()) {
            String[] parts = version.getKey().split("\\.");
            String of = parts[0].equals("1") ? "1." + parts[1] : parts[0];
            if (!of.equals(family)) {
                JLabel title = Ui.label("Minecraft " + of, Ui.strong(14), Ui.DIM);
                title.setBorder(BorderFactory.createEmptyBorder(family.isEmpty() ? 0 : 18, 0, 6, 0));
                title.setAlignmentX(Component.LEFT_ALIGNMENT);
                list.add(title);
                family = of;
            }
            JPanel row = Ui.row(Ui.label(version.getKey(), Ui.sign(19), Ui.INK), Box.createHorizontalGlue());
            for (Core.Target t : version.getValue()) {
                boolean exists = t.loaderVersion != null;
                Ui.Pill pill = new Ui.Pill(!exists ? "Sin " + t.loader : t.modSource == null ? t.loader + ", pronto" : t.loader,
                        t.modSource != null, exists ? t.modSource == null ? "El mod para esta versión todavía no está listo" : null
                        : t.loader + " nunca salió para Minecraft " + t.minecraft);
                pill.getAccessibleContext().setAccessibleName(t.minecraft + " " + pill.getText());
                pill.addActionListener(e -> summary());
                if (pill.isEnabled()) pills.put(pill, t);
                row.add(Ui.gap(8));
                row.add(pill);
            }
            row.setBorder(BorderFactory.createEmptyBorder(5, 0, 5, 8));
            row.setAlignmentX(Component.LEFT_ALIGNMENT);
            list.add(row);
        }
        markInstalled();
        list.revalidate();
        list.repaint();
    }

    private void markInstalled() {
        File dir = new File(folder.getText().trim());
        for (Map.Entry<Ui.Pill, Core.Target> pill : pills.entrySet()) pill.getKey().setInstalled(Core.installed(pill.getValue(), dir));
    }

    private List<Core.Target> chosen() {
        List<Core.Target> chosen = new ArrayList<>();
        for (Map.Entry<Ui.Pill, Core.Target> pill : pills.entrySet()) if (pill.getKey().isSelected()) chosen.add(pill.getValue());
        return chosen;
    }

    private void summary() {
        if (busy) return;
        List<Core.Target> chosen = chosen();
        install.setEnabled(!chosen.isEmpty());
        launch.setVisible(false);
        boolean update = !chosen.isEmpty() && chosen.stream().allMatch(t -> Core.installed(t, new File(folder.getText().trim())));
        install.setText(update ? "Actualizar" : "Instalar");
        if (pills.isEmpty()) {
            say("No hay ningún mod junto al instalador ni en internet.", Ui.BAD);
        } else if (chosen.isEmpty()) {
            say("Marca al menos una versión para empezar.", Ui.DIM);
        } else {
            StringBuilder names = new StringBuilder();
            for (Core.Target t : chosen.subList(0, Math.min(3, chosen.size()))) {
                names.append(names.length() == 0 ? "" : ", ").append(t.minecraft).append(' ').append(t.loader);
            }
            if (chosen.size() > 3) names.append(" y ").append(chosen.size() - 3).append(" más");
            say(names + ". Ocupará unos " + 2 * chosen.size() + " GB.", Ui.INK);
        }
    }

    // ---- Options ----

    private Component memory(int max, int recommended) {
        JTextField exact = Ui.field(String.valueOf(ram.getValue()), "Memoria RAM exacta, en GB");
        exact.setFont(Ui.sign(20));
        exact.setHorizontalAlignment(SwingConstants.CENTER);
        exact.setBorder(BorderFactory.createEmptyBorder(9, 6, 4, 6));
        Dimension size = new Dimension(58, 38);
        exact.setPreferredSize(size);
        exact.setMinimumSize(size);
        exact.setMaximumSize(size);
        JLabel hint = Ui.label("", Ui.text(13), Ui.DIM);
        Runnable update = () -> {
            boolean tight = ram.getValue() > max - 4 && ram.getValue() > recommended;
            exact.setText(String.valueOf(ram.getValue()));
            hint.setText(tight ? "Deja poco para Windows y RTX: puede dar tirones"
                    : ram.getValue() == recommended ? "Lo recomendado para tu PC de " + max + " GB" : "Recomendado: " + recommended + " GB");
            hint.setForeground(tight ? Ui.LAMP : Ui.DIM);
        };
        Runnable typed = () -> {
            try {
                ram.setValue(Integer.parseInt(exact.getText().trim()));
            } catch (NumberFormatException e) {
                // Not a number: the box goes back to the slider's value below.
            }
            update.run();
        };
        ram.addChangeListener(e -> update.run());
        exact.addActionListener(e -> typed.run());
        exact.addFocusListener(new java.awt.event.FocusAdapter() {
            @Override
            public void focusLost(java.awt.event.FocusEvent e) {
                typed.run();
            }
        });
        update.run();
        return new Ui.Card(Ui.column(Ui.row(Ui.label("Memoria para Minecraft", Ui.strong(15), Ui.INK), Ui.gap(12), hint,
                Box.createHorizontalGlue(), exact, Ui.gap(8), Ui.label("GB", Ui.text(14), Ui.DIM)), Ui.gap(8), ram));
    }

    private Component advanced() {
        Ui.Button browse = new Ui.Button("Cambiar", false);
        browse.addActionListener(e -> {
            JFileChooser chooser = new JFileChooser(folder.getText());
            chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            chooser.setDialogTitle("Carpeta de Minecraft");
            if (chooser.showOpenDialog(frame) == JFileChooser.APPROVE_OPTION) {
                folder.setText(chooser.getSelectedFile().getPath());
                markInstalled();
                summary();
            }
        });
        JPanel options = Ui.column(Ui.gap(8), Ui.label("Carpeta de Minecraft", Ui.text(13), Ui.DIM), Ui.gap(4),
                Ui.row(folder, Ui.gap(8), browse), Ui.gap(10), Ui.label("Opciones de Java", Ui.text(13), Ui.DIM), Ui.gap(4),
                Ui.row(javaArgs));
        return Ui.column(fold("Opciones avanzadas", options), options);
    }

    private Component footer() {
        JScrollPane details = Ui.scroll(log);
        details.setPreferredSize(new Dimension(100, 110));
        details.setMaximumSize(new Dimension(Integer.MAX_VALUE, 110));
        log.getAccessibleContext().setAccessibleName("Registro");
        install.setEnabled(false);
        install.addActionListener(e -> startInstall());
        JPanel text = new JPanel(new BorderLayout(0, 10));
        text.setOpaque(false);
        text.add(status, BorderLayout.CENTER);
        text.add(progress, BorderLayout.SOUTH);
        progress.setVisible(false);
        JPanel line = new JPanel(new BorderLayout(24, 0));
        line.setOpaque(false);
        JPanel middle = new JPanel(new GridBagLayout());
        middle.setOpaque(false);
        middle.add(text, new GridBagConstraints(0, 0, 1, 1, 1, 1, GridBagConstraints.CENTER,
                GridBagConstraints.HORIZONTAL, new Insets(0, 0, 0, 0), 0, 0));
        line.add(middle, BorderLayout.CENTER);
        launch.setVisible(false);
        launch.addActionListener(e -> {
            if (!Core.openLauncher()) say("No encuentro el launcher. Ábrelo tú y elige el perfil \"RTX Remix\".", Ui.BAD);
        });
        line.add(Ui.row(launch, Ui.gap(12), install), BorderLayout.EAST);
        return Ui.column(line, Ui.gap(6), fold("Detalles", details), details);
    }

    /** One fold open at a time, and a window tall enough to keep some versions in view. */
    private Ui.Fold fold(String text, Component target) {
        Ui.Fold[] self = new Ui.Fold[1];
        self[0] = new Ui.Fold(text, target, () -> {
            if (self[0].isSelected()) {
                for (Ui.Fold other : folds) if (other != self[0] && other.isSelected()) other.doClick(0);
            }
            frame.validate();
            int lack = 220 - versions.getHeight();
            if (lack > 0 && self[0].isSelected()) {
                Rectangle screen = frame.getGraphicsConfiguration().getBounds();
                int height = Math.min(frame.getHeight() + lack, screen.height - 60);
                frame.setBounds(frame.getX(), Math.max(screen.y, Math.min(frame.getY(), screen.y + screen.height - 60 - height)),
                        frame.getWidth(), height);
                frame.validate();
            }
        });
        folds.add(self[0]);
        return self[0];
    }

    private void say(String text, java.awt.Color color) {
        status.setForeground(color);
        status.setText(text);
    }

    // ---- Work ----

    private void startInstall() {
        List<Core.Target> chosen = chosen();
        File dir = new File(folder.getText().trim());
        int gb = ram.getValue();
        String args = javaArgs.getText();
        work("Instalando...", () -> Core.install(chosen, dir, gb, args), () -> {
            for (Ui.Pill pill : pills.keySet()) pill.setSelected(false);
            install.setEnabled(false);
            install.setText("Instalar");
            launch.setVisible(true);
            markInstalled();
            say(chosen.size() == 1 ? "Instalado. Abre el launcher de Minecraft y elige el perfil \"" + chosen.get(0).profileName() + "\"."
                    : "Instaladas " + chosen.size() + ". Abre el launcher de Minecraft y elige un perfil \"RTX Remix\".", Ui.GOOD);
        });
    }

    private interface Job {
        void run() throws Exception;
    }

    /** Runs {@code job} off the window's thread, then {@code done} on it unless the job failed. */
    private void work(String title, Job job, Runnable done) {
        busy = true;
        install.setEnabled(false);
        launch.setVisible(false);
        for (Ui.Pill pill : pills.keySet()) pill.setEnabled(false);
        progress.set(0);
        progress.setVisible(true);
        say(title, Ui.DIM);
        Thread thread = new Thread(() -> {
            Runnable end = done;
            try {
                job.run();
            } catch (Exception e) {
                String message = e instanceof Core.InstallException ? e.getMessage() : "No se ha podido terminar: " + e;
                Core.log.accept("ERROR: " + message);
                end = () -> {
                    install.setEnabled(!chosen().isEmpty());
                    say(message, Ui.BAD);
                };
            }
            Runnable last = end;
            SwingUtilities.invokeLater(() -> {
                busy = false;
                progress.setVisible(false);
                for (Ui.Pill pill : pills.keySet()) pill.setEnabled(true);
                last.run();
            });
        }, "installer");
        thread.setDaemon(true);
        thread.start();
    }

    /**
     * Without arguments opens the window. {@code --list}, or {@code --install VERSION-LOADER[,...]
     * [--mc-dir D] [--jars D] [--ram GB] [--java-args A]}, or for builds {@code --split JAR THIN [PAYLOAD]}
     * and {@code --merge THIN PAYLOAD OUT}, or {@code --self-test}.
     */
    public static void main(String[] args) throws Exception {
        File here = new File(Main.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        if (here.isFile()) here = here.getParentFile();
        File jars = new File(here, "jars").isDirectory() ? new File(here, "jars") : here;
        if (args.length == 0) {
            SwingUtilities.invokeLater(() -> new Main(jars).frame.setVisible(true));
            return;
        }
        Core.log = System.out::println;
        try {
            command(args, jars);
        } catch (Core.InstallException e) {
            System.err.println("ERROR: " + e.getMessage());
            System.exit(1);
        }
    }

    private static String option(String[] args, String name, String fallback) {
        int i = Arrays.asList(args).indexOf(name);
        return i >= 0 && i + 1 < args.length ? args[i + 1] : fallback;
    }

    private static void command(String[] args, File jars) throws Exception {
        switch (args[0]) {
            case "--split":
                JarParts.split(new File(args[1]), new File(args[2]), args.length > 3 ? new File(args[3]) : null);
                return;
            case "--merge":
                JarParts.merge(new File(args[1]), new File(args[2]), new File(args[3]));
                return;
            case "--self-test":
                selfTest();
                return;
            case "--list":
            case "--install":
                break;
            default:
                throw new Core.InstallException("Orden desconocida: " + args[0]);
        }
        List<Core.Target> catalog = Core.catalog(new File(option(args, "--jars", jars.getPath())));
        if (args[0].equals("--list")) {
            for (Core.Target t : catalog) {
                System.out.println(t.name() + "\t" + (t.loaderVersion == null ? "no existe" : t.loaderVersion) + "\t"
                        + (t.modSource == null ? "-" : t.modSource));
            }
            return;
        }
        List<Core.Target> chosen = new ArrayList<>();
        for (String name : option(args, "--install", "").split(",")) {
            chosen.add(catalog.stream().filter(t -> t.name().equalsIgnoreCase(name)).findFirst()
                    .orElseThrow(() -> new Core.InstallException("No existe " + name)));
        }
        Core.install(chosen, new File(option(args, "--mc-dir", Core.defaultMinecraftDir().getPath())),
                Integer.parseInt(option(args, "--ram", String.valueOf(Core.recommendedRamGb(Core.totalRamGb())))),
                option(args, "--java-args", Core.DEFAULT_JAVA_ARGS));
    }

    private static void selfTest() {
        check(Core.neoPrefix("1.21"), "21.0.");
        check(Core.neoPrefix("1.21.1"), "21.1.");
        check(Core.neoPrefix("26.3"), "26.3.0.");
        check(Core.neoPrefix("26.4.1"), "26.4.1.");
        check(Core.newest(Arrays.asList("21.1.9", "21.1.10", "21.1.10-beta"), v -> true), "21.1.10");
        check(Core.recommendedRamGb(8), 4);
        check(Core.recommendedRamGb(16), 8);
        check(Core.recommendedRamGb(31), 16);
        check(Core.maxRamGb(31), 32);
        check(Core.maxRamGb(64), 64);
        check(Core.describeGpu(Arrays.asList("AMD Radeon(TM) Graphics", "NVIDIA GeForce RTX 5070")).contains("completo"), true);
        for (String name : new String[] {"AMD Radeon RX 9070 XT", "Intel(R) Arc(TM) B580 Graphics"}) {
            check(Core.describeGpu(Arrays.asList(name)).contains("experimental"), true);
        }
        for (String name : new String[] {"NVIDIA GeForce GTX 1080", "NVIDIA GeForce RTX 2060", "AMD Radeon RX 5700 XT"}) {
            check(Core.describeGpu(Arrays.asList(name)).contains("no ser compatible"), true);
        }
        String json = "{\"a\":[1,2.50,-3e4,true,null,\"\\u00e1\\n\\\"\"],\"b\":{},\"c\":[]}";
        check(Json.write(Json.parse(json)).replaceAll("\\s", ""), "{\"a\":[1,2.50,-3e4,true,null,\"á\\u000a\\\"\"],\"b\":{},\"c\":[]}");
        System.out.println("Autotest correcto");
    }

    private static void check(Object actual, Object expected) {
        if (!actual.equals(expected)) throw new AssertionError("esperado " + expected + ", obtenido " + actual);
    }
}
