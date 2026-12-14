# Screenshots of the installed Yoin for Windows, for reviewing the real window (title bar included) without a
# Windows PC at hand. The Windows CI job runs it after installing the MSI it built; it also runs on any Windows
# with Yoin installed and the mock server up (scripts/mac/mock_subsonic_desktop.py).
#
#   scripts/windows/ui-shots.ps1 -Out shots -Server http://127.0.0.1:4534 -Password <the mock's password>
#
# Each shot is a fresh launch: an empty data folder, signed in to the mock server through the dev hook (secrets in
# memory only), the silent player, a fixed window size, one theme and one route (DevHooks: YOIN_DEV_THEME,
# YOIN_DEV_ROUTE). The capture is the window's frame as DWM draws it, title bar and border included.
param(
    [string]$Out = "shots",
    [string]$Server = "http://127.0.0.1:4534",
    [string]$User = "demo",
    [Parameter(Mandatory = $true)][string]$Password,
    [string]$Exe = "$env:LOCALAPPDATA\Yoin\Yoin.exe",
    [int]$Width = 1280,
    [int]$Height = 800,
    [int]$SettleSeconds = 12
)
$ErrorActionPreference = "Stop"
Add-Type -AssemblyName System.Drawing
Add-Type @"
using System;
using System.Runtime.InteropServices;
public static class YoinWin {
    [StructLayout(LayoutKind.Sequential)] public struct RECT { public int Left, Top, Right, Bottom; }
    [DllImport("dwmapi.dll")] public static extern int DwmGetWindowAttribute(IntPtr hwnd, int attr, out RECT rect, int size);
    [DllImport("user32.dll")] public static extern bool SetForegroundWindow(IntPtr hwnd);
    [DllImport("user32.dll")] public static extern bool SetProcessDPIAware();
}
"@
[YoinWin]::SetProcessDPIAware() | Out-Null
if (-not (Test-Path $Exe)) { throw "Yoin isn't installed at $Exe" }
New-Item -ItemType Directory -Force -Path $Out | Out-Null

$shots = @(
    @{ Name = "home";     Route = "home" },
    @{ Name = "library";  Route = "library" },
    @{ Name = "album";    Route = "album:al-harbor" },
    @{ Name = "settings"; Route = "settings" }
)
$failed = 0
foreach ($theme in @("LIGHT", "DARK")) {
    foreach ($s in $shots) {
        $name = "$($s.Name)-$($theme.ToLower())"
        $data = Join-Path $env:RUNNER_TEMP "yoin-shots-$name"
        if (-not $env:RUNNER_TEMP) { $data = Join-Path $env:TEMP "yoin-shots-$name" }
        Remove-Item -Recurse -Force $data -ErrorAction SilentlyContinue
        $env:YOIN_DESKTOP_DATADIR = $data
        $env:YOIN_DEV_SIGNIN = "$Server|$User|$Password"
        $env:YOIN_DEV_DEMOMARKS = "1"
        $env:YOIN_FAKEPLAYER = "1"
        $env:YOIN_DEV_THEME = $theme
        $env:YOIN_DEV_ROUTE = $s.Route
        $env:YOIN_WINDOWWIDTH = "$Width"
        $env:YOIN_WINDOWHEIGHT = "$Height"
        $p = Start-Process -FilePath $Exe -PassThru
        try {
            # A cold first start (Defender scanning the bundled DLLs, the JVM warming up) can take a while.
            $deadline = (Get-Date).AddSeconds(120)
            # The window can belong to another Yoin process than the one started (the launcher hands over), so look
            # for any Yoin process with a window.
            $win = $null
            do {
                Start-Sleep -Milliseconds 500
                $win = Get-Process -Name Yoin -ErrorAction SilentlyContinue | Where-Object { $_.MainWindowHandle -ne [IntPtr]::Zero } | Select-Object -First 1
            } while (-not $win -and (Get-Date) -lt $deadline)
            if (-not $win) {
                $p.Refresh()
                $state = if ($p.HasExited) { "exited with $($p.ExitCode)" } else { "still running" }
                Write-Warning "${name}: no window ($state)"
                Get-Process | Where-Object { $_.MainWindowTitle } | ForEach-Object { Write-Host "  window: $($_.ProcessName) '$($_.MainWindowTitle)'" }
                Get-ChildItem "$env:LOCALAPPDATA\Yoin" -Recurse -Depth 1 -ErrorAction SilentlyContinue | Select-Object -First 15 | ForEach-Object { Write-Host "  $($_.FullName)" }
                $failed++
                if ($failed -ge 2) { break }
                continue
            }
            Start-Sleep -Seconds $SettleSeconds
            $h = $win.MainWindowHandle
            [YoinWin]::SetForegroundWindow($h) | Out-Null
            Start-Sleep -Milliseconds 600
            $r = New-Object YoinWin+RECT
            # DWMWA_EXTENDED_FRAME_BOUNDS (9): the frame as drawn, without the invisible resize border.
            [YoinWin]::DwmGetWindowAttribute($h, 9, [ref]$r, 16) | Out-Null
            $w = $r.Right - $r.Left; $hgt = $r.Bottom - $r.Top
            $bmp = New-Object System.Drawing.Bitmap $w, $hgt
            $g = [System.Drawing.Graphics]::FromImage($bmp)
            $g.CopyFromScreen($r.Left, $r.Top, 0, 0, $bmp.Size)
            $file = Join-Path $Out "$name.png"
            $bmp.Save($file, [System.Drawing.Imaging.ImageFormat]::Png)
            $g.Dispose(); $bmp.Dispose()
            Write-Host "shot $file (${w}x${hgt})"
        } finally {
            Get-Process -Name Yoin -ErrorAction SilentlyContinue | Stop-Process -Force -ErrorAction SilentlyContinue
            if (-not $p.HasExited) { Stop-Process -Id $p.Id -Force -ErrorAction SilentlyContinue }
            Start-Sleep -Seconds 2
        }
    }
}
Copy-Item "$env:LOCALAPPDATA\Yoin\Logs\yoin.log" (Join-Path $Out "yoin.log") -ErrorAction SilentlyContinue
if ($failed -gt 0) { throw "$failed shots had no window" }
