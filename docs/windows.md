# Yoin for Windows (desktop, in progress)

`:desktopApp` also builds for Windows x64 (YOI-60). The UI is the Mac's Compose shell; playback is libVLC through
Yoin's own small JNA binding (no vlcj since YOI-80), and the package is an unsigned per-user MSI built in CI. The Mac stays the reference platform: everything Mac-only
falls back quietly on Windows instead of crashing.

## Player

| Layer | Where | What |
|---|---|---|
| Queue logic | `desktop/player/MacDesktopPlayer.kt` | the Mac's player, unchanged: queue, play modes, Play next / Add to queue, ReplayGain table, stream quality, skip-on-error, reconnect |
| Engine | `desktop/player/VlcPlayerNative.kt` | `MacPlayerNative` on libVLC: plays the part of the Mac's AVQueuePlayer engine (segment of URLs, in-place edits, `state`/`ended`/`looped`/`error` events) |
| Seam | `desktop/player/VlcBackend.kt` | `VlcBackend` (one libVLC media player, fakeable), `VlcThread` (the engine's thread, run by hand in tests), `VlcBundle` (the bundled folder) |
| Binding | `desktop/player/LibVlcJna.kt` | `LibVlc` (the ~20 libVLC 3 C functions used, JNA, UTF-8 strings), `VlcLibrary` (loads the bundled libVLC first, then an installed VLC; sets `VLC_PLUGIN_PATH` as vlcj did) |
| Backend | `desktop/player/JnaVlcBackend.kt` | `VlcBackend` on one `libvlc_media_player_t`: playing / paused / end / error events handed off libVLC's thread to `yoin-vlc-events` |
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

## Now Playing and media keys

`player/WindowsMediaControls.kt` (YOI-80): Windows' System Media Transport Controls for the main window — the media
flyout, the lock screen and keyboard media keys show the song (title, artist, album, cover) and send Play, Pause, Next
and Previous back to the player as `MacPlayerEvent.Remote`, as NowPlaying.swift does on the Mac. No native code of
Yoin's: WinRT through JNA (`player/WinRt.kt`: `RoGetActivationFactory`, `ISystemMediaTransportControlsInterop`
`GetForWindow` with the AWT window's HWND, vtable calls; the ButtonPressed handler is a COM object of JNA callbacks).
The cover is `RandomAccessStreamReference.CreateFromUri(<cover URL>)`: Windows fetches it. Any WinRT failure turns the
controls off for the run (logged as `smtc` in yoin.log); playback never depends on them. `SystemMediaControlsTest`
drives the real SMTC on the CI runner. Not done: the flyout's timeline (position / seek bar) and shuffle / repeat.

## Signing in (loopback redirect)

The Mac gets the browser back through URL schemes in Info.plist; Windows registers none, so off the Mac both sign-ins
use a loopback redirect (RFC 8252, `auth/LoopbackRedirect.kt`): a one-shot listener on 127.0.0.1 that takes the code,
shows "You can close this tab and go back to Yoin." and stops (5 minutes at most). PKCE as on the Mac.

- **Google Drive (cloud sync)**: `http://127.0.0.1:<OS-assigned port>/`. Google blocks loopback redirects for the
  Mac's iOS-type client "Yoin Mac" ("The loopback flow has been blocked"), so Windows needs a **Desktop app** OAuth
  client in the same Google Cloud project (yoin-510700, same appDataFolder). Its id and secret are never committed:
  the build reads `yoin.google.desktopClientId` / `yoin.google.desktopClientSecret` (Gradle property or
  local.properties) or `YOIN_GOOGLE_DESKTOP_CLIENT_ID` / `YOIN_GOOGLE_DESKTOP_CLIENT_SECRET` (the Windows workflow
  passes the repository secrets of those names) into yoin-build.properties. Without them, Turn on says "Google Drive
  sign-in isn't set up in this build of Yoin."
- **Spotify**: `http://127.0.0.1:43819/callback` (`SpotifyAuthConfig.LOOPBACK_REDIRECT_URI`). Spotify only redirects
  to URIs registered in the Spotify app, so add that URI in the app's dashboard (developer.spotify.com, Redirect URIs)
  next to `yoin://auth/spotify/callback`; Settings › Add Spotify shows the one to copy on each OS. If 43819 is taken,
  any free port is used (Spotify accepts any loopback port for PKCE requests whose path matches a registered loopback
  URI).

## Not on Windows (yet)

- **Apple Music**: MusicKit is Mac-only. Settings shows no Add Apple Music on Windows (`DesktopOs.isMac`); an Apple
  Music song that reaches the player is skipped with a notice. The devices popover names Windows' sound settings
  (`ms-settings:sound`), not AirPlay.
- **Spotify**: Spotify Connect over the Web API works as on the Mac; sign-in uses the loopback redirect above. Open
  Spotify launches the app through `spotify:`.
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
  keeps libvlc/libvlccore, the 53 plugins audio playback needs (an allowlist; the task fails if one is missing from a
  new VLC zip) and VLC's COPYING.txt (≈ 32 MB unpacked, was ≈ 49 MB), and puts them in the app's resources
  (`windows-x64/vlc`). It runs on Windows hosts only (or with `-Pyoin.vlcZip=<zip>`).
  No plugins cache (`vlc-cache-gen`'s plugins.dat): it records each plugin's modification time, the MSI install gives
  new ones, and libVLC then logs one "stale plugins cache" error per plugin and scans anyway. yoin.log says how long
  libVLC took to start (`libVLC ready in … ms`).
- `packageMsi` (Windows): app name Yoin, per-user install (`%LOCALAPPDATA%\Yoin`, no admin prompt), Start menu
  group and desktop shortcut, `desktopApp/icons/Yoin.ico`, a fixed upgrade UUID, MSI version `0.8.<build number>` so
  each build upgrades the last (the launcher's app version in `app\Yoin.cfg` is the same number; About says 0.8.0 (build n)). Unsigned: SmartScreen warns on first run.
- Mac-only tasks (`buildMacPlayer`, `copyMacPlayer`, `patchMacInfoPlist`, `signMacApp`) and `-Xdock:name` run on macOS
  only. The Mac app carries no libVLC (the binding's classes are there, unused).
- CI: `.github/workflows/desktop-windows.yml` (pull requests touching `desktopApp/`, `shared/` or the build, and manual
  runs) runs the desktop and shared JVM tests with the libVLC smoke test and uploads the MSI as the `yoin-windows-msi`
  artifact (14 days). It is not part of the required CI gate.

## Licenses

The Windows app is Yoin's code (Apache-2.0), its Maven libraries (none GPL: `generateOssModules` fails the build on a
GPL POM, and `OssCatalogTest` checks) and libVLC with LGPL-2.1+ plugins only (YOI-80, 2026-12-15: no GPLv3 code; vlcj,
GPL-3.0-or-later, was replaced by `LibVlcJna.kt`). The About window's licenses view shows the LGPL's text and VLC's
COPYING.txt.

libVLC 3.0.24 as bundled: libvlc.dll and libvlccore.dll (LGPL-2.1+) and these plugins. Each declares "GNU Lesser
General Public License, version 2.1 or later" in the DLL (`vlc_entry_license`), and every VLC source file it is built
from has the LGPL-2.1+ header (checked against the 3.0.24 tag; `opus_header.c` is BSD, Xiph):

| Folder | Plugins | Third-party code inside |
|---|---|---|
| access | filesystem, http, https | — |
| demux | aiff, asf, au, caf, es, flacsys, mkv, mp4, ogg, tta, wav | libebml / libmatroska (LGPL-2.1+), libogg (BSD-3) |
| packetizer | a52, copy, dts, flac, mlp, mpeg4audio, mpegaudio | — |
| codec | adpcm, araw, avcodec, flac, g711, lpcm, mpg123, opus, speex, vorbis | FFmpeg (LGPL-2.1+: VLC's contrib build passes no `--enable-gpl`), mpg123 (LGPL-2.1), FLAC, libvorbis, libopus, Speex (BSD-3) |
| audio_filter | audio_format, remap, scaletempo, simple_channel_mixer, speex_resampler, trivial_channel_mixer, ugly_resampler | SpeexDSP (BSD-3) |
| audio_mixer | float_mixer, integer_mixer | — |
| audio_output | adummy, directsound, mmdevice, wasapi, waveout | — |
| stream_filter | cache_block, cache_read, inflate, prefetch, skiptags | zlib |
| misc | gnutls | GnuTLS, libtasn1 (LGPL-2.1+), **Nettle and GMP (LGPL-3.0-or-later OR GPL-2.0-or-later)** |
| keystore, logger | memory_keystore, console_logger | — |

- Formats: MP3, AAC / ALAC (MP4), FLAC, Ogg Vorbis / Opus / Speex, WAV / AIFF / AU / CAF, WMA, Matroska audio, TTA;
  APE, WavPack and Musepack through FFmpeg's demuxers inside avcodec. Tracker modules, chiptunes, MIDI and SID no
  longer play (their plugins aren't bundled).
- Left out because they are GPL-2.0+: faad (AAC goes to avcodec), mad (MP3 goes to mpg123), the mpc demux (Musepack
  goes to avcodec), sid, dolby_surround_decoder, headphone_channel_mixer, mono, t140, misc/logger, stats,
  audioscrobbler, export, vod_rtsp, and all of control/, gui/, lua/, services_discovery/.
- Open question: the gnutls plugin (needed for https:// servers; VLC 3 on Windows has no other TLS) links Nettle and
  GMP (VideoLAN's contrib build adds GnuTLS only for a GPL or a GNU v3 build). Nettle and GMP are dual-licensed LGPL-3.0+ / GPL-2.0+ — not GPLv3,
  but not LGPL-2.1 either. Not verified from the binary: FFmpeg's own licence string (built `--enable-small`, it isn't
  in the DLL), so the LGPL claim for it rests on the contrib build rules.
