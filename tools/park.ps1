param([switch]$Main)
# Moves the dev test client's window to the secondary monitor (default) without
# taking focus, or fullscreen onto the main monitor with focus when -Main is given.
Add-Type -AssemblyName System.Windows.Forms
Add-Type @"
using System; using System.Text; using System.Runtime.InteropServices;
public class Pk { public delegate bool CB(IntPtr h, IntPtr l);
[DllImport("user32.dll")] public static extern bool EnumWindows(CB cb, IntPtr l);
[DllImport("user32.dll")] public static extern uint GetWindowThreadProcessId(IntPtr h, out uint pid);
[DllImport("user32.dll")] public static extern int GetClassName(IntPtr h, StringBuilder s, int n);
[DllImport("user32.dll")] public static extern bool IsWindowVisible(IntPtr h);
[DllImport("user32.dll")] public static extern bool SetProcessDPIAware();
[DllImport("user32.dll")] public static extern int GetWindowLong(IntPtr h, int i);
[DllImport("user32.dll")] public static extern int SetWindowLong(IntPtr h, int i, int v);
[DllImport("user32.dll")] public static extern bool SetWindowPos(IntPtr h, IntPtr a, int x, int y, int w, int hh, uint f);
[DllImport("user32.dll")] public static extern bool SetForegroundWindow(IntPtr h);
[DllImport("user32.dll")] public static extern IntPtr GetForegroundWindow();
public static IntPtr Find(uint pid){ IntPtr f=IntPtr.Zero; EnumWindows((h,l)=>{ uint p; GetWindowThreadProcessId(h,out p); if(p==pid && IsWindowVisible(h)){ var c=new StringBuilder(64); GetClassName(h,c,64); if(c.ToString()=="SDL_app"){ f=h; return false; } } return true; },IntPtr.Zero); return f; } }
"@
[Pk]::SetProcessDPIAware() | Out-Null
$prev = [Pk]::GetForegroundWindow()
for ($i = 0; $i -lt 480; $i++) {
  $p = Get-CimInstance Win32_Process -Filter "Name like 'java%'" | Where-Object { $_.CommandLine -match 'DevLaunch' } | Select-Object -First 1
  if ($p) { $h = [Pk]::Find([uint32]$p.ProcessId); if ($h -ne [IntPtr]::Zero) { break } }
  Start-Sleep -Milliseconds 250
}
if (-not $h -or $h -eq [IntPtr]::Zero) { "no window"; exit 1 }
Start-Sleep -Milliseconds 500
$screens = [System.Windows.Forms.Screen]::AllScreens
$scr = if ($Main) { $screens | Where-Object { $_.Primary } | Select-Object -First 1 } else { $screens | Where-Object { -not $_.Primary } | Select-Object -First 1 }
if (-not $scr) { $scr = $screens | Select-Object -First 1 }
$b = $scr.Bounds
$style = [Pk]::GetWindowLong($h, -16); [Pk]::SetWindowLong($h, -16, ($style -band (-bnot 0x00CF0000))) | Out-Null
$flags = 0x0020 -bor 0x0040; if (-not $Main) { $flags = $flags -bor 0x0010 }
[Pk]::SetWindowPos($h, [IntPtr]::Zero, $b.X, $b.Y, $b.Width, $b.Height, $flags) | Out-Null
if ($Main) { [Pk]::SetForegroundWindow($h) | Out-Null } elseif ($prev -ne [IntPtr]::Zero) { [Pk]::SetForegroundWindow($prev) | Out-Null }
"placed on $($scr.DeviceName) $($b.Width)x$($b.Height)"
