# RTX Remix for Minecraft

*[Léelo en español](README.es.md)*

Real-time path tracing for Minecraft Java Edition, with Fabric, Forge and NeoForge. The code covers 34 versions from 1.18 to 26.4.1. The installer offers every build. The ones nobody has opened in game yet are marked "untested" there and "Built" under [Versions](#versions), and they may fail. Powered by NVIDIA RTX Remix.

![A castle by a lake at sunrise](docs/images/castle-sunrise.jpg)

This is a community port of NVIDIA's [rtx-remix-minecraft](https://github.com/NVIDIAGameWorks/rtx-remix-minecraft). It is not made or endorsed by NVIDIA, Mojang or Microsoft. It is free, and always will be.

**[Join the Discord](https://discord.gg/UpkzcJmt47)** for help, news and screenshots.

[![Watch the video: castle and cathedral with RTX off and on](docs/images/video.jpg)](https://youtu.be/3Bex2LxBZ04)

The video was recorded with an early build: some of what it shows is still on its way to the free release.

[![Sponsor us on Patreon](docs/images/sponsor-us.png)](https://www.patreon.com/millachorda)

<table>
<tr><th>Minecraft</th><th>With RTX Remix</th></tr>
<tr><td width="50%"><img src="docs/images/castle-day-vanilla.jpg" alt="The castle without RTX" width="100%"></td><td width="50%"><img src="docs/images/castle-day-rtx.jpg" alt="The castle with RTX" width="100%"></td></tr>
<tr><td width="50%"><img src="docs/images/village-night-vanilla.jpg" alt="A desert village at night without RTX" width="100%"></td><td width="50%"><img src="docs/images/village-night-rtx.jpg" alt="The village with RTX, lit only by its torches" width="100%"></td></tr>
</table>

<table>
<tr><td width="50%"><img src="docs/images/castle-sunset.jpg" alt="The castle at sunset" width="100%"></td><td width="50%"><img src="docs/images/cherry-trees.jpg" alt="Cherry trees by the castle" width="100%"></td></tr>
<tr><td width="50%"><img src="docs/images/cathedral.jpg" alt="Sunlight through stained glass inside a cathedral" width="100%"></td><td width="50%"><img src="docs/images/castle-gate-night.jpg" alt="The castle gate by lamplight" width="100%"></td></tr>
<tr><td width="50%"><img src="docs/images/castle-lake-night.jpg" alt="The castle at night, reflected in the lake" width="100%"></td><td width="50%"><img src="docs/images/lake-sunset.jpg" alt="Sunset over the lake" width="100%"></td></tr>
</table>

All screenshots are from the game, on an RTX 5070.

## Install

1. Open Minecraft's official launcher once, then close it.
2. Download `RTX-Remix-Installer.jar` from the [latest release](https://github.com/millachorda/rtx-remix-minecraft/releases/latest) and open it. It needs Java 8 or newer. If double-clicking does nothing, run `java -jar RTX-Remix-Installer.jar`.
3. Close Minecraft and its launcher, tick a version and press **Install**.
4. Open the launcher and choose the new **RTX Remix** profile.

![The installer](docs/images/installer.jpg)

The mod goes into your usual `mods` folder, beside your other mods, and you play in your usual worlds. That folder works for one version at a time; to keep several, turn on **A separate folder for each version** under Advanced options. If you have mods that replace the graphics, such as Sodium or Iris, the installer sets them aside, and **Undo** puts them back. In launchers other than the official one, choose the version called `RTX-Remix-...`. To put the mod in place yourself, press **Download the .jar**: it saves the complete mod for that version in your Downloads folder and tells you what else it needs. The same window updates and uninstalls, and uninstalling keeps your worlds, screenshots and settings. The installer downloads what you choose: about 480 MB the first time and about 2 MB for each further version.

## Performance

Frames per second **without frame generation**, which adds more on top on RTX 40 and 50 cards. Each column is one of the mod's performance profiles (F9).

**2560x1440**

| Graphics card | Low | Medium | High | Ultra |
|---|---|---|---|---|
| RTX 5090 | 200+ | 200+ | 135-185 | 105-170 |
| RTX 5080 | 200+ | 145-185 | 100-135 | 75-125 |
| RTX 5070 Ti | 165+ | 115-155 | 80-110 | 65-100 |
| **RTX 5070** (measured) | **156-167** | **112-115** | **77-83** | **60-76** |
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

| Graphics card | Low | Medium | High | Ultra |
|---|---|---|---|---|
| RTX 5090 | 200+ | 200+ | 155+ | 125+ |
| RTX 5080 | 200+ | 180+ | 115-165 | 90-150 |
| RTX 5070 Ti | 170+ | 145+ | 95-135 | 75-125 |
| **RTX 5070** (measured) | **161-184** | **140-150** | **89-101** | **71-93** |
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

- **Only the RTX 5070 was measured**: Minecraft 26.4.1 on Fabric, Ryzen 7 9800X3D, at a desert village by day, the same village by night and a castle by a lake, twice each.
- **Every other card is an estimate**, worked out from that measurement and from how the cards compare in published reviews. Yours can be faster or slower, and a slower processor lowers the highest numbers.
- The profiles use DLSS Ultra Performance, Performance, Balanced and Quality, from Low to Ultra. Each one also draws the world farther than the one before.
- Radeon and Intel Arc will be added once they have been measured.

## Requirements

- Windows 10 or 11.
- For full RTX, a GeForce RTX 30 series card or newer with a recent driver.
- Radeon RX 6000 or newer and Intel Arc are accepted as experimental, without DLSS. Nobody has confirmed them yet: reports are welcome.
- On any other card, and on macOS or Linux, the mod is made to switch itself off and leave normal Minecraft.
- About 2 GB of disk per version, and 16 GB of memory recommended.

## Keys

| Key | What it does |
|---|---|
| F9 | Opens the RTX Remix settings in a window over the game |
| F8 | Turns RTX on and off |
| G | Turns the lights of held items on and off |

All three can be changed in Minecraft's Controls.

## Versions

| Minecraft | Fabric | Forge | NeoForge |
|---|---|---|---|
| 26.4.1 | Tested in game | Tested in game | Tested in game |
| 26.4 | Tested in game | Tested in game | Built |
| 26.3 | Tested in game | Tested in game | Tested in game |
| 26.2 | Built | Built | Built |
| 26.1.2 | Tested in game | Tested in game | Built |
| 26.1.1 | Tested in game | Tested in game | Tested in game |
| 26.1 | Tested in game | Tested in game | Tested in game |
| 1.21.11 | Tested in game | Tested in game | Built |
| 1.21.10 | Tested in game | Tested in game | Tested in game |
| 1.21.9 | Tested in game | Built | Built |
| 1.21.8 | Built | Tested in game | Tested in game |
| 1.21.7 | Tested in game | Tested in game | Tested in game |
| 1.21.6 | Tested in game | Tested in game | Tested in game |
| 1.21.5 | Tested in game | Built | Built |
| 1.21.4 | Tested in game | Tested in game | Tested in game |
| 1.21.3 | Tested in game | Tested in game | Tested in game |
| 1.21.2 | Tested in game | - | Tested in game |
| 1.21.1 | Tested in game | Tested in game | Tested in game |
| 1.21 | Tested in game | Built | Tested in game |
| 1.20.6 | Tested in game | Built | Built |
| 1.20.5 | Tested in game | - | Tested in game |
| 1.20.4 | Built | Built | Built |
| 1.20.3 | Tested in game | Built | Built |
| 1.20.2 | Built | Built | Built |
| 1.20.1 | Built | Built | Built |
| 1.20 | Tested in game | Built | - |
| 1.19.4 | Built | Built | - |
| 1.19.3 | Tested in game | Built | - |
| 1.19.2 | Built | Built | - |
| 1.19.1 | Built | Built | - |
| 1.19 | Built | Built | - |
| 1.18.2 | Built | Built | - |
| 1.18.1 | Built | Built | - |
| 1.18 | Built | Built | - |

*Tested in game* means that this version was opened, with this release or the one before it, on an RTX 5070, joined a world, drew it by day, by night and with RTX off, and closed cleanly. It is not a full playthrough. *Built* means it compiles and passes its unit tests, but has not passed that check yet, so the installer marks it "untested".

## What it does

**Every block, mob, and item is lit by a path tracer.** Light bounces off walls,
through glass, and out of torches the way it does in a film renderer, so shadows,
reflections, and the colour a nearby block casts on its neighbours are all
computed rather than painted in.

**The look follows the game.** Time of day, weather, and being underwater each
bring their own lighting, and a map author can attach a look to a place in the
world. Nothing needs switching on.

**A new block.** The Copper Beacon is a directional lamp you can place or
carry, and its beam is a real light that picks out walls, rain, and anything
standing in it.

**Camera flythroughs.** Record a path by walking it, then replay it, for a video
or for an exact before-and-after comparison.

## Crash Reports And Privacy

The mod collects no data of its own. The RTX Remix runtime it carries can send
basic session information and crash reports to NVIDIA. Its First Use Guide asks
about both, with both on by default, and the Permissions tab of the RTX Remix
Graphics Settings menu changes them at any time.
[Crash Reports And Privacy](docs/PLAYING.md#crash-reports-and-privacy) lists
what is sent.

## Mods that do not work with it

This mod replaces how Minecraft draws the world, so no other mod that does the same can run beside it. The installer sets the ones below aside, and **Undo** puts them back.

| Mod | What happens | How we know |
|---|---|---|
| Sodium | Nearby terrain disappears | Seen in game |
| Iris | The game closes while starting | Seen in game |
| Embeddium, Rubidium, Magnesium | Same as Sodium: they are versions of it | Not tested |
| Oculus | Same as Iris: it is a version of it | Not tested |
| OptiFine, OptiFabric | They replace the renderer | Not tested |
| Indium, Nvidium, Canvas, VulkanMod | They replace the renderer or need Sodium | Not tested |
| Sodium Extra, Reese's Sodium Options and other Sodium add-ons | They need Sodium | They are set aside with it |

Shader packs do not work either, since they need Iris, Oculus or OptiFine.

**Works, with limits**

- **Distant Horizons** loads, but this mod has no support for its far terrain yet. NVIDIA has an [open request](https://github.com/NVIDIAGameWorks/rtx-remix-minecraft/issues/107) for it and Voxy.
- Mods with their own models can show them in the wrong place or not at all ([report](https://github.com/NVIDIAGameWorks/rtx-remix-minecraft/issues/72)).
- The Stratum and Yitality resource packs have open reports on NVIDIA's mod ([Stratum](https://github.com/NVIDIAGameWorks/rtx-remix-minecraft/issues/104), [Yitality](https://github.com/NVIDIAGameWorks/rtx-remix-minecraft/issues/82)).

**Opened together once without problems,** on 26.3 NeoForge: Biomes O' Plenty, Continuity, Distant Horizons, Falling Tree, Jade, JEI, Macaw's Doors, Fences, Furniture, Trapdoors and Windows, ModernFix, Mutants and Zombies, Not Enough Animations, SecurityCraft, 3D Skin Layers, Waystones, Xaero's Minimap and World Map, Moog's structure mods, and Zoomify.

This cannot be a complete list: there are thousands of mods, and most have not been tried. If one fails, [open an issue](https://github.com/millachorda/rtx-remix-minecraft/issues) with its name, your versions and `latest.log`, or ask on [Discord](https://discord.gg/UpkzcJmt47).

## Known limits

- The first time you enter a world the game can freeze for several seconds, while the graphics card prepares its shaders.
- Lava looks too white up close.
- In versions before 1.19.4 there are no lights from display entities, because Minecraft did not have them.

## NVIDIA's materials and showcase world

NVIDIA publishes two extras for its own mod, in the [releases of rtx-remix-minecraft](https://github.com/NVIDIAGameWorks/rtx-remix-minecraft/releases). The installer adds the first one.

- **RTX Remix Materials** is a texture pack by an art team at NVIDIA, with detailed materials for more than 500 blocks and many mobs. It was made for 1.21.1, so newer blocks keep the simpler built-in materials. It goes below your own packs. Untick **NVIDIA's materials** in the installer to leave it out, or turn it off in Options, Resource Packs.
- **RTX Remix Showcase World** was built by [BlockWorks](https://www.blockworks.uk/) for Minecraft 1.21.1. Unzip it into the `saves` folder.

Both are licensed under [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/).

## Contributing

External contributions are welcome, and the gaps above are where help matters
most: compatibility with other mods, coverage of the blocks, mobs, and places a
real playthrough reaches, and performance on hardware we do not have. Fork this
repository, create a development branch, and submit a pull request. Sign off
each commit with `git commit -s` to certify it under the
[Developer Certificate of Origin](https://developercertificate.org/); there is
no Contributor License Agreement to sign. See [CONTRIBUTING.md](CONTRIBUTING.md)
for the full guidelines.

Renderer behavior lives in `renderer-core/`, and version-specific Minecraft
integration lives under `versions/<version>/minecraft/`. Loader modules
declared by `project-state.json` only register events, translate signatures,
and provide genuine loader differences. The neutral root enumerates that
catalog for build, test, package, and release tasks. See
[Multi-Loader Architecture](docs/MULTI_LOADER_ARCHITECTURE.md) for the
approachable overview and [AGENTS.md](AGENTS.md) for detailed invariants and
validation rules.

## License

The Port has its own [license](LICENSE): playing it, recording it and adding it to modpacks on Modrinth or CurseForge is free;
publishing copies or changed versions needs permission. It is based on
[rtx-remix-minecraft](https://github.com/NVIDIAGameWorks/rtx-remix-minecraft) and the RTX Remix engine, both by NVIDIA.
NVIDIA's original code stays under the
[Apache License 2.0](packaging/licenses/rtx-remix-minecraft/LICENSE-APACHE-2.0.txt). Attribution notices are in [NOTICE](NOTICE),
and third-party software distributed with this project is documented in
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md). The mod JAR and the
installer bundle on the Releases page also carry the RTX Remix runtime, whose
NVIDIA components are covered by their own license terms;
THIRD_PARTY_NOTICES.md lists them.

NOT AN OFFICIAL MINECRAFT PRODUCT. NOT APPROVED BY OR ASSOCIATED WITH MOJANG OR
MICROSOFT. Minecraft is a trademark of Mojang Synergies AB.

NVIDIA, GeForce, and RTX are trademarks and/or registered trademarks of NVIDIA
Corporation in the U.S. and other countries.

