<div align="center">

<img src="docs/media/yoin-mark.svg" alt="Yoin" width="84" height="84">

# Yoin

**Sound after sound.**

A local-first, multi-source native music client across Android, iOS, iPadOS, macOS, Windows, Wear OS, and HarmonyOS — sharing color, layout, and domain logic through Kotlin Multiplatform.

[![CI](https://github.com/p2o51/Yoin/actions/workflows/ci.yml/badge.svg)](https://github.com/p2o51/Yoin/actions/workflows/ci.yml)
![Platforms](https://img.shields.io/badge/platforms-Android%20%C2%B7%20iOS%20%C2%B7%20iPadOS%20%C2%B7%20macOS%20%C2%B7%20Windows%20%C2%B7%20Wear%20OS%20%C2%B7%20HarmonyOS-1e293b)
![Stack](https://img.shields.io/badge/core-Kotlin%202.4%20%C2%B7%20Swift%206%20%C2%B7%20KMP%20%C2%B7%20Flutter-6d28d9)
![Tests](https://img.shields.io/badge/tests-14%2C800%2B%20automated-0f766e)
[![License](https://img.shields.io/badge/license-Apache--2.0-334155)](LICENSE)

[简体中文](README.zh-CN.md) · [Website](https://yoin.gojyuplus.com) · [Docs](https://yoin.gojyuplus.com/docs.html) · [Architecture](#architecture) · [Engineering highlights](#engineering-highlights) · [Testing](#testing--cross-platform-parity) · [Build](#build) · [Engineering notes](https://yoin.gojyuplus.com/#notes)

</div>

---

Yoin is the native rewrite and successor to Spotoolfy, designed with Material 3 Expressive in mind for phones, foldables, tablets, watches, and desktops. Listen across your own server (Subsonic / OpenSubsonic), Spotify, and Apple Music in one interface, and keep what each song meant to you.

## Platform & module map

| Module | Platform & status | Stack | Role |
| :--- | :--- | :--- | :--- |
| [`:app`](app/) | **Android** `0.6.5` · [Google Play closed testing](https://yoin.gojyuplus.com) | Kotlin 2.4.21, Jetpack Compose, Material 3 Expressive, Nav 3, Media3, Room (v46), Glance | Phone, foldable, tablet, and desktop/ChromeOS client (`minSdk 26`, `compileSdk 37`) |
| [`:shared`](shared/) | **Cross-platform KMP core** | Kotlin Multiplatform (`YoinShared.xcframework`, `jvm()`), Ktor, `kotlinx.serialization` | Single source of truth for MCU `SPEC_2025` color roles, `YoinTokens`, layout/gesture math, note markup/editor, backup/import, music-link parsing, and lyric credits |
| [`iosApp/`](iosApp/) | **iOS, iPadOS & macOS** `0.6.5` · TestFlight | Swift 6.0 (strict concurrency), SwiftUI, iOS 26 Liquid Glass, MusicKit, CloudKit, WidgetKit, ActivityKit | Native iPhone & iPad app (runs on Apple silicon Macs as Designed for iPad), linking `YoinShared.xcframework` |
| [`desktopApp/`](desktopApp/) | **macOS & Windows desktop** · in development (`0.8.0`) | Compose Multiplatform desktop + Material 3 (JDK 21 / JBR), `:shared` via `jvm()`, Swift player on macOS (`mac/YoinMacPlayer`), `libVLC` over JNA + SMTC on Windows | Native desktop client for Navidrome / Subsonic, Apple Music (macOS), and Spotify Connect, with Google Drive cloud sync shared with Android ([`docs/windows.md`](docs/windows.md)) |
| [`:wear`](wear/) | **Wear OS** · companion | Compose for Wear OS | Watch companion sharing `:app`'s `applicationId` |
| [`harmony/`](harmony/) | **HarmonyOS** · in development | Flutter for OpenHarmony (`3.41.10-ohos`, Dart `3.11.5`), ArkTS (`AVSession`, form cards) | Phones, foldables, and HarmonyOS 2-in-1 PCs (DevEco API 26) |
| [`:sing-model-pack`](sing-model-pack/) | **On-demand ML asset pack** | LiteRT `2.4.0` (Play AI Pack / Apple ODR) | On-device vocal separation running on Tensor TPU, GPU, or CPU (`0 MB` in the base binary) |
| [`yoin-symbols`](https://github.com/p2o51/yoin-symbols) | **Companion icon repo** | 173 rounded line icons (`1.5` stroke) | One source compiled to Jetpack Compose, Android Views, iOS SF Symbol templates, Flutter, Figma, and SVG |

## Architecture

- **Provider isolation ([`MusicSource.kt`](app/src/main/java/com/gpo/yoin/data/source/MusicSource.kt)):** Subsonic / OpenSubsonic, Spotify, and Apple Music all implement a neutral `MusicSource` interface and map into shared domain models. Each provider declares a `Capability` set so the UI adapts to what the active source supports without provider-specific branching leaking into screens.
- **Manual lazy DI ([`AppContainer.kt`](app/src/main/java/com/gpo/yoin/AppContainer.kt)):** Dependency wiring is split into four lazy graphs — [`StorageGraph`](app/src/main/java/com/gpo/yoin/di/StorageGraph.kt), [`NetworkGraph`](app/src/main/java/com/gpo/yoin/di/NetworkGraph.kt), [`PlaybackGraph`](app/src/main/java/com/gpo/yoin/di/PlaybackGraph.kt), and [`FeatureGraph`](app/src/main/java/com/gpo/yoin/di/FeatureGraph.kt) — keeping `Application.onCreate()` light and allowing accounts to swap providers cleanly at runtime.
- **Local-first storage & schema discipline ([`YoinDatabase.kt`](app/src/main/java/com/gpo/yoin/data/local/YoinDatabase.kt), [`YoinDatabaseMigrations.kt`](app/src/main/java/com/gpo/yoin/data/local/YoinDatabaseMigrations.kt)):** Ratings, notes, listening history, and Inbox entries live on-device in Room (schema **v46** with **45 ordered migrations**, **40 entities**, and exported schemas; API keys live outside Room in AndroidKeyStore-backed `noBackupFilesDir`). Optional cross-device sync uses your own Google Drive (`appDataFolder`) or private iCloud database (CloudKit) with no Yoin backend server.
- **Shared KMP core ([`shared/`](shared/src/commonMain/kotlin/com/gpo/yoin/shared/)):** Color quantization, Material Color Utilities (`SPEC_2025` Expressive roles), design tokens (`YoinTokens`), Now Playing height budgets, fast-scroller math, Scrapbook tilts, note markup/editor state, backup/transfer rules, and music-link parsers live once in `:shared`, consumed by Android, `:desktopApp` (`jvm()`), and Apple platforms via `YoinShared.xcframework`.

```mermaid
flowchart TD
    UI["Native UI Shells<br/>Compose (Android / Wear / Mac / Windows) · SwiftUI (iOS / iPadOS) · Flutter (HarmonyOS)"]
    UI --> VM["State & ViewModels"]
    VM --> Shared["YoinShared (KMP)<br/>MCU · Palette · YoinTokens · Layout math · Notes · Backup · Links"]
    VM --> Repo["Repository & Lazy DI Graphs<br/>Storage · Network · Playback · Feature"]
    Repo --> PM["ProfileManager (runtime source swap)<br/>MusicSource + Capability"]
    PM --> Sub["Subsonic / OpenSubsonic"]
    PM --> Spo["Spotify (Web API + App Remote / Connect)"]
    PM --> App["Apple Music (MusicKit)"]
    Repo --> Local[("Local-First Storage<br/>Room v46 (45 migrations) · Keychain · DPAPI<br/>Sync: Google Drive appDataFolder / CloudKit")]
    VM --> Play["Playback & On-Device ML"]
    Play --> Stream["Media3 · AVPlayer · libVLC · OHOS AVPlayer"]
    Play --> Remote["Spotify App Remote · Apple MusicKit"]
    Play --> Sing["LiteRT 2.4.0 Vocal Separation (TPU / GPU / CPU)"]
```

## Engineering highlights

- **One navigation bar that never leaves.** The same floating bar becomes a bottom bar on a phone, a centered bar on a tablet, and a bar that spans two columns when a detail page opens beside the library. Each slot's width comes from one pure function, so no frame shows a gap.
  [`YoinButtonGroup.kt`](app/src/main/java/com/gpo/yoin/ui/component/YoinButtonGroup.kt) ·
  [`FloatingBottomBar.kt`](app/src/main/java/com/gpo/yoin/ui/component/FloatingBottomBar.kt) ·
  [`WindowAdaptiveRuntime.kt`](app/src/main/java/com/gpo/yoin/ui/experience/WindowAdaptiveRuntime.kt)
- **Predictive back built from AOSP's own numbers.** Outside the two-column layout, detail pages are separate Activities. Their back gesture ports the platform's cross-activity animation constant for constant, so leaving a page feels like the system did it while the navigation bar stays pixel-still underneath.
  [`BackMotionTokens.kt`](app/src/main/java/com/gpo/yoin/ui/navigation/back/BackMotionTokens.kt) ·
  [`DetailPredictiveBackCollapse.kt`](app/src/main/java/com/gpo/yoin/ui/detail/DetailPredictiveBackCollapse.kt) ·
  [`DetailBackEntering.kt`](app/src/main/java/com/gpo/yoin/ui/navigation/back/DetailBackEntering.kt)
- **A covered window that stopped drawing (~80% → ~20% CPU).** A Perfetto trace showed that the window behind a detail page still rendered every frame. Pausing its frame clock brought expanded lyrics on a Pixel Tablet from ~80% CPU down to ~20%.
  [`CoveredWindowAnimationGate.kt`](app/src/main/java/com/gpo/yoin/ui/experience/CoveredWindowAnimationGate.kt) ·
  commit [`ec1dc15f`](https://github.com/p2o51/Yoin/commit/ec1dc15f03526272141c228a46c0ef02995f195f)
- **Bit-exact cross-platform parity via golden fixtures.** Shared color roles (1,152-role MCU golden suite) and 23 cross-platform JSON golden fixtures (layout budgets, note markup, `@` mention ranking, backup/import, lyric credits, music links, share cards) are replayed across JVM, iOS Simulator, and HarmonyOS Dart so behavior stays aligned across three native UI stacks.
  [`shared/src/commonTest/resources/golden/`](shared/src/commonTest/resources/golden/)
- **On-device ML with zero base-binary bloat.** Sing vocal separation ships via Play AI Pack (`:sing-model-pack`) on Android and Apple On-Demand Resources (`sing_model_v1`) on iOS, running on LiteRT `2.4.0` (Tensor TPU, GPU, or CPU). On-device lyric highlights and greetings use ML Kit GenAI Prompt (Gemini Nano) on Android and Apple Intelligence / Foundation Models on iOS.

### Design & engineering notes

- [**Testing “About” on 499 songs**](https://yoin.gojyuplus.com/blog-499.html) ([中文](https://yoin.gojyuplus.com/zh/blog-499.html)) — Benchmarking web search providers and models across 499 tracks, nine genres, and three eras to find where accuracy, restraint, and speed meet.
- [**The navigation bar that never leaves**](https://yoin.gojyuplus.com/blog-bar.html) ([中文](https://yoin.gojyuplus.com/zh/blog-bar.html)) — Keeping a single floating navigation bar pixel-still across windows, breakpoints, and predictive back.
- [**Pre-save: Yoin**](https://yoin.gojyuplus.com/blog-presave.html) ([中文](https://yoin.gojyuplus.com/zh/blog-presave.html)) — From Spotoolfy to a native rewrite: where Yoin came from and what lives inside it.

## Testing & cross-platform parity

| Suite | Scope | Count | Runner / CI |
| :--- | :--- | ---: | :--- |
| **Android JVM & Robolectric** (`:app`) | Domain logic, 45 Room migrations, Compose UI & state machines | 7,100+ | `./gradlew :app:testDebugUnitTest` (GitHub Actions `unit-tests`) |
| **Android Instrumented** (`:app`) | On-device DB & integration checks | 57 | `./gradlew :app:connectedDebugAndroidTest` |
| **Shared KMP** (`:shared`) | MCU 1,152-role color parity, Ktor/LRC, 23 JSON golden replays | 820+ | `./gradlew :shared:allTests` (JVM + iOS Simulator) |
| **Desktop** (`:desktopApp`) | Layout rules, store/sync, Swift/libVLC & Spotify Connect player, popup/UI tests | — | `./gradlew :desktopApp:test` (GitHub Actions `desktop` & `desktop-windows`) |
| **iOS / iPadOS** (`iosApp/YoinTests`) | Swift 6 strict-concurrency logic, Sync, Notes, Focus, Inbox, golden replays | 2,170+ | `xcodebuild test -scheme Yoin` |
| **HarmonyOS** (`harmony/test`) | Dart ports of `:shared` math/schemas, widgets, golden replays | 4,660+ | `flutter test` |
| **Wear OS** (`:wear`) | Watch companion state & sync tests | 36 | `./gradlew :wear:testDebugUnitTest` |

Every pull request runs a 7-job GitHub Actions pipeline ([`.github/workflows/ci.yml`](.github/workflows/ci.yml)): `ktlint`, `unit-tests`, `android-lint`, `build`, `musickit`, `desktop`, and aggregate `ci` (plus [`.github/workflows/desktop-windows.yml`](.github/workflows/desktop-windows.yml) for Windows `libVLC` smoke tests & MSI packaging).

## What Yoin does

### Leave a trace on the music you hear

Write down how an arrangement, a lyric, or a mix makes you feel — even a fan chant. As ratings and notes add up, the albums you return to become **Memories** of their own.

- **Quick ratings (`0.1` precision):** Slide the rating bar beside the cover to score tracks and albums.
- **Timestamped notes & Scrapbook:** Pin notes to the exact second in a track, tag songs/albums/artists with `@`, and collect notes and song stories in each album's **Scrapbook**.
- **Album Memories & All Memories:** Albums you rate across most tracks or annotate become Memories with a record-groove emblem and listening diary; pull down on Home or open **All Memories** to browse your listening history.
- **Focus mode:** Tap the cover to enter a full-screen ink-pool backdrop drawn from the artwork, with line-by-line synced lyrics across phone and tablet orientations.
- **Inbox:** Save albums you want to hear next, scan or enter physical album barcodes to look them up, and archive with undo.
- **Music tools, kept on a short leash:** Line-synced lyrics with translation, **About** credits/recording background via your own AI & search API keys, and **What others say** (NeoDB rating distributions and listener reviews with optional two-way sync).

### All your music, in one place

Sign in to several servers, Spotify, and Apple Music accounts at once, and switch between them without signing out.

- **Your own server:** Direct streaming from Navidrome, Gonic, and other OpenSubsonic servers with original quality, ReplayGain, and offline downloads.
- **Spotify:** Reads your personal library and Made For You radios, controlling playback through the Spotify app or Spotify Connect (plus a live track capsule on Android Home for one-tap switching).
- **Apple Music:** Browses your library and the full catalog natively through Apple MusicKit.
- **Quick switching & desktop input:** Long-press the avatar in the top bar and slide to switch accounts, tap **In Your Other Libraries** on Home to switch and play in one step, or drive playback and navigation with keyboard shortcuts and pointer hover on tablets, Macs, Windows, HarmonyOS PCs, and ChromeOS.
- **Local-first storage & sync:** No ads and no Yoin account. Ratings, notes, and listening history stay on-device; music-source credentials and third-party AI keys are stored encrypted on-device (excluded from Android system backup; Keychain on Apple platforms; system asset store on HarmonyOS). Ratings, notes, and playlist backups sync through your own Google Drive (`appDataFolder`) or private iCloud database (CloudKit).

## Tech stack

<details>
<summary><strong>Full per-platform stack & dependency versions</strong> (click to expand)</summary>

### Shared Kotlin Multiplatform (`:shared` → `YoinShared.xcframework`)
- **Design & layout engine:** Material Color Utilities (`SPEC_2025` Expressive color roles), `androidx.palette` color-cut quantizer port, `YoinTokens` (layout, typography, motion, glass), Now Playing column budget, album spectrum, fast-scroller math, Scrapbook FNV-1a tilts, note markup/editor, backup/import rules, music-link parser, lyric credits
- **Networking & serialization:** Ktor `3.4.3` (`OkHttp` on Android, `Darwin` / `NSURLSession` on iOS), `kotlinx.serialization` `1.12.0`, `kotlinx.coroutines` `1.10.2`

### Android (`app/`, versions in [`gradle/libs.versions.toml`](gradle/libs.versions.toml))
- **Core:** Kotlin `2.4.21`, AGP `9.2.1`, `minSdk 26`, `targetSdk 36`, `compileSdk 37`
- **UI & Motion:** Jetpack Compose (BOM `2026.11.01`), Material 3 `1.5.0` (Expressive APIs), Material 3 Adaptive `1.3.0`, `androidx.window` `1.5.1`, Navigation 3 `1.1.2`, Glance `1.2.0`
- **Playback & ML:** Media3 `1.11.1` (`MediaSession` + Cast), Spotify App Remote, Apple MusicKit, LiteRT `2.4.0` (Tensor TPU / GPU / CPU), ML Kit GenAI Prompt `1.0.0-beta5` (Gemini Nano)
- **Storage, Network & Tests:** Room `2.8.5` (schema v46), AndroidKeyStore AES-GCM & `noBackupFilesDir` (profile credentials, NeoDB & AI provider keys), Google Drive `appDataFolder`, Retrofit `3.0.0`, OkHttp `5.5.1`, Coil `3.4.0`, JUnit 4, Robolectric `4.17`, Turbine `1.2.1`, MockK `1.14.11`

### iOS, iPadOS & macOS (`iosApp/`, config in [`iosApp/project.yml`](iosApp/project.yml))
- **Core & UI:** Swift `6.0` (strict concurrency), SwiftUI, iOS `26` (Liquid Glass + custom Metal shaders), iPad two-column adaptive layout, XcodeGen
- **Playback:** `AVPlayer` + `MPNowPlayingInfoCenter` / `MPRemoteCommandCenter`, `MusicKit` for Swift, `SpotifyiOS` `5.0.1` App Remote + Web API
- **Storage, Sync & On-Device AI:** Keychain, `GoogleSignIn` `9.2.0` (`drive.appdata`), Apple iCloud (CloudKit private DB with 4-step verified migration), Apple Intelligence / Foundation Models, WidgetKit & ActivityKit (`YoinWidgets`), Share Extension (`YoinShare`)

### macOS & Windows desktop (`desktopApp/`, in development)

- **UI & Runtime:** Compose Multiplatform desktop + Material 3 on JDK 21 (JetBrains Runtime), `:shared` through its `jvm()` target
- **Playback & System:** Swift library on macOS (`mac/YoinMacPlayer`: MusicKit, `AVQueuePlayer`, Now Playing and media keys) over JNA; `libVLC 3.0.24` over JNA (`LibVlcJna.kt`) + Windows System Media Transport Controls on Windows ([`docs/windows.md`](docs/windows.md)); Spotify as a Connect remote (`SpotifyConnectPlayer`)
- **Storage & Sync:** Keychain (macOS) or DPAPI-encrypted secrets (Windows), atomic JSON store, and Google Drive `appDataFolder` sync shared with Android

### HarmonyOS (`harmony/`)
- **UI & Runtime:** Flutter for OpenHarmony (`3.41.10-ohos`, Dart `3.11.5`), DevEco Studio API 26
- **Native Modules:** ArkTS audio playback, `AVSession`, background tasks, and home-screen form cards

</details>

## Build

### Android (`:app`)

Requires JDK 17+ (Android Studio's bundled JBR works) and Android SDK API 37 (`compileSdk`), plus two external dependencies:

1. **Apple MusicKit for Android:** Download `musickitauth-release-1.1.2.aar` and `mediaplayback-release-1.1.1.aar` from Apple Developer and place them in `app/libs/` (see [`app/libs/README-apple-music.md`](app/libs/README-apple-music.md)).
2. **Yoin Symbols:** Clone [p2o51/yoin-symbols](https://github.com/p2o51/yoin-symbols) beside this repository (`../yoin-symbols`), or pass `-PyoinSymbolsDir=<path>`.

```bash
./gradlew assembleDebug   # debug APK
./gradlew test            # unit tests (:app, :shared, :wear)
./gradlew ktlintCheck     # style check
```

<details>
<summary><strong>iOS (<code>iosApp/</code>) &amp; HarmonyOS (<code>harmony/</code>) build steps</strong></summary>

- **iOS / iPadOS:** Requires Xcode 26+ and `xcodegen`. The Xcode scheme pre-action builds `:shared` into `YoinShared.xcframework` automatically:
  ```bash
  cd iosApp && xcodegen generate && xcodebuild -project Yoin.xcodeproj -scheme Yoin build
  ```
- **HarmonyOS:** Requires DevEco Studio 26.0.0+ (API 26) and Flutter for OpenHarmony; see [`harmony/README.md`](harmony/README.md).

</details>

For service setup (Subsonic, Spotify Client ID, Apple Music developer token endpoint), see the [user docs](https://yoin.gojyuplus.com/docs.html). See [`CONTRIBUTING.md`](CONTRIBUTING.md) and [`docs/ci-cd.md`](docs/ci-cd.md) for the PR and release flow.

## License

[Apache-2.0](LICENSE). Third-party notices are in [`NOTICE`](NOTICE).
