# Runs Gradle, and runs it again when the failure was a download: Forge's server refuses requests when many builds ask at once.
$arguments = $args
$log = Join-Path $env:RUNNER_TEMP 'gradle.log'
foreach ($try in 1..4) {
    $extra = if ($try -gt 1) { '--refresh-dependencies' } else { '--console=plain' }
    # No daemon: ForgeGradle 6 fails when a second run reuses it.
    & "$env:GITHUB_WORKSPACE\gradlew.bat" --no-daemon $extra @arguments 2>&1 | Tee-Object -FilePath $log
    $code = $LASTEXITCODE
    if ($code -eq 0) { exit 0 }
    if (-not (Select-String -Path $log -Quiet -Pattern 'Could not (find|resolve|GET|download)', 'timed out', 'Returned (403|404|429|5\d\d)', 'Connection reset')) { exit $code }
    Write-Output "::warning::A download failed (try $try of 4)."
    Start-Sleep -Seconds (45 * $try)
}
exit $code
