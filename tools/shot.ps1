param([string]$out)
# Captures the dev client's window (only when it is the foreground fullscreen window).
Add-Type -AssemblyName System.Drawing
Add-Type @"
using System; using System.Text; using System.Runtime.InteropServices;
public class Sh { [DllImport("user32.dll")] public static extern IntPtr GetForegroundWindow();
[DllImport("user32.dll")] public static extern uint GetWindowThreadProcessId(IntPtr h, out uint pid);
[DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr h, out R r);
[DllImport("user32.dll")] public static extern bool SetProcessDPIAware();
public struct R { public int L,T,Ri,B; } }
"@
[Sh]::SetProcessDPIAware() | Out-Null
$p = Get-CimInstance Win32_Process -Filter "Name like 'java%'" | Where-Object { $_.CommandLine -match 'DevLaunch' } | Select-Object -First 1
$fg = [Sh]::GetForegroundWindow(); $pid2 = 0; [Sh]::GetWindowThreadProcessId($fg, [ref]$pid2) | Out-Null
if (-not $p -or $pid2 -ne $p.ProcessId) { "game not in foreground; skipped"; exit 1 }
$r = New-Object Sh+R; [Sh]::GetWindowRect($fg, [ref]$r) | Out-Null
$w = $r.Ri - $r.L; $h = $r.B - $r.T
$bmp = New-Object System.Drawing.Bitmap $w, $h; $g = [System.Drawing.Graphics]::FromImage($bmp)
$g.CopyFromScreen($r.L, $r.T, 0, 0, $bmp.Size)
$small = New-Object System.Drawing.Bitmap $bmp, ([int]($w / 3)), ([int]($h / 3)); $small.Save($out); "$w x $h"
