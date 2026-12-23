# RTX Remix Minecraft — Installer Redesign: Modular .jar Architecture

## Executive Summary

Replace the 5100-line PowerShell installer (`packaging/installer.ps1`) with a cross-platform Java 21+ installer .jar, optionally wrapped as a Windows `.exe` via jpackage. The new design preserves all current modes (Install, Upgrade, Repair, Uninstall, Export), launcher integrations (Prism, Microsoft), multi-loader support (Fabric, Forge, NeoForge), resource-pack migration, JVM-arg management, and runtime staging — while adding modularity, testability, and platform parity.

---

## 1. Package Structure

```
installer/
├── src/main/java/com/nvidia/rtxremix/installer/
│   ├── Main.java                          # Entry point, CLI parsing, mode dispatch
│   ├── cli/
│   │   ├── CliParser.java                 # Picocli-based argument parser
│   │   ├── CliOptions.java                # All flags + validation
│   │   └── Mode.java                      # Enum: INSTALL, UPGRADE, REPAIR, UNINSTALL, EXPORT
│   ├── config/
│   │   ├── InstallerConfig.java           # Root config object (JSON/YAML)
│   │   ├── ProjectState.java              # project-state.json schema (multi-version/v1)
│   │   ├── LoaderCatalog.java             # Fabric/Forge/NeoForge entries with pins
│   │   ├── LauncherConfig.java            # Prism + Microsoft profiles
│   │   ├── JvmArgsConfig.java             # RECOMMENDED_JVM_ARGS / PREVIOUS_RECOMMENDED_JVM_ARGS
│   │   └── RuntimeConfig.java             # dxvk-remix, rtxremix-java, NativeExtractor params
│   ├── launcher/
│   │   ├── LauncherDetector.java          # Interface
│   │   ├── PrismLauncher.java             # Find exe, data dir, portable detection
│   │   ├── MicrosoftLauncher.java         # Profile keys, game dirs, version manifests
│   │   └── LauncherRegistry.java          # Auto-detect + user override
│   ├── runtime/
│   │   ├── RuntimeStager.java             # NativeExtractor unpack, dxvk/remix-sdk deploy
│   │   ├── JniBridgeValidator.java        # StructType.java consistency across 4 locations
│   │   ├── PayloadVerifier.java           # SHA-256 of shipped payload (rtx-remix-shipped-payload.sha256)
│   │   └── JdkResolver.java               # Adoptium JDK download, arch match (x64/ARM64), PE check
│   ├── loader/
│   │   ├── LoaderInstaller.java           # Interface per loader
│   │   ├── FabricInstaller.java           # Uses catalog pins, version resolution
│   │   ├── ForgeInstaller.java
│   │   ├── NeoForgeInstaller.java
│   │   └── LoaderCatalogLoader.java       # Reads from ProjectState + packman pins
│   ├── resourcepack/
│   │   ├── ResourcePackMigrator.java      # Legacy LabPBR removal + options.txt rewrite
│   │   ├── ManifestReader.java            # project-state.json → loader manifest
│   │   └── OptionsTxtRewriter.java        # Pack ordering: vanilla → built-in → others
│   ├── session/
│   │   ├── SessionManager.java            # Per-run temp dir, cleanup, lock file
│   │   └── ProgressReporter.java          # Structured logs + optional TUI (ANSI)
│   ├── util/
│   │   ├── HashUtil.java                  # SHA-256, sidecar verification
│   │   ├── DownloadUtil.java              # Retry, GitHub API auth, rate-limit handling
│   │   ├── ArchUtil.java                  # Host arch, PE machine, Java arch match
│   │   └── FileUtil.java                  # Atomic write, backup, rollback
│   └── unpack/
│       └── NativeExtractor.java           # Bundled payload → game dir (first launch / version change)
├── src/main/resources/
│   ├── META-INF/MANIFEST.MF               # Main-Class, Module-Path, Version
│   ├── installer-config.schema.json       # JSON Schema for config validation
│   ├── default-config.yaml                # Embedded defaults
│   └── payload/                           # Bundled runtime payload (rtx-remix/, dxvk.conf, rtx.conf)
│       ├── rtx-remix/
│       ├── dxvk.conf
│       └── rtx.conf
├── src/test/java/...                      # Unit + integration tests per module
├── build.gradle.kts                       # Gradle Kotlin DSL
├── jpackage/
│   ├── windows/
│   │   ├── installer.wxs                  # WiX for .msi (optional)
│   │   └── jpackage.cfg                   # jpackage config: icon, name, vendor, JVM args
│   └── linux/
│       └── jpackage.cfg
└── packaging/
    └── build-installer.gradle             # Composite build inclusion from root
```

---

## 2. Main Class Design

### `Main.java`
```java
package com.nvidia.rtxremix.installer;

import picocli.CommandLine;
import java.nio.file.Path;

@CommandLine.Command(
    name = "rtx-remix-installer",
    version = "1.0.0",
    mixinStandardHelpOptions = true,
    description = "RTX Remix Minecraft cross-platform installer",
    subcommands = {
        InstallCommand.class,
        UpgradeCommand.class,
        RepairCommand.class,
        UninstallCommand.class,
        ExportCommand.class
    }
)
public class Main implements Runnable {
    @CommandLine.Option(names = {"-v", "--verbose"}, description = "Enable debug logging")
    boolean verbose;

    @CommandLine.Option(names = {"--config"}, description = "Path to installer config (YAML/JSON)")
    Path configPath;

    @CommandLine.Option(names = {"--unattended"}, description = "Non-interactive mode; requires all params")
    boolean unattended;

    @CommandLine.Option(names = {"--acknowledge-data-loss"}, description = "Required for uninstall/repair in unattended")
    boolean acknowledgeDataLoss;

    public static void main(String[] args) {
        int exitCode = new CommandLine(new Main()).execute(args);
        System.exit(exitCode);
    }

    @Override public void run() {
        // No subcommand → show help
        new CommandLine(this).usage(System.out);
    }
}
```

### Subcommand Pattern (one class per mode)
```java
// InstallCommand.java
@CommandLine.Command(name = "install", description = "Install RTX Remix for a Minecraft version/loader")
public class InstallCommand implements Runnable {
    @CommandLine.Option(names = {"--launcher"}, required = true,
        description = "Launcher: prism, microsoft")
    LauncherType launcher;

    @CommandLine.Option(names = {"--loader"}, required = true,
        description = "Mod loader: fabric, forge, neoforge")
    LoaderType loader;

    @CommandLine.Option(names = {"--mc-version"}, required = true,
        description = "Minecraft version (e.g., 1.21.1)")
    String mcVersion;

    @CommandLine.Option(names = {"--prism-version"}, description = "Specific Prism version (portable)")
    String prismVersion;

    @CommandLine.Option(names = {"--prism-data-dir"}, description = "Custom Prism data directory")
    Path prismDataDir;

    @CommandLine.Option(names = {"--mod"}, description = "Custom mod JAR path (dev)")
    Path modJar;

    @CommandLine.Option(names = {"--art-pack"}, description = "Custom art pack ZIP (dev)")
    Path artPack;

    @CommandLine.Option(names = {"--world"}, description = "Custom world ZIP (dev)")
    Path worldZip;

    @CommandLine.Option(names = {"--github-token"}, description = "GitHub API token for rate limit")
    String githubToken;

    @CommandLine.Option(names = {"--skip-hash-check"}, description = "Skip SHA-256 verification")
    boolean skipHashCheck;

    @CommandLine.Option(names = {"--dev-server"}, description = "Use dev SDK server")
    String devServer;

    @Override public void run() {
        new InstallerEngine(context).install();
    }
}
```

---

## 3. Command-Line Interface Schema

| Flag | Type | Required | Modes | Description |
|------|------|----------|-------|-------------|
| `--mode` | `install\|upgrade\|repair\|uninstall\|export` | Yes (positional subcommand) | All | Operation mode |
| `--launcher` | `prism\|microsoft` | Yes (install/upgrade) | Install, Upgrade | Target launcher |
| `--loader` | `fabric\|forge\|neoforge` | Yes (install/upgrade) | Install, Upgrade | Mod loader |
| `--mc-version` | String | Yes (install/upgrade) | Install, Upgrade | Minecraft version |
| `--unattended` | Boolean | No | All | Headless; fails if required params missing |
| `--acknowledge-data-loss` | Boolean | No | Uninstall, Repair | Mandatory in unattended for destructive ops |
| `--config` | Path | No | All | External config file (YAML/JSON) |
| `--prism-version` | String | No | Install, Upgrade | Specific Prism portable version |
| `--prism-data-dir` | Path | No | Install, Upgrade | Override Prism data dir |
| `--output-path` | Path | No | Export | Output ZIP for Prism instance export |
| `--mod` | Path | No | Install, Upgrade | Dev mod JAR override |
| `--art-pack` | Path | No | Install, Upgrade | Dev art pack ZIP override |
| `--world` | Path | No | Install, Upgrade | Dev world ZIP override |
| `--github-token` | String | No | All | GitHub API token |
| `--skip-hash-check` | Boolean | No | All | Disable SHA-256 verification |
| `--dev-server` | String | No | All | Dev SDK server URL |
| `--verbose` | Boolean | No | All | Debug logging |
| `--dry-run` | Boolean | No | All | Plan only, no changes |

**Exit codes**: 0=success, 1=usage error, 2=validation failed, 3=download error, 4=launcher not found, 5=runtime staging failed, 6=hash mismatch, 7=JNI bridge validation failed, 8=rollback executed, 99=unexpected error.

---

## 4. Configuration Schema

### 4.1 `installer-config.yaml` (root, validated against JSON Schema)

```yaml
# installer-config.schema.json defines this structure
schemaVersion: 1
projectStatePath: "project-state.json"  # relative to installer jar or absolute

# JVM arguments managed by installer (synced to launcher profiles)
jvmArgs:
  recommended: "-Djna.nosys=true -XX:+UnlockExperimentalVMOptions -XX:+UseZGC ..."
  previousRecommended: "-Djna.nosys=true -XX:+UnlockExperimentalVMOptions ..."

# Runtime staging (NativeExtractor payload)
runtime:
  payload:
    # Shipped payload SHA-256 (from renderer-core/resources/rtx-remix-shipped-payload.sha256)
    sha256: "abc123..."
    # Payload version (bumped when rtx-remix/ content changes)
    version: "26.3.0"
  dxvk:
    version: "2.5.2-remix"
    remixVariant: true
  nativeExtractor:
    # JVM args passed to NativeExtractor at launch
    jvmArgs: "-Xms256m -Xmx512m"

# Launcher-specific config
launchers:
  prism:
    instanceName: "RTX Remix"
    legacyNames: ["RTX Remix (Legacy)", "RTX Remix Old"]
    portableDirName: "prism-portable"
    dataDirRecord: "prism-data-dir.txt"
    minPortableVersion: "8.0"
  microsoft:
    profileKey: "rtx-remix"
    profileName: "RTX Remix"

# Loader catalog (sourced from project-state.json, overridable here)
loaders:
  fabric:
    installerVersion: "1.0.1"
    mavenUrl: "https://maven.fabricmc.net"
    installerSha256: "pin-from-project-state"
    companionKind: "fabric"
    versionIdKind: "fabric-loader"
    minimumJava: 21
  forge:
    installerVersion: "51.0.0"
    mavenUrl: "https://maven.minecraftforge.net"
    installerSha256: "pin-from-project-state"
    companionKind: "forge"
    versionIdKind: "forge"
    minimumJava: 21
  neoforge:
    installerVersion: "21.1.0"
    mavenUrl: "https://maven.neoforged.net"
    installerSha256: "pin-from-project-state"
    companionKind: "neoforge"
    versionIdKind: "neoforge"
    minimumJava: 21

# Resource pack migration
resourcePacks:
  legacyPatterns:
    - "RtxRemix-LabPBR*"
    - "LabPBR*"
  builtInPackId: "rtx-remix-labpbr-builtin"
  packFormat: 34
  description: "RTX Remix LabPBR Development Pack"

# Session / temp
session:
  tempDirPrefix: "rtx-remix-installer-"
  cleanupOnSuccess: true
  lockTimeoutSeconds: 30

# Network
network:
  githubApiBase: "https://api.github.com"
  connectTimeoutSeconds: 15
  readTimeoutSeconds: 60
  maxRetries: 3
  retryBackoffMs: 1000
```

### 4.2 `project-state.json` (authority, schema `multi-version/v1`)

```json
{
  "schemaVersion": "multi-version/v1",
  "minecraftVersions": {
    "1.21.1": {
      "state": "primary",
      "javaVersion": 21,
      "supportTier": "full",
      "loaders": {
        "fabric": { "version": "0.16.9", "installer": "1.0.1", "sha256": "..." },
        "forge": { "version": "51.0.0", "installer": "51.0.0", "sha256": "..." },
        "neoforge": { "version": "21.1.0", "installer": "21.1.0", "sha256": "..." }
      },
      "materialsArchive": { "url": "...", "sha256": "..." },
      "worldArchive": { "url": "...", "sha256": "..." }
    }
  },
  "loaderCatalog": { ... },
  "dependencyPins": { "dxvk-remix": "2.5.2-remix", "remix-sdk": "26.3.0" },
  "modulePaths": { "renderer-core": "renderer-core/build/libs/..." }
}
```

---

## 5. Build Process Integration

### 5.1 Root `build.gradle.kts` Additions

```kotlin
// Root build.gradle.kts
val installerVersion = "1.0.0"

tasks.register("installerJar") {
    dependsOn(":installer:shadowJar")
    doLast {
        copy {
            from ":installer:build/libs/installer-${installerVersion}-all.jar"
            into "build/installer"
            rename { "rtx-remix-installer-${installerVersion}.jar" }
        }
    }
}

tasks.register("installerExe") {
    group = "packaging"
    description = "Build Windows .exe wrapper via jpackage"
    dependsOn("installerJar")
    onlyIf { System.getProperty("os.name").lowercase().contains("windows") }
    doLast {
        val jpackage = "jpackage"
        val args = listOf(
            "--type", "exe",
            "--input", "installer/build/installer",
            "--main-jar", "rtx-remix-installer-${installerVersion}.jar",
            "--main-class", "com.nvidia.rtxremix.installer.Main",
            "--name", "RTX Remix Installer",
            "--app-version", installerVersion,
            "--vendor", "NVIDIA",
            "--icon", "packaging/jpackage/windows/icon.ico",
            "--win-console",
            "--jvm-args", "-Djna.nosys=true",
            "--java-options", "-Xms128m -Xmx512m",
            "--dest", "build/installer/dist"
        )
        exec { commandLine(jpackage, *args) }
    }
}

tasks.register("installerMsi") {
    group = "packaging"
    description = "Build Windows .msi via jpackage + WiX"
    dependsOn("installerJar")
    onlyIf { System.getProperty("os.name").lowercase().contains("windows") }
    doLast {
        // Uses packaging/jpackage/windows/installer.wxs
    }
}

// Composite build inclusion
includeBuild("installer") {
    dependencySubstitution {
        substitute module("com.nvidia.rtxremix:installer") with project(":installer")
    }
}
```

### 5.2 Installer Module `build.gradle.kts`

```kotlin
// installer/build.gradle.kts
plugins {
    id("java")
    id("application")
    id("com.github.johnrengelman.shadow") version "8.1.1"
    id("org.gradle.toolchains.foojay-resolver-convention") version "0.7.0"
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
    modularity.inferModulePath.set(true)
}

application {
    mainClass.set("com.nvidia.rtxremix.installer.Main")
}

dependencies {
    // CLI
    implementation("info.picocli:picocli:4.7.6")
    // Config
    implementation("com.fasterxml.jackson.core:jackson-databind:2.17.1")
    implementation("com.fasterxml.jackson.dataformat:jackson-dataformat-yaml:2.17.1")
    implementation("com.networknt:json-schema-validator:1.0.79")
    // HTTP
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // Arch/PE detection
    implementation("com.github.zafarkhaja:java-semver:0.11.0")
    // Testing
    testImplementation("org.junit.jupiter:junit-jupiter:5.10.2")
    testImplementation("org.mockito:mockito-core:5.12.0")
    testImplementation("org.assertj:assertj-core:3.25.3")
}

// ShadowJar: fat jar with all deps + resources
shadowJar {
    archiveClassifier.set("all")
    manifest {
        attributes(
            "Main-Class": "com.nvidia.rtxremix.installer.Main",
            "Module-Path": "lib/*",
            "Implementation-Version": project.version.toString()
        )
    }
    // Include bundled payload
    from("src/main/resources/payload") {
        into("payload")
    }
    // Merge module-info.java if needed
    mergeModuleInfo()
}

// Copy payload to resources at build time (from renderer-core)
tasks.register("syncPayload") {
    group = "build"
    description = "Copy rtx-remix payload from renderer-core"
    dependsOn(":renderer-core:processResources")
    doLast {
        copy {
            from(":renderer-core/build/resources/main/rtx-remix")
            into("src/main/resources/payload/rtx-remix")
        }
        copy {
            from(":renderer-core/build/resources/main/dxvk.conf")
            into("src/main/resources/payload")
        }
        copy {
            from(":renderer-core/build/resources/main/rtx.conf")
            into("src/main/resources/payload")
        }
        // Copy shipped payload SHA
        copy {
            from(":renderer-core/src/main/resources/rtx-remix-shipped-payload.sha256")
            into("src/main/resources/payload")
        }
    }
}

tasks.named("compileJava") { dependsOn("syncPayload") }
tasks.named("shadowJar") { dependsOn("syncPayload") }
```

### 5.3 Runtime Staging Integration (NativeExtractor)

The installer .jar **bundles** the runtime payload (`payload/rtx-remix/`, `dxvk.conf`, `rtx.conf`). At install time:

1. `RuntimeStager` copies payload to `<gameDir>/rtx-remix/` (or `RuntimeHome` env var target)
2. `NativeExtractor` (from `renderer-core`) is invoked on **first game launch** to unpack native libs (d3d9.dll, dxvk, remix-sdk)
3. Installer validates `StructType.java` constants match `REMIXAPI_STRUCT_TYPE_*` across 4 locations:
   - `rtxremix-java/src/main/java/.../StructType.java`
   - `renderer-core/src/main/java/.../StructType.java`
   - C header copy in `rtxremix-java/src/main/native/include/remix_api.h`
   - C header copy in `renderer-core/src/main/native/include/remix_api.h`

---

## 6. Dependencies

| Dependency | Version | Purpose |
|------------|---------|---------|
| Java | 21+ (toolchain) | Runtime & build |
| Picocli | 4.7.6 | CLI parsing |
| Jackson (core + YAML) | 2.17.1 | Config serialization |
| JSON Schema Validator | 1.0.79 | Config validation |
| OkHttp | 4.12.0 | GitHub API, downloads |
| JUnit Jupiter | 5.10.2 | Testing |
| Mockito | 5.12.0 | Mocking |
| AssertJ | 3.25.3 | Fluent assertions |
| Gradle Shadow | 8.1.1 | Fat JAR |
| Foojay Toolchain | 0.7.0 | JDK provisioning |

**Runtime dependencies (bundled, not declared in Gradle):**
- `dxvk-remix` 2.5.2-remix (from Packman pin)
- `remix-sdk` 26.3.0 (from `packman/remix-sdk.packman.xml`)
- `rtxremix-java` JNI bridge (built via `gradlew compileNativeWin64 compileNativeArm64`)

---

## 7. Mode System

| Mode | Description | Required Params | Destructive? | Rollback |
|------|-------------|-----------------|--------------|----------|
| `install` | Fresh install for MC version + loader | `--launcher`, `--loader`, `--mc-version` | No | Full (delete instance) |
| `upgrade` | Upgrade existing instance to new version | `--launcher`, `--loader`, `--mc-version` | Yes (mods, runtime) | Snapshot before |
| `repair` | Re-stage runtime, fix JVM args, migrate packs | `--launcher`, `--loader`, `--mc-version` | Partial | Snapshot before |
| `uninstall` | Remove instance, optionally keep world/saves | `--launcher`, `--loader`, `--mc-version`, `--acknowledge-data-loss` | Yes | N/A |
| `export` | Zip Prism instance for distribution | `--launcher=prism`, `--output-path` | No | N/A |

**Unattended mode**: All required params must be provided; `--acknowledge-data-loss` mandatory for uninstall/repair. No prompts, ANSI progress only.

---

## 8. Launcher Integration

### 8.1 Prism Launcher
- **Detection**: Scan `Program Files`, `LocalAppData`, portable dirs for `PrismLauncher.exe`
- **Data dir**: Read `prism-data-dir.txt` in instance dir, fallback to `%APPDATA%/PrismLauncher`
- **Instance management**: Create/upgrade instance named `RTX Remix` (legacy names migrated)
- **Profile config**: Write `instance.cfg` with `JavaPath`, `JvmArgs`, `GameDir`, `VersionId`
- **Portable support**: Download specific Prism version if `--prism-version` given

### 8.2 Microsoft Launcher (Minecraft Launcher / Microsoft Store)
- **Profiles**: Read `%APPDATA%/.minecraft/launcher_profiles.json`
- **Profile key**: `rtx-remix` (custom profile)
- **Game dir**: Per-profile `gameDir` or default `.minecraft`
- **Version manifest**: Install fabric/forge/neoforge version JSON into `versions/<id>/`
- **JVM args**: Injected into profile `jvmArgs` field

### 8.3 Shared
- **Java resolution**: Use launcher's Java if arch matches host; else download Adoptium JDK 21 (x64/ARM64)
- **PE machine check**: `Get-PeMachine` equivalent → validate Java exe matches host arch
- **JVM args sync**: `RECOMMENDED_JVM_ARGS` written to profile; `PREVIOUS_RECOMMENDED_JVM_ARGS` preserved for rollback

---

## 9. Resource Pack Migration

Ported from `packaging/migrate_resource_packs.ps1`:

1. **Read loader manifest** from `project-state.json` → `versions/<mc>/<loader>/manifest.json`
2. **Identify legacy packs** in `resourcepacks/` matching patterns: `RtxRemix-LabPBR*`, `LabPBR*`
3. **Validate metadata**: `pack_format: 34`, `description: "RTX Remix LabPBR Development Pack"`
4. **Remove legacy** from filesystem and `options.txt` `resourcePacks:` list
5. **Reorder `options.txt`**: vanilla → built-in (`rtx-remix-labpbr-builtin`) → other packs (preserving order)
6. **Write back** atomically with backup

---

## 10. JNI Bridge & Runtime Staging Requirements

### 10.1 JNI Bridge Boundaries (from AGENTS.md)
- `rtxremix-java/` **must not** import: `net.minecraft`, `net.fabricmc`, `net.minecraftforge`, `net.neoforged`
- C API reached **only** through JNI via `remixCall`
- Exceptions: `LoadLibraryW`/`FreeLibrary` of `d3d9.dll`
- Java side: raw `long` handles, not JNA `Pointer`
- `ByteBuffer` **must be direct** (`allocateDirect`)
- `StructType.java` constants must match `REMIXAPI_STRUCT_TYPE_*` in C header across 4 locations

### 10.2 Runtime Staging Flow
```
Installer (this .jar)
  └─ bundles payload/rtx-remix/, dxvk.conf, rtx.conf, rtx-remix-shipped-payload.sha256
       │
       ├─ Install: copy to <gameDir>/rtx-remix/ (or RuntimeHome)
       │
       └─ First Launch (NativeExtractor in renderer-core):
            ├─ Reads shipped SHA from rtx-remix-shipped-payload.sha256
            ├─ Computes SHA of <gameDir>/rtx-remix/
            ├─ If missing OR SHA mismatch OR version/arch changed:
            │   └─ Unpacks bundled native payload (d3d9.dll, dxvk, remix-sdk)
            └─ Sets RuntimeHome env var for game process
```

### 10.3 Validation at Install Time
- `JniBridgeValidator` loads `StructType.java` from all 4 locations → asserts constant equality
- `PayloadVerifier` computes SHA-256 of staged `rtx-remix/` → matches `rtx-remix-shipped-payload.sha256`

---

## 11. Cross-Platform Considerations

| Platform | Artifact | Tool | Notes |
|----------|----------|------|-------|
| Windows | `rtx-remix-installer-<ver>.exe` | jpackage (EXE) | Console app, icon, signed (optional) |
| Windows | `rtx-remix-installer-<ver>.msi` | jpackage + WiX | Enterprise deployment |
| Linux | `rtx-remix-installer-<ver>.deb/.rpm/.AppImage` | jpackage | Desktop entry, no console wrapper needed |
| macOS | `rtx-remix-installer-<ver>.dmg/.pkg` | jpackage | Notarization required for distribution |
| All | `rtx-remix-installer-<ver>.jar` | Gradle ShadowJar | `java -jar` fallback |

**jpackage config** (`packaging/jpackage/<os>/jpackage.cfg`):
```ini
# Windows
--type=exe
--win-console
--icon=icon.ico
--jvm-args=-Djna.nosys=true
--java-options=-Xms128m -Xmx512m

# Linux
--type=deb
--linux-shortcut
--linux-menu-group=Game

# macOS
--type=dmg
--mac-package-name=RTX Remix Installer
--mac-signing-key="Developer ID Application: ..."
```

**ARM64 support**: Separate native payloads in `payload/rtx-remix/arm64/` and `payload/rtx-remix/x64/`; `ArchUtil` selects at stage time.

---

## 12. Session & Concurrency Safety

- **Per-run temp dir**: `Files.createTempDirectory("rtx-remix-installer-")` + lock file (`.lock`)
- **Lock timeout**: 30s default; fails fast if another installer running same target
- **Cleanup**: On success (configurable), on failure (preserve for debug), on JVM shutdown (shutdown hook)
- **Atomic writes**: `Files.write(temp, bytes) → Files.move(temp, target, ATOMIC_MOVE, REPLACE_EXISTING)`
- **Rollback snapshots**: Before destructive ops, snapshot `instance.cfg`, `options.txt`, `resourcepacks/`, `mods/` to `.rtx-remix-backup/<timestamp>/`

---

## 13. Testing Strategy

| Layer | Tool | Coverage |
|-------|------|----------|
| Unit | JUnit 5 + Mockito | Each module (config, launcher, runtime, loader, resourcepack) |
| Integration | Testcontainers + temp dirs | Full install/upgrade/repair/uninstall/export flows |
| Contract | JSON Schema Validator | Config YAML/JSON against schema |
| CLI | Picocli parse tests | All flags, subcommands, validation |
| Cross-platform | GitHub Actions matrix | Windows (x64/ARM64), Linux (x64/ARM64), macOS (x64/ARM64) |

---

## 14. Migration Checklist (PowerShell → Java)

| PowerShell Function | Java Module | Status |
|---------------------|-------------|--------|
| `Get-ProjectStatePath` | `ProjectState.load()` | ☐ |
| `Get-PackagedVersionRoot` | `InstallerContext.getPackagedRoot()` | ☐ |
| `New-LoaderCatalog` | `LoaderCatalogLoader.load()` | ☐ |
| `Select-MinecraftVersion` / `Set-MinecraftVersion` | `VersionResolver.resolve()` | ☐ |
| `Test-JavaArchMatchesHost` / `Resolve-GameJavaForArm` / `Resolve-JavaForLoaderInstaller` / `Install-ManagedJDK` | `JdkResolver` | ☐ |
| `Find-PrismExe` / `Get-PrismDataDirForExe` / `Read-PrismDataDirRecord` | `PrismLauncher` | ☐ |
| `Get-MsLauncherProfilesPath` / `Get-MsProfileKey` / `Get-MsProfileGameDir` / `Get-MicrosoftLoaders` | `MicrosoftLauncher` | ☐ |
| `Get-DistModJar` / `Get-ModArtifactLoader` / `Get-InstalledModVersion` | `ModArtifactResolver` | ☐ |
| `Read-LoaderManifest` / `Remove-LegacyResourcePack` / `Update-ResourcePackOptions` | `ResourcePackMigrator` | ☐ |
| `Initialize-Session` / `Remove-Session` / `New-SessionTempPath` | `SessionManager` | ☐ |
| `Get-FileSha256` / `Invoke-VerifiedDownload` | `HashUtil` / `DownloadUtil` | ☐ |
| `Get-PeMachine` / `Get-HostArch` / `Get-ExpectedMachineForHost` / `Test-HostIsArm64` | `ArchUtil` | ☐ |
| `Write-Info` / `Write-Warn` / `Write-Err` / `Write-Trace` / `Write-Step` / `Write-Banner` | `ProgressReporter` (SLF4J + ANSI) | ☐ |

---

## 15. Risks & Mitigations

| Risk | Mitigation |
|------|------------|
| JNI bridge constant drift | Automated validation in `JniBridgeValidator` at install + CI gate |
| Payload SHA mismatch | `PayloadVerifier` fails install; dev can `--skip-hash-check` |
| Launcher API changes | Version detection + fallback; integration tests per launcher version |
| ARM64 Windows JDK availability | Foojay resolver + Adoptium API; bundle JDK if needed |
| Concurrent installer runs | Lock file + per-session temp dir; fail fast with clear message |
| Config schema evolution | JSON Schema with `schemaVersion`; migration path for v1→v2 |

---

## 16. Future Extensions

- **Auto-update**: Installer checks GitHub Releases for newer version
- **Mod profile management**: Multiple RTX Remix profiles per launcher
- **Headless server install**: Dedicated server JAR with runtime staging
- **Telemetry opt-in**: Anonymous install success/failure metrics
- **Plugin API**: Third-party loader/runtime extensions

---

## Appendix: Key Constants (from installer.ps1)

```java
// InstallerConstants.java
public final class InstallerConstants {
    public static final String APP_VERSION = "1.0.0";
    public static final String PRISM_INSTANCE_NAME = "RTX Remix";
    public static final List<String> PRISM_INSTANCE_LEGACY_NAMES = List.of(
        "RTX Remix (Legacy)", "RTX Remix Old"
    );
    public static final String PRISM_PORTABLE_DIR = "prism-portable";
    public static final String PRISM_DATA_DIR_RECORD = "prism-data-dir.txt";
    public static final String MANAGED_JDK_DIR = "jdk";
    public static final String MC_VERSION = "1.21.1"; // default, overridden by config
    public static final int JAVA_TARGET = 21;
    public static final String FABRIC_INSTALLER_VER = "1.0.1";
    public static final String PRISM_FALLBACK_VERSION = "8.0";
    public static final int PRISM_MIN_PORTABLE_VERSION = 8;

    // JVM args (must match build.gradle loom.runs.client.vmArgs)
    public static final String RECOMMENDED_JVM_ARGS =
        "-Djna.nosys=true -XX:+UnlockExperimentalVMOptions -XX:+UseZGC ...";
    public static final String PREVIOUS_RECOMMENDED_JVM_ARGS =
        "-Djna.nosys=true -XX:+UnlockExperimentalVMOptions ...";

    // Resource pack patterns
    public static final String LEGACY_RESOURCE_PACK_PATH = "resourcepacks/RtxRemix-LabPBR";
    public static final Pattern ART_PACK_PATTERN = Pattern.compile("RtxRemix-ArtPack-.*\\.zip");
    public static final Pattern WORLD_ZIP_PATTERN = Pattern.compile("RtxRemix-World-.*\\.zip");
    public static final String WORLD_FOLDER_NAME = "RtxRemix-World";

    // Icons (ANSI)
    public static final String ICON_OK = "\u2714";   // ✔
    public static final String ICON_ERR = "\u2718";  // ✘
    public static final String ICON_WARN = "\u26A0"; // ⚠
    public static final String ICON_INFO = "\u2139"; // ℹ
}
```

---

*Design complete. Next: implement scaffold (package structure, Main, CliParser, Config loader) and migrate one mode (Install) end-to-end.*