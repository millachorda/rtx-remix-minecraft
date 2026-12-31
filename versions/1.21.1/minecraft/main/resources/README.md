# Built-In LabPBR Textures

The mod JAR supplies the baseline LabPBR textures through the selected
loader's built-in mod resources, below user packs. No separate baseline pack
needs enabling.

The assets include the minimum set of LabPBR sidecars this renderer needs:
`_s` for blocks that are meant to glow and `_sss` for foliage so leaves and
grass scatter light. The sun, moon, and explosion base textures replace
vanilla's only while RTX Remix runs, so they live in the separate built-in pack
`resourcepacks/remix_textures/`, which the loader offers only when Remix is not
disabled for the session.

These textures are covered by the repository [LICENSE](../../../../../LICENSE). Copy
them and build on them. A glow map for part of a texture, such as a torch
flame, lines up with the vanilla texture, so a pack that redraws that texture
should ship its own `_s` too. The sun and moon are original pixel art.
[Resource Packs](../../../../../docs/RESOURCE_PACKS.md) explains each channel.
