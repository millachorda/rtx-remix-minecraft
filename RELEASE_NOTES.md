# RTX Remix for Minecraft v1.0.0-release (NeoForge 26.3)

## Features Overview

**Full path-traced Minecraft 26.3** — Experience Minecraft with real-time path tracing on GeForce RTX GPUs. Every block, mob, and item is lit by a path tracer that computes light bounces, reflections, and color bleeding the way a film renderer does. Shadows, reflections, and indirect lighting are computed rather than painted in, creating film-quality lighting that follows the game's time of day, weather, and underwater conditions.

**The Copper Beacon** — A new directional lamp block that you can place or carry. Its beam is a real path-traced light that picks out walls, rain, and anything standing in it.

**Camera flythroughs** — Record a path by walking through your world, then replay it for video creation or exact before-and-after comparisons.

**In-game settings screen** — Configure distances, framerate, sky, lighting, exposure, and materials all within Options, with no config files to edit. Also includes a button into Remix's own Graphics Settings for quality tier adjustments.

## Multi-Loader Support

The v1.0.0 release includes support for all three major Minecraft loaders, with NeoForge as the primary loader:

- **NeoForge** — The primary loader. Uses NeoForge module JAR approach.
- **Fabric** — Full Fabric support with Fabric API for companion dependencies.
- **Forge** — Full Forge support with JarJar remapping for mod compatibility.

Each loader receives the same path-traced renderer, with loader-specific adapters handling event registration, Mixin signature translation, and resource-pack migration. The installer bundles one self-contained JAR per loader (NeoForge, Fabric, Forge).

## Installation Steps

### Using the Installer Bundle

1. Download the installer bundle `rtx-remix-renderer-mc26.3-neoforge-<mod-version>-installer.zip` from the [Releases page](https://github.com/millachorda/rtx-remix-minecraft/releases/latest).
2. Extract the archive to a folder.
3. Double-click `install.bat` and follow the menu.
4. Choose your loader: **Fabric**, **Forge**, or **NeoForge**.
5. Keep all three items ticked: **RTX Remix Renderer**, **RTX Remix Materials**, and **RTX Remix Showcase World**, then press Enter on **Continue**.
6. Sign in to your Microsoft account in the launcher.
7. Launch the **NVIDIA RTX Remix for Minecraft** profile.
8. In Singleplayer, choose **NVIDIA RTX Demo** — the showcase world.

### Manual Installation

1. Extract the installer bundle.
2. Take the JAR from `mods/<loader-id>/` and place it in your mods folder.
3. Copy `RTX-Remix-Materials-<version>.zip` to your resourcepacks folder.
4. The installer unpacks **RTX Remix Showcase World** as **NVIDIA RTX Demo** under Singleplayer.

**First launch** — The first launch is slower as the mod unpacks the RTX Remix runtime. The First Use Guide will appear over the title screen; close it or press Alt+X to continue.

## Changelog Highlights

This initial 1.0.0-release marks the first stable release of RTX Remix for Minecraft, featuring:

- **Path-traced rendering** — Full path tracing of all blocks, mobs, items, and environment effects in Minecraft 26.3
- **Multi-loader compatibility** — Fabric, Forge, and NeoForge builds with verified artifacts
- **RTX Remix Materials** — The NVIDIA-created texture pack that the renderer was tuned against
- **RTX Remix Showcase World** — The BlockWorks-built showcase world for testing and demonstration
- **Copper Beacon** — New directional lamp block with path-traced beam
- **Camera flythrough system** — Record and replay camera paths
- **In-game settings** — Full renderer configuration without leaving the game
- **Known issues beta disclaimer** — Ships with known limitations and invites community feedback

## System Requirements

- Windows 10 or 11, x64 or ARM64
- Minecraft Java Edition 26.3, on a Microsoft account that owns the game
- GeForce RTX 30-series or newer GPU with NVIDIA driver 616.92 or newer
- About 5 GB of free disk space during installation; about 3 GB stays in use
- 16 GB of system memory recommended
- Java 21 (installed by the release installer)

## What's Included in the Release Archive

- Self-contained JARs for each loader (NeoForge, Fabric, Forge)
- RTX Remix Materials texture pack ZIP
- RTX Remix Showcase World ZIP (unpacked as **NVIDIA RTX Demo**)
- Installer (`install.bat` and `installer.ps1`)
- License and attribution files

---

*Not an official Minecraft product. Not approved by or associated with Mojang or Microsoft.*

*NVIDIA, GeForce, and RTX are trademarks and/or registered trademarks of NVIDIA Corporation.*