# RTX Remix Minecraft 1.21.1

## Overview

This version provides full support for Minecraft 1.21.1 with three compatible mod loaders: Fabric, Forge, and NeoForge. Each loader configuration is independent and shares the same core rendering modifications. Default loader: **NeoForge**.

## Project Structure

```
versions/1.21.1/
├── fabric/
│   ├── src/main/java/com/nvidia/rtxremix/minecraft/FabricMod.java
│   └── src/main/resources/fabric.mod.json
├── forge/
│   ├── src/main/java/com/nvidia/rtxremix/minecraft/ForgeMod.java
│   ├── src/main/resources/META-INF/
│   │   ├── mods.toml
│   │   └── accesstransformer.cfg
├── neoforge/
│   ├── src/main/java/com/nvidia/rtxremix/minecraft/NeoForgeMod.java
│   └── src/main/resources/META-INF/neoforge.mods.toml
└── README.md
```

## Loader-Specific Configurations

### Fabric

**Build File:** `build.gradle`

**Dependencies:**
- Fabric Loader: 0.16.5
- Fabric API: 0.116.10+1.21.1
- Fabric Loom: 1.9.2

**Key Features:**
- Uses Fabric Loom plugin for build automation
- Automatic mixin configuration via `fabric.mod.json`
- Access transformers for Minecraft internals

**Build Command:**
```bash
./gradlew build
```

### Forge

**Build File:** `build.gradle`

**Dependencies:**
- ForgeGradle: 6.0.54
- Minecraft Forge: 52.1.20
- Mixin Extras: 0.4.1
- Mixin Gradle: 0.7.38

**Key Files:**
- `mods.toml` - Mod metadata and dependencies
- `accesstransformer.cfg` - Access transformer mappings for SRG names

**Build Command:**
```bash
./gradlew build
```

### NeoForge

**Build File:** `build.gradle`

**Dependencies:**
- NeoForge ModDev: 2.0.148
- NeoForge: 21.1.265
- Mixin Extras: 0.4.1
- Mixin Gradle: 0.7.38

**Key Features:**
- Uses NeoForge ModDev Gradle plugin
- Modern NeoOfficial modding approach

**Build Command:**
```bash
./gradlew build
```

## Shared Configuration

### Java Version
- **Required:** Java 21
- **Target:** Java 21 bytecode

### Mixins
All loaders use mixin configuration files:
- `rtx-remix-renderer.mixins.json` (Minecraft/common mixins)
- `rtx-remix-renderer.fabric.mixins.json` (Fabric-specific)
- `rtx-remix-renderer.forge.mixins.json` (Forge-specific - implied from structure)

### Native Bridge
The mod uses a native bridge (`remixbridge.dll`) for low-level rendering integration. This native library must be built and distributed separately via Visual Studio projects.

## Build Tasks

The root `build.gradle` provides shared tasks:

| Task | Description |
|------|-------------|
| `fetchRuntime` | Download RTX Remix runtime SDK |
| `buildNative` | Build native bridge components |
| `setupRuntime` | Complete runtime setup |
| `genWorld` | Generate test world for validation |

## Common Dependencies Across Loaders

| Library | Purpose |
|---------|---------|
| Mixin | Core modding reflection/mixin utilities |
| Mixin Extras | Enhanced mixin features |
| Opus | Audio processing for RTX effects |

## Development Notes

1. **Multi-loader Pattern:** Each loader configuration is isolated. Changes to shared Java code must be compatible with all three loader architectures.

2. **Mixin Compatibility:** Mixins are defined per-loader to handle naming differences (Mojang -> SRG for Forge, Mojang for Fabric/NeoForge).

3. **Native Compilation:** Native bridge compilation requires Visual Studio 2022+ with C++ workload and Windows SDK.

4. **Testing:** Use the `genWorld` task to create a test world with RTX Remix content for validation.

## References

- Main project documentation: See root `README.md`
- Project state: `project-state.json` (authoritative configuration source)
- Build logs: `build-1.21.1.log`, `build-26.3.log`