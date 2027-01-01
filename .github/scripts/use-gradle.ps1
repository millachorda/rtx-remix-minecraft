# Chooses the Java and Gradle that one Minecraft target needs: the wrapper's Gradle 8.11.1 is not right for all of them.
param([Parameter(Mandatory)][string]$MinecraftVersion, [Parameter(Mandatory)][string]$ModLoader)
$ErrorActionPreference = 'Stop'
$java, $gradle, $sum = if ($MinecraftVersion -match '^26\.' -or ($MinecraftVersion -eq '1.21.11' -and $ModLoader -eq 'forge')) {
    25, '9.9.4', 'b2e9488498a2495d12f499d55c9a16fc48b1961ef051d384e13276e333de9f9b'
} elseif ($MinecraftVersion -match '^1\.21\.([5-9]|1[01])$') {
    21, '8.14', '61ad310d3c7d3e5da131b76bbf22b5a4c0786e9d892dae8c1658d4b484de3caa'
} else { 21, $null, $null }
$javaHome = [Environment]::GetEnvironmentVariable("JAVA_HOME_${java}_X64")
if (-not $javaHome) { throw "Java $java is not installed on this runner." }
"JAVA_HOME=$javaHome" | Out-File $env:GITHUB_ENV -Append -Encoding utf8
if ($gradle) {
    $file = Join-Path $PSScriptRoot '..\..\gradle\wrapper\gradle-wrapper.properties'
    (Get-Content $file) -replace 'gradle-[\d.]+-bin\.zip', "gradle-$gradle-bin.zip" -replace '^distributionSha256Sum=.*', "distributionSha256Sum=$sum" |
        Set-Content $file -Encoding ascii
}
Write-Output "Minecraft $MinecraftVersion $ModLoader`: Java $java, Gradle $(if ($gradle) { $gradle } else { 'from the wrapper' })"
