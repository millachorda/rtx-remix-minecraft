# TODO: Remaining Work for RTX Remix for Minecraft

Based on codebase examination across Fabric, Forge, and NeoForge ports for Minecraft versions 1.18 → 26.3.

## Overview

The mod registers shared content (beacon block, block entity, screen handler, particles) across three loader variants (Fabric, Forge, NeoForge) for each supported Minecraft version. All 20 declared versions are now metadata-consistent (fixes applied: missing accessWidener files, missing vanilla-section mixins, missing mods.toml, misaligned fabric-api pin, incomplete 1.20.6 fabric module).

## Supported Versions (from project-state.json)

| Version | Tier | defaultLoader | Java | dataVersion | Status |
|---------|------|---------------|------|-------------|--------|
| 26.3 | primary | fabric | 21 | 4500 | ✅ metadata-consistent |
| 26.0 | maintenance | fabric | 21 | 4400 | ✅ metadata-consistent |
| 1.20.1 | active | neoforge | 21 | 2105 | ✅ metadata-consistent |
| 1.20.2 | active | neoforge | 21 | 5149 | ✅ metadata-consistent |
| 1.20.4 | active | neoforge | 21 | 5149 | ✅ metadata-consistent |
| 1.20.6 | active | neoforge | 21 | 5149 | ✅ metadata-consistent |
| 1.21 | active | neoforge | 21 | 6143 | ✅ metadata-consistent |
| 1.21.1 | active | neoforge | 21 | 2105 | ✅ metadata-consistent |
| 1.21.4 | maintenance | neoforge | 21 | 6200 | ✅ metadata-consistent |
| 1.21.5 | maintenance | neoforge | 21 | 6250 | ✅ metadata-consistent |
| 1.21.8 | maintenance | neoforge | 21 | 6300 | ✅ metadata-consistent |
| 1.18 | maintenance | neoforge | 17 | 2835 | ✅ metadata-consistent |
| 1.18.1 | maintenance | neoforge | 17 | 2858 | ✅ metadata-consistent |
| 1.18.2 | maintenance | neoforge | 17 | 2906 | ✅ metadata-consistent |
| 1.19 | maintenance | neoforge | 17 | 3561 | ✅ metadata-consistent |
| 1.19.1 | maintenance | neoforge | 17 | 3700 | ✅ metadata-consistent |
| 1.19.2 | maintenance | neoforge | 17 | 3786 | ✅ metadata-consistent |
| 1.19.3 | maintenance | neoforge | 17 | 3860 | ✅ metadata-consistent |
| 1.19.4 | maintenance | neoforge | 17 | 4066 | ✅ metadata-consistent |
| 1.20 | maintenance | neoforge | 21 | 5149 | ✅ metadata-consistent |

## Metadata Fixes Applied (all versions 1.18 → 26.3)

- **accessWidener missing** — created `rtx-remix-renderer.accesswidener` in fabric modules: 1.19.1, 1.20.4, 1.21, 26.0
- **vanilla-section mixins missing** — created `rtx-remix-renderer.vanilla-section.mixins.json` in 17 loader-module combinations across versions 1.19, 1.19.2–1.20.6, 1.21, 26.0, 26.3 (fabric + forge)
- **mods.toml missing** — created Forge `META-INF/mods.toml` for 1.18, 1.18.1, 1.18.2
- **mods.toml broken** — rewrote Forge `META-INF/mods.toml` for 1.19.1 with `${minecraftVersionRange}`/`${loaderVersionRange}` templates
- **fabric-api pin misaligned** — corrected 1.19.1 fabric `fabric.mod.json` from `0.120.0+1.19.1` to `0.142.1+1.19.1`
- **1.20.6 fabric incomplete** — created `fabric.mod.json`, `accessWidener`, `mixins.json`, `vanilla-section.mixins.json` under `versions/1.20.6/fabric/src/main/resources/`

## Module Structure

- `renderer-core/` — loader-neutral terrain rendering, lighting, texturing
- `rtxremix-java/` — JNI facade over dxvk-remix C API (must NOT import net.minecraft/forge/neoforged)
- `packaging/installer-java/` — Java installer (fatJar task), wired into root build via `fatInstallerJar`
- `tools/` — Python utilities
- `packaging/` — PowerShell installer (installer.ps1) + release assets
- Loader modules: `versions/<mc-version>/<loader>/` for all 20 versions × {fabric, forge, neoforge}

## Loader-Specific Notes

### Fabric (`versions/<mc>/fabric/`)
- Uses `Registry.register` for Block/Item/BlockEntity/MENU/Particle registries
- Uses `ExtendedScreenHandlerType` for screen handler with packet codec
- Uses `ItemGroupEvents` for creative tab registration
- Uses `PayloadTypeRegistry.playC2S()` + `ServerPlayNetworking.registerGlobalReceiver()` for C2S packets
- `FabricContent.register()` at `fabric/src/main/java/com/nvidia/rtxremix/fabric/FabricContent.java`

### Forge (`versions/<mc>/forge/`)
- Uses `IEventBus` with `RegisterEvent` for all registrations
- Uses `IForgeMenuType.create()` for menu type
- Uses `BuildCreativeModeTabContentsEvent` for creative tab
- `ForgeContent.register(modBus)` at `forge/src/main/java/com/nvidia/rtxremix/forge/ForgeContent.java`

### NeoForge (`versions/<mc>/neoforge/`)
- Same pattern as Forge but uses `IMenuTypeExtension.create()` instead of `IForgeMenuType.create()`
- `NeoForgeContent.register(modBus)` at `neoforge/src/main/java/com/nvidia/rtxremix/neoforge/NeoForgeContent.java`

## Tasks by Priority

### P0 — Critical (must ship)

- [ ] **Verify all 20 versions compile and register identically across loaders**
  - Compare actual runtime behavior across Fabric/Forge/NeoForge per version
- [ ] **Fix any mixin compilation errors**
  - Examine `forge.mixins.json`, `neo-forge.mixins.json`, `fabric-mappings.json`
  - Verify mixin targets exist in each loader's mixin config
- [ ] **Ensure JNI boundary is respected**
  - Verify `rtxremix-java/` does not import `net.minecraft`, `net.minecraftforge`, `net.neoforged`
  - Run `RemixJavaBoundaryTest.shimSourcesDoNotImportHostApis`
- [ ] **Verify native runtime staging works**
  - `setupRuntime` task syncs SDK, configs, textures, and Remix mods into `run/`
  - `NativeExtractor` can unpack bundled payload on launch
- [ ] **Confirm `package` task builds distributor JARs for all loaders**
  - Fabric: `rtx-remix-renderer-fabric-mc<mc>-<version>.jar`
  - Forge: `rtx-remix-renderer-forge-mc<mc>-<version>-all.jar`
  - NeoForge: `rtx-remix-renderer-neoforge-mc<mc>-<version>.jar`

### P1 — High priority (should ship)

- [ ] **Add usage instructions to README.md**
  - How to build: `.\gradlew.bat build "-PmcVersion=26.3" "-Ploader=fabric"`
  - How to install: `tools\rtx.bat launch` builds mod, installs into Prism Launcher
  - How to sign in: `tools\rtx.bat prism signin` with Microsoft account
  - How to launch: Prism Launcher selects the installed mod profile
- [ ] **Add FPS estimates per graph to README**
  - Graphs in the mod's rendering pipeline (terrain, particles, entities, lights)
  - Approximate FPS at render distance 2, 4, 8, 12+
  - Note: these are estimates based on the rendering pipeline complexity
- [ ] **Remove test code before GitHub release**
  - Per user request: "quita los test" before uploading
  - Identify and remove/generate test JARs that shouldn't ship (`tools/tests/` has 54 Python files)
- [ ] **Package .jar files for releases**
  - Build and publish `.jar` to GitHub releases
  - Choose version numbers per loader
  - Ensure JARs are self-contained with all registrations

### P2 — Medium priority (nice to have)

- [ ] **Update `project-state.json` if needed**
  - Verify catalog entries are correct for all 20 versions
  - Check support tiers, module paths, dependency pins
- [ ] **Review and clean up any TODOs in source files**
  - Search for `TODO` comments across all loader modules
  - Address or document remaining items

### P3 — Low priority (future work)

- [ ] **Benchmark different hardware configurations**
  - Document performance on various GPUs/CPUs
  - Test with/without RTX features enabled
- [ ] **Add more configuration options via rtx.conf layers**
  - Additional option layers for world profiles, biome profiles
- [ ] **Implement additional block entity renderers**
  - Beyond the CopperBeaconBlockEntity
- [ ] **Add support for additional Minecraft versions**
  - Port to 1.20.x, 1.22.x if needed

## Build Verification Commands

```powershell
# Build all loaders for a version
.\gradlew.bat build "-PmcVersion=26.3" "-Ploader=fabric"
.\gradlew.bat build "-PmcVersion=26.3" "-Ploader=forge"
.\gradlew.bat build "-PmcVersion=26.3" "-Ploader=neoforge"

# Package all loaders for a version
.\gradlew.bat package "-PmcVersion=26.3" "-Ploader=fabric"
.\gradlew.bat package "-PmcVersion=26.3" "-Ploader=forge"
.\gradlew.bat package "-PmcVersion=26.3" "-Ploader=neoforge"

# Test all loaders for a version
.\gradlew.bat test "-PmcVersion=26.3" "-Ploader=fabric"
.\gradlew.bat test "-PmcVersion=26.3" "-Ploader=forge"
.\gradlew.bat test "-PmcVersion=26.3" "-Ploader=neoforge"
```
