# Settings

The mod adds its own settings screen to the game. Press **F9** in a world, or
open **Options**, then **RTX Remix Settings...**, from the title screen or the
pause menu. Pages are listed on the left, and the game stays visible behind and
beside the panel.

Every change shows at once, except the expensive ones, which wait until you let
go of the slider. **Apply** keeps and saves the changes; **Undo** goes back to
the values from when you opened the screen or last applied. **Close**, Escape
and F9 undo whatever you have not applied.

Pointing at a control, or reaching it with Tab and the arrow keys, explains it
and states its default and how much it can affect the framerate. Hold **Hold:
without RTX** to see the game without RTX; the terrain reloads each time.

## Performance

The renderer's quality tier is Remix's own: pick it in the runtime's Graphics
Settings menu, which the **RTX Remix Graphics Settings** button on the Advanced
page opens. Minecraft receives no keyboard or mouse input while a Remix menu is
open; close it with its own close button or press **Alt+X** to return. The
menu's button for switching to the other Remix menu works too.
`/rtx preset <name>` sets the same tier for the current session only, for a
quick comparison without opening the menu; it changes nothing on these pages
and is not saved.

Distance controls trade scene coverage for performance. The two cull distances
cannot exceed Minecraft's render distance, and the far right of each of those
sliders is Auto, which follows it. Light culling chooses which chunks are
considered; light reach then decides whether each light is bright enough to
matter where you stand. Brighter lights reach further. Auto view fade never
overrides a stronger situational profile, so a map that authors its own fade
keeps it.

Wind in Plants moves leaves, grass, flowers, crops and vines around you: within
about 24 blocks on Low, 48 on High. It blows harder in rain and thunder, and
never underground or under a roof.

If Distant Horizons is installed, Extended Horizon starts at 0, because both draw
the land past the render distance. Turn it back on if you prefer it.

The background frame cap only lowers Minecraft's own Max Framerate;
Unlimited leaves that setting in charge. A running benchmark is never capped,
since it measures the renderer.

## Light, Sky And Block Lights

The Light page holds the strength of the sun, the moon and the sky's ambient
light, and held lights. The Sky page shapes the sky's appearance and the clouds.
Sun Glare sets how much looking at the sun dazzles you, from 0 (off) to 100.
Clouds still follow Minecraft's own cloud option: Off removes them regardless
of the selected style, while Fast and Fancy draw the same geometry here.

The Block Lights page has a multiplier for each kind of light,
grouping related block lights into a row; the far left is Off. The Copper
Beacon is separate: right-click a placed beacon for its own controls. Lanterns
and sea pickles glow through their surfaces rather than casting separate
lights, so **Block Glow Intensity** under Materials controls them. Emitting
surfaces are not sampled directly, so a room lit only by them can be darker
than one with separate lights.

A block light rebuilds the loaded terrain once when its slider comes to rest,
rather than at each drag position.

**Underwater Torches**, on the Light page, decides what water does to a torch
or soul torch in a hand. Off, the default, puts the flame, its glow and its
light out while the holder's eyes are under water, and they return on
surfacing; a lantern stays lit. On keeps torches burning. It applies to every
holder you can see, and `/rtx heldlights underwater` flips the same setting.

## Image

This page adjusts tonemapping and eye adaptation. Taking control of a value
here masks that option in a map's lighting profiles for the rest of the
session. Only these controls and Smooth Relief Maps on the Materials page have
that rule; see [Where A Setting Can Come From](#where-a-setting-can-come-from)
below.

## Materials

**Block Glow Intensity** changes the light emitted by glowing block surfaces,
rather than the separate sources in Block Lights. Applying it recreates shared
terrain materials and rebuilds the loaded terrain, so an edit waits until
its slider comes to rest.

**Smooth Relief Maps** samples normal and height maps smoothly while block
textures keep their pixelated look, which removes banding from surface bumps
and parallax depth. It is a Remix option, so its default is the value Remix
loaded at launch, and a change applies at once.

## Resetting

Every page has **Reset to Defaults**, which previews the defaults of that page.
The Advanced page has **Reset All** for every setting the mod owns. Like any
other change, both can be undone until you apply them.

Restart the game after a reset if you had changed anything on the Image
page or Smooth Relief Maps. Those values are handed to the Remix
runtime, which has no operation for taking a value back, so a reset writes the
default rather than releasing the control. A restart hands them back to the
lighting profiles.

## Where A Setting Can Come From

Rendering options can come from several layers. When they disagree, the later
one in this list wins.

**Conf files.** `rtx.conf` in the game folder sets the baseline look. On top of
it, the gameplay profiles fade in and out with the time of day, the weather,
whether you are underwater, and which biome or authored zone you are standing
in. This is the layer a map author writes, and it is described in
[Gameplay-driven profiles](../packaging/rtx-remix/mods/minecraft-logic/README.md).

**This settings screen.** Most controls drive the mod directly and never argue
with a profile. The Image page and Smooth Relief Maps are different: moving
a control, or loading a saved value for it, hands that option to you until you
restart the game, masking any profile that wanted to author it. If you decide
the picture is too dark, a map cannot darken it again a minute later.

**The Remix runtime's overlays, under Alt+X.** The developer menu is the
advanced one, aimed at people tuning the renderer itself; the Graphics Settings
menu opens from the button on the Advanced page. Remix saves changes made in
either separately from the mod's own settings. A Graphics Settings change wins
over the profiles. A developer-menu change can be held back by a stronger
layer, such as a profile or a value this settings screen has written. The menu
then reports the option as blocked and offers to unblock it, which removes the
stronger value. If a setting will not stick, that is the first place to look.
The developer menu's Option Layers view names the owner of any option.

## The Settings File

Your changes live in `config/rtxremix.json` inside the game folder. It is
written when you press Apply.

The file records only what differs from the default. Return a control to its
default and its entry disappears; when nothing differs, the file is deleted.
A missing or empty file means you are on defaults.

The file carries a version. A file written by a different version is ignored
rather than converted, because the meaning of a stored value can change between
versions and a silently misread value is worse than a reset. An entry naming a
setting that no longer exists, or holding a value outside the setting's range,
is skipped and reported in `logs/latest.log`. The rest of the file still loads.

You can delete the file to start over.

## Developer Notes

The registry is built after `initializeRemix()` because its getters and
appliers bind to the live renderer managers. A renderer reinitialization path
must rebuild those bindings. `RtxSettingsFactory` defines controls.
`RtxSettingsUi` in `renderer-core` lays out, draws and drives the screen for
every version, `SettingsSession` owns preview, apply and undo, and
`RtxOptionFactory` maps values to text and slider positions. Each version's
`RtxSettingsScreen` only adapts input and drawing.

A new setting appears on the page of its `SettingGroup` with its
`rtxremix.setting.` label and `.tip`. State its cost with
`RtxSetting.withImpact`, and name its values with `withValueNames` for a list
instead of a number.

### Expensive Changes Wait For The Control To Rest

`RtxSetting.deferSliderApply()` and the Block Lights group hold a new value
back until the mouse button is released, or 350 ms after the last key press.
`SettingsSession.settle` then applies it and asks the host once for the terrain
rebuild that Block Lights and Block Glow Intensity need:
`BlockTextureManager.commitTerrainEmissionMultiplier()` reports whether the
glow changed, and only then does
`MinecraftRuntime.rebuildTerrainForMaterialSettings()` recreate shared
materials and recapture terrain.

Unchanged values are never written back, because writing an Image setting takes
it away from the gameplay profiles. A written one remains a User Settings
opinion even after an undo or a reset; the API has no clear operation.

### Settings Backed By A Remix Option

`RtxSettingsFactory.remixBool` binds a boolean Remix option, such as Smooth
Relief Maps, without a default authored in Java. It reads the option once
through `GetConfigVariableResolved` while the registry is built, before the
settings file loads, so the default is whatever `rtx.conf` and Remix's own
saved settings resolved to. After that the setting reports its own writes.
Remix resolves a `SetConfigVariable` write at a later option update, and a read
before then returns the previous value, so reading the option back after a
click could save or display the old one. The page therefore does not follow
later changes made in a Remix menu. Once the mod has written the option, a
developer-menu edit goes to the `rtx.conf` layer, beneath the mod's User
Settings value, so Remix reports it as blocked. Unblocking it there removes the
mod's value, and the page keeps showing its last value until the next launch.

A runtime that does not define the option fails the startup read. The setting
is then left off the page and the log names the option, so an older runtime
still starts.

### Widget Layout And Labels

`OptionListWidget` normally pairs two 150 px controls per row, or uses one
310 px control. A `Label: Value` string has a 146 px budget after its margins;
the 98 px footer buttons have 94 px. Overflow scrolls as a marquee through
`ClickableWidget.drawScrollableText`, rather than wrapping. A screenshot then
catches an arbitrary clipped label or value.

When adding a control, register its widest value in `SettingsRowWidthTest` and
add its label and tooltip in `assets/rtx-remix-renderer/lang/en_us.json`.
The test measures real default-font advances. Keep values short and shorten
labels before values; an overflowing existing label is not a precedent.

Do not refresh a `GameOptionsScreen` with `clearAndInit()`: its persistent
`ThreePartsLayoutWidget` would acquire another list and dark background.
Open a fresh screen instance, as the settings reset paths do.

## Going Further

| You want to | Read |
|---|---|
| Look up a command or a key | [In-Game Guide](IN_GAME_GUIDE.md) |
| Give your own map its own lighting | [Gameplay-driven profiles](../packaging/rtx-remix/mods/minecraft-logic/README.md) |
| Make a texture pack this renderer understands | [Resource Packs](RESOURCE_PACKS.md) |
| Record a camera flythrough | [Camera Paths](CAMERA_PATHS.md) |
| Install, repair, or uninstall | [Playing](PLAYING.md) |
