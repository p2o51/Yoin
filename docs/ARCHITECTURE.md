# Yoin Architecture

> **Snapshot**: Verified against Android `0.6.4` (`versionCode 38`, `minSdk 26`, `targetSdk 36`, `compileSdk 37.1`) at commit `7071b0bb0`.  
> **Companion docs**: [`TESTING.md`](TESTING.md) (test pyramid, fixtures, reliability rules), [`design.md`](design.md) (UI, motion, and product spec), [`platforms.md`](platforms.md) (4-platform capability matrix), [`cloud-sync.md`](cloud-sync.md) (Google Drive `appDataFolder` sync protocol).

---

## 1. Five-Minute Executive Map

Yoin is a **local-first, multi-provider music client** supporting **Subsonic / OpenSubsonic** (including Navidrome), **Spotify**, and **Apple Music** across four OS targets:

- **Android (`:app`)** — Kotlin + Jetpack Compose (MD3 Expressive), Media3/ExoPlayer, Room, and explicit manual DI. Primary reference implementation for UI, motion, and playback behavior (`994` `.kt` files / `263,653` LOC under `app/src/main`).
- **KMP Core (`:shared`)** — Pure Kotlin Multiplatform library (`156` `commonMain` `.kt` files / `41,890` LOC) consumed directly by `:app`, compiled into a static `YoinShared.xcframework` for Apple (`iosApp/`, serving iOS, iPadOS, and "Designed for iPad" on macOS; native `YoinMac` is frozen), and verified against Dart ports on HarmonyOS (`harmony/`) via shared JSON golden fixtures.
- **Wear OS (`:wear`)** — Watch companion over the Wearable Data Layer plus standalone Subsonic streaming (`28` `.kt` files, `minSdk 30`, sharing `applicationId = "com.gpo.yoin"`).
- **On-Demand AI Pack (`:sing-model-pack`)** — Play for On-Device AI dynamic delivery pack bundling device-targeted LiteRT vocal-separation models for Sing karaoke (`player/sing/`).

Four architectural invariants govern the Android codebase:

1. **Provider-agnostic domain + capability gating**: Remote services sit behind `MusicSource` and colon-namespaced `MediaId(provider, rawId)`. UI affordances gate on `Set<Capability>` rather than `if (provider == ...)`.
2. **Local-first ownership**: Five-star ratings (`local_ratings`), album ratings (`album_ratings`), notes (`song_notes`, `album_notes`), play history (`play_history`), detail caches (`detail_cache`), and home snapshots live locally on-device regardless of provider, with optional Google Drive `appDataFolder` sync (`data/sync/`).
3. **Explicit manual DI with lazy domain graphs**: `AppContainer` delegates to four lazy subgraphs and two lifecycle coordinators so `Application.onCreate()` never eagerly constructs Room, OkHttp, Media3, or LiteRT, while `ProfileManager` dynamically swaps and disposes `MusicSource` instances at runtime.
4. **Structured concurrency and Predictive Back as product contracts**: All suspending error paths use `runSuspendCatching` (`util/Coroutines.kt`), and every screen conforms to one of four Predictive Back surface classes (`RootSection`, `PushPage`, `ShellOverlayDown`, `ShellOverlayUp`).

---

## 2. Module & Boundary Graph

```mermaid
flowchart LR
    Symbols["../yoin-symbols (includeBuild)"] --> App[":app (Android Compose + Media3 + Room)"]
    Shared["KMP :shared (commonMain + 6 expect/actual pairs)"] --> App
    Shared --> Wear[":wear (Wear OS Companion + Subsonic)"]
    Shared --> XCF["YoinShared.xcframework (static ObjC/Swift ABI)"]
    XCF --> iOS["iosApp/ (SwiftUI: iOS, iPadOS, iPad-on-Mac)"]
    Shared -. "19 golden JSONs" .-> Harmony["harmony/ (Flutter + ArkTS)"]
    SingPack[":sing-model-pack (Play AI Pack, on-demand)"] -. "LiteRT models" .-> App
    Shared --> Playground[":playground:track-match (CLI harness)"]
```

| Module / Tree | Role | Key Boundary & Scale |
| :--- | :--- | :--- |
| `:app` | Android phone, tablet, foldable, and desktop-window client | `994` `.kt` files (`263,653` LOC); depends on `:shared` and sibling `../yoin-symbols` |
| `:shared` | KMP algorithms, MCU, Palette, `YoinTokens`, layout/edit state machines, backup/search/echoes/album-about/release-marks/on-device-AI cores, and iOS data/sync engines | `156` `commonMain` files (`41,890` LOC), `6` `androidMain` + `6` `iosMain` files, `115` `commonTest` + `20` `androidHostTest` files; AGP KMP plugin (`com.android.kotlin.multiplatform.library`) with `withHostTest {}` |
| `iosApp/` | Native SwiftUI app (iOS, iPadOS, macOS via Designed for iPad) | `589` `.swift` files (`180` files directly `import YoinShared`) consuming static `YoinShared.xcframework` |
| `harmony/` | Flutter for OpenHarmony + ArkTS native channels (`AVPlayer`, `AVSession`, storage) | Dart implementations verified against `:shared` golden JSON fixtures under `harmony/test/` |
| `:wear` | Wear OS companion & standalone Subsonic streamer | `28` `.kt` files (`minSdk 30`, `versionCode = 1_000_037`); consumes `:shared` protocol & Ktor `SubsonicClient` |
| `:sing-model-pack` | On-demand Play AI Pack for Lyra-Sing-Lite `.tflite` builds | `com.android.ai-pack`, split by `app/device_targeting_configuration.xml` |
| `:playground:track-match` | Local CLI benchmark/experiment harness for playlist track matching | `2` `.kt` files |
| `../yoin-symbols` | Sibling icon library (`p2o51/yoin-symbols`) | Composite `includeBuild` (`-PyoinSymbolsDir=...` in CI); zero hand-drawn UI icon paths in `:app` |

### `:shared` Platform-Boundary Discipline

`shared/src/commonMain` has **zero Android or Apple platform imports**. Platform hooks are restricted to **6 `expect`/`actual` file pairs** implementing **11 `expect fun` declarations**:

| Bridge File (`androidMain` / `iosMain`) | `expect fun` Surface | Android `actual` | iOS `actual` |
| :--- | :--- | :--- | :--- |
| `data/subsonic/PlatformEngine.*.kt` | `platformHttpEngine()` | Ktor `OkHttp` | Ktor `Darwin` |
| `sync/SyncPlatform.*.kt` | `gzipBytes`, `gunzipBytes`, `syncNowMillis`, `syncMainContext` (declared in `CloudSyncKit.kt`) | `java.util.zip`, `System.currentTimeMillis`, `Dispatchers.Main.immediate` | `zlib`, `NSDate`, `Dispatchers.Main` |
| `data/lyrics/LyricTextPlatform.*.kt` | `normalizeNfkc`, `normalizeNfd`, `traditionalToSimplified` | `java.text.Normalizer`, ICU `Transliterator` | `NSString`, `CFStringTransform` |
| `portability/BackupDates.*.kt` | `platformZoneOffsetMillis` | `java.time.ZoneId` | `NSTimeZone` |
| `search/SearchText.*.kt` | `normalizeNfkd` | `java.text.Normalizer` | `NSString` |
| `ondevice/OnDeviceText.*.kt` | `isOtherSymbolCodePoint` | `Character.getType` | Unicode scalar check |

For Swift ergonomics, `shared/build.gradle.kts` builds a static `YoinShared.xcframework` (`iosArm64`, `iosSimulatorArm64`) with `binaryOption("objcExportSuspendFunctionLaunchThreadRestriction", "none")` so Swift `Task` callers can invoke Kotlin `suspend` functions off the main thread. Complex sealed hierarchies and `Char` APIs are wrapped behind flat ObjC-safe facades (`YoinNoteReader`, `YoinNoteEditor`, `YoinBackup`, `YoinMemorySearch`, `YoinAlbumAbout`, `YoinAlbumLinks`, `YoinHomeLayout`, `YoinReleaseMarks`, `YoinOnDeviceAi`, `YoinEchoes`). HarmonyOS Dart parity is enforced by **19 JSON golden files** (plus `backup-export-ios.zip`) in `shared/src/commonTest/resources/golden/`.

---

## 3. Composition Root & Manual Dependency Injection

`YoinApplication.onCreate()` (`app/src/main/java/com/gpo/yoin/YoinApplication.kt`) creates a single `AppContainer` (`AppContainer.kt`, `416` LOC) — replaceable via `containerOverrideForTests` — and calls `container.stopForTermination()` inside `YoinApplication.onTerminate()` so Robolectric cleanly cancels `applicationScope` (`SupervisorJob() + Dispatchers.IO`, bounded by `TERMINATION_WAIT_MS = 2_000L`) between test classes.

Rather than one monolithic locator, `AppContainer` is a thin root facade delegating to four lazy domain graphs and two lifecycle coordinators:

| Component | Path & Size | Ownership |
| :--- | :--- | :--- |
| `AppContainer` | `AppContainer.kt` (`416` LOC) | Root `applicationScope`, `profileManager`, `cloudSync`, `spotifyClientIdFlow`, `spotifyRateLimitGate`, `musicConfigurationRevision` / `playlistMutationRevision`, and lazy Sing/Lyra controllers |
| `StorageGraph` | `di/StorageGraph.kt` (`209` LOC) | Room `YoinDatabase`, `FileBackedProfileCredentialsStore` (`EncryptedProfileCredentialsCodec`), `NeoDbTokenStore`, `FileAiProviderStore`, `DetailCacheStore`, `HomeSnapshotStore`, `HomeLayoutStore`, `EchoesSnapshotStore`, and SharedPreferences stores |
| `NetworkGraph` | `di/NetworkGraph.kt` (`93` LOC) | `YoinNetworkCore`-derived OkHttp clients (50 MiB per-provider HTTP caches), `NeoDBApi`, `GeminiService`, `MusicLinkResolver` |
| `PlaybackGraph` | `di/PlaybackGraph.kt` (`124` LOC) | `PlaybackManager`, `CastManager`, `DlnaManager`, `SpatialAudioMonitor`, `OfflineDownloads`, `ScrobbleReporter`, `AudioVisualizerManager`, `PlaybackThemeState`, `ExperienceSessionStore`, `ContinueOn`, `PlaybackProgressSmoother`, `MotionCapabilityProvider` |
| `FeatureGraph` | `di/FeatureGraph.kt` (`271` LOC) | `YoinRepository`, `LyricsProviderRegistry`, `NeoDBSyncService`, `NeoDbVoicesService`, `LibraryAlbumDateBackfill`, `SpotoolfyImporter`, `TrackAlbumLinkEnricher`, `OpenInCoordinator`, `ClipboardLinkWatcher`, `PlaylistBackupService`, `MemoriesPortability`, shared `GeminiNanoLyricModel` (`LyricHighlightProcessor` + `AboutFollowUpGenerator`), `MemoriesDeckCoordinator`, `EchoesRepository`, `MentionResolver`, `NoteBacklinkRepository` |
| `AppStartupCoordinator` | `di/AppStartupCoordinator.kt` (`148` LOC) | Off-main-thread profile credential/orphan-rating/legacy-Apple-Music migrations (`profileStartupDone`), interrupted Spotoolfy import resume, `NeoDbRestoreGuard`, pending rating retries, and `LazyForegroundLifecycleObserver` |
| `SpotifyProviderStatusMonitor` | `data/profile/SpotifyProviderStatusMonitor.kt` (`86` LOC) | Combines `activeSource`, `spotifyClientIdFlow`, `ProfileManager.reconnectReason`, and non-transient `PlaybackManager.events` into one `StateFlow<SpotifyProviderStatus>` |

**Cold-start isolation**: `AppStartupCoordinator` accepts lazy lambda providers (`() -> LyricHighlightProcessor`, `() -> Flow<MusicSource?>`, etc.) and wraps foreground observers in `LazyForegroundLifecycleObserver`, so `startBackgroundServices()` registers process lifecycle hooks without constructing Room, Media3, or LiteRT during `Application.onCreate()`.

**Room schema & migrations**: `YoinDatabase` (`data/local/YoinDatabase.kt`, `113` LOC) manages **35 `@Entity` tables** and **33 DAOs** at **schema version 40** (`LIBRARY_ALBUM_DATES_FROM + 1`, `exportSchema = true`). All **39 ordered migrations** live outside `AppContainer` in `YoinDatabaseMigrations.ALL` (`data/local/YoinDatabaseMigrations.kt`, `1,369` LOC: `MIGRATION_1_2` through `MIGRATION_38_39`, plus `MIGRATION_LIBRARY_ALBUM_DATES` in `LibraryAlbumDateMigration.kt` for v39→v40). Downgrades guard against restore-onto-older-build crashes via `fallbackToDestructiveMigrationOnDowngrade(dropAllTables = false)`.

### Why Manual DI Over Hilt / Koin

This choice is deliberate rather than incidental:

- **Dynamic per-profile `MusicSource` lifecycle**: Yoin's primary dependency (`MusicSource`) is not a static singleton or Activity-scoped binding. `ProfileManager.switchTo()` constructs, pings, warms, swaps, and disposes provider-specific HTTP/SDK graphs (`SubsonicMusicSource`, `SpotifyMusicSource`, `AppleMusicSource`) at runtime with ordered `onSwitchPrepare` (async DLNA/playback teardown) and `onSwitchCommit` (revision fan-out to ViewModels) hooks.
- **Explicit startup laziness**: Native Kotlin `by lazy` graph properties make initialization order and cold-start I/O auditable in plain Kotlin without Dagger subcomponent graphs or `@EntryPoint` escapes.
- **Zero-framework unit tests**: ViewModels, repositories, and coordinators take plain Kotlin interfaces, `StateFlow`s, and function types, so unit tests instantiate objects directly with `FakeMusicSource` and `testYoinRepository()` without Hilt test runners or KSP/kapt codegen latency.

---

## 4. Multi-Provider Data Layer, Credentials & Caching

### Neutral Domain Models & Capability Gating

Every remote identifier crosses the provider boundary as `MediaId(provider: String, rawId: String)` (`data/model/MediaId.kt`), serialized as `provider:rawId` (`subsonic`, `spotify`, `applemusic`, `local`). Because Apple Music library IDs contain embedded colons (`library:l.abc`), `MediaId.storedRawId(provider, stored)` strips only the owning `"$provider:"` prefix rather than splitting on the first colon.

`MusicSource` (`data/source/MusicSource.kt`, `462` LOC) slices provider responsibilities into four concern interfaces:

- `MusicLibrary` — catalog/library browsing, album/artist/playlist detail, search, ISRC batch lookup, release-date backfill.
- `MusicMetadata` — provider lyrics, alternate/native language track names, ISRC lookup, song links, web/share URLs.
- `MusicWriteActions` — favorites, library membership/add, album save, artist follow, server-side rating push, playlist CRUD/import.
- `MusicPlayback` — `handleFor(track): PlaybackHandle` and Subsonic play/now-playing reporting.

Each source declares `val capabilities: Set<Capability>` (**17 flags**: `FAVORITES`, `SEARCH`, `CATALOG_SEARCH`, `SEARCH_PLAYLISTS`, `LIBRARY_ADD`, `ALBUM_SAVE`, `LIBRARY_SONGS`, `RANDOM_SONGS`, `PLAYLISTS_READ`, `PLAYLISTS_WRITE`, `PLAYLIST_IMPORT`, `LYRICS`, `STREAM_QUALITY`, `REPLAY_GAIN`, `OFFLINE_DOWNLOAD`, `PLAY_REPORTING`, `SING`). Unsupported write/read methods fail explicitly with `UnsupportedOperationException`, while UI surfaces read `YoinRepository.capabilities` to hide unsupported controls. Five-star ratings are intentionally *not* a capability: they are stored locally for every provider and opportunistically pushed to Subsonic servers when online.

### Profile Management & Credential Encryption

`ProfileManager` (`data/profile/ProfileManager.kt`, `411` LOC) manages the multi-account list in Room (`profiles`), the selected account ID (`SharedPrefsProfileActiveIdStore`), and the active `MusicSource`. Once migrated, Room rows store only `STORE_MARKER_V1` (`"store:v1"`) in `credentialsJson`; actual credentials live in per-profile files under `noBackupFilesDir/profile_credentials/` (excluded from Android Auto Backup) written by `FileBackedProfileCredentialsStore` through `EncryptedProfileCredentialsCodec` (`data/profile/EncryptedProfileCredentialsCodec.kt`, `118` LOC):

```text
enc:v1:<base64url-12B-gcm-iv>:<base64url-ciphertext-and-tag>
```

Encryption uses `AndroidKeyStoreCredentialsCipher` (AES-GCM). `PlaintextProfileCredentialsCodec` is retained strictly for one-shot startup migration of pre-encryption rows, and `EncryptedCredentialsFormatException` separates malformed envelopes from KeyStore/restore decryption failures.

### `YoinRepository` Acyclic Decomposition & Layered Caching

`YoinRepository` (`data/repository/YoinRepository.kt`, `686` LOC) is a provider-agnostic facade composing **10** single-responsibility collaborators with a strictly acyclic dependency graph:

```mermaid
flowchart TD
    YR["YoinRepository (686 LOC facade)"] --> AI["AiSettingsResolver (39 LOC)"]
    YR --> DC["DetailCacheCoordinator (467 LOC)"]
    YR --> HP["HomePoolCacheRepository (176 LOC)"]
    YR --> LC["LibraryCatalogRepository (245 LOC)"]
    YR --> LY["LyricsRepository (699 LOC)"]
    YR --> AB["AboutRepository (422 LOC)"]
    YR --> FR["FavoritesAndRatingsRepository (669 LOC)"]
    YR --> PL["PlaylistRepository (130 LOC)"]
    YR --> NM["NotesAndMemoriesRepository (664 LOC)"]
    YR --> PA["PlaybackActivityRepository (445 LOC)"]

    LY --> AI
    LY -. "requireSource lambda" .-> LC
    AB --> AI
    FR -. "invalidateAlbum / Artist callbacks" .-> DC
    PL -. "markSpotifyLibraryStale callback" .-> LC
    PL -. "invalidatePlaylist callback" .-> DC
    NM --> AI
    NM -. "getCachedAlbumFor callback" .-> DC
```

Narrow callback injection (`onInvalidateAlbumDetail`, `onInvalidateArtistDetail`, `onInvalidatePlaylistDetail`, `onMarkSpotifyLibraryStale`) prevents circular references between write repositories and cache coordinators. In `YoinRepository.init`, collecting `activeProfileId` clears `favoritesAndRatings` overlays and `detailCache` memory caches atomically whenever the active profile changes.

**`DetailCacheCoordinator` (`data/repository/DetailCacheCoordinator.kt`, `467` LOC)** implements Yoin's detail-page caching strategy for albums, artists, and playlists:

- **Two-tier storage**: Thread-safe in-memory LRU `DetailMemoryCache` (`96` albums, `64` artists, `48` playlists; `DETAIL_MEMORY_TTL_MS = 20 min`) backed by Room `detail_cache` (`DetailCacheStore`, `DETAIL_DISK_FRESH_MS = 7 days`; offline-downloaded albums/playlists are pinned against purge).
- **Single-flight coalescing & invalidation generations**: Concurrent readers share one `Deferred<DetailLoad<V>>` in `inFlight`. Mutations bump per-key `generations` and detach active flights so a pre-edit network response can never overwrite post-edit state on disk or in memory.
- **Bounded stale-while-revalidate**: Disk entries older than `DETAIL_REVALIDATE_AFTER_MS` (`2 h`) return immediately while launching background refreshes capped by `Semaphore(2)` (`DETAIL_REVALIDATE_PARALLELISM`). Any Spotify `429` (`SpotifyRateLimitException`) pauses background revalidation for that profile for `5 min` (`revalidationPausedUntil`).

---

## 5. Playback Engine & Routing State Machine

`PlaybackManager` (`player/PlaybackManager.kt`, `578` LOC) hides three distinct playback runtimes behind a single `StateFlow<PlaybackState>` and one-shot `SharedFlow<PlaybackEvent>`:

```mermaid
flowchart TD
    UI["UI / MediaSession / Widgets / ContinueOn"] --> PM["PlaybackManager (578 LOC, playbackGeneration guard)"]
    PM --> Lock["DlnaHandoffCoordinator (outputHandoff Mutex)"]
    Lock --> Handle{"source.playback().handleFor(track)"}

    Handle -->|"DirectStream (Subsonic)"| M3["Media3QueueController (430 LOC)"]
    Handle -->|"ExternalController(APPLE_MUSIC_KIT)"| M3
    Handle -->|"ExternalController(SPOTIFY_APP_REMOTE)"| SB["SpotifyPlaybackBridge (570 LOC)"]

    M3 --> PS["PlaybackService (ExoPlayer + ReplayGainAudioProcessor + OfflineFirstDataSource)"]
    M3 --> AMS["AppleMusicPlaybackService (AppleMusicMedia3Player, 790 LOC)"]
    PS -. "Cast / DLNA handoff" .-> Output["CastManager / DlnaMedia3Player"]

    SB --> SAR["SpotifyAppRemotePlayer (566 LOC)"]
    SAR --> Session["SpotifyRemoteSession + StartExecutor + QueueSync"]
    SAR --> Web["SpotifyConnectWebBridge (Web API Connect fallback)"]
    SAR --> Watch["SpotifyUnreachableWatch (asleep detection + wake)"]
    SAR --> Err["SpotifyRemoteErrorMapper.kt (failureFor -> SpotifyConnectFailure)"]

    PM --> Pos["PlaybackPositionTracker (4 Hz foreground ticker)"]
    PM --> Scr["PlayHistoryScrobbleTracker + ScrobbleReporter"]
    PS --> SQA["SessionQuickActions (capability-gated MediaSession buttons)"]
```

### `ConnectionPhase` Lifecycle & Typed Failure Recovery

Unlike local ExoPlayer, Spotify App Remote connects over Binder IPC to an external process that may be cold, asleep, unauthenticated, or playing on another Spotify Connect speaker. `PlaybackState.connectionPhase` (`player/PlaybackState.kt`) models this explicitly so the UI never fakes "playing" before the first real `PlayerState` frame arrives:

```mermaid
stateDiagram-v2
    [*] --> Idle
    Idle --> Connecting: "play() starts async connect (holds pendingTrack)"
    Connecting --> Ready: "First real PlayerState / Media3 ready (pendingTrack = null)"
    Connecting --> Error: "SpotifyConnectFailure / TimeoutCancellationException"
    Ready --> Error: "Non-transient IPC or auth failure"
    Error --> Connecting: "User retry or host resume after waking Spotify"
    Ready --> Idle: "disconnect() / profile switch / queue cleared"
    Error --> Idle: "disconnect() / profile switch"
```

- **Generation & lock safety**: Every `startQueue()` increments `playbackGeneration`, awaits any pending background DLNA stop (`dlnaCoordinator.awaitPendingDisconnect()`), and executes inside `dlnaCoordinator.withOutputLock` (`Mutex`). Stale starts abort immediately if a newer tap or profile switch arrived while suspending.
- **Media3 dual-service controller**: `Media3QueueController` (`430` LOC) binds either `PlaybackService` (Subsonic ExoPlayer with `OfflineFirstDataSource`, `ReplayGainAudioProcessor` (`199` LOC) audio-sink PCM scaling, and `SessionQuickActions` (`272` LOC) capability-gated notification/Bluetooth custom actions) or `AppleMusicPlaybackService` (`AppleMusicMedia3Player`, `790` LOC). It queues transport commands received before `MediaController` binds and caches the parsed `LocalQueue` until `onTimelineChanged`.
- **Spotify remote delegation**: `SpotifyPlaybackBridge` (`570` LOC) bridges `SpotifyAppRemotePlayer` (`566` LOC) into `PlaybackState`, tracking play-context attribution via `SpotifyContextSync` and syncing saved states. `SpotifyConnectWebBridge` (`332` LOC) handles Spotify Connect handoffs to external speakers over Web API; `SpotifyUnreachableWatch` (`384` LOC) detects an asleep Spotify process and emits `SpotifyConnectFailure.SpotifyAsleep`; `SpotifyRemoteErrorMapper.kt` (`259` LOC, `failureFor`) maps SDK exceptions into the 6 typed `SpotifyConnectFailure` variants (`NoClientId`, `SpotifyAppMissing`, `PremiumRequired`, `AuthFailure`, `TransportFailure`, `SpotifyAsleep`) collected by shell snackbars and `SpotifyProviderStatusMonitor`.
- **Position & scrobble sidecars**: `PlaybackPositionTracker` (`108` LOC) runs its `250 ms` ticker only while a host Activity is started (`hostStarted`), interpolating Spotify's playhead from wall-clock anchors between transition events. `PlayHistoryScrobbleTracker` (`114` LOC) logs local `play_history`, handles repeat-one replays and Wear OS plays (`reportPlayedElsewhere`), and feeds `ScrobbleReporter`'s offline queue (`noBackupFilesDir/scrobble-queue.json`).

---

## 6. Presentation Layer, UDF & Navigation

### ViewModel Decomposition & Unidirectional Data Flow

Screens consume immutable sealed `UiState` `StateFlow`s and one-shot `SharedFlow` notices; complex orchestration is extracted from ViewModels into pure or narrowly scoped collaborators:

| Screen / ViewModel | Collaborators | Architectural Highlights |
| :--- | :--- | :--- |
| `HomeViewModel` (`ui/home/HomeViewModel.kt`, `577` LOC) | `HomeSnapshotCoordinator` (`330` LOC), `HomeFeedLoader` (`747` LOC), `HomeWidgetGridBuilder` (`402` LOC), `HomeRediscoverEngine` (`655` LOC), `HomeActivityPortraitFiller` (`150` LOC) | `HomeSnapshotCoordinator.paintableSnapshot()` co-loads the account's disk snapshot and `HomeLayout` in parallel (bounded by `400 ms`) so cards paint on first frame without jumping. `HomeFeedLoader` publishes the fast local tier first while staging early remote blocks in an off-screen `draft`, then atomically `splice()`s network blocks as they finish while retaining stale blocks on partial errors. Edit mode freezes incoming feed updates in `frozenState`. |
| `LibraryViewModel` (`ui/library/LibraryViewModel.kt`, `385` LOC) | `LibraryTabDataLoader` (`747` LOC), `LibraryRevisionObservers` (`386` LOC), `LibrarySearchCoordinator` (`705` LOC), `LibrarySearchFolding.kt` (`61` LOC, `foldForLibrarySearch`), `LibrarySortPipeline` (`399` LOC), `LibraryMutationCoordinator` (`246` LOC), `LibraryCopyResolver` | Off-main-thread memoized sorting + ICU fast-scroll indexing (`sortDispatcher = Dispatchers.Default`), debounced latest-wins catalog/library/memory/music-link search, per-tab cache/pagination, and isolated reactive revision/sync/favorite/deletion observers. |
| `AlbumDetailViewModel` (`ui/detail/AlbumDetailViewModel.kt`, `417` LOC) | `AlbumTrackFavoritesCoordinator`, `AlbumNeoDbCoordinator`, `AlbumLinkCoordinator`, `AlbumScrapbookCoordinator` | Reactive scrapbook + linked-release merging (`AlbumLinkStore`), live noted-song sets via `flatMapLatest`, and isolated NeoDB review sync. |
| `NowPlayingViewModel` (`ui/nowplaying/NowPlayingViewModel.kt`, `497` LOC) | `NowPlayingLyricsController`, `NowPlayingAboutController`, `NowPlayingDevicesController`, `NowPlayingPlaylistPickerController`, `NowPlayingTrackActionsController` | Strips 4 Hz `position` / `bufferedPosition` ticks via `map { it.copy(position = 0L, bufferedPosition = 0L) }.distinctUntilChanged()` before combining `uiState` so pure playhead ticks never trigger full-screen recomposition; keeps `noteDraft` in Compose snapshot state for zero-latency IME composition. |

### Navigation Topology & Predictive Back Taxonomy

- **Shell Activity (`MainActivity`)**: Hosts root destinations (`Home`, `Library`) with `YoinButtonGroup` navigation, fullscreen shell overlays (`Now Playing`, `Memories`), and — on wide windows — a Navigation 3 right-hand detail column (`ui/navigation/pane/`).
- **Detail & Settings Activities**: `Settings`, `AlbumDetail`, `ArtistDetail`, and `PlaylistDetail` are standalone Activities on compact windows and reuse the same Composables inside the right column on wide windows.
- **Four Back Surface Classes**:
  1. `RootSection` (`Home`, `Library`) — never intercepts root back; preserves system back-to-home.
  2. `PushPage` (`Settings`, detail pages) — explicit top-bar back button + shared `DetailPredictiveBackCollapse` (`ui/detail/DetailPredictiveBackCollapse.kt`) and `BackMotionTokens` (`ui/navigation/back/BackMotionTokens.kt`: `PopPageScaleTarget = 0.9f`, `PopPageCornerRadius = ScreenCorners.radius`).
  3. `ShellOverlayDown` (`Now Playing`) — collapse-downward overlay sharing one progress controller across system back, drag dismiss, and dismiss button.
  4. `ShellOverlayUp` (`Memories`) — retreat-upward overlay (`MemoriesBackHandler.kt`) sharing one progress controller across nested-scroll drag and system back.
- **Deterministic back ownership**: Because Android's `OnBackPressedDispatcher` resolves enabled handlers by *registration order* rather than UI layering, `resolveShellBackOwner()` (`ui/navigation/back/ShellBackResolver.kt`) computes the single active `ShellBackOwner` (`NowPlaying`, `HomeEdit`, `DetailPane`, `Memories`, `None`) using priority plus side-by-side opening recency (`noteShellSurface`) so only the owning surface enables its handler.

---

## 7. Concurrency, Cancellation & Error Discipline

### `runSuspendCatching` & Structured Cancellation

Kotlin's stdlib `runCatching` catches `Throwable`, silently swallowing coroutine `CancellationException` and fatal JVM `Error`s. Yoin replaces it across coroutine code with `runSuspendCatching` (`app/src/main/java/com/gpo/yoin/util/Coroutines.kt`, `18` LOC — adopted at **237 call sites across 60 files** in `app/src/main`):

```kotlin
inline fun <T> runSuspendCatching(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (error: Exception) {
    Result.failure(error)
}
```

Three specialized cancellation patterns appear where simple propagation is insufficient:

1. **Non-cancellable optimistic rollback**: `FavoritesAndRatingsRepository.kt:276-284` rolls back local Room optimistic favorite writes inside `withContext(NonCancellable)` and clears `_favoriteOverrides` before rethrowing `CancellationException`.
2. **Timeout vs cancellation separation**: `PlaybackManager.kt:516-522` catches `TimeoutCancellationException` *before* `CancellationException` so a timed-out DLNA handoff surfaces `ConnectionPhase.Error` while caller cancellation propagates cleanly.
3. **Cancel-safe UI state**: `AlbumDetailViewModel.kt:259-267` rethrows `CancellationException` before mapping `Exception` to `AlbumDetailUiState.Error`, preventing cancelled loads from flashing transient error screens.

### Intentional `Throwable` / `LinkageError` Boundaries

Broad catches are restricted to explicit native, ML, or external-SDK IPC boundaries where JVM `Error` or SDK `RuntimeException`s represent optional hardware/process unavailability rather than logic bugs:

- **Native library / NPU linkage probes**: `SingRoutedModel.kt:95` catches `LinkageError` (`UnsatisfiedLinkError`) to fall back when a LiteRT native delegate cannot load; `AppleMusicValidationService.kt:112` catches `LinkageError` around MusicKit native checks.
- **On-device ML IPC**: `LyricHighlightModel.kt` and `NanoDiagnostics.kt` guard AICore / Gemini Nano calls where vendor ROM mismatches can throw `Throwable` across Binder/linkage seams.
- **External media SDK IPC**: `SpotifyConnectWebBridge.kt`, `SpotifyRemoteStartExecutor.kt`, `SpotifyUnreachableWatch.kt`, and `Media3QueueController.kt` guard SDK callback/IPC boundaries while still rethrowing `CancellationException` upstream.

### Testability Seams

Core classes inject `clock: () -> Long` (`YoinRepository`, `DetailCacheCoordinator`, `PlaybackPositionTracker`, `HomeViewModel`, `LibraryViewModel`, `AlbumDetailViewModel`, `NowPlayingViewModel`, `ContinueOn`) and dispatchers (`ioDispatcher` in `HomeSnapshotCoordinator`/`ContinueOn`, `sortDispatcher` in `LibraryViewModel`), avoiding hardcoded `System.currentTimeMillis()` or `Dispatchers.IO` coupling in domain state machines.

---

## 8. Honest Trade-Offs & Known Architectural Debt

1. **Three pre-KMP parallel forks between `:app` and `:shared`**:
   - **Cloud Sync**: `:app` runs `data/sync/` (`CloudSyncManager`, `SyncEngine`, Room `SyncDomainDao`) while iOS runs `:shared` `shared/src/commonMain/kotlin/com/gpo/yoin/shared/sync/` (`CloudSyncCore`, `SyncEngine`, `SyncStore`).
   - **Lyrics Providers**: `:app` runs OkHttp providers in `data/lyrics/` (`LyricsProviderRegistry`, `LrcParser`, NetEase/QQ/LRCLIB/Huawei) while iOS runs Ktor equivalents in `shared/src/commonMain/kotlin/com/gpo/yoin/shared/data/lyrics/` (`LyricsRegistry`).
   - **Subsonic & Playlist Transfer**: `:app` runs Retrofit/OkHttp in `data/remote/` (`SubsonicApi`) and `data/transfer/` (`TrackMatcher`, `RestoreReview`) while iOS and `:wear` run Ktor `shared/src/commonMain/kotlin/com/gpo/yoin/shared/data/subsonic/` (`SubsonicClient`) and `shared/src/commonMain/kotlin/com/gpo/yoin/shared/transfer/`.
   - *Trade-off & convergence path*: These subsystems predated `:shared` and are intentionally kept decoupled while `:shared`'s ObjC/Swift ABI (imported by `180` `.swift` files) stays frozen. Newer cross-platform features (MCU, Palette, `YoinTokens`, Note markup/editor, Backup/Portability, Open-in links, Memory search, Album About, Album Links, Echoes, Home layout/edit, Release marks, Now Playing chrome, On-device AI prompts) already run on a single `:shared` implementation; unifying Sync, Lyrics, and Subsonic onto `:shared` is planned as dedicated migrations so Android's OkHttp caches and Robolectric test coverage can move without breaking iOS ABI compatibility.

2. **Large cohesive Compose UI files vs extracted state logic**:
   - Refactoring decomposed 14 core state/service monoliths (`26,242` → `6,619` LOC, `-74.8%`; e.g., `LibraryViewModel.kt` `385` LOC, `AppleMusicSource.kt` `490` LOC) with **zero extracted logic collaborators exceeding `750` LOC** (`LibraryTabDataLoader.kt` is `747` LOC after extracting `LibraryRevisionObservers.kt` at `386` LOC).
   - By contrast, static SQL (`YoinDatabaseMigrations.kt`, `1,369` LOC) and layout-/motion-heavy Compose screens remain intentionally cohesive in large files (`NowPlayingScreen.kt` `6,091` LOC, `HomeEditorialContent.kt` `4,058` LOC, `LibraryScreen.kt` `3,274` LOC, `SettingsScreen.kt` `2,557` LOC, `AlbumScrapbookPage.kt` `2,441` LOC, `AlbumDetailScreen.kt` `2,310` LOC, `YoinNavHost.kt` `2,204` LOC) to keep tightly coupled transition coordinates, shared-element modifiers, and spring choreography readable together.

3. **Single SQLite database with composite multi-profile keys**:
   - Yoin stores all accounts in one `yoin-database` file rather than opening per-profile Room instances. Account-scoped tables enforce isolation via composite primary keys (`local_ratings(profileId, songId, provider)`, `album_ratings(profileId, albumId, provider)`, `detail_cache(profileId, kind, entityId)`) or indexed `(profileId, provider, ...)` columns (`play_history`, `activity_events`), whereas downloaded media metadata (`cache_metadata(songId, provider)`) intentionally shares cached audio files across profiles on the same provider. This enables fast cross-account features (Memory Ledger search, Echoes) and simple profile switching, at the cost of requiring every new DAO query and migration to filter explicitly on `profileId` and `provider`.
