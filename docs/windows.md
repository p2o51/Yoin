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
- **Not gapless by default.** libVLC plays one media at a time; the next song opens when one ends (150–250 ms measured
  on libVLC 3.0.24, more with a sound card and HTTP). Repeat one re-opens the song. A gapless prototype (libVLC
  decodes into callbacks, Yoin plays the PCM on one Java Sound line, two decoders take turns: `GaplessVlcBackend`) is
  in behind `YOIN_GAPLESS=1`, off by default: see [windows-gapless.md](windows-gapless.md).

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
flyout, the lock screen and keyboard media keys show the song (title, artist, album, cover) and its progress, and send
Play, Pause, Next, Previous and seeks back to the player as `MacPlayerEvent.Remote`, as NowPlaying.swift does on the
Mac. No native code of Yoin's: WinRT through JNA (`player/WinRt.kt`: `RoGetActivationFactory`, `RoActivateInstance`,
`ISystemMediaTransportControlsInterop` `GetForWindow` with the AWT window's HWND, vtable calls; the ButtonPressed and
PlaybackPositionChangeRequested handlers are COM objects of JNA callbacks). The cover is
`RandomAccessStreamReference.CreateFromUri(<cover URL>)`: Windows fetches it.

The timeline (`ISystemMediaTransportControls2.UpdateTimelineProperties`): start 0, end the song's length, the
position, seekable over the whole song (`WindowsMediaControls.timelineAt`). It is handed over on every song, play /
pause, length change and seek the player reports, and every 2 s while playing (`TIMELINE_REFRESH_MS`); an unknown
length shows no bar. Dragging the flyout's bar comes back as `RemoteCommand.SEEK` → `seekTo`.

Any WinRT failure turns the controls off for the run (logged as `smtc` in yoin.log; a failing timeline turns off only
the timeline); playback never depends on them. `SystemMediaControlsTest` drives the real SMTC on the CI runner and
reads it back from outside (`scripts/windows/smtc-sessions.ps1`: Windows.Media.Control's session manager, what the
flyout reads), and `ui-checks.ps1` does the same with the installed app playing. Not done: shuffle / repeat buttons.

### The name and icon in the flyout (AppUserModelID)

Windows names a media session after its process's AppUserModelID; without one it shows the executable ("Yoin.exe").
Yoin's is **`com.gpo.yoin.Yoin`** (`WindowsAppIdentity.APP_ID`; never change it casually: it ties the app to its
shortcut, pinned taskbar icons included):

- the packaged app gives it to its process first thing in `main`, before any window
  (`SetCurrentProcessExplicitAppUserModelID`; not under `gradle run` or in tests, where no shortcut would name it);
- the MSI's Start menu and desktop shortcuts carry the same id as `System.AppUserModel.ID`, so the shell maps it to
  the shortcut's name ("Yoin") and icon. jpackage writes the shortcuts in code (no `--resource-dir` template can add a
  property to them), so `packageMsiAppId` (run after `packageMsi`; `packageReleaseMsiAppId` after
  `packageReleaseMsi`) runs `scripts/windows/msi-app-id.ps1` on the built MSI: it adds an `MsiShortcutProperty` row
  per shortcut — what WiX's `<ShortcutProperty>` compiles to — and marks the package as needing Windows Installer
  5.0. Windows Installer writes the property into `Yoin.lnk` on install (each upgrade reinstalls the shortcuts).
  `build.gradle.kts`'s `windowsAppId` must equal `APP_ID` (`WindowsAppIdentityTest` checks). Any later MSI signing
  must come after this step.

Not chosen: registering the id under `HKCU\Software\Classes\AppUserModelId\<id>` (DisplayName / IconUri) at first
run. That is the notification platform's registration for unpackaged apps; the shell's own name for an id comes from
the Start menu's apps (the same list `Get-StartApps` prints), which the shortcut feeds, and the app would write to
the registry outside the installer's knowledge (left behind on uninstall).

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
  (`ms-settings:sound`), not AirPlay; its rows say This PC and Windows sound output (2026-12-17: they used to say
  macOS sound output and Play on this Mac).
- **DLNA speakers** work as on the Mac (Play on, a Navidrome / Subsonic account; `docs/platforms.md` §1a). Discovery
  sends SSDP from an ephemeral UDP port and reads the unicast replies, which Windows Firewall lets through as answers
  to the search; a speaker on a network marked Public may still not answer. Not yet tried against a real speaker on
  Windows.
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
  narrowest window, covers; then the media session with the real player: the shortcut's AppUserModelID, its name in
  the Start menu's apps, the session's id and title, its timeline running, a seek through Windows), next to the light
  / dark screenshots (`ui-shots.ps1`). Without ffmpeg (the runner) the mock server streams a WAV tone it writes itself.
- **Sing** (YOI-139, groundwork only; nothing is wired to a player or the UI, the Windows app plays as before): the
  vocal can only be taken out where Yoin sees the PCM, i.e. in the gapless player (`GaplessVlcBackend`, still behind
  `YOIN_GAPLESS`); the default libVLC player sends it straight to the sound card. Which player Windows Sing runs on
  (make the gapless one the default, or switch to it only while Sing is on) is still open. What is built:
  - **Model**: Lyra-Sing-Lite as fp32 ONNX (`desktopApp/sing-model/`, 8.6 MB, pinned SHA-256), copied into the
    Windows app's resources only (`copyWindowsSingModel` → `resources/sing/`), on ONNX Runtime's CPU kernels
    (`OnnxSeparationModel`). ONNX Runtime is compile-only until Sing is switched on (its jar is 55 MB).
  - **Decoder**: Media Foundation's source reader over JNA (`MediaFoundationDecoder`): far faster than real time
    (libVLC's callbacks come at the playing pace), float, from any position, buffers placed by their timestamps. MP3,
    AAC / ALAC, FLAC and WAV; Ogg / Opus only with the Store's codec extensions.
  - **Vocal removal**: `SingPcmStage`, a `PcmStage` of the gapless backend (the Mac tap's rules: aligned by
    `SingLiveAligner`, mixed by `SingLiveMixCore` at 16 bits, before the song's volume).
  - **Deleting mapped files**: Windows can't delete a memory-mapped file, so `SingCache` moves vocal tracks aside
    (`.gone`) before deleting them and sweeps what's left at launch; `SingWorkFiles` retries scratch files whose
    delete failed.
 in `%APPDATA%\Yoin\secrets` (`DpapiSecretStore`) instead of the Keychain.
- **Folders**: data in `%APPDATA%\Yoin`, cache and logs in `%LOCALAPPDATA%\Yoin\{Cache,Logs}` (`DesktopOs`).

## Build

- `fetchVlc` downloads VLC 3.0.24 for win64 from videolan.org (SHA-256 pinned in `desktopApp/build.gradle.kts`),
  keeps libvlc/libvlccore, the 54 plugins audio playback needs (the allowlist is
  `licenses/libvlc-files.tsv`; the task fails if one is missing from a new VLC zip) and VLC's COPYING.txt (≈ 32 MB unpacked, was ≈ 49 MB), and puts them in the app's resources
  (`windows-x64/vlc`). It runs on Windows hosts only (or with `-Pyoin.vlcZip=<zip>`).
  No plugins cache (`vlc-cache-gen`'s plugins.dat): it records each plugin's modification time, the MSI install gives
  new ones, and libVLC then logs one "stale plugins cache" error per plugin and scans anyway. yoin.log says how long
  libVLC took to start (`libVLC ready in … ms`).
- `packageMsi` (Windows): app name Yoin, per-user install (`%LOCALAPPDATA%\Yoin`, no admin prompt), Start menu
  group and desktop shortcut (both with Yoin's AppUserModelID, above), `desktopApp/icons/Yoin.ico`, a fixed upgrade UUID, MSI version `0.8.<build number>` so
  each build upgrades the last (the launcher's app version in `app\Yoin.cfg` is the same number; About says 0.8.0 (build n)). Unsigned: SmartScreen warns on first run.
- Mac-only tasks (`buildMacPlayer`, `copyMacPlayer`, `patchMacInfoPlist`, `signMacApp`) and `-Xdock:name` run on macOS
  only. The Mac app carries no libVLC (the binding's classes are there, unused).
- CI: `.github/workflows/desktop-windows.yml` (pull requests touching `desktopApp/`, `shared/` or the build, and manual
  runs) runs the desktop and shared JVM tests with the libVLC smoke test and uploads the MSI as the `yoin-windows-msi`
  artifact (14 days). It is not part of the required CI gate.

## Licenses

The Windows app is Yoin's code (Apache-2.0), its Maven libraries (none GPL: `generateOssModules` fails the build on a
GPL POM, and `OssCatalogTest` checks) and libVLC with LGPL-2.1+ plugins only (YOI-80, 2026-12-15: no GPLv3 code; vlcj,
GPL-3.0-or-later, was replaced by `LibVlcJna.kt`). The TLS plugin's Nettle and GMP are used under the LGPL 3.0
(below).

Where the notices are: `desktopApp/src/main/resources/licenses/libvlc-files.tsv` lists every file taken from the VLC
zip with its SPDX licenses and the third-party code inside; `fetchVlc` keeps exactly those files (and fails if the
table names another VLC version), and copies the table, `vlc-tls-NOTICE.txt` and the LGPL 2.1, LGPL 3.0 and GPL 3.0
texts into `vlc/licenses/`, so the installed folder (`%LOCALAPPDATA%\Yoin\app\resources\vlc\`) carries them next to
the DLLs and VLC's COPYING.txt. Settings › Open-source licenses (`OssCatalog`) shows two entries under "Inside the libraries":
**libVLC 3.0.24** (the file table, the LGPL 2.1, COPYING.txt) and **GnuTLS, Nettle and GMP** (the notice with versions,
licenses and source links, then the LGPL 3.0, the GPL 3.0 and the LGPL 2.1). `OssCatalogTest` fails if a bundled
library has no row or a row's license has no text; with `-Pyoin.vlcDir` (the Windows CI job) it also checks the real
folder's DLLs against the table.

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
| audio_output | adummy, amem (the gapless prototype's callbacks), directsound, mmdevice, wasapi, waveout | — |
| stream_filter | cache_block, cache_read, inflate, prefetch, skiptags | zlib |
| misc | gnutls | GnuTLS, libtasn1 (LGPL-2.1+), **Nettle and GMP (LGPL-3.0-or-later OR GPL-2.0-or-later)** |
| keystore, logger | memory_keystore, console_logger | — |

- Formats: MP3, AAC / ALAC (MP4), FLAC, Ogg Vorbis / Opus / Speex, WAV / AIFF / AU / CAF, WMA, Matroska audio, TTA;
  APE, WavPack and Musepack through FFmpeg's demuxers inside avcodec. Tracker modules, chiptunes, MIDI and SID no
  longer play (their plugins aren't bundled).
- Left out because they are GPL-2.0+: faad (AAC goes to avcodec), mad (MP3 goes to mpg123), the mpc demux (Musepack
  goes to avcodec), sid, dolby_surround_decoder, headphone_channel_mixer, mono, t140, misc/logger, stats,
  audioscrobbler, export, vod_rtsp, and all of control/, gui/, lua/, services_discovery/.
- The gnutls plugin (needed for https:// servers; VLC 3 on Windows has no other TLS) has GnuTLS 3.8.13 and libtasn1
  4.20.0 (LGPL-2.1+; the GnuTLS version is in the DLL's strings) and Nettle 3.10.2, GMP 6.3.0 and parts of
  libunistring (GnuTLS `--with-included-unistring`) built in, the versions of VLC 3.0.24's `contrib/src/*/rules.mak`.
  VideoLAN's contrib build adds GnuTLS only for a GPL or a "GNU v3" build: Nettle, GMP and those libunistring files
  are dual-licensed LGPL-3.0+ / GPL-2.0+. 51 chose (YOI-80, W1 option A, 2026-12-15) to keep the plugin and use them
  under the **LGPL 3.0**: Yoin ships the LGPL 3.0's text and the GPL 3.0's (the LGPL 3.0 is additional permissions on
  it), and points at the corresponding source (VideoLAN's vlc-3.0.24.tar.xz with its contrib recipes, and the
  GnuTLS, Nettle and GMP release tarballs). The plugin is a separate DLL that libVLC loads, so a user can replace it
  with their own build. Not done: a copy of those sources hosted by Yoin (the notice links upstream).
- Not verified from the binary: FFmpeg's own licence string (built `--enable-small`, it isn't
  in the DLL), so the LGPL claim for it rests on the contrib build rules.
