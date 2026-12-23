package com.nvidia.rtxremix.installer.bundle;

/**
 * Constants for embedded resource paths inside the installer fat JAR.
 * All paths are classpath resources bundled under /assets/...
 */
public final class BundledAssets {

    public static final String PROJECT_STATE = "/assets/project-state.json";

    public static final String MODS_FABRIC = "/assets/mods/fabric/";
    public static final String MODS_FORGE = "/assets/mods/forge/";
    public static final String MODS_NEOFORGE = "/assets/mods/neoforge/";

    public static final String NATIVES_WINDOWS_X64 = "/assets/natives/windows-x64/";

    public static final String ARTPACKS = "/assets/artpacks/";
    public static final String WORLD = "/assets/world/";

    private BundledAssets() {}
}