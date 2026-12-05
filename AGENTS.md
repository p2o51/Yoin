# AGENTS.md

## Scope

This file applies to the entire repository.

## Project

This repository is **Yoin**, a local-first, multi-provider music client spanning four platforms behind a shared product and design baseline:

- **Android (`app/`)** — Kotlin + Jetpack Compose client focused on MD3 Expressive, immersive surfaces, and continuous motion (`0.6.3` / `versionCode 28` on `main`). Serves as the primary UI, motion, and behavior reference across platforms.
- **HarmonyOS (`harmony/`)** — Flutter + ArkTS native modules in `main` (phones, foldables, and HarmonyOS 2-in-1). See [`harmony/AGENTS.md`](harmony/AGENTS.md) and [`harmony/README.md`](harmony/README.md).
- **iOS / iPadOS & macOS (`iosApp/` + `:shared`)** — Kotlin Multiplatform `:shared` core plus SwiftUI (`iosApp/`, supporting iPhone, iPad, and iPad-on-Mac multiplatform on `main`; native `YoinMac` is frozen).
- **macOS desktop app (`desktopApp/` + `mac/YoinMacPlayer`)** — Compose Multiplatform desktop on JDK 21 over `:shared`'s `jvm()` target, with a Swift player library (MusicKit, AVFoundation) over JNA; not released yet (aimed at `0.8.0`). See [`docs/mac-ui.md`](docs/mac-ui.md) and [`docs/mac-player.md`](docs/mac-player.md).

All platforms share the same multi-provider model: Subsonic/OpenSubsonic, Spotify, and Apple Music sit behind `MusicSource` (and platform equivalents).

`docs/design.md` is the source of truth for UI and product decisions, and [`docs/platforms.md`](docs/platforms.md) tracks 4-platform architecture, capability coverage, and parity gaps. If the design doc and local code disagree, follow the design doc unless the task explicitly requires a different direction.

## Build & Run

Android (from repo root):

- `./gradlew assembleDebug` builds the debug APK.
- `./gradlew test` runs unit tests.
- `./gradlew connectedAndroidTest` runs instrumented tests.
- `./gradlew ktlintCheck` runs lint checks.
- `./gradlew ktlintFormat` formats Kotlin sources.

macOS desktop app (JDK 21, e.g. Android Studio's JBR): `./gradlew :desktopApp:run` and `./gradlew :desktopApp:test` (see `docs/mac-ui.md`). `-Pyoin.desktop=false` leaves `:desktopApp` out of the build (the Android CI jobs use it).

For HarmonyOS (`flutter analyze && flutter test`, release HAP) see [`harmony/README.md`](harmony/README.md); for iOS/macOS and `:shared` XCFramework builds on the iOS line see `iosApp/README.md` and `iosApp/docs/shared-kmp.md`.

## Tech Stack

- **Android (`app/`)**:
  - Kotlin, Jetpack Compose. The shell (Home, Library, Now Playing, Memories) is one Activity (`MainActivity`); Settings and the detail pages are Activities of their own, and on wide windows a detail page opens in the shell's right column (Navigation 3)
  - Material 3 stable plus scoped MD3 Expressive opt-in where needed
  - Media3, MediaSession, CacheDataSource
  - Room for local persistence
  - MVVM with `ViewModel`, `StateFlow`, and `UiState` sealed hierarchies
- **HarmonyOS (`harmony/`)**: Flutter for OpenHarmony, Riverpod, and ArkTS native channels (`AVPlayer`, `AVSession`, continuous task, storage); see [`harmony/AGENTS.md`](harmony/AGENTS.md).
- **macOS desktop (`desktopApp/`)**: Compose Multiplatform desktop + Material 3 (JVM, JDK 21), `:shared` via `jvm()`, Swift player (`mac/YoinMacPlayer`) over JNA, JSON local store (`LocalStore`) and Keychain secrets; see [`docs/mac-ui.md`](docs/mac-ui.md).
- **iOS / iPadOS / macOS (`iosApp/` + `:shared`)**: Kotlin Multiplatform (`:shared` static `YoinShared.xcframework` for MCU, Palette, `YoinTokens`, layout/transfer/sync helpers) + SwiftUI (Liquid Glass, single-window adaptive dock and detail column); see [`docs/platforms.md`](docs/platforms.md).

## Icons

- Every UI icon is `com.gpo.yoin.symbols.YoinSymbols.*` from Yoin Symbols, which Gradle builds from the sibling checkout `../yoin-symbols` (`includeBuild` in `settings.gradle.kts`); CI and release builds check out `p2o51/yoin-symbols` at `main` and pass `-PyoinSymbolsDir=yoin-symbols`, so a merged icon change reaches the next build with nothing to bump. Locally, `git -C ../yoin-symbols pull` brings it in.
- Do not draw icons in the app (`ImageVector.Builder`, `addPathNodes`, `PathParser` glyphs, icon-like `Canvas` drawings) and do not copy `YoinSymbols.kt`, drawables or SVGs into this repo. The same rule holds in PiliPaw, WeiPaw, CronPaw and PipePaw.
- Missing a symbol? Add it in `../yoin-symbols` first, following its `CONTRIBUTING.md` ("Requesting or adding a symbol from an app") and its `add-symbol` skill, then use it here. Merge the yoin-symbols pull request before the Yoin one that uses the symbol; renaming or removing a symbol needs Yoin and the Paw apps updated in the same round.
- Brand marks (the service logos in `ui/settings/ServiceMarks.kt`, the mascot) are artwork, not symbols, and stay in the app.

## Core Product Constraints

### Animation is mandatory

Animation quality is the app's primary differentiator.

- Every meaningful screen transition and interaction must animate.
- Do not introduce hard cuts when a transition should exist.
- Prefer spring-based motion.
- Use spatial springs for movement and size changes.
- Use effect springs for color and alpha changes.
- Do not default to tween-based motion for core navigation and surface changes.

### MD3 Expressive is intentional, not optional

When a task touches Expressive components, tokens, or motion APIs:

- Check `docs/design.md` first.
- Do not guess newer MD3 Expressive behavior.
- Do not silently replace an Expressive design with standard Material 3.

### YAGNI applies

Only build what is in the MVP or explicitly requested.

Do not add out-of-scope features such as podcast, radio, chat, user management, jukebox, bookmarks, shares, video, or phase-2 playlist CRUD unless the task explicitly asks for them.

### Theme defaults

- Theme follows the system dark/light setting (`isSystemInDarkTheme()`). The default scheme takes the wallpaper's hue and builds a SPEC_2025 Expressive scheme from it (`ui/theme/DefaultColorScheme.kt`); a grey wallpaper or pre-API 31 starts from Yoin's violet. There is no in-app theme override today.
- Playing-state palette extraction may replace global color tokens.
- Color changes should animate, not snap.

## Architecture & Code Style

- Follow Kotlin naming conventions.
- Public Composables should provide a `@Preview` unless there is a concrete reason not to.
- Keep Composables stateless by default and hoist state to ViewModels.
- Prefer feature-based package structure.
- Prefer `StateFlow` over `LiveData`.
- Keep provider-specific transport code in `data/remote/<provider>/` (`data/remote/` itself holds Subsonic, `data/remote/applemusic/` Apple Music; Spotify's Web API client predates this rule and lives in `data/source/spotify/`).
- Keep Room entities and local persistence code in `data/local/`.
- Use `sealed interface` and `data class` patterns for UI state modeling.

## Multi-Provider Architecture

The data layer is built to support multiple music backends behind a single provider-agnostic interface. The abstraction, Profile/Room plumbing, neutral domain models, Repository migration, playback handle split, and Settings profile switcher are all landed, and three providers ship. What is left is listed under "Remaining phases".

### Core abstractions

- `data/model/` — neutral domain models used by every provider. `MediaId`namespaces every remote id as `(provider, rawId)`; `Track`, `Album`, `Artist`, `Playlist`, `Lyrics`, `SearchResults`, `Starred`, `CoverRef`, and `PlaybackHandle` all carry `MediaId`s. Do not leak provider-shaped DTOs (e.g. `com.gpo.yoin.data.remote.Song`) across this boundary.
- `data/source/MusicSource` — the provider interface. Sliced by concern (`MusicLibrary`, `MusicMetadata`, `MusicWriteActions`, `MusicPlayback`) and gated by a `Capability` set so the UI can hide affordances a provider can't support (e.g. five-star rating for Spotify). `MusicPlayback.handleFor(track)`returns a `PlaybackHandle`: `DirectStream(uri)` for servers the player can stream directly (Subsonic), or `ExternalController(...)` for providers that require delegation (Spotify App Remote).
- `data/source/subsonic/SubsonicMusicSource` — first provider. Ships.
- `data/source/spotify/SpotifyMusicSource` — second provider. Owns OAuth via `SpotifyOAuthActivity`, the Web API integration (search, playlists, saved items, album/artist detail, library and playlist writes), and App Remote playback through `player/SpotifyAppRemotePlayer`.
- `data/source/applemusic/AppleMusicSource` — third provider. Reads through `data/remote/applemusic/`; MusicKit playback is wrapped as a Media3 player in `player/applemusic/`.

### Profiles & credentials

- `data/local/Profile` + `ProfileDao` — Room-backed list of configured accounts. Each profile carries a `provider` token and an opaque `credentialsJson` blob. Multiple profiles per provider are allowed (e.g. two Subsonic servers).
- `data/profile/ProfileCredentials` — sealed, `@Serializable`. Add a subtype per provider (`Subsonic`, `Spotify`, ...).
- `data/profile/ProfileCredentialsCodec` — serialises credentials. Profiles store them through `EncryptedProfileCredentialsCodec` (AndroidKeyStore AES-GCM) as per-profile files under `noBackupFilesDir/profile_credentials/`; `PlaintextProfileCredentialsCodec` only reads rows written before encryption landed.
- `data/profile/ProfileManager` — owns the profile list and the active profile. Exposes `activeProfile: StateFlow<Profile?>` and `activeSource: StateFlow<MusicSource?>`. On profile switch, disposes the previous source and builds a new one. `runStartupMigrations()` runs on app start. (The v3 `server_config` table and its migration into a Profile are gone; only the v5→v6 Room migration that drops the table remains.)

### Room schema & the `provider` column

Every table that references a remote entity id carries a `provider` column and, where applicable, includes it in the primary key. This prevents cross- provider collisions when two profiles are configured.

- `local_ratings` — composite PK `(profileId, songId, provider)`; `cache_metadata` — composite PK `(songId, provider)`.
- `play_history`, `activity_events` — `provider` as a regular column.
- Default value for migrated rows and for Kotlin defaults is `MediaId.PROVIDER_SUBSONIC`.
- Tables that hold one account's data also carry `profileId`, so two accounts on the same provider stay apart.

When adding a new table that references remote ids, always include a `provider: String` column. DAO queries must filter on the id, `provider` and, for per-account data, `profileId` (see `LocalRatingDao.getRating`, `PlayHistoryDao.getMostRecentPlay`, `CacheMetadataDao.getBySongId`).

### When implementing a new feature that hits a remote backend

1. If the feature maps to an existing `MusicLibrary` / `MusicMetadata` / `MusicWriteActions` / `MusicPlayback` method, reuse it.
2. If it needs a new capability, add a method to the appropriate sliced interface in `data/source/MusicSource.kt`, declare a matching `Capability`, and implement it in every `MusicSource` subclass. Providers that cannot support it return `Result.failure(UnsupportedOperationException)`.
3. If the feature needs local persistence of remote ids, add a `provider`column to the Room entity and include it in the DAO signature.
4. Gate UI affordances on `source.capabilities.contains(Capability.X)` so providers that don't support the feature degrade gracefully.

### Current landed state

- `YoinRepository` runs over `ProfileManager.activeSource` and exposes `capabilities: Flow<Set<Capability>>` and `currentCapabilities()`.
- ViewModels and Composables consume `data.model.*` neutral models and gate provider affordances through `ServiceFeatureCatalog` / `MusicSource.capabilities` (Favorites, Library Add, Album Save, Playlist Read/Write/Import, Lyrics, Stream Quality, ReplayGain, Offline Downloads, Play Reporting). Five-star ratings are intentionally local-first (`local_ratings`) for every provider and sync via Google Drive (Subsonic also pushes server-side).
- `PlaybackManager` branches on `PlaybackHandle` and routes a Spotify `ExternalController` to `SpotifyAppRemotePlayer`; an Apple Music one (`ControllerType.APPLE_MUSIC_KIT`) plays through the Media3 controller of `AppleMusicPlaybackService`. `PlaybackState` carries `connectionPhase` (`Idle` / `Connecting` / `Ready` / `Error`) plus `pendingTrack` so Spotify doesn't fake "already playing" before the first real `PlayerState` arrives from App Remote.
- Spotify connect failures are typed (`SpotifyConnectFailure.NoClientId`, `SpotifyAppMissing`, `PremiumRequired`, `AuthFailure`, `TransportFailure`) and surface through `PlaybackManager.events` — `YoinNavHost` collects them into an actionable snackbar at the shell level.
- `SpotifyMusicSource` supports library browsing, search, playlists, artist follow, album save, Made For You (`SpotifyMadeForYou` via App Remote `ContentApi`), and multi-language name lookup (`SpotifyNameLanguages` + `MusicBrainzIsrcClient`) for lyrics; `AppleMusicSource` supports catalog/library search, personal mixes (`MadeForYouKind.AppleMix`), track library add, playlist import, and storefront name resolution.
- `SettingsScreen` lists, switches and deletes accounts, with a deep-linkable `focusSection` entry point (`SettingsActivity.intent`). Adding or editing an account — Spotify OAuth and the runtime Spotify Client ID included — happens on that service's own page (`ui/settings/service/ServiceSetupActivity`), with provider-specific playback/storage settings gated in `ProfileServiceSettings`.

### Remaining phases

- Phase A (**done**) — Spotify Web API content & write actions in `SpotifyMusicSource`, including Made For You (`SpotifyMadeForYou`) and localized name lookup (`SpotifyNameLanguages` + `MusicBrainzIsrcClient`).
- Phase B (**done**) — App Remote playback plumbing (`SpotifyAppRemotePlayer`, `ConnectionPhase`, typed failures, `ExternalController` dispatch, idle wake, Spotify Connect device display, shell snackbar actions, Client ID onboarding) and Apple Music MusicKit playback (`AppleMusicSource` + `AppleMusicPlaybackService`).
- Phase C (**done in `0.6.3`**) — capability-gated UI & settings via `YoinRepository.capabilities` and `ServiceFeatureCatalog` across Now Playing, Library, Detail pages, `DetailMenu`, `TrackMenu`, `OfflineToggle`, `SessionQuickActions`, `SourceScrobbleTarget`, and `ProfileServiceSettings`.
- Phase D (**Android core done; cross-platform parity & QA ongoing**) — `EncryptedProfileCredentialsCodec` (`noBackupFilesDir/profile_credentials/`), `FileAiProviderStore` (`noBackupFilesDir/ai_provider.json`) for non-Gemini AI v2 keys, Spotify `NeedsReconnect` / revoked-grant recovery, removal of `LegacyViewCompat.kt`, and multi-provider playlist backup & restore (`data/backup/`, `data/transfer/`). Remaining work focuses on closing 4-platform parity gaps across Android, iOS/iPadOS, macOS, and HarmonyOS (tracked in [`docs/platforms.md`](docs/platforms.md) and [`docs/integrations/provider-alignment.md`](docs/integrations/provider-alignment.md)) and real-device QA.

## Tips Follow Every Feature

The owner's rule (2026-11-06): a feature PR updates the in-app Tips (`HomeBubbleTip` in `ui/home/HomeBubbleSay.kt`, demos in `ui/tips/`) without being asked.

- A new gesture or a hidden way in gets its own tip, with a demo phone built from the app's real components.
- A change to what an existing tip shows moves that tip's `updated` day (it comes back unread) and refreshes its line. A wording change alone keeps the day.
- Tip copy (title and one short line, Chinese and English) is written by Gemini/Argon on the Mac through `.argon/agy-yoin`, never by Claude. Use its words as given.
- Ship the tip in the same PR as the feature.

## Docs Follow Every Feature And Release

The owner's rule (2026-11-18): documentation ships with the feature and before every release.

- Any PR adding or changing user-facing features, provider behavior, settings, shortcuts, or limits MUST update the corresponding `docs/` spec (`docs/design.md`, `docs/platforms.md`, `docs/integrations/provider-alignment.md`, `docs/cloud-sync.md`, `docs/playlist-transfer.md`, `docs/i18n/zh-glossary.md`, plus `harmony/docs/` or `iosApp/docs/` when platform-specific) in the same PR.
- If a feature ships on one platform first, log the cross-platform gap in [`docs/platforms.md`](docs/platforms.md).
- **Every Version Release (`0.x.y`) MUST include a Documentation Sync step** before sign-off (see `.agents/skills/release-docs-sync/SKILL.md`):
  1. `docs/` specs and the 4-platform matrix match shipped code;
  2. `README.md` & `README.zh-CN.md` version numbers and feature bullets are updated;
  3. `.agents/skills/write-copy/references/01-yoin-facts-and-terms.md` is updated for new terms, AI behavior, and privacy/storage facts;
  4. `yoin-site` (`public/docs.html`, `public/zh/docs.html`, `public/privacy.html` if data flows/SDKs/AI changed, `public/changelog.html`, `public/zh/changelog.html`, `public/index.html`, `public/zh/index.html`, `public/licenses.html`, `public/zh/licenses.html`) is updated alongside Argon release notes.

## Prototypes Before Every Release

The owner's rule (2026-11-24): **before each release, update the prototypes of the screens that changed (`design/hifi`), then export the site visuals with `export.mjs`; never hand-draw app UI for the site.** The Hi-Fi prototypes in [`design/hifi/`](design/hifi/README.md) are built from components with the app's real tokens, strings and demo catalogue; every picture of the app's UI on yoin-site (changelog figures and anything else) is exported from them.

- Update the changed screens' components from the release branch's code (the app wins over `docs/design.md`); add the new states, plus a "Before <version>" state from the replaced code when the changelog shows a before/after. Check with `node design/hifi/build.mjs` and `node design/hifi/tools/shoot.mjs <page>`, in light / dark and EN / 中文.
- Write `design/hifi/site/<version>.json` and export into the yoin-site worktree: `node design/hifi/export.mjs --batch design/hifi/site/<version>.json --out <yoin-site worktree>/public/media/changelog/<version>` (needs `playwright-core` on `NODE_PATH`). One state: `node design/hifi/export.mjs --page album --state "page=scrapbook&at=receipt" --frame phone --theme light --lang zh --catalog real`. The site uses the real catalogue (`--catalog real`: the owner's library with the real covers from yoin-site's `public/img/music`, English content on the English page, Chinese on the Chinese one); the default demo catalogue is for Notion.
- The prototype changes and the export list ship in the release PR; the WebPs and the `public/spot.js` entry ship in the yoin-site PR. Steps in full: `design/hifi/README.md`, "How to update before a release".

## Testing

- ViewModels: unit test Flow behavior, preferably with `turbine`.
- Composables: use previews and UI tests for key interactions.
- API layer: test parsing with mocked responses.
- Test names should follow `should_expectedBehavior_when_condition`.

## Navigation Model

- The shell is one Activity (`MainActivity`); its root destinations are Home and Library.
- Settings and detail pages are separate Activities. On a wide window a detail page opens in the shell's right column instead (`ui/navigation/pane/`).
- Now Playing is a fullscreen shell-owned overlay.
- Bottom navigation is `YoinButtonGroup`, the app's own Expressive button group.

`.claude/skills/predictive-back/SKILL.md` is the current doctrine for back and screen transitions. The sections below give the taxonomy and intent; where mechanics differ, the skill and the code win.

## Predictive Back Is Part Of The Product

Back behavior is not a generic navigation detail. It is part of the page experience and must feel consistent across the app.

For every returnable screen:

- The user should see a clear destination preview or recovery direction during system back.
- Gesture progress must directly drive UI state.
- Cancel and commit must use the same motion tokens.
- Custom dismiss gestures and system predictive back must share one controller.
- Pages of the same class must use the same back language.

Do not implement a page by starting with UI. First classify its back surface.

## Back Surface Types

Every new page must belong to exactly one of these categories.

### RootSection

Examples: `Home`, `Library`.

- Root content, not a pushed page
- Do not intercept root back for local UI behavior
- Must preserve system back-to-home behavior
- Do not wrap it in a local predictive back surface

### PushPage

Examples: `Settings`, `AlbumDetail`, `ArtistDetail`, `PlaylistDetail`

- Is its own Activity (a detail page is a column entry on wide windows), never a second route/overlay model of the same page
- Must use the shared PushPage back implementation
- Must expose an explicit back affordance, usually the top app bar back button
- Feature screens must not implement raw `PredictiveBackHandler`
- Do not invent page-local back curves, thresholds, scales, or corner behavior

### ShellOverlayDown

Example: `Now Playing`

- Shell-owned overlay, not a regular route
- Back semantics are "collapse downward to host/anchor"
- System predictive back, drag-to-dismiss, and dismiss buttons must share one controller
- Do not maintain multiple primary displacement states

### ShellOverlayUp

Example: `Memories`

- Shell-owned secondary surface
- Back semantics are "retreat upward to the home/host surface"
- System predictive back and gesture dismissal must share one controller
- Nested scroll is only an input source, not a separate motion system

## Required Design Questions Before Implementing A Screen

Before building a new page, answer these five questions:

1. Which back surface type is it?
2. Where does back return to?
3. Does it need an explicit back button?
4. Does it support gesture dismissal, and if so, does that gesture share the same controller as system predictive back?
5. Does it fully reuse the existing back tokens, motion, and wrappers?

If these are not answered, implementation is not ready.

## Existing Repository Constraints

- `Shell` owns the root experience and immersive overlays.
- `Settings` and detail pages are separate Activities (detail pages become column entries on wide windows).
- `Now Playing` and `Memories` are shell overlays, not ordinary routes.
- Default to `PushPage` unless the screen clearly expands from or collapses back into a shell-owned anchor.
- Do not model the same page as both a route and an overlay.
- Keep `Now Playing` as a shell overlay; do not reintroduce mixed route/overlay behavior.
- `Settings` must align with other pushed pages and always expose a clear back affordance.

## Hard Prohibitions

- Do not write raw `PredictiveBackHandler` directly in feature screens such as detail, settings, now playing, memories, or other feature packages unless the task is explicitly about back infrastructure.
- Do not implement system back and drag dismissal as separate motion systems.
- Do not add new back-related magic numbers in feature screens.
- Do not omit the explicit back button on `PushPage`.
- Do not consume root back in a way that breaks system back-to-home animation.

## Required Implementation Patterns

### PushPage

- Add an Activity (for a detail page, also its column entry in `ui/navigation/pane/`).
- Use the shared push-page back implementation for its class (see the predictive-back skill).
- Provide a top-level back icon.
- Route explicit back clicks and system back to the same destination.

Prefer existing shared infrastructure such as:

- `DetailPredictiveBackCollapse` and `BackMotionTokens`
- `ShellBackResolver`
- Shared back controllers
- Shared motion tokens such as `YoinMotion`

### Shell overlays

- Dismiss button, system back, and gesture input must feed the same controller.
- The screen should read one primary progress/displacement model.
- Shared element, scrim, and shell feedback should stay in the same progress family whenever possible.

## Pre-Submission Checklist For Screen Work

Before considering a screen task done, verify:

- The page type is explicit.
- The back destination is explicit.
- No feature screen contains raw `PredictiveBackHandler`.
- No new back magic numbers were introduced.
- The page does not maintain multiple primary displacement states.
- `PushPage` screens expose an explicit back button.
- Gesture dismissal and system back share one controller.
- Root back-to-home behavior is preserved.
- Shared back wrappers, tokens, and motion systems were reused.

## Output Expectations

When producing code for this repository:

- Prefer clear, directly usable Compose code.
- Do not scatter temporary back logic through page implementations.
- Preserve repository-wide consistency over one-off cleverness.
- Optimize for all pages feeling like they belong to the same motion system.