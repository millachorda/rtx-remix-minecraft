package com.nvidia.rtxremix.installer;

import com.nvidia.rtxremix.installer.gui.HudWindow;
import javafx.application.Application;
import javafx.stage.Stage;

/**
 * JavaFX application entry. Loaded only after {@link Launcher} puts the bundled
 * JavaFX jars on {@code --module-path}.
 */
public class Main extends Application {
    @Override
    public void start(Stage primaryStage) {
        HudWindow hudWindow = new HudWindow();
        hudWindow.start(primaryStage);
    }
}
