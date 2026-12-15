# Windows' media sessions as the media flyout and the lock screen see them (Windows.Media.Control's
# GlobalSystemMediaTransportControlsSessionManager), as one line of JSON: each session's AppUserModelID, title,
# artist, playback status and timeline (ms). Read from outside the app, so it checks what Windows got, not what Yoin
# thinks it sent (YOI-80). Used by SystemMediaControlsTest and ui-checks.ps1.
#
#   powershell.exe -NoProfile -ExecutionPolicy Bypass -File scripts/windows/smtc-sessions.ps1
#   ... -SeekMs 61000 -Title "Night Ferry"     also asks that session to seek to 61 s, as dragging the flyout's bar does
#
# Windows PowerShell 5.1 (powershell.exe) only: PowerShell 7 has no WinRT projection.
param(
    [long]$SeekMs = -1,
    [string]$Title = ""
)
$ErrorActionPreference = "Stop"
Add-Type -AssemblyName System.Runtime.WindowsRuntime
$asTask = [System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {
    $_.Name -eq "AsTask" -and $_.GetParameters().Count -eq 1 -and $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1'
} | Select-Object -First 1
function Await($operation, [Type]$type) {
    $task = $asTask.MakeGenericMethod($type).Invoke($null, @($operation))
    if (-not $task.Wait(10000)) { throw "WinRT call timed out" }
    return $task.Result
}
$null = [Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager, Windows.Media.Control, ContentType = WindowsRuntime]
$manager = Await ([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager]::RequestAsync()) ([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager])
$sessions = @()
foreach ($s in $manager.GetSessions()) {
    $media = Await ($s.TryGetMediaPropertiesAsync()) ([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionMediaProperties])
    $seek = $null
    if ($SeekMs -ge 0 -and $media.Title -eq $Title) {
        $seek = Await ($s.TryChangePlaybackPositionAsync($SeekMs * 10000)) ([bool])
    }
    $t = $s.GetTimelineProperties()
    $p = $s.GetPlaybackInfo()
    $sessions += [pscustomobject]@{
        appId      = $s.SourceAppUserModelId
        title      = $media.Title
        artist     = $media.Artist
        status     = "$($p.PlaybackStatus)"
        seekable   = $p.Controls.IsPlaybackPositionEnabled
        startMs    = [long]$t.StartTime.TotalMilliseconds
        endMs      = [long]$t.EndTime.TotalMilliseconds
        positionMs = [long]$t.Position.TotalMilliseconds
        minSeekMs  = [long]$t.MinSeekTime.TotalMilliseconds
        maxSeekMs  = [long]$t.MaxSeekTime.TotalMilliseconds
        seekAsked  = $seek
    }
}
ConvertTo-Json -InputObject @($sessions) -Depth 3 -Compress
