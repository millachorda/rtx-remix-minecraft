# RTX Remix Minecraft — Runtime Payloads Summary

**Version:** 26.3 (primary)  
**Schema:** `multi-version/v1` (project-state.json)  
**Arches:** `win64`, `arm64`

---

## 1. Directory Architecture Under `remix-runtime/`

```
remix-runtime/
├── win64/                    # x64 native runtime (staged or Packman junction)
│   ├── d3d9.dll              # 294.7 MB — DXVK-Remix entry point
│   ├── NRC_Vulkan.dll
│   ├── NRD.dll
│   ├── NvLowLatencyVk.dll
│   ├── GFSDK_Aftermath_Lib.x64.dll
│   ├── libxess.dll
│   ├── nvngx_dlss.dll
│   ├── nvngx_dlssd.dll
│   ├── nvngx_dlssg.dll
│   ├── nvngx_dlssnr.dll
│   ├── cudart64_13.dll
│   ├── crashpad_handler.exe
│   ├── crashpad_wer.dll
│   ├── tbb12.dll
│   ├── tbbmalloc.dll
│   ├── usd_ar.dll
│   ├── usd_esf.dll
│   ├── usd_esfUsd.dll
│   ├── usd_glf.dll
│   ├── usd_hd.dll
│   ├── usd_hdGp.dll
│   ├── usd_hdSt.dll
│   ├── usd_hdx.dll
│   ├── usd_hgiGL.dll
│   ├── usd_hio.dll
│   ├── usd_plugins.dll
│   ├── usd_sdf.dll
│   ├── usd_sdr.dll
│   ├── usd_usd.dll
│   ├── usd_usdGeom.dll
│   ├── usd_usdGeomValidators.dll
│   ├── usd_usdHydra.dll
│   ├── usd_usdImaging.dll
│   ├── usd_usdImagingGL.dll
│   ├── usd_usdLux.dll
│   ├── usd_usdMedia.dll
│   ├── usd_usdPhysics.dll
│   ├── usd_usdPhysicsValidators.dll
│   ├── usd_usdProc.dll
│   ├── usd_usdProcImaging.dll
│   ├── usd_usdRender.dll
│   ├── usd_usdRi.dll
│   ├── usd_usdRiPxrImaging.dll
│   ├── usd_usdRiPxrUtil.dll
│   ├── usd_usdRiPxrUSDRenderer.dll
│   ├── usd_usdSdf.dll
│   ├── usd_usdSdfValidators.dll
│   ├── usd_usdShade.dll
│   ├── usd_usdShadeValidators.dll
│   ├── usd_usdSkel.dll
│   ├── usd_usdSkelImaging.dll
│   ├── usd_usdSkelValidators.dll
│   ├── usd_usdTv.dll
│   ├── usd_usdUI.dll
│   ├── usd_usdUtilsValidators.dll
│   ├── usd_usdVol.dll
│   ├── usd_usdVolImaging.dll
│   ├── usd_usdWork.dll
│   └── crashpad/
│       └── crashpad_handler.exe
├── arm64/                    # ARM64 runtime (Packman pin only; not locally staged)
├── art-pack/                 # → junction → packman cache: rtx_remix_minecraft_texture_resourcepack/0.61.0
├── textures/                 # → junction → packman cache: rtx_remix_minecraft_runtime_textures/1.1.0
│   ├── overcast_thunderstorm_bc6u.dds       (682.8 KB)
│   └── water_normals_flipbook.dds           (160.0 MB)
└── world/                    # → junction → packman cache: rtx_remix_minecraft_world_RTXDemo/v0.11.2
    ├── cameras/
    │   ├── benchmark.json
    │   ├── demo1.json ... demo7.json
    │   ├── flythrough.json
    │   ├── light.json
    │   └── water.json
    └── world/
```

**Key:** `art-pack`, `textures`, `world` are **read-only junctions** into the Packman shared cache (`C:\packman-repo\chk\...`). They are **never tracked by git**.

---

## 2. Junctions vs Local Snapshots Model

| Path | Type | Source | Writable? | Git-tracked? |
|------|------|--------|-----------|--------------|
| `remix-runtime/win64` | Directory or junction | `sdk local` → copy + `.local-sdk-source` sentinel **OR** `sdk packman` → Packman junction | Local copy: yes; Junction: no | No |
| `remix-runtime/arm64` | Junction (Packman only) | `packman/remix-sdk.packman.xml` pin | No | No |
| `remix-runtime/art-pack` | Junction | Packman: `rtx_remix_minecraft_texture_resourcepack@0.61.0` | No | No |
| `remix-runtime/textures` | Junction | Packman: `rtx_remix_minecraft_runtime_textures@1.1.0` | No | No |
| `remix-runtime/world` | Junction | Packman: `rtx_remix_minecraft_world_RTXDemo@v0.11.2` | No | No |

**Sentinel file:** `remix-runtime/{arch}/.local-sdk-source` (JSON) records:
```json
{
  "source": "local" | "packman",
  "path": "absolute path to dxvk-remix _output",
  "staged_at_utc": "ISO8601 timestamp",
  "staged_by": "username"
}
```

**Status states** (from `sdk_source_status()`):
- `packman-ready` — junction exists, points to pinned version
- `packman-missing` — no runtime present
- `local-current` — local copy matches recorded source
- `local-refresh-available` — local copy older than source
- `local-source-unknown` — directory exists but no sentinel
- `local-source-missing` — sentinel points to missing source

---

## 3. `setupRuntime` Payload Management

`setupRuntime` (Gradle task) orchestrates the **local development runtime** under `run/`:

```
setupRuntime
├── syncRuntimeSdkTask        → copies SDK + bridge into run/remix-sdk/
│   ├── fetchRuntimeSdkTasks  → pulls pinned SDK via Packman (win64 + arm64)
│   └── compileNativeTasks    → builds remixbridge.dll (x64 + arm64)
├── copyRuntimeConfigTask     → copies packaging/rtx.conf → run/rtx.conf
├── syncRuntimeTexturesTask   → pulls runtime textures from Packman → run/textures/
└── syncRuntimeRemixModsTask  → stages rtx-remix mods → run/rtx-remix/
```

**syncRuntimeSdkTask detail:**
- Copies `remix-runtime/{arch}/` → `run/remix-sdk/{arch}/`
- **Excludes** bridge DLLs/PDBs from SDK (`remixbridge.dll`, `remixbridge.pdb`)
- **Includes** bridge artifacts from `build/native/{arch}/` (freshly built)
- Result: `run/remix-sdk/{arch}/` = SDK runtime + local bridge

---

## 4. `project-state.json` Runtime-Relevant Structure

```json
{
  "schema": "multi-version/v1",
  "defaultMinecraftVersion": "26.3",
  "mod": {
    "id": "rtx-remix-renderer",
    "group": "com.nvidia.rtxremix",
    "version": "1.0.0"
  },
  "versions": {
    "26.3": {
      "primary": true,
      "minecraft": "1.21.1",
      "java": "21",
      "loaders": {
        "fabric": { ... },
        "forge": { ... },
        "neoforge": { ... }
      }
    },
    "1.21.1": { "active": true, ... }
  }
}
```

**Runtime coupling:** Each loader entry declares:
- `projectPath` → module directory (e.g., `versions/26.3/fabric`)
- `developmentArtifacts` → local JAR coordinates
- `builtInResourcePacks` → includes runtime textures
- `prismUid` → launcher profile ID
- `archiveBaseName` → JAR naming template

The **runtime payload JAR** is built per-loader via `runtimePayloadSpec` and consumed by the mod at launch through `NativeExtractor`.

---

## 5. Shipped Runtime vs Local Edits

| Aspect | Shipped (Distributable JAR) | Local Development (`run/`) |
|--------|----------------------------|----------------------------|
| **Source** | `runtimePayloadSpec` → fat JAR | `setupRuntime` → `run/` directory |
| **Architectures** | Both `win64` + `arm64` in one JAR | One arch at a time (`-Parch=`) |
| **SDK origin** | Packman-pinned (immutable) | Local override **or** Packman |
| **Bridge DLL** | Built at packaging time | Built fresh per `compileNativeTasks` |
| **rtx.conf** | `packaging/rtx.conf` (mod-owned) | Same file, copied to `run/` |
| **rtx-remix/** | `packaging/rtx-remix/` (author-owned) | Same, copied to `run/rtx-remix/` |
| **Textures** | `native/textures/{files}` | `run/textures/` from Packman |
| **File replacement** | Only when content = shipped hash | Preserves author-created files |
| **Verification** | `verifyRuntimePayloadArchive` | None (trusted local) |

**Ownership rules:**
- `remix-sdk/`, `rtx.conf` → **mod-owned** (replaced on update if shipped)
- `rtx-remix/` → **author-owned** (preserved unless shipped version differs)

---

## 6. NativeExtractor Operation

`NativeExtractor` (Java side, `renderer-core`) unpacks the bundled runtime on **first launch** or when:

1. Version or architecture changes
2. `remix-sdk/` directory missing
3. `d3d9.dll` missing
4. `.rtx-remix-version` marker deleted (forces full re-extraction)

**Extraction target:** Game directory `mods/rtx-remix-runtime/<arch>/`

**Marker file:** `.rtx-remix-version` stores payload SHA256 + arch to detect staleness.

---

## 7. Staging & Packaging Flow

```
┌─────────────────────────────────────────────────────────────────┐
│                    LOCAL DEVELOPMENT                            │
├─────────────────────────────────────────────────────────────────┤
│  rtx.bat sdk local --arch win64 --path ../dxvk-remix/_output    │
│       │                                                         │
│       ▼                                                         │
│  stage_local_sdk() → copies to remix-runtime/win64/             │
│  writes .local-sdk-source sentinel                              │
│       │                                                         │
│       ▼                                                         │
│  ./gradlew setupRuntime                                         │
│       │                                                         │
│       ├─ fetchRuntimeSdkTasks → Packman pull (if missing)       │
│       ├─ compileNativeTasks → remixbridge.dll (x64/arm64)       │
│       ├─ syncRuntimeSdkTask → run/remix-sdk/{arch}/             │
│       │     (SDK + local bridge, no SDK bridge)                 │
│       ├─ copyRuntimeConfigTask → run/rtx.conf                   │
│       ├─ syncRuntimeTexturesTask → run/textures/                │
│       └─ syncRuntimeRemixModsTask → run/rtx-remix/              │
└─────────────────────────────────────────────────────────────────┘
                              │
                              ▼
┌─────────────────────────────────────────────────────────────────┐
│                    DISTRIBUTABLE JAR (release)                  │
├─────────────────────────────────────────────────────────────────┤
│  runtimePayloadSpec (per arch)                                  │
│       │                                                         │
│       ├─ remix-runtime/{arch}/ → native/remix-sdk-{arch}/       │
│       │     (all DLLs, USD plugins, crashpad)                   │
│       ├─ build/native/{arch}/remixbridge.dll/.pdb → same        │
│       ├─ packaging/rtx.conf → native/rtx.conf                   │
│       ├─ packaging/rtx-remix/ → native/rtx-remix/               │
│       ├─ packaging/licenses/ → native/licenses/                 │
│       └─ runtimeTextureFiles → native/textures/                 │
│                                                                 │
│  verifyRuntimePayloadArchive validates:                         │
│   ✓ MANIFEST.MF                                                 │
│   ✓ native/rtx.conf                                             │
│   ✓ rtx-remix-shipped-payload.sha256                            │
│   ✓ native/remix-sdk-{arch}/d3d9.dll                            │
│   ✓ native/remix-sdk-{arch}/remixbridge.dll + .pdb              │
│   ✓ native/textures/{overcast_thunderstorm_bc6u.dds,           │
│                        water_normals_flipbook.dds}              │
│   ✓ native/rtx-remix/**                                         │
│   ✓ packaging/licenses/**                                       │
│   ✗ Rejects: fat JAR (same source across arches),               │
│       excluded SDK files (bridge), Python runtimes              │
└─────────────────────────────────────────────────────────────────┘
                              │
                              ▼
┌─────────────────────────────────────────────────────────────────┐
│                    RELEASE CONTENT PIPELINE                     │
├─────────────────────────────────────────────────────────────────┤
│  fetchReleaseContentTask                                        │
│       │ (reads tools/config.json pins)                          │
│       ▼                                                         │
│  materialsArchiveTask → RTX Remix Materials resource pack ZIP   │
│  worldArchiveTask     → Showcase World save ZIP                 │
│       │                                                         │
│       ▼                                                         │
│  stageReleaseArchiveTask → stages all into release/             │
│       │                                                         │
│       ▼                                                         │
│  releaseArchiveTask → final distributable                       │
└─────────────────────────────────────────────────────────────────┘
```

---

## 8. Packman Manifest (`packman/remix-sdk.packman.xml`)

```xml
<dependencies>
  <dependency name="remix-sdk-win64"
              linkPath="../remix-runtime/win64"
              package="rtx_remix_runtime"
              version="minecraft-rtx2-a00da12a-win64-release"/>
  <dependency name="remix-sdk-arm64"
              linkPath="../remix-runtime/arm64"
              package="rtx_remix_runtime"
              version="minecraft-rtx2-a00da12a-arm64-release"/>
</dependencies>
```

- `linkPath` relative to `packman/` → creates junction at `remix-runtime/{arch}`
- Pinned versions: `a00da12a` (commit hash from dxvk-remix)
- `fetch_sdk()` / `stage_packman_sdk()` in `sdk.py` drive this

---

## 9. Key Files Reference

| File | Purpose |
|------|---------|
| `tools/src/rtx_tools/sdk.py` | SDK staging, sentinel parsing, Packman fetch, source status |
| `packman/remix-sdk.packman.xml` | Pinned runtime SDK versions per arch |
| `build.gradle` | `fetchRuntimeSdkTasks`, `setupRuntime`, `syncRuntimeSdkTask`, release pipeline |
| `packaging/runtime-payload.gradle` | `runtimePayloadSpec`, `verifyRuntimePayloadArchive`, homogeneity checks |
| `project-state.json` | Version/loader catalog, default MC version, mod metadata |
| `tools/config.json` | World/art-pack pins, SDK auto-restage, render settings |
| `packaging/rtx.conf` | Runtime config (mod-owned, shipped) |
| `packaging/rtx-remix/` | Author-owned runtime mods |
| `packaging/licenses/` | License files for distribution |

---

## 10. Architectural Invariants

1. **Gradle never overwrites local override** — `fetchRuntimeSdkTasks` only runs if `remix-runtime/{arch}` missing
2. **Dual-arch JAR requires same source** — `checkRuntimeSourceHomogeneity()` enforces both arches from Packman or both local
3. **Bridge always local** — `syncRuntimeSdkTask` excludes SDK bridge, includes `build/native/{arch}/` bridge
4. **Junctions = read-only cache** — `art-pack`, `textures`, `world` always Packman junctions
5. **NativeExtractor is launch-time** — no build-time extraction; payload lives in JAR until first run
6. **SHA256 tracking** — `rtx-remix-shipped-payload.sha256` in JAR validates payload integrity at extract time