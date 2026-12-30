# Resumen del Proyecto RTX Remix Minecraft

## 1. Visión General del Proyecto

`rtx-remix-minecraft` integra la tecnología NVIDIA RTX Remix con Minecraft Java Edition, habilitando renderizado con trazado de rayos y gráficos avanzados. El proyecto soporta tres cargadores de mods: **Fabric**, **Forge** y **NeoForge**. La versión oficial y primaria en los tres cargadores es **26.3**; 1.21.1 queda excluida por directriz del usuario. Una sola checkout contiene todos los objetivos Minecraft compatibles. El núcleo Java y el puente JNI están bajo `rtxremix-java/`; el runtime nativo y la API C provienen de `dxvk-remix`. Los cambios a menudo abarcan las tres capas (renderizador, wrapper y mod).

**Arquitectura clave:**
- `renderer-core/`: dueño neutral de cargador y versión del comportamiento nativo de la escena, recursos y ordenamiento de frames capturados.
- `versions/<minecraft>/minecraft/`: política e integración de juego compartida por el objetivo Minecraft.
- Módulos por cargador (`versions/<version>/<loader>/`): solo registros, adaptadores de eventos y firmas Mixin — **no** crean pipelines de renderizado paralelos.
- `project-state.json`: autoridad versionada para objetivos Minecraft, objetivos Java, niveles de soporte, catálogos de cargadores, pines de dependencia y rutas de módulo.
- Gradle/Loom: `-PmcVersion` y `-Ploader` seleccionan un target en tiempo de configuración; no hay cambio de runtime ni preprocesadores de código.

**Versiones soportadas:**
- **26.3** (primary/official en todos los cargadores): `defaultLoader fabric`, `dataVersion 4500`, `javaTarget 21`, `hostGraphicsBackend opengl`. Cargadores: Fabric (0.16.5, Fabric API 0.116.10+26.3), Forge (52.1.20, mixinGradle 0.7.38), NeoForge (21.1.265).
- **1.21.1** (excluida por directriz del usuario): ya no es versión activa ni objetivo de build.

## 2. Arquitectura General (Diagrama de Capas)

```
renderer-core/                    ← Neutral, dueño de comportamiento nativo
      ↑
versions/26.3/minecraft/       ← Política e integración Minecraft compartida
      ↑
versions/26.3/fabric/         ← Adaptadores Fabric (registros, eventos, Mixin)
versions/26.3/forge/           ← Adaptadores Forge
versions/26.3/neoforge/        ← Adaptadores NeoForge
```

**Principios:**
- `renderer-core/` no sabe de Minecraft, Fabric, Forge ni NeoForge.
- Cada módulo de cargador traduce eventos de loader a contratos compartidos.
- No se crean pipelines de renderizado paralelos; todo gira a través de `renderer-core`.
- Gradle selecciona una versión/par de cargador en tiempo de configuración; Java permanece type-checked contra una sola API Minecraft.

**Capas de responsabilidad:**
1. **renderer-core**: compilación nativa, captura de frame, gestión de texturas y materiales, invariants de handles.
2. **versions/<mc>/minecraft**: política del objetivo, ciclos de vida del cliente, `MinecraftRuntime`, `RemixRenderer`.
3. **versions/<mc>/<loader>**: registros de mod, mezclas Mixin, adaptadores de eventos — *solo* traducción a contratos compartidos.
4. **project-state.json**: catálogo declarativo de targets, tiers, loaders, pines.
5. **Gradle/Loom**: selección de target, compilación nativa, staging de runtime.

## 3. Sistema de Build y Release

**Tareas Gradle principales:**
| Tarea | Descripción |
|-------|-------------|
| `setupRuntime` | Sincroniza SDK, configs, texturas y mods Remix a `run/` para desarrollo local |
| `build` | Compila cada cargador declarado (Fabric/Forge/NeoForge) |
| `test` | Ejecuta suites de tests de cada cargador |
| `package` | Construye y verifica artifacts de cada cargador |
| `releaseArchive` | Construye bundle instalador completo |
| `stageReleaseAssets` | Staging files publicados por una GitHub release |

**Flujo de build:**
1. `gradlew setupRuntime` — descarga y coloca runtime, config y texturas.
2. `gradlew build` — compila los JARs de cada cargador.
3. `gradlew package` — empaqueta natives, verifica payloads y genera distribuibles.
4. `gradlew releaseArchive` — construye el bundle completo: JARs por loader, zips de materials y showcase world, installer.

**Compilación nativa:**
- `build_native.bat [x64|arm64]` compila `remixbridge.dll` con MSVC a `build/native/{win64|arm64}/`.
- Requiere herramientas C++ de Visual Studio y `JAVA_HOME` puntero a JDK 21 de 64 bits.
- Mapea x64→VCVARS x64, arm64→x64_arm64.
- `gradlew.bat compileNativeWin64 compileNativeArm64` desde la raíz.

**JVM Args:**
- `RECOMMENDED_JVM_ARGS="-Xmx8G -Xms2G"` debe coincidir entre `loom.runs.client.vmArgs` en `build.gradle` y `RECOMMENDED_JVM_ARGS` en `packaging/installer.ps1`.
- Cuando `RECOMMENDED_JVM_ARGS` cambia, su valor saliente se anexa a `PREVIOUS_RECOMMENDED_JVM_ARGS`.

## 4. renderer-core - Núcleo del Renderizado

**Responsabilidades:**
- Dueño neutral de comportamiento nativo de la escena, recursos y ordenamiento de frames capturados.
- Gestiona el ciclo de vida del renderizado path-traced a través de `RemixRenderer`.
- Proporciona la infraestructura sobre la que los adaptadores de cargador construyen.

**Subsistemas clave:**
- **Input gate**: `RemixInputGate` dueña la sesión de captura Minecraft; teclado/mouse routed through it.
- **Terrain system**: Section meshes, executor de baja concurrencia que fusiona a activos de columna de chunks, colas acotadas.
- **Textures and atlases**: Materiales por-sprite más texturas a nivel de atlas PBR, emissive, luminance.
- **Particles**: Capturas de malla CPU en worker dedicado, doble bufferizado; render thread publica payload del frame anterior.
- **Entities**: Capturadas in-place, fuera del frustum vanilla, recolectadas closest-first under budget.
- **Lights**: Block lights creados/actualizados/destruidos en render thread under budget; estado en `HeldLightState`.
- **Camera paths**: shape-preserving cubic Hermite path sobre waypoint times nouniformes.
- **Procedural clouds**: funciones estadeless de cell coordinates y world time sincronizado.

**Invariants:**
- Todo handle Remix creado/updated/destroyed en render thread.
- Instancias retenidas submetidas donde creadas/mutadas, never once per frame.
- Part payload holds world-space vertices and live bucket.
- A coplanar decal stack es una mesh en paint order, no por depth.
- Un retained SectionMeshData o render-region reference se release exactly once.
- Nothing a ServerLightSnapshot has published es ever mutated.
- El collector's concurrent work es lo que estira frames a alta render distance.

## 5. versions/26.3 - Integración con Minecraft

**Contexto:** Versión oficial primaria con `defaultLoader fabric`, `dataVersion 4500`, rango `[26.3)`. 1.21.1 excluida por directriz del usuario.

**Módulo `versions/26.3/neoforge/`:**
- Registro del mod con ID y dependencias del loader.
- Adaptadores Mixin que traducen eventos de NeoForge a contratos compartidos.
- Firmas de Mixin definidas bajo este modulo — no contienen lógica de renderizado.

**Módulo `versions/26.3/fabric/`:**
- Igual estructura para Fabric, con su propio set de adaptadores Mixin.
- Fabric Loader 0.16.5, Fabric API 0.116.10+26.3.

**Módulo `versions/26.3/forge/`:**
- Igual estructura para Forge, con adaptadores Mixin propios.
- mixinGradle 0.7.38, net.minecraftforge.gradle 6.0.54, jarJar.

**Integración compartida (`versions/26.3/minecraft/`):**
- `MinecraftRuntime`: estado canónico expuesto a hooks.
- `MinecraftClientRuntime`: ciclo de vida del cliente.
- `RemixRenderer`: adapta el render thread al coordinador de frames canonical.
- Mecanismos de migración de resource packs (migrate_resource_packs.ps1).
- Configuración de launchers (Prism/MultiMC pattern matching).

**Loaders por versión (de project-state.json):**
- 26.3: `defaultLoader fabric`, los tres cargadores (Fabric/Forge/NeoForge).

## 6. rtxremix-java - Wrapper JNI

**Facada Java + puente JNI sobre la API C de RTX Remix.**

**Archivo fuente de verdad (orden):**
1. `rtxremix-java/src/com/nvidia/rtxremix/RemixAPI.java` — fachada, constante `VERSION 0.16.1` (`VERSION_MAJOR=0, VERSION_MINOR=16, VERSION_PATCH=1`).
2. `rtxremix-java/src/com/nvidia/rtxremix/RemixBridge.java` — puntos de entrada nativos estáticos: `waterNormalsTextureSize()`, `generateWaterNormals(...)`, `initialize(String dllPath)`, `processCommandLine()`, `present(...)`, creación/distrucción de material, textura, malla, cámara, luz, configuración, capas config.
3. `rtxremix-java/native/remixbridge.cpp` — carga `d3d9.dll` vía `GetProcAddress "remixapi_InitializeLibrary"`, llena `REMIXAPI_STRUCT_TYPE_INITIALIZE_LIBRARY_INFO` con `REMIXAPI_VERSION_MAKE`, forward all calls via `remixCall`.
4. `rtxremix-java/native/water_normals.{h,cpp}` — generación determinista de normales de agua 120-frame (12×10, 1024-pixel RG8_UNORM flipbook), `splitmix64` seeding, FFT ocean simulation, AVX2/NEON SIMD, independiente del runtime Remix.
5. `rtxremix-java/native/include/remix_c.h` — header C API copiado; `REMIXAPI_VERSION_{MAJOR,MINOR,PATCH}` y `REMIXAPI_STRUCT_TYPE_*`; debe coincidir exactamente con `StructType.java` y `dxvk-remix`.
6. `rtxremix-java/native/build_native.bat` — compila `remixbridge.dll` con MSVC a `build/native/{win64|arm64}/`.
7. `packman/remix-sdk.packman.xml` — published runtime pins.
8. `tools/src/rtx_tools/sdk.py` y `build.gradle` — SDK source management y fetching.

**Reglas JNI estrictas:**
- **Nunca** importa `net.minecraft`, `net.fabricmc`, `net.minecraftforge` ni `net.neoforged` — `RemixJavaBoundaryTest.shimSourcesDoNotImportHostApis` lo enforca.
- Métodos nativos toman `direct ByteBuffer` únicamente (nunca buffers heap).
- Handles son `long` crudos, no `JNA Pointer`.
- Excepciones `LoadLibraryW/FreeLibrary` bajo loader lock.
- `REMIXAPI_VERSION_{MAJOR,MINOR,PATCH}` deben coincidir en los cuatro lugares: header dxvk-remix, `StructType.java`, header copiado aquí, y `RemixAPI.java`.

**Target de puente:**
- Windows x64 y ARM64.
- `remix-sdk/` y `rtx.conf` stay mod-owned; `rtx-remix/` payload author-owned.
- Native compile tasks, `setupRuntime`, y `package` stay alineados con los packaged contents they verify.

**Estructura de constantes:**
- `StructType.java` constantes (NONE=0 a CONFIG_VARIABLE_RESOLVED_INFO=31) deben alinearse exactamente con `REMIXAPI_STRUCT_TYPE_*` en el header copiado y `dxvk-remix`.
- Cambios de versión deben mantener sincronizados: header dxvk-remix, `rtx_remix_specialization.inl`, header copiado, `StructType.java`.

## 7. Installer - Instalador

**`packaging/installer.ps1`** (≈5101 líneas): modos Install/Upgrade/Repair/Uninstall/Export, PowerShell 5.1.

**Modos:**
- **Install**: Descarga e instala el runtime RTX Remix, configura Fabric/Forge/NeoForge, genera configuración de launcher (MultiMC/Prism), crea ejecutable standalone.
- **Upgrade**: Actualiza runtime existente a versión nueva.
- **Repair**: Repara instalación dañada (reextrayendo payloads, restaurando configs por defecto).
- **Uninstall**: Desinstala el mod y limpia runtime.
- **Export**: Exporta configuración actual sin instalar.

**Configuración JVM (`RECOMMENDED_JVM_ARGS`, línea 283):**
```
-Xmx2G -XX:+UnlockExperimentalVMOptions -XX:+UseG1GC -XX:G1NewSizePercent=20 -XX:G1ReservePercent=20 -XX:MaxGCPauseMillis=50 -XX:G1HeapRegionSize=32M -XX:HeapDumpPath=MojangTricksIntelDriversForPerformance_javaw.exe_minecraft.exe.heapdump
```
- Debe coincidir con `loom.runs.client.vmArgs` en version build.gradle.
- Cuando cambia, su valor saliente se anexa a `PREVIOUS_RECOMMENDED_JVM_ARGS`.

**Extracción nativa (`NativeExtractor`):**
- Primer lanzamiento, cambio de versión/arquitectura, o cuando faltan `rtx-sdk/` o `d3d9.dll`.
- Marker `.rtx-remix-version` y `rtx-remix-shipped-payload.sha256` validan la integridad.
- `ShippedPayloadHistoryTest` falla si falta una línea de historial.
- Archivos existentes en `rtx-remix/` solo se reemplazan cuando su contenido es una versión que ya shipped — configs editados nunca se sobrescriben.

**Ubicaciones post-staging:**
- `remix-runtime/win64/` / `remix-runtime/arm64/` — binarios nativos (remixbridge.dll, pdb).
- `remix-runtime/textures/` — junction de texturas runtime (pin packman 637B).
- `remix-runtime/art-pack/` — recurso de materiales RTX Remix.
- `remix-runtime/world/` — save RTX Remix Showcase World.

**RuntimeHome:** redirige `rtx.conf`, `dxvk.conf`, `rtx-remix/` folder y caches/dumps al game directory vía env var del runtime, antes de que cargue.

## 8. Packman y Runtime Management

**Packman:** herramienta NVIDIA para gestión de tiempo de ejecución.

**Archivos de pin en `packman/`:**
- `remix-sdk.packman.xml` — Dependencias SDK para win64 y arm64 (pin 637B).
- `textures.packman.xml` — Texturas runtime (v1.1.0).
- `config.packman.xml` — Configuración de descarga remota (CloudFront + rtx-remix-external).

**Ubicaciones del payload runtime (después de staging):**
- `remix-runtime/win64/` / `remix-runtime/arm64/` — binarios nativos (remixbridge.dll, pdb).
- `remix-runtime/textures/` — junction de texturas runtime (pin packman 637B), **read-only**.
- `remix-runtime/art-pack/` — recurso de materiales RTX Remix.
- `remix-runtime/world/` — save RTX Remix Showcase World.

**Sincronización SDK:**
- `tools\rtx.bat sdk status --arch {win64|arm64}` — reporta staged source y local-copy freshness sin cambiarlo.
- `tools\rtx.bat sdk local --arch {win64|arm64} --path <path>` — reemplaza la junction seleccionada con un snapshot copy y escribe `.local-sdk-source`.
- `tools\rtx.bat sdk packman --arch {win64|arm64|all}` — limpia staging local y restaura runtime pined. No-op en pinned version a menos que `--force`.
- `tools\rtx.bat sdk restage` — refresca el snapshot grabado.

**Arquitectura:**
- win64 → x86_64, arm64 → aarch64.
- SDK payloads y bridge outputs stays ignored por Git (junctions under `remix-runtime/`).
- Runtime directories under `remix-runtime/` are left alone por Gradle `clean` — no pueden traversar Packman junctions al cache compartido.

**Configuración runtime:**
- `packaging/rtx.conf` — copiada a `run/rtx.conf` al lanzar.
- `tools/config.json` — pins de contenido release (resourcePack.version, world.version).
- Variables de entorno: `RuntimeHome` redirige rtx.conf/dxvk.conf/rtx-remix/caches/dumps al game directory.

## 9. Documentación y Flujos de Trabajo

**Flujos de trabajo principales:**

1. **Desarrollo local:**
   ```powershell
   .\gradlew.bat setupRuntime
   .\gradlew.bat build "-PmcVersion=1.21.1" "-Ploader=fabric"
   ```

2. **Testing:**
   ```powershell
   .\gradlew.bat test "-PmcVersion=1.21.1" "-Ploader=neoforge"
   .\tools\rtx.bat launch
   ```

3. **Release:**
   ```powershell
   .\gradlew.bat releaseArchive "-PmcVersion=1.21.1" -Parch=win64
   .\tools\rtx.bat versions
   .\tools\rtx.bat target-status
   ```

4. **SDK management (desde repo root):**
   ```powershell
   .\tools\rtx.bat sdk status --arch win64
   .\tools\rtx.bat sdk local --arch win64 --path <path>
   .\tools\rtx.bat sdk packman --arch all
   .\gradlew.bat compileNativeWin64 compileNativeArm64
   ```

**Herramientas auxiliares:**
- `tools\rtx.bat` — batch wrapper para todas las operaciones above.
- `tools\rtx.bat prism signin` — sign in con Microsoft account para Prism Launcher.
- `tools\rtx.bat versions` — reporta whole checkout.
- `tools\rtx.bat target-status` — reporta evidence para un target selected.

**Documentación clave (docs/):**
- `docs/MULTI_LOADER_ARCHITECTURE.md` — arquitectura de capas estable.
- `docs/GETTING_STARTED.md` — runtime staging, initialization failures, debug views, worktree setup.
- `docs/TUNING.md` — argumentos JVM, cola waiting, retirement gates, worker limits.
- `docs/RENDERING_DIAGNOSTICS.md` — lifecycle, recapture, material updates, entity precision.
- `docs/CAMERA_PATHS.md` — guía canonical de camera paths.
- `docs/BENCHMARKING.md` y `docs/PROFILING.md` — contraprepretación y medición.

**Python tooling:**
- `tools\rtx.bat check --tests` — suite de tests con defaults compartidos que pinan demo world y art pack sin seleccionar graphics preset; choices machine-local en `tools/config.local.json`.

## 10. Principales Archivos y Sus Responsabilidades

| Archivo/Ruta | Responsabilidad |
|--------------|-----------------|
| `project-state.json` | Autoridad versionada: targets MC, Java targets, support tiers (primary/active/maintenance/archived), catálogos de loaders, dependency pins, module paths. |
| `build.gradle` | Tareas Gradle: fetchRuntimeSdkWin64/Arm64, compileNativeWin64/Arm64, fetchRuntimeTextures, syncRuntimeSdk, syncRuntimeConfig, syncRuntimeTextures, syncRuntimeRemixMods, setupRuntime. |
| `packaging/installer.ps1` | Installer Install/Upgrade/Repair/Uninstall/Export, RECOMMENDED_JVM_ARGS, JVM args parity con loom. |
| `packaging/rtx.conf` | Configuración runtime copiada a `run/rtx.conf` al lanzar; ~182 líneas con opciones de renderizado RTX. |
| `tools/config.json` | Pins de contenido release: resourcePack.version "0.61.0", world.version "v0.11.2". |
| `packman/remix-sdk.packman.xml` | Pins de SDK runtime win64/arm64. |
| `packman/textures.packman.xml` | Pins de texturas runtime v1.1.0. |
| `rtxremix-java/src/RemixAPI.java` | Fachada Java V 0.16.1, métodos load/process/session, ByteBuffer native memory. |
| `rtxremix-java/src/RemixBridge.java` | Puentes JNI: waterNormalsTextureSize, initialize, present, creación/distrucción de recursos. |
| `rtxremix-java/native/remixbridge.cpp` | Carga d3d9.dll, remixapi_InitializeLibrary, forward calls via remixCall. |
| `rtxremix-java/native/include/remix_c.h` | Header C API copiado; must match StructType.java y dxvk-remix exactamente. |
| `versions/26.3/minecraft/` | Política e integración Minecraft shared: MinecraftRuntime, RemixRenderer, adaptadores comuni. |
| `versions/26.3/fabric/` / `forge/` / `neoforge/` | Adaptadores por loader: registros, eventos, firmas Mixin — traduce loader events a contratos shared. |
| `renderer-core/` | Núcleo neutral: comportamiento nativo, captura de frame, gestión de texturas/materials, invariants. |
| `packaging/migrate_resource_packs.ps1` | Elimina copias baseline legacy y migra order de resource packs. |
| `NativeExtractor` | Extracción del payload, marker `.rtx-remix-version`, validación sha256, `ShippedPayloadHistoryTest`. |
| `ShippedPayloadHistoryTest` | Falla si falta línea de historial de payloads shipped; never remueve líneas. |
| `docs/MULTI_LOADER_ARCHITECTURE.md` | Documenta boundary de ownership estable. |
| `docs/GETTING_STARTED.md` | Guía local: runtime staging, init failures, debug views, worktree setup. |
| `docs/TUNING.md` | Argumentos JVM nombrados, cola waiting, retirement gates, worker limits. |
| `AGENTS.md` | Source Of Truth en orden: renderer-core → shared integration → loader adapters → project-state.json → architecture → README.md. |