# RTX Remix Minecraft Installer Analysis

## Overview

The RTX Remix Minecraft installer uses a hybrid approach: a primary PowerShell-based installer (`packaging/installer.ps1`) with a planned Java-based replacement built via Gradle and packaged with jpackage. The current implementation is in PowerShell, with experimental Java modules in `memory/` and `tools/installer/src/`.

## Active Installer Components

### 1. PowerShell Installer (`packaging/installer.ps1`)

**Primary Installer Entry Point**
- 5102 lines of PowerShell 5.1 compatible code
- Targets built-in Windows PowerShell for zero dependencies
- Supports: Install, Upgrade, Repair, Uninstall, Export modes

**Key Features:**
- Terminal UI menu with full-screen navigation
- Launcher detection for Prism and Microsoft Launcher
- Java resolution (system, managed Adoptium, Microsoft bundled)
- SHA-256 verification for downloads (JDK, Prism, Fabric/Forge/NeoForge installers, Fabric API)
- Resource pack migration (legacy LabPBR packs)
- JVM argument management synced from `RECOMMENDED_JVM_ARGS` in `build.gradle`

**Architecture Detection:**
- PE machine header inspection for x64/ARM64 Java compatibility
- ARM64 requires native Java to avoid JNI bridge issues

### 2. Batch Launcher (`packaging/install.bat`)

Thin wrapper that:
- Clears `PSModulePath` to avoid PowerShell 7 module conflicts
- Auto-installs `uv` (Python package manager) if missing
- Delegates to `installer.ps1` with execution policy bypass

### 3. Python Tooling (`tools/src/rtx_tools/`)

Development utilities built with Python + uv:
- **install.py**: Stage development builds into existing game directories
- **prism_launcher.py**: Prism instance creation and management
- **sdk.py**: Runtime SDK staging and Packman integration
- **client.py**: Minecraft client launcher orchestration

Uses picocli-style CLI (via argparse in Python).

## Planned Java-Based Installer Architecture

Documented in `memory/installer-redesign-design.md`. The design proposes:

### Package Structure (`tools/installer/src/`)

```
src/main/java/com/nvidia/rtxremix/installer/
├── Main.java                   # Picocli entry point, mode dispatch
├── cli/
│   ├── CliParser.java         # Picocli command definition
│   ├── CliOptions.java        # Flags and validation
│   └── Mode.java              # Enum: INSTALL, UPGRADE, REPAIR, UNINSTALL, EXPORT
├── config/
│   ├── InstallerConfig.java
│   ├── ProjectState.java      # multi-version/v1 schema
│   ├── LoaderCatalog.java
│   ├── LauncherConfig.java
│   └── JvmArgsConfig.java
├── launcher/
│   ├── LauncherDetector.java
│   ├── PrismLauncher.java
│   ├── MicrosoftLauncher.java
│   └── LauncherRegistry.java
├── runtime/
│   ├── RuntimeStager.java
│   ├── JniBridgeValidator.java
│   ├── PayloadVerifier.java
│   └── JdkResolver.java
├── loader/
│   ├── LoaderInstaller.java
│   ├── FabricInstaller.java
│   ├── ForgeInstaller.java
│   └── NeoForgeInstaller.java
├── resourcepack/
│   ├── ResourcePackMigrator.java
│   └── OptionsTxtRewriter.java
└── util/ (HashUtil, DownloadUtil, ArchUtil, FileUtil)
```

### Picocli CLI Configuration

From `memory/launcher-1.20.1/src/main/java/com/nvidia/rtxremix/launcher/Main.java`:

```java
@Command(name = "rtx-remix-installer", description = "RTX Remix Minecraft installer and launcher wrapper")
public class Main implements Callable<Integer> {
    @Option(names = {"--mode"}, description = "Operation mode: install|upgrade|repair|uninstall|export")
    String mode;

    @Option(names = {"--launcher"}, description = "Target launcher: prism|microsoft")
    String launcher;

    @Option(names = {"--loader"}, description = "Minecraft loader: fabric|forge|neoforge")
    String loader;

    @Option(names = {"--mc-version"}, description = "Minecraft version (e.g. 26.3|1.20.1|1.21.1)")
    String mcVersion;

    @Option(names = {"--unattended"}, description = "Run in unattended mode")
    boolean unattended;

    @Option(names = {"--config"}, description = "Path to configuration file")
    File config;
}
```

## jpackage Configuration for .exe Creation

### Build Script (`tools/installer/build.gradle.kts`)

The jpackage task configuration:

```kotlin
tasks.register<Exec>("jpackageExe") {
    description = "Generates a Windows .exe installer using jpackage"
    group = "build"
    dependsOn("jar")

    val mcVersion = project.findProperty("mcVersion")?.toString() ?: "unknown"
    val loader = project.findProperty("loader")?.toString() ?: "unknown"
    val outputDir = file("build/distributions")
    outputDir.mkdirs()

    commandLine(
        "jpackage",
        "--name", "RTX Remix Installer",
        "--main-class", "com.nvidia.rtxremix.installer.Installer",
        "--app-version", mcVersion,
        "--type", "exe",
        "--input", outputDir.absolutePath,
        "--main-jar", "rtx-remix-installer-$mcVersion-$loader.jar",
        "--runtime-image", file("jdk").absolutePath,
        "--dest", outputDir.absolutePath
    )

    doFirst {
        if (!org.gradle.internal.os.OperatingSystem.current().isWindows) {
            throw new GradleException("jpackage --type exe is only supported on Windows")
        }
    }
}
```

**Key Parameters:**
- `--type exe`: Creates Windows executable
- `--runtime-image`: Uses pre-built JRE from `tools/installer/jdk/`
- `--win-console`: Console application (shows terminal window)
- `--app-version`: Minecraft version from build properties

### CI/CD Workflow (`.github/workflows/installer.yml`)

```yaml
- name: Build installer JAR
  run: gradlew -PmcVersion=${{ inputs.mc_version }} -Ploader=${{ inputs.loader }} jar
  working-directory: tools/installer

- name: Generate .exe with jpackage
  run: gradlew -PmcVersion=${{ inputs.mc_version }} -Ploader=${{ inputs.loader }} jpackageExe
  working-directory: tools/installer

- name: Create ZIP distribution
  run: gradlew -PmcVersion=${{ inputs.mc_version }} -Ploader=${{ inputs.loader }} zipDist
  working-directory: tools/installer

- name: Sign artifacts
  run: gradlew -PmcVersion=${{ inputs.mc_version }} -Ploader=${{ inputs.loader }} signArtifacts
  working-directory: tools/installer
  env:
    signingKeystore: ${{ secrets.SIGNING_KEYSTORE }}
    signingStorePassword: ${{ secrets.SIGNING_STORE_PASSWORD }}
    signingKeyAlias: ${{ secrets.SIGNING_KEY_ALIAS }}
    signingKeyPassword: ${{ secrets.SIGNING_KEY_PASSWORD }}
```

### jpackage Config File (Planned)

From design document, `packaging/jpackage/windows/jpackage.cfg`:

```ini
--type=exe
--win-console
--icon=icon.ico
--jvm-args=-Djna.nosys=true
--java-options=-Xms128m -Xmx512m
```

## Packaging Configurations

### Project State Schema (`project-state.json`)

Authoritative manifest with `schemaVersion: "multi-version/v1"`:

```json
{
  "mod": { "version": "..." },
  "defaultMinecraftVersion": "1.21.1",
  "versions": {
    "1.21.1": {
      "state": "primary",
      "javaTarget": 21,
      "loaders": {
        "fabric": { "version": "0.16.9", "installer": "1.0.1", "sha256": "..." },
        "forge": { "version": "51.0.0", "installer": "51.0.0", "sha256": "..." },
        "neoforge": { "version": "21.1.0", "installer": "21.1.0", "sha256": "..." }
      },
      "materialsArchive": { "url": "...", "sha256": "..." },
      "worldArchive": { "url": "...", "sha256": "..." }
    }
  }
}
```

### JVM Arguments (Sync Point)

Must match `loom.runs.client.vmArgs` in `build.gradle`:

```powershell
# PowerShell side (installer.ps1)
$script:RECOMMENDED_JVM_ARGS = '-Xmx2G -XX:+UnlockExperimentalVMOptions -XX:+UseG1GC -XX:G1NewSizePercent=20 -XX:G1ReservePercent=20 -XX:MaxGCPauseMillis=50 -XX:G1HeapRegionSize=32M -XX:HeapDumpPath=MojangTricksIntelDriversForPerformance_javaw.exe_minecraft.exe.heapdump'

# Java side (build.gradle loom.runs.client.vmArgs)
// Same values, documented in docs/TUNING.md
```

## How to Build the Installer

### Prerequisites
- Windows 10/11 (for .exe), Java 21+, Gradle
- JDK 21 toolchain (managed via Foojay resolver in design)

### Build Commands

```powershell
# Build JAR
.\gradlew.bat :tools:installer:jar -PmcVersion=1.21.1 -Ploader=fabric

# Generate Windows .exe
.\gradlew.bat :tools:installer:jpackageExe -PmcVersion=1.21.1 -Ploader=fabric

# Create ZIP distribution
.\gradlew.bat :tools:installer:zipDist -PmcVersion=1.21.1 -Ploader=fabric

# Sign artifacts
.\gradlew.bat :tools:installer:signArtifacts -PmcVersion=1.21.1 -Ploader=fabric ^
  -PsigningKeystore=path/to/keystore.jks ^
  -PsigningStorePassword=*** ^
  -PsigningKeyAlias=mykey ^
  -PsigningKeyPassword=***
```

### Development Workflow

```powershell
# Using the batch launcher
.\tools\rtx.bat installer build -PmcVersion=1.21.1 -Ploader=fabric

# Manual Python check (from tools/)
.\rtx.bat check --tests
```

## Current Status

**Active:** The PowerShell installer (`packaging/installer.ps1`) is the primary, production-ready installer.

**Experimental:** Java-based installer in `memory/launcher-*` directories is a design proposal, not yet implemented. The `tools/installer/src/main/java/` contains only a stub class.

## Key Files

| File | Purpose |
|------|---------|
| `packaging/installer.ps1` | Main interactive/TUI installer (5102 lines) |
| `packaging/install.bat` | Batch wrapper for PowerShell installer |
| `tools/installer/build.gradle.kts` | Gradle build for Java installer module |
| `tools/installer/src/main/java/.../Installer.java` | Stub Java entry point |
| `memory/installer-redesign-design.md` | Complete Java installer design specification |
| `memory/exe-wrapper-design.md` | jpackage/Launch4j/NSIS comparison and recommendation |
| `.github/workflows/installer.yml` | CI/CD pipeline for installer builds |
| `packaging/INSTALLER_REFERENCE.md` | User-facing documentation for flags and modes |

## Key Invariants

1. JVM arguments must stay synchronized between `build.gradle` (loom.runs.client.vmArgs) and `installer.ps1` (RECOMMENDED_JVM_ARGS)
2. ARM64 Windows requires native Java to avoid JNI bridge incompatibility
3. SHA-256 verification is mandatory for unattended mode without `--skip-hash-check`
4. Prism portable installs are version-pinned; they don't self-update
5. Export/privacy: removes `servers.dat`, `saves/`, `logs/`, and runtime caches