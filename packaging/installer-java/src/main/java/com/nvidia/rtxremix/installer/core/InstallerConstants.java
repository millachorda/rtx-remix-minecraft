package com.nvidia.rtxremix.installer.core;

import java.util.List;
import java.util.Map;

public final class InstallerConstants {

    // LOADER_PROVIDERS from installer.ps1
    public static final Map<String, LoaderProvider> LOADER_PROVIDERS = Map.of(
        "fabric", new LoaderProvider(
            "Fabric",
            "https://meta.fabricmc.net/v2/versions/loader/%s/%s/profile/json",
            "https://meta.fabricmc.net/v2/versions/loader/%s/%s/profile/json",
            "net.fabricmc:fabric-loader:%s",
            "net.fabricmc:fabric-api:%s"
        ),
        "forge", new LoaderProvider(
            "Forge",
            "https://maven.minecraftforge.net/net/minecraftforge/forge/%s-%s/forge-%s-%s-installer.jar",
            "https://maven.minecraftforge.net/net/minecraftforge/forge/%s-%s/forge-%s-%s-universal.jar",
            "net.minecraftforge:forge:%s-%s",
            null
        ),
        "neoforge", new LoaderProvider(
            "NeoForge",
            "https://maven.neoforged.net/releases/net/neoforged/neoforge/%s-%s/neoforge-%s-%s-installer.jar",
            "https://maven.neoforged.net/releases/net/neoforged/neoforge/%s-%s/neoforge-%s-%s-universal.jar",
            "net.neoforged:neoforge:%s-%s",
            null
        )
    );

    // PRISM_KNOWN_HASHES from installer.ps1 (lines 229-257)
    // Format: "version|variant" -> "sha256:hex" (matching PowerShell flat key style)
    public static final Map<String, String> PRISM_KNOWN_HASHES = Map.ofEntries(
        // 9.x (minimum-supported; hashes computed locally from downloaded zips)
        Map.entry("9.1|MSVC-Portable",           "sha256:b2441ce28e959627b0d5f6361c7ff8fee4ef8fa54ecb922ec734c259d4fe95ff"),
        Map.entry("9.1|MSVC-arm64-Portable",     "sha256:6c9487fbcc87ebcce57dbff6bced512ee2cda8aceaccdb86a5dbd6ec32d9110f"),
        Map.entry("9.2|MSVC-Portable",           "sha256:82d485650049ff0ef834d08621292b0d1439ce433d43c130fd60686f9caad82b"),
        Map.entry("9.2|MSVC-arm64-Portable",     "sha256:7f89eb7899a247efcc3f58aede04cdb02fc556d65dd41e144ce9d6b1f9905418"),
        Map.entry("9.3|MSVC-Portable",           "sha256:e04fc4f349610b83be14d083f9365e4a7974be8113ac7fa1530e6fa46cca528d"),
        Map.entry("9.3|MSVC-arm64-Portable",     "sha256:3dc56a83cf168f3fb8d901c2a5a4e98d3c90fe6c202f148625a7277136ff4c1b"),
        Map.entry("9.4|MSVC-Portable",           "sha256:29c5cf47bc454fa6220925b4b988e4590dc7a3fa3920831d7d4fd79118773724"),
        Map.entry("9.4|MSVC-arm64-Portable",     "sha256:c37514a0ae7f0051337119d80355389061ed8c2dfa98f8ff0688b965321c6477"),

        // 10.x (GitHub API digest)
        Map.entry("10.0.0|MSVC-Portable",        "sha256:b9606f5745bd6a85e2b077803006cc5db9f59c1833775b6e3528ee956cc09e48"),
        Map.entry("10.0.0|MSVC-arm64-Portable",  "sha256:3e4e79abf1d3665bc9527b8d4112a17754c5395cec040fc8d48c76425b647558"),
        Map.entry("10.0.1|MSVC-Portable",        "sha256:f7958f7afb9a25883d128b628a9aeb1af93a53e09fe924c05f575370608f0aa1"),
        Map.entry("10.0.1|MSVC-arm64-Portable",  "sha256:4e5a3cefc24ad36733acf173295298c684b0d68d4ebdd2b8b83efc251299051f"),
        Map.entry("10.0.2|MSVC-Portable",        "sha256:9e30e1fe0615184766d2a14b9d27b60c1c6c482b0fcc6174cb326a5fe276f2bf"),
        Map.entry("10.0.2|MSVC-arm64-Portable",  "sha256:53341fda065d0bc43daa0240e084b9be0f5988fa0d50affefd8107fcb8bf51d4"),
        Map.entry("10.0.5|MSVC-Portable",        "sha256:2ef7b0da51c270ba8065dcb1900288df331ec8fd6a3521a786c10c76c70fcc06"),
        Map.entry("10.0.5|MSVC-arm64-Portable",  "sha256:d0f02a7eddc1db22aac5ebce3b43195b6670352205dcb93e64077553a359f279"),

        // 11.x (GitHub API digest)
        Map.entry("11.0.0|MSVC-Portable",        "sha256:a00bc7efb0a57800bf7dbca181657264edc91c4eecbb23d37214d5ccbcca7a0f"),
        Map.entry("11.0.0|MSVC-arm64-Portable",  "sha256:00810a6aa582e1515ec5b4693100750bd7ac536944ed15d67fc3cc4984f687ee"),
        Map.entry("11.0.1|MSVC-Portable",        "sha256:16bd4b074879f5029aefa8855be7929ec59fe69e2788054795e0b0d51595c67c"),
        Map.entry("11.0.1|MSVC-arm64-Portable",  "sha256:ec85cbb95119bf58ed6406cc21caf5de1c5ec2ee7d39aa54051dbbbcc7f3b04c"),
        Map.entry("11.0.2|MSVC-Portable",        "sha256:2370410de1e631aa06da58d042fb0acfc69dedaf90e97b7dfa3dee1c48a77f71"),
        Map.entry("11.0.2|MSVC-arm64-Portable",  "sha256:afa21a7de02d3635c74a4fa408f7a6765535ef200eef47b1f44e648bbef7e6e2")
    );

    // RECOMMENDED_JVM_ARGS from installer.ps1
    public static final List<String> RECOMMENDED_JVM_ARGS = List.of(
        "-Xmx6G",
        "-Xms2G",
        "-XX:+UseG1GC",
        "-XX:+ParallelRefProcEnabled",
        "-XX:MaxGCPauseMillis=200",
        "-XX:+UnlockExperimentalVMOptions",
        "-XX:+DisableExplicitGC",
        "-XX:+AlwaysPreTouch",
        "-XX:G1NewSizePercent=30",
        "-XX:G1MaxNewSizePercent=40",
        "-XX:G1HeapRegionSize=8M",
        "-XX:G1ReservePercent=20",
        "-XX:G1HeapWastePercent=5",
        "-XX:G1MixedGCCountTarget=4",
        "-XX:InitiatingHeapOccupancyPercent=15",
        "-XX:G1MixedGCLiveThresholdPercent=90",
        "-XX:G1RSetUpdatingPauseTimePercent=5",
        "-XX:SurvivorRatio=32",
        "-XX:+PerfDisableSharedMem",
        "-XX:MaxTenuringThreshold=1",
        "-Dusing.aikars.flags=https://mcflags.emc.gs",
        "-Daikars.new.flags=true",
        "-Drtxremix.vanillaVisibilityWalk=false",
        "-Drtxremix.logVisibleSet=false"
    );

    // PREVIOUS_RECOMMENDED_JVM_ARGS from installer.ps1
    public static final List<String> PREVIOUS_RECOMMENDED_JVM_ARGS = List.of(
        "-Xmx6G",
        "-Xms2G",
        "-XX:+UseG1GC",
        "-XX:+ParallelRefProcEnabled",
        "-XX:MaxGCPauseMillis=200",
        "-XX:+UnlockExperimentalVMOptions",
        "-XX:+DisableExplicitGC",
        "-XX:+AlwaysPreTouch",
        "-XX:G1NewSizePercent=30",
        "-XX:G1MaxNewSizePercent=40",
        "-XX:G1HeapRegionSize=8M",
        "-XX:G1ReservePercent=20",
        "-XX:G1HeapWastePercent=5",
        "-XX:G1MixedGCCountTarget=4",
        "-XX:InitiatingHeapOccupancyPercent=15",
        "-XX:G1MixedGCLiveThresholdPercent=90",
        "-XX:G1RSetUpdatingPauseTimePercent=5",
        "-XX:SurvivorRatio=32",
        "-XX:+PerfDisableSharedMem",
        "-XX:MaxTenuringThreshold=1",
        "-Dusing.aikars.flags=https://mcflags.emc.gs",
        "-Daikars.new.flags=true"
    );

    // URLs from installer.ps1
    public static final String PRISM_DOWNLOAD_BASE = "https://github.com/PrismLauncher/PrismLauncher/releases/download/";
    public static final String PRISM_LATEST_API = "https://api.github.com/repos/PrismLauncher/PrismLauncher/releases/latest";
    public static final String FABRIC_META_API = "https://meta.fabricmc.net/v2/versions";
    public static final String FORGE_MAVEN = "https://maven.minecraftforge.net";
    public static final String NEOFORGE_MAVEN = "https://maven.neoforged.net/releases";

    // Mod versions from installer.ps1
    public static final String RTX_REMIX_VERSION = "1.2.0";
    public static final String FABRIC_API_VERSION = "0.115.0+1.21.1";
    public static final String YITALITY_VERSION = "0.4.2";

    // Paths
    public static final String INSTALLER_DIR_NAME = "RTXRemixInstaller";
    public static final String PRISM_PORTABLE_DIR = "PrismPortable";
    public static final String JDK_DIR_NAME = "jdk-17";
    public static final String MODS_DIR_NAME = "mods";
    public static final String WORLD_DIR_NAME = "world";
    public static final String RESOURCE_PACKS_DIR_NAME = "resourcepacks";
    public static final String SHADER_PACKS_DIR_NAME = "shaderpacks";

    // Native extractor marker
    public static final String NATIVE_EXTRACTOR_MARKER = ".rtx-remix-version";

    public record LoaderProvider(
        String displayName,
        String installerUrlTemplate,
        String universalUrlTemplate,
        String mavenCoordinate,
        String apiMavenCoordinate
    ) {}

    private InstallerConstants() {}
}