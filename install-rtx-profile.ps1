<#
.SYNOPSIS
Installs the RTX Remix for Minecraft 26.3 NeoForge JAR into a separate game
directory and registers a "NeoForge 26.3 RTX" profile in the official
Minecraft Launcher.

.DESCRIPTION
Your normal modpack (%APPDATA%\.minecraft\mods, profile "NeoForge 26.3 (mods)")
is never modified. The script:

  1. Checks that the JAR is the self-contained package (native bridge and
     runtime payload inside), not the lightweight build\libs JAR.
  2. Creates <GameDir>\mods, \resourcepacks, \config.
  3. Copies the RTX JAR as mods\rtx-remix-renderer-neoforge.jar (replacing any
     earlier rtx-remix-renderer*.jar there).
  4. Copies the compatible mods from <SourceMcDir>\mods, skipping the mods that
     replace chunk rendering, add shaders, or otherwise fight the path tracer
     (see $ExcludedModPatterns below). Mods it copied on an earlier run that are
     no longer wanted (updated filename, newly excluded) are removed; JARs you
     added to <GameDir>\mods yourself are left alone.
  5. Copies the "RTX Remix Materials" resource pack (replaced on every run).
  6. Seeds config\ and options.txt from your normal game once, never
     overwriting files that already exist, and enables the Materials pack.
  7. Backs up launcher_profiles.json and adds or updates the profile.

Running it again is safe. Close the Minecraft Launcher first: it rewrites
launcher_profiles.json when it exits and would drop the new profile.

Supports -WhatIf for a dry run.

.PARAMETER JarPath
The self-contained JAR produced by
  .\gradlew.bat package "-PmcVersion=26.3" "-Ploader=neoforge" -Parch=win64
under versions\26.3\neoforge\build\distributions\.

.EXAMPLE
powershell -NoProfile -ExecutionPolicy Bypass -File .\install-rtx-profile.ps1 -JarPath "C:\...\rtx-remix-renderer-neoforge-mc26.3-0.1.1-...-win64.jar"

.EXAMPLE
.\install-rtx-profile.ps1 -JarPath .\the.jar -WhatIf
#>
[CmdletBinding(SupportsShouldProcess)]
param(
    [Parameter(Mandatory)] [string]$JarPath,
    [string]$GameDir = (Join-Path $env:APPDATA '.minecraft-rtx'),
    [string]$SourceMcDir = (Join-Path $env:APPDATA '.minecraft'),
    [string]$ResourcePackSource = 'C:\Users\ikerm\Desktop\mod\rtx-remix-minecraft\run\resourcepacks\RTX Remix Materials',
    [string]$ProfileName = 'NeoForge 26.3 RTX',
    [string]$ProfileKey = 'neoforge-26.3-rtx',
    [string]$VersionId = 'neoforge-26.3.0.103',
    [string]$JavaArgs = '-Xmx8G -Xms2G',
    # Proceed even though a Minecraft Launcher / game process is running.
    [switch]$Force
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version 3

# ---------------------------------------------------------------------------
# Mod selection. Wildcards match file names, case-insensitively.
# ---------------------------------------------------------------------------
# RTX Remix captures vanilla's terrain sections, entities, particles, sky and
# clouds and path-traces them. Anything below either replaces that pipeline,
# draws geometry the capture never sees, or hides geometry the path tracer
# needs (off-screen entities still cast shadows and show in reflections).
$ExcludedModPatterns = [ordered]@{
    'sodium*'           = 'Sodium replaces the chunk renderer and terrain meshing'
    'embeddium*'        = 'Sodium fork: replaces the chunk renderer'
    'rubidium*'         = 'Sodium fork: replaces the chunk renderer'
    'iris*'             = 'Iris is a shader-pack pipeline (and needs Sodium)'
    'oculus*'           = 'Iris fork: shader-pack pipeline'
    'optifine*'         = 'replaces chunk rendering and shaders'
    'nvidium*'          = 'replaces terrain rendering with mesh shaders'
    'DistantHorizons*'  = 'Distant Horizons draws its own LOD terrain outside the vanilla chunk path'
    'voxy*'             = 'LOD terrain renderer'
    'Continuity*'       = 'Continuity adds connected-texture and emissive overlay quads; coplanar overlays z-fight under path tracing (optional: try adding it back)'
    'dynamic-fps*'      = 'Dynamic FPS skips/throttles frames when unfocused, which stalls the Remix present path'
    'immediatelyfast*'  = 'ImmediatelyFast rebatches immediate-mode rendering the capture hooks expect'
    'entityculling*'    = 'Entity Culling hides off-screen entities the path tracer still needs'
    'moreculling*'      = 'More Culling hides faces/blocks the path tracer still needs'
    'cull-less-leaves*' = 'changes leaf face culling'
    'betterclouds*'     = 'replaces cloud rendering'
}
# Config files/folders not worth seeding for the excluded mods.
$ExcludedConfigPatterns = @(
    'sodium*', 'embeddium*', 'iris*', 'oculus*', 'DistantHorizons*', 'continuity*',
    'dynamic_fps*', 'dynamic-fps*', 'immediatelyfast*', 'entityculling*', 'moreculling*'
)

$InstalledJarName = 'rtx-remix-renderer-neoforge.jar'
$CopiedModsRecord = '.rtx-profile-copied-mods.txt'
$PackName = 'RTX Remix Materials'

function Write-Step([string]$Message) { Write-Host "==> $Message" -ForegroundColor Cyan }
function Write-Note([string]$Message) { Write-Host "    $Message" }

function Test-NameMatches([string]$Name, [System.Collections.IEnumerable]$Patterns) {
    foreach ($pattern in $Patterns) {
        if ($Name -like $pattern) { return $pattern }
    }
    return $null
}

function Write-Utf8NoBomAtomic([string]$Path, [string]$Content) {
    $temporary = "$Path.tmp-$([guid]::NewGuid().ToString('N'))"
    try {
        [IO.File]::WriteAllText($temporary, $Content, [Text.UTF8Encoding]::new($false))
        Move-Item -LiteralPath $temporary -Destination $Path -Force -WhatIf:$false
    } finally {
        if (Test-Path -LiteralPath $temporary) { Remove-Item -LiteralPath $temporary -Force -WhatIf:$false }
    }
}

# ---------------------------------------------------------------------------
# Preconditions
# ---------------------------------------------------------------------------
Write-Step 'Checking inputs'
$JarPath = (Resolve-Path -LiteralPath $JarPath).ProviderPath
if ($JarPath -notmatch '\.jar$') { throw "JarPath must be a .jar file: $JarPath" }

Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [IO.Compression.ZipFile]::OpenRead($JarPath)
try {
    $entries = @($zip.Entries | ForEach-Object FullName)
} finally {
    $zip.Dispose()
}
if ($entries -notcontains 'META-INF/neoforge.mods.toml') {
    throw "$JarPath has no META-INF/neoforge.mods.toml; it is not the NeoForge build."
}
$hasBridge = @($entries | Where-Object { $_ -like 'native/remix-sdk-*/remixbridge.dll' }).Count -gt 0
$hasD3d9 = @($entries | Where-Object { $_ -like 'native/remix-sdk-*/d3d9.dll' }).Count -gt 0
if (-not $hasBridge -or -not $hasD3d9) {
    throw "$JarPath has no native runtime payload (native/remix-sdk-*/remixbridge.dll and d3d9.dll). " +
          'Use the self-contained JAR from versions\26.3\neoforge\build\distributions\, not build\libs\.'
}
Write-Note "JAR: $JarPath (native payload present)"

$profilesPath = Join-Path $SourceMcDir 'launcher_profiles.json'
if (-not (Test-Path -LiteralPath $profilesPath -PathType Leaf)) {
    throw "Missing $profilesPath. Start the official Minecraft Launcher once first."
}
$versionJson = Join-Path $SourceMcDir "versions\$VersionId\$VersionId.json"
if (-not (Test-Path -LiteralPath $versionJson -PathType Leaf)) {
    throw "NeoForge version '$VersionId' is not installed in $SourceMcDir\versions. Run the NeoForge 26.3.0.103 installer first."
}
if (-not (Test-Path -LiteralPath $ResourcePackSource -PathType Container) -or
    -not (Test-Path -LiteralPath (Join-Path $ResourcePackSource 'pack.mcmeta') -PathType Leaf)) {
    throw "Resource pack not found (or has no pack.mcmeta): $ResourcePackSource"
}
$GameDir = [IO.Path]::GetFullPath($GameDir)
if ($GameDir.TrimEnd('\') -ieq ([IO.Path]::GetFullPath($SourceMcDir)).TrimEnd('\')) {
    throw 'GameDir must differ from the normal .minecraft folder.'
}

$running = @(Get-Process -ErrorAction SilentlyContinue | Where-Object {
    $_.ProcessName -match '^(MinecraftLauncher|Minecraft)$' -or
    ($_.ProcessName -match '^javaw?$' -and $_.MainWindowTitle -match 'Minecraft')
})
if ($running.Count -gt 0) {
    $names = ($running | ForEach-Object ProcessName | Select-Object -Unique) -join ', '
    if (-not $Force) {
        throw "Close the Minecraft Launcher and game first ($names running): the launcher rewrites launcher_profiles.json on exit. Use -Force to continue anyway."
    }
    Write-Warning "$names is running; the launcher may overwrite the new profile when it exits."
}

# ---------------------------------------------------------------------------
# Game directory
# ---------------------------------------------------------------------------
Write-Step "Preparing $GameDir"
$modsDir = Join-Path $GameDir 'mods'
$packsDir = Join-Path $GameDir 'resourcepacks'
$configDir = Join-Path $GameDir 'config'
foreach ($dir in @($GameDir, $modsDir, $packsDir, $configDir)) {
    if (-not (Test-Path -LiteralPath $dir -PathType Container)) {
        New-Item -ItemType Directory -Path $dir | Out-Null
        Write-Note "created $dir"
    }
}

# ---------------------------------------------------------------------------
# RTX Remix JAR
# ---------------------------------------------------------------------------
Write-Step 'Installing the RTX Remix JAR'
if (Test-Path -LiteralPath $modsDir) {
    Get-ChildItem -LiteralPath $modsDir -File -Filter 'rtx-remix-renderer*.jar' |
        Where-Object Name -ne $InstalledJarName |
        ForEach-Object {
            Remove-Item -LiteralPath $_.FullName -Force
            Write-Note "removed older $($_.Name)"
        }
}
Copy-Item -LiteralPath $JarPath -Destination (Join-Path $modsDir $InstalledJarName) -Force
Write-Note "mods\$InstalledJarName <- $(Split-Path -Leaf $JarPath)"

# ---------------------------------------------------------------------------
# Compatible mods
# ---------------------------------------------------------------------------
Write-Step "Copying compatible mods from $SourceMcDir\mods"
$sourceMods = @(Get-ChildItem -LiteralPath (Join-Path $SourceMcDir 'mods') -File -Filter '*.jar' |
    Where-Object { $_.Name -notlike 'rtx-remix-renderer*' } | Sort-Object Name)
$copied = New-Object System.Collections.Generic.List[string]
$skipped = @()
foreach ($mod in $sourceMods) {
    $pattern = Test-NameMatches $mod.Name $ExcludedModPatterns.Keys
    if ($pattern) {
        $skipped += [pscustomobject]@{ Mod = $mod.Name; Reason = $ExcludedModPatterns[$pattern] }
        continue
    }
    $target = Join-Path $modsDir $mod.Name
    $current = Get-Item -LiteralPath $target -ErrorAction SilentlyContinue
    if (-not $current -or $current.Length -ne $mod.Length -or $current.LastWriteTimeUtc -ne $mod.LastWriteTimeUtc) {
        Copy-Item -LiteralPath $mod.FullName -Destination $target -Force
        Write-Note "copied  $($mod.Name)"
    } else {
        Write-Note "current $($mod.Name)"
    }
    $copied.Add($mod.Name)
}

# Remove what an earlier run copied but is no longer wanted, plus any excluded
# renderer mod sitting in the RTX mods folder.
$recordPath = Join-Path $modsDir $CopiedModsRecord
$previous = if (Test-Path -LiteralPath $recordPath) { @(Get-Content -LiteralPath $recordPath) } else { @() }
foreach ($name in $previous) {
    if ([string]::IsNullOrWhiteSpace($name) -or $copied.Contains($name)) { continue }
    $stale = Join-Path $modsDir $name
    if (Test-Path -LiteralPath $stale -PathType Leaf) {
        Remove-Item -LiteralPath $stale -Force
        Write-Note "removed stale $name"
    }
}
Get-ChildItem -LiteralPath $modsDir -File -Filter '*.jar' -ErrorAction SilentlyContinue | ForEach-Object {
    if (Test-NameMatches $_.Name $ExcludedModPatterns.Keys) {
        Remove-Item -LiteralPath $_.FullName -Force
        Write-Note "removed incompatible $($_.Name)"
    }
}
if ($PSCmdlet.ShouldProcess($recordPath, 'Record copied mods')) {
    Write-Utf8NoBomAtomic -Path $recordPath -Content (($copied -join "`r`n") + "`r`n")
}
foreach ($entry in $skipped) { Write-Note "skipped $($entry.Mod): $($entry.Reason)" }

# ---------------------------------------------------------------------------
# Resource pack
# ---------------------------------------------------------------------------
Write-Step "Copying the $PackName resource pack"
$packTarget = Join-Path $packsDir $PackName
if (Test-Path -LiteralPath $packTarget) {
    Remove-Item -LiteralPath $packTarget -Recurse -Force
}
Copy-Item -LiteralPath $ResourcePackSource -Destination $packTarget -Recurse -Force
Write-Note "resourcepacks\$PackName"

# ---------------------------------------------------------------------------
# Config and options (seeded once, never overwritten)
# ---------------------------------------------------------------------------
Write-Step 'Seeding config and options.txt from the normal game (existing files kept)'
$sourceConfig = Join-Path $SourceMcDir 'config'
if (Test-Path -LiteralPath $sourceConfig -PathType Container) {
    foreach ($item in Get-ChildItem -LiteralPath $sourceConfig) {
        if (Test-NameMatches $item.Name $ExcludedConfigPatterns) { continue }
        $target = Join-Path $configDir $item.Name
        if (Test-Path -LiteralPath $target) { continue }
        Copy-Item -LiteralPath $item.FullName -Destination $target -Recurse
        Write-Note "config\$($item.Name)"
    }
}

$optionsPath = Join-Path $GameDir 'options.txt'
$sourceOptions = Join-Path $SourceMcDir 'options.txt'
if (-not (Test-Path -LiteralPath $optionsPath) -and (Test-Path -LiteralPath $sourceOptions -PathType Leaf)) {
    Copy-Item -LiteralPath $sourceOptions -Destination $optionsPath
    Write-Note 'options.txt copied (keybinds, video settings)'
}
# Enable the built-in mod resources and the Materials pack (top priority).
$packEntry = "file/$PackName"
$text = if (Test-Path -LiteralPath $optionsPath -PathType Leaf) { [IO.File]::ReadAllText($optionsPath) } else { '' }
$match = [regex]::Match($text, '(?m)^resourcePacks:[^\r\n]*')
$packs = @()
if ($match.Success) {
    try { $packs = @($match.Value.Substring('resourcePacks:'.Length) | ConvertFrom-Json) } catch { $packs = @() }
}
$ordered = @('vanilla', 'mod_resources') +
    @($packs | Where-Object { $_ -cne 'vanilla' -and $_ -cne 'mod_resources' -and $_ -cne $packEntry }) +
    @($packEntry)
$line = 'resourcePacks:' + (ConvertTo-Json -InputObject $ordered -Compress)
if ($match.Success) {
    $updated = $text.Remove($match.Index, $match.Length).Insert($match.Index, $line)
} else {
    $separator = if ($text.Length -gt 0 -and -not $text.EndsWith("`n")) { "`n" } else { '' }
    $updated = $text + $separator + $line + "`n"
}
if ($updated -cne $text -and $PSCmdlet.ShouldProcess($optionsPath, "Enable $PackName")) {
    Write-Utf8NoBomAtomic -Path $optionsPath -Content $updated
    Write-Note "options.txt: $line"
}

# ---------------------------------------------------------------------------
# Launcher profile
# ---------------------------------------------------------------------------
Write-Step "Registering launcher profile '$ProfileName'"
$raw = [IO.File]::ReadAllText($profilesPath)
$json = $raw | ConvertFrom-Json
if (-not $json.PSObject.Properties['profiles'] -or $null -eq $json.profiles) {
    $json | Add-Member -NotePropertyName profiles -NotePropertyValue ([pscustomobject]@{}) -Force
}
# Reuse an existing entry under our key, or one already carrying our name.
$key = $null
if ($json.profiles.PSObject.Properties[$ProfileKey]) {
    $key = $ProfileKey
} else {
    foreach ($property in $json.profiles.PSObject.Properties) {
        if ($property.Value.PSObject.Properties['name'] -and [string]$property.Value.name -ceq $ProfileName) {
            $key = $property.Name
            break
        }
    }
}
$now = (Get-Date).ToUniversalTime().ToString('yyyy-MM-ddTHH:mm:ss.fffZ')
if ($key) {
    $profile = $json.profiles.$key
    Write-Note "updating existing profile entry '$key'"
} else {
    $key = $ProfileKey
    $profile = [pscustomobject][ordered]@{ created = $now; icon = 'Furnace' }
    $json.profiles | Add-Member -NotePropertyName $key -NotePropertyValue $profile
    Write-Note "adding profile entry '$key'"
}
$desired = [ordered]@{
    name          = $ProfileName
    type          = 'custom'
    lastVersionId = $VersionId
    gameDir       = $GameDir
    javaArgs      = $JavaArgs
    lastUsed      = $now
}
foreach ($field in $desired.Keys) {
    $profile | Add-Member -NotePropertyName $field -NotePropertyValue $desired[$field] -Force
}
$newText = $json | ConvertTo-Json -Depth 64
$null = $newText | ConvertFrom-Json   # never write something the launcher cannot parse

if ($PSCmdlet.ShouldProcess($profilesPath, "Add/update profile '$ProfileName'")) {
    $backup = "$profilesPath.bak-rtx-$((Get-Date).ToString('yyyyMMdd-HHmmss'))"
    Copy-Item -LiteralPath $profilesPath -Destination $backup
    Write-Note "backup: $backup"
    Write-Utf8NoBomAtomic -Path $profilesPath -Content $newText
    Write-Note "profile '$ProfileName' -> $VersionId, gameDir $GameDir, javaArgs '$JavaArgs'"
}

Write-Step 'Done'
Write-Note "Mods copied: $($copied.Count) (+ $InstalledJarName); skipped: $($skipped.Count)"
Write-Note "Open the Minecraft Launcher, pick '$ProfileName', and press Play."
Write-Note "Your normal profile and $SourceMcDir\mods were not changed."
