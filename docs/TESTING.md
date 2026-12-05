# Yoin Testing Strategy & Infrastructure

> **Snapshot**: Verified at commit `7071b0bb0` across `:app`, `:shared`, and `:wear`.  
> **Companion docs**: [`ARCHITECTURE.md`](ARCHITECTURE.md) (module boundaries, DI, state machines), [`ci-cd.md`](ci-cd.md) (CI secrets, signing, release pipelines).

---

## 1. Testing Philosophy & Pyramid

Yoin optimizes for **fast, deterministic JVM feedback** covering domain logic, Room migrations, ViewModel state machines, and cross-platform golden parity, while reserving expensive device/emulator runs for Compose touch gestures, Predictive Back ownership, and proprietary SDK integration.

```mermaid
flowchart TD
    T5["Tier 5: Opt-In Visual Renders, Perf & ONNX Model Parity (290 skipped by default via Assume.assumeTrue)"]
    T4["Tier 4: Instrumented Device / Emulator Tests (app/src/androidTest: 32 files, 57 @Test)"]
    T3["Tier 3: Cross-Platform Golden Parity (19 JSON fixtures + zip across JVM, iOS Simulator, HarmonyOS Dart)"]
    T2["Tier 2: Robolectric Room, Android & Compose Component Tests (264 files inside :app:testDebugUnitTest)"]
    T1["Tier 1: Fast JVM & KMP Unit Tests (:shared:testAndroidHostTest 793 tests in ~4.4s + pure-JVM :app tests)"]
    T5 --> T4 --> T3 --> T2 --> T1
```

### Verified Baseline Counts (`7071b0bb0`)

| Suite / Source Set | Files | Static `@Test` | Runtime JUnit Execution | Notes |
| :--- | ---: | ---: | :--- | :--- |
| `app/src/test` (`:app:testDebugUnitTest`) | `838` (`162,310` LOC) | `6,685` | `6,862` total (`6,572` pass, `290` skipped, `0` fail) | Includes `264` Robolectric files; `0` `@Ignore`, `0` commented-out assertions |
| `shared/src/commonTest` + `shared/src/androidHostTest` (`:shared:testAndroidHostTest`) | `115` + `20` (`29,881` LOC) | `771` + `22` | `793` pass (`93` suites, `0` fail, `~4.4 s`) | Pure KMP algorithms, FNV-1a cross-target digests, and golden generators/replays |
| `app/src/androidTest` (`:app:connectedAndroidTest`) | `32` | `57` | Device / emulator required | Compose gestures, Predictive Back ownership, MusicKit smoke/memory probes, Quad-AAC |
| `wear/src/test` | `7` | `36` | Wear JVM / screenshot suites | Companion stream catalog, watch logins, rotary crown & rating UI, screenshots |

### Cross-Platform Golden Parity Pipeline

Algorithmic parity across Android (`:app`), Apple (`iosApp/`), and HarmonyOS (`harmony/`) is enforced with deterministic fixtures in `shared/src/commonTest/resources/golden/` (`19` JSON files plus `backup-export-ios.zip`):

```mermaid
flowchart LR
    Gen["shared/src/androidHostTest/*GoldenTest.kt"] -->|"writes & verifies"| Gold["shared/src/commonTest/resources/golden/*.json (19 files)"]
    Gold --> Replay["shared/src/commonTest/*GoldenReplayTest.kt (JVM + iOS Simulator)"]
    Gold --> Pin["app/src/test/.../*PinTest.kt (Android app-path parity)"]
    Gold --> iOS["iosApp/YoinTests (Swift XCFramework wrappers)"]
    Gold --> Harmony["harmony/test/.../*_golden_test.dart (Flutter / Dart ports)"]
    Digest["CrossPlatformDigestTest (FNV-1a bit-exact digests)"] --> Replay
```

- `CrossPlatformDigestTest` (`shared/src/commonTest`) folds deterministic sweeps of MCU, Palette, Now Playing stage budgets, Album Spectrum, Fast Scroller math, and Scrapbook tilts into FNV-1a 64-bit digests that must match identically on JVM and `iosSimulatorArm64`.
- Android `*PinTest` suites (`13` files total, e.g., `AlbumAboutPinTest`, `BackupExportPinTest`, `NowPlayingChromePinTest`, `OnDeviceAiPinTest`, `ReleaseMarksPinTest`, `SearchPinTest`) run the exact golden vectors through Android's own mapping layers and resource wrappers to guarantee behavior never drifts during `:shared` migrations.

---

## 2. Running Tests & Quality Gates

### Core Commands

```bash
# Run all JVM unit tests across :shared and :app (same modules gated in CI)
./gradlew :shared:testAndroidHostTest :app:testDebugUnitTest

# Run a single test class or method pattern
./gradlew :app:testDebugUnitTest --tests "com.gpo.yoin.player.PlaybackManagerRoutingAndRecoveryTest"
./gradlew :app:testDebugUnitTest --tests "com.gpo.yoin.ui.home.HomeFeedLoaderTest.should_*"

# Run KMP tests on both JVM and iOS Simulator (macOS with Xcode)
./gradlew :shared:allTests

# Full local quality gate (matches .github/workflows/ci.yml)
./gradlew ktlintCheck :shared:testAndroidHostTest :app:testDebugUnitTest :app:lintDebug :app:assembleDebug

# Instrumented tests on a connected Android device or emulator
./gradlew :app:connectedAndroidTest
```

> **Why `:shared:testAndroidHostTest` instead of `:shared:testDebugUnitTest`?**  
> `:shared` uses the AGP Kotlin Multiplatform library plugin (`com.android.kotlin.multiplatform.library`) with `android { withHostTest {} }` in `shared/build.gradle.kts`. Unlike `:app`, it has no Android build-variant test tasks — its JVM host test task is `:shared:testAndroidHostTest` (which `./gradlew test` also includes).

### Prerequisites, Robolectric Caching & Heap Configuration

- **Sibling `yoin-symbols` repo**: `settings.gradle.kts` includes `../yoin-symbols/android` by default. Override with `-PyoinSymbolsDir=<path>` (used by `.github/workflows/ci.yml`).
- **Apple MusicKit AARs**: Proprietary AARs live under `app/libs/` (fetched in CI via `CI_ASSETS_TOKEN`). Fork and Dependabot PRs automatically skip compile/test/lint jobs with a summary warning and still run `ktlintCheck`.
- **Offline-safe Robolectric jars**: `app/build.gradle.kts` pins `org.robolectric:android-all-instrumented` jars for Robolectric `4.17` across SDKs `26`, `27`, `34`, `35`, and `36`, resolving them through Gradle (`:app:robolectricDepsProperties`) rather than letting Robolectric download unretried artifacts mid-test. CI pre-fetches them with retry backoff before executing `./gradlew test`.
- **Android Lint baseline**: `:app:lintDebug` enforces `app/lint-baseline.xml` and fails on any newly introduced lint error.
- **JVM & memory sizing**:
  - **CI (`.github/workflows/ci.yml` + `.github/actions/gradle-ci-memory/action.yml`)**: Temurin JDK 17 on 16 GB / 4-core runners with `org.gradle.jvmargs=-Xmx5g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC`, `kotlin.daemon.jvmargs=-Xmx4g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC`, and `org.gradle.workers.max=3`.
  - **Test worker (`app/build.gradle.kts`)**: `isReturnDefaultValues = true`, `isIncludeAndroidResources = true`, `maxHeapSize = "2g"`, `maxParallelForks = 1`, `forkEvery = 100` (recycles the Robolectric worker every 100 classes to bound metaspace/native memory), plus `--add-exports=java.base/jdk.internal.access=ALL-UNNAMED` for Robolectric 4.17's API 36 `ApplicationSharedMemory`.
  - **Local workstations**: `gradle.properties` keeps a conservative `-Xmx2048m` default. When running the full 5-task verification gate locally (e.g., under Android Studio JBR 21), raise Gradle and Kotlin daemon heaps:
    ```bash
    export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
    ./gradlew :shared:testAndroidHostTest :app:testDebugUnitTest :app:ktlintCheck :app:lintDebug :app:assembleDebug \
      -Dorg.gradle.jvmargs="-Xmx6g -XX:MaxMetaspaceSize=1g -Dfile.encoding=UTF-8" \
      -Pkotlin.daemon.jvmargs="-Xmx6g -XX:MaxMetaspaceSize=1g"
    ```

### CI Pipeline & Branch-Protection Gate (`.github/workflows/ci.yml`)

Every push to `main` and every pull request runs through a five-job workflow converging on one stable branch-protection aggregator (`ci`):

```mermaid
flowchart LR
    MK["musickit (checks CI_ASSETS_TOKEN)"] --> UT["unit-tests (robolectricDepsProperties + ./gradlew test)"]
    MK --> AL["android-lint (:app:lintDebug vs lint-baseline.xml)"]
    MK --> BD["build (assembleDebug APK)"]
    KL["ktlint (ktlintCheck, no secrets needed)"] --> Gate["ci (required status check)"]
    UT --> Gate
    AL --> Gate
    BD --> Gate
    MK --> Gate
```

- **Fork / Dependabot resilience**: Because Apple MusicKit AARs cannot be redistributed publicly, `musickit` gates `unit-tests`, `android-lint`, and `build` on `CI_ASSETS_TOKEN`; fork and Dependabot PRs emit a warning summary and still enforce `ktlint`, whereas a missing token on first-party branches fails fast.
- **Deterministic Robolectric prefetch**: `unit-tests` runs `./gradlew :app:robolectricDepsProperties` inside a 30s / 60s / 120s retry loop so transient Maven Central 429 rate limits never fail mid-suite, and caches resolved jars in Gradle's user home.

### Opt-In Suites (`Assume.assumeTrue` Gated)

`290` tests in `:app:testDebugUnitTest` intentionally skip under normal runs using `org.junit.Assume.assumeTrue` so CI stays fast and hermetic:

| Opt-In Switch | Suites Enabled | Purpose |
| :--- | :--- | :--- |
| `YOIN_RENDER_OUT=<dir>` (env var) | `*Renders.kt` (`AboutMotionRenders`, `AlbumHeaderRenders`, `AlbumLinkRenders`, `ArtistDiscographyRenders`, `ArtistHeaderRingRenders`, `CoverBandLabelRenders`, `EchoesHomeRenders`, `EmptyDoodleRenders`, `HomeGreetingSlideRenders`, `HomeTwoColumnRenders`, `NowPlayingChromeRenders`, `RatingColumnRenders`, `WidgetRenders`) | Robolectric PNG visual inspection snapshots |
| `YOIN_SHARE_RENDER_DIR=<dir>` (env var) | `ShareRenderTest.kt` | Share-card bitmap output verification |
| `YOIN_MEASURE_LIBRARY_PALETTE=1` (env var) | `LibraryPaletteGateTest.kt` | Robolectric frame-time measurement for Library palette gating |
| `YoinPerf.enabled` | `YoinPerfTest.kt`, `HomeSnapshotViewModelTest.kt` perf marks | Debug trace marker assertions |
| `-PyoinSingModel=<path>` / `-PyoinSingClipDir=<dir>` / `-PyoinSingPerf=true` | `LyraSingModelParityTest.kt`, `SingDspBenchTest.kt` | Desktop ONNX Runtime Lyra-Sing-Lite model parity & 3-minute song perf benchmark |
| `:app:recordGoldens` / `:app:verifyGoldens` | The `GoldenTest` category (below) | Android render goldens |

### Android Render Goldens (Roborazzi, `app/src/test/goldens/`)

Compared PNGs of Android UI, so moving UI code (the KMP `:ui:*` migration, K1–K7) proves Android's pixels did not change. Robolectric (native graphics) draws a fixed scene and [Roborazzi](https://github.com/takahirom/roborazzi) compares it with the PNG in git.

```bash
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
./gradlew :app:verifyGoldens   # fails on any changed golden; ~70 s warm on an M-series Mac
./gradlew :app:recordGoldens   # writes / rewrites app/src/test/goldens (review the PNG diff before committing)
```

- **What runs.** Tests in the JUnit category `com.gpo.yoin.golden.GoldenTest`, and nothing else: `app/build.gradle.kts` filters `testDebugUnitTest` to that category when the task names end in `Goldens` (or Roborazzi's own `recordRoborazziDebug` / `verifyRoborazziDebug` / `compareRoborazziDebug`, or `-Proborazzi.test.*`). Every other test run excludes the category, so `./gradlew test` and the CI gate don't pay for them. With `YOIN_RENDER_OUT` set they also run, as review renders.
- **What is covered (99 PNGs, 8.3 MB).**
  - `golden/ThemeGoldens` → `Theme/`: colour roles, type ramp, Google Sans Flex / rounded / serif cuts with CJK fallback, shape tokens (K1).
  - `golden/LeafComponentGoldens` → `LeafComponents/`: WaveProgressBar, press morph (MorphProgressShape steps and a held `rememberPressMorphShape`), edgeFade, RatingSlider + RatingFormat / DurationFormat, ScoreEmblem, dashedOutline, YoinMark, MarqueeText, MetaLine / MetaFlow, ExplicitBadge / ExplicitTitle (K4).
  - `golden/SeamComponentGoldens` → `SeamComponents/`: WidgetBackdropArtwork, LyricsDisplay, AboutReceipt / AboutParagraphSection, the album's stickies (StickyPile), NoteMarkupText, GrooveEmblem, MemoryPalette tones, Now Playing's aurora backdrop (K5).
  - 18 review-render tests that now also check goldens, tagged `@Category(GoldenTest::class)`: `AboutMotionRenders` (settled reveal only), `AlbumHeaderRenders`, `AlbumLinkRenders`, `ArtistHeaderRingRenders`, `CoverBandLabelRenders`, `EmptyDoodleRenders`, `LibraryCollectionRenders` (albums grid / list), `NowPlayingChromeRenders` (rest, lyrics, About), `RatingColumnRenders`, `TipDemoRenders` (scrapbook, rating, note demos).
  - Light and dark everywhere; English and Chinese wherever text shows (a component scene marked `textual`).
- **Comparison.** Roborazzi's default: a pixel fails when its colour moves more than 0.7 %, and one failing pixel fails the golden (no area tolerance). A deliberate 1 px shift in `dashedOutline` failed 9 goldens across 4 classes. A component sheet checks every scene before failing and lists each one that moved. Expected / actual / diff images land in `app/build/outputs/roborazzi/`, the report in `app/build/reports/roborazzi/`.
- **Determinism.** The paused Compose clock (`mainClock.autoAdvance = false`) runs a fixed time per scene, so springs land and endless animations (wave, marquee, aurora, loading indicators) are caught at the same moment every run. Fonts are the app's own Google Sans Flex plus Robolectric's bundled system fonts (CJK, serif). Golden runs set `user.timezone=UTC`, and a scene that prints a date uses `Goldens.FixedNow` instead of the wall clock. Covers are not loaded in the component sheets (fallback artwork over a backdrop from a fixed seed); `LibraryCollectionRenders` loads generated covers through Coil.
- **Platform.** The goldens are recorded on **macOS arm64** (where the K-package work and reviews happen). Robolectric's native graphics can anti-alias text differently on Linux x86, so CI checks them on a macOS runner too. Record on a Mac.
- **Adding one.** A component: a `GoldenScene` in the matching `golden/*Goldens.kt` (or a new class with `@Category(GoldenTest::class)` and the four theme × language tests). A review render: `Goldens.renderOut(...)` for its folder, `Goldens.saveRender(bitmap, file, "<Group>/<name>")` for the shot, `@Category(GoldenTest::class)` on the test. Then `recordGoldens`, look at the new PNGs, commit them.
- **Changing one on purpose.** `recordGoldens`, review the changed PNGs in the diff (`git diff --stat app/src/test/goldens`), and say in the PR why they changed. During the KMP migration the rule is: goldens unchanged.
- **CI.** [`.github/workflows/goldens.yml`](../.github/workflows/goldens.yml) runs `verifyGoldens` on PRs and `main` pushes that touch UI code, resources, `:shared` (tokens, palette), the goldens or the build. It is **not part of the `CI gate`** yet: a red goldens run is a signal to look at, not a merge blocker. It uploads the diff images when it fails. Make it required once it has proved stable on the runner.

---

## 3. Shared Test Infrastructure & Fixtures

Duplicate ad-hoc mocks and hand-rolled test harnesses were consolidated into single-source-of-truth utilities under `app/src/test/java/com/gpo/yoin/`:

| Harness / Fixture | Location | Responsibility & Consolidation |
| :--- | :--- | :--- |
| Domain model builders | `testutil/TestFixtures.kt` | Default-argument factories `testTrack`, `testAlbum`, `testArtist`, `testArtistDetail`, `testPlaylist`, `testProfile` |
| Provider fakes | `testutil/FakeMusicSource.kt` | Composable `FakeMusicSource`, `FakeMusicLibrary`, `FakeMusicMetadata`, `FakeWriteActions` (with `CompletableDeferred` gates, avoiding MockK `Result` value-class boxing issues; consolidated from 6+ duplicates), and `FakeMusicPlayback` |
| Repository harness & scope teardown | `testutil/TestYoinRepositoryFactory.kt` | `testYoinRepository(...)` and `TestScope.testYoinRepository(...)` shield repository/VM tests (`19` suites) from constructor churn (consolidated from 18 direct constructor calls across 16+ files); `CoroutineScope.cancelAndAwait(timeoutMs = 5_000L)` blocks on a `CountDownLatch` tied to `job.invokeOnCompletion` so `Dispatchers.IO` coroutines terminate before `database.close()` |
| Main dispatcher rule | `testutil/MainDispatcherRule.kt` | JUnit 4 `TestWatcher` installing a `TestDispatcher` (default `UnconfinedTestDispatcher()`) on `Dispatchers.Main` and resetting in `finished()` |
| Lifecycle fake | `testutil/TestLifecycleOwner.kt` | `LifecycleRegistry.createUnsafe`-backed `LifecycleOwner` for unit and Robolectric lifecycle tests (consolidated from 7 duplicates) |
| Profile storage fakes | `data/profile/InMemoryProfileFixtures.kt` | `InMemoryProfileDao` (with `CompletableDeferred` `holdReads`/`holdUpserts` gates and `failReads` fault injection) and `InMemoryActiveIdStore` (consolidated from 6 duplicates each) |
| Spotify App Remote fake | `player/FakeAppRemote.kt` | Configurable `AppRemoteConnector` fake (`answers`, `failWith`, `holdConnects`, `holdStateRead`) simulating connected, disconnected, and asleep Spotify apps (consolidated from 3 duplicates) |
| Google OAuth fake | `data/sync/FakeGoogleSyncAuthorizer.kt` | `GoogleSyncAuthorizer` fake recording `silentEmails` and `cleared` tokens (consolidated from 2 duplicates) |
| ViewModel scope cleanup | `ui/library/LibraryTestViewModelStore.kt` | Tracks test-created `ViewModel`s in a `ViewModelStore` so `@After` clears every `viewModelScope` *before* `MainDispatcherRule.finished()` resets `Dispatchers.Main`, eliminating cross-suite `Dispatchers.Main` leaks |

### `internal` Test Seams Replacing Java Reflection

All **37 Java reflection lines** across `PlaybackManager*Test` and `SpotifyConnectionStateMachineTest` were removed in favor of six narrow `internal` test methods on `PlaybackManager` (`player/PlaybackManager.kt:403-427`): `attachLocalControllerForTest`, `localControllerForTest`, `publishRemoteStateForTest`, `onSpotifyPlayerContextForTest`, `setPendingSpotifyHandoffForTest`, and `closeForTest`. Similarly, `ContinueOn` (`player/continueon/ContinueOn.kt`) exposes an `internal constructor` injecting `scope`, `io`, `clock`, and `askToPause`, allowing `ContinueOnPauseChannelTest` to run deterministically without `runBlocking` or wall-clock sleeps. The only remaining reflection in `app/src/test` is an unrelated Compose internal check (`AbstractComposeView.parentContext`) in `WaveProgressBarAmplitudeTest.kt`.

---

## 4. Determinism & Reliability Standards

Every new or refactored test suite adheres to five enforced standards (verified at `7071b0bb0`):

1. **Virtual time over wall clocks**: Coroutine suites run inside `kotlinx.coroutines.test.runTest` using `StandardTestDispatcher` or `UnconfinedTestDispatcher` with injectable `clock: () -> Long` and dispatchers (`ioDispatcher`, `sortDispatcher`). There are **0 non-opt-in `Thread.sleep` calls** across all `838` files in `app/src/test` (the only `2` occurrences live inside `Assume.assumeTrue`-gated render/benchmark suites: `EchoesHomeRenders.kt` and `LibraryPaletteGateTest.kt`).
2. **Deterministic synchronization primitives**: Async coordination uses `CompletableDeferred` (`68` test files), `CountDownLatch` (`12` files), and OkHttp `Dispatcher.idleCallback` (`DriveAppDataClientTest.kt:255`) rather than polling loops or timed sleeps.
3. **Turbine for Flow verification**: **`54` test files** use `app.cash.turbine` (`.test { awaitItem(); expectNoEvents(); cancelAndIgnoreRemainingEvents() }`) to assert exact emissions on `StateFlow`, `SharedFlow`, and `Channel`.
4. **Strict resource & scope teardown**:
   - Temp directories use JUnit `@get:Rule val tempFolder = TemporaryFolder()` (`22` files; `0` temp-file leaks).
   - Background scopes bind to `TestScope.backgroundScope` or explicitly invoke `cancelAndAwait()` / `PlaybackManager.closeForTest()` / `LibraryTestViewModelStore.clear()` in `@After` (`0` leaked `CoroutineScope(SupervisorJob()...)` instances).
   - Robolectric tests relying on `YoinApplication` benefit from `AppContainer.stopForTermination()` in `YoinApplication.onTerminate()`.
   - Room migration tests (`YoinDatabaseMigrationTest.kt`, `28` `@Test` cases through v39→v40) construct historical SQLite tables directly via `FrameworkSQLiteOpenHelperFactory`, execute `YoinDatabaseMigrations.ALL`, and delete their temporary DB in `@After`.
5. **Naming & assertion hygiene**: Tests follow `should_expectedBehavior_when_condition` (`6,252 / 7,478` tests = `83.6%` overall; `100%` of newly added tests). Zero `@Ignore` annotations exist across the repository.

### Canonical Patterns Used Across Suites

- **Turbine event assertions with `StandardTestDispatcher`** (as in `PlaybackManagerRoutingAndRecoveryTest.kt:221-260`): Pair `@get:Rule val mainDispatcherRule = MainDispatcherRule(StandardTestDispatcher())` with `runCurrent()` inside `flow.test { ... }` to verify exact emission deduplication (`awaitItem()` then `expectNoEvents()`) and call `manager.closeForTest()` in `@After`.
- **Race-free Room teardown**: When a test constructs a `YoinRepository` against an in-memory Robolectric Room database (`Room.inMemoryDatabaseBuilder(...).allowMainThreadQueries()`), either bind it to `TestScope.backgroundScope` via `testYoinRepository(...)` or call `repositoryScope.cancelAndAwait()` *before* `database.close()` in `@After` so in-flight `Dispatchers.IO` queries cannot race SQLite closure.
- **ViewModel teardown before `Dispatchers.resetMain()`**: Tests creating ViewModels that launch `Dispatchers.Default` work (e.g., `LibraryViewModel`'s `LibrarySortPipeline`) register them with `LibraryTestViewModelStore` and call `viewModelStore.clear()` in `@After` so `viewModelScope` cancels before `MainDispatcherRule.finished()` resets `Dispatchers.Main`.
- **Pure-JVM vs Robolectric rule**: Default to pure JVM JUnit tests (`isReturnDefaultValues = true` handles harmless `android.util.Log` calls). Add `@RunWith(RobolectricTestRunner::class)` only when exercising Room SQLite, `SharedPreferences`, `Context` resources, `MediaController`, `Bundle`, or Compose semantics.

Example pattern combining `MainDispatcherRule`, `FakeMusicSource`, `TestScope.testYoinRepository`, and Turbine (zero `Thread.sleep`, zero reflection, automatic scope teardown via `backgroundScope`):

```kotlin
@get:Rule
val mainDispatcherRule = MainDispatcherRule(StandardTestDispatcher())

@Test
fun should_emitUpdatedState_when_sourceChanges() = runTest {
    val source = FakeMusicSource()
    val repo = testYoinRepository(activeSource = MutableStateFlow(source))
    // Observe StateFlow / SharedFlow deterministically with Turbine
    repo.capabilities.test {
        assertEquals(source.capabilities, awaitItem())
        cancelAndIgnoreRemainingEvents()
    }
}
```

**Transparent accounting of remaining `runBlocking`**: `71` `runBlocking` call sites across `21` files remain in `app/src/test`, all bounded to real-I/O or framework boundaries rather than flaky timing: `21` in `player/sing/` (Lyra audio DSP), `15` in Compose/Robolectric UI bitmap/Glance bridges (`snapTo()`, `toImageBitmap()`, `Glance.compose()`), and `35` in MockWebServer/Coil/AI-timeout suites.

---

## 5. Coverage Map & Honest Gaps

### Unit Test Distribution (`app/src/test`, `7071b0bb0`)

| Package (`com.gpo.yoin.*`) | Files | Static `@Test` | Primary Focus |
| :--- | ---: | ---: | :--- |
| `ui` | `470` | `3,704` | ViewModels, screen state machines, Predictive Back, Compose layout/render checks |
| `data` | `236` | `2,065` | `YoinRepository` + 10 collaborators, providers, Room migrations, profiles, sync, backup |
| `player` | `92` | `775` | `PlaybackManager`, Spotify App Remote, Apple MusicKit, DLNA, ReplayGain, Continue On, Sing |
| `widget` | `8` | `49` | Glance widgets (`PlayWidget`, `MemoryWidget`), refresh & resume policies |
| `(root)` | `9` | `46` | `YoinImageLoader`, `SplitLayout`, `DesktopCaption.kt`, `StartedActivityCounter`, night-mode |
| `wear` | `3` | `18` | Phone-side Wearable Data Layer bridge (`WearBridge`, `WearCommandHandler`, `WearSnapshots`) |
| `shared` | `9` | `10` | `SharedParityTest`, `YoinTokensTest`, and pre-move `shared/reference/` parity fixtures |
| `util` | `1` | `8` | `CoroutinesTest` (`runSuspendCatching` cancellation & error invariants) |
| `di` | `1` | `7` | `AppStartupCoordinatorTest` |
| `perf` | `1` | `3` | `YoinPerfTest` |
| `testutil` | `8` | `0` | Shared test harnesses, fakes, fixtures, rules |
| **Total (`app/src/test`)** | **`838`** | **`6,685`** | **`6,862` runtime JUnit cases (`6,572` pass, `290` opt-in skip, `0` fail)** |

### Architectural Layer Coverage Matrix

| Layer | Representative Verified Test Suites | What Is Verified |
| :--- | :--- | :--- |
| **DI & Startup** | `di/AppStartupCoordinatorTest.kt`, `data/profile/SpotifyProviderStatusMonitorTest.kt` | Lazy startup migration ordering, `profileStartupDone`, pending-rating retries, sticky vs transient Spotify status composition |
| **Room & Migrations** | `data/local/YoinDatabaseMigrationTest.kt` | `28` `@Test` cases validating historical schema migrations up to v40 and composite `(profileId, provider, ...)` preservation |
| **Profiles & Encryption** | `data/profile/EncryptedProfileCredentialsCodecTest.kt`, `EncryptedCredentialsRoundTripTest.kt`, `FileBackedProfileCredentialsStoreTest.kt`, `ProfileManagerSwitchTest.kt`, `ProfileManagerMigrationTest.kt`, `ProfileManagerOrphanCredentialsTest.kt`, `ProfileManagerReconnectTest.kt` | `enc:v1:` AES-GCM envelope format/rejection, plaintext→file migration, atomic switch prepare/commit, orphan cleanup, revoked-grant reconnect |
| **Multi-Provider Sources** | `data/source/subsonic/SubsonicMusicSourceTest.kt`, `SubsonicMappersTest.kt`, `SubsonicReadCacheTest.kt`; `data/source/spotify/SpotifyMusicSourceTest.kt`, `SpotifyApiClientTest.kt`, `SpotifyPaginationTest.kt`, `SpotifyRateLimitGateTest.kt`, `SpotifyLibrarySyncCoordinatorTest.kt`, `SpotifySourceCachesTest.kt`; `data/source/applemusic/AppleMusicSourceTest.kt`, `AppleMusicCatalogMapperTest.kt`, `AppleMusicNameResolverTest.kt` | Provider mapping, pagination, 429 rate-limit gating, read caches, localized name resolution, release marks & dates |
| **Repositories & Caching** | `data/repository/YoinRepositoryTest.kt`, `DetailCacheCoordinatorTest.kt`, `AiSettingsResolverTest.kt`, `HomePoolCacheRepositoryTest.kt`, `LyricsRepositoryTest.kt`, `AboutRepositoryTest.kt`, `FavoritesAndRatingsRepositoryTest.kt`, `PlaylistRepositoryTest.kt`, `NotesAndMemoriesRepositoryTest.kt`, `PlaybackActivityRepositoryTest.kt` | Single-flight coalescing, SWR `Semaphore(2)` & 429 pause, optimistic favorite rollback on cancellation, multi-provider lyrics/translation fallback, AI v2 settings |
| **Playback & Routing** | `player/PlaybackManagerRoutingAndRecoveryTest.kt`, `PlaybackManagerDlnaHandoffTest.kt`, `PlaybackManagerLoadingStartTest.kt`, `PlaybackManagerScrobbleSessionTest.kt`, `PlaybackPositionTrackerTest.kt`, `PlayHistoryScrobbleTrackerTest.kt`, `ReplayGainAudioProcessorTest.kt`, `SessionQuickActionsTest.kt`, `SpotifyConnectionStateMachineTest.kt`, `SpotifyAppRemotePlayerStartTest.kt`, `SpotifyUnreachableWatchTest.kt`, `SpotifyTypedFailureMappingTest.kt`, `player/applemusic/MusicKitEndGateTest.kt`, `MusicKitStallWatchTest.kt`, `player/dlna/DlnaMedia3PlayerTest.kt`, `player/continueon/ContinueOnPauseChannelTest.kt` | `PlaybackHandle` routing, generation cancellation, mutex-serialized DLNA handoff, `ConnectionPhase` transitions, typed `SpotifyConnectFailure`, 4 Hz foreground ticker, ReplayGain DSP, Continue On TCP pause handshake |
| **Concurrency Utility** | `util/CoroutinesTest.kt` | `runSuspendCatching` propagation of `CancellationException` and JVM `Error`s vs wrapping `Exception`s |
| **Presentation / ViewModels** | `ui/home/HomeFeedLoaderTest.kt`, `HomeSnapshotCoordinatorTest.kt`, `HomeWidgetGridBuilderTest.kt`, `HomeRediscoverEngineTest.kt`, `HomeActivityPortraitFillerTest.kt`; `ui/library/LibraryViewModelTest.kt`, `LibraryTabDataLoaderTest.kt`, `LibraryRevisionObserversTest.kt`, `LibrarySearchCoordinatorTest.kt`, `LibrarySortPipelineTest.kt`, `LibraryMutationCoordinatorTest.kt`; `ui/detail/AlbumDetailViewModel*Test.kt`, `ArtistDetailViewModelTest.kt`, `PlaylistDetailViewModel*Test.kt`; `ui/nowplaying/NowPlayingViewModel*Test.kt`, `NowPlaying*ControllerTest.kt`; `ui/memories/MemoriesViewModelTest.kt`, `MemoriesDeckCoordinatorTest.kt`; `ui/settings/SettingsViewModelTest.kt`, `ServiceSetupViewModelTest.kt`, `AiSettingsViewModelTest.kt`, `sync/CloudSyncViewModelTest.kt`, `sync/CloudDataViewModelTest.kt`, `sync/BackupViewModelTest.kt`, `sync/TransferViewModelTest.kt`, `backup/PlaylistBackupViewModelTest.kt`, `backup/PlaylistBackupsViewModelTest.kt` | **`25 / 29` (`86.2%`)** non-excluded ViewModels directly unit-tested: tiered Home feed loading, snapshot co-load, off-thread Library sorting/search, Now Playing controllers, Memories deck, Cloud Sync & Backup |
| **Navigation & Predictive Back** | `ui/navigation/back/ShellBackResolverTest.kt`, `BackMotionTokensTest.kt`, `MemoriesBackMathTest.kt`, `SheetWindowBackTest.kt`; plus `androidTest/ui/detail/DetailBackOwnershipTest.kt`, `androidTest/ui/navigation/back/OverlayOpeningReferenceTest.kt` | Back owner priority & side-by-side recency, Predictive Back curves/thresholds, overlay opening continuity |
| **Cloud Sync & Golden Parity** | `data/sync/CloudSyncManagerTest.kt`, `SyncGoldenFixtureTest.kt`, `drive/DriveAppDataClientTest.kt`; `shared/src/androidHostTest/*GoldenTest.kt`, `shared/src/commonTest/*GoldenReplayTest.kt` (`AlbumAbout`, `AlbumLink`, `Echoes`, `HomeDrag`, `HomeEditGestures`, `HomeGrid`, `HomeLayout`, `NoteMarkup`, `NowPlayingChrome`, `OnDeviceAi`, `Portability`, `ReleaseMarks`, `ReleaseTwins`, `MemorySearch`, `ShareCards`, `SyncPurge`), `CrossPlatformDigestTest`; `app/src/test/.../ui/theme/McuGoldenFixtureTest.kt`, `PaletteParityTest.kt` | Deterministic sync merge/purge, byte-identical portability/export pins, and 3-platform (Android / iOS / HarmonyOS) algorithm parity |

**Remaining untested ViewModels (4 / 29, intentionally low-leverage / SDK-coupled)**: `AppleMusicValidationViewModel` (`AndroidViewModel` tightly bound to Apple's `AuthenticationFactory`), `LandingScope` (Compose onboarding scope holder), `SpotoolfyStepViewModel` (onboarding step), and `SpotoolfyRecapViewModel` (import recap screen).

### Honest Coverage Boundaries (Requires Physical Device / Emulator QA)

JVM and Robolectric suites cannot substitute for real-hardware validation in six areas:

1. **Spotify App Remote IPC & Connect handoff**: Real Binder binding to the installed Spotify APK, background wake behavior, OAuth PKCE redirects, and switching playback to external Spotify Connect hardware speakers.
2. **Apple MusicKit Android SDK & DRM**: Widevine/MusicKit streaming playback, storefront entitlements, and native JavaCPP memory budgets (partially covered on-device by `app/src/androidTest/.../player/applemusic/`).
3. **LAN DLNA / UPnP discovery & renderer quirks**: Multicast SSDP discovery and real third-party AVTransport SOAP responses across consumer speakers/TVs (`docs/validation/dlna-2026-10-20.md`).
4. **Google Drive live OAuth & multi-device sync**: Interactive Credential Manager / Play Services token authorization and real concurrent Android ↔ iOS ↔ HarmonyOS Drive `appDataFolder` merges.
5. **On-device ML & hardware acceleration**: AICore Gemini Nano inference (`LyricHighlightProcessor`, `AboutFollowUpGenerator`) and LiteRT NPU/GPU delegate execution for Sing vocal separation (`:sing-model-pack`).
6. **Wear OS companion & visual motion feel**: Real Bluetooth/Wearable Data Layer pairing (`:wear`), rotary crown haptics, and 120 Hz spring/Predictive Back visual smoothness across phone, foldable, and desktop windows.
