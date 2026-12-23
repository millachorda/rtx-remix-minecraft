package com.nvidia.rtxremix.installer.launcher;

import java.nio.file.Path;

public interface Launcher {
    LauncherType type();
    Path installDir();
    Path instancesDir();
    boolean isInstalled();
    void install(Path targetDir) throws Exception;
    void launch(Path instanceDir, String version, String loader) throws Exception;
}