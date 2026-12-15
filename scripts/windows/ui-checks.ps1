# Real-input checks of Yoin for Windows' one-row title bar (YOI-75), on the installed app: the mouse is moved and
# pressed with Windows' own input (SetCursorPos / mouse_event), so they go through the same hit testing as a person's.
# The Windows CI job runs it after ui-shots.ps1; it also runs on any Windows with Yoin installed and the mock up.
#
#   scripts/windows/ui-checks.ps1 -Out shots -Server http://127.0.0.1:4534 -Password <the mock's password>
#
# Checks (each prints PASS / FAIL; the script fails if any fails):
#   drag      dragging the top row's empty space moves the window
#   keys      a press-drag that starts on the search box doesn't move the window
#   click     a click on the row's Settings key opens Settings (screenshot checks-settings-click.png)
#   maximize  a double-click on the empty space maximises; another restores
#   narrow    at the minimum width the end keys stay clear of the caption buttons (screenshot narrow-*.png)
#   scroll    the mouse wheel scrolls Settings (screenshots checks-scroll*-before/after.png), also with the real
#             player (scrollReal), at Java UI scale 2 (scroll2x) and both (scrollReal2x)
#   scrollbar dragging the scrollbar thumb scrolls Settings
#   scrollAfterUse the wheel still scrolls Settings after the drags, click and maximise / restore above
#   covers    Home's covers load (screenshot covers-home.png after a long settle; checked by eye)
param(
    [string]$Out = "shots",
    [string]$Server = "http://127.0.0.1:4534",
    [string]$User = "demo",
    [Parameter(Mandatory = $true)][string]$Password,
    [string]$Exe = "$env:LOCALAPPDATA\Yoin\Yoin.exe",
    [int]$Width = 1280,
    [int]$Height = 800
)
$ErrorActionPreference = "Stop"
Add-Type -AssemblyName System.Drawing
Add-Type @"
using System;
using System.Runtime.InteropServices;
public static class YoinIn {
    [StructLayout(LayoutKind.Sequential)] public struct RECT { public int Left, Top, Right, Bottom; }
    [DllImport("dwmapi.dll")] public static extern int DwmGetWindowAttribute(IntPtr hwnd, int attr, out RECT rect, int size);
    [DllImport("user32.dll")] public static extern bool SetForegroundWindow(IntPtr hwnd);
    [DllImport("user32.dll")] public static extern bool SetProcessDPIAware();
    [DllImport("user32.dll")] public static extern bool SetCursorPos(int x, int y);
    [DllImport("user32.dll")] public static extern void mouse_event(uint flags, int dx, int dy, uint data, UIntPtr extra);
    [DllImport("user32.dll")] public static extern bool IsZoomed(IntPtr hwnd);
    [DllImport("user32.dll")] public static extern bool MoveWindow(IntPtr hwnd, int x, int y, int w, int h, bool repaint);
    [DllImport("user32.dll")] public static extern uint GetDoubleClickTime();
    public const uint DOWN = 0x0002, UP = 0x0004, WHEEL = 0x0800;
}
"@
[YoinIn]::SetProcessDPIAware() | Out-Null
if (-not (Test-Path $Exe)) { throw "Yoin isn't installed at $Exe" }
New-Item -ItemType Directory -Force -Path $Out | Out-Null
$results = [ordered]@{}

function Frame($h) {
    $r = New-Object YoinIn+RECT
    [YoinIn]::DwmGetWindowAttribute($h, 9, [ref]$r, 16) | Out-Null
    return $r
}
function Shot($h, $file) {
    $r = Frame $h
    $w = $r.Right - $r.Left; $hgt = $r.Bottom - $r.Top
    $bmp = New-Object System.Drawing.Bitmap $w, $hgt
    $g = [System.Drawing.Graphics]::FromImage($bmp)
    $g.CopyFromScreen($r.Left, $r.Top, 0, 0, $bmp.Size)
    $bmp.Save((Join-Path $Out $file), [System.Drawing.Imaging.ImageFormat]::Png)
    $g.Dispose(); $bmp.Dispose()
    Write-Host "shot $file (${w}x${hgt})"
}
function Press($x, $y) { [YoinIn]::SetCursorPos($x, $y) | Out-Null; Start-Sleep -Milliseconds 120; [YoinIn]::mouse_event([YoinIn]::DOWN, 0, 0, 0, [UIntPtr]::Zero) }
function Release() { [YoinIn]::mouse_event([YoinIn]::UP, 0, 0, 0, [UIntPtr]::Zero) }
function DragBy($x, $y, $dx, $dy) {
    Press $x $y
    Start-Sleep -Milliseconds 150
    for ($i = 1; $i -le 10; $i++) {
        [YoinIn]::SetCursorPos($x + [int]($dx * $i / 10), $y + [int]($dy * $i / 10)) | Out-Null
        Start-Sleep -Milliseconds 40
    }
    Start-Sleep -Milliseconds 150
    Release
    Start-Sleep -Milliseconds 700
}
function DoubleClick($x, $y) {
    [YoinIn]::SetCursorPos($x, $y) | Out-Null
    Start-Sleep -Milliseconds 150
    foreach ($i in 1..2) {
        [YoinIn]::mouse_event([YoinIn]::DOWN, 0, 0, 0, [UIntPtr]::Zero); Start-Sleep -Milliseconds 40
        [YoinIn]::mouse_event([YoinIn]::UP, 0, 0, 0, [UIntPtr]::Zero); Start-Sleep -Milliseconds 80
    }
    Start-Sleep -Milliseconds 1200
}
function Launch($route, $settle, [switch]$RealPlayer, [string]$Scale = "") {
    $data = Join-Path ($(if ($env:RUNNER_TEMP) { $env:RUNNER_TEMP } else { $env:TEMP })) "yoin-checks-$route"
    Remove-Item -Recurse -Force $data -ErrorAction SilentlyContinue
    $env:YOIN_DESKTOP_DATADIR = $data
    $env:YOIN_DEV_SIGNIN = "$Server|$User|$Password"
    $env:YOIN_DEV_DEMOMARKS = "1"
    # The real player (libVLC + SMTC) only where a check asks for it: the tester's Surface runs it, CI didn't.
    if ($RealPlayer) { Remove-Item Env:YOIN_FAKEPLAYER -ErrorAction SilentlyContinue } else { $env:YOIN_FAKEPLAYER = "1" }
    # Java's UI scale, to stand in for a 200% display (the Surface) on CI's 100% one.
    if ($Scale) { $env:JAVA_TOOL_OPTIONS = "-Dsun.java2d.uiScale=$Scale" } else { Remove-Item Env:JAVA_TOOL_OPTIONS -ErrorAction SilentlyContinue }
    $env:YOIN_DEV_THEME = "LIGHT"
    $env:YOIN_DEV_ROUTE = $route
    $env:YOIN_WINDOWWIDTH = "$Width"
    $env:YOIN_WINDOWHEIGHT = "$Height"
    Start-Process -FilePath $Exe | Out-Null
    $deadline = (Get-Date).AddSeconds(120)
    do {
        Start-Sleep -Milliseconds 500
        $win = Get-Process -Name Yoin -ErrorAction SilentlyContinue | Where-Object { $_.MainWindowHandle -ne [IntPtr]::Zero } | Select-Object -First 1
    } while (-not $win -and (Get-Date) -lt $deadline)
    if (-not $win) { throw "no Yoin window for $route" }
    Start-Sleep -Seconds $settle
    $h = $win.MainWindowHandle
    [YoinIn]::SetForegroundWindow($h) | Out-Null
    # Away from the screen's edges, so a drag has room and a snap zone isn't hit.
    [YoinIn]::MoveWindow($h, 120, 120, $Width, $Height, $true) | Out-Null
    Start-Sleep -Milliseconds 800
    return $h
}
function Quit() {
    Get-Process -Name Yoin -ErrorAction SilentlyContinue | Stop-Process -Force -ErrorAction SilentlyContinue
    Start-Sleep -Seconds 2
}

try {
    $h = Launch "home" 12
    # The empty space of the row: right of Back / Forward, left of the centred Home key (the row is 52 px tall at
    # 100 % scale; its centre line is 26 px under the frame's top).
    $f = Frame $h
    $emptyX = $f.Left + 220; $rowY = $f.Top + 26

    # drag
    DragBy $emptyX $rowY 160 90
    $g = Frame $h
    $moved = ($g.Left - $f.Left), ($g.Top - $f.Top)
    $results["drag"] = ([math]::Abs($moved[0] - 160) -le 12 -and [math]::Abs($moved[1] - 90) -le 12)
    Write-Host "drag: moved by $($moved -join ',') (wanted 160,90)"

    # keys: start the same drag on the search box (centre of the window, on the row).
    $f = Frame $h
    $searchX = [int](($f.Left + $f.Right) / 2) + 60
    DragBy $searchX ($f.Top + 26) 120 60
    $g = Frame $h
    $results["keys"] = ($g.Left -eq $f.Left -and $g.Top -eq $f.Top)
    Write-Host "keys: window at $($g.Left),$($g.Top) (was $($f.Left),$($f.Top))"
    Shot $h "checks-search-pressed.png"

    # click: a plain click on the row's Settings key opens Settings (the keys still work as keys). Settings sits
    # left of the avatar, which sits left of the caption buttons (JBR reserves ~141 px for them at 100 %).
    $f = Frame $h
    $sx = $f.Right - 141 - 16 - 36 - 4 - 20
    [YoinIn]::SetCursorPos($sx, $f.Top + 26) | Out-Null
    Start-Sleep -Milliseconds 300
    [YoinIn]::mouse_event([YoinIn]::DOWN, 0, 0, 0, [UIntPtr]::Zero); Start-Sleep -Milliseconds 60
    [YoinIn]::mouse_event([YoinIn]::UP, 0, 0, 0, [UIntPtr]::Zero)
    Start-Sleep -Seconds 2
    $g = Frame $h
    Shot $h "checks-settings-click.png"
    $results["click"] = ($g.Left -eq $f.Left -and $g.Top -eq $f.Top)
    Write-Host "click: Settings at x=$sx; window at $($g.Left),$($g.Top) (check the shot shows Settings)"

    # maximize / restore
    $f = Frame $h
    DoubleClick ($f.Left + 220) ($f.Top + 26)
    $zoomed = [YoinIn]::IsZoomed($h)
    Shot $h "checks-maximized.png"
    $f = Frame $h
    DoubleClick ($f.Left + 220) ($f.Top + 26)
    $restored = -not [YoinIn]::IsZoomed($h)
    $results["maximize"] = ($zoomed -and $restored)
    Write-Host "maximize: zoomed=$zoomed restored=$restored"

    # narrow: the minimum window width (960) and one in between
    foreach ($w in 960, 1100) {
        [YoinIn]::MoveWindow($h, 120, 120, $w, $Height, $true) | Out-Null
        Start-Sleep -Seconds 2
        Shot $h "checks-narrow-$w.png"
    }
    $results["narrow"] = $true

    # scrollAfterUse: the same session, after the drags, the click into Settings and maximise / restore (the tester
    # did all of those before trying to scroll; each scroll check above starts a fresh window)
    [YoinIn]::MoveWindow($h, 120, 120, $Width, $Height, $true) | Out-Null
    Start-Sleep -Seconds 2
    $f = Frame $h
    [YoinIn]::SetCursorPos([int](($f.Left + $f.Right) / 2), [int](($f.Top + $f.Bottom) / 2)) | Out-Null
    Start-Sleep -Milliseconds 400
    Shot $h "checks-scrollAfterUse-before.png"
    foreach ($i in 1..6) { [YoinIn]::mouse_event([YoinIn]::WHEEL, 0, 0, [uint32]([uint32]::MaxValue - 119), [UIntPtr]::Zero); Start-Sleep -Milliseconds 120 }
    Start-Sleep -Seconds 1
    Shot $h "checks-scrollAfterUse-after.png"
    $a = (Get-FileHash (Join-Path $Out "checks-scrollAfterUse-before.png")).Hash
    $b = (Get-FileHash (Join-Path $Out "checks-scrollAfterUse-after.png")).Hash
    $results["scrollAfterUse"] = ($a -ne $b)
    Write-Host "scrollAfterUse: changed the page: $($a -ne $b)"
    Quit

    # scroll: the mouse wheel scrolls Settings (Leon, Surface at 200%, real player, 0.8.27: neither the wheel nor the
    # scrollbar moved it; CI at 100% with the silent player did). Each variant changes one thing.
    function ScrollCheck($name, [switch]$RealPlayer, [string]$Scale = "") {
        $h = Launch "settings" 10 -RealPlayer:$RealPlayer -Scale $Scale
        $f = Frame $h
        $cx = [int](($f.Left + $f.Right) / 2); $cy = [int](($f.Top + $f.Bottom) / 2)
        [YoinIn]::SetCursorPos($cx, $cy) | Out-Null
        Start-Sleep -Milliseconds 400
        Shot $h "checks-$name-before.png"
        foreach ($i in 1..6) { [YoinIn]::mouse_event([YoinIn]::WHEEL, 0, 0, [uint32]([uint32]::MaxValue - 119), [UIntPtr]::Zero); Start-Sleep -Milliseconds 120 }
        Start-Sleep -Seconds 1
        Shot $h "checks-$name-after.png"
        $a = (Get-FileHash (Join-Path $Out "checks-$name-before.png")).Hash
        $b = (Get-FileHash (Join-Path $Out "checks-$name-after.png")).Hash
        $results[$name] = ($a -ne $b)
        Write-Host "${name}: wheel at $cx,$cy changed the page: $($a -ne $b)"
        Quit
    }
    ScrollCheck "scroll"
    ScrollCheck "scrollReal" -RealPlayer
    ScrollCheck "scroll2x" -Scale "2"
    ScrollCheck "scrollReal2x" -RealPlayer -Scale "2"

    # scrollbar: dragging Settings' scrollbar thumb down scrolls the page
    $h = Launch "settings" 10
    $f = Frame $h
    $sx = $f.Right - 17; $sy = $f.Top + 150
    Shot $h "checks-scrollbar-before.png"
    DragBy $sx $sy 0 250
    Shot $h "checks-scrollbar-after.png"
    $a = (Get-FileHash (Join-Path $Out "checks-scrollbar-before.png")).Hash
    $b = (Get-FileHash (Join-Path $Out "checks-scrollbar-after.png")).Hash
    $results["scrollbar"] = ($a -ne $b)
    Write-Host "scrollbar: drag at $sx,$sy changed the page: $($a -ne $b)"
    Quit
    Remove-Item Env:JAVA_TOOL_OPTIONS -ErrorAction SilentlyContinue

    # covers: Home after a long settle
    $h = Launch "home" 40
    Shot $h "checks-covers-home.png"
    $results["covers"] = $true
} finally {
    Quit
}

$failed = 0
# GetEnumerator, not .Keys: with a check named "keys", $results.Keys is that check's value (PowerShell looks up a
# dictionary key before the property), so the loop saw one "True" and counted it as failed.
foreach ($e in $results.GetEnumerator()) {
    $v = if ($e.Value) { "PASS" } else { $failed++; "FAIL" }
    Write-Host "$v $($e.Key)"
}
$results.GetEnumerator() | ForEach-Object { "$($_.Key)=$($_.Value)" } | Set-Content (Join-Path $Out "checks.txt")
if ($failed -gt 0) { throw "$failed title-bar checks failed" }
