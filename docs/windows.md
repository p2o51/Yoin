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

## Not on Windows (yet)

- **Now Playing / media keys**: no System Media Transport Controls yet; the `NowPlaying` calls do nothing.
- **Apple Music**: MusicKit is Mac-only. Settings hides Apple Music (`AppleMusicTokens.isAvailable` is false); an Apple
  Music song that reaches the player is skipped with a notice.
- **Spotify**: Spotify Connect over the Web API works as on the Mac, but sign-in comes back through the `yoin://`
  URL scheme, which only the Mac app registers (Info.plist). On Windows the sign-in (and Google's for sync) can't
  finish until the MSI registers the scheme or the flow moves to a loopback redirect. Open Spotify launches the app through `spotify:`.
- **Menus**: the Swing menu bar shows inside the window; shortcuts use Ctrl instead of ⌘. Closing the main window quits
  (there is no Dock icon or app menu to come back from).
- **Title bar**: Windows' own (no merged top row).
- **Secrets**: DPAPI-encrypted files in `%APPDATA%\Yoin\secrets` (`DpapiSecretStore`) instead of the Keychain.
- **Folders**: data in `%APPDATA%\Yoin`, cache and logs in `%LOCALAPPDATA%\Yoin\{Cache,Logs}` (`DesktopOs`).

## Build

- `fetchVlc` downloads VLC 3.0.24 for win64 from videolan.org (SHA-256 pinned in `desktopApp/build.gradle.kts`),
  keeps libvlc/libvlccore, the audio plugins and VLC's COPYING.txt (≈ 49 MB unpacked), runs `vlc-cache-gen`, and puts
  them in the app's resources (`windows-x64/vlc`). It runs on Windows hosts only (or with `-Pyoin.vlcZip=<zip>`).
- `packageMsi` (Windows): app name Yoin, per-user install (`%LOCALAPPDATA%\Programs\Yoin`, no admin prompt), Start menu
  group and desktop shortcut, `desktopApp/icons/Yoin.ico`, a fixed upgrade UUID, MSI version `0.8.<build number>` so
  each build upgrades the last. Unsigned: SmartScreen warns on first run.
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
