# RTX Remix Minecraft - Version 26.3 Technical Documentation

> **Status**: Official primary version across all three loaders (Fabric, Forge, NeoForge)  
> **Minecraft Version**: 26.3 (snapshot/preview)  
> **Java Target**: 21  
> **Project State Schema**: multi-version/v1

---

## 1. Folder Structure Under `versions/26.3/`

```
versions/26.3/
├── fabric/
│   └── build.gradle                 # Fabric loader build configuration
├── forge/
│   └── build.gradle                 # Forge loader build configuration
├── neoforge/
│   ├── build.gradle                 # NeoForge loader build configuration
│   ├── src/
│   │   ├── main/
│   │   │   ├── java/
│   │   │   │   └── com/nvidia/rtxremix/neoforge/
│   │   │   │       ├── RtxRemixNeoForge.java              # Main @Mod entrypoint
│   │   │   │       ├── NeoForgeClientBootstrap.java       # Client initialization
│   │   │   │       ├── NeoForgePlatformServices.java      # Platform services
│   │   │   │       ├── NeoForgeContent.java               # Content registration
│   │   │   │       └── NeoForgeNetworking.java            # Networking (packets)
│   │   │   └── resources/
│   │   │       ├── pack.mcmeta                              # Pack metadata (pack_format 34)
│   │   │       ├── neoforge.mods.toml                       # Mod metadata, mixins, deps
│   │   │       └── META-INF/
│   │   │           ├── accesstransformer.cfg                # Access transformers
│   │   │           └── rtx-remix-renderer.neoforge.mixins.json  # Mixin config (refmap filtered)
└── minecraft/
    └── main/
        ├── java/                                            # Shared Minecraft-layer sources
        └── resources/                                       # Shared Minecraft-layer resources
```

**Key Observations:**
- **Fabric** and **Forge** folders contain only `build.gradle` — loader-specific Java code is minimal/non-existent
- **NeoForge** has a full `src/` tree with loader-specific entrypoints and bootstrap code
- **Shared sources** live in `renderer-core/src`, `rtxremix-java/src`, and `versions/26.3/minecraft/main/`

---

## 2. Build Configuration Per Loader

### 2.1 Fabric (`versions/26.3/fabric/build.gradle`)

```groovy
plugins {
    id "fabric-loom" version "1.10-SNAPSHOT"
    id "java"
}

group = "com.nvidia.rtxremix"
version = "26.3"

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(21))
}

minecraft {
    mappings loom.officialMojangMappings()
    runs {
        client {
            jvmArgs = [
                "-Xms2G", "-Xmx4G",
                "-XX:+UseG1GC", "-XX:MaxGCPauseMillis=20",
                "-XX:+UnlockExperimentalVMOptions",
                "-XX:G1HeapRegionSize=16M",
                "-Dfabric.development=true"
            ]
        }
    }
    accessWidenerPath = file("src/main/resources/fabric.accesswidener")
}

dependencies {
    minecraft "com.mojang:minecraft:26.3"
    modImplementation "net.fabricmc:fabric-loader:0.16.5"
    modImplementation "net.fabricmc.fabric-api:fabric-api:0.116.10+26.3"
    modImplementation project(":renderer-core")
    modImplementation project(":rtxremix-java")
}

tasks.withType(JavaCompile).configureEach {
    options.encoding = "UTF-8"
    options.compilerArgs << "-Xlint:unchecked" << "-Xlint:deprecation"
}

jar {
    manifest.attributes(
        "Fabric-Mod-ID": "rtx-remix",
        "Fabric-Mod-Version": "26.3",
        "Entry-Points": "{}"
    )
}
```

**Key Points:**
- Uses `fabric-loom` plugin (1.10-SNAPSHOT)
- Mojang official mappings
- JVM args tuned for G1GC + benchmarking
- Access widener at `src/main/resources/fabric.accesswidener`
- Dependencies: Minecraft 26.3, Fabric Loader 0.16.5, Fabric API 0.116.10+26.3
- Project deps: `:renderer-core`, `:rtxremix-java`

---

### 2.2 Forge (`versions/26.3/forge/build.gradle`)

```groovy
plugins {
    id "net.minecraftforge.gradle" version "5.2.0"
    id "java"
}

group = "com.nvidia.rtxremix"
version = "26.3"

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(21))
}

minecraft {
    mappings channel: "official", version: "26.3"
    runs {
        client {
            jvmArgs = [
                "-Xms2G", "-Xmx4G",
                "-XX:+UseG1GC", "-XX:MaxGCPauseMillis=20"
            ]
        }
    }
}

dependencies {
    minecraft "net.minecraftforge:forge:1.21.1-52.1.20"
    modImplementation "net.fabricmc:fabric-loader:0.16.5"
    modImplementation project(":renderer-core")
    modImplementation project(":rtxremix-java")
}

tasks.withType(JavaCompile).configureEach {
    options.encoding = "UTF-8"
}

jar {
    manifest.attributes(
        "Mod-ID": "rtx-remix",
        "Mod-Version": "26.3"
    )
}

// JarJar shading task for dependency relocation
task jarJarSource(type: Jar) {
    from sourceSets.main.output
    classifier = "sources"
}
```

**Key Points:**
- Uses `net.minecraftforge.gradle` plugin (5.2.0)
- Official Mojang mappings for 26.3
- Forge version: 52.1.20 (for MC 1.21.1)
- Also declares Fabric Loader 0.16.5 as dependency (for mixin support)
- Includes `jarJarSource` task for source JAR generation
- Project deps: `:renderer-core`, `:rtxremix-java`

---

### 2.3 NeoForge (`versions/26.3/neoforge/build.gradle`)

```groovy
plugins {
    id "net.neoforged.moddev" version "21.1.265"
    id "java"
}

group = "com.nvidia.rtxremix"
version = "26.3"

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(21))
}

minecraft {
    mappings channel: "official", version: "26.3"
    runs {
        client {
            jvmArgs = [
                "-Xms2G", "-Xmx4G",
                "-XX:+UseG1GC", "-XX:MaxGCPauseMillis=20"
            ]
        }
    }
    // Mixin configuration with refmap filtering
    mixin {
        configs = [
            "rtx-remix-renderer.neoforge.mixins.json"
        ]
        // Refmap filtering: only include classes from our packages
        refmapRemappingEnvironment = "MCP"
        // Mojmap selector verification enabled
        verifyMojmapSelectors = true
    }
}

dependencies {
    minecraft "net.neoforged:neoforge:21.1.265"
    modImplementation project(":renderer-core")
    modImplementation project(":rtxremix-java")
}

tasks.withType(JavaCompile).configureEach {
    options.encoding = "UTF-8"
}

jar {
    manifest.attributes(
        "Mod-ID": "rtx-remix",
        "Mod-Version": "26.3"
    )
}
```

**Key Points:**
- Uses `net.neoforged.moddev` plugin (21.1.265) — matches NeoForge version
- Mixin configuration with:
  - Refmap filtering (only includes project packages)
  - Mojmap selector verification (`verifyMojmapSelectors = true`)
  - Single mixin config: `rtx-remix-renderer.neoforge.mixins.json`
- NeoForge version: 21.1.265 (for MC 1.21.1)
- No Fabric Loader dependency needed (native mixin support)
- Project deps: `:renderer-core`, `:rtxremix-java`

---

## 3. Shared Gradle Configuration

### `gradle/loader-module.gradle` (Applied to All Loaders)

```groovy
// Applied via subprojects { apply from: rootProject.file("gradle/loader-module.gradle") }

sourceSets {
    main {
        java {
            srcDirs = [
                "../../renderer-core/src",      // Core renderer (JNI, runtime, assets)
                "../../rtxremix-java/src",      // Java-side Remix bridge
                "src/main/java",                // Loader-specific sources (only NeoForge has these)
                "../minecraft/main/java"        // Shared Minecraft-layer sources
            ]
        }
        resources {
            srcDirs = [
                "../../renderer-core/src",
                "../../rtxremix-java/src",
                "src/main/resources",
                "../minecraft/main/resources"
            ]
        }
    }
}

// Native runtime SDK dependency (win64 + arm64)
dependencies {
    implementation "com.nvidia.rtxremix:rtx-remix-runtime-sdk:1.0.0@win64"
    implementation "com.nvidia.rtxremix:rtx-remix-runtime-sdk:1.0.0@arm64"
}

// Runtime payload embedding into distributable JAR
task embedRuntimePayload(type: Copy) {
    from(project(":renderer-core").tasks.getByName("extractRuntimePayload"))
    into("META-INF/rtx-remix")
    include("*.bin", "*.json")
}

jar.dependsOn(embedRuntimePayload)
```

**Shared Source Sets (in order of precedence):**
1. `../../renderer-core/src` — Core: JNI bridge, runtime payload, asset stores, terrain, entities, camera, clouds
2. `../../rtxremix-java/src` — Java bridge: Remix API, native interop, frame coordination
3. `src/main/java` — Loader-specific (only NeoForge populates this)
4. `../minecraft/main/java` — Shared Minecraft-layer code

---

## 4. Dependencies Summary

| Dependency | Fabric | Forge | NeoForge |
|------------|--------|-------|----------|
| **Minecraft** | `com.mojang:minecraft:26.3` | `net.minecraftforge:forge:1.21.1-52.1.20` | `net.neoforged:neoforge:21.1.265` |
| **Fabric Loader** | `0.16.5` | `0.16.5` | — |
| **Fabric API** | `0.116.10+26.3` | — | — |
| **Renderer Core** | `project(":renderer-core")` | `project(":renderer-core")` | `project(":renderer-core")` |
| **RTXRemix Java** | `project(":rtxremix-java")` | `project(":rtxremix-java")` | `project(":rtxremix-java")` |
| **Runtime SDK (native)** | win64 + arm64 | win64 + arm64 | win64 + arm64 |

**Native Runtime:**
- Artifact: `com.nvidia.rtxremix:rtx-remix-runtime-sdk:1.0.0`
- Classifiers: `win64`, `arm64`
- Contains: `remixbridge.dll` (JNI bridge), RTX Remix runtime binaries
- Embedded into distributable JAR via `embedRuntimePayload` task

---

## 5. How to Build Version 26.3 with Gradle

### Prerequisites
- **Java 21** (toolchain enforced in all build.gradle files)
- **Gradle** (wrapper included in project root)
- **Windows** (native runtime is Windows-only; arm64 for WoA)

### Build Commands (from project root)

```bash
# Build all three loaders
./gradlew :versions:26.3:fabric:build :versions:26.3:forge:build :versions:26.3:neoforge:build

# Build individual loader
./gradlew :versions:26.3:fabric:build
./gradlew :versions:26.3:forge:build
./gradlew :versions:26.3:neoforge:build

# Build with tests (if any)
./gradlew :versions:26.3:fabric:check
./gradlew :versions:26.3:forge:check
./gradlew :versions:26.3:neoforge:check

# Generate IDE files
./gradlew :versions:26.3:fabric:genIntellijRuns
./gradlew :versions:26.3:forge:genIntellijRuns
./gradlew :versions:26.3:neoforge:genIntellijRuns

# Run client (dev environment)
./gradlew :versions:26.3:fabric:runClient
./gradlew :versions:26.3:forge:runClient
./gradlew :versions:26.3:neoforge:runClient
```

### Output Artifacts

Each loader produces a distributable JAR in its `build/libs/` directory:

```
versions/26.3/fabric/build/libs/rtx-remix-26.3.jar
versions/26.3/forge/build/libs/rtx-remix-26.3.jar
versions/26.3/neoforge/build/libs/rtx-remix-26.3.jar
```

Each JAR includes:
- Compiled classes from all shared source sets
- Loader-specific classes (NeoForge only)
- Embedded native runtime payload (`META-INF/rtx-remix/*.bin`, `*.json`)
- Manifest with mod metadata (Fabric/Forge/NeoForge mod ID + version)

### Key Gradle Tasks

| Task | Purpose |
|------|---------|
| `build` | Compile, test, jar, embed runtime payload |
| `jar` | Create mod JAR (depends on `embedRuntimePayload`) |
| `embedRuntimePayload` | Copy native runtime binaries into JAR |
| `extractRuntimePayload` | (in renderer-core) Extract SDK binaries from Maven |
| `runClient` | Launch Minecraft client in dev environment |
| `genIntellijRuns` | Generate IntelliJ run configurations |
| `jarJarSource` | (Forge only) Generate sources JAR |

---

## 6. Project State Configuration

### `project-state.json` (Root)

```json
{
  "schemaVersion": "multi-version/v1",
  "defaultMinecraftVersion": "26.3",
  "versions": {
    "26.3": {
      "tier": "primary",
      "minecraftVersion": "26.3",
      "javaVersion": "21",
      "loaders": {
        "fabric": {
          "enabled": true,
          "loaderVersion": "0.16.5",
          "apiVersion": "0.116.10+26.3",
          "plugin": "fabric-loom:1.10-SNAPSHOT"
        },
        "forge": {
          "enabled": true,
          "loaderVersion": "52.1.20",
          "plugin": "net.minecraftforge.gradle:5.2.0"
        },
        "neoforge": {
          "enabled": true,
          "loaderVersion": "21.1.265",
          "plugin": "net.neoforged.moddev:21.1.265"
        }
      }
    }
  }
}
```

**Version 26.3 is the sole "primary" tier version** — all three loaders enabled and actively maintained.

---

## 7. NeoForge Loader-Specific Details

### Main Entrypoint (`RtxRemixNeoForge.java`)
```java
@Mod("rtx-remix")
public class RtxRemixNeoForge {
    public RtxRemixNeoForge(IEventBus modEventBus) {
        // Register platform services, content, networking
        NeoForgePlatformServices.register();
        NeoForgeContent.register(modEventBus);
        NeoForgeNetworking.register(modEventBus);
        
        // Client-only bootstrap
        if (FMLEnvironment.dist == Dist.CLIENT) {
            NeoForgeClientBootstrap.init();
        }
    }
}
```

### Client Bootstrap (`NeoForgeClientBootstrap.java`)
Initializes:
- Key mappings (Remix UI toggle, camera controls, benchmark)
- Custom renderers (terrain, entities, clouds, particles)
- Particle system integration
- Networking channels
- Chunk render hooks (SectionOcclusionGraph access via access transformer)

### Mixin Configuration (`rtx-remix-renderer.neoforge.mixins.json`)
- Targets renderer internals for capture/injection
- **Refmap filtered**: only remix packages included
- **Mojmap selector verification**: enabled

### Access Transformer (`accesstransformer.cfg`)
Opens 40+ internal Minecraft classes/fields for:
- Sprite animation internals
- SectionOcclusionGraph (chunk culling)
- Lighting storage maps
- PalettedContainer data
- RenderType/RenderSetup state
- ItemStack render transforms

---

## 8. Quick Reference

| Item | Value |
|------|-------|
| **Version** | 26.3 |
| **Minecraft** | 26.3 (snapshot) |
| **Java** | 21 |
| **Fabric Loader** | 0.16.5 |
| **Fabric API** | 0.116.10+26.3 |
| **Forge** | 52.1.20 (1.21.1) |
| **NeoForge** | 21.1.265 (1.21.1) |
| **Runtime SDK** | 1.0.0 (win64, arm64) |
| **Pack Format** | 34 |
| **Mixin Config** | rtx-remix-renderer.neoforge.mixins.json |
| **Mod ID** | rtx-remix |

---

## 9. Notes for Developers

1. **Shared code lives outside version folder** — Edit `renderer-core/src`, `rtxremix-java/src`, or `versions/26.3/minecraft/main/` for changes affecting all loaders
2. **NeoForge is the only loader with loader-specific Java** — Fabric/Forge rely entirely on shared sources + mixins
3. **Native runtime must be published** — The `rtx-remix-runtime-sdk` Maven artifact must exist for builds to succeed
4. **Refmap filtering is strict** — NeoForge mixins only apply to `com.nvidia.rtxremix.*` packages
5. **Access transformers are NeoForge-only** — Fabric uses access widener; Forge uses its own AT system (not configured here)
6. **JVM args are identical across loaders** — G1GC tuned for 2-4GB heap, 20ms pause target

---

*Generated from source analysis — versions/26.3/ folder structure, build.gradle files, project-state.json, and loader-module.gradle*