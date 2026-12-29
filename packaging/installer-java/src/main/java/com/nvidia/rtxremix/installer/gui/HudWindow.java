package com.nvidia.rtxremix.installer.gui;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nvidia.rtxremix.installer.bundle.BundledAssets;
import com.nvidia.rtxremix.installer.core.InstallMode;
import com.nvidia.rtxremix.installer.download.DownloadManager;
import com.nvidia.rtxremix.installer.download.VerifiedDownloader;
import com.nvidia.rtxremix.installer.catalog.ProjectState;
import com.nvidia.rtxremix.installer.catalog.VersionData;
import com.nvidia.rtxremix.installer.launcher.Launcher;
import com.nvidia.rtxremix.installer.launcher.LauncherType;
import com.nvidia.rtxremix.installer.launcher.MicrosoftLauncher;
import com.nvidia.rtxremix.installer.launcher.PrismLauncher;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.effect.DropShadow;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;
import javafx.scene.text.TextAlignment;
import javafx.scene.text.TextFlow;
import javafx.stage.DirectoryChooser;
import javafx.stage.Stage;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Modern dark Minecraft-style installer HUD.
 *
 * Screens: welcome(hero) -> mode selection -> launcher selection -> install
 * options -> progress -> done.
 *
 * All long-running work runs off the JavaFX Application Thread; UI updates go
 * through {@link Platform#runLater}.
 */
public class HudWindow extends Application {
    private static final Font TITLE   = Font.font("Segoe UI", FontWeight.BOLD, 34);
    private static final Font SUB     = Font.font("Segoe UI", FontWeight.NORMAL, 15);
    private static final Font BODY    = Font.font("Segoe UI", FontWeight.NORMAL, 13);
    private static final Font SMALL   = Font.font("Segoe UI", FontWeight.NORMAL, 11);
    private static final Font MONO    = Font.font("Consolas", FontWeight.NORMAL, 12);
    private static final Font MONO_S  = Font.font("Consolas", FontWeight.NORMAL, 10);
    private static final Font ICON    = Font.font("Segoe UI Symbol", FontWeight.NORMAL, 20);
    private static final java.util.logging.Logger LOG = java.util.logging.Logger.getLogger(HudWindow.class.getName());

    private Stage primaryStage;
    private BorderPane root;
    private VBox sidebar;
    private StackPane contentArea;
    private Label statusLabel;
    private Label detailLabel;
    private ProgressBar progressBar;
    private TextArea logPanel;

    private InstallMode currentMode = InstallMode.INSTALL;
    private LauncherType selectedLauncher = LauncherType.NONE;
    private String selectedVersion = "";
    private String selectedLoader = "";
    private Path selectedDir;

    private ProjectState projectState;

    private final ExecutorService bg = Executors.newFixedThreadPool(2);
    private final DownloadManager downloadManager = new DownloadManager();
    private final VerifiedDownloader downloader = new VerifiedDownloader(downloadManager, false);

    // Bundled assets copied on install.
    private static final String MODS_MICROSOFT = "/assets/mods/microsoft/rtx-remix-renderer.jar";
    private static final String MODS_PRISM = "/assets/mods/prism/rtx-remix-renderer.jar";
    private static final String NATIVES_PREFIX = "/assets/natives/windows-x64/";
    private static final String RESOURCEPACKS_PREFIX = "/assets/resourcepacks/";

    // Progress animation state.
    private Timeline progressTween;
    private Instant progressStart;
    private long bytesDone;

    @Override
    public void start(Stage stage) {
        primaryStage = stage;
        primaryStage.setTitle("RTX Remix Minecraft Installer");
        primaryStage.setMinWidth(1100);
        primaryStage.setMinHeight(720);

        root = new BorderPane();
        root.setStyle("-fx-background-color: " + toHex(HudTheme.BG_DARK) + ";");

        buildSidebar();
        buildContent();
        root.setLeft(sidebar);
        root.setCenter(contentArea);
        root.setBottom(buildStatusBar());

        Scene scene = new Scene(root, 1150, 760);
        scene.getStylesheets().add(getClass().getResource("/hud.css").toExternalForm());
        primaryStage.setScene(scene);
        primaryStage.show();

        showWelcome();
    }

    /* ---------------- sidebar ---------------- */

    private void buildSidebar() {
        sidebar = new VBox(10);
        sidebar.setPrefWidth(240);
        sidebar.setStyle("-fx-background-color: " + toHex(HudTheme.BG_PANEL)
            + "; -fx-border-color: " + toHex(HudTheme.BORDER) + "; -fx-border-width: 0 1 0 0;");
        sidebar.setPadding(new Insets(22, 10, 22, 10));

        Label title = new Label("RTX Remix");
        title.setFont(Font.font("Segoe UI", FontWeight.BOLD, 20));
        title.setTextFill(HudTheme.ACCENT_CYAN);
        title.setAlignment(Pos.CENTER);
        title.setMaxWidth(Double.MAX_VALUE);

        Label subtitle = new Label("Minecraft Installer");
        subtitle.setFont(SMALL);
        subtitle.setTextFill(HudTheme.TEXT_SECONDARY);
        subtitle.setAlignment(Pos.CENTER);
        subtitle.setMaxWidth(Double.MAX_VALUE);

        sidebar.getChildren().addAll(title, subtitle, new Separator());

        sidebar.getChildren().addAll(
            navItem("Home", "\uF0F0", HudTheme.ACCENT_CYAN, null, e -> showWelcome()),
            navItem("Install", "\uF01C", HudTheme.ACCENT_GREEN, InstallMode.INSTALL, e -> setMode(InstallMode.INSTALL)),
            navItem("Upgrade", "\uF055", HudTheme.ACCENT_AMBER, InstallMode.UPGRADE, e -> setMode(InstallMode.UPGRADE)),
            navItem("Repair", "\uF0AE", HudTheme.ACCENT_AMBER, InstallMode.REPAIR, e -> setMode(InstallMode.REPAIR)),
            navItem("Uninstall", "\uF057", HudTheme.ACCENT_RED, InstallMode.UNINSTALL, e -> setMode(InstallMode.UNINSTALL)),
            navItem("Export", "\uF019", HudTheme.ACCENT_CYAN, InstallMode.EXPORT, e -> setMode(InstallMode.EXPORT))
        );

        VBox.setVgrow(sidebar, Priority.ALWAYS);
        Label spacer = new Label();
        VBox.setVgrow(spacer, Priority.ALWAYS);
        sidebar.getChildren().add(spacer);

        Label version = new Label("v1.0.0");
        version.setFont(Font.font("Consolas", FontWeight.NORMAL, 10));
        version.setTextFill(HudTheme.TEXT_DIM);
        version.setAlignment(Pos.CENTER);
        sidebar.getChildren().add(version);
    }

    private VBox navItem(String label, String icon, Color accent, InstallMode mode, javafx.event.EventHandler<javafx.event.ActionEvent> onAction) {
        Button btn = new Button(label);
        btn.setGraphic(new Text(icon));
        btn.setFont(BODY);
        btn.setTextFill(HudTheme.TEXT_PRIMARY);
        btn.setGraphicTextGap(10);
        btn.setMaxWidth(Double.MAX_VALUE);
        btn.setPrefHeight(40);
        btn.setAlignment(Pos.CENTER_LEFT);
        btn.setPadding(new Insets(0, 12, 0, 14));
        btn.setStyle("-fx-background-color: transparent; -fx-border: none; -fx-text-fill: " + toHex(HudTheme.TEXT_SECONDARY) + ";");
        btn.setOnMouseEntered(e -> btn.setStyle("-fx-background-color: " + toHex(HudTheme.BG_SURFACE)
            + "; -fx-text-fill: " + toHex(HudTheme.TEXT_PRIMARY) + "; -fx-border: none;"));
        btn.setOnMouseExited(e -> btn.setStyle("-fx-background-color: transparent; -fx-border: none; -fx-text-fill: " + toHex(HudTheme.TEXT_SECONDARY) + ";"));
        if (onAction != null) btn.setOnAction(onAction);
        btn.setUserData(mode);
        return new VBox(4, btn);
    }

    /* ---------------- content area ---------------- */

    private void buildContent() {
        contentArea = new StackPane();
        contentArea.setPadding(new Insets(0));
    }

    private void fadeIn(javafx.scene.Node node) {
        node.setOpacity(0);
        Timeline t = new Timeline(
            new KeyFrame(javafx.util.Duration.ZERO, new javafx.animation.KeyValue(node.opacityProperty(), 0)),
            new KeyFrame(javafx.util.Duration.millis(300), new javafx.animation.KeyValue(node.opacityProperty(), 1))
        );
        t.play();
    }

    private void clearContent() {
        contentArea.getChildren().clear();
    }

    /* ---------------- welcome / hero ---------------- */

    private void showWelcome() {
        clearContent();

        VBox container = new VBox(20);
        container.setAlignment(Pos.CENTER);
        container.setPadding(new Insets(60, 40, 40, 40));
        container.setMaxWidth(Double.MAX_VALUE);
        container.setMaxHeight(Double.MAX_VALUE);

        TextFlow hero = new TextFlow();
        hero.setTextAlignment(TextAlignment.CENTER);
        hero.setLineSpacing(6);
        Text line1 = new Text("RTX Remix");
        line1.setFont(Font.font("Segoe UI", FontWeight.BOLD, 40));
        line1.setFill(HudTheme.TEXT_PRIMARY);
        Text line2 = new Text("for Minecraft");
        line2.setFont(Font.font("Segoe UI", FontWeight.BOLD, 40));
        line2.setFill(HudTheme.ACCENT_GREEN);
        hero.getChildren().addAll(line1, line2);

        Label tagline = new Label("Modern path-traced Minecraft, powered by NVIDIA RTX Remix.");
        tagline.setFont(SUB);
        tagline.setTextFill(HudTheme.TEXT_SECONDARY);

        Button getStarted = new Button("Get Started");
        getStarted.setPrefWidth(200);
        getStarted.setPrefHeight(46);
        getStarted.setFont(Font.font("Segoe UI", FontWeight.BOLD, 14));
        getStarted.setStyle("-fx-background-color: " + toHex(HudTheme.ACCENT_GREEN)
            + "; -fx-text-fill: #000000; -fx-background-radius: 8; -fx-border: none;");
        getStarted.setOnMouseEntered(e -> getStarted.setStyle("-fx-background-color: #33ffaa; -fx-text-fill: #000000; -fx-background-radius: 8; -fx-border: none;"));
        getStarted.setOnMouseExited(e -> getStarted.setStyle("-fx-background-color: " + toHex(HudTheme.ACCENT_GREEN)
            + "; -fx-text-fill: #000000; -fx-background-radius: 8; -fx-border: none;"));
        getStarted.setOnAction(e -> showModeSelection());

        container.getChildren().addAll(hero, tagline, getStarted);
        contentArea.getChildren().add(container);
        fadeIn(contentArea);
    }

    /* ---------------- mode selection ---------------- */

    private void showModeSelection() {
        clearContent();

        VBox container = new VBox(24);
        container.setAlignment(Pos.TOP_CENTER);
        container.setPadding(new Insets(40, 40, 40, 40));
        container.setMaxWidth(Double.MAX_VALUE);

        Label heading = new Label("Choose an action");
        heading.setFont(TITLE);
        heading.setTextFill(HudTheme.TEXT_PRIMARY);

        Label sub = new Label("Pick what you want to do with RTX Remix for Minecraft.");
        sub.setFont(SUB);
        sub.setTextFill(HudTheme.TEXT_SECONDARY);

        VBox modes = new VBox(14);
        modes.setAlignment(Pos.CENTER);

        modes.getChildren().addAll(
            modeCard("Install", "\uF01C", "Fresh install of RTX Remix Minecraft", HudTheme.ACCENT_GREEN, InstallMode.INSTALL),
            modeCard("Upgrade", "\uF055", "Upgrade an existing installation", HudTheme.ACCENT_AMBER, InstallMode.UPGRADE),
            modeCard("Repair", "\uF0AE", "Repair broken or missing files", HudTheme.ACCENT_AMBER, InstallMode.REPAIR),
            modeCard("Uninstall", "\uF057", "Remove RTX Remix Minecraft", HudTheme.ACCENT_RED, InstallMode.UNINSTALL),
            modeCard("Export", "\uF019", "Export installation package", HudTheme.ACCENT_CYAN, InstallMode.EXPORT)
        );

        container.getChildren().addAll(heading, sub, modes);
        contentArea.getChildren().add(container);
        fadeIn(contentArea);
    }

    private VBox modeCard(String title, String icon, String desc, Color accent, InstallMode mode) {
        VBox card = new VBox(12);
        card.setPrefWidth(320);
        card.setPrefHeight(190);
        card.setAlignment(Pos.CENTER);
        card.setPadding(new Insets(20));
        card.setStyle("-fx-background-color: " + toHex(HudTheme.BG_PANEL)
            + "; -fx-border-color: " + toHex(HudTheme.BORDER) + "; -fx-border-width: 1;"
            + "; -fx-background-radius: 12; -fx-border-radius: 12;");
        card.setEffect(new DropShadow(18, Color.color(0, 0, 0, 0.35)));

        Text ico = new Text(icon);
        ico.setFont(Font.font("Segoe UI Symbol", FontWeight.NORMAL, 30));
        ico.setFill(accent);

        Label t = new Label(title);
        t.setFont(Font.font("Segoe UI", FontWeight.BOLD, 20));
        t.setTextFill(HudTheme.TEXT_PRIMARY);

        Label d = new Label(desc);
        d.setFont(BODY);
        d.setTextFill(HudTheme.TEXT_SECONDARY);
        d.setWrapText(true);
        d.setMaxWidth(260);
        d.setAlignment(Pos.CENTER);

        Button btn = new Button("Select");
        btn.setPrefWidth(110);
        btn.setPrefHeight(36);
        btn.setFont(Font.font("Segoe UI", FontWeight.BOLD, 13));
        btn.setStyle("-fx-background-color: " + toHex(accent)
            + "; -fx-text-fill: #000000; -fx-background-radius: 8; -fx-border: none;");
        btn.setOnMouseEntered(e -> btn.setStyle("-fx-background-color: " + toHex(accent).replace("00ff", "33ff").replace("00d4", "33e0").replace("ffb8", "ffc6").replace("ff44", "ff77").replace("b86c", "d090")
            + "; -fx-text-fill: #000000; -fx-background-radius: 8; -fx-border: none;"));
        btn.setOnMouseExited(e -> btn.setStyle("-fx-background-color: " + toHex(accent)
            + "; -fx-text-fill: #000000; -fx-background-radius: 8; -fx-border: none;"));
        btn.setOnAction(e -> setMode(mode));

        card.getChildren().addAll(ico, t, d, btn);
        return card;
    }

    /* ---------------- launcher selection ---------------- */

    private void setMode(InstallMode mode) {
        currentMode = mode;
        selectedLauncher = LauncherType.NONE;
        showLauncherSelection();
    }

    private void showLauncherSelection() {
        clearContent();

        VBox container = new VBox(24);
        container.setAlignment(Pos.TOP_CENTER);
        container.setPadding(new Insets(40, 40, 40, 40));
        container.setMaxWidth(Double.MAX_VALUE);

        Label heading = new Label("Select Launcher");
        heading.setFont(TITLE);
        heading.setTextFill(HudTheme.TEXT_PRIMARY);

        Label sub = new Label("Mode: " + currentMode);
        sub.setFont(SUB);
        sub.setTextFill(HudTheme.TEXT_SECONDARY);

        HBox launchers = new HBox(20);
        launchers.setAlignment(Pos.CENTER);
        launchers.getChildren().addAll(
            launcherCard("Microsoft Launcher", "\uF007", "Install into the default .minecraft directory",
                HudTheme.ACCENT_CYAN, LauncherType.MICROSOFT),
            launcherCard("Prism Launcher", "\uF04B", "Portable Prism with RTX Remix profile",
                HudTheme.ACCENT_GREEN, LauncherType.PRISM)
        );

        Button back = new Button("Back");
        back.setPrefWidth(100);
        back.setPrefHeight(36);
        back.setStyle("-fx-background-color: " + toHex(HudTheme.BG_SURFACE)
            + "; -fx-text-fill: " + toHex(HudTheme.TEXT_SECONDARY)
            + "; -fx-border-color: " + toHex(HudTheme.BORDER) + "; -fx-border-width: 1; -fx-background-radius: 8;");
        back.setOnAction(e -> showModeSelection());

        container.getChildren().addAll(heading, sub, launchers, back);
        contentArea.getChildren().add(container);
        fadeIn(contentArea);
    }

    private VBox launcherCard(String title, String icon, String desc, Color accent, LauncherType type) {
        VBox card = new VBox(12);
        card.setPrefWidth(300);
        card.setPrefHeight(200);
        card.setAlignment(Pos.CENTER);
        card.setPadding(new Insets(20));
        card.setStyle("-fx-background-color: " + toHex(HudTheme.BG_PANEL)
            + "; -fx-border-color: " + toHex(HudTheme.BORDER) + "; -fx-border-width: 1;"
            + "; -fx-background-radius: 12; -fx-border-radius: 12;");
        card.setEffect(new DropShadow(18, Color.color(0, 0, 0, 0.35)));
        card.setOnMouseEntered(e -> card.setStyle("-fx-background-color: " + toHex(HudTheme.BG_SURFACE)
            + "; -fx-border-color: " + toHex(accent) + "; -fx-border-width: 1;"
            + "; -fx-background-radius: 12; -fx-border-radius: 12;"));
        card.setOnMouseExited(e -> card.setStyle("-fx-background-color: " + toHex(HudTheme.BG_PANEL)
            + "; -fx-border-color: " + toHex(HudTheme.BORDER) + "; -fx-border-width: 1;"
            + "; -fx-background-radius: 12; -fx-border-radius: 12;"));

        Text ico = new Text(icon);
        ico.setFont(ICON);
        ico.setFill(accent);

        Label t = new Label(title);
        t.setFont(Font.font("Segoe UI", FontWeight.BOLD, 18));
        t.setTextFill(HudTheme.TEXT_PRIMARY);

        Label d = new Label(desc);
        d.setFont(BODY);
        d.setTextFill(HudTheme.TEXT_SECONDARY);
        d.setWrapText(true);
        d.setMaxWidth(240);
        d.setAlignment(Pos.CENTER);

        Button btn = new Button("Select");
        btn.setPrefWidth(110);
        btn.setPrefHeight(36);
        btn.setFont(Font.font("Segoe UI", FontWeight.BOLD, 13));
        btn.setStyle("-fx-background-color: " + toHex(accent)
            + "; -fx-text-fill: #000000; -fx-background-radius: 8; -fx-border: none;");
        btn.setOnMouseEntered(e -> btn.setStyle("-fx-background-color: " + toHex(accent)
            + "; -fx-text-fill: #000000; -fx-background-radius: 8; -fx-border: none; -fx-opacity: 0.9;"));
        btn.setOnMouseExited(e -> btn.setStyle("-fx-background-color: " + toHex(accent)
            + "; -fx-text-fill: #000000; -fx-background-radius: 8; -fx-border: none; -fx-opacity: 1;"));
        btn.setOnAction(e -> {
            selectedLauncher = type;
            showInstallOptions();
        });

        card.getChildren().addAll(ico, t, d, btn);
        return card;
    }

    /* ---------------- install options ---------------- */

    private void showInstallOptions() {
        clearContent();

        VBox container = new VBox(20);
        container.setAlignment(Pos.TOP_CENTER);
        container.setPadding(new Insets(40, 60, 40, 60));
        container.setMaxWidth(Double.MAX_VALUE);

        Label heading = new Label("Install Options");
        heading.setFont(TITLE);
        heading.setTextFill(HudTheme.TEXT_PRIMARY);

        GridPane form = new GridPane();
        form.setHgap(18);
        form.setVgap(14);
        form.setAlignment(Pos.CENTER);

        // Build version choices from project-state.json
        List<String> versionChoices = buildVersionChoices();
        // Fallback to guaranteed minimum if buildVersionChoices returned empty (should not happen since we hardcode 1.18)
        if (versionChoices.isEmpty()) {
            versionChoices = List.of("1.18", "1.18.1", "1.18.2");
        }

        // Build loader choices per version from project-state.json
        // We'll use a combined list showing all loaders for the selected version
        List<String> loaderChoices = List.of("fabric", "forge", "neoforge");

        FormField versionField = field("Minecraft Version", selectedVersion.isEmpty() ? "26.3" : selectedVersion, versionChoices, true);
        FormField loaderField   = field("Loader", selectedLoader.isEmpty() ? "fabric" : selectedLoader, loaderChoices, true);

        HBox dirRow = new HBox(10);
        dirRow.setAlignment(Pos.CENTER_LEFT);
        Label dirLabel = new Label("Install Directory");
        dirLabel.setFont(BODY);
        dirLabel.setTextFill(HudTheme.TEXT_PRIMARY);
        TextField dirField = new TextField();
        dirField.setPrefWidth(300);
        dirField.setPromptText("default directory");
        styleInput(dirField);
        Button browseBtn = new Button("Browse...");
        styleButton(browseBtn, HudTheme.ACCENT_CYAN, false);
        browseBtn.setOnAction(e -> {
            DirectoryChooser chooser = new DirectoryChooser();
            chooser.setTitle("Select install directory");
            Path d = chooser.showDialog(primaryStage) != null ? chooser.showDialog(primaryStage).toPath() : null;
            if (d != null) dirField.setText(d.toString());
        });
        dirRow.getChildren().addAll(dirLabel, dirField, browseBtn);

        CheckBox createShortcut = new CheckBox("Create desktop shortcut");
        createShortcut.setFont(BODY);
        createShortcut.setTextFill(HudTheme.TEXT_PRIMARY);
        styleCheck(createShortcut);

        CheckBox launchAfter = new CheckBox("Launch Minecraft after install");
        launchAfter.setFont(BODY);
        launchAfter.setTextFill(HudTheme.TEXT_PRIMARY);
        launchAfter.setSelected(true);
        styleCheck(launchAfter);

        form.add(versionField.box, 0, 0);
        form.add(loaderField.box, 0, 1);
        form.add(dirRow, 0, 2);

        Button installBtn = new Button("Begin Installation");
        installBtn.setPrefWidth(240);
        installBtn.setPrefHeight(48);
        installBtn.setFont(Font.font("Segoe UI", FontWeight.BOLD, 15));
        styleButton(installBtn, HudTheme.ACCENT_GREEN, true);
        installBtn.setOnAction(e -> {
            selectedVersion = versionField.value();
            selectedLoader = loaderField.value();
            String dirText = dirField.getText();
            selectedDir = (dirText == null || dirText.isBlank())
                ? defaultInstallDir()
                : Paths.get(dirText);
            runInstall(createShortcut.isSelected(), launchAfter.isSelected());
        });

        Button backBtn = new Button("Back");
        backBtn.setPrefWidth(100);
        backBtn.setPrefHeight(36);
        styleButton(backBtn, HudTheme.BG_SURFACE, false);
        backBtn.setOnAction(e -> showLauncherSelection());

        VBox btnRow = new VBox(12);
        btnRow.setAlignment(Pos.CENTER);
        btnRow.getChildren().addAll(installBtn, backBtn);

        VBox formWrap = new VBox(16);
        formWrap.setAlignment(Pos.CENTER);
        formWrap.getChildren().addAll(form, dirRow, createShortcut, launchAfter, btnRow);

        container.getChildren().addAll(heading, formWrap);
        contentArea.getChildren().add(container);
        fadeIn(contentArea);
    }

    private FormField field(String label, String value, List<String> items, boolean combo) {
        VBox wrap = new VBox(8);
        wrap.setAlignment(Pos.CENTER_LEFT);
        Label l = new Label(label);
        l.setFont(BODY);
        l.setTextFill(HudTheme.TEXT_PRIMARY);
        ComboBox<String> box = new ComboBox<>();
        box.getItems().addAll(items);
        box.setValue(value);
        box.setPrefWidth(220);
        styleInput(box);
        wrap.getChildren().addAll(l, box);
        return new FormField(wrap, box);
    }

    private void styleInput(javafx.scene.control.Control c) {
        c.setStyle("-fx-background-color: " + toHex(HudTheme.BG_SURFACE)
            + "; -fx-text-fill: " + toHex(HudTheme.TEXT_PRIMARY)
            + "; -fx-border-color: " + toHex(HudTheme.BORDER) + "; -fx-border-width: 1;"
            + "; -fx-background-radius: 8; -fx-border-radius: 8;");
    }

    private void styleButton(Button b, Color accent, boolean primary) {
        if (primary) {
            b.setStyle("-fx-background-color: " + toHex(accent)
                + "; -fx-text-fill: #000000; -fx-background-radius: 10; -fx-border: none;");
            b.setOnMouseEntered(e -> b.setStyle("-fx-background-color: " + toHex(accent)
                + "; -fx-text-fill: #000000; -fx-background-radius: 10; -fx-border: none; -fx-opacity: 0.9;"));
            b.setOnMouseExited(e -> b.setStyle("-fx-background-color: " + toHex(accent)
                + "; -fx-text-fill: #000000; -fx-background-radius: 10; -fx-border: none; -fx-opacity: 1;"));
        } else {
            b.setStyle("-fx-background-color: " + toHex(accent)
                + "; -fx-text-fill: " + toHex(HudTheme.TEXT_PRIMARY)
                + "; -fx-border-color: " + toHex(HudTheme.BORDER) + "; -fx-border-width: 1;"
                + "; -fx-background-radius: 8; -fx-border-radius: 8;");
            b.setOnMouseEntered(e -> b.setStyle("-fx-background-color: " + toHex(HudTheme.BG_SURFACE_HI)
                + "; -fx-text-fill: " + toHex(HudTheme.TEXT_PRIMARY)
                + "; -fx-border-color: " + toHex(HudTheme.BORDER_BRIGHT) + "; -fx-border-width: 1;"
                + "; -fx-background-radius: 8; -fx-border-radius: 8;"));
            b.setOnMouseExited(e -> b.setStyle("-fx-background-color: " + toHex(accent)
                + "; -fx-text-fill: " + toHex(HudTheme.TEXT_PRIMARY)
                + "; -fx-border-color: " + toHex(HudTheme.BORDER) + "; -fx-border-width: 1;"
                + "; -fx-background-radius: 8; -fx-border-radius: 8;"));
        }
    }

    private void styleCheck(CheckBox c) {
        c.setStyle("-fx-text-fill: " + toHex(HudTheme.TEXT_PRIMARY) + ";");
    }

    private void loadProjectState() {
        try (InputStream in = getClass().getResourceAsStream(BundledAssets.PROJECT_STATE)) {
            if (in != null) {
                String content = new String(in.readAllBytes());
                ObjectMapper mapper = new ObjectMapper();
                projectState = mapper.readValue(content, ProjectState.class);
            } else {
                projectState = null;
            }
        } catch (Exception e) {
            if (LOG != null) LOG.warning("Failed to load project-state.json: " + e.getMessage());
            projectState = null;
        }
    }

    /** Build version choices: guaranteed minimum 1.18/1.18.1/1.18.2 + dynamic Mojang API list. */
    private List<String> buildVersionChoices() {
        List<String> choices = new ArrayList<>();
        // Always include the three guaranteed minimum versions
        choices.add("1.18");
        choices.add("1.18.1");
        choices.add("1.18.2");

        // If project state loaded, also include its versions
        if (projectState != null && projectState.versions() != null) {
            for (String ver : projectState.versions().keySet()) {
                if (!choices.contains(ver)) {
                    choices.add(ver);
                }
            }
        }

        // Attempt to fetch available versions from Mojang installer API
        try {
            URL api = new URL("https://launchermeta.mojang.com/mc/game/version_manifest.json");
            HttpURLConnection conn = (HttpURLConnection) api.openConnection();
            conn.setConnectTimeout(10_000);
            conn.setReadTimeout(10_000);
            conn.setRequestMethod("GET");
            if (conn.getResponseCode() == 200) {
                StringBuilder body = new StringBuilder();
                try (var in = conn.getInputStream()) {
                    body.append(new String(in.readAllBytes(), "UTF-8"));
                }
                // Parse JSON manually for version list (no extra dep)
                ObjectMapper mapper = new ObjectMapper();
                Map<String, Object> manifest = mapper.readValue(body.toString(), Map.class);
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> versions = (List<Map<String, Object>>) manifest.get("versions");
                if (versions != null) {
                    for (Map<String, Object> v : versions) {
                        String id = (String) v.get("id");
                        if (id != null) {
                            // Only add versions >= 1.18 and not already in choices
                            if (!choices.contains(id) && id.compareTo("1.18") >= 0) {
                                choices.add(id);
                            }
                        }
                    }
                }
            }
            conn.disconnect();
        } catch (Exception ignored) {
            // API failed — keep guaranteed minimum + project-state versions already added
        }

        // Deduplicate while preserving order
        List<String> dedup = new ArrayList<>();
        for (String v : choices) {
            if (!dedup.contains(v)) dedup.add(v);
        }
        return dedup;
    }

    private Path defaultInstallDir() {
        switch (selectedLauncher) {
            case MICROSOFT:
                return Paths.get(System.getProperty("user.home"))
                    .resolve("AppData").resolve("Roaming").resolve(".minecraft");
            case PRISM:
                return Paths.get(System.getProperty("user.home"))
                    .resolve("AppData").resolve("Local").resolve("RtxRemixMinecraft")
                    .resolve("PrismLauncher").resolve("instances")
                    .resolve("NVIDIA RTX Remix for Minecraft").resolve(".minecraft");
            default:
                return Paths.get(System.getProperty("user.home")).resolve(".minecraft");
        }
    }

    /* ---------------- progress screen ---------------- */

    private void runInstall(boolean shortcut, boolean launchAfter) {
        clearContent();

        VBox container = new VBox(18);
        container.setAlignment(Pos.TOP_CENTER);
        container.setPadding(new Insets(40, 80, 40, 80));
        container.setMaxWidth(Double.MAX_VALUE);

        Label heading = new Label("Installing RTX Remix");
        heading.setFont(TITLE);
        heading.setTextFill(HudTheme.TEXT_PRIMARY);

        Label detail = new Label("Preparing...");
        detail.setFont(SUB);
        detail.setTextFill(HudTheme.TEXT_SECONDARY);

        HBox progressWrap = new HBox(12);
        progressWrap.setAlignment(Pos.CENTER);
        ProgressBar bar = new ProgressBar();
        bar.setPrefWidth(360);
        bar.setPrefHeight(16);
        bar.setProgress(-1);
        Label pct = new Label("0%");
        pct.setFont(MONO);
        pct.setTextFill(HudTheme.TEXT_PRIMARY);
        progressWrap.getChildren().addAll(bar, pct);

        Label speed = new Label("-- B/s");
        speed.setFont(MONO_S);
        speed.setTextFill(HudTheme.TEXT_SECONDARY);
        Label eta = new Label("ETA: --");
        eta.setFont(MONO_S);
        eta.setTextFill(HudTheme.TEXT_SECONDARY);
        HBox stats = new HBox(20);
        stats.setAlignment(Pos.CENTER);
        stats.getChildren().addAll(speed, eta);

        TextArea log = new TextArea();
        log.setEditable(false);
        log.setPrefWidth(760);
        log.setPrefHeight(300);
        log.setStyle("-fx-background-color: " + toHex(HudTheme.BG_DARK)
            + "; -fx-text-fill: " + toHex(HudTheme.TEXT_PRIMARY)
            + "; -fx-font-family: 'Consolas', monospace; -fx-font-size: 11;");

        container.getChildren().addAll(heading, detail, progressWrap, stats, log);
        contentArea.getChildren().add(container);
        fadeIn(contentArea);

        statusLabel = detail;
        progressBar = bar;
        logPanel = log;

        progressStart = Instant.now();
        bytesDone = 0;
        progressTween = new Timeline(new KeyFrame(javafx.util.Duration.millis(200), ev -> {
            double p = bar.getProgress();
            if (p < 0) p = 0;
            double t = java.time.Duration.between(progressStart, Instant.now()).toMillis() / 1000.0;
            double bps = t > 0 ? bytesDone / t : 0;
            speed.setText(formatBytes((long) bps) + "/s");
            pct.setText(Math.round(p * 100) + "%");
            eta.setText(p > 0 ? "ETA: ~" + Math.round((1 - p) / p * t) + "s" : "ETA: --");
        }));
        progressTween.setCycleCount(Timeline.INDEFINITE);
        progressTween.play();

        bg.submit(() -> {
            try {
                performInstall(log, detail, bar);
                progressTween.stop();
                Platform.runLater(() -> showDone(true, shortcut, launchAfter));
            } catch (Throwable t) {
                progressTween.stop();
                t.printStackTrace();
                Platform.runLater(() -> {
                    appendLog("ERROR: " + t.getMessage());
                    showDone(false, shortcut, launchAfter);
                });
            }
        });
    }

    /* ---------------- core install ---------------- */

    private void performInstall(TextArea log, Label detail, ProgressBar bar) throws Exception {
        appendLog("Mode: " + currentMode);
        appendLog("Launcher: " + selectedLauncher);
        appendLog("Minecraft: " + selectedVersion + " / loader: " + selectedLoader);
        appendLog("Target dir: " + selectedDir);

        setStatus(detail, "Validating target directory...", 0.05, log, bar);
        Files.createDirectories(selectedDir);

        Launcher launcher = createLauncher();
        setStatus(detail, "Running launcher install...", 0.50, log, bar);
        launcher.install(selectedDir);

        setStatus(detail, "Installing mod files...", 0.85, log, bar);
        installModFiles(log);

        setStatus(detail, "Done.", 1.0, log, bar);
        appendLog("Installation complete.");
        bytesDone = 100;
    }

    private Launcher createLauncher() {
        return switch (selectedLauncher) {
            case MICROSOFT -> new MicrosoftLauncher();
            case PRISM -> new PrismLauncher();
            default -> throw new IllegalStateException("No launcher selected");
        };
    }

    private void installModFiles(TextArea log) throws Exception {
        appendLog("Installing mod files...");
        Launcher launcher = createLauncher();
        launcher.install(selectedDir);

        appendLog("Mod JAR copied to " + selectedDir.resolve("mods"));
        appendLog("Natives copied to " + selectedDir.resolve("natives"));
        appendLog("Resource packs copied to " + selectedDir.resolve("resourcepacks"));
        appendLog("rtx.conf written to " + selectedDir.resolve("rtx.conf"));
    }

    /* ---------------- done screen ---------------- */

    private void showDone(boolean success, boolean shortcut, boolean launchAfter) {
        clearContent();

        VBox container = new VBox(24);
        container.setAlignment(Pos.CENTER);
        container.setPadding(new Insets(60, 60, 60, 60));
        container.setMaxWidth(Double.MAX_VALUE);
        container.setMaxHeight(Double.MAX_VALUE);

        Label heading = new Label(success ? "Installation Complete" : "Installation Failed");
        heading.setFont(TITLE);
        heading.setTextFill(success ? HudTheme.ACCENT_GREEN : HudTheme.ACCENT_RED);

        Label detail = new Label(success
            ? "RTX Remix is installed at " + selectedDir
            : "See the log above for details.");
        detail.setFont(SUB);
        detail.setTextFill(HudTheme.TEXT_SECONDARY);
        detail.setWrapText(true);
        detail.setMaxWidth(500);
        detail.setAlignment(Pos.CENTER);

        VBox summary = new VBox(8);
        summary.setAlignment(Pos.CENTER);
        if (success) {
            summary.getChildren().addAll(
                kvRow("Mode", currentMode.toString()),
                kvRow("Launcher", selectedLauncher.toString()),
                kvRow("Minecraft", selectedVersion + " / " + selectedLoader),
                kvRow("Directory", selectedDir.toString())
            );
            summary.setPadding(new Insets(16, 24, 16, 24));
            summary.setStyle("-fx-background-color: " + toHex(HudTheme.BG_PANEL)
                + "; -fx-border-color: " + toHex(HudTheme.BORDER) + "; -fx-border-width: 1;"
                + "; -fx-background-radius: 10; -fx-border-radius: 10;");
        }

        Button playBtn = new Button("Play");
        playBtn.setPrefWidth(130);
        playBtn.setPrefHeight(46);
        playBtn.setFont(Font.font("Segoe UI", FontWeight.BOLD, 14));
        styleButton(playBtn, HudTheme.ACCENT_GREEN, true);
        playBtn.setVisible(success);
        playBtn.setOnAction(e -> {
            try {
                Launcher launcher = createLauncher();
                launcher.launch(selectedDir, selectedVersion, selectedLoader);
                appendLog("Launching Minecraft...");
            } catch (Exception ex) {
                appendLog("Launch failed: " + ex.getMessage());
            }
        });

        Button openBtn = new Button("Open Folder");
        openBtn.setPrefWidth(130);
        openBtn.setPrefHeight(46);
        openBtn.setFont(Font.font("Segoe UI", FontWeight.BOLD, 14));
        styleButton(openBtn, HudTheme.ACCENT_CYAN, false);
        openBtn.setVisible(success);
        openBtn.setOnAction(e -> {
            try {
                java.awt.Desktop.getDesktop().open(selectedDir.toFile());
            } catch (Exception ex) {
                appendLog("Open folder failed: " + ex.getMessage());
            }
        });

        Button doneBtn = new Button("Done");
        doneBtn.setPrefWidth(130);
        doneBtn.setPrefHeight(46);
        doneBtn.setFont(Font.font("Segoe UI", FontWeight.BOLD, 14));
        styleButton(doneBtn, HudTheme.BG_SURFACE, false);
        doneBtn.setOnAction(e -> Platform.exit());

        HBox btnRow = new HBox(14);
        btnRow.setAlignment(Pos.CENTER);
        btnRow.getChildren().addAll(playBtn, openBtn, doneBtn);

        container.getChildren().addAll(heading, detail, summary, btnRow);
        contentArea.getChildren().add(container);
        fadeIn(contentArea);
    }

    private javafx.scene.Node kvRow(String k, String v) {
        HBox row = new HBox(12);
        row.setAlignment(Pos.CENTER_LEFT);
        Label kk = new Label(k);
        kk.setFont(SMALL);
        kk.setTextFill(HudTheme.TEXT_SECONDARY);
        Label vv = new Label(v);
        vv.setFont(Font.font("Consolas", FontWeight.NORMAL, 12));
        vv.setTextFill(HudTheme.TEXT_PRIMARY);
        vv.setMinWidth(140);
        row.getChildren().addAll(kk, vv);
        return row;
    }

    /* ---------------- status bar ---------------- */

    private BorderPane buildStatusBar() {
        BorderPane statusBar = new BorderPane();
        statusBar.setPrefHeight(150);
        statusBar.setStyle("-fx-background-color: " + toHex(HudTheme.BG_PANEL)
            + "; -fx-border-color: " + toHex(HudTheme.BORDER) + "; -fx-border-width: 1 0 0 0;");

        VBox left = new VBox(4);
        statusLabel = new Label("Ready");
        statusLabel.setTextFill(HudTheme.TEXT_PRIMARY);
        statusLabel.setFont(BODY);
        detailLabel = new Label("Select a mode to begin");
        detailLabel.setTextFill(HudTheme.TEXT_SECONDARY);
        detailLabel.setFont(SMALL);
        left.getChildren().addAll(statusLabel, detailLabel);
        left.setPadding(new Insets(10, 20, 10, 20));

        VBox right = new VBox(4);
        progressBar = new ProgressBar();
        progressBar.setPrefWidth(200);
        progressBar.setProgress(-1);
        right.getChildren().add(progressBar);
        right.setPadding(new Insets(10, 20, 10, 20));
        right.setAlignment(Pos.CENTER_RIGHT);

        logPanel = new TextArea();
        logPanel.setEditable(false);
        logPanel.setPrefHeight(70);
        logPanel.setStyle("-fx-background-color: " + toHex(HudTheme.BG_DARK)
            + "; -fx-text-fill: " + toHex(HudTheme.TEXT_DIM)
            + "; -fx-border-color: " + toHex(HudTheme.BORDER) + "; -fx-border-width: 1 0 0 0;"
            + "; -fx-font-family: 'Consolas', monospace; -fx-font-size: 10;");

        VBox logContainer = new VBox(4);
        Label logTitle = new Label("Log");
        logTitle.setTextFill(HudTheme.TEXT_DIM);
        logTitle.setFont(SMALL);
        logContainer.getChildren().addAll(logTitle, logPanel);
        logContainer.setPadding(new Insets(10, 20, 10, 20));

        statusBar.setLeft(left);
        statusBar.setCenter(logContainer);
        statusBar.setRight(right);
        return statusBar;
    }

    public void setStatus(String status, String detail) {
        Platform.runLater(() -> {
            if (statusLabel != null) statusLabel.setText(status);
            if (detailLabel != null && detail != null) detailLabel.setText(detail);
        });
    }

    public void setProgress(double progress) {
        Platform.runLater(() -> {
            if (progressBar != null) progressBar.setProgress(progress);
        });
    }

    public void appendLog(String message) {
        appendLog(message, HudTheme.STATUS_INFO);
    }

    public void appendLog(String message, Color color) {
        Platform.runLater(() -> {
            if (logPanel == null) return;
            String level = "info";
            if (message.startsWith("[ERROR]") || message.startsWith("ERROR")) level = "error";
            else if (message.startsWith("[SUCCESS]") || message.startsWith("SUCCESS")) level = "success";
            else if (message.startsWith("[WARN]") || message.startsWith("WARNING")) level = "warning";
            String tag = "[" + java.time.LocalTime.now().toString().substring(0, 8) + "] ";
            logPanel.appendText(tag + message + "\n");
            logPanel.selectEnd();
        });
    }

    private void setStatus(Label detail, String text, double progress, TextArea log, ProgressBar bar) {
        Platform.runLater(() -> {
            detail.setText(text);
            bar.setProgress(progress);
            if (log != null) {
                log.appendText(text + "\n");
                log.selectEnd();
            }
        });
    }

    private String toHex(Color c) {
        return String.format("#%02X%02X%02X",
            (int)(c.getRed() * 255),
            (int)(c.getGreen() * 255),
            (int)(c.getBlue() * 255));
    }

    private String formatBytes(long b) {
        if (b < 1024) return b + " B";
        if (b < 1024 * 1024) return String.format("%.1f KB", b / 1024.0);
        if (b < 1024L * 1024 * 1024) return String.format("%.1f MB", b / (1024.0 * 1024));
        return String.format("%.1f GB", b / (1024.0 * 1024 * 1024));
    }

    /* ---------------- helpers ---------------- */

    private static final class FormField {
        final VBox wrap;
        final ComboBox<String> box;
        FormField(VBox wrap, ComboBox<String> box) { this.wrap = wrap; this.box = box; }
        String value() { return box.getValue(); }
    }
}
