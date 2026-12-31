# RTX Remix for Minecraft

*[Léelo en español](README.es.md)*

Real-time path tracing for Minecraft Java Edition, with Fabric, Forge and NeoForge. The code covers 34 versions from 1.18 to 26.4.1. The installer offers the builds that have passed a check in game, listed under [Versions](#versions). Powered by NVIDIA RTX Remix.

![A desert village at night, lit only by its torches](docs/images/village-night-rtx.jpg)

This is a community port of NVIDIA's [rtx-remix-minecraft](https://github.com/NVIDIAGameWorks/rtx-remix-minecraft). It is not made or endorsed by NVIDIA, Mojang or Microsoft. It is free, and always will be.

<table>
<tr><th>Minecraft</th><th>With RTX Remix</th></tr>
<tr><td width="50%"><img src="docs/images/village-night-vanilla.jpg" alt="The village without RTX" width="100%"></td><td width="50%"><img src="docs/images/village-night-rtx.jpg" alt="The village with RTX" width="100%"></td></tr>
<tr><td width="50%"><img src="docs/images/lake-day-vanilla.jpg" alt="The lake without RTX" width="100%"></td><td width="50%"><img src="docs/images/lake-day-rtx.jpg" alt="The lake with RTX" width="100%"></td></tr>
</table>

<table>
<tr><td width="50%"><img src="docs/images/stained-glass.jpg" alt="Stained glass reflected in a water channel, in a room built for the photo" width="100%"></td><td width="50%"><img src="docs/images/village-night-2.jpg" alt="A desert village by torchlight" width="100%"></td></tr>
<tr><td width="50%"><img src="docs/images/reflections.jpg" alt="Red hills reflected in a lake" width="100%"></td><td width="50%"><img src="docs/images/village-day-rtx.jpg" alt="The village by day" width="100%"></td></tr>
</table>

All screenshots are from the game, on an RTX 5070.

## Install

1. Open Minecraft's official launcher once, then close it.
2. Download `RTX-Remix-Installer.jar` from the [latest release](https://github.com/millachorda/rtx-remix-minecraft/releases/latest) and open it. It needs Java 8 or newer. If double-clicking does nothing, run `java -jar RTX-Remix-Installer.jar`.
3. Tick the versions you want and press **Install**.
4. Open the launcher and choose the new **RTX Remix** profile.

![The installer](docs/images/installer.jpg)

Each version gets its own profile and folder, so your worlds and other mods are not touched. The same window updates and uninstalls, and uninstalling keeps your worlds, screenshots and settings. If other mods that replace the graphics are in the same folder, such as Sodium or Iris, it sets them aside and can put them back. For a launcher other than the official one, tick **I play with another launcher**. The installer downloads what you choose: about 480 MB the first time and about 2 MB for each further version.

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
| 26.3 | Built | Tested in game | Tested in game |
| 26.2 | Built | Built | Built |
| 26.1.2 | Tested in game | Tested in game | Built |
| 26.1.1 | Tested in game | Tested in game | Tested in game |
| 26.1 | Tested in game | Tested in game | Tested in game |
| 1.21.11 | Tested in game | Tested in game | Built |
| 1.21.10 | Tested in game | Tested in game | Built |
| 1.21.9 | Built | Built | Built |
| 1.21.8 | Built | Built | Built |
| 1.21.7 | Built | Built | Built |
| 1.21.6 | Built | Built | Built |
| 1.21.5 | Built | Built | Built |
| 1.21.4 | Tested in game | Tested in game | Tested in game |
| 1.21.3 | Tested in game | Tested in game | Tested in game |
| 1.21.2 | Tested in game | - | Tested in game |
| 1.21.1 | Tested in game | Tested in game | Tested in game |
| 1.21 | Tested in game | Built | Tested in game |
| 1.20.6 | Tested in game | Built | Built |
| 1.20.5 | Built | - | Built |
| 1.20.4 | Built | Built | Built |
| 1.20.3 | Built | Built | Built |
| 1.20.2 | Built | Built | Built |
| 1.20.1 | Built | Built | Built |
| 1.20 | Built | Built | - |
| 1.19.4 | Built | Built | - |
| 1.19.3 | Built | Built | - |
| 1.19.2 | Built | Built | - |
| 1.19.1 | Built | Built | - |
| 1.19 | Built | Built | - |
| 1.18.2 | Built | Built | - |
| 1.18.1 | Built | Built | - |
| 1.18 | Built | Built | - |

*Tested in game* means that this exact build was opened on an RTX 5070, joined a world, drew it by day, by night and with RTX off, and closed cleanly. It is not a full playthrough. *Built* means it compiles and passes its unit tests, but has not passed that check yet, so the installer shows it as "soon".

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

## Known limits

- The first time you enter a world the game can freeze for several seconds, while the graphics card prepares its shaders.
- The Nether is too dark away from lava.
- It has had little testing next to other mods. Anything else that changes rendering is likely to conflict.
- In versions before 1.19.4 there are no lights from display entities, because Minecraft did not have them.

## Showcase World And Materials Pack

Two extras go with the mod. Each release carries both, inside the installer
bundle and as files of their own, and the installer puts them in place. The
developer launcher in [`tools/`](tools/README.md) downloads both the first
time it runs and launches into the world with the pack on.

- **RTX Remix Materials**, a texture resource pack created by an art team at
  NVIDIA, is the look the renderer was made for, and the recommended way to
  play. The installer turns it on above the textures built into the mod and
  below your own packs. Without it, the mod's built-in baseline textures give
  vanilla's textures simpler materials. Its normal and specular maps follow the
  [LabPBR standard](https://shaderlabs.org/wiki/LabPBR_Material_Standard), so
  other renderers and shader packs that read LabPBR may be able to use it too,
  but it has only been tested with this mod. Its `_sss` subsurface maps are
  this mod's own addition, described in
  [Resource Packs](docs/RESOURCE_PACKS.md).
- **RTX Remix Showcase World**, the map the renderer was tuned against, was
  built for this project by BlockWorks: [website](https://www.blockworks.uk/),
  [YouTube](https://www.youtube.com/@BlockWorksYT),
  [X](https://x.com/BlockWorksYT), and
  [Instagram](https://www.instagram.com/blockworks/). The installer unpacks it
  as **NVIDIA RTX Demo** under Singleplayer, and never overwrites a copy you
  already have.

To add either by hand, take `RTX-Remix-Materials-<version>.zip` or
`RTX-Remix-Showcase-World-<version>.zip` from the release and follow
[Installing Without The Installer](docs/PLAYING.md#installing-without-the-installer).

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
catalog for build, test, package, and release tasks; Minecraft 26.3 currently
declares NeoForge only. See
[Multi-Loader Architecture](docs/MULTI_LOADER_ARCHITECTURE.md) for the
approachable overview and [AGENTS.md](AGENTS.md) for detailed invariants and
validation rules.

## License

This project is licensed under the Apache License, Version 2.0 (`Apache-2.0`).
See the [LICENSE](LICENSE) file. Attribution notices are in [NOTICE](NOTICE),
and third-party software distributed with this project is documented in
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md). The mod JAR and the
installer bundle on the Releases page also carry the RTX Remix runtime, whose
NVIDIA components are covered by their own license terms;
THIRD_PARTY_NOTICES.md lists them.

NOT AN OFFICIAL MINECRAFT PRODUCT. NOT APPROVED BY OR ASSOCIATED WITH MOJANG OR
MICROSOFT. Minecraft is a trademark of Mojang Synergies AB.

NVIDIA, GeForce, and RTX are trademarks and/or registered trademarks of NVIDIA
Corporation in the U.S. and other countries.

