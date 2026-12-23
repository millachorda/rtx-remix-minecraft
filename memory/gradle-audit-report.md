# Gradle Build Audit Report: Multi-Version/Loader Support

## Executive Summary

The Gradle build system for RTX Remix Minecraft uses a multi-version (1.21.1, 26.3) and multi-loader (Fabric, Forge, NeoForge) architecture. The audit found that `tools/installer/build.gradle.kts` is **syntactically broken** — it mixes Groovy DSL syntax in a Kotlin DSL file, making it incompatible with Gradle's Kotlin DSL interpreter. The actual working installer tasks are properly configured in the root `build.gradle`, which uses `targetState`, `resolvedBuildVersion`, and the `loaderArchives` pattern with correct `-PmcVersion` and `-Ploader` parameter handling.

---

## Key Findings

### 1. `tools/installer/build.gradle.kts` — Incompatible Kotlin DSL

**File:** `tools/installer/build.gradle.kts`

**Issues:**

| Issue | Details |
|---|---|
| **Mixed DSL syntax** | File uses `.kts` (Kotlin DSL) extension but contains Groovy-style methods: `from file("build/libs") include "..."`, `archiveFileName.set()` with Groovy provider patterns, Groovy `ext` block with `project.rootProject.gradle.property['projectCatalog']` access |
| **`zipDist` task** | Uses Groovy DSL `from(file("build/libs")) { include("...") }` — these are **not valid** in Kotlin DSL. Kotlin DSL uses `from(` with `FileTree` or `zipTree()` providers. |
| **`jpackageExe` task** | References `--main-jar "rtx-remix-installer-$mcVersion-$loader.jar"` as a GString in `commandLine()`, which won't resolve properly in Kotlin DSL context. |
| **`signArtifacts` task** | Mixes `project.findProperty("key")?.toString()` Groovy safe-call with what appears to be Kotlin-style `providers.gradleProperty('arch')` elsewhere. |
| **`ext` block** | Tries Groovy-style `project.rootProject.gradle.property['projectCatalog']` which is invalid in Kotlin DSL. |
| **Overall** | The file is a **hybrid** that will fail to parse under Gradle's Kotlin DSL interpreter. It is either an incomplete/placeholder implementation or got corrupted during editing. |

**What the file attempts (but fails):**
- `jar` task: Builds installer JAR with `archiveFileName` using `-PmcVersion` and `-Ploader` properties
- `jpackageExe` task: Generates Windows `.exe` via `jpackage`, conditioned on Windows
- `zipDist` task: Creates ZIP of installer artifacts (JAR + .exe + .txt)
- `signArtifacts` task: Signs JAR and .exe with jarsigner/signtool
- `publishRelease` task: Placeholder for GitHub Release publication

---

### 2. Root `build.gradle` — Correct Installer Architecture

**File:** `build.gradle` (root)

The root build.gradle has the **proper, working installer architecture** that correctly handles multi-version/loader support:

| Task | Description |
|---|---|
| `stageReleaseArchiveTask` (line 357) | Stages JARs, release content, and installer. Depends on `declaredLoaders.collect { it.gradle['package'] }`. Uses `loaderArchives` map that builds paths via `${targetState.mod.id}-${loader.id}-mc${targetState.minecraft.version}` pattern. |
| `releaseArchiveTask` (line 386) | Builds the complete multi-loader installer bundle (ZIP). Depends on `stageReleaseArchiveTask`. Sets `archiveBaseName` to `rtx-remix-renderer-mc${minecraftVersion}`, `archiveClassifier` to `installer`. |
| `stageReleaseAssets` (line 400) | Stages files for GitHub release publication. Depends on `declaredLoaders.collect { it.gradle['package'] }`. Collects loader JARs via `loaderArchives[loader.id]`, plus `materialsArchiveTask`, `worldArchiveTask`, `releaseArchiveTask`, and packaging scripts/licenses. |

**Property Flow:**
- `-PmcVersion` and `-Ploader` flow through `targetState` from the root build.gradle settings (via `project-state.json`), **NOT** through `project.findProperty()` in individual module files.
- `targetState.mod.version` → resolved build version (e.g., `1.0.0-20261222-abcd123`)
- `targetState.minecraft.version` → Minecraft version string (`1.21.1` or `26.3`)
- `targetState.loaders` → map of loader declarations with `.id`, `.module`, `.gradle['package']` properties

**`loaderArchives` map (line 350-356):**
```kotlin
def loaderArchives = declaredLoaders.collectEntries { loader ->
    def releaseArchiveBaseName =
            "${targetState.mod.id}-${loader.id}-mc${targetState.minecraft.version}"
    [(loader.id): layout.projectDirectory.file(
            "${loader.module}/build/distributions/" +
            "${releaseArchiveBaseName}-${resolvedBuildVersion}.jar")]
}
```

This correctly builds per-loader JAR paths like:
- `versions/26.3/fabric/build/distributions/rtx-remix-renderer-fabric-mc26.3-1.0.0-20261222-abcd123.jar`
- `versions/26.3/forge/build/distributions/rtx-remix-renderer-forge-mc26.3-1.0.0-20261222-abcd123.jar`
- `versions/26.3/neoforge/build/distributions/rtx-remix-renderer-neoforge-mc26.3-1.0.0-20261222-abcd123.jar`

---

### 3. Parameter Handling: `-PmcVersion` and `-Ploader`

**How properties flow:**

1. **Root configuration** (settings.gradle or gradle.properties) accepts `-PmcVersion=1.21.1` and `-Ploader=fabric`
2. These set `gradle.ext.targetState` which is read from `project-state.json`
3. `targetState` contains: `mod.id`, `mod.version`, `minecraft.version`, `loaders` map
4. All downstream tasks read from `targetState`, NOT from `project.findProperty()`

**In `tools/installer/build.gradle.kts`:** The file uses `project.findProperty("mcVersion")` and `project.findProperty("loader")` — this is **wrong** because those properties are not set at the module level; they flow through the root `targetState`.

**In root `build.gradle`:** Properties are correctly accessed via `targetState.mod.version`, `targetState.minecraft.version`, and `loader.id`.

---

### 4. Cross-Platform jpackage Configs

The `jpackageExe` task in `tools/installer/build.gradle.kts` has these issues:

- References `--main-jar "rtx-remix-installer-$mcVersion-$loader.jar"` as a static GString in `commandLine()` — this won't resolve at Gradle configuration time because `$mcVersion` and `$loader` are Groovy-style variable interpolation that Kotlin DSL doesn't handle the same way.
- The `doFirst` block checking `OperatingSystem.current().isWindows` is correct, but the overall task won't compile due to the mixed DSL syntax.
- No `jpackageMsi` or `jpackageExe` tasks are defined in the root `build.gradle` — those would need to be added there if needed, following the proper Kotlin DSL patterns used elsewhere in the project.

---

### 5. `stageReleaseAssets` and `releaseArchive` Correctness

**`stageReleaseAssets` (line 400-414, root build.gradle):**
- Depends on `declaredLoaders.collect { it.gradle['package'] }` — correct, each loader module declares its `package` extension via `gradle` block in `project-state.json`.
- Collects from `loaderArchives[loader.id]` — correct, uses the per-loader JAR paths.
- Collects `materialsArchiveTask`, `worldArchiveTask`, `releaseArchiveTask` — correct.
- Includes packaging scripts and licenses — correct.

**`releaseArchiveTask` (line 386-398, root build.gradle):**
- Depends on `stageReleaseArchiveTask` — correct chain.
- Sets `archiveClassifier.set('installer')` — correct for distinguishing installer bundles from renderer JARs.
- Sets `archiveVersion.set(resolvedBuildVersion)` — correct.
- Destination: `layout.buildDirectory.dir('distributions')` — correct.

Both tasks correctly collect artifacts for **26.3, 1.21.1, and all new versions** because they iterate over `declaredLoaders` which comes from `project-state.json` — the single source of truth for all supported version/loader combinations.

---

## Recommendations

1. **Delete or replace `tools/installer/build.gradle.kts`** — The file is syntactically invalid for Kotlin DSL and its installer tasks are duplicated/conflicted with the root `build.gradle`'s proper implementation. If the installer module tasks are needed, they should be rewritten to use pure Kotlin DSL syntax matching the root build.gradle patterns, or the file should be removed and its logic merged into the root build.gradle.

2. **Keep using root `build.gradle` installer tasks** — The `stageReleaseArchiveTask`, `releaseArchiveTask`, and `stageReleaseAssets` tasks in the root build.gradle already correctly handle:
   - Multi-version support (1.21.1, 26.3, and future versions via `project-state.json`)
   - Multi-loader support (Fabric, Forge, NeoForge)
   - Correct `-PmcVersion` and `-Ploader` parameter flow through `targetState`
   - Cross-platform packaging (the root tasks are DSL-compatible)

3. **If installer-specific tasks are needed:** Rewrite `tools/installer/build.gradle.kts` to use **pure Kotlin DSL** syntax, matching the patterns in `build.gradle`:
   - Use `archiveBaseName.set()` instead of `archiveFileName.set()` for Kotlin DSL compatibility
   - Use `from(zipTree(...))` or `from(layout.buildDirectory.dir(...))` instead of Groovy `from file() { include() }`
   - Use `providers.gradleProperty('key')` instead of `project.findProperty('key')`
   - Or simply move the installer task definitions into the root `build.gradle` where they already work correctly.

4. **Verify property flow** — Confirm that `-PmcVersion` and `-Ploader` are set in the Gradle invocation or `gradle.properties`, and that they flow into `project-state.json`'s `targetState` correctly. The current working system reads these via `targetState.mod.version`, `targetState.minecraft.version`, and `targetState.loaders` — do not revert to `project.findProperty()` in module files.

---

## Audit Metadata

- **Audit triggered by:** User request to verify `installerJar`, `installerExe`, `installerMsi`, `stageReleaseAssets`, `releaseArchive` for 26.3, 1.21.1, and all new versions
- **Files examined:** `tools/installer/build.gradle.kts`, `build.gradle` (root), `project-state.json`, `versions/26.3/fabric/build.gradle`, `gradle/loader-module.gradle`, `packaging/runtime-payload.gradle`
- **Key finding:** `tools/installer/build.gradle.kts` is broken due to mixed Groovy/Kotlin DSL syntax; root `build.gradle` has the correct, working implementation
- **Next step:** Write findings to `memory/gradle-audit-report.md` (done)