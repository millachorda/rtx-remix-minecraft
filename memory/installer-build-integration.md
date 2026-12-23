# Installer Build Integration

## Module Structure

```
tools/installer/
├── build.gradle.kts          # Gradle build configuration (Kotlin DSL)
└── src/
    └── main/
        ├── java/com/nvidia/rtxremix/installer/
        │   └── Installer.java   # Main installer class stub
        └── resources/
            └── META-INF/
                └── LICENSE  # License file placeholder
```

## build.gradle.kts Configuration

The `tools/installer/build.gradle.kts` file provides the following tasks:

### Tasks

| Task | Description |
|------|-------------|
| `jar` | Builds the installer JAR from Java source. Collects main source set and resources, depends on `compileClasspath`, names artifact `rtx-remix-installer-{mcVersion}-{loader}.jar` |
| `jpackageExe` | Generates a Windows `.exe` installer using `jpackage`. Runs only on Windows, creates executable from main JAR with specified app version |
| `zipDist` | Creates a ZIP distribution containing the JAR, any `.exe` from jpackage, and associated text files. Outputs to `build/distributions/` |
| `signArtifacts` | Signs the installer JAR and `.exe` artifacts using `jarsigner`. Requires `-PsigningKeystore`, `-PsigningStorePassword`, `-PsigningKeyAlias`, `-PsigningKeyPassword` |
| `publishRelease` | Publishes installer artifacts to GitHub Releases. Requires `-PgithubToken` and optionally `-PmodVersion`. Creates/updates release on `refs/heads/main` |

### Properties

| Property | Source | Description |
|----------|--------|-------------|
| `-PmcVersion=<version>` | Gradle property | Selects Minecraft version from `project-state.json`. Defaults to `projectCatalog.defaultMinecraftVersion` |
| `-Ploader=<loader>` | Gradle property | Selects loader (fabric, forge, neoforge). Validated against declared loaders for the selected version |
| `-PsigningKeystore` | Gradle property | Path to signing keystore file |
| `-PsigningStorePassword` | Gradle property | Keystore password |
| `-PsigningKeyAlias` | Gradle property | Key alias in keystore |
| `-PsigningKeyPassword` | Gradle property | Key password |
| `-PgithubToken` | Gradle property / secret | GitHub personal access token for release publishing |
| `-PmodVersion` | Gradle property | Mod version string for release (defaults to `1.0.0`) |

### Integration with Existing Build System

- Reads `-PmcVersion` and `-Ploader` properties (already used by root `build.gradle` and `settings.gradle`)
- Validates loader against `project-state.json` declared loaders for the selected Minecraft version
- Follows the same property flow as existing tasks: `stageReleaseArchiveTask` → `releaseArchiveTask` → `stageReleaseAssets`
- JAR naming convention matches existing pattern: `rtx-remix-renderer-{loader}-mc{minecraftVersion}-{buildVersion}.jar` (installer uses `rtx-remix-installer-{mcVersion}-{loader}.jar`)
- Integration point: `stageReleaseArchiveTask` already copies installer scripts (`install.bat`, `installer.ps1`); the new JAR integrates alongside these

### CI/CD Pipeline

`.github/workflows/installer.yml` provides:

1. **Build**: Compiles installer JAR with `-PmcVersion` and `-Ploader`
2. **jpackage**: Generates Windows `.exe` using Java's jpackage tool
3. **ZIP**: Creates distribution ZIP with JEXE and associated files
4. **Sign**: Signs artifacts via `jarsigner` using repository secrets
5. **Publish**: Creates/drafts GitHub Release on `main` branch
6. **Upload**: Publishes artifacts for download

Usage example:
```bash
# Build installer JAR (run from project root)
.\gradlew.bat :tools:installer:jar -PmcVersion=1.21.1 -Ploader=fabric

# Build exe (Windows only)
.\gradlew.bat :tools:installer:jpackageExe -PmcVersion=1.21.1 -Ploader=fabric

# Create ZIP distribution
.\gradlew.bat :tools:installer:zipDist -PmcVersion=1.21.1 -Ploader=fabric

# Sign artifacts
.\gradlew.bat :tools:installer:signArtifacts -PmcVersion=1.21.1 -Ploader=fabric \
  -PsigningKeystore=path/to/keystore.jks \
  -PsigningStorePassword=*** \
  -PsigningKeyAlias=mykey \
  -PsigningKeyPassword=***

# Build all artifacts
.\gradlew.bat :tools:installer:jar -PmcVersion=1.21.1 -Ploader=fabric
.\gradlew.bat :tools:installer:jpackageExe -PmcVersion=1.21.1 -Ploader=fabric
.\gradlew.bat :tools:installer:zipDist -PmcVersion=1.21.1 -Ploader=fabric
```

### Release Pipeline Flow

```
setupRuntime
  → stageReleaseArchive (JARs + installer scripts + release content)
    → releaseArchive (Zip with classifier 'installer')
      → stageReleaseAssets (for GitHub release)
        → GitHub Actions (installer.yml)
          → build → jpackage → zip → sign → publish → upload
```