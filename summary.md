# RTX Remix for Minecraft: Project Summary

## Documentation

**Primary Documentation:** `README.md` — Comprehensive overview of the RTX Remix for Minecraft mod, including features, installation, performance data, and contributor guides. All player, authoring, and source-build guides live under `docs/`.

**Key Documentation Files:**
- `docs/PLAYING.md` — Player guide (installation, known issues, multiplayer)
- `docs/GETTING_STARTED.md` — Local development setup, runtime staging, initialization failures
- `docs/TUNING.md` — Queue waiting, retirement gates, worker limits, JVM arguments
- `docs/RENDERING_DIAGNOSTICS.md` — Lifecycle, recapture, material updates, entity precision
- `docs/MULTI_LOADER_ARCHITECTURE.md` — Ownership boundaries across loaders
- `docs/INSTALL.md` — Detailed installation, repair, and uninstallation instructions
- `docs/CONTRIBUTING.md` — Contribution guidelines and code standards

## Build System

**Gradle** (`build.gradle` and `settings.gradle`) is the build system.

**`settings.gradle`** — Core configuration:
- Parses `project-state.json` to determine the active Minecraft version and loaders
- Validates project-state.json schema, mod identity, version formats, and loader configurations
- Declares repositories (Maven Central, Fabric/Forge/NeoForge plugin repositories)
- Applies Gradle plugins based on selected loaders
- Configures project includes and root project name from `project-state.json`

**`build.gradle`** — Build tasks and pipeline:
- **`setupRuntime`** — Syncs SDK, configs, textures, and Remix mods into `run/` for local development
- **`build`** — Builds every declared loader for the selected Minecraft target
- **`test`** — Runs every declared loader test suite
- **`package`** — Builds and verifies every loader artifact
- **`releaseArchive`** — Builds the complete multi-loader installer bundle
- **`stageReleaseAssets`** — Stages files published by a GitHub release
- Manages runtime SDK fetching, native compilation (remixbridge.dll for win64/arm64)
- Handles runtime textures, config copying, and Remix mod synchronization

**`project-state.json`** — Schema-versioned catalog authority:
- Declares supported Minecraft versions (currently 26.3 primary, 1.21.1 active)
- Defines each version's support tier, default loader, and loader catalog
- Per-version: minecraft module path, data version, graphics backend, and loader definitions
- Per-loader: display name, module path, provider, support tier, Gradle plugin, loader coordinates, metadata file, archive base name
- Currently declares Minecraft 26.3 with Fabric, Forge, and NeoForge loaders
- Also declares Minecraft 1.21.1 with NeoForge loader

## Runtime URLs and Configuration

**Runtime SDK** — Fetched via Packman and pinned in `packman/`:
- `packman/remix-sdk.packman.xml` — SDK dependencies for win64 and arm64
- `packman/textures.packman.xml` — Runtime textures (v1.1.0)
- `packman/config.packman.xml` — Remote download configuration (CloudFront + rtx-remix-external)

**Runtime Payload Locations** (after staging):
- `remix-runtime/win64/` / `remix-runtime/arm64/` — Native binaries (remixbridge.dll, pdb)
- `remix-runtime/textures/` — Runtime texture junction (637B packman pin)
- `remix-runtime/art-pack/` — RTX Remix Materials resource pack
- `remix-runtime/world/` — RTX Remix Showcase World save

**Configuration:**
- `packaging/rtx.conf` — Runtime configuration copied to `run/rtx.conf` at launch
- `tools/config.json` — Release content pins (resourcePack.version, world.version)
- `packaging/installer.ps1` — Installer with RECOMMENDED_JVM_ARGS (must match `loom.runs.client.vmArgs` in version build.gradle)

**JVM Arguments:**
- `loom.runs.client.vmArgs` in `versions/1.21.1/fabric/build.gradle` and `RECOMMENDED_JVM_ARGS` in `packaging/installer.ps1` must stay identical
- When `RECOMMENDED_JVM_ARGS` changes, append its outgoing value to `PREVIOUS_RECOMMENDED_JVM_ARGS`

## Packaging and Structure

**Project Structure** (from `README.md` Source And Tooling Layout):
- `renderer-core/` — Loader-neutral renderer behavior, resources, frame ordering, core tests
- `versions/<version>/minecraft/` — Capture, game integration, UI, and tests shared by that Minecraft target
- `versions/<version>/<loader>/` — Thin loader adapter for that Minecraft target (registration, event adapters, Mixin signatures)
- `rtxremix-java/` — Minecraft-agnostic Java facade and JNI bridge over the RTX Remix C API
- `tools/` — Developer launcher, benchmarks, profiling, SDK staging, development installation
- `packman/` — Packman bootstrap and runtime package pins
- `packaging/` — Multi-loader release installer, runtime defaults, and distribution payload
- `docs/` — Player, authoring, and source-build guides

**Loaders** currently declared: Fabric, Forge, and NeoForge for Minecraft 26.3; NeoForge for Minecraft 1.21.1

**Release Format:** One JAR per declared loader, plus RTX Remix Materials zip, RTX Remix Showcase World zip, and installer bundle