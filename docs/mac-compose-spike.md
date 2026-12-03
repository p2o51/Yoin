# macOS on Compose Multiplatform: feasibility spike (2026-12-04)

> Since the spike: `mac/MusicKitBridge` became `mac/YoinMacPlayer` (the real player, bundle id
> `com.gpo.yoin.mac`); see `docs/mac-player.md`.

Branch `claude/mac-compose-spike`. Question: can the Mac app share the Android desktop shell's
Compose UI (owner's three-codebase plan: Compose for Android + desktop incl. Mac, Swift for
iPhone/iPad, Flutter for HarmonyOS/Windows), and can it still play Apple Music?

## What is in the branch

- `:shared` gets a `jvm()` target. `jvmMain` holds the six JVM actuals (copies of `androidMain`, except
  `traditionalToSimplified`, which passes text through: the JDK has no Traditional→Simplified
  transform; a real app adds ICU4J). All 792 `commonTest` tests pass on `:shared:jvmTest`.
  A `macosArm64()` native target would not help: a JVM process loads JVM bytecode only.
- `desktopApp/`: Compose Multiplatform 1.13.0 desktop (JVM) app. One window, 1440×900, drawn under
  the title bar: left `WideNavigationRail`, main grid, bottom player bar, on
  `MaterialExpressiveTheme` with the colour scheme from `:shared`'s MCU port (`ExpressiveRoles`).
  Uses `MotionScheme.expressive()`, `MaterialShapes` + `toShape()`, `LoadingIndicator`,
  `ButtonGroup`, `ToggleButton`, `LinearWavyProgressIndicator`, `YoinTokens` — all compile and draw
  on desktop with `org.jetbrains.compose.material3:material3:1.13.0`.
- `mac/MusicKitBridge/`: SwiftPM package. `libYoinMusicKitBridge.dylib` exports `@_cdecl` C functions
  over MusicKit (authorization, developer-token probe, optional app-supplied developer token,
  `ApplicationMusicPlayer` play / pause / status). `desktopApp` loads it with JNA
  (`AppleMusicBridge.kt`) and ships it in the app's resources.

```bash
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
./gradlew :desktopApp:run                                   # window (bridge: -Pyoin.musickitBridge=<dylib>)
./gradlew :desktopApp:createDistributable -Pyoin.jpackageJdk=$HOME/.gradle/jdks/temurin-25/Contents/Home
# → desktopApp/build/compose/binaries/main/app/Yoin.app (ad-hoc signed, ~130 MB unshrunk)
open -n --env YOIN_MUSICKITSELFTEST=1679278167 [--env YOIN_MUSICKITTOKEN=worker] --stderr /tmp/x.err Yoin.app
```

Android Studio's JBR has no `jpackage`, hence `yoin.jpackageJdk` for packaging only.

## Apple Music results (macOS 27.2, this MacBook, catalog song 1679278167)

| How the app was built / signed | Bundle id | Developer token | Result |
|---|---|---|---|
| `gradle run` (plain `java`, no bundle) | net.java.openjdk.java | system | auth OK, token **developerTokenRequestFailed** |
| `gradle run` | net.java.openjdk.java | Worker JWT via `MusicDataRequest.tokenProvider` | **plays** |
| packaged, ad-hoc | com.gpo.yoin.desktop.spike | system | auth OK, token failed |
| packaged, ad-hoc | com.gpo.yoin.desktop.spike | Worker JWT | **plays** |
| Apple Development cert, no profile | com.gpo.yoin.desktop.spike (no App ID) | system | token failed |
| Apple Development cert, no profile, no entitlements | com.gpo.yoin.mac | system | **plays** |
| Apple Development cert + "Yoin Mac Development" profile | com.gpo.yoin.mac | system | **plays** |
| Developer ID cert, hardened runtime (JIT entitlements), not notarized | com.gpo.yoin.mac | system | **plays** |

"Plays" = `ApplicationMusicPlayer` reported `playing` and its time advanced 1.3 s → 5.3 s.

- MusicKit's automatic developer token needs a code signature from team M75T74PTC4 **and** a bundle
  id registered with the MusicKit service. `com.gpo.yoin.mac` (registered for the SwiftUI YoinMac)
  already works; no provisioning profile or entitlement is needed for it.
- Without that, `MusicDataRequest.tokenProvider` (public and settable) takes Yoin's Worker JWT and
  catalog requests **and** `ApplicationMusicPlayer` playback both work, even unsigned. Useful for
  dev builds; a shipped app should use the App ID route.
- Authorization: `request()` returned `.authorized` in every run; no prompt was seen except that
  the first Developer ID launch waited > 30 s once (likely the system prompt) and was authorized on
  the next launch. A fresh Mac shows the prompt once; `NSAppleMusicUsageDescription` is in Info.plist.
- MusicKit work runs on the main actor; the AWT/AppKit main thread services it. Bridge calls must
  come from a background thread (they block until MusicKit answers).

## Porting the Android UI (counts from `app/src/main/java/com/gpo/yoin`, by imports)

1,025 Kotlin files: ui 550 (190k lines), data 324 (54k), player 104 (21k).

| ui/ files | count | meaning |
|---|---|---|
| pure common | 182 | Compose/Kotlin/:shared only, move as is |
| JVM-only (java.*, OkHttp) | 37 | fine on desktop JVM |
| resources only (`R.*`, `stringResource`) | 110 | mechanical switch to Compose Resources `Res.*` |
| light Android (Context, Intent, Build, Toast, LocalContext …) | 216 | expect/actual or injected platform interfaces |
| heavy (Media3, SDKs) | 5 | rewrite behind interfaces |

221 ui files import `data`, 44 import `player`, 76 reach `AppContainer`/`YoinApplication`, so the
data layer has to come along: data has 101 heavy files (Room 68 in `data/local`, 18 in `sync`;
Room 2.8 and DataStore are KMP, so this is a migration, not a rewrite), player has 38 heavy
(Media3, MusicKit Android, Spotify App Remote, Cast, DLNA, LiteRT Sing — all need a desktop player).
Resources: 2,422 strings × 2 locales, 51 drawables, Google Sans Flex fonts.

Available in Compose Multiplatform: material3 incl. Expressive APIs (1.13.0), material3-adaptive
(1.3.0), Navigation 3 (`org.jetbrains.androidx.navigation3` 1.2.0), lifecycle ViewModel (2.11.0),
Coil 3, graphics-shapes, Room, DataStore. Android-only: Media3, Glance, WorkManager, androidx.window,
Activity, Credential Manager / Play services, ML Kit, LiteRT NPU, Cast, the Spotify and Apple Music
AARs. Yoin Symbols' Kotlin (5 files) is plain Compose; it needs a KMP build, nothing else.

## Spotify and Navidrome on the Mac (notes, not built)

- Spotify: no App Remote on macOS. Web API Connect (as YoinMac does) — 21 of Android's 25
  `data/source/spotify` files have no Android import and run on the JVM; the OAuth activity needs a
  loopback-redirect or custom-scheme replacement. AppleScript to Spotify.app can start a URI locally
  (needs an Apple Events usage string and the user's Automation consent), as a fallback only.
- Navidrome: the `:shared` Subsonic client now runs on the JVM. Playback: extend the Swift bridge
  with AVQueuePlayer (FLAC/ALAC/AAC/MP3; gapless; plus `MPNowPlayingInfoCenter` / media keys, which
  a JVM player cannot provide) rather than VLCJ (bundled libVLC, ~100 MB, LGPL) or JavaFX Media
  (no FLAC).
