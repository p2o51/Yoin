# Yoin for Windows (desktop, in progress)

`:desktopApp` also builds for Windows x64 (YOI-60). The UI is the Mac's Compose shell; playback is libVLC through
vlcj, and the package is an unsigned per-user MSI built in CI. The Mac stays the reference platform: everything Mac-only
falls back quietly on Windows instead of crashing.

## Player

| Layer | Where | What |
|---|---|---|
| Queue logic | `desktop/player/MacDesktopPlayer.kt` | the Mac's player, unchanged: queue, play modes, Play next / Add to queue, ReplayGain table, stream quality, skip-on-error, reconnect |
| Engine | `desktop/player/VlcPlayerNative.kt` | `MacPlayerNative` on libVLC: plays the part of the Mac's AVQueuePlayer engine (segment of URLs, in-place edits, `state`/`ended`/`looped`/`error` events) |
| Seam | `desktop/player/VlcBackend.kt` | `VlcBackend` (one libVLC media player, fakeable), `VlcThread` (the engine's thread, run by hand in tests), `VlcBundle` (the bundled folder) |
| vlcj | `desktop/player/VlcjBackend.kt` | `VlcjBackend`, `VlcLibrary` (finds the bundled libVLC first, then an installed VLC) |
| Player | `desktop/player/VlcDesktopPlayer.kt` | `DesktopPlayer` = `MacDesktopPlayer` over `VlcPlayerNative` |
| Factory | `desktop/player/DesktopPlayers.kt` | Mac → `MacDesktopPlayer` (Swift); Windows/Linux → `VlcDesktopPlayer`; else the silent fake |

Sharing the queue logic means both platforms keep one contract; `VlcDesktopPlayerTest` runs the Mac tests'
expectations against a fake libVLC (no native VLC needed), and `VlcSmokeTest` plays a real FLAC through the bundled
libVLC on the Windows CI runner (`-Pyoin.vlcDir=<folder>`; skipped elsewhere).

- Streams: Subsonic URLs (auth query parameters included) and local paths go to libVLC as they are. libVLC decodes
  Ogg, Opus, APE, WMA, WavPack and Musepack, so those stream as the file (`MacStreams.vlcPlayable`); only DSD is
  transcoded. Settings › Streaming quality caps work as on the Mac.
- ReplayGain: the same table as the Mac's (`ReplayGainRules`), applied as libVLC's volume (volume × gain, ≤ 1).
- Network: libVLC's error event has no reason. A stream that fails after it started, or ends ≥ 5 s before its length (a
  dropped HTTP stream), is a network failure → reconnect at the position. One that fails before it opens is probed (a
  HEAD of the server's root, not the stream): no answer → reconnect, an answer → skip the song.
- **Not gapless.** libVLC plays one media at a time; the next song opens when one ends (a short gap). Repeat one
  re-opens the song. A gapless engine would need libVLC 4's media list player or our own decoder.

## Self test

`Yoin.exe --selftest` (add `--audible` for the speakers at 20 %) checks the installed player without a window or an
account: it plays three bundled 3 s tones (FLAC, Opus, FLAC) and checks play, pause / resume, seek, next, previous,
jumping to a song, shuffle, repeat one, repeat all and the end of the queue. One PASS / FAIL line per check goes to
`%LOCALAPPDATA%\Yoin\Logs\selftest.txt` (and yoin.log); the exit code is 0 when all passed. The launcher has no console,
so read the file, e.g. `Start-Process -Wait -PassThru "$env:LOCALAPPDATA\Yoin\Yoin.exe" -ArgumentList
'--selftest'` then `Get-Content "$env:LOCALAPPDATA\Yoin\Logs\selftest.txt"`. CI runs the same check
(`VlcSmokeTest.theHeadlessSelfTestPasses`).

## Not on Windows (yet)

- **Now Playing / media keys**: no System Media Transport Controls yet; the `NowPlaying` calls do nothing.
- **Apple Music**: MusicKit is Mac-only. Settings shows no Add Apple Music on Windows (`DesktopOs.isMac`); an Apple
  Music song that reaches the player is skipped with a notice. The devices popover names Windows' sound settings
  (`ms-settings:sound`), not AirPlay.
- **Spotify**: Spotify Connect over the Web API works as on the Mac, but sign-in comes back through the `yoin://`
  URL scheme, which only the Mac app registers (Info.plist). On Windows the sign-in (and Google's for sync) can't
  finish until the MSI registers the scheme or the flow moves to a loopback redirect. Open Spotify launches the app through `spotify:`.
- **Menus**: none (51, YOI-75: Windows apps don't have a menu bar). Every command is a shortcut, a control in the
  window, or in Settings (About, licenses, Show Error Log at the bottom). Shortcuts use Ctrl instead of ⌘. Closing the
  main window quits (there is no Dock icon or app menu to come back from).
- **Title bar**: one row, as on the Mac (YOI-75): JBR's custom title bar (the MSI bundles the JetBrains Runtime) puts
  Back / Forward, Home + search, Settings and the avatar on the same line as Windows' own minimise / maximise / close.
  The row's empty space is the caption (drag, double-click maximise, Snap); its keys keep their presses
  (`TitleBar.kt` `titleKeys`). No icon or title is drawn. CI checks it with real mouse input
  (`scripts/windows/ui-checks.ps1`: drag, a press-drag on search, a click on Settings, double-click maximise, the
  narrowest window, covers), next to the light / dark screenshots (`ui-shots.ps1`).
- **Secrets**: DPAPI-encrypted files in `%APPDATA%\Yoin\secrets` (`DpapiSecretStore`) instead of the Keychain.
- **Folders**: data in `%APPDATA%\Yoin`, cache and logs in `%LOCALAPPDATA%\Yoin\{Cache,Logs}` (`DesktopOs`).

## Build

- `fetchVlc` downloads VLC 3.0.24 for win64 from videolan.org (SHA-256 pinned in `desktopApp/build.gradle.kts`),
  keeps libvlc/libvlccore, the audio plugins and VLC's COPYING.txt (≈ 49 MB unpacked), and puts
  them in the app's resources (`windows-x64/vlc`). It runs on Windows hosts only (or with `-Pyoin.vlcZip=<zip>`).
  No plugins cache (`vlc-cache-gen`'s plugins.dat): it records each plugin's modification time, the MSI install gives
  new ones, and libVLC then logs one "stale plugins cache" error per plugin and scans anyway. yoin.log says how long
  libVLC took to start (`libVLC ready in … ms`).
- `packageMsi` (Windows): app name Yoin, per-user install (`%LOCALAPPDATA%\Yoin`, no admin prompt), Start menu
  group and desktop shortcut, `desktopApp/icons/Yoin.ico`, a fixed upgrade UUID, MSI version `0.8.<build number>` so
  each build upgrades the last (the launcher's app version in `app\Yoin.cfg` is the same number; About says 0.8.0 (build n)). Unsigned: SmartScreen warns on first run.
- Mac-only tasks (`buildMacPlayer`, `copyMacPlayer`, `patchMacInfoPlist`, `signMacApp`) and `-Xdock:name` run on macOS
  only. The Mac app carries neither vlcj nor libVLC (vlcj is on the runtime classpath only off the Mac).
- CI: `.github/workflows/desktop-windows.yml` (pull requests touching `desktopApp/`, `shared/` or the build, and manual
  runs) runs the desktop and shared JVM tests with the libVLC smoke test and uploads the MSI as the `yoin-windows-msi`
  artifact (14 days). It is not part of the required CI gate.

## Licenses

- vlcj 4.12.1 is GPL-3.0-or-later (Caprica Software also sells a commercial license). Yoin is Apache-2.0, which
  GPLv3 code may be combined with, but the Windows build as distributed is then a combined work under GPLv3 terms
  (the corresponding source must be available — it is, in this public repository). The Mac app doesn't include vlcj.
- libVLC (libvlc, libvlccore, most plugins) is LGPL-2.1-or-later; some plugins are GPL-2.0-or-later. VLC's
  COPYING.txt ships next to it and the About window's licenses view lists both.
