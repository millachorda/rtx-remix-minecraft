# TODO: Remaining Work for RTX Remix for Minecraft

Based on codebase examination across Fabric, Forge, and NeoForge ports for Minecraft 1.21.1.

## Overview

The mod registers shared content (beacon block, block entity, screen handler, particles) across three loader variants. All three are functionally complete but may have minor differences in implementation patterns.

## Module Structure

- `renderer-core/` — loader-neutral terrain rendering, lighting, texturing
- `rtxremix-java/` — JNI facade over dxvk-remix C API (must NOT import net.minecraft/forge/neoforged)
- `tools/` — Python utilities
- Loader modules: `versions/1.21.1/fabric/`, `versions/1.21.1/forge/`, `versions/1.21.1/neoforge/`

## Loader-Specific Notes

### Fabric (`versions/1.21.1/fabric/`)
- Uses `Registry.register` for Block/Item/BlockEntity/MENU/Particle registries
- Uses `ExtendedScreenHandlerType` for screen handler with packet codec
- Uses `ItemGroupEvents` for creative tab registration
- Uses `PayloadTypeRegistry.playC2S()` + `ServerPlayNetworking.registerGlobalReceiver()` for C2S packets
- `FabricContent.register()` at `fabric/src/main/java/com/nvidia/rtxremix/fabric/FabricContent.java`

### Forge (`versions/1.21.1/forge/`)
- Uses `IEventBus` with `RegisterEvent` for all registrations
- Uses `IForgeMenuType.create()` for menu type
- Uses `BuildCreativeModeTabContentsEvent` for creative tab
- `ForgeContent.register(modBus)` at `forge/src/main/java/com/nvidia/rtxremix/forge/ForgeContent.java`

### NeoForge (`versions/1.21.1/neoforge/`)
- Same pattern as Forge but uses `IMenuTypeExtension.create()` instead of `IForgeMenuType.create()`
- `NeoForgeContent.register(modBus)` at `neoforge/src/main/java/com/nvidia/rtxremix/neoforge/NeoForgeContent.java`

## Content Registered (all loaders)

- ✅ `CopperBeaconBlock` — Block entity beacon
- ✅ `CopperBeaconBlockEntity` — Articulated beacon model
- ✅ `CopperBeaconScreenHandler` — Screen handler with `CopperBeaconScreenData`
- ✅ `rapid_foam`, `rapid_foam_dot`, `rapid_mist` — Particle types
- ✅ Beacon block item
- ✅ Beacon block entity type
- ✅ CopperBeaconUpdatePayload C2S packet
- ✅ Creative tab entry (FUNCTIONAL_BLOCKS)

## Tasks by Priority

### P0 — Critical (must ship)

- [ ] **Verify all three loaders compile and register identically**
  - Compare actual runtime behavior across Fabric/Forge/NeoForge
  - Ensure beacon block entity, screen handler, and particles work in each
- [ ] **Fix any mixin compilation errors**
  - Examine `forge.mixins.json`, `neo-forge.mixins.json`, `fabric-mappings.json`
  - Verify mixin targets exist in each loader's mixin config
- [ ] **Ensure JNI boundary is respected**
  - Verify `rtxremix-java/` does not import `net.minecraft`, `net.minecraftforge`, `net.neoforged`
  - Run `RemixJavaBoundaryTest.shimSourcesDoNotImportHostApis`
- [ ] **Verify native runtime staging works**
  - `setupRuntime` task syncs SDK, configs, textures, and Remix mods into `run/`
  - `NativeExtractor` can unpack bundled payload on launch
- [ ] **Confirm `package` task builds distributor JARs for all three loaders**
  - Fabric: `rtx-remix-renderer-fabric-mc1.21.1-<version>.jar`
  - Forge: `rtx-remix-renderer-forge-mc1.21.1-<version>-all.jar`
  - NeoForge: `rtx-remix-renderer-neoforge-mc1.21.1-<version>.jar`

### P1 — High priority (should ship)

- [ ] **Add usage instructions to README.md**
  - How to build: `.\gradlew.bat build "-PmcVersion=1.21.1" "-Ploader=fabric"`
  - How to install: `tools\rtx.bat launch` builds mod, installs into Prism Launcher
  - How to sign in: `tools\rtx.bat prism signin` with Microsoft account
  - How to launch: Prism Launcher selects the installed mod profile
- [ ] **Add FPS estimates per graph to README**
  - Graphs in the mod's rendering pipeline (terrain, particles, entities, lights)
  - Approximate FPS at render distance 2, 4, 8, 12+
  - Note: these are estimates based on the rendering pipeline complexity
- [ ] **Remove test code before GitHub release**
  - Per user request: "quita los test" before uploading
  - Identify and remove/generate test JARs that shouldn't ship
- [ ] **Package .jar files for releases**
  - Build and publish `.jar` to GitHub releases
  - Choose version numbers per loader
  - Ensure JARs are self-contained with all registrations

### P2 — Medium priority (nice to have)

- [ ] **Add FPS estimates per graph to README.md**
  - Based on rendering pipeline: terrain meshes, particle simulation, entity capture, light updates
  - Rough estimates: RD2 ~60 FPS, RD4 ~45 FPS, RD8 ~30 FPS, RD12 ~20 FPS
  - These vary significantly based on hardware and world complexity
- [ ] **Update `project-state.json` if needed**
  - Verify Minecraft 1.21.1 catalog entry is correct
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
# Build all loaders
.\gradlew.bat build "-PmcVersion=1.21.1" "-Ploader=fabric"
.\gradlew.bat build "-PmcVersion=1.21.1" "-Ploader=forge"
.\gradlew.bat build "-PmcVersion=1.21.1" "-Ploader=neoforge"

# Package all loaders
.\gradlew.bat package "-PmcVersion=1.21.1" "-Ploader=fabric"
.\gradlew.bat package "-PmcVersion=1.21.1" "-Ploader=forge"
.\gradlew.bat package "-PmcVersion=1.21.1" "-Ploader=neoforge"

# Test all loaders
.\gradlew.bat test "-PmcVersion=1.21.1" "-Ploader=fabric"
.\gradlew.bat test "-PmcVersion=1.21.1" "-Ploader=forge"
.\gradlew.bat test "-PmcVersion=1.21.1" "-Ploader=neoforge"
```
