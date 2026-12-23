# Windows .exe Wrapper Design for Minecraft Mod Installer

## Tool Comparison

| Feature | jpackage | Launch4j | NSIS Script | Inno Setup |
|---------|----------|----------|-------------|------------|
| **Java Version** | JDK 14+ (build-time), JRE 8+ (target) | JRE 8+ | JRE 8+ | JRE 8+ |
| **Build Complexity** | Low (Gradle plugin available) | Medium (XML config) | High (script writing) | Medium (wizard config) |
| **Size Overhead** | Medium (includes JRE if bundled) | Small (~100KB wrapper) | Small | Small |
| **Uninstall Support** | Built-in | No (wrapper only) | Full | Full |
| **Shortcuts/Registry** | Built-in | Limited (needs wrapper) | Full | Full |
| **Code Signing** | Native support | After wrapper | After script compilation | Full support |

## Detailed Analysis

### 1. jpackage (JDK Built-in)

**Pros:**
- Native Java solution, no external dependencies
- Cross-platform output (Windows .exe, macOS .dmg, Linux .deb/rpm)
- Built-in JRE bundling with JRE/JDK installers
- Automatic WindowsInstaller XML (MSI) generation
- Code signing integration via `jpackage --win-signature-*` options

**Cons:**
- Requires JDK 14+ at build time
- Bundled JRE increases installer size (~100-200MB)
- Less customizable than dedicated Windows installers
- No built-in uninstaller UI customization

**Java Requirements:** Build JDK 14+, target JRE 8+

### 2. Launch4j

**Pros:**
- Lightweight wrapper (~100KB)
- Mature, stable project
- Flexible configuration via XML
- Can wrap existing JAR files

**Cons:**
- No built-in installer - requires separate wrapper
- JRE bundling requires separate distribution or internet download
- No uninstall entries
- Windows-only
- Code signing must be applied via post-processing

**Java Requirements:** JRE 8+

### 3. NSIS Script

**Pros:**
- Full control over installer behavior
- Small, efficient installers
- Professional uninstaller
- Registry/Start Menu/Shortcuts support
- Code signing supported

**Cons:**
- Requires writing NSIS script (learning curve)
- External dependency (NSIS compiler)
- Windows-only

**Java Requirements:** JRE bundling configured in script

### 4. Inno Setup

**Pros:**
- Excellent Windows integration
- Great IDE (ISCC) and compiler
- Very customizable UI
- Built-in uninstaller
- Excellent documentation

**Cons:**
- Windows-only
- External dependency
- Requires learning Pascal script syntax

**Java Requirements:** JRE bundling via setup script

## Recommendation

**jpackage is the recommended approach** for this installer because:

1. **Ecosystem alignment**: Minecraft modpack installers increasingly adopt jpackage
2. **Simplified build**: Direct Gradle integration, no external tools
3. **JRE bundling**: Can include minimal JRE for true "double-click" experience
4. **Cross-platform path**: Same build process works for future mac/Linux releases
5. **Official support**: Oracle/Gradle team backing

## Sample jpackage Configuration

```gradle
// build.gradle.kts
tasks.register<JavaExec>("createInstaller") {
    group = "Installer"
    description = "Create Windows .exe installer using jpackage"
    
    dependsOn("shadowJar")
    
    val version = project.property("mod_version") as String
    val installerDir = layout.buildDirectory.dir("installer")
    val outputDir = installerDir.get().asFile
    
    doFirst {
        outputDir.mkdirs()
    }
    
    commandLine(
        "jpackage",
        "--type", "exe",
        "--input", "\"${layout.buildDirectory.dir("libs").get().asFile.absolutePath}\"",
        "--name", "RTK Remix",
        "--app-version", version,
        "--vendor", "RTK Mods",
        "--copyright", "RTK Minecraft Modpack",
        "--description", "RTK Remix 26.3 Minecraft Modpack Installer",
        "--main-jar", "rtx-remix-minecraft-all.jar",
        "--main-class", "com.rtk.minecraft.Installer",
        "--icon", "\"$\{project.rootDir}/src/main/resources/icons/installer.ico\"",
        "--dest", "\"$outputDir\"",
        "--win-console", "false",
        "--win-dir-chooser", "true",
        "--win-menu", "true",
        "--win-menu-group", "RTK Mods",
        "--win-shortcut", "true",
        "--win-upx", "true",
        "--win-per-user-install", "false",
        "--runtime-image", "\"${layout.buildDirectory.dir("runtime-image").get().asFile.absolutePath}\""
    )
}
```

## Gradle Build Integration

```gradle
// Create custom runtime image with jlink
tasks.register<Exec>("createRuntimeImage") {
    group = "Installer"
    description = "Create custom runtime image for jpackage"
    
    val outputDir = layout.buildDirectory.dir("runtime-image")
    
    doFirst {
        outputDir.get().asFile.mkdirs()
    }
    
    commandLine = listOf(
        "jlink",
        "--add-modules", "java.base,java.desktop,java.logging,javafx.controls,javafx.fxml",
        "--output", outputDir.get().asFile.absolutePath,
        "--strip-debug",
        "--no-man-pages",
        "--no-header-files",
        "--compress", "2"
    )
}

// Create lightweight installer
tasks.register<JavaExec>("createLightweightInstaller") {
    group = "Installer"
    description = "Create installer without bundled JRE"
    
    dependsOn("shadowJar")
    
    val outputDir = layout.buildDirectory.dir("installer/lightweight")
    
    doFirst {
        outputDir.get().asFile.mkdirs()
    }
    
    commandLine(
        "jpackage",
        "--type", "exe",
        "--input", "\"${layout.buildDirectory.dir("libs").get().asFile.absolutePath}\"",
        "--name", "RTK Remix",
        "--app-version", project.property("mod_version") as String,
        "--main-jar", "rtx-remix-minecraft-all.jar",
        "--main-class", "com.rtk.minecraft.Installer",
        "--icon", "\"$\{project.rootDir}/src/main/resources/icons/installer.ico\"",
        "--dest", "\"$outputDir\"",
        "--win-menu", "true",
        "--win-menu-group", "RTK Mods",
        "--win-shortcut", "true"
        // Note: Without --runtime-image, JRE must be pre-installed
    )
}
```

## Code Signing Considerations

### Prerequisites
1. Code signing certificate (EV or standard)
2. Timestamp server URL (from certificate authority)
3. Private key passphrase stored securely

### jpackage Signing Integration

```gradle
tasks.register<JavaExec>("createSignedInstaller") {
    group = "Installer"
    description = "Create and sign the installer"
    
    dependsOn("shadowJar")
    
    val outputDir = layout.buildDirectory.dir("installer/signed")
    
    commandLine(
        "jpackage",
        "--type", "exe",
        "--input", "\"${layout.buildDirectory.dir("libs").get().asFile.absolutePath}\"",
        "--name", "RTK Remix",
        "--app-version", project.property("mod_version") as String,
        "--vendor", "RTK Mods",
        "--main-jar", "rtx-remix-minecraft-all.jar",
        "--main-class", "com.rtk.minecraft.Installer",
        "--icon", "\"$\{project.rootDir}/src/main/resources/icons/installer.ico\"",
        "--dest", "\"$outputDir\"",
        "--win-console", "false",
        "--win-menu", "true",
        "--win-menu-group", "RTK Mods",
        "--win-shortcut", "true",
        "--win-signature-ca", "DigiCert",  // Certificate authority
        "--win-signature-timestamp-url", "http://timestamp.digicert.com",
        "--win-signature-keystore", "\"$\{project.findProperty("keystorePath")}\"",
        "--win-signature-keystore-pass", "\"$\{project.findProperty("keystorePass")}\"",
        "--win-signature-key-alias", "\"$\{project.findProperty("keyAlias")}\"",
        "--win-signature-key-pass", "\"$\{project.findProperty("keyPass")}\""
    )
}
```

### CI/CD Environment Variables

Store these in CI secrets:
- `KEYSTORE_PATH`: Base64-encoded keystore file
- `KEYSTORE_PASS`: Keystore password
- `KEY_ALIAS`: Key alias for signing
- `KEY_PASS`: Private key password

## Alternative: Hybrid Approach

For maximum Windows integration while keeping jpackage benefits:

1. Use jpackage for initial build
2. Use Inno Setup for final packaging with:
   - Custom license agreement
   - Download prompts for JRE (if not bundled)
   - Post-install configuration
   - Automatic JRE updates

## Size Comparison

| Approach | Min Size | With JRE | Notes |
|----------|----------|----------|-------|
| jpackage (bundled JRE) | ~120 MB | No overhead | True standalone |
| jpackage (no JRE) | ~5 MB | +100-200 MB | Requires pre-installed Java |
| Launch4j | ~0.1 MB | + JRE | Wrapper only |
| NSIS | ~1 MB | + JRE | Full installer |
| Inno Setup | ~1 MB | + JRE | Full installer |

## Build Commands

```bash
# Create lightweight installer (requires Java pre-installed)
./gradlew createLightweightInstaller

# Create full installer with bundled JRE
./gradlew createInstaller

# Create signed installer
./gradlew createSignedInstaller

# Create custom runtime image
./gradlew createRuntimeImage
```

## Implementation Priority

1. **Phase 1**: jpackage with lightweight build (no bundled JRE) - fastest path to working installer
2. **Phase 2**: Add optional JRE bundling via jlink runtime image
3. **Phase 3**: Integrate code signing in CI/CD pipeline
4. **Phase 4**: Consider Inno Setup hybrid for advanced Windows features