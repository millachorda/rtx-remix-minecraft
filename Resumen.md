# Resumen Técnico: RTX Remix para Minecraft

## Visión General

**RTX Remix para Minecraft** es un mod que renderiza Minecraft con trazado de rayos en tiempo real mediante el framework NVIDIA RTX Remix. El proyecto admite **tres versiones de Minecraft** con los loaders Fabric, Forge y NeoForge (9 combinaciones totales). El renderer core es neutral en cuanto a cargador y versión, mientras que la integración específica de cada versión y loader reside en carpetas separadas.

| Versión | Tier | Loader por defecto | Loaders soportados |
|---|---|---|---|
| **26.3** | primary/official | fabric | 3 (fabric, forge, neoforge) |
| **1.21.1** | active | neoforge | 3 (fabric, forge, neoforge) |
| **1.20.1** | active | neoforge | 3 (fabric, forge, neoforge) |

Todas las versiones usan Java 21 y backend gráfico OpenGL en Windows (x64/ARM64).

## Estructura del Proyecto

| Carpeta | Propósito |
|---|---|
| `renderer-core/` | Comportamiento del renderer neutral a cargador y versión: política de escena Remix, recursos, ordenado de frames, queues y budgets. No depende de Minecraft ni loader. |
| `versions/<version>/minecraft/` | Integración compartida por esa versión de Minecraft: captura, lifecycle, menús, networking, traducción a inputs del renderer. |
| `versions/<version>/<loader>/` | Adaptador delgado: registro, firmas de Mixin, traductor de eventos a contratos compartidos. No crea pipelines paralelos del renderer. |
| `rtxremix-java/` | Fachada Java y puente JNI sobre la API C de RTX Remix. Nunca importa clases de Minecraft (`RemixJavaBoundaryTest` lo valida). |
| `tools/` | Lanzador para desarrollador (`rtx.bat`), benchmarks, profiling, staging de SDK e instalación de desarrollo. |
| `packaging/` | Instalador PowerShell multiplataforma (`installer.ps1` ~5100 líneas), defaults del runtime (`rtx.conf`), payload de distribución, migración de resource packs. |
| `docs/` | 11 guías técnicas: GETTING_STARTED, MULTI_LOADER_ARCHITECTURE, TUNING, RENDERING_DIAGNOSTICS, PLAYING, CAMERA_PATHS, BLOCK_LIGHTS, PROFILING, BENCHMARKING, CONTRIBUTING, IN_GAME_GUIDE. |
| `packman/` | Bootstrap de Packman y pines del runtime empaquetado (`remix-sdk.packman.xml`, `textures.packman.xml`, `packman-bootstrap.xml`). |
| `remix-runtime/` | Directorio fuera de `build/` para SDK y runtime binarios (junctions de Packman). Contiene `win64/`, `arm64/`, `textures/`, `art-pack/`, `world/`. Git nunca lo trackea. |

## Arquitectura Multi-Loader

### Límites de responsabilidad (4 territorios)

1. **renderer-core/**: Política de escena Remix, recursos, ordenado de frames, queues y budgets. Sin dependencias de Minecraft ni loader.
2. **versions/<version>/minecraft/**: Comportamiento compartido por versión: captura, lifecycle, menús, networking, traducción a inputs del renderer.
3. **versions/<version>/<loader>/**: Solo registro, metadata, traducción de firmas de hook y provider para diferencias genuinas del loader. No pipelines paralelos.
4. **Provider gráfico host**: Window, graphics-API, framebuffer-transfer, presentación. Actual: Windows/OpenGL. No mover a renderer-core.

### Selección en tiempo de configuración

Gradle selecciona un par versión/loader en tiempo de configuración vía `-PmcVersion=<version>` y `-Ploader=<loader>`, produciendo un JAR objetivo magro sin directivas de preprocesador en fuentes Java.

### Paridad semántica

Objetivo: mismas decisiones de escena, mismos invariantes de propiedad y mismo resultado visible para estado de juego equivalente. Fixtures de mundo, cámara y shots deterministas proveen evidencia reutilizable.

## Build System (Gradle)

### Propiedades principales

```
-PmcVersion=<versión>    # Selecciona versión de Minecraft (26.3, 1.21.1)
-Ploader=<loader>        # Restringe a un loader (fabric, forge, neoforge)
-Parch=<arch>            # win64 | arm64 (default: win64)
-PrtxPreset=<preset>     # quality preset para packaging
```

### Comandos principales

```powershell
# Build para Fabric 26.3 (primary)
.\gradlew.bat build "-PmcVersion=26.3" "-Ploader=fabric"

# Build para Forge 26.3
.\gradlew.bat build "-PmcVersion=26.3" "-Ploader=forge"

# Build para NeoForge 26.3
.\gradlew.bat build "-PmcVersion=26.3" "-Ploader=neoforge"

# Build para Fabric 1.21.1
.\gradlew.bat build "-PmcVersion=1.21.1" "-Ploader=fabric"

# Build para Forge 1.21.1
.\gradlew.bat build "-PmcVersion=1.21.1" "-Ploader=forge"

# Build para NeoForge 1.21.1 (default)
.\gradlew.bat build "-PmcVersion=1.21.1" "-Ploader=neoforge"

# Build para Fabric 1.20.1
.\gradlew.bat build "-PmcVersion=1.20.1" "-Ploader=fabric"

# Build para Forge 1.20.1
.\gradlew.bat build "-PmcVersion=1.20.1" "-Ploader=forge"

# Build para NeoForge 1.20.1 (default)
.\gradlew.bat build "-PmcVersion=1.20.1" "-Ploader=neoforge"

# Package con arquitectura específica
.\gradlew.bat package "-PmcVersion=26.3" "-Ploader=fabric" -Parch=win64

# Release archive (incluye JARs, Materials pack, Showcase World, installer)
.\gradlew.bat releaseArchive "-PmcVersion=26.3" -Parch=win64

# Compilación nativa (solo bridge)
.\gradlew.bat compileNativeWin64 compileNativeArm64
```

### Tareas clave del root build.gradle

- **compileNativeWin64 / compileNativeArm64**: Invocan `rtxremix-java/native/build_native.bat`
- **setupRuntime**: Fetch SDK via Packman antes de sync
- **stageReleaseAssets**: Colecta JARs + Materials zip + Showcase World zip
- **materialsArchive / worldArchive**: Desde pins en `tools/config.json`
- **package**: Embeds native payload (bridge + SDK) en JAR self-contained

### Pass-throughs de JVM tuning (identical en ambos lugares)

- `loom.runs.client.vmArgs` en `versions/1.21.1/fabric/build.gradle`
- `RECOMMENDED_JVM_ARGS` en `packaging/installer.ps1`

Cuando `RECOMMENDED_JVM_ARGS` cambia, append valor anterior a `PREVIOUS_RECOMMENDED_JVM_ARGS`.

## Runtime Model

### Dependencias nativas

El mod **requiere runtime nativo** (no solo código Java). `NativeExtractor` desempaqueta payload embebido en:
- Primera carga
- Cambio de versión o arquitectura
- Falta `remix-sdk/` o `d3d9.dll`
- Eliminación de `.rtx-remix-version` (fuerza full re-extraction)

### Flujo de extracción (3 modos)

1. **Primera carga**: Desempaqueta runtime a `.rtx-remix-version`
2. **Modo restore** (marker + runtime presentes): Restaura solo `rtx.conf`, texturas faltantes y archivos bajo `rtx-remix/` sin reemplazar archivos editados por usuario
3. **Extracción completa** (eliminar marker): Reemplaza `remix-sdk/`, `rtx.conf` y texturas embarcadas en `textures/`

### Archivos críticos

- `renderer-core/main/resources/rtx-remix-shipped-payload.sha256`: Hash de cada versión embarcda (nunca remueve líneas)
- `packaging/rtx.conf`: Configuración runtime (archivos editados por usuario nunca sobrescritos)
- `remix-sdk/`: Runtime DXVK-Remix con `d3d9.dll` y DLLs dependientes
- `rtx-remix/`: Payload author-owned (usuario edita, mod no sobrescribe en full extraction)

### Instalador PowerShell (`packaging/installer.ps1` ~5102 líneas)

- Detección Java: PATH, JDK gestionado, MS Launcher bundled
- Lanzador: Prism o Microsoft Launcher
- Prism portable: Descarga con verificación SHA-256
- Instalación loaders: Fabric API, Forge, NeoForge
- HashVerification contra `PRISM_KNOWN_HASHES`
- Modos: Install, Upgrade, Repair, Uninstall, Export
- UIDs Prism: Fabric `net.fabricmc.fabric-loader`, Forge `net.minecraftforge`, NeoForge `net.neoforged`

### Configuración Prism

El installer configura instancias Prism checkout-specific. Portable Prism mantiene perfil bajo `run-prism/`. `tools\rtx.bat prism signin` requiere cuenta Microsoft con Minecraft Java Edition.

## JNI Bridge (`rtxremix-java/`)

### Arquitectura del bridge

```
Java (RemixAPI.java, RemixBridge.java)
    ↓ JNI (static native methods)
C++ (remixbridge.cpp) → LoadLibrary d3d9.dll → remixapi_InitializeLibrary
    ↓
Native Remix C API (remix_c.h copiado de dxvk-remix)
```

### Invariantes del bridge

- **Cada llamada Remix va guardada por `remixCall`** (excepto LoadLibrary/FreeLibrary de d3d9.dll)
- **Solo ByteBuffers directos** — nunca heap buffers en JNI entry points
- **Afinidad de render thread**: handles creados, actualizados, destruidos en render thread
- **Header/runtime lockstep**: `remix_c.h` copiado coincide con SDK pinnado en `packman/remix-sdk.packman.xml`
- **Validación ABI**: `StructType.java` constants = `REMIXAPI_STRUCT_TYPE_*` en header
- **Cadena crash reporter**: VEH en x64 pasa faults en runtime a crash reporter del runtime primero; otras arches dejan a HotSpot. `-Drtxremix.forwardRemixFaults=false` desactiva en x64.

### Inicialización

```java
// RemixBridge.java - static init
static {
    System.loadLibrary("remixbridge");  // remixbridge.dll
    // remixapi_InitializeLibrary llamado con versión MAKE(major, minor, patch)
}
```

### Funciones JNI exportadas (RemixBridge.java ↔ remixbridge.cpp)

**Inicialización y lifecycle:**
- `nInitializeLibrary` → `remixapi_InitializeLibrary`
- `nUninitializeLibrary` → cleanup

**Gestión de assets (textures, materials, meshes, lights):**
- `nCreateTexture` / `nUpdateTexture` / `nDestroyTexture`
- `nCreateMaterial` / `nUpdateMaterial` / `nDestroyMaterial`
- `nCreateMesh` / `nUpdateMesh` / `nDestroyMesh`
- `nCreateLight` / `nUpdateLight` / `nDestroyLight`
- `nCreateInstance` / `nUpdateInstance` / `nDestroyInstance`

**Camera y frame:**
- `nSetCamera` (posición, orientación, proyección)
- `nBeginFrame` / `nEndFrame` / `nPresentFrame`

**Water normals (Tessendorf FFT):**
- `nGenerateWaterNormals` → genera flipbook 120-frame RG8_UNORM 1024² (12×10 sprite sheet, 20 FPS = 6s loop)

**DLSS / Ray Reconstruction / NRD:**
- `nSetDLSSMode` / `nSetRRMode` / `nSetNRDMode`

**DXVK Interop:**
- `nGetD3D9Device` / `nGetDXVKDevice`

**Crash reporting:**
- `nSetCrashCallback` → VEH chain

### Water Normal Generation (determinística, in-memory)

- **Algoritmo**: Tessendorf FFT-based ocean simulation (Philips spectrum)
- **Output**: 120-frame flipbook RG8_UNORM, 1024×1024, 12×10 sprite sheet
- **Tamaño**: 120 × 1024 × 1024 × 2 bytes = ~24,576 KB
- **Loop**: 6 segundos a 20 FPS, tileable
- **Código**: `rtxremix-java/native/water_normals.{h,cpp}`

### LabPBR Material Format

- Sidecar textures: `_n` (normal), `_s` (smoothness), `_sss` (subsurface)
- **Nunca** stitched en atlas: `LabPBRSidecarFilter` + `SpriteSourceListMixin` filtran
- Atlas copiado a Remix = base colour only (mip chain promedio en coarse mips tintaría vecinos)
- Consumers cargan via `LabPBRVariants`

## Native Build

### Requisitos

- **Visual Studio 2022** con C++ Desktop workload
- **Windows SDK** (10.0.19041+)
- **JDK 21** (64-bit), `JAVA_HOME` apuntando a él
- **x64** y **ARM64** targets soportados

### Script: `rtxremix-java/native/build_native.bat`

```bat
build_native.bat x64      # Compila remixbridge.dll para x64
build_native.bat arm64    # Compila para ARM64 (auto-detecta toolset via libcpmt.lib search)
```

**ARM64**: Requiere `vcvarsall.bat arm64` o `x64_arm64` cross-compile. Script auto-detecta buscando `libcpmt.lib` en directorios ARM64.

### Output

- `build/native/win64/remixbridge.dll`
- `build/native/arm64/remixbridge.dll`

### Packman SDK pins (`packman/remix-sdk.packman.xml`)

```xml
<!-- win64 -->
<package name="remix-sdk" version="26.3.0" arch="win64" />
<!-- arm64 -->
<package name="remix-sdk" version="26.3.0" arch="arm64" />
```

### Header `remix_c.h`

Copiado de `dxvk-remix` runtime. **Nunca editar en aislamiento**. Actualizar cuando:
1. Runtime package publicado y pinnado en `packman/remix-sdk.packman.xml`
2. `remixbridge.cpp` marshalling actualizado
3. `RemixBridge.java`, `RemixAPI.java`, data holders actualizados
4. Mod callers actualizados

`REMIXAPI_VERSION_{MAJOR,MINOR,PATCH}` en header → pasados a `remixapi_InitializeLibrary` via `REMIXAPI_VERSION_MAKE`.

### StructType constants (4 lugares para sincronizar tras rebase)

1. `public/include/remix/remix_c.h` en dxvk-remix
2. `src/dxvk/rtx_render/rtx_remix_specialization.inl` en dxvk-remix
3. `rtxremix-java/native/include/remix_c.h` aquí
4. `rtxremix-java/src/com/nvidia/rtxremix/StructType.java` aquí

## Testing

### JVM Tests (no cruzan JNI, no renderizan)

- **TerrainStateTest**: Entry point para chunk-pipeline tests
- **MixinPackageBoundaryTest**: Ordinarias no en paquete mixin
- **ShippedPayloadHistoryTest**: Valida `rtx-remix-shipped-payload.sha256` append-only
- **ChunkRenderingDataPreparerMixin**, **FarChunkProbeTest**: Visibility walk = vanilla exact

### Python Tooling Tests

```powershell
tools\rtx.bat check --tests
```

Config en `tools/config.json` (pins demo world, art pack). Machine-local en `tools/config.local.json` (ignorado).

### Verificación visual / Integración

```powershell
tools\rtx.bat launch --minecraft-version 26.3 --loader fabric
```

Lanza Minecraft con mod instalado en Prism checkout-specific. Observar comportamiento rendering.

### Benchmarking

- **StillShotSession**: Pose fija, wait settle, capture
- **Fixed-60 clock**: 1 sample/frame determinístico para comparaciones
- **Benchmarking docs**: `tools/docs/BENCHMARKING.md`, `tools/docs/PROFILING.md`

### Cámara y Still Shots

- **Camera paths**: Catmull-Rom shape-preserving, non-uniform timestamps, yaw shortest-route unwrap
- **Formato**: JSON version 1 estricto, discriminator `"catmull-rom"`
- **Storage**: `<gameDir>/camera-paths/<world-key>/<name>.json`
- **Still shots**: `docs.shots.json` (weather, path tracing on/off, cloud style)
- **Comandos**: `/rtx camera record|play|stop|status`, `/rtx shot mark|list|remove`

## Minecraft Versions (project-state.json → `multi-version/v1`)

### 26.3 — **PRIMARY / OFFICIAL**
| Campo | Valor |
|---|---|
| Tier | `primary` |
| Loader por defecto | `fabric` |
| Loaders | `fabric: active`, `forge: active`, `neoforge: active` (3 loaders) |
| Java target | 21 |
| Data version | 4500 |
| Graphics backend | OpenGL |
| Fabric API | 0.116.10+26.3 (v0.16.5 loader) |
| Forge | 52.1.20 (v6.0.54 Gradle plugin) |
| NeoForge | 21.1.265 (v2.0.148 Gradle plugin) |

### 1.21.1 — **ACTIVE**
| Campo | Valor |
|---|---|
| Tier | `active` |
| Loader por defecto | `neoforge` |
| Loaders | `fabric: active`, `forge: active`, `neoforge: active` (3 loaders) |
| Java target | 21 |
| Data version | 2105 |
| Graphics backend | OpenGL |
| Fabric API | 0.116.10+1.21.1 (v0.16.5 loader) |
| Forge | 52.1.20 |
| NeoForge | 21.1.265 |

### 1.20.1 — **ACTIVE**
| Campo | Valor |
|---|---|
| Tier | `active` |
| Loader por defecto | `neoforge` |
| Loaders | `fabric: active`, `forge: active`, `neoforge: active` (3 loaders) |
| Java target | 21 |
| Data version | 2105 |
| Graphics backend | OpenGL |
| Fabric API | 0.92.2+1.20.1 (v0.15.11 loader) |
| Forge | 47.2.0 |
| NeoForge | 20.1.97 |

### Resumen de Versions
| Versión | Tier | Loader por defecto | Loaders | Data Version |
|---|---|---|---|---|
| 26.3 | primary/official | fabric | 3 (fabric, forge, neoforge) | 4500 |
| 1.21.1 | active | neoforge | 3 (fabric, forge, neoforge) | 2105 |
| 1.20.1 | active | neoforge | 3 (fabric, forge, neoforge) | 2105 |

## Loader Differences

| Aspecto | Fabric | Forge | NeoForge |
|---|---|---|---|
| Plugin Gradle | `fabric-loom` v1.9.2 | `net.minecraftforge.gradle` v6.0.54 | `net.neoforged.gradle` v2.0.148 |
| Mixin Gradle version | - | 0.7.38 | - |
| Mixin config | `fabric.mixins.json` | `forge.mixins.json` | `neoforge.mixins.json` |
| Entry point | `FabricClient` | `ForgeClient` | `NeoForgeClient` |
| Event bus | Fabric API | Forge Bus | NeoForge Bus |
| Resource pack migration | `migrate_resource_packs.ps1` | Idem | Idem |
| Test task | `fabric/test` | `forge/test` | `neoforge/test` |
| runClient | `runClient` | `runClient` | `runClient` |
| Fabric API version por MC | 0.116.10+26.3 (26.3)<br>0.116.10+1.21.1 (1.21.1)<br>0.92.2+1.20.1 (1.20.1) | - | - |
| Loader version | 0.16.5 (26.3, 1.21.1)<br>0.15.11 (1.20.1) | 52.1.20 (26.3, 1.21.1)<br>47.2.0 (1.20.1) | 21.1.265 (26.3, 1.21.1)<br>20.1.97 (1.20.1) |

**Semantic parity**: Mismas decisiones de escena, mismos invariantes, mismo resultado visible. Fixtures mundo/cámara/shots compartidos.

## Key Invariants (Resumen ejecutivo)

### Render Thread & Concurrency
- Cada handle Remix: creado, actualizado, destruido en **render thread**
- Workers entregan CPU data via bounded generation-tagged queues (`BlockDataQueue`, `ChunkManager`)
- Instancia retained: submit donde se crea/muta, **nunca once per frame**
- Particle payload preparado: world-space vertices + live bucket, discard en suspend/teardown
- Decal coplanar stack (banner patterns): **un mesh en paint order** (Remix ordena por primitive index)

### Lights
- First-person local light: **zero volumetric radiance scale** (evita smear en volumetric grid)
- Held item lit element: **una decisión** en `HeldLightState` (flame, smoke, hand light, beam consultan)
- Terrain block lights: per-frame draws, **no retained instances**; no dibujar = cull completo
- Cull distance 0 = Auto: `ChunkManager` resuelve contra render distance
- Flood rebuild en slices per-frame, swap al completar; sección mid-build marca dirty

### Memory & Allocation
- Hot paths portados **allocation-free**: visibility walk, block model selection, biome blending, server chunk list
- Retained section meshes: **C-allocated direct buffers** fuera de JDK direct-memory budget (`SectionMeshData`, `DirectBufferPool`)
- Render-region snapshots: pooled heap arrays (`RenderRegionStoragePool`)
- Reference counts explícitos: creator→worker→queue→TerrainState entry; column build retiene antes de submit, release en finally
- Over-release rechazado (`SectionMeshData`), buffer idle ignorado (`DirectBufferPool`)

### Textures & Atlases
- Atlas capture: per-sprite materials + atlas-level PBR/emissive/luminance
- Animated sprite uploads: batched y forwarded (necesita upload hook, patch types, runtime support)
- Glyph pages: mirrored on upload (vanilla ensambla en GPU, nunca CPU)
- LabPBR sidecars: **nunca sprite**, filtrados de cada atlas vanilla stitches

### Entities
- Captura en **render thread** (vanilla comparte mutable renderer/model instances)
- Entidades fuera frustum: swept closest-first bajo budget (shadows/reflections)
- Entity con Remix light este frame: swept a cualquier distancia
- Rigid occurrences: retienen instances keyed by owner, category, layer, part
- Strips/beams: stream transient meshes per frame

### Camera & Config
- Camera schema: **strict version 1**, discriminator `"catmull-rom"` inmutable
- Still shots: archivo separado con codec propio, nunca campos extra en waypoint
- Authored paths separados de launcher fixture staging
- Dynamic blended values: **conf layer**, nunca user-layer config write
- `rtx.showUICursor = false` en `packaging/rtx.conf` (mod no escribe; runtime software cursor puede ocultar OS cursor)

### Runtime & Extraction
- `remix-sdk/` y `rtx.conf`: **mod-owned**
- `rtx-remix/` payload: **author-owned** (usuario edita, mod no sobrescribe en full extraction)
- Native compile tasks, `setupRuntime`, `package` alineados con packaged contents (`NativeExtractor`, `build.gradle`)
- Runtime files siguen **game directory**, no process working directory (`RuntimeHome` antes de load)
- Launcher account options (`--username`, `--accessToken`, etc.) **blanqueadas** en command line antes de load runtime (crash dumps copian esa línea)

### Overlay Input
- **Un solo toggle path**: `RemixInputGate` owns capture session
- Todo open request via `MinecraftRuntime.openRemixMenu`
- Todo menu runtime muestra/oculta llega a gate via `MinecraftRuntime.followRemixMenuVisibility` (llamado en `GameRendererMixin` start of frame, zero allocation)
- Packaged runtime menu binding lejos de Alt+X (`KeyboardMixin`, `MouseMixin`, `RtxSettingsScreen`, `packaging/rtx.conf`)

### Misc
- Vanilla worker pool y section-builder concurrency **capped** (`WorkerPoolPolicy`, `RemixMixinPlugin`, `SectionBuildConcurrency`)
- Nada salvo render thread lee client light (`World.getLightLevel`, `LightingProvider.get`) mientras capture on: published snapshot = engine live map
- `JOIN` y `DISCONNECT` no paired across server reconfig: join handler release previous session state antes acquire new
- Terrain budget loops: allocation-free, no `System.nanoTime` per native call; reuse `ProfileScope`, deadline read, `TerrainNativeCallStats`
- Terrain recapture: clear Remix terrain, reload vanilla, explicitly queue previous built set (`MinecraftRuntime.rebuildLoadedTerrain()`)
- World-transition work via `client.execute`, no flag drenado por world-render hook
- `BlockLightDefaults` y `BlockLightIntensityControls` cambiados juntos (rule-id sets validados en resource reload)

## Packman (Native Dependency Manager)

### Archivos
- `packman/remix-sdk.packman.xml`: SDK pins win64/arm64 (versión 26.3.0)
- `packman/textures.packman.xml`: Runtime textures 1.1.0
- `packman/packman-bootstrap.xml`: Bootstrap config (Python 3.12.13-nv1 Windows, self-bootstrap Linux/macOS)

### Comandos `tools\rtx.bat sdk`

```powershell
# Status staged source y local-copy freshness
tools\rtx.bat sdk status --arch win64

# Local override (reemplaza junction con snapshot copy)
tools\rtx.bat sdk local --arch win64 --path <path>

# Restore pinned runtime (clear local staging)
tools\rtx.bat sdk packman --arch all [--force]
```

### Runtime payloads en `remix-runtime/` (fuera de `build/`, git ignora)

```
remix-runtime/
├── win64/          # SDK junction (d3d9.dll, DLLs dependientes, usd/)
├── arm64/          # SDK junction ARM64
├── textures/       # Textures junction (1.1.0)
├── art-pack/       # Materials pack junction
└── world/          # Showcase world junction
```

**Tratar junctions como read-only**. Staging + packaging combinan SDK seleccionado + bridge construido separadamente; **nunca** escribir bridge en directorio Packman-managed.

## Tools (`tools/`)

### `rtx.bat` — Launcher principal

```powershell
tools\rtx.bat launch [--minecraft-version <ver>] [--loader <loader>]  # Build + install + run via Prism
tools\rtx.bat sdk status --arch win64                                 # SDK status
tools\rtx.bat sdk packman --arch all                                  # Restore pinned runtime
tools\rtx.bat sdk local --arch win64 --path <path>                    # Local SDK override
tools\rtx.bat check --tests                                           # Python test suite
tools\rtx.bat versions                                                # Report whole checkout
tools\rtx.bat target-status                                           # Evidence for selected target
tools\rtx.bat prism signin                                            # Sign in to Prism (Microsoft account)
```

### Python tooling (`tools/src/rtx_tools/`)

- `sdk.py`: Source management (status, local, packman, restage)
- `launch.py`: Prism detection, install, launch
- `benchmark.py`: Still shot sessions, fixed-60 clock
- `config.json` / `config.local.json`: Shared defaults / machine-local

### Benchmarking & Profiling

- **StillShotSession**: Pose fija, settle wait, capture
- **Fixed-60 clock**: 1 deterministic sample/rendered frame (benchmarks reusan)
- **Profiling**: MicroProfiler data para CPU/GPU bottlenecks, frame spikes, memory by subsystem
- Docs: `tools/docs/BENCHMARKING.md`, `tools/docs/PROFILING.md`

## Documentation (`docs/` — 11 archivos)

| Archivo | Propósito |
|---|---|
| `GETTING_STARTED.md` | Runtime staging, initialization failures, debug views, worktree setup |
| `MULTI_LOADER_ARCHITECTURE.md` | Ownership boundaries accessible overview |
| `TUNING.md` | Queue waiting, retirement gates, worker limits, JVM arguments ownership |
| `RENDERING_DIAGNOSTICS.md` | Lifecycle, recapture, material updates, entity precision, surface-capacity symptoms |
| `PLAYING.md` | Instalación paso a paso y troubleshooting jugador |
| `CAMERA_PATHS.md` | Canonical guide: recording, playback, clocks, file format, still shots |
| `BLOCK_LIGHTS.md` | JSON config, surface capacity warnings |
| `PROFILING.md` | Counter interpretation y measurement |
| `BENCHMARKING.md` | Benchmark methodology |
| `CONTRIBUTING.md` | Contribution guidelines, validation rules, cancelling vanilla render work |
| `IN_GAME_GUIDE.md` | Referencia comandos en juego |

## Configuration Files

### `project-state.json` (schema `multi-version/v1`)

Autoridad versionada para: Minecraft targets, Java targets, support tiers, loader catalogs, dependency pins, module paths. CI expande en un job por version/loader target.

### `packaging/rtx.conf` — Runtime config (mod-owned)

Configuración base del runtime DXVK-Remix. Archivos editados por usuario **nunca** sobrescritos durante extracción completa.

### `tools/config.json` / `tools/config.local.json`

Pins para demo world, art pack, graphics preset (shared). Machine-local choices en `.local.json` (ignorado).

## Requisitos del Sistema

| Requisito | Especificación |
|---|---|
| OS | Windows 10/11, x64 o ARM64 |
| Minecraft | Java Edition 26.3 (primary) o 1.21.1 (active) en cuenta Microsoft con propiedad |
| GPU | GeForce RTX 30-series o newer |
| Driver | NVIDIA 616.92 o newer |
| Memoria instalación | ~5 GB (temporal), ~3 GB activos |
| Memoria sistema | 16 GB recomendados |
| Internet | Requerido durante instalación |
| Java | JDK 21 (build), JRE 21 (runtime) |
| Build tools | Visual Studio 2022 C++, Windows SDK, Gradle wrapper |

## Build & Test Guidelines

- **Nunca** ejecutar Gradle mientras cliente del mismo checkout esté activo: staging falla por DLLs bloqueadas o reemplaza configuración viva
- `build`, `test`, `package` **nunca** fetchean pack ni world
- Cada release: 1 JAR por loader declarado + release content de `stageReleaseAssets` (Materials zip + Showcase World zip)
- `install.bat` ofrece loaders declarados por project state empaquetado
- Worktrees recomendados para desarrollo paralelo (evita conflictos DLLs bloqueadas)

## Referencias de Arquitectura Clave

- `docs/MULTI_LOADER_ARCHITECTURE.md`: Ownership boundaries
- `docs/RENDERING_DIAGNOSTICS.md`: Lifecycle, recapture, material updates, entity precision, surface-capacity
- `docs/TUNING.md`: Queue waiting, retirement gates, worker limits, JVM args ownership
- `tools/docs/BENCHMARKING.md` / `tools/docs/PROFILING.md`: Counter interpretation
- `CONTRIBUTING.md`: Code standards, review expectations, cancelling vanilla render work
- `AGENTS.md`: Context para AI agents (este archivo en root + subdirectory AGENTS.md)

---

**Última actualización**: 2026-12-22 — Basado en `project-state.json`, `build.gradle`, `rtxremix-java/`, `packaging/`, `docs/`, `packman/`, `tools/`, y memoria del proyecto.