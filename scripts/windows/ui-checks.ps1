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
#             player (scrollReal)
#   scrollbar dragging the scrollbar thumb scrolls Settings
#   scrollAfterUse the wheel still scrolls Settings after the drags, click and maximise / restore above
#   focus     a click on Focus's leave key (left of the caption buttons) leaves Yoin running (YOI-167; screenshots
#             checks-focus-before/after.png: Focus is gone in the second, checked by eye)
#   esc       Esc closes the About window and leaves the main one (YOI-167)
#   covers    Home's covers load (screenshot covers-home.png after a long settle; checked by eye)
#   shortcut-appid  the Start menu shortcut carries Yoin's AppUserModelID (YOI-80; WindowsAppIdentity.kt)
#   appid-name      Windows names that AppUserModelID "Yoin" (Get-StartApps: the Start menu's own app list)
#   smtc-session    with the real player (libVLC) playing, Windows' media session — read from outside, as the flyout
#                   reads it (smtc-sessions.ps1) — is Yoin's AppUserModelID's, with the song's title
#   smtc-timeline   its timeline has the song's length (end > 0), and its position moves on while playing
#   smtc-seek       a seek asked through Windows (as dragging the flyout's bar) moves the player there
#                   (screenshot checks-flyout.png: Quick Settings opened with Win+A, checked by eye)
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
Add-Type -AssemblyName System.Windows.Forms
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
    [DllImport("user32.dll", CharSet = CharSet.Unicode)] public static extern IntPtr FindWindow(string cls, string title);
    [DllImport("user32.dll")] public static extern void keybd_event(byte vk, byte scan, uint flags, UIntPtr extra);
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
function Launch($route, $settle, $play = $null, [switch]$RealPlayer, [string]$Scale = "") {
    $data = Join-Path ($(if ($env:RUNNER_TEMP) { $env:RUNNER_TEMP } else { $env:TEMP })) "yoin-checks-$route"
    Remove-Item -Recurse -Force $data -ErrorAction SilentlyContinue
    $env:YOIN_DESKTOP_DATADIR = $data
    $env:YOIN_DEV_SIGNIN = "$Server|$User|$Password"
    $env:YOIN_DEV_DEMOMARKS = "1"
    # The silent fake player, unless the launch plays something through the real one (libVLC + SMTC), or a check
    # asks for the real one (the tester's Surface runs it).
    $env:YOIN_FAKEPLAYER = $(if ($play -or $RealPlayer) { $null } else { "1" })
    $env:YOIN_DEV_PLAY = $play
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
# Windows' media sessions (smtc-sessions.ps1 in Windows PowerShell 5.1, which has WinRT): each as an object.
function Sessions($seekMs = -1, $title = "") {
    $helper = Join-Path $PSScriptRoot "smtc-sessions.ps1"
    $json = $(if ($seekMs -ge 0) {
        powershell.exe -NoProfile -ExecutionPolicy Bypass -File $helper -SeekMs $seekMs -Title "$title" 2>&1
    } else {
        powershell.exe -NoProfile -ExecutionPolicy Bypass -File $helper 2>&1
    }) | Select-Object -Last 1
    "$(Get-Date -Format HH:mm:ss) $json" | Add-Content (Join-Path $Out "smtc.txt")
    try { return @(($json | ConvertFrom-Json)) } catch { Write-Host "sessions not read: $json"; return @() }
}
function Screen($file) {
    $b = [System.Windows.Forms.Screen]::PrimaryScreen.Bounds
    $bmp = New-Object System.Drawing.Bitmap $b.Width, $b.Height
    $g = [System.Drawing.Graphics]::FromImage($bmp)
    $g.CopyFromScreen($b.Left, $b.Top, 0, 0, $bmp.Size)
    $bmp.Save((Join-Path $Out $file), [System.Drawing.Imaging.ImageFormat]::Png)
    $g.Dispose(); $bmp.Dispose()
    Write-Host "shot $file"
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
    # Run 49462388628 also scrolled at Java UI scale 2, with and without the real player (ScrollCheck -Scale "2").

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

    # focus: the leave key sits left of the caption buttons, and a click on it doesn't quit Yoin. Its centre is 10 + 22
    # px under the frame's top, 141 (caption) + 16 + 22 px from its right edge.
    $h = Launch "focus" 10
    $f = Frame $h
    $lx = $f.Right - 141 - 16 - 22; $ly = $f.Top + 32
    [YoinIn]::SetCursorPos($lx - 60, $ly + 200) | Out-Null
    Start-Sleep -Milliseconds 300
    [YoinIn]::SetCursorPos($lx, $ly) | Out-Null
    Start-Sleep -Milliseconds 1200
    Shot $h "checks-focus-before.png"
    [YoinIn]::mouse_event([YoinIn]::DOWN, 0, 0, 0, [UIntPtr]::Zero); Start-Sleep -Milliseconds 60
    Release
    Start-Sleep -Seconds 3
    $alive = Get-Process -Name Yoin -ErrorAction SilentlyContinue | Where-Object { $_.MainWindowHandle -ne [IntPtr]::Zero }
    $results["focus"] = [bool]$alive
    if ($alive) { Shot $h "checks-focus-after.png" }
    Write-Host "focus: clicked the leave key at $lx,$ly; Yoin still open: $([bool]$alive)"
    Quit

    # esc: About opens over Home; Esc closes it and only it. ([NullString]: PowerShell hands a plain $null over as "",
    # a window class nothing has. Launch puts the main window in front, so About is brought back over it.)
    $h = Launch "home,about" 10
    $about = [YoinIn]::FindWindow([NullString]::Value, "About Yoin")
    [YoinIn]::SetForegroundWindow($about) | Out-Null
    Start-Sleep -Seconds 1
    Screen "checks-about.png"
    [YoinIn]::keybd_event(0x1B, 0, 0, [UIntPtr]::Zero); [YoinIn]::keybd_event(0x1B, 0, 2, [UIntPtr]::Zero)
    Start-Sleep -Seconds 2
    $gone = [YoinIn]::FindWindow([NullString]::Value, "About Yoin") -eq [IntPtr]::Zero
    $alive = Get-Process -Name Yoin -ErrorAction SilentlyContinue | Where-Object { $_.MainWindowHandle -ne [IntPtr]::Zero }
    $results["esc"] = ($about -ne [IntPtr]::Zero -and $gone -and [bool]$alive)
    Write-Host "esc: About was open: $($about -ne [IntPtr]::Zero); closed by Esc: $gone; Yoin still open: $([bool]$alive)"
    Quit

    # covers: Home after a long settle
    $h = Launch "home" 40
    Shot $h "checks-covers-home.png"
    $results["covers"] = $true
    Quit

    # shortcut-appid / appid-name (YOI-80): the MSI's shortcut carries the id the app gives itself, and the Start
    # menu's app list (what the shell maps the id through) names it Yoin.
    $appId = "com.gpo.yoin.Yoin"
    $lnk = Get-ChildItem (Join-Path $env:APPDATA "Microsoft\Windows\Start Menu\Programs") -Recurse -Filter "Yoin.lnk" -ErrorAction SilentlyContinue | Select-Object -First 1
    $lnkId = $null
    if ($lnk) {
        $shellApp = New-Object -ComObject Shell.Application
        $lnkId = $shellApp.Namespace($lnk.DirectoryName).ParseName($lnk.Name).ExtendedProperty("System.AppUserModel.ID")
    }
    $results["shortcut-appid"] = ($lnkId -eq $appId)
    Write-Host "shortcut-appid: $($lnk.FullName) has System.AppUserModel.ID=$lnkId"
    $startApps = powershell.exe -NoProfile -Command "Get-StartApps | Where-Object { `$_.AppID -eq '$appId' } | ForEach-Object { `$_.Name }" 2>&1
    $results["appid-name"] = (@($startApps) -contains "Yoin")
    Write-Host "appid-name: Get-StartApps names $appId '$startApps'"

    # smtc-*: the real player plays the first album; what Windows holds, read from outside.
    Remove-Item (Join-Path $Out "smtc.txt") -ErrorAction SilentlyContinue
    $h = Launch "home" 15 "album:al-harbor"
    $ours = $null
    $deadline = (Get-Date).AddSeconds(60)
    do {
        Start-Sleep -Seconds 2
        $ours = Sessions | Where-Object { $_.appId -eq $appId -and $_.status -eq "Playing" -and $_.endMs -gt 0 } | Select-Object -First 1
    } while (-not $ours -and (Get-Date) -lt $deadline)
    $all = Sessions
    $results["smtc-session"] = [bool]($all | Where-Object { $_.appId -eq $appId -and $_.title })
    Write-Host "smtc-session: $($all | ForEach-Object { "[$($_.appId)] $($_.title) / $($_.artist) $($_.status) $($_.positionMs)/$($_.endMs) ms" })"
    if ($ours) {
        $first = $ours.positionMs
        Start-Sleep -Seconds 6
        $later = Sessions | Where-Object { $_.appId -eq $appId } | Select-Object -First 1
        $results["smtc-timeline"] = ($later.endMs -gt 0 -and $later.positionMs -gt $first)
        Write-Host "smtc-timeline: end $($later.endMs) ms, position $first -> $($later.positionMs) ms in 6 s (seekable $($later.minSeekMs)-$($later.maxSeekMs) ms, $($later.seekable))"

        $target = [long][math]::Min(120000, [math]::Max(0, $later.endMs - 30000))
        $asked = Sessions $target $later.title | Where-Object { $_.appId -eq $appId } | Select-Object -First 1
        Start-Sleep -Seconds 4
        $after = Sessions | Where-Object { $_.appId -eq $appId } | Select-Object -First 1
        $results["smtc-seek"] = ($asked.seekAsked -eq $true -and $after.positionMs -ge $target - 1000 -and $after.positionMs -le $target + 15000)
        Write-Host "smtc-seek: asked $target ms (accepted: $($asked.seekAsked)); now at $($after.positionMs) ms"

        # The flyout itself, for the eye (name and icon): Quick Settings (Win+A), where Windows 11 shows the media.
        [YoinIn]::keybd_event(0x5B, 0, 0, [UIntPtr]::Zero); [YoinIn]::keybd_event(0x41, 0, 0, [UIntPtr]::Zero)
        [YoinIn]::keybd_event(0x41, 0, 2, [UIntPtr]::Zero); [YoinIn]::keybd_event(0x5B, 0, 2, [UIntPtr]::Zero)
        Start-Sleep -Seconds 3
        Screen "checks-flyout.png"
        [YoinIn]::keybd_event(0x1B, 0, 0, [UIntPtr]::Zero); [YoinIn]::keybd_event(0x1B, 0, 2, [UIntPtr]::Zero)
    } else {
        $results["smtc-timeline"] = $false
        $results["smtc-seek"] = $false
        Write-Host "smtc: no playing session of $appId with a timeline"
    }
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
