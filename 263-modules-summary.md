# RTX Remix Minecraft 26.3 - Modules and Versions Summary

## Directory Structure: `versions/26.3/`

```
versions/26.3/
├── fabric/          (loader module)
├── forge/           (loader module)
├── minecraft/       (shared Minecraft layer)
│   └── main/        (Java source: 208 .java files)
│       └── resources/ (mixins, benchmark config)
└── neoforge/        (loader module)
```

## Loader Modules for 26.3

### Fabric (`versions/26.3/fabric/`)
- **Build file**: `build.gradle` (68 lines)
- **Plugin**: `fabric-loom` v1.9.2 from `https://maven.fabricmc.net/`
- **Minecraft version**: 26.3
- **Dependencies**:
  - `com.mojang:minecraft:26.3`
  - `net.fabricmc:fabric-loader:0.16.5`
  - `net.fabricmc.fabric-api:fabric-api:0.116.10+26.3`
- **Key Gradle tasks**:
  - `build` / `:versions:26.3:fabric:build`
  - `test` / `:versions:26.3:fabric:test` (JUnitPlatform, fabric tags)
  - `fabricTest` (renderer integration tests)
  - `package` (via root project)
  - `stageFabricApi` (copies Fabric API jar to `build/dev/`)
- **Built artifact**: `rtx-remix-renderer-*.jar` from `build/libs`
- **Prism loader**: `net.fabricmc.fabric-loader` v0.16.5
- **Built-in resource pack**: `fabric`

### Forge (`versions/26.3/forge/`)
- **Build file**: `build.gradle` (76 lines)
- **Plugin**: `net.minecraftforge.gradle` v6.0.54 from `https://maven.minecraftforge.net/`
- **Minecraft version**: 26.3 (resolved by gradle plugin)
- **Dependencies**:
  - `net.minecraftforge:forge:52.1.20`
  - `net.fabricmc:fabric-loader:0.16.5` (Fabric API equivalent)
- **Key Gradle tasks**:
  - `build` / `:versions:26.3:forge:build`
  - `test` / `:versions:26.3:forge:test` (JUnitPlatform, excludes forge tags)
  - `forgeTest` (renderer integration tests, JUnitPlatform, forge tags)
  - `package` (via root project)
- **Built artifact**: `rtx-remix-renderer-forge-*-all.jar` from `build/libs`
- **Prism loader**: `net.minecraftforge` v52.1.20
- **Built-in resource pack**: `mod_resources`

### NeoForge (`versions/26.3/neoforge/`)
- **Build file**: `build.gradle` (82 lines)
- **Plugin**: `net.neoforged.moddev` v2.0.148 from `https://plugins.gradle.org/m2/`
- **Minecraft version**: 21.1.265 (NeoForge version)
- **Dependencies**:
  - `net.neoforged:neoforge:21.1.265`
  - `net.fabricmc:fabric-loader:0.16.5` (Fabric API equivalent)
  - `io.github.llamalad7:mixinextras-common:0.4.1` (compileOnly + annotationProcessor)
- **Key features**:
  - Mixin configs: `rtx-remix-renderer.mixins.json`, `rtx-remix-renderer.neoforge.mixins.json`
  - Verification: checks for refmap, WindowMixin in package jar
  - Manifest: `Implementation-Title`, `Implementation-Version`, `MixinConfigs`
- **Key Gradle tasks**:
  - `build` / `:versions:26.3:neoforge:build`
  - `test` / `:versions:26.3:neoforge:test` (excludes some test classes)
  - `package` (via root project)
- **Built artifact**: `rtx-remix-renderer-neoforge-*.jar` from `build/libs`
- **Prism loader**: `net.neoforged` v21.1.265
- **Built-in resource pack**: `mod_resources`

## Minecraft 26.3 Layer (`versions/26.3/minecraft/`)

**Java source files** (under `main/java/com/nvidia/rtxremix/minecraft/`):
- `ClientViewDistance.java`, `LoaderArchitectureContract.java`, `MinecraftClientRuntime.java`, `MinecraftRuntime.java`
- `MinecraftMenus.java`, `MinecraftNetworking.java`, `MinecraftParticleHooks.java`, `MinecraftPlatform.java`
- `MinecraftTerrainHooks.java`, `NativeExtractor.java`, `RemixMixinPlugin.java`, `RemixRenderer.java`
- `RemixSupport.java`, `RtxClientCommands.java`, `UnfocusedFramerateLimit.java`, `WorkerPoolPolicy.java`
- `benchmark/BenchmarkController.java`
- `block/CopperBeacon*.java` (8 files)
- `camera/CameraController.java`
- `cloud/MinecraftCloudCapture.java`
- `entity/` (30+ files including animation, rendering, submission adapters)
- `gl/` (2 files)

**Resources**:
- `main/resources/README.md`, `benchmark.properties`
- `main/resources/rtx-remix-renderer.mixins.json` (no vanilla-section variant)
- `test/resources/canonical-capture-semantics.properties`

## Key Differences: 26.3 vs 1.21.1

| Aspect | 26.3 | 1.21.1 |
|--------|------|--------|
| **Minecraft version** | 26.3 | 1.21.1 |
| **dataVersion** | 4500 | 2105 |
| **defaultLoader** | fabric | neoforge |
| **Java source count** | 208 .java files (main) | 198 .java files (main) |
| **Cloud class** | `MinecraftCloudCapture.java` | `MinecraftCloudCapture.java` + `WorldRendererCloudAccess.java` |
| **Entity class count** | ~324 entity-related .java files | ~306 entity-related .java files |
| **GL classes** | Not listed separately | `DynamicBufferUpload.java`, `GlInterop.java` |
| **Mixin files** | Only `rtx-remix-renderer.mixins.json` | Both `rtx-remix-renderer.mixins.json` and `rtx-remix-renderer.vanilla-section.mixins.json` |
| **Fabric loader version** | 0.16.5 | 0.16.5 (same) |
| **Forge version** | 52.1.20 | 52.1.20 (same) |
| **NeoForge version** | 21.1.265 | 21.1.265 (same) |
| **Support tier** | primary | active |
| **defaultLoader** | fabric | neoforge |

## Build Configuration Differences

### Fabric 26.3 vs 1.21.1
- Both use `fabric-loom` plugin
- Both depend on `fabric-loader:0.16.5` and `fabric-api:0.116.10+26.3` / `0.116.10+1.21.1`
- 26.3 uses `minecraftVersion` from `project-state.json` properties
- 1.21.1 has `minecraft` block in build.gradle (Forge-style) but Fabric uses loom conventions
- 26.3 `stageFabricApi` task copies pinned Fabric API jar to `build/dev/`
- JVM args and `loom.runs.client` block are consistent between versions

### Forge 26.3 vs 1.21.1
- Both use `net.minecraftforge.gradle` plugin v6.0.54
- Both depend on `net.minecraftforge:forge:52.1.20`
- Both add `net.fabricmc:fabric-loader:0.16.5` as Fabric API equivalent
- Both have `stageForgeApi` task copying Forge API jar to `build/dev/`
- NeoForge differences noted below

### NeoForge 26.3 vs 1.21.1
- Both use `net.neoforged.moddev` plugin
- Both depend on `net.neoforged:neoforge:21.1.265`
- Both add `net.fabricmc:fabric-loader:0.16.5`
- 26.3 adds `mixinextras-common:0.4.1` (compileOnly + annotationProcessor)
- 26.3 has verifyPackageJarTask with stricter checks (refmap, WindowMixin)
- Both have manifest with `MixinConfigs` attribute

## P0 Pending Tasks for 26.3

Based on the project-state.json and build configurations, the following P0 tasks are specific to 26.3:

1. **Loader module initialization**: The 26.3 loader modules (fabric, forge, neoforge) are newly declared and need validation that builds and packaging work correctly for each loader.

2. **Fabric module source set**: The `versions/26.3/fabric/` directory only contains `build.gradle` — source Java files and resources need to be created or migrated from the 1.21.1 fabric module.

3. **NeoForge mixin verification**: The `verifyPackageJarTask` in 26.3 neoforge `build.gradle` has additional checks compared to 1.21.1 that must be satisfied by the mixin configurations.

4. **Project-state.json entry**: Version 26.3 is marked as `supportTier: "primary"` with `defaultLoader: "fabric"` — ensure the catalog entry is correct and CI targets are configured.

5. **API coordinate format**: 26.3 uses `0.116.10+26.3`/`0.116.10+1.21.1` version range format for Fabric API — verify this builds correctly with the loom plugin.

6. **Loader-specific adaptations**: The 26.3 minecraft layer has 208 .java files vs 198 in 1.21.1 — verify all additions are necessary and don't introduce regressions.

## Module Declaration Comparison

### project-state.json loaders section

**26.3 loaders** (primary tier):
- **fabric**: gradlePlugin `fabric-loom` v1.9.2, loader 0.16.5, API `net.fabricmc.fabric-api:0.116.10+26.3`
- **forge**: gradlePlugin `net.minecraftforge.gradle` v6.0.54, loader 52.1.20, no Fabric API coordinate (adds fabric-loader as dependency)
- **neoforge**: gradlePlugin `net.neoforged.moddev` v2.0.148, loader 21.1.265, adds `mixinextras-common:0.4.1`

**1.21.1 loaders** (active tier):
- Same three loaders but with 1.21.1-specific coordinates and versions
- Fabric API: `0.116.10+1.21.1` vs `0.116.10+26.3`
- Forge: same `52.1.20`
- NeoForge: same `21.1.265`

The 26.3 configurations use the `+26.3` suffix on Fabric API versions to indicate the 26.3 data version, while 1.21.1 uses `+1.21.1`.