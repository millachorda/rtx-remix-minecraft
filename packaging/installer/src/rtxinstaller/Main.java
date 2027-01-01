package rtxinstaller;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Rectangle;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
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
    final JFrame frame = new JFrame(Tr.t("RTX Remix para Minecraft", "RTX Remix for Minecraft"));
    private final Map<Ui.Pill, Core.Target> pills = new LinkedHashMap<>();
    private final JPanel list = new Tall();
    /** What scrolls: the versions, and in a low window the options below them. */
    private final JPanel page = new Tall();
    private final JScrollPane versions = Ui.scroll(page);
    private final List<Ui.Fold> folds = new ArrayList<>();
    private final JTextArea gpu = Ui.paragraph(Tr.t("Mirando tu gráfica...", "Checking your graphics card..."), Ui.text(13), Ui.DIM);
    private final JSlider ram;
    private final JTextField javaArgs = Ui.field(Core.DEFAULT_JAVA_ARGS, Tr.t("Opciones de Java", "Java options"));
    private final JTextField folder = Ui.field(Core.defaultMinecraftDir().getPath(), Tr.t("Carpeta de Minecraft", "Minecraft folder"));
    private final JTextArea log = Ui.paragraph("", Ui.text(12), Ui.DIM);
    private final JTextArea status = Ui.paragraph(Tr.t("Buscando versiones...", "Looking for versions..."), Ui.text(13), Ui.DIM);
    private final Ui.Bar progress = new Ui.Bar();
    private final Ui.Button install = new Ui.Button(Tr.t("Instalar", "Install"), true);
    private final Ui.Button remove = new Ui.Button("", false);
    private static final String DISCORD = "https://discord.gg/UpkzcJmt47";
    private final Ui.Button discord = new Ui.Button("Discord", false);
    private final Ui.Button language = new Ui.Button(Tr.english ? "Español" : "English", false);
    /** Whether the next click on {@link #remove} goes ahead; the first one only says what it will do. */
    private boolean removing;
    private final Ui.Button cancel = new Ui.Button(Tr.t("Cancelar", "Cancel"), false);
    /** Memory and advanced options: they only matter when installing. */
    private final JPanel options;
    private final JLabel title = Ui.label(Tr.t("Elige qué instalar", "Choose what to install"), Ui.sign(28), Ui.INK);
    private final JTextArea subtitle = Ui.paragraph(
            Tr.t("Marca una versión. El mod se instala en tu carpeta \"mods\", junto a los demás, y usa tus mundos de siempre.",
                    "Tick a version. The mod goes into your \"mods\" folder, beside the others, and uses your usual worlds."), Ui.text(13), Ui.DIM);
    private final Ui.Button save = new Ui.Button(Tr.t("Descargar el .jar", "Download the .jar"), false);
    private final Ui.Button undo = new Ui.Button(Tr.t("Deshacer", "Undo"), false);
    private final javax.swing.JCheckBox separate = new javax.swing.JCheckBox(Tr.t("Una carpeta aparte para cada versión (permite varias; solo launcher oficial)  ",
            "A separate folder for each version (allows several; official launcher only)  "));
    private final javax.swing.JCheckBox materials = new javax.swing.JCheckBox(Tr.t("Materiales de NVIDIA para bloques y criaturas (recomendado)  ",
            "NVIDIA's materials for blocks and mobs (recommended)  "), true);
    private final Ui.Button launch = new Ui.Button(Tr.t("Abrir el launcher", "Open the launcher"), false);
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
        ram.getAccessibleContext().setAccessibleName(Tr.t("Memoria RAM para Minecraft, en GB", "RAM for Minecraft, in GB"));

        JPanel content = new JPanel(new BorderLayout(0, 16));
        content.setBackground(Ui.BACK);
        content.setBorder(BorderFactory.createEmptyBorder(28, 32, 24, 32));
        JPanel heading = new JPanel(new BorderLayout(0, 6));
        heading.setOpaque(false);
        heading.add(Ui.row(title,
                Box.createHorizontalGlue(), discord, Ui.gap(8), language), BorderLayout.NORTH);
        discord.setToolTipText(Tr.t("Ayuda, novedades y capturas de la comunidad", "Help, news and screenshots from the community"));
        discord.addActionListener(e -> {
            try {
                java.awt.Desktop.getDesktop().browse(java.net.URI.create(DISCORD));
            } catch (IOException | UnsupportedOperationException ex) {
                say(Tr.t("No se pudo abrir el navegador. Entra en %s", "The browser could not be opened. Go to %s", DISCORD), Ui.DIM);
            }
        });
        language.addActionListener(e -> {
            Tr.english = !Tr.english;
            Main other = new Main(jars);
            other.frame.setBounds(frame.getBounds());
            other.frame.setVisible(true);
            frame.dispose();
        });
        heading.add(subtitle, BorderLayout.CENTER);
        content.add(heading, BorderLayout.NORTH);
        list.add(Ui.label(Tr.t("Buscando versiones...", "Looking for versions..."), Ui.text(14), Ui.DIM));
        content.add(versions, BorderLayout.CENTER);
        page.add(list);
        options = Ui.column(memory(max, recommended), Ui.gap(10), Ui.row(materials, Box.createHorizontalGlue()), Ui.gap(8), advanced(), Ui.gap(12));
        JPanel bottom = Ui.column(options, footer());
        content.add(bottom, BorderLayout.SOUTH);

        JPanel logo = Ui.column(new Ui.Logo());
        logo.setBorder(BorderFactory.createEmptyBorder(28, 32, 0, 32));
        JPanel card = Ui.column(Ui.label(Tr.t("Tu gráfica", "Your graphics card"), Ui.strong(15), Ui.INK), Ui.gap(4), gpu);
        card.setBorder(BorderFactory.createEmptyBorder(8, 32, 28, 32));
        JPanel picture = new JPanel(new BorderLayout());
        picture.setBackground(Ui.SIDE);
        picture.setPreferredSize(new Dimension(400, 100));
        picture.add(logo, BorderLayout.NORTH);
        picture.add(new Ui.Island(), BorderLayout.CENTER);
        picture.add(card, BorderLayout.SOUTH);

        JPanel window = new JPanel(new BorderLayout());
        window.add(picture, BorderLayout.WEST);
        window.add(content, BorderLayout.CENTER);
        frame.setContentPane(window);
        frame.setIconImages(Ui.icons());
        Rectangle room = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        frame.setSize(Math.min(1240, room.width), Math.min(790, room.height));
        frame.setMinimumSize(new Dimension(Math.min(800, room.width), Math.min(480, room.height)));
        window.addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override
            public void componentResized(java.awt.event.ComponentEvent e) {
                fit(window, picture, bottom);
            }
        });
        frame.setLocationRelativeTo(null);
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);

        Core.log = text -> SwingUtilities.invokeLater(() -> {
            log.append(text + "\n");
            log.setCaretPosition(log.getDocument().getLength());
            if (busy) say(text, Ui.DIM);
        });
        Core.progress = percent -> SwingUtilities.invokeLater(() -> progress.set(percent));
        work(Tr.t("Buscando versiones...", "Looking for versions..."), () -> {
            String text = Core.describeThisGpu();
            SwingUtilities.invokeLater(() -> gpu.setText(text));
            List<Core.Target> targets = Core.catalog(jars);
            SwingUtilities.invokeLater(() -> show(targets));
        }, this::summary);
    }

    /** In a narrow window the picture goes; in a low one the options scroll with the versions. */
    private void fit(JPanel window, JPanel picture, JPanel bottom) {
        picture.setVisible(window.getWidth() >= 1080);
        boolean low = window.getHeight() < 640;
        JPanel home = low ? page : bottom;
        if (options.getParent() != home) {
            options.setBorder(BorderFactory.createEmptyBorder(low ? 18 : 0, 0, 0, low ? 8 : 0));
            home.add(options, low ? -1 : 0);
        }
        window.revalidate();
        window.repaint();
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
                Ui.Pill pill = new Ui.Pill(!exists ? Tr.t("Sin %s", "No %s", t.loader)
                        : t.modSource == null ? Tr.t("%s, pronto", "%s, soon", t.loader)
                        : t.untested ? Tr.t("%s, sin probar", "%s, untested", t.loader) : t.loader,
                        t.modSource != null, exists ? t.modSource == null ? Tr.t("El mod para esta versión todavía no está listo", "The mod for this version is not ready yet")
                        : t.untested ? Tr.t("Compilada, pero todavía sin probar en el juego. Puede fallar.", "Built, but not checked in game yet. It may fail.") : null
                        : Tr.t("%s nunca salió para Minecraft %s", "%s was never released for Minecraft %s", t.loader, t.minecraft));
                pill.getAccessibleContext().setAccessibleName(t.minecraft + " " + pill.getText());
                pill.addActionListener(e -> {
                    if (pill.isSelected() && !separate.isSelected()) for (Ui.Pill other : pills.keySet()) if (other != pill) other.setSelected(false);
                    summary();
                });
                if (pill.isEnabled()) pills.put(pill, t);
                row.add(Ui.gap(8));
                row.add(pill);
            }
            row.setBorder(BorderFactory.createEmptyBorder(5, 0, 5, 8));
            row.setAlignmentX(Component.LEFT_ALIGNMENT);
            list.add(row);
        }
        materials.setVisible(Core.hasMaterials());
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
        save.setEnabled(chosen.size() == 1);
        launch.setVisible(false);
        askingToRemove(false);
        undo.setVisible(!Core.undoable(chosen, new File(folder.getText().trim())).isEmpty());
        remove.setVisible(!installed(chosen).isEmpty());
        boolean update = !chosen.isEmpty() && installed(chosen).size() == chosen.size();
        install.setText(update ? Tr.t("Actualizar", "Update") : Tr.t("Instalar", "Install"));
        if (pills.isEmpty()) {
            say(Tr.t("No hay ningún mod junto al instalador ni en internet.", "There is no mod next to the installer or online."), Ui.BAD);
        } else if (chosen.isEmpty()) {
            say(Tr.t("Marca al menos una versión para empezar.", "Tick at least one version to start."), Ui.DIM);
        } else {
            StringBuilder names = new StringBuilder();
            for (Core.Target t : chosen.subList(0, Math.min(3, chosen.size()))) {
                names.append(names.length() == 0 ? "" : ", ").append(t.minecraft).append(' ').append(t.loader);
            }
            if (chosen.size() > 3) names.append(Tr.t(" y %s más", " and %s more", chosen.size() - 3));
            say(Tr.t("%s. Ocupará unos %s GB.", "%s. It will take about %s GB.", names, 2 * chosen.size()), Ui.INK);
        }
    }

    // ---- Options ----

    private Component memory(int max, int recommended) {
        JTextField exact = Ui.field(String.valueOf(ram.getValue()), Tr.t("Memoria RAM exacta, en GB", "Exact RAM, in GB"));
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
            hint.setText(tight ? Tr.t("Deja poco para Windows y RTX: puede dar tirones", "Leaves little for Windows and RTX: it may stutter")
                    : ram.getValue() == recommended ? Tr.t("Lo recomendado para tu PC de %s GB", "Recommended for your %s GB PC", max) : Tr.t("Recomendado: %s GB", "Recommended: %s GB", recommended));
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
        return new Ui.Card(Ui.column(Ui.row(Ui.label(Tr.t("Memoria para Minecraft", "Memory for Minecraft"), Ui.strong(15), Ui.INK), Ui.gap(12), hint,
                Box.createHorizontalGlue(), exact, Ui.gap(8), Ui.label("GB", Ui.text(14), Ui.DIM)), Ui.gap(8), ram));
    }

    private Component advanced() {
        Ui.Button browse = new Ui.Button(Tr.t("Cambiar", "Change"), false);
        browse.addActionListener(e -> {
            JFileChooser chooser = new JFileChooser(folder.getText());
            chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            chooser.setDialogTitle(Tr.t("Carpeta de Minecraft", "Minecraft folder"));
            if (chooser.showOpenDialog(frame) == JFileChooser.APPROVE_OPTION) {
                folder.setText(chooser.getSelectedFile().getPath());
                markInstalled();
                summary();
            }
        });
        for (javax.swing.JCheckBox box : new javax.swing.JCheckBox[] {materials, separate}) {
            box.setOpaque(false);
            box.setForeground(Ui.INK);
            box.setFont(Ui.text(13));
        }
        separate.addActionListener(e -> {
            if (!separate.isSelected()) for (Ui.Pill pill : pills.keySet()) pill.setSelected(false);
            summary();
        });
        JPanel options = Ui.column(Ui.gap(8), Ui.label(Tr.t("Carpeta de Minecraft. Con otro launcher, elige la de su perfil o instancia.", "Minecraft folder. With another launcher, choose its profile or instance folder."), Ui.text(13), Ui.DIM), Ui.gap(4),
                Ui.row(folder, Ui.gap(8), browse), Ui.gap(6), Ui.row(separate, Box.createHorizontalGlue()), Ui.gap(10), Ui.label(Tr.t("Opciones de Java", "Java options"), Ui.text(13), Ui.DIM), Ui.gap(4),
                Ui.row(javaArgs));
        return Ui.column(fold(Tr.t("Opciones avanzadas", "Advanced options"), options), options);
    }

    private Component footer() {
        JScrollPane details = Ui.scroll(log);
        details.setPreferredSize(new Dimension(100, 110));
        details.setMaximumSize(new Dimension(Integer.MAX_VALUE, 110));
        log.getAccessibleContext().setAccessibleName(Tr.t("Registro", "Log"));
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
            if (!Core.openLauncher()) say(Tr.t("No encuentro el launcher. Ábrelo tú y elige el perfil \"RTX Remix\".",
                    "The launcher was not found. Open it yourself and choose the \"RTX Remix\" profile."), Ui.BAD);
        });
        save.setEnabled(false);
        save.getAccessibleContext().setAccessibleDescription(Tr.t("Guarda el mod en Descargas para ponerlo tú a mano", "Saves the mod in Downloads for you to put in place"));
        save.addActionListener(e -> startSave());
        undo.setVisible(false);
        undo.addActionListener(e -> startUndo());
        remove.setVisible(false);
        remove.addActionListener(e -> startUninstall());
        cancel.setVisible(false);
        cancel.addActionListener(e -> summary());
        line.add(Ui.row(undo, Ui.gap(12), launch, cancel, Ui.gap(12), remove, Ui.gap(12), save, Ui.gap(12), install), BorderLayout.EAST);
        return Ui.column(line, Ui.gap(6), fold(Tr.t("Detalles", "Details"), details), details);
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

    private void startSave() {
        Core.Target target = chosen().get(0);
        File folder = Core.downloads();
        String[] text = new String[1];
        work(Tr.t("Descargando...", "Downloading..."), () -> text[0] = Core.saveJar(target, folder), () -> {
            summary();
            say(text[0], Ui.GOOD);
            try {
                java.awt.Desktop.getDesktop().open(folder);
            } catch (IOException | RuntimeException e) {
                // The text above already says where the file is.
            }
        });
    }

    private void startUndo() {
        List<File> folders = Core.undoable(new ArrayList<>(pills.values()), new File(folder.getText().trim()));
        work(Tr.t("Devolviendo los mods...", "Putting the mods back..."), () -> Core.undo(folders), () -> {
            markInstalled();
            summary();
            say(Tr.t("Hecho: tus mods han vuelto a su sitio y RTX Remix ya no está en esa carpeta.",
                    "Done: your mods are back in place and RTX Remix is no longer in that folder."), Ui.GOOD);
        });
    }

    private void startInstall() {
        List<Core.Target> chosen = chosen();
        File dir = new File(folder.getText().trim());
        boolean own = separate.isSelected() && !Core.otherLauncher(dir);
        int gb = ram.getValue();
        String args = javaArgs.getText();
        Core.materials = materials.isSelected();
        work(Tr.t("Instalando...", "Installing..."), () -> Core.install(chosen, dir, gb, args, own), () -> {
            for (Ui.Pill pill : pills.keySet()) pill.setSelected(false);
            install.setEnabled(false);
            install.setText(Tr.t("Instalar", "Install"));
            launch.setVisible(!Core.otherLauncher(dir));
            markInstalled();
            String done = !own ? Core.whatToChoose(chosen.get(0), dir)
                    : chosen.size() == 1 ? Tr.t("Instalado. Abre el launcher de Minecraft y elige el perfil \"%s\".",
                    "Installed. Open Minecraft's launcher and choose the \"%s\" profile.", chosen.get(0).profileName())
                    : Tr.t("Instaladas %s. Abre el launcher de Minecraft y elige un perfil \"RTX Remix\".",
                    "%s installed. Open Minecraft's launcher and choose an \"RTX Remix\" profile.", chosen.size());
            if (Core.movedMods.isEmpty()) {
                say(done, Ui.GOOD);
            } else {
                undo.setVisible(true);
                int count = Core.movedMods.size();
                say(count == 1 ? Tr.t("%s He apartado 1 mod que choca con RTX (ver Detalles).",
                        "%s 1 mod that conflicts with RTX was set aside (see Details).", done)
                        : Tr.t("%s He apartado %s mods que chocan con RTX (ver Detalles).",
                        "%s %s mods that conflict with RTX were set aside (see Details).", done, count), Ui.LAMP);
            }
        });
    }

    private List<Core.Target> installed(List<Core.Target> targets) {
        File dir = new File(folder.getText().trim());
        return targets.stream().filter(t -> Core.installed(t, dir)).collect(Collectors.toList());
    }

    /** While asking, the window shows nothing about installing: only what will go and the two answers. */
    private void askingToRemove(boolean asking) {
        removing = asking;
        remove.setText(asking ? Tr.t("Sí, desinstalar", "Yes, uninstall") : Tr.t("Desinstalar", "Uninstall"));
        cancel.setVisible(asking);
        install.setVisible(!asking);
        save.setVisible(!asking);
        options.setVisible(!asking);
        subtitle.setVisible(!asking);
        language.setVisible(!asking);
        title.setText(asking ? Tr.t("Desinstalar", "Uninstall") : Tr.t("Elige qué instalar", "Choose what to install"));
        for (Ui.Pill pill : pills.keySet()) pill.setEnabled(!asking);
    }

    private void startUninstall() {
        List<Core.Target> gone = installed(chosen());
        String names = gone.stream().map(t -> t.minecraft + " " + t.loader).collect(Collectors.joining(", "));
        if (!removing) {
            askingToRemove(true);
            say(Tr.t("Se quitará RTX Remix de %s. Tus mundos, capturas y ajustes se quedan en su carpeta.",
                    "RTX Remix will be removed from %s. Your worlds, screenshots and settings stay in their folder.", names), Ui.LAMP);
            return;
        }
        File dir = new File(folder.getText().trim());
        work(Tr.t("Desinstalando...", "Uninstalling..."), () -> Core.uninstall(gone, dir), () -> {
            for (Ui.Pill pill : pills.keySet()) pill.setSelected(false);
            markInstalled();
            summary();
            say(Tr.t("Desinstalado: %s.", "Uninstalled: %s.", names), Ui.GOOD);
        });
    }

    private interface Job {
        void run() throws Exception;
    }

    /** Runs {@code job} off the window's thread, then {@code done} on it unless the job failed. */
    private void work(String title, Job job, Runnable done) {
        busy = true;
        install.setEnabled(false);
        save.setEnabled(false);
        launch.setVisible(false);
        undo.setVisible(false);
        remove.setVisible(false);
        cancel.setVisible(false);
        language.setEnabled(false);
        for (Ui.Pill pill : pills.keySet()) pill.setEnabled(false);
        for (Ui.Fold open : folds) if (open.isSelected()) open.doClick(0);
        progress.set(0);
        progress.setVisible(true);
        say(title, Ui.DIM);
        Thread thread = new Thread(() -> {
            Runnable end = done;
            try {
                job.run();
            } catch (Exception e) {
                String message = Core.explain(e);
                Core.log.accept("ERROR: " + message);
                end = () -> {
                    summary();
                    say(message, Ui.BAD);
                };
            }
            Runnable last = end;
            SwingUtilities.invokeLater(() -> {
                busy = false;
                language.setEnabled(true);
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
     * [--mc-dir D] [--jars D] [--ram GB] [--java-args A] [--separate] [--no-materials]}, or {@code --undo VERSION-LOADER [--mc-dir D]}, or {@code --save VERSION-LOADER [--to D]}, or for builds {@code --split JAR THIN [PAYLOAD]}
     * and {@code --merge THIN PAYLOAD OUT}, or {@code --self-test}.
     */
    public static void main(String[] args) throws Exception {
        System.setProperty("java.net.useSystemProxies", "true");
        File here = new File(Main.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        if (here.isFile()) here = here.getParentFile();
        File jars = new File(here, "jars").isDirectory() ? new File(here, "jars") : here;
        // Works before any other option: --lang es or --lang en.
        String wanted = option(args, "--lang", null);
        if (wanted != null) Tr.english = !wanted.equals("es");
        if (args.length == 0 || args[0].equals("--lang")) {
            SwingUtilities.invokeLater(() -> new Main(jars).frame.setVisible(true));
            return;
        }
        Core.log = System.out::println;
        try {
            command(args, jars);
        } catch (IOException e) {
            System.err.println("ERROR: " + Core.explain(e));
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
            case "--uninstall":
            case "--undo":
            case "--save":
                break;
            default:
                throw new Core.InstallException(Tr.t("Orden desconocida: %s", "Unknown command: %s", args[0]));
        }
        List<Core.Target> catalog = Core.catalog(new File(option(args, "--jars", jars.getPath())));
        if (args[0].equals("--list")) {
            for (Core.Target t : catalog) {
                System.out.println(t.name() + "\t" + (t.loaderVersion == null ? Tr.t("no existe", "does not exist") : t.loaderVersion) + "\t"
                        + (t.modSource == null ? "-" : t.modSource));
            }
            return;
        }
        List<Core.Target> chosen = new ArrayList<>();
        for (String name : option(args, args[0], "").split(",")) {
            chosen.add(catalog.stream().filter(t -> t.name().equalsIgnoreCase(name)).findFirst()
                    .orElseThrow(() -> new Core.InstallException(Tr.t("No existe %s", "There is no %s", name))));
        }
        if (args[0].equals("--save")) {
            for (Core.Target target : chosen) Core.saveJar(target, new File(option(args, "--to", Core.downloads().getPath())));
            return;
        }
        if (args[0].equals("--undo")) {
            Core.undo(Core.undoable(chosen, new File(option(args, "--mc-dir", Core.defaultMinecraftDir().getPath()))));
            return;
        }
        if (args[0].equals("--uninstall")) {
            Core.uninstall(chosen, new File(option(args, "--mc-dir", Core.defaultMinecraftDir().getPath())));
            return;
        }
        Core.materials = !Arrays.asList(args).contains("--no-materials");
        Core.install(chosen, new File(option(args, "--mc-dir", Core.defaultMinecraftDir().getPath())),
                Integer.parseInt(option(args, "--ram", String.valueOf(Core.recommendedRamGb(Core.totalRamGb())))),
                option(args, "--java-args", Core.DEFAULT_JAVA_ARGS), Arrays.asList(args).contains("--separate"));
    }

    private static void selfTest() {
        Tr.english = false;
        check(Tr.t("uno %s", "one %s", 1), "uno 1");
        check(Core.neoPrefix("1.21"), "21.0.");
        check(Core.neoPrefix("1.21.1"), "21.1.");
        check(Core.neoPrefix("26.3"), "26.3.0.");
        check(Core.neoPrefix("26.4.1"), "26.4.1.");
        check(Core.newest(Arrays.asList("21.1.9", "21.1.10", "21.1.10-beta"), v -> true), "21.1.10");
        check(Core.withoutEarlyWindow(""), "earlyWindowControl = false\n");
        check(Core.withoutEarlyWindow("a = 1\nearlyWindowControl = true\nearlyWindowWidth = 854\n"),
                "a = 1\nearlyWindowControl = false\nearlyWindowWidth = 854\n");
        String pack = "RTX-Remix-Materials-0.61.0.zip";
        String on = Materials.options("", pack, true, "Forge");
        check(on, "resourcePacks:[\"vanilla\",\"mod_resources\",\"file/" + pack + "\"]\nincompatibleResourcePacks:[\"file/" + pack + "\"]\n");
        check(Materials.options(on, pack, false, "Forge"), on);
        check(Materials.options(on, null, false, ""), "resourcePacks:[\"vanilla\",\"mod_resources\"]\nincompatibleResourcePacks:[]\n");
        check(Materials.options("fov:0.5\nresourcePacks:[\"fabric\",\"file/mine.zip\"]\nincompatibleResourcePacks:[\"file/mine.zip\"]\nlang:es_es\n", pack, true, "Fabric"),
                "fov:0.5\nresourcePacks:[\"vanilla\",\"fabric\",\"rtx-remix-renderer:remix_textures\",\"file/" + pack
                        + "\",\"file/mine.zip\"]\nincompatibleResourcePacks:[\"file/mine.zip\",\"file/" + pack + "\"]\nlang:es_es\n");
        String off = "resourcePacks:[\"fabric\"]\nincompatibleResourcePacks:[]\n";
        check(Materials.options(off, pack, false, "Fabric"), off);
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
