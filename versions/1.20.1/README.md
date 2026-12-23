# RTX Remix for Minecraft — Version 1.20.1

This directory contains the Minecraft 1.20.1 implementation of the RTX Remix renderer with support for **Fabric**, **Forge**, and **NeoForge** mod loaders.

## Overview

| Property | Value |
|----------|-------|
| **Minecraft Version** | 1.20.1 |
| **Java Target** | 21 |
| **Data Version** | 2105 |
| **Graphics Backend** | OpenGL |
| **Support Tier** | Active |
| **Default Loader** | NeoForge |

## Directory Structure

```
versions/1.20.1/
├── fabric/          # Fabric mod module
│   ├── build.gradle
│   └── src/main/resources/
│       ├── fabric.mod.json
│       ├── rtx-remix-renderer.accesswidener
│       └── rtx-remix-renderer.fabric.mixins.json
├── forge/           # Forge mod module
│   ├── build.gradle
│   └── src/main/resources/
│       ├── META-INF/
│       │   ├── mods.toml
│       │   └── accesstransformer.cfg
│       ├── rtx-remix-renderer.forge.mixins.json
│       └── rtx-remix-renderer.forge-quick-play.mixins.json
├── minecraft/       # Shared Minecraft integration (loader-neutral)
│   └── main/resources/
│       ├── rtx-remix-renderer.mixins.json
│       └── rtx-remix-renderer.vanilla-section.mixins.json
└── neoforge/        # NeoForge mod module
    ├── build.gradle
    └── src/main/resources/
        ├── META-INF/
        │   ├── neoforge.mods.toml
        │   └── accesstransformer.cfg
        └── rtx-remix-renderer.neoforge.mixins.json
```

---

## Loader Configurations

### Fabric

**Module**: `versions/1.20.1/fabric`  
**Gradle Plugin**: `fabric-loom` (1.9.2)  
**Project Path**: `:versions:1.20.1:fabric`

#### Dependencies
- Fabric Loader: `0.15.11` (range: `>=0.15.11`)
- Fabric API: `0.92.2+1.20.1` (range: `>=0.92.2+1.20.1`)
- Minecraft: `1.20.1`
- Java: `>=21`

#### Build Configuration (`build.gradle`)
- Uses `fabric-loom` plugin with official Mojang mappings
- Access widener: `src/main/resources/rtx-remix-renderer.accesswidener`
- JVM args tuned for G1GC with 2GB heap, optimized for rendering performance
- Benchmark JFR recording support via `-PbenchmarkJfrPath`
- Quick-play world support via `-PbenchmarkQuickPlayWorld`
- Development task `stageFabricApi` copies pinned Fabric API to `build/dev/`

#### Mod Metadata (`fabric.mod.json`)
```json
{
  "schemaVersion": 1,
  "id": "rtx-remix-renderer",
  "version": "${version}",
  "name": "RTX Remix for Minecraft",
  "entrypoints": {
    "main": ["com.nvidia.rtxremix.fabric.RtxRemixCommonMod"],
    "client": ["com.nvidia.rtxremix.fabric.RtxRemixMod"]
  },
  "mixins": [
    "rtx-remix-renderer.mixins.json",
    "rtx-remix-renderer.vanilla-section.mixins.json",
    "rtx-remix-renderer.fabric.mixins.json"
  ],
  "accessWidener": "rtx-remix-renderer.accesswidener",
  "depends": {
    "fabricloader": "${loaderVersionRange}",
    "fabric-api": "${apiVersionRange}",
    "minecraft": "${minecraftVersion}",
    "java": ">=21"
  }
}
```

#### Mixins
- **Core** (shared): 21 client + 3 server mixins from `minecraft/main/resources/rtx-remix-renderer.mixins.json`
- **Vanilla Section** (shared): 1 mixin from `minecraft/main/resources/rtx-remix-renderer.vanilla-section.mixins.json`
- **Fabric-specific** (`fabric/src/main/resources/rtx-remix-renderer.fabric.mixins.json`):
  - `CopperBeaconBlockEntityFabricMixin` (common)
  - `IndigoMeshFabricMixin`, `MultipartBakedModelFabricMixin`, `WeightedBakedModelFabricMixin`, `WindowFabricMixin` (client)

#### Access Widener (`fabric/src/main/resources/rtx-remix-renderer.accesswidener`)
- 68 entries granting access to internal Minecraft classes/fields/methods
- Uses Mojang mappings (named)
- Covers: GameRenderer, OptionInstance, ModelPart, SpriteCoordinateExpander, RenderType, RenderStateShard, SpriteContents, SectionOcclusionGraph, ViewArea, DataLayerStorageMap, ServerChunkCache, RenderChunk, PalettedContainer, SectionRenderDispatcher

---

### Forge

**Module**: `versions/1.20.1/forge`  
**Gradle Plugin**: `net.minecraftforge.gradle` (6.0.54) + `org.spongepowered.mixin` (0.8.7)  
**Project Path**: `:versions:1.20.1:forge`

#### Dependencies
- Forge: `47.2.0` (range: `[47.2,47.3)`)
- MixinExtras: `0.4.1` (Forge and common variants)
- Minecraft: `1.20.1`

#### Build Configuration (`build.gradle`)
- Source sets output to `build/sourceSets/<name>/` for class type identity across modules
- Access transformer: `src/main/resources/META-INF/accesstransformer.cfg` (SRG names)
- Uses `jarJar` for fat JAR packaging with MixinExtras nested
- `verifyPackageJarTask` validates:
  - JarJar metadata present
  - Nested MixinExtras runtime included
  - License files included
  - Mixin configs don't reference SRG refmap
  - Mixin configs don't apply `WindowMixin` (Forge has early display)
  - Key classes retain Mojmap selectors (`runTick`, `specialEffects`, `flameParticle`)

#### Mod Metadata (`META-INF/mods.toml`)
```toml
modLoader = "javafml"
loaderVersion = "[52,)"
license = "Apache-2.0"

[[mixins]]
config = "rtx-remix-renderer.mixins.json"

[[mixins]]
config = "rtx-remix-renderer.vanilla-section.mixins.json"

[[mixins]]
config = "rtx-remix-renderer.forge.mixins.json"

[[mixins]]
config = "rtx-remix-renderer.forge-quick-play.mixins.json"

[[mods]]
modId = "rtx_remix_renderer"
version = "${file.jarVersion}"
displayName = "RTX Remix for Minecraft"

[[dependencies.rtx_remix_renderer]]
modId = "forge"
mandatory = true
versionRange = "${loaderVersionRange}"
ordering = "NONE"
side = "BOTH"

[[dependencies.rtx_remix_renderer]]
modId = "minecraft"
mandatory = true
versionRange = "${minecraftVersionRange}"
ordering = "NONE"
side = "BOTH"
```

#### Mixins
- **Core** (shared): 21 client + 3 server
- **Vanilla Section** (shared): 1
- **Forge-specific** (`forge/src/main/resources/rtx-remix-renderer.forge.mixins.json`):
  - `MultipartBakedModelForgeMixin`, `WeightedBakedModelForgeMixin`, `WorldRendererForgeMixin` (client)
- **Quick-play** (`forge/src/main/resources/rtx-remix-renderer.forge-quick-play.mixins.json`):
  - `MinecraftServerForgeMixin` (optional, client)

#### Access Transformer (`META-INF/accesstransformer.cfg`)
- 68 entries using **SRG names** (ForgeGradle reobfuscation)
- Same logical targets as Fabric but with SRG field/method names (e.g., `f_104341_`, `m_109141_`)

---

### NeoForge

**Module**: `versions/1.20.1/neoforge`  
**Gradle Plugin**: `net.neoforged.moddev` (2.0.148)  
**Project Path**: `:versions:1.20.1:neoforge`

#### Dependencies
- NeoForge: `20.1.97` (range: `[20.1.97,)`)
- MixinExtras: `0.4.1` (common variant only)
- Minecraft: `1.20.1`

#### Build Configuration (`build.gradle`)
- NeoForge plugin manages Minecraft/NeoForge dependencies via version property
- Access transformers: `src/main/resources/META-INF/accesstransformer.cfg` (Mojang names)
- `verifyPackageJarTask` validates:
  - Mixin configs don't reference development refmap
  - Mixin configs don't apply `WindowMixin`
  - Key classes retain Mojmap selectors (`runTick`, `specialEffects`, `flameParticle`)

#### Mod Metadata (`META-INF/neoforge.mods.toml`)
```toml
modLoader = "javafml"
loaderVersion = "[1,)"
license = "Apache-2.0"

[[mixins]]
config = "rtx-remix-renderer.mixins.json"

[[mixins]]
config = "rtx-remix-renderer.neoforge.mixins.json"

[[mods]]
modId = "rtx_remix_renderer"
version = "${version}"
displayName = "RTX Remix for Minecraft"

[[dependencies.rtx_remix_renderer]]
modId = "neoforge"
type = "required"
versionRange = "${loaderVersionRange}"
ordering = "NONE"
side = "BOTH"

[[dependencies.rtx_remix_renderer]]
modId = "minecraft"
type = "required"
versionRange = "${minecraftVersionRange}"
ordering = "NONE"
side = "BOTH"
```

#### Mixins
- **Core** (shared): 21 client + 3 server
- **Vanilla Section** (shared): 1
- **NeoForge-specific** (`neoforge/src/main/resources/rtx-remix-renderer.neoforge.mixins.json`):
  - `ChunkRendererRegionNeoForgeMixin`, `SectionBuilderNeoForgeMixin`, `WorldRendererNeoForgeMixin` (client)

#### Access Transformer (`META-INF/accesstransformer.cfg`)
- 68 entries using **Mojang names** (NeoForge uses Mojmap directly)
- Same logical targets as Fabric/Forge but with readable Mojang names (e.g., `polygons`, `getFov`, `delegate`)

---

## Shared Minecraft Module

**Module**: `versions/1.20.1/minecraft`  
**Purpose**: Loader-neutral integration code shared by all three loaders.

### Mixin Configurations

#### `rtx-remix-renderer.mixins.json` (Core)
- **Package**: `com.nvidia.rtxremix.minecraft.mixin`
- **Plugin**: `com.nvidia.rtxremix.minecraft.RemixMixinPlugin`
- **Compatibility**: JAVA_21
- **Refmap**: `rtx-remix-renderer-refmap.json`
- **Server mixins** (3):
  - `ChunkHolderMixin`, `ServerChunkManagerMixin`, `WallBlockMixin`
- **Client mixins** (21):
  - Rendering: `BakedQuadMixin`, `BlockBufferBuilderPoolMixin`, `BlockEntityRenderDispatcherMixin`, `BuiltChunkBuffersMixin`, `BuiltChunkMixin`, `BuiltChunkStorageMixin`, `ChunkRendererRegionBuilderMixin`, `ChunkRendererRegionMixin`, `ChunkRenderingDataPreparerMixin`, `ChunkSkyLightMixin`, `ClientChunkManagerMixin`, `ClientChunkMixin`, `ClientChunkSnapshotAccess`, `ClientWorldColorMixin`, `ClientWorldMixin`, `CuboidMixin`, `Deadmau5FeatureRendererMixin`, `EntityRenderDispatcherAccessor`, `EntityRenderDispatcherMixin`, `FrustumAccessor`, `GameRendererMixin`, `GlStateManagerUploadMixin`, `GlyphAtlasTextureMixin`, `HeldItemRendererMixin`, `ItemRendererMixin`, `LightStorageMixin`, `MatrixStackAccessor`, `MatrixStackEntryAccessor`, `MinecraftClientMixin`, `ModelPartMixin`, `NativeImageAccessor`, `NativeImageBackedTextureMixin`, `NativeImageUploadMixin`, `PackedIntegerArrayMixin`, `ParticleAccessor`, `ParticleManagerAccessor`, `ParticleManagerMixin`, `ParticleStateMixin`, `RebuildTaskMixin`, `RenderSystemMixin`, `RenderableChunksMixin`, `RenderedChunkMixin`, `SpriteAtlasAccessor`, `SpriteAtlasTextureMixin`, `SpriteBillboardParticleAccessor`, `SpriteContentsAccessor`, `SpriteContentsUploadMixin`, `SpriteSourceListMixin`, `TextureManagerMixin`, `ThreadExecutorMixin`, `VertexBufferMixin`, `WorldChunkMixin`, `WorldRendererMixin`
  - Input: `KeyboardMixin`, `MouseMixin`
  - Entity/Player: `LivingEntityRendererNameMixin`, `PlayerEntityNameMixin`, `PlayerSkinTextureMixin`
  - Visual: `FoliageColorsMixin`, `GrassColorsMixin`, `DownloadingTerrainScreenMixin`, `UnfocusedFramerateMixin`
  - Blocks: `TorchBlockAccessor`

#### `rtx-remix-renderer.vanilla-section.mixins.json`
- **Package**: `com.nvidia.rtxremix.minecraft.mixin`
- **Client mixin**: `SectionBuilderMixin` (1)

---

## Build Commands

```powershell
# Build all loaders for 1.20.1
.\gradlew.bat build "-PmcVersion=1.20.1"

# Build specific loader
.\gradlew.bat build "-PmcVersion=1.20.1" "-Ploader=fabric"
.\gradlew.bat build "-PmcVersion=1.20.1" "-Ploader=forge"
.\gradlew.bat build "-PmcVersion=1.20.1" "-Ploader=neoforge"

# Test specific loader
.\gradlew.bat test "-PmcVersion=1.20.1" "-Ploader=neoforge"

# Package for distribution (fat JARs)
.\gradlew.bat package "-PmcVersion=1.20.1" "-Ploader=forge" -Parch=win64

# Run development client
.\gradlew.bat runClient "-PmcVersion=1.20.1" "-Ploader=fabric"
```

### Build Artifacts

| Loader | Development JAR Pattern | Distribution JAR Pattern |
|--------|------------------------|-------------------------|
| Fabric | `fabric/build/libs/rtx-remix-renderer-fabric-*.jar` | `fabric/build/distributions/rtx-remix-renderer-*.jar` |
| Forge | `forge/build/libs/rtx-remix-renderer-forge-*-all.jar` | `forge/build/distributions/rtx-remix-renderer-forge-*.jar` |
| NeoForge | `neoforge/build/libs/rtx-remix-renderer-neoforge-*.jar` | `neoforge/build/distributions/rtx-remix-renderer-neoforge-*.jar` |

---

## Key Differences Between Loaders

| Aspect | Fabric | Forge | NeoForge |
|--------|--------|-------|----------|
| **Access Control** | Access widener (named) | Access transformer (SRG) | Access transformer (Mojang) |
| **Window Handling** | WindowMixin in fabric.mixins.json | Early display, no WindowMixin | Early display, no WindowMixin |
| **Refmap** | Loom auto-derived | ForgeGradle SRG refmap (stripped) | Mojmap, no refmap selection |
| **Packaging** | `remapJar` | `jarJar` (fat JAR) | `jar` |
| **MixinExtras** | Not used | Forge + common variants | Common variant only |
| **Default Loader** | No | No | **Yes** |

---

## Runtime Requirements

- **Java**: 21 (64-bit)
- **OS**: Windows (x64 or ARM64)
- **GPU**: RTX-capable (NVIDIA RTX 20-series or newer)
- **Native Runtime**: RTX Remix SDK (auto-fetched by Gradle)
  - `d3d9.dll` + dependent runtime DLLs
  - USD plugin payload under `usd/`
- **Graphics Backend**: OpenGL (host Minecraft)

---

## Development Notes

1. **No runtime version switches**: Each build targets exactly one Minecraft version + loader combination. Gradle selects the version/loader at configuration time via `-PmcVersion` and `-Ploader`.

2. **Shared source**: Loader modules contain only registration, event adapters, and Mixin signature adapters. All renderer logic lives in `renderer-core/` and `versions/1.20.1/minecraft/`.

3. **JNI Bridge**: `rtxremix-java/` provides the Java facade and JNI shim over the RTX Remix C API. Native bridge (`remixbridge.dll`) built separately via `compileNativeWin64` / `compileNativeArm64`.

4. **Runtime Extraction**: `NativeExtractor` unpacks bundled native payload on first launch, version/arch change, or when `.rtx-remix-version` marker is missing.

5. **Testing**: Loader-specific test suites exclude tests requiring game bootstrap (`RemixBlockDamagePassTest`, `BlockLightRuleManagerTest`). Canonical behavior covered by root test suite.

---

## References

- [Multi-Loader Architecture](../docs/MULTI_LOADER_ARCHITECTURE.md)
- [Getting Started](../docs/GETTING_STARTED.md)
- [Tuning Guide](../docs/TUNING.md)
- [Project State](../project-state.json) (authoritative catalog)
- [Root Build Configuration](../build.gradle)