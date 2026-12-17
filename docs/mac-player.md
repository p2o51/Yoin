# Mac player (Compose desktop + Swift)

The macOS app's playback: a Swift library (`mac/YoinMacPlayer` → `libYoinMacPlayer.dylib`) behind
a C ABI, loaded over JNA by `:desktopApp`, wrapped by `MacDesktopPlayer`, which implements the
`DesktopPlayer` contract that the UI uses (`desktopApp/.../player/DesktopPlayer.kt`).
Background: `docs/mac-compose-spike.md`.

## Layers

| Layer | Where | What |
|---|---|---|
| Swift engines | `mac/YoinMacPlayer/Sources/YoinMacPlayer/` | `MusicKitEngine` (ApplicationMusicPlayer), `AVEngine` (AVQueuePlayer), `NowPlaying` (MPNowPlayingInfoCenter + MPRemoteCommandCenter), `Exports.swift` (C ABI), `Common.swift` (events), `MusicKitSpike.swift` (the spike's blocking `yoin_mk_*` calls) |
| JNA | `desktop/mac/YoinMacLib.kt` | `YoinMacLib` interface; `YoinMac.lib` loads the dylib once |
| Seam | `desktop/player/MacPlayerNative.kt` | `MacPlayerNative` (fakeable), `MacPlayerEvent`, `JnaMacPlayerNative` |
| Player | `desktop/player/MacDesktopPlayer.kt` | routing, mixed queues, state, Now Playing, media keys |
| Fakes | `desktop/player/FakeDesktopPlayer.kt` | silent player for previews/tests (`FakeDesktopPlayer.preview()`) |
| Factory | `desktop/player/DesktopPlayers.kt` | `createDesktopPlayer()`: Mac player if the dylib loads, else the fake |
| Tokens | `desktop/musickit/AppleMusicTokens.kt` | authorization, developer token, Music-User-Token (`AppleMusicTokenSource` to fake) |
| Sing | `Sources/YoinMacPlayer/Sing/`, `Sources/CYoinSing/`, `desktop/player/sing/` | karaoke: Core ML separation, AVAssetReader decode, the live tap on AV items ([Sing](#sing)) |

## Routing and queues

- `APPLE_MUSIC` → MusicKit, by `DesktopTrack.id` (catalog ids are digits; library ids `i.…` go through
  `MusicLibraryRequest`). `SUBSONIC` → AVQueuePlayer on `streamUrl` at the chosen quality ("Stream quality" below).
  `SPOTIFY_CONNECT` never reaches this player: `RoutingDesktopPlayer` sends a queue that starts with a Spotify song to
  `SpotifyConnectPlayer` (a Spotify Connect remote over the Web API; `docs/mac-ui.md`, "Spotify"), and pauses that one
  before this player starts something else.
- The JVM owns the queue. Each engine gets the contiguous run of tracks around the current one that
  it can play (≤ 50 behind, 150 ahead), so it handles in-segment transitions itself: AVQueuePlayer
  keeps two items preloaded (gapless-ish, no encoder-padding trim); MusicKit gets one queue.
  At a segment's end the engine sends `ended` and the next segment loads on its engine.
- `next`/`previous` inside a segment use the engine's skip; across segments they reload. `previous`
  restarts the track after 3 s. Every native queue has a generation number; stale events are dropped.
- State: the engines report every 0.5 s while playing (and on changes); `DesktopPlaybackState`
  carries `positionMs` + `positionSampledAtMs` for the UI to extrapolate.
- Play modes (`PlayMode`, as Android's): shuffle reorders the JVM queue (current track first, then the user's
  Next in queue in order, the rest shuffled; turning it off restores the given order), repeat one loads a one-track
  segment that the engine loops by itself, and every mode but `REPEAT_OFF` (the player's default until the app
  applies the saved mode) wraps after the last track.
  A mode change mid-song never touches the playing item (Mac 0.8 WP6, YOI-34): `yoin_player_replace_after` swaps every
  item after the current one for the new order in one step — the run of songs for that engine that follows in the new
  order, nothing for repeat one. AVQueuePlayer keeps the enqueued items whose URLs still match, so an unchanged next
  song keeps what it preloaded; MusicKit removes its entries after the current one and inserts the new ones
  `.afterCurrentEntry` (if it refuses: ends after the current entry and sends `cut`, as for queue edits).
  **Repeat one** (`yoin_player_set_repeat_one`, sent after a repeat-one load and on a change mid-song): AVQueuePlayer
  keeps a second item for the same song enqueued right after it, so it preloads and plays into it without a gap, and
  enqueues the next copy when it does; MusicKit sets its own `repeatMode = .one`. Either way the engine sends `looped`
  (event 6) and the JVM counts a new play (`playSerial`) with nothing reloaded; before YOI-34 the song ended, the JVM
  loaded it again, and each loop had a short gap. An `ended` under repeat one (the copy failed) still plays it again
  the old way. A segment that already refused an edit ends after the current entry (`yoin_player_end_after_current`).
  `MacPlayerRobustnessTest`, `MacDesktopPlayerQueueTest` (no reload, the engine moves into the new order, loops
  without a reload) and `swift test` (`testReplace…`, `testRepeatOne…`, `testTheCopyTakingOver…`) check it.
- Queue edits (`playNext`, `addToQueue`, `removeAt`, `move`, `clearQueued`, `skipToIndex`; rules in
  `PlayQueue.kt`, parity in `docs/mac-ui.md`): the JVM queue changes first, then the loaded segment in place through
  `yoin_player_insert` / `yoin_player_remove` / `yoin_player_move` (engine indexes, always after the current item), so
  the playing song never stops or jumps. A song for the other engine landing inside the segment cuts the segment there
  (`remove` of the rest; the next segment loads at the cut); edits behind the current item only narrow the segment;
  repeat one keeps its one-track segment. Engines:
  - **AVQueuePlayer** (all native): the URL list changes, then the items after the current one are lined up again —
    an item already enqueued for its place stays (with what it preloaded), missing ones are made with
    `insert(_:after:)`, the rest `remove(_:)`d. `swift test` (`Tests/YoinMacPlayerTests`) checks this on silent WAVs,
    never played.
  - **MusicKit** (native where macOS allows; checked against the macOS 27.2 SDK's `ApplicationMusicPlayer.Queue`):
    insert right after the current entry = `queue.insert(_:position: .afterCurrentEntry)`, at the end = `.tail`,
    elsewhere = `queue.entries.insert(contentsOf:at:)` (`Entries` is a RangeReplaceableCollection on macOS 14+);
    remove = `entries.remove(at:)`; move = remove the entry + insert a new `Queue.Entry` for the same song (an entry
    isn't re-inserted). Edits run in order after the queue is prepared; skips wait for them. **Fallback:** if MusicKit
    throws or its entries don't come out as asked, the engine ends after the current entry (as for a play-mode change)
    and sends `cut` (event 5); the song plays on and the JVM loads what follows from its own queue at the song's end —
    no gap or jump in the song, only no gapless hand-over there. Not exercised against a real Apple Music queue yet.
- Stream quality (Mac 0.8 WP5, `player/MacStreams.kt`): Settings › Playback › Streaming quality is Android's list
  without Auto (Original / 320 / 192 / 128 kbps; one choice — a Mac has no mobile data; stored as
  `settings.streamQuality`). The rule is Android's `StreamDelivery.plan` (:shared `StreamQualityPolicy`: the file
  when Original or when the file is already at or under the cap, else `format=mp3&maxBitRate=<cap>` plus
  `estimateContentLength=true` when the file's bit rate is known) with one Mac rule on top: a file AVFoundation can't
  play (anything but MP3 / AAC / ALAC / M4A / FLAC / WAV / AIFF / CAF / AC-3 by suffix or content type: Ogg Vorbis,
  Opus, APE, WMA, WavPack, Musepack, DSD…) is always an MP3 transcode, at 320 kbps with Original. The URL is built
  when a song loads on the engine, so a new choice applies from the next song that loads.
- Errors (WP5): a song whose item fails is skipped — a toast says so (`PlayerNotice.Skipped`) and the next song loads
  afresh; the third failure in a row stops (`PlayerNotice.Stopped`; Play tries the song again); a song that plays a
  second ends the run. A song ahead that fails while preloading is skipped when it's reached. A failure the Swift side
  classes as the network (`isNetworkError`: NSURLError offline / connection lost / timed out / can't reach the host,
  POSIX ENETDOWN / ECONNREFUSED / …, at any depth of the underlying errors; the message then starts `network: `), or a
  stream that is "playing" without moving for 15 s (a dead connection after sleep or a network change), isn't the
  song's fault: the player stops the engine, shows "Connection lost…" once (`PlayerNotice.Reconnecting`,
  `DesktopPlaybackState.reconnecting`) and loads the song again at its position after 2, 4, 8, 15, then every 30 s
  until it plays (Pause stops trying; Play tries at once). Item errors reach the log and the JVM as domains, codes
  and a description only — never the userInfo, which holds the stream URL and its auth.
- Apple Music failures: every engine error is written to the app log by the JVM (`MacDesktopPlayer.log` → stderr →
  `yoin.log`, redacted: engine, queue index, source, id, title, the engine's message and what the player did); the
  Swift side's own stderr doesn't reach that log. MusicKit's messages name the id kind (catalog / library), the Mac's
  storefront, the song MusicKit resolved it to, `explicit` and missing `playParameters`. A catalog id that Apple
  answers under another id (a re-delivered single) is cached under the id asked for (`matchCatalogIds`, then up to
  10 single lookups) instead of failing "not found". A failure the Swift side classes as the account's content
  restrictions (`isContentRestricted`: Apple's code 3082, or a description naming explicit / parental / restricted
  content) starts `restricted: `; its toast names the restriction (`playback_restricted`, Android
  `player_apple_music_content_restricted`). A catalog id the storefront doesn't have (Apple answers 404, e.g. a
  library single's `playParams.catalogId` in jp) no longer fails the whole load: the storefront's equivalent is asked
  for once (`filter[equivalents]`, used only when it streams); without one the message starts `unavailable(<sf>): `
  and the toast says the song isn't in the Apple Music catalogue for that region (`playback_unavailable_region`).
  Next / previous clicked fast (YOI-138): each skip is a new MusicKit queue request, and MusicKit fails the one
  before it with MPMusicPlayerControllerErrorDomain 2, "Queue was interrupted by another queue". The engine counts
  its requests: an older request's failure is dropped (and it never sets the queue again over the newer one), and
  one that is still the latest is sent starting `superseded: ` (`isQueueInterrupted`). The JVM never skips or toasts
  for it: it loads the current song once more, and if that is dropped too it waits paused.
  The last click decides the song (YOI-138, after #621). Until MusicKit has done a skip, its current entry and time are
  the song before, or one that an older request is still finishing. So while a skip settles, the engine sends no state
  and infers no end. The next skip never uses MusicKit's relative `skipToNextEntry` from that entry: it sets the queue
  again at its song instead. A skip that lands elsewhere is set again once. The JVM, for its part, drops states for
  any item but the last skip's target for `SKIP_SETTLE_MS` (3 s), so next / previous step from the last click's song.
  It also ignores an `ended` in that time. If the engine is still elsewhere after that, the JVM asks once more, then
  follows the engine.
- Play reporting (WP5, `player/MacScrobbler.kt`, Android's `ScrobbleReporter` without OpenSubsonic `reportPlayback`):
  `scrobble` submission=false once a Subsonic song is playing, submission=true with its start time once it counts by
  :shared `ScrobbleRule` (over 30 s, half its length or 4 minutes listened, pauses and seeks not counted; a repeat is
  a new play through `DesktopPlaybackState.playSerial`). Plays wait in the store (`pendingScrobbles`, up to 2,000)
  until the server takes them — sent at once, again when an account connects — and go only to the account they were
  heard on; a song the server no longer has is dropped. So the phone's server-driven Home (Jump Back In, recently
  played, play counts) shows Mac listening. `MacScrobblerTest`.
- Volume leveling (Mac 0.8 WP15; iOS `ReplayGain.swift` ported as `mac/YoinMacPlayer/.../ReplayGain.swift`): the JVM
  picks each Subsonic song's gain (`player/ReplayGain.kt`: Android's `appliedReplayGain` — By track / By album (album
  gain, else the track's), +4 dB pre-amp, the song's peak kept at full scale, untagged songs and Off as they are; the
  server's "0 dB, no peak" read as no tag, Android's `ReplayGain.of`) and sends the queue's table with
  `yoin_player_set_gains` ("songId\tlinear" lines, ≤ 1) before the items it covers: at each load, when songs are
  added, and when Settings › Volume leveling changes. The AV engine gives each item its gain as an `AVAudioMix` when
  it's made (keyed by the stream URL's `id`), and a new table reaches the items already enqueued — the one playing
  too. AVAudioMix can't boost (volume ≤ 1), as on iOS, so a gain above 0 dB plays at full scale where Android's
  processor would raise it. MusicKit and Spotify have none (their services level the songs).
- Volume: `setVolume` sets AVQueuePlayer's volume. ApplicationMusicPlayer has no volume API on macOS;
  Apple Music follows the system output volume.
- MusicKit has no "queue finished" signal; the engine infers it (playback stopped by itself within
  2 s of the last entry's end). MusicKit also reports `paused` for ~1 s after `play()`; the engine
  treats that as still starting for up to 3 s.

## System integration

`MacDesktopPlayer` sets Now Playing (title, artist, album, artwork URL — Apple Music `{w}x{h}`
templates are filled with 600 — duration, elapsed, rate, `playbackState`) on track changes,
play/pause, duration changes and seeks; the system extrapolates in between. Remote commands
(play, pause, toggle, next, previous, change position) come back as events and run the same
`DesktopPlayer` methods.

**Reduce motion** (Mac 0.8 WP7): `yoin_reduce_motion()` (`Accessibility.swift`) returns 1 while System Settings ›
Accessibility › Display › Reduce motion is on (`NSWorkspace.accessibilityDisplayShouldReduceMotion`, a plain read from
any thread). The app reads it when a window comes forward and every 5 s (`theme/ReduceMotion.kt`, `docs/mac-ui.md`).

## Apple Music tokens

`AppleMusicTokens.developerToken()` / `userToken()` (suspend, IO) return what MusicKit uses, for the
Apple Music REST API (`Authorization: Bearer …`, `Music-User-Token: …`). Never log them.
The developer token comes from `DefaultMusicTokenProvider`, which needs the app signed by team
M75T74PTC4 **as `com.gpo.yoin.mac`**. Unsigned runs (`gradle run`) use `-Pyoin.musickitToken=worker`
(Yoin's Worker JWT). Both need Apple Music authorization (`requestAuthorization()`, prompt once).

## Build, package, sign

```bash
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
./gradlew :desktopApp:test                                   # JVM routing/state/queue tests (fake native layer)
(cd mac/YoinMacPlayer && swift test)                         # AVQueuePlayer queue edits and mode-change replaces on silent WAVs (never played), error classes
./gradlew :desktopApp:run -Pyoin.musickitToken=worker        # builds the dylib (swift build -c release) and runs
./gradlew :desktopApp:signMacApp -Pyoin.jpackageJdk=$HOME/.gradle/jdks/temurin-25/Contents/Home
# → desktopApp/build/compose/binaries/main/app/Yoin.app, dylib in Contents/app/resources; patchMacInfoPlist writes
#   CFBundleShortVersionString 0.8.0 and CFBundleVersion (git commit count, or -Pyoin.buildNumber) before signing,
#   since jpackage refuses a version starting with 0 (the bundle is built as 1.0.0);
#   signed by mac/sign-app.sh with the first "Apple Development" identity (by SHA-1; the keychain
#   holds two with the same name), no profile, no entitlements, no hardened runtime.
YOIN_SIGN_IDENTITY=<SHA-1> mac/sign-app.sh [Yoin.app]         # another local identity, e.g. Developer ID
```

**Apple Music consent and the signing identity.** macOS remembers the Apple Music consent per code
requirement. The spike last ran a Developer-ID-signed build, so on this Mac the consent currently
belongs to that signature: a Developer-ID-signed Yoin.app is authorized at once, while an
Apple-Development-signed one gets `notDetermined` and shows the system prompt (someone has to click
Allow once; after that the Developer ID build will ask again). Without consent, both tokens fail
with `permissionDenied`.

## End-to-end self test

Hidden switch, inside the running app (AppKit must be running for MusicKit / Now Playing):

```bash
# test files must come from a server that answers Range requests (AVFoundation needs them)
open -n -W --env YOIN_PLAYERSELFTEST=1 \
  --env YOIN_PLAYERSELFTESTURLS=http://127.0.0.1:8765/a.flac,http://127.0.0.1:8765/b.mp3 \
  --stderr /tmp/yoin-selftest.err desktopApp/build/compose/binaries/main/app/Yoin.app
```

It authorizes, checks both tokens (lengths only) against the REST API (storefront + catalog song),
plays catalog song 1679278167 for ~6 s, pauses/resumes, seeks to its last 4 s so MusicKit hands over
to AVQueuePlayer, goes previous/next across engines, lets the FLAC → MP3 queue finish, logs state and
the MPNowPlayingInfoCenter contents each second, then releases the player and quits. AV volume is
0.1; lower the system volume first for Apple Music.

Verified on 2026-12-04 (macOS 27.2, this MacBook, Developer-ID-signed build; and `gradle run` with
the Worker token): all of the above, including the MusicKit → AVQueuePlayer switch at the song's end,
AVQueuePlayer's FLAC → MP3 move, end-of-queue, and Now Playing with artwork.

## Sing

Karaoke for Navidrome / Subsonic songs the AV engine plays (desktop Sing phase 1; Android's live on-device engine, the
same rules through `:shared` `sing/`, a `jvmCommonMain` source set). Apple Music (MusicKit) and Spotify can't be sung;
Windows has no Sing yet.

| Piece | Where | What |
|---|---|---|
| Engine | `desktop/player/sing/DesktopSingEngine.kt` | Android's `OnDeviceSingStreamProvider.separate()` loop: `LiveVocalSeparator` chunk by chunk from the listener's place (lead planned on the ms/chunk measured, `SingReadiness`), then to the end, then the start, following seeks (`SingPlayheads`); writes the memory-mapped `SingVocalTrack` (V and the mono mix reference) and passes each ready block to the tap; Ready once V covers the next 4 s; one song at a time, cancelled on song change; finished tracks kept (`.vtrack`), unfinished ones carried on (`.vpart`) |
| Song's file | `SingSongFiles.kt` | AVAssetReader reads local files only (`-11838` on an `http:` URL): the `file:` item (download, audio cache), the audio cache's copy, else the stream fetched whole into `sing-work` (`JdkAudioFetcher`) |
| Decoder | `SingFileDecoder.kt` → `Sing/SingDecoder.swift` | AVAssetReader (the decode AVPlayer plays, encoder delay trimmed) into `SingProgressivePcm`, each run placed at the frame its PTS says; FLAC / WAV / AIFF / CAF from the listener's place first (lossless: overlaps compared sample for sample, `Misplaced` → once from the start), lossy formats in one pass from 0; a file that breaks off within 30 s of its stated end ends there |
| Model | `MacSeparationModel.kt` → `Sing/SingModel.swift` | iOS's `LyraSingLite.mlpackage.zip` in the app's resources (copied by `copyMacPlayer`), SHA-256 pinned (`be119ab0…63f8`, iOS `SingModels.swift`), unpacked and compiled by Core ML once into `sing-model/`, `MLComputeUnits.all`, warmed up with one prediction on load (the Neural Engine's first-prediction cost) |
| Tap | `Sing/SingLiveTap.swift`, `Sing/SingVocalStore.swift`, `Sing/SingAligner.swift`, `Sing/SingLiveMix.swift` | an `MTAudioProcessingTap` (pre-effects) in each AV item's `AVAudioMix` (merged with ReplayGain's volume, `ReplayGain.swift`), on every item made while Sing is armed (`AVEngine.setSingArmed` re-applies the queued items' mixes); the frame from `MTAudioProcessingTapGetSourceAudio`'s time range; the vocal track mmapped read-only, per-block ready flags (C11 atomics, `CYoinSing`); NCC alignment ±500 ms against the reference on a worker thread (Android's `SingLiveAligner`); `SingLiveMixCore` (a port of `:shared`'s): out = X − a·(1−g)·V, availability ramp 120 ms, slider 20 ms linear, cut-in 950 ms ease-out cubic from the mix, cut-out 750 ms ease-in-out |
| C ABI | `Exports.swift` (`yoin_sing_*`), `YoinMacLib.kt`, `MacSingNative.kt` (`SingNative` seam, `JnaSingNative`) | model open / run / close, decoder open / read, bind (the item URL's ReplayGain key → the track; returns an id) / mark ready (by id) / unbind, armed, level, status, describe |
| Controller | `DesktopSingController.kt`, `DesktopSing.kt` | Compose state for the UI: availability, on / off, mode (Off / Preparing / Ready / Unavailable), the vocal level (`SingGainCurve`, 12 % default, snap); follows the playing song (`MacDesktopPlayer.currentAvItem()`: the URL the engine was given) and reports the playhead every 500 ms; off = glide back, then unbind and disarm |

Kept in the cache folder (`~/Library/Caches/Yoin Desktop`, `<dataDir>/cache` for a test copy): `sing-model`,
`sing-vocal` (LRU, 1 GB), `sing-work` (emptied on launch). Logs: `CrashLog` tag `sing` (no URLs).

**Measured** (2026-12-17, this MacBook, Apple silicon, `DesktopSingEndToEndTest` on local 44.1 kHz FLACs): 20–25 ms a
chunk (≈ 1.86 s of audio; DSP + Core ML), the whole song in 4–8 s = 35–68× real time; Ready 0.3–0.5 s after the request
for the second song of a session, 1.2–2.5 s for the first (model unpack + compile + warm-up; the Neural Engine's very first
prediction on a Mac took 3 s once), a cache hit at once. A streamed song adds its fetch. `swift test`: `SingMixGoldenTests`
(the golden vectors of `shared/src/commonTest/resources/golden/sing-mix.json`), `SingTests` (model shape and speed — one
chunk 9.5 ms on Core ML —, decoder placement from any position, an `http:` URL refused, and a real muted AVPlayer item
with V = X at level 0: −90 dB out, alignment offset 0).

```bash
# the headless end-to-end check (real model, real decode, real Core ML):
(cd mac/YoinMacPlayer && swift build -c release --product YoinMacPlayer)
./gradlew :desktopApp:test --tests '*DesktopSingEndToEndTest' -Pyoin.singE2E=/path/to/song.flac \
  -Pyoin.macPlayerLib=$PWD/mac/YoinMacPlayer/.build/release/libYoinMacPlayer.dylib
```

Gaps: not listened to yet in the app; ready time for a stream includes fetching the whole file (no progressive decode
of a download in flight); the tap on AirPlay outputs is untested; a song already playing gets its new `AVAudioMix` as
Sing turns on (a click is possible); no device gate (every Apple silicon Mac is far faster than the song).

## Not done / gaps

- Spotify Connect playback (`SpotifyConnectPlayer`, Web API remote via `RoutingDesktopPlayer`): unit-tested (`SpotifyConnectPlayerTest`) and exercised against `scripts/mac/mock_spotify_desktop.py`; not yet verified against a real Spotify account (`docs/mac-ui.md`, "Spotify").
- Media keys / Control Center buttons: handlers are registered and mapped (unit-tested on the JVM
  side), but not pressed for real; whether ApplicationMusicPlayer also registers its own remote
  handlers on macOS is unverified. What Control Center actually displays was not captured
  (the readback is from our own MPNowPlayingInfoCenter).
- Apple Music volume is the system volume; ReplayGain only turns songs down (AVAudioMix); no sample-accurate gapless for
  streams.
- `signMacApp`'s `.app` is not hardened/notarized (fine for a local dev build); the release build is
  `scripts/mac/release-dmg.sh` (Developer ID, hardened runtime, `allow-jit`, notarization; `docs/mac-ui.md`
  "Release DMG").
