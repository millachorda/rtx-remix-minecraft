# RTX Remix Minecraft Tools Layer Documentation

## 1. tools/AGENTS.md

### Project Overview
`rtx-remix-minecraft` renders Minecraft through NVIDIA RTX Remix. Supports Minecraft 1.21.1 with Fabric, Forge, and NeoForge. Java facade and JNI bridge tracked under `rtxremix-java/`; native runtime from dxvk-remix. Changes often span all three layers.

### Source Of Truth (priority order)
1. loader-neutral renderer behavior under `renderer-core/src/`
2. shared integration under `versions/<minecraft>/minecraft/`
3. thin adapters under `versions/<minecraft>/<loader>/`
4. `project-state.json`, root `build.gradle`, declared loader modules
5. Architecture section in AGENTS.md
6. `README.md` and guides under `docs/`

### Build, Run, Package, Test
```powershell
.\gradlew.bat build "-PmcVersion=1.21.1" "-Ploader=fabric"
.\tools\rtx.bat launch
.\gradlew.bat test "-PmcVersion=1.21.1" "-Ploader=neoforge"
.\gradlew.bat package "-PmcVersion=1.21.1" "-Ploader=forge" -Parch=win64
.\gradlew.bat releaseArchive "-PmcVersion=1.21.1" -Parch=win64
```

### Minecraft Versions And Ports
`main` contains every maintained Minecraft target under `versions/`. `project-state.json` marks each version `primary`, `active`, `maintenance`, or `archived`. CI expands catalog into one job per version/loader target. Default tag is `v<mod-version>`; other targets qualify new tags with Minecraft version.

### Runtime And Install Model
`NativeExtractor` unpacks bundled payload on first launch, version/architecture change, or when `remix-sdk/` or `d3d9.dll` is missing. Deleting `.rtx-remix-version` forces full re-extraction. Full extraction replaces mod-owned `remix-sdk/`, `rtx.conf`, and shipped textures in `textures/`, leaving other folder contents alone. With matching marker and runtime present, launch restores missing `rtx.conf`, missing runtime texture, and missing shipped files under `rtx-remix/` without replacing existing files.

Runtime resolves `rtx.conf`, `dxvk.conf`, its `rtx-remix/` folder, caches, and dump files against process working directory. When working directory differs from game directory, `RuntimeHome` moves those into game directory via environment variable the runtime reads. `user.conf` and `imgui.ini` have no such variable and stay in working directory.

### Architecture
- **Orchestration**: `renderer-core/` owns loader- and version-neutral native scene behavior, resources, and captured-frame ordering. `versions/<minecraft>/minecraft/` owns policy and game integration. Catalog loader modules contain only registration, event and Mixin signature adapters, translating loader events into shared contracts. No parallel renderer pipelines.
- **Host graphics**: `HostGraphicsIntegration` separates canonical scene/frame policy from host-window and graphics-backend operations. Current Minecraft provider owns Windows/GLFW/OpenGL capability checks, framebuffer transfer, output acquisition, presentation.
- **Overlay input**: `RemixInputGate` owns Minecraft-side capture session for Remix overlays. `KeyboardMixin` and `MouseMixin` route GLFW input through it. Capture follows whether native menu is shown, recorded by `rtx.showUI`. Menus change gate through `MinecraftRuntime.openRemixMenu` and `MinecraftRuntime.followRemixMenuVisibility`.
- **Camera paths**: Time-aware shape-preserving cubic Hermite path over nonuniform waypoint times with shortest-route unwrapped yaw. Version 1 JSON codec. World-scoped storage. Default clock follows wall time; fixed-60 clock advances one deterministic sample per rendered frame (benchmarks reuse with their own frame index).
- **Procedural clouds**: Stateless functions of cell coordinates and synchronized world time. One worker builds mesh pipeline lazily, render thread uploads one mesh per frame.
- **Terrain**: Section meshes built by Minecraft workers, merged into chunk-column assets split into byte-capped pages. Low-concurrency executor merges. Visibility rebuilds use low-priority executor producing coarse frustum index.
- **Allocation**: Collector's concurrent work stretches frames at high render distance. Hot vanilla paths are allocation-free: chunk visibility walk, block model variant selection, biome colour blending. Retained section meshes in C-allocated direct buffers outside JDK direct-memory budget.
- **Textures and atlases**: Atlas capture produces per-sprite materials plus atlas-level PBR, emissive, and luminance textures. Animated sprite uploads batched and forwarded. Glyph pages mirrored on upload.
- **Particles**: Slot preparation and CPU mesh snapshots on dedicated worker, double buffered. Vanilla particle colours are lightmap tints, not albedos.
- **Entities**: Captured in place, model evaluated once. Entities outside vanilla frustum swept up closest-first under budget. Rigid occurrences retain instances keyed by owner, category, layer, and part.
- **Lights**: Block lights created, updated, destroyed on render thread under budget. Hand-held item shares same element in hand, emitted once item's pose is on matrix stack. Terrain block lights per-frame draws, not retained instances. Light cull distance 0 means Auto resolved by `ChunkManager`.
- **Invariants**: Every Remix handle created/updated/destroyed on render thread. Retained instance submitted where created/mutated, never once per frame. Prepared particle payload holds world-space vertices and live bucket. Coplanar decal stack is one mesh in paint order. Local first-person light submitted with zero volumetric radiance scale. LabPBR sidecar never a sprite. Ordinary classes must not live in mixin package. Mixin that cancels vanilla work replays GL, fog, and framebuffer state its target would have set. Nothing but render thread reads client light while capture is on. One overlay toggle path through `RemixInputGate` alone.

### SDK Source Management
- `tools\rtx.bat sdk status --arch {win64|arm64}` reports staged source and local-copy freshness without changing it.
- `tools\rtx.bat sdk local --arch {win64|arm64} --path <path>` replaces selected junction with snapshot copy and writes `.local-sdk-source`. Without path, reuses sentinel's source, then `sdk.localPath` from ignored `tools/config.local.json`, then `../dxvk-remix/_output`. Relative paths start at repository root. Worktrees can set local default once or pass `--path`. `sdk restage` refreshes recorded snapshot.
- `tools\rtx.bat sdk packman --arch {win64|arm64|all}` clears local staging and restores pinned runtime. No-op on pinned version unless `--force` passed.
- Bridge-only builds use `gradlew.bat compileNativeWin64 compileNativeArm64`, or `rtxremix-java/native/build_native.bat x64` or `arm64`.

### Configuration Deep-Merge Order
`config.json` > `src/rtx_tools/benchmark/config.json` > `config.local.json` > world config > CLI overrides

### Public-Boundary Gate
`rtxremix-java/` must never import `net.minecraft`, `net.fabricmc`, `net.minecraftforge`, or `net.neoforged`. `RemixJavaBoundaryTest.shimSourcesDoNotImportHostApis` enforces this boundary. Wrapper and affected mod callers change in same pull request.

### Configuration Contracts
- `tools/config.json`: Shared defaults — modLoader: fabric, sdk.autoRestage: true, sdk.tracyRemote: "rtx-remix-external", world: RTXDemo v0.11.2 benchmark camera, resourcePack: texture 0.61.0, render: fullscreen false, 1920x1080, renderDistance 32, simulationDistance 12, graphicsMode 1, fov 90, maxFps 260, vsync false, modSettings: dist.light 0, dist.entity 0, light.reach 192
- `tools/config.local.json`: Git-ignored, contains local mutable pin/SDK state; SDK auto-restage writes only here; config deep-merge priority 3

## 2. tools/README.md

### Entry Point Description
Primary CLI entry point for RTX Remix Minecraft tools. Recommended first run steps and common commands.

### Recommended First Run Steps
1. Sign in to Prism: `tools\rtx.bat prism signin`
2. Check SDK status: `tools\rtx.bat sdk status`
3. Launch Minecraft: `tools\rtx.bat launch`

### Common Commands List
- `tools\rtx.bat launch` — builds mod, installs into Prism Launcher, starts Minecraft
- `tools\rtx.bat run --runs N` — runs benchmark with N runs
- `tools\rtx.bat prism signin` — signs in with Microsoft account owning Minecraft: Java Edition
- `tools\rtx.bat sdk status` — reports SDK staging freshness
- `tools\rtx.bat versions` — reports whole checkout
- `tools\rtx.bat target-status` — reports evidence for one selected target
- `tools\rtx.bat check --tests` — runs Python test suite

### SDK Source Workflow Table
| Command | Description |
|---------|-------------|
| `sdk status` | Reports staged source and local-copy freshness |
| `sdk local` | Replaces junction with snapshot copy |
| `sdk packman` | Clears local staging, restores pinned runtime |
| `sdk restage` | Refreshes recorded snapshot |

### Development Clients Safety Rules
- Do not run Gradle while a client from the same checkout is up: staging can fail on locked DLLs or replace live configuration.
- Stop the client or use another worktree.
- Build guards should prevent silently wrong artifacts.

### First-Launch Troubleshooting
- If `.rtx-remix-version` missing, full extraction occurs on first launch.
- If `remix-sdk/` or `d3d9.dll` missing, `NativeExtractor` fetches SDK automatically.
- If `rtx.conf` edited and untouched, it is never overwritten during extraction.
- Crash dumps copy process command line; launcher's account options (`--username`, `--accessToken`, `--uuid`, `--xuid`, `--clientId`) are blanked before runtime loads.

### Directory Map
Tools directory contains: `AGENTS.md`, `README.md`, `rtx.bat`, `config.json`, `docs/` (BENCHMARKING.md, BENCHMARK_FIXTURES.md, LAUNCHER.md, PROFILING.md), and other tooling files.

## 3. tools/rtx.bat

### Primary Windows CLI Entry Point
- Sets `PSModulePath=`
- Installs `uv` via PowerShell if missing
- Runs `uv run rtx %*`
- Exits with propagated error code

### Typical Usage
```batch
tools\rtx.bat launch
tools\rtx.bat run --runs 1
tools\rtx.bat prism signin
tools\rtx.bat sdk status --arch win64
tools\rtx.bat versions
tools\rtx.bat target-status
tools\rtx.bat check --tests
```

### Architecture
- Entrypoint batch script that delegates to `uv run rtx` for the actual Python/tool logic
- `uv` is a Python package manager/installer; if missing, installs via PowerShell
- All CLI subcommands (launch, sdk, prism, run, versions, etc.) are handled by the `rtx` Python entry point
- Exits with error code propagated from underlying command

## 4. docs/BENCHMARKING.md

### Benchmark Behavior
- Counters and diagnostics for measuring rendering performance
- Stall watchdogs: startup (480s), preview (45s), heartbeat (90s), poll timeout (600s)
- Native crash classification: AccessViolation, NativeHeapCorruption, DeviceLost, JvmCrash, MinecraftCrash
- Machine-wide cleanup kills `java.exe`, `javaw.exe`, `capture.exe` before/after runs
- Opacity micromap budget management
- GPU/device failure handling

### Native Crash Handling
- Classification of native crashes during benchmark runs
- Machine-wide cleanup of Java processes and capture executive before/after runs

### Artifact Layout
- Results manifests stored in `results/<timestamp>/`
- Comparison methodology for benchmark results

### Shader Compilation Guard
- Async disabled for benchmarks to ensure deterministic results

## 5. docs/BENCHMARK_FIXTURES.md

### World/Camera Fixture Layout
- World fixture layout and pin configuration
- Per-world configuration
- Authoring/fetching workflow for benchmarks

### Entity Sanitization
- `worldSanitizer.stripEntitiesOnStage` for entity sanitization during benchmark setup

### Camera Schema Migration v1
- Version 1 JSON schema for camera paths
- Catmull-rom splines as the path type
- World-scoped storage for camera paths
- Shot sets live in directory named by trigger, never inside a world fixture

### Pin Configuration
- Pin files define which world and camera to use for benchmarks
- Per-world config specifying benchmark parameters

## 6. docs/LAUNCHER.md

### Dashboard Flags and Modes
- SDK variant vs source distinction
- Development clients PID ownership/shared-machine safety
- Runtime telemetry consent distinction

### SDK Variant vs Source
- SDK variant: pinned runtime from Packman
- SDK source: local overrides or copies

### Development Clients Safety
- PID ownership considerations on shared machines
- Safety rules for running multiple clients

### Runtime Telemetry Consent Distinction
- Separate consent flags for different telemetry types

### SDK Auto-Restage Configuration
- `sdk.autoRestage: true` in `config.json` controls automatic restaging
- Restage writes only to `config.local.json`

### Worktree Isolation
- Worktrees used for isolated development
- Prevents staging conflicts when multiple clients run

## 7. docs/PROFILING.md

### JFR and Tracy Analysis Modules
- `src/rtx_tools/profiler/` contains profiling modules
- `profile-schema.json` defines the profiling data schema
- Generators and aggregation logic for profiling data
- Catalog/dashboard integration for profiling results

### Tracy Capture Protocol Pin
- `TRACY_NO_SYSTEM_TRACING` alignment for Tracy capture
- Protocol-specific pin configuration

### Profile Schema
- Structure of profiling data generated during runs
- Used by aggregation and dashboard components

## 8. tools/config.json

### Shared Defaults
```json
{
  "modLoader": "fabric",
  "sdk.autoRestage": true,
  "sdk.tracyRemote": "rtx-remix-external",
  "world": "RTXDemo v0.11.2 benchmark camera",
  "resourcePack": "texture 0.61.0",
  "render": {
    "fullscreen": false,
    "width": 1920,
    "height": 1080,
    "renderDistance": 32,
    "simulationDistance": 12,
    "graphicsMode": 1,
    "fov": 90,
    "maxFps": 260,
    "vsync": false
  },
  "modSettings": {
    "dist.light": 0,
    "dist.entity": 0,
    "light.reach": 192
  }
}
```

### Configuration Deep-Merge Priority (3rd priority)
`config.json` is the base shared defaults file. It is overridden by `src/rtx_tools/benchmark/config.json`, then `config.local.json` (git-ignored), then world config, then CLI overrides.

## 9. tools/config.local.json

### Status
- Git-ignored file
- Contains local mutable pin/SDK state
- SDK auto-restage writes only here
- Does not exist in the current repository checkout

### Deep-Merge Priority (priority 3)
After `config.json` and `src/rtx_tools/benchmark/config.json`, but before world config and CLI overrides.

### Typical Contents (when present)
- Local SDK path overrides
- Pinned runtime architecture selections
- Development-specific configuration overrides

---

**Summary generated from**: tools/AGENTS.md, tools/README.md, tools/rtx.bat, docs/BENCHMARKING.md, docs/BENCHMARK_FIXTURES.md, docs/LAUNCHER.md, docs/PROFILING.md, tools/config.json

**Configuration merge order**: config.json > src/rtx_tools/benchmark/config.json > config.local.json > world config > CLI overrides

**config.local.json status**: Git-ignored, does not exist in current checkout