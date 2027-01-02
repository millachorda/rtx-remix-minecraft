# RTX Remix para Minecraft

*[Read it in English](README.md)*

Trazado de rayos en tiempo real para Minecraft Java, con Fabric, Forge y NeoForge. El código cubre 34 versiones, de la 1.18 a la 26.4.1. El instalador las ofrece todas. Las que todavía no se han abierto en el juego llevan "sin probar" y pueden fallar. Funciona con NVIDIA RTX Remix.

![Un castillo junto a un lago al amanecer](docs/images/castle-sunrise.jpg)

Es una adaptación hecha por la comunidad del proyecto [rtx-remix-minecraft](https://github.com/NVIDIAGameWorks/rtx-remix-minecraft) de NVIDIA. No la hacen ni la respaldan NVIDIA, Mojang ni Microsoft. Es gratis y siempre lo será.

**[Entra en el Discord](https://discord.gg/UpkzcJmt47)**: ayuda, novedades y capturas. Hay un canal en español.

[![Mira el vídeo: castillo y catedral sin y con RTX](docs/images/video.jpg)](https://youtu.be/3Bex2LxBZ04)

El vídeo está grabado con una versión anticipada: parte de lo que enseña aún está de camino a la versión gratuita.

[![Apóyanos en Patreon](docs/images/sponsor-us.png)](https://www.patreon.com/millachorda)

<table>
<tr><th>Minecraft</th><th>Con RTX Remix</th></tr>
<tr><td width="50%"><img src="docs/images/castle-day-vanilla.jpg" alt="El castillo sin RTX" width="100%"></td><td width="50%"><img src="docs/images/castle-day-rtx.jpg" alt="El castillo con RTX" width="100%"></td></tr>
<tr><td width="50%"><img src="docs/images/village-night-vanilla.jpg" alt="Una aldea del desierto de noche sin RTX" width="100%"></td><td width="50%"><img src="docs/images/village-night-rtx.jpg" alt="La aldea con RTX, iluminada solo por sus antorchas" width="100%"></td></tr>
</table>

<table>
<tr><td width="50%"><img src="docs/images/castle-sunset.jpg" alt="El castillo al atardecer" width="100%"></td><td width="50%"><img src="docs/images/cherry-trees.jpg" alt="Cerezos junto al castillo" width="100%"></td></tr>
<tr><td width="50%"><img src="docs/images/cathedral.jpg" alt="El sol a través de las vidrieras de una catedral" width="100%"></td><td width="50%"><img src="docs/images/castle-gate-night.jpg" alt="La puerta del castillo a la luz de los faroles" width="100%"></td></tr>
<tr><td width="50%"><img src="docs/images/castle-lake-night.jpg" alt="El castillo de noche, reflejado en el lago" width="100%"></td><td width="50%"><img src="docs/images/lake-sunset.jpg" alt="Atardecer en el lago" width="100%"></td></tr>
</table>

Todas las capturas son del juego, en una RTX 5070.

## Instalar

1. Abre una vez el launcher oficial de Minecraft y ciérralo.
2. Descarga `RTX-Remix-Installer.jar` de la [última versión](https://github.com/millachorda/rtx-remix-minecraft/releases/latest) y ábrelo. Necesita Java 8 o más nuevo. Si no pasa nada con doble clic, usa `java -jar RTX-Remix-Installer.jar`.
3. Cierra Minecraft y su launcher, marca una versión y pulsa **Instalar**.
4. Abre el launcher y elige el perfil nuevo **RTX Remix**.

El mod va a tu carpeta `mods` de siempre, junto a los demás, y juegas en tus mundos de siempre. Esa carpeta sirve para una versión a la vez; para tener varias, activa **Una carpeta aparte para cada versión** en Opciones avanzadas. Si tienes mods que sustituyen los gráficos, como Sodium o Iris, el instalador los aparta, y **Deshacer** los devuelve. En un launcher que no sea el oficial, elige la versión llamada `RTX-Remix-...`. Para ponerlo tú a mano, pulsa **Descargar el .jar**: guarda el mod completo de esa versión en Descargas y te dice qué más necesita. Desde la misma ventana se actualiza y se desinstala, y al desinstalar se conservan tus mundos, capturas y ajustes. El instalador descarga lo que elijas: unos 480 MB la primera vez y unos 2 MB por cada versión más.

## Rendimiento

Fotogramas por segundo **sin generación de fotogramas**, que suma más en las RTX 40 y 50. Cada columna es uno de los perfiles de rendimiento del mod (F9).

**2560x1440**

| Gráfica | Bajo | Medio | Alto | Ultra |
|---|---|---|---|---|
| RTX 5090 | 200+ | 200+ | 135-185 | 105-170 |
| RTX 5080 | 200+ | 145-185 | 100-135 | 75-125 |
| RTX 5070 Ti | 165+ | 115-155 | 80-110 | 65-100 |
| **RTX 5070** (medida) | **156-167** | **112-115** | **77-83** | **60-76** |
| RTX 5060 Ti | 100-135 | 70-95 | 50-65 | 40-60 |
| RTX 5060 | 85-115 | 60-80 | 40-55 | 35-55 |
| RTX 4090 | 200+ | 175+ | 120-165 | 95-150 |
| RTX 4080 / Super | 175+ | 125-165 | 85-120 | 70-110 |
| RTX 4070 Ti / Super | 145-195 | 100-135 | 70-95 | 55-90 |
| RTX 4070 Super | 125-170 | 90-120 | 65-85 | 50-80 |
| RTX 4070 | 110-150 | 80-105 | 55-75 | 40-70 |
| RTX 4060 Ti | 90-120 | 65-85 | 45-60 | 35-55 |
| RTX 4060 | 65-90 | 45-60 | 30-45 | 25-40 |
| RTX 3090 / 3090 Ti | 85-140 | 60-95 | 45-70 | 35-65 |
| RTX 3080 / 3080 Ti | 75-120 | 55-85 | 40-60 | 29-55 |
| RTX 3070 / 3070 Ti | 55-85 | 40-60 | 27-45 | 21-40 |
| RTX 3060 Ti | 45-75 | 35-50 | 23-35 | 18-35 |
| RTX 3060 | 35-55 | 25-40 | 17-28 | 13-25 |

<details>
<summary><b>1920x1080</b></summary>

| Gráfica | Bajo | Medio | Alto | Ultra |
|---|---|---|---|---|
| RTX 5090 | 200+ | 200+ | 155+ | 125+ |
| RTX 5080 | 200+ | 180+ | 115-165 | 90-150 |
| RTX 5070 Ti | 170+ | 145+ | 95-135 | 75-125 |
| **RTX 5070** (medida) | **161-184** | **140-150** | **89-101** | **71-93** |
| RTX 5060 Ti | 100-150 | 90-120 | 55-80 | 45-75 |
| RTX 5060 | 90-125 | 75-105 | 50-70 | 40-65 |
| RTX 4090 | 200+ | 200+ | 140+ | 110-185 |
| RTX 4080 / Super | 180+ | 160+ | 100-145 | 80-135 |
| RTX 4070 Ti / Super | 145+ | 130-175 | 80-115 | 65-110 |
| RTX 4070 Super | 130-190 | 115-155 | 70-105 | 55-95 |
| RTX 4070 | 115-165 | 100-135 | 65-90 | 50-85 |
| RTX 4060 Ti | 90-135 | 80-110 | 50-75 | 40-70 |
| RTX 4060 | 65-95 | 60-80 | 35-55 | 29-50 |
| RTX 3090 / 3090 Ti | 90-150 | 75-125 | 50-85 | 40-75 |
| RTX 3080 / 3080 Ti | 80-135 | 70-110 | 45-75 | 35-70 |
| RTX 3070 / 3070 Ti | 55-95 | 50-80 | 30-50 | 24-50 |
| RTX 3060 Ti | 50-80 | 40-65 | 26-45 | 21-40 |
| RTX 3060 | 35-60 | 30-50 | 20-35 | 16-30 |

</details>

- **Solo se ha medido la RTX 5070**: Minecraft 26.4.1 con Fabric, Ryzen 7 9800X3D, en una aldea del desierto de día, la misma aldea de noche y un castillo junto a un lago, dos veces cada sitio.
- **Las demás son estimaciones**, calculadas a partir de esa medida y de cómo se comparan las gráficas en los análisis publicados. La tuya puede ir más rápida o más lenta, y un procesador más lento baja los números más altos.
- Los perfiles usan DLSS Ultra rendimiento, Rendimiento, Equilibrado y Calidad, de Bajo a Ultra. Cada uno dibuja también el mundo más lejos que el anterior.
- Las Radeon y las Intel Arc se añadirán cuando se hayan medido.

## Qué necesitas

- Windows 10 u 11.
- Para RTX completo, una GeForce RTX serie 30 o más nueva, con un controlador reciente.
- Radeon RX 6000 o más nuevas e Intel Arc se aceptan como experimentales, sin DLSS. Nadie lo ha confirmado todavía: cuéntanos cómo te va.
- En cualquier otra gráfica, y en macOS o Linux, el mod está hecho para apagarse y dejar Minecraft normal.
- Unos 2 GB de disco por versión, y 16 GB de memoria recomendados.

## Teclas

| Tecla | Qué hace |
|---|---|
| F9 | Abre los ajustes de RTX Remix en una ventana sobre el juego |
| F8 | Enciende y apaga RTX |
| G | Enciende y apaga las luces de los objetos en la mano |

Las tres se pueden cambiar en los Controles de Minecraft.

## Versiones

| Minecraft | Fabric | Forge | NeoForge |
|---|---|---|---|
| 26.4.1 | Probada en el juego | Probada en el juego | Probada en el juego |
| 26.4 | Probada en el juego | Probada en el juego | Compilada |
| 26.3 | Probada en el juego | Probada en el juego | Probada en el juego |
| 26.2 | Compilada | Compilada | Compilada |
| 26.1.2 | Probada en el juego | Probada en el juego | Compilada |
| 26.1.1 | Probada en el juego | Probada en el juego | Probada en el juego |
| 26.1 | Probada en el juego | Probada en el juego | Probada en el juego |
| 1.21.11 | Probada en el juego | Probada en el juego | Compilada |
| 1.21.10 | Probada en el juego | Probada en el juego | Probada en el juego |
| 1.21.9 | Probada en el juego | Compilada | Compilada |
| 1.21.8 | Compilada | Probada en el juego | Probada en el juego |
| 1.21.7 | Probada en el juego | Probada en el juego | Probada en el juego |
| 1.21.6 | Probada en el juego | Probada en el juego | Probada en el juego |
| 1.21.5 | Probada en el juego | Compilada | Compilada |
| 1.21.4 | Probada en el juego | Probada en el juego | Probada en el juego |
| 1.21.3 | Probada en el juego | Probada en el juego | Probada en el juego |
| 1.21.2 | Probada en el juego | - | Probada en el juego |
| 1.21.1 | Probada en el juego | Probada en el juego | Probada en el juego |
| 1.21 | Probada en el juego | Compilada | Probada en el juego |
| 1.20.6 | Probada en el juego | Compilada | Compilada |
| 1.20.5 | Probada en el juego | - | Probada en el juego |
| 1.20.4 | Compilada | Compilada | Compilada |
| 1.20.3 | Probada en el juego | Compilada | Compilada |
| 1.20.2 | Compilada | Compilada | Compilada |
| 1.20.1 | Compilada | Compilada | Compilada |
| 1.20 | Probada en el juego | Compilada | - |
| 1.19.4 | Compilada | Compilada | - |
| 1.19.3 | Probada en el juego | Compilada | - |
| 1.19.2 | Compilada | Compilada | - |
| 1.19.1 | Compilada | Compilada | - |
| 1.19 | Compilada | Compilada | - |
| 1.18.2 | Compilada | Compilada | - |
| 1.18.1 | Compilada | Compilada | - |
| 1.18 | Compilada | Compilada | - |

*Probada en el juego*: se ha abierto justo ese archivo en una RTX 5070, ha entrado en un mundo, lo ha dibujado de día, de noche y sin RTX, y se ha cerrado bien. No es una partida completa. *Compilada*: compila y pasa sus pruebas automáticas, pero todavía no ha pasado esa comprobación en el juego, así que el instalador le pone "sin probar".

## Qué hace

- **Todo se ilumina con trazado de rayos:** bloques, criaturas y objetos. La luz rebota en las paredes, atraviesa el cristal y sale de las antorchas. Las sombras y los reflejos se calculan, no están pintados.
- **La luz sigue al juego:** la hora, el tiempo y estar bajo el agua cambian el aspecto sin que tengas que tocar nada.
- **Un bloque nuevo:** el faro de cobre es una lámpara con haz de luz real, que puedes colocar o llevar en la mano.
- **Recorridos de cámara:** graba un camino andando y repítelo, para hacer vídeos o comparar.

## Privacidad

El mod no recoge ningún dato por su cuenta. El motor RTX Remix que lleva dentro puede enviar a NVIDIA información básica de la sesión e informes de errores. Su guía de primer uso pregunta por las dos cosas, que vienen activadas, y se cambian cuando quieras en la pestaña Permissions de los ajustes gráficos de RTX Remix. En [Crash Reports And Privacy](docs/PLAYING.md#crash-reports-and-privacy) (en inglés) está la lista de lo que se envía.

## Mods que no funcionan con este

Este mod sustituye la forma en que Minecraft dibuja el mundo, así que no puede ir junto a otro que haga lo mismo. El instalador aparta los de esta tabla, y **Deshacer** los devuelve.

| Mod | Qué pasa | Cómo lo sabemos |
|---|---|---|
| Sodium | Desaparece el terreno cercano | Visto en el juego |
| Iris | El juego se cierra al arrancar | Visto en el juego |
| Embeddium, Rubidium, Magnesium | Lo mismo que Sodium: son versiones suyas | Sin probar |
| Oculus | Lo mismo que Iris: es una versión suya | Sin probar |
| OptiFine, OptiFabric | Sustituyen los gráficos | Sin probar |
| Indium, Nvidium, Canvas, VulkanMod | Sustituyen los gráficos o necesitan Sodium | Sin probar |
| Sodium Extra, Reese's Sodium Options y otros complementos de Sodium | Necesitan Sodium | Se apartan con él |

Los shaders tampoco funcionan, porque necesitan Iris, Oculus u OptiFine.

**Funciona, con límites**

- **Distant Horizons** carga, pero este mod todavía no es compatible con su terreno lejano. NVIDIA tiene una [petición abierta](https://github.com/NVIDIAGameWorks/rtx-remix-minecraft/issues/107) para él y para Voxy.
- Los mods con modelos propios pueden verse descolocados o no verse ([aviso](https://github.com/NVIDIAGameWorks/rtx-remix-minecraft/issues/72)).
- Los paquetes de recursos Stratum y Yitality tienen avisos abiertos en el mod de NVIDIA ([Stratum](https://github.com/NVIDIAGameWorks/rtx-remix-minecraft/issues/104), [Yitality](https://github.com/NVIDIAGameWorks/rtx-remix-minecraft/issues/82)).

**Abiertos juntos una vez sin problemas,** en 26.3 NeoForge: Biomes O' Plenty, Continuity, Distant Horizons, Falling Tree, Jade, JEI, Macaw's Doors, Fences, Furniture, Trapdoors y Windows, ModernFix, Mutants and Zombies, Not Enough Animations, SecurityCraft, 3D Skin Layers, Waystones, Xaero's Minimap y World Map, los mods de estructuras de Moog, y Zoomify.

Esta lista no puede estar completa: hay miles de mods y la mayoría no se han probado. Si uno falla, [abre un aviso](https://github.com/millachorda/rtx-remix-minecraft/issues) con su nombre, tus versiones y `latest.log`, o pregunta en [Discord](https://discord.gg/UpkzcJmt47).

## Límites conocidos

- La primera vez que entras en un mundo el juego se puede congelar varios segundos, mientras la gráfica prepara sus sombreadores.
- La lava se ve demasiado blanca de cerca.
- Antes de la 1.19.4 no hay luces de entidades decorativas, porque Minecraft no las tenía.

## Materiales y mundo de demostración de NVIDIA

NVIDIA publica dos extras para su propio mod, en las [descargas de rtx-remix-minecraft](https://github.com/NVIDIAGameWorks/rtx-remix-minecraft/releases). El instalador añade el primero.

- **RTX Remix Materials** es un paquete de texturas del equipo de arte de NVIDIA, con materiales detallados para más de 500 bloques y muchas criaturas. Está hecho para la 1.21.1, así que los bloques más nuevos conservan los materiales sencillos del mod. Va por debajo de tus propios paquetes. Desmarca **Materiales de NVIDIA** en el instalador si no lo quieres, o apágalo en Opciones, Paquetes de recursos.
- **RTX Remix Showcase World** lo construyó [BlockWorks](https://www.blockworks.uk/) para Minecraft 1.21.1. Descomprímelo en la carpeta `saves`.

Los dos tienen licencia [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/deed.es).

## Licencia

El port tiene su propia [licencia](LICENSE): jugarlo, grabarlo y meterlo en modpacks de Modrinth o CurseForge es gratis; publicar copias o versiones cambiadas necesita permiso. Está basado en [rtx-remix-minecraft](https://github.com/NVIDIAGameWorks/rtx-remix-minecraft) y en el motor RTX Remix, los dos de NVIDIA; su código original sigue con la [Apache 2.0](packaging/licenses/rtx-remix-minecraft/LICENSE-APACHE-2.0.txt). Mira también [NOTICE](NOTICE) y [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
