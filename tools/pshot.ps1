param([string]$out)
# Captures the dev client's window contents with PrintWindow, without needing focus
# and without grabbing anything else on screen.
Add-Type -AssemblyName System.Drawing
Add-Type @"
using System; using System.Text; using System.Runtime.InteropServices;
public class Ps { public delegate bool CB(IntPtr h, IntPtr l);
[StructLayout(LayoutKind.Sequential)] public struct R { public int L,T,Rr,B; }
[DllImport("user32.dll")] public static extern bool EnumWindows(CB cb, IntPtr l);
[DllImport("user32.dll")] public static extern uint GetWindowThreadProcessId(IntPtr h, out uint pid);
[DllImport("user32.dll")] public static extern int GetClassName(IntPtr h, StringBuilder s, int n);
[DllImport("user32.dll")] public static extern bool IsWindowVisible(IntPtr h);
[DllImport("user32.dll")] public static extern bool GetClientRect(IntPtr h, out R r);
[DllImport("user32.dll")] public static extern bool PrintWindow(IntPtr h, IntPtr hdc, uint f);
[DllImport("user32.dll")] public static extern bool SetProcessDPIAware();
public static IntPtr Find(uint pid){ IntPtr f=IntPtr.Zero; EnumWindows((h,l)=>{ uint p; GetWindowThreadProcessId(h,out p); if(p==pid && IsWindowVisible(h)){ var c=new StringBuilder(64); GetClassName(h,c,64); if(c.ToString()=="SDL_app"){ f=h; return false; } } return true; },IntPtr.Zero); return f; } }
"@
[Ps]::SetProcessDPIAware() | Out-Null
$p = Get-CimInstance Win32_Process -Filter "Name like 'java%'" | Where-Object { $_.CommandLine -match 'DevLaunch' } | Select-Object -First 1
if (-not $p) { "no client"; exit 1 }
$h = [Ps]::Find([uint32]$p.ProcessId); if ($h -eq [IntPtr]::Zero) { "no window"; exit 1 }
$r = New-Object Ps+R; [Ps]::GetClientRect($h, [ref]$r) | Out-Null
$w = $r.Rr; $hh = $r.B
$bmp = New-Object System.Drawing.Bitmap $w, $hh
$g = [System.Drawing.Graphics]::FromImage($bmp); $hdc = $g.GetHdc()
[Ps]::PrintWindow($h, $hdc, 3) | Out-Null
$g.ReleaseHdc($hdc); $g.Dispose()
$small = New-Object System.Drawing.Bitmap $bmp, ([int]($w/2)), ([int]($hh/2))
$small.Save($out, [System.Drawing.Imaging.ImageFormat]::Png); "saved $w x $hh"
