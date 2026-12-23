# Resumen de Arquitectura y Estructura: RTX Remix para Minecraft (1.21.1)

Este documento resume la estructura del repositorio `rtx-remix-minecraft`, su integración con **Minecraft 1.21.1** y las diferencias clave entre los tres gestores de mods soportados (**Fabric**, **Forge** y **NeoForge**).

---

## 1. Estructura General del Proyecto

El repositorio está diseñado como un renderizador canónico multiplataforma y multi-loader con límites de propiedad estrictos:

- **`renderer-core/`**: Núcleo neutro e independiente de Minecraft y de los loaders. Posee la política de la escena RTX Remix, recursos, orden de fotogramas, colas y presupuestos. Permanece en el subconjunto de lenguaje de Java 8 para asegurar compatibilidad con múltiples versiones de Minecraft sin duplicar el núcleo.
- **`rtxremix-java/`**: Fachada Java agnóstica de Minecraft y puente JNI sobre la API C de RTX Remix (`d3d9.dll`). **Regla estricta**: nunca debe importar paquetes de Minecraft (`net.minecraft`) ni de loaders (`net.fabricmc`, `net.minecraftforge`, `net.neoforged`).
- **`versions/1.21.1/minecraft/`**: Capa compartida de integración con Minecraft 1.21.1. Posee el ciclo de vida, captura de fotogramas, menús, networking y la traducción de los estados del juego a entradas del renderizador.
- **Adaptadores por Loader (`versions/1.21.1/fabric/`, `versions/1.21.1/forge/`, `versions/1.21.1/neoforge/`)**: Módulos delgados que contienen únicamente la metadata de registro, adaptación de signaturas de Mixins y proveedores específicos del loader.
- **`project-state.json`**: Autoridad central versionada por esquema que declara los objetivos de Minecraft, versiones de Java, niveles de soporte, catálogos de loaders y dependencias.

---

## 2. Integración con Minecraft 1.21.1

La integración con Minecraft 1.21.1 se basa en los siguientes componentes y mecanismos clave:

- **Ciclo de Vida y Render Thread**: `MinecraftClientRuntime` administra el ciclo de vida del cliente, mientras que `MinecraftRuntime` expone el estado canónico. `RemixRenderer` adapta el hilo de renderizado en el coordinador canónico de fotogramas.
- **Captura de Terreno y Invariantes**: 
  - La recaptura de terreno requiere un snapshot de `builtSections` antes de `WorldRenderer.reload()`, seguido de una llamada a `recaptureTerrainForRemix`.
  - Las operaciones pesadas del renderizador utilizan buffers directos fuera del heap de la JVM (`SectionMeshData`, `DirectBufferPool`) para prevenir pases de recolección de basura (*GC pauses*).
- **Entidades, Partículas y Luces**:
  - Las entidades y entidades de bloque se capturan en el hilo de renderizado para evitar condiciones de carrera en los ángulos de las piezas compartidas por los modelos de Minecraft.
  - Las partículas se procesan en un búfer doble en un trabajador dedicado, retrasándose exactamente un fotograma respecto a la escena.
  - Las luces de bloques y entidades dinámicas interactúan con el sistema de iluminación global y reglas de paquetes de recursos con control de presupuesto por fotograma.
- **Texturas, Atlas y LabPBR**:
  - Los archivos de texturas LabPBR se leen de sus sidecars y se filtran de los atlas de texturas de Minecraft para evitar artefactos en los niveles de mipmap.

---

## 3. Diferencias entre Loaders

El proyecto utiliza una arquitectura multi-loader sin preprocesadores en el código fuente; Gradle selecciona un par versión/loader en tiempo de configuración (`-PmcVersion=1.21.1 -Ploader=<fabric|forge|neoforge>`).

### A. Fabric (`versions/1.21.1/fabric/`)
- **Plugin de Gradle**: `fabric-loom` (versión 1.9.2).
- **Descriptor de Mod**: `fabric.mod.json`.
- **Mixins**: Emplea el conjunto de Mixins estándar compartido más configuraciones específicas de Fabric (incluyendo `WindowMixin` para la inicialización de la ventana y contexto OpenGL bajo Fabric).
- **Dependencias**: Requiere explícitamente `fabric-loader` y `fabric-api`.

### B. Forge (`versions/1.21.1/forge/`)
- **Plugin de Gradle**: `net.minecraftforge.gradle` (v6.0.54) con MixinGradle (v0.7.38).
- **Descriptor de Mod**: `META-INF/mods.toml` y empaquetado `JarJar` (`jarJar.enable()`).
- **Mixins**: Excluye deliberadamente `WindowMixin` (ya que Forge gestiona su propio contexto OpenGL temprano). Configura múltiples archivos JSON de Mixin (`rtx-remix-renderer.mixins.json`, `vanilla-section`, `forge`, `forge-quick-play`).
- **Empaquetado**: Utiliza JarJar para incluir dependencias necesarias como `mixinextras-forge`.

### C. NeoForge (`versions/1.21.1/neoforge/`)
- **Plugin de Gradle**: `net.neoforged.moddev` (v2.0.148).
- **Descriptor de Mod**: `META-INF/neoforge.mods.toml` y Access Transformers (`accesstransformer.cfg`).
- **Mixins**: Usa mixins compartidos y `rtx-remix-renderer.neoforge.mixins.json`. Al igual que Forge, no aplica `WindowMixin`.
- **Compilación de Recursos**: Filtra los archivos de configuración de Mixin para eliminar referencias a `refmap` de desarrollo en entornos de producción, garantizando que los selectores de Mojmap permanezcan intactos.

---

## 4. Rationale y Decisiones Clave

- **Ausencia de Preprocesadores**: Se evita el uso de herramientas como Stonecutter porque los límites de los adaptadores y la selección en Gradle aíslan de forma limpia las diferencias de los loaders sin contaminar el código fuente con directivas condicionales.
- **Independencia del JNI**: El puente nativo (`rtxremix-java`) interactúa exclusivamente con la API C de Remix sin acoplarse a las clases del juego, permitiendo portabilidad y estabilidad ante actualizaciones de Minecraft.
