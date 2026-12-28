import java.util.Properties
import javax.inject.Inject

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.ktlint)
    alias(libs.plugins.roborazzi)
    id("yoin.musickit-large-id")
    id("yoin.musickit-relro")
}

val releaseKeystorePropertiesFile = (
    findProperty("yoinReleaseKeystoreProperties") as String?
        ?: System.getenv("YOIN_RELEASE_KEYSTORE_PROPERTIES")
        ?: "${System.getProperty("user.home")}/.yoin/yoin-upload-keystore.properties"
    ).let(::file)

val releaseKeystoreProperties = Properties().apply {
    if (releaseKeystorePropertiesFile.isFile) {
        releaseKeystorePropertiesFile.inputStream().use(::load)
    }
}

fun releaseKeystoreProperty(name: String): String? =
    releaseKeystoreProperties.getProperty(name)?.takeIf { it.isNotBlank() }

val hasReleaseKeystore = listOf(
    "storeFile",
    "storePassword",
    "keyAlias",
    "keyPassword"
).all { releaseKeystoreProperty(it) != null }

val releaseTaskRequested = gradle.startParameter.taskNames.any { taskName ->
    taskName.contains("Release", ignoreCase = true) &&
        // releaseDebugSigned deliberately signs with the debug key — it must
        // not trip the upload-keystore guard below.
        !taskName.contains("ReleaseDebugSigned", ignoreCase = true)
}

// Sing's LiteRT models come from the Play AI Pack :sing-model-pack (on demand, per device group), so the base
// APK carries none. -PyoinSingBundledModels=true also bundles them in the APK (assets/sing/bundled/<group>/,
// copied from the pack at build time) for builds Play doesn't install: Yoin Nano, the debug-signed release
// APKs, local test builds. Off by default; never on for a Play upload.
val singBundledModels = providers.gradleProperty("yoinSingBundledModels").orNull == "true"

// Song recognition in the Inbox (听歌识曲, docs/design.md › Inbox). Apple's ShazamKit Android SDK is a developer
// download that can't be redistributed, so like MusicKit it is gitignored (app/libs/README-shazamkit.md says where
// to get it). With app/libs/shazamkit-android-*.aar present, the ShazamKit recognizer in src/shazamkit/ is built in;
// without it src/noShazamkit/ stands in, the app never offers recognition, and nothing else changes.
val shazamKitAar: File? = file("libs")
    .listFiles { f -> f.isFile && f.name.startsWith("shazamkit-android-") && f.name.endsWith(".aar") }
    ?.maxByOrNull { it.name }

// -PyoinFakeRecognizer=true: debug builds offer recognition with a scripted fake (no microphone audio, no Apple),
// to try the Inbox's listening states on a device without the AAR or a token. Never in release builds.
val fakeRecognizer = providers.gradleProperty("yoinFakeRecognizer").orNull == "true"

// -PyoinPlexTv=http://127.0.0.1:32499: debug builds ask this address instead of plex.tv, to try a Plex account on a
// device against a made-up server (adb reverse brings the port there). Never in release builds.
val fakePlexTv = providers.gradleProperty("yoinPlexTv").orNull.orEmpty()

if (releaseTaskRequested && !hasReleaseKeystore) {
    throw GradleException(
        "Release signing requires ${releaseKeystorePropertiesFile.path}. " +
            "See docs/release-0.5-closed-test.md for the local upload-key setup."
    )
}

composeCompiler {
    // :shared value types used as composable parameters (see the file).
    stabilityConfigurationFiles.add(layout.projectDirectory.file("compose-stability.conf"))
}

android {
    namespace = "com.gpo.yoin"
    // Compose foundation 1.13 (BOM 2026.11) needs the 37.1 minor SDK.
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.gpo.yoin"
        minSdk = 26
        targetSdk = 36
        versionCode = 57
        versionName = "0.6.5"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        val spotifyClientId = (project.findProperty("spotifyClientId") as String?).orEmpty()
        buildConfigField("String", "SPOTIFY_CLIENT_ID", "\"$spotifyClientId\"")

        // Web OAuth client ID from the same Google Cloud project as the Android clients (public, not a
        // secret). -PgoogleWebClientId= (blank) keeps Cloud sync on the AuthorizationClient chooser alone.
        val googleWebClientId = (project.findProperty("googleWebClientId") as String?)
            ?: "747031130557-pnsffrq2rbmrhn5jq6ipamcdgtb5b6p3.apps.googleusercontent.com"
        buildConfigField("String", "GOOGLE_WEB_CLIENT_ID", "\"$googleWebClientId\"")
        buildConfigField("boolean", "NANO_TEST", "false")
        buildConfigField("boolean", "SING_BUNDLED_MODELS", singBundledModels.toString())
        buildConfigField("boolean", "FAKE_SONG_RECOGNIZER", "false")
        buildConfigField("String", "PLEX_TV", "\"\"")
        manifestPlaceholders["appLabel"] = "@string/app_name"
    }

    // Sing's models: the on-demand AI Pack, its device groups split by SoC (official device targeting from
    // lyra-sing-lite: Tensor G6 and G5 get their AOT build, every other device the fp16 one).
    assetPacks += listOf(":sing-model-pack")
    bundle {
        deviceTargetingConfig = file("device_targeting_configuration.xml")
        deviceGroup {
            enableSplit = true
            defaultGroup = "other"
        }
    }

    androidResources {
        // values/ is English. The matching locale is declared in res/resources.properties.
        generateLocaleConfig = true
    }

    signingConfigs {
        if (hasReleaseKeystore) {
            create("releaseUpload") {
                storeFile = file(releaseKeystoreProperty("storeFile")!!)
                storePassword = releaseKeystoreProperty("storePassword")!!
                keyAlias = releaseKeystoreProperty("keyAlias")!!
                keyPassword = releaseKeystoreProperty("keyPassword")!!
            }
        }
    }

    buildTypes {
        debug {
            isPseudoLocalesEnabled = true
            // QA: -PyoinAppIdSuffix=.qa installs a second, empty copy beside the real one (a first run without
            // touching the installed app's accounts or database). Unset by default.
            (project.findProperty("yoinAppIdSuffix") as String?)?.let { applicationIdSuffix = it }
            // Gemini Nano test copy (「歌词一句」): -PyoinNanoTest=true with -PyoinAppIdSuffix=.nanotest installs
            // "Yoin Nano" beside the everyday app (own package and data, Spotify setup untouched). Nano runs on a
            // short leash and Home shows what it is doing (LyricHighlightProcessor.testMode).
            if (project.findProperty("yoinNanoTest") == "true") {
                buildConfigField("boolean", "NANO_TEST", "true")
                manifestPlaceholders["appLabel"] = "Yoin Nano"
            }
            buildConfigField("String", "PLEX_TV", "\"$fakePlexTv\"")
            if (fakeRecognizer) buildConfigField("boolean", "FAKE_SONG_RECOGNIZER", "true")
        }
        release {
            if (hasReleaseKeystore) {
                signingConfig = signingConfigs.getByName("releaseUpload")
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        // The real release build (R8 + resource shrink) signed with the DEBUG
        // key: installable anywhere without the upload keystore, and never
        // confusable with a Play upload. Built automatically per commit by the
        // post-commit hook (scripts/build-debug-signed-release.sh), in its own
        // worktree so it never races a build in the committing one.
        create("releaseDebugSigned") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
            // R8 copy of "Yoin Nano" (-PyoinNanoTest=true -PyoinAppIdSuffix=.nanotest): installs over the debug Nano
            // test copy (same debug key), beside the everyday app. Gemini Nano broke only under R8 (0.5.9), so
            // Nano changes are checked on this build, not on debug.
            (project.findProperty("yoinAppIdSuffix") as String?)?.let { applicationIdSuffix = it }
            if (project.findProperty("yoinNanoTest") == "true") {
                buildConfigField("boolean", "NANO_TEST", "true")
                manifestPlaceholders["appLabel"] = "Yoin Nano"
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    // One of two ShazamKitRecognizers objects: the real one with the AAR, the stand-in without it.
    val recognizerSources = if (shazamKitAar != null) "src/shazamkit/java" else "src/noShazamkit/java"
    sourceSets.getByName("main").kotlin.srcDir(recognizerSources)
    // AndroidStringsTest reads the app's strings with the reader that gives the desktop the shared UI's (yoin.ui-text).
    sourceSets.getByName("test").kotlin.srcDir(rootProject.file("build-logic/src/main/kotlin/strings"))

    testOptions {
        unitTests {
            // Production code (e.g. the detail-cache android.util.LruCache) touches
            // android.* utility classes from JVM unit tests. Return defaults instead
            // of throwing "Method ... not mocked"; tests that need real Android
            // behaviour use Robolectric explicitly.
            isReturnDefaultValues = true
            // Robolectric Compose UI tests (breakpoint fit checks) need the
            // merged manifest's ComponentActivity and the app's resources.
            isIncludeAndroidResources = true
            all {
                // The full Robolectric suite exhausted the CI test worker. Keep
                // one bounded worker and recycle it between groups of classes.
                it.maxHeapSize = "2g"
                it.maxParallelForks = 1
                it.forkEvery = 100
                // Robolectric 4.17 sets up the API 36 ApplicationSharedMemory through
                // jdk.internal.access.SharedSecrets, which java.base doesn't export.
                it.jvmArgs("--add-exports=java.base/jdk.internal.access=ALL-UNNAMED")
                // Sing's full-model parity test runs the real Lyra-Sing-Lite on the desktop ONNX Runtime
                // when given the model (not in the repo): -PyoinSingModel=/path/lyra_sing_lite_fp32.onnx.
                // Optional local run on a real clip made by scripts/sing/gen_sing_fixtures.py --clip:
                // -PyoinSingClipDir=/path/to/clip-out. Both skip when unset.
                (
                    project.findProperty(
                        "yoinSingModel"
                    ) as String?
                    )?.let { path -> it.systemProperty("yoin.sing.model", path) }
                (
                    project.findProperty(
                        "yoinSingClipDir"
                    ) as String?
                    )?.let { path -> it.systemProperty("yoin.sing.clipDir", path) }
                // -PyoinSingPerf=true times a 3-minute song on the desktop JVM (with -PyoinSingModel).
                (
                    project.findProperty(
                        "yoinSingPerf"
                    ) as String?
                    )?.let { flag -> it.systemProperty("yoin.sing.perf", flag) }
            }
        }
    }

    packaging {
        jniLibs {
            // Sing runs LiteRT on 64-bit ARM only (its NPU runtime is arm64-v8a only anyway): a 32-bit or x86
            // device is far too slow for the device gate, and each of those ABIs would add 6–12 MB.
            // (Without the library the router has no backend and Sing fails cleanly; see player/sing/.)
            excludes += listOf("armeabi-v7a", "x86", "x86_64").flatMap { abi ->
                listOf("libLiteRt.so", "liblitert_jni.so", "libLiteRtClGlAccelerator.so").map { "**/$abi/$it" }
            }
            // The Tensor runtime's on-device compiler (1 MB): Sing runs AOT builds only, and Google Tensor has
            // no JIT compilation anyway. The dispatch library it needs stays.
            excludes += "**/libLiteRtCompilerPlugin_google_tensor.so"
        }
    }

    lint {
        // Adopt Android Lint as a CI gate without fixing all pre-existing debt in
        // one go: existing issues are recorded in lint-baseline.xml, so the build
        // only fails on NEW lint errors. Regenerate after intentionally clearing
        // debt with: ./gradlew :app:updateLintBaseline
        baseline = file("lint-baseline.xml")
        abortOnError = true
        warningsAsErrors = false
        checkDependencies = false
    }
}

/**
 * The AI Pack's groups copied for a bundled-models APK: model#group_<group>/… → sing/bundled/<group>/… in a
 * generated assets directory (BundledSingModelSource reads them; the metas are the pack's own).
 */
abstract class SingBundledModels : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val packAssets: DirectoryProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @get:Inject
    abstract val fs: FileSystemOperations

    @TaskAction
    fun copy() {
        val groupDir = Regex("^model#group_([^/]+)/")
        fs.sync {
            from(packAssets)
            into(outputDir.dir("sing/bundled"))
            includeEmptyDirs = false
            eachFile { path = path.replace(groupDir, "$1/") }
        }
    }
}

if (singBundledModels) {
    val singBundled = tasks.register<SingBundledModels>("singBundledModels") {
        packAssets.set(layout.projectDirectory.dir("../sing-model-pack/src/main/assets"))
        outputDir.set(layout.buildDirectory.dir("generated/singBundledModels"))
    }
    androidComponents.onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(singBundled, SingBundledModels::outputDir)
    }
}

/**
 * ShazamKit's `libc++_shared.so`, as the app's own native library. ShazamKit and the MusicKit playback AAR each ship
 * one, and two copies fail packaging. Only ShazamKit's (clang 18, 2025) serves both: it exports every libc++ symbol
 * `libappleMusicSDK.so` imports, while `libsigx.so` needs `basic_stringbuf` / `basic_ostringstream` symbols the 2019
 * MusicKit copy lacks. The app's own jniLibs take precedence over its dependencies', so this copy is the one packaged.
 */
abstract class ShazamKitLibcxx : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val aar: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @get:Inject
    abstract val archives: ArchiveOperations

    @get:Inject
    abstract val fs: FileSystemOperations

    @TaskAction
    fun extract() {
        fs.sync {
            from(archives.zipTree(aar)) {
                include("jni/*/libc++_shared.so")
                eachFile { path = path.removePrefix("jni/") }
            }
            into(outputDir)
            includeEmptyDirs = false
        }
    }
}

shazamKitAar?.let { shazamAar ->
    val libcxx = tasks.register<ShazamKitLibcxx>("shazamKitLibcxx") {
        aar.set(shazamAar)
        outputDir.set(layout.buildDirectory.dir("generated/shazamKitLibcxx"))
    }
    androidComponents.onVariants { variant ->
        variant.sources.jniLibs?.addGeneratedSourceDirectory(libcxx, ShazamKitLibcxx::outputDir)
    }
}

// Room writes each schema version to app/schemas/ (commit them): the record later migrations are checked against.
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    // Kotlin Multiplatform code shared with the iOS app: MCU, the Palette port, YoinTokens, pure algorithms.
    implementation(project(":shared"))
    // The UI shared with the desktop app: colours, type, shapes and Yoin Symbols (the app's icon set).
    implementation(project(":ui:components"))
    implementation(files("libs/musickitauth-release-1.1.2.aar"))
    // libs/ playback AAR with its 64-bit native libraries patched for 16 KB pages (build-logic MusicKitRelroPlugin)
    implementation(files(tasks.named<PatchMusicKitRelro>("patchMusicKitRelro").flatMap { it.patchedAar }))
    // Compose BOM
    val composeBom = platform(libs.compose.bom)
    implementation(composeBom)
    androidTestImplementation(composeBom)

    // Compose core
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.foundation)
    implementation(libs.compose.animation)
    implementation(libs.compose.runtime)
    debugImplementation(libs.compose.ui.tooling)

    // Material3 — stable from BOM + Expressive alpha explicit
    implementation(libs.material3)
    implementation(libs.material3.expressive)
    // Window size class + fold posture (currentWindowAdaptiveInfo)
    implementation(libs.material3.adaptive)
    implementation(libs.androidx.window)

    // Navigation 3
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)

    // Activity & Lifecycle
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.process)

    // Media3
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.session)
    implementation(libs.media3.datasource)
    implementation(libs.media3.datasource.okhttp)
    // Cast (Phase 14)
    implementation(libs.media3.cast)
    // Sing: Lyra-Sing-Lite on the device (player/sing/) through LiteRT: CompiledModel + GPU accelerator + the
    // Google Tensor NPU dispatch library
    implementation(libs.litert)
    implementation(libs.litert.gpu)
    implementation(libs.litert.npu.google.tensor)
    // Sing: fetches the on-demand AI Pack sing_model_pack (AiPackManager)
    implementation(libs.play.ai.delivery)
    implementation(libs.cast.framework)
    implementation(libs.genai.prompt)
    ksp(libs.genai.schema.compiler)
    // The Inbox's screenshots (YOI-97): text read on the device, Chinese and Japanese, models from Play services.
    implementation(libs.mlkit.text.recognition.chinese)
    implementation(libs.mlkit.text.recognition.japanese)
    implementation(libs.mlkit.text.recognition.korean)
    // Google authorization for optional Drive appDataFolder cloud sync
    // The Inbox's photos (YOI-146): a photo, a picked picture or the viewfinder is read for an album's EAN / UPC or a
    // QR code with a music link first (ML Kit's barcode model from Play services).
    implementation(libs.mlkit.barcode.scanning)
    // The "+" panel's viewfinder (Inbox v3), with the CAMERA permission asked when it opens.
    implementation(libs.camerax.camera2)
    implementation(libs.camerax.lifecycle)
    implementation(libs.camerax.compose)
    implementation(libs.play.services.auth) {
        // Declared by the 22.0.0 POM but referenced by no Play services class; sync has its own Task.await().
        exclude(group = "org.jetbrains.kotlinx", module = "kotlinx-coroutines-play-services")
    }
    // Yoin on Wear OS: the Data Layer bridge (wear/) that publishes Now Playing and Memories to the watch and
    // takes its transport, volume, rating and heart (docs/wear.md)
    implementation(libs.play.services.wearable)
    implementation(libs.kotlinx.coroutines.play.services)
    // Sign in with Google account sheet shown before the Drive consent (needs googleWebClientId)
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services.auth)
    implementation(libs.googleid)

    // Networking
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)
    implementation(libs.retrofit)
    implementation(libs.retrofit.kotlinx.serialization)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.gson)
    implementation(files("libs/spotify-app-remote-release-0.8.0.aar"))
    // Apple's ShazamKit (when present; see shazamKitAar above) and what its docs list beside it: it calls Apple
    // through Retrofit + Gson on OkHttp, with coroutines (all already here except Retrofit's Gson converter).
    shazamKitAar?.let { aar ->
        implementation(files(aar))
        implementation(libs.retrofit.converter.gson)
    }

    // Image loading
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)

    // Local storage
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    // Shapes. (Palette runs on the :shared port; androidx.palette stays for PaletteParityTest.)
    implementation(libs.graphics.shapes)

    // Home-screen widgets
    implementation(libs.glance.appwidget)
    implementation(libs.glance.material3)
    implementation(libs.work.runtime.ktx)

    // Core AndroidX
    implementation(libs.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.browser)

    // Testing
    testImplementation(libs.junit)
    testImplementation(libs.turbine)
    testImplementation(libs.mockk)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.palette)
    // Media3's Robolectric playback harness: a shared file (an Inbox .m4a) played end to end through the app's player setup.
    testImplementation(libs.media3.test.utils)
    testImplementation(libs.media3.test.utils.robolectric)
    // The desktop ONNX Runtime, test only: Sing's model parity test runs the exported model on it against Python
    // onnxruntime (LyraSingModelParityTest, skipped unless -PyoinSingModel is given). The app has no ONNX Runtime.
    testImplementation(libs.onnxruntime.jvm)
    testImplementation(composeBom)
    testImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.espresso.core)
    debugImplementation(libs.compose.ui.test.manifest)
}

// Robolectric's android-all jars (one 90–200 MB jar per Android SDK) come from Gradle, not from Robolectric.
// Left alone, Robolectric downloads them from Maven Central in the middle of the test run, with no retry,
// and a network blip fails the whole test class (MavenArtifactFetcher … IOException). Gradle resolves them
// like any other dependency instead: with its own retries and checksums, into its cache (which CI keeps), and
// offline once cached. The test JVM gets a robolectric-deps.properties that maps each jar to its file.
//
// The jars are listed per SDK, so the list has to cover every SDK a test runs on: each @Config(sdk = …),
// and targetSdk for tests without one. A test on an SDK that isn't listed fails with
// "no artifacts found for org.robolectric:android-all-instrumented:…": add that SDK here. The version
// strings and the -iN suffix are Robolectric's own (DefaultSdkProvider) and change with Robolectric.
val robolectricVersion = "4.17"
val robolectricAndroidAllVersions = mapOf(
    26 to "8.0.0_r4-robolectric-r1",
    27 to "8.1.0-robolectric-4611349",
    34 to "14-robolectric-10818077",
    35 to "15-robolectric-13954326",
    36 to "16-robolectric-13921718"
).mapValues { (_, version) -> "$version-i7" }

check(libs.versions.robolectric.get() == robolectricVersion) {
    "Robolectric is now ${libs.versions.robolectric.get()}: update robolectricVersion and " +
        "robolectricAndroidAllVersions in app/build.gradle.kts from that release's " +
        "org.robolectric.plugins.DefaultSdkProvider."
}

// One configuration per SDK: in a shared one, Gradle's conflict resolution would keep only the newest version.
val robolectricAndroidAllJars = robolectricAndroidAllVersions.map { (sdk, version) ->
    val configuration = configurations.register("robolectricAndroidAll$sdk") {
        isCanBeConsumed = false
        isTransitive = false
    }
    dependencies.add(configuration.name, "org.robolectric:android-all-instrumented:$version")
    configuration
}

/** Writes the robolectric-deps.properties that points Robolectric at the jars Gradle resolved. */
abstract class RobolectricDepsProperties : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val androidAllJars: ConfigurableFileCollection

    @get:OutputFile
    abstract val output: RegularFileProperty

    @TaskAction
    fun write() {
        val lines = androidAllJars.files.sortedBy { it.name }.map { jar ->
            val version = jar.name.removePrefix("android-all-instrumented-").removeSuffix(".jar")
            // Keys are group:artifact:version; ':' separates keys from values in .properties, hence the escapes.
            "org.robolectric\\:android-all-instrumented\\:$version=${jar.invariantSeparatorsPath}"
        }
        output.get().asFile.writeText(lines.joinToString(separator = "\n", postfix = "\n"))
    }
}

val robolectricDeps = tasks.register<RobolectricDepsProperties>("robolectricDepsProperties") {
    androidAllJars.from(robolectricAndroidAllJars)
    output.set(layout.buildDirectory.file("robolectric/robolectric-deps.properties"))
}

class RobolectricDepsArgument(
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    val depsFile: Provider<RegularFile>
) : CommandLineArgumentProvider {
    override fun asArguments() = listOf("-Drobolectric-deps.properties=${depsFile.get().asFile.absolutePath}")
}

tasks.withType<Test>().configureEach {
    jvmArgumentProviders.add(RobolectricDepsArgument(robolectricDeps.flatMap { it.output }))
}

// MockK's inline mocks need the Byte Buddy agent. It is loaded when the test JVM starts instead of being attached
// to the running worker: a late self-attach waits on the worker's attach listener, and in a busy fork it timed
// out ("target process … doesn't respond within 10500ms"), failing every MockK test of that fork (153 locally
// once two test classes moved the fork boundaries). JDK 21+ also deprecates loading agents that way (JEP 451).
val byteBuddyAgent = configurations.register("byteBuddyAgent") {
    isCanBeConsumed = false
    isTransitive = false
}
dependencies.add(byteBuddyAgent.name, libs.byte.buddy.agent)

class JavaAgentArgument(
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    val agent: FileCollection
) : CommandLineArgumentProvider {
    override fun asArguments() = listOf("-javaagent:${agent.singleFile.absolutePath}")
}

tasks.withType<Test>().configureEach {
    jvmArgumentProviders.add(JavaAgentArgument(files(byteBuddyAgent)))
}

// Android render goldens (docs/ci-cd.md, "Android goldens"). GoldenTest-category tests draw a fixed
// scene under Robolectric's native graphics and compare it with the PNG in src/test/goldens (Roborazzi).
//   ./gradlew :app:recordGoldens   writes or rewrites the goldens
//   ./gradlew :app:verifyGoldens   fails on any pixel that moved; diffs land in build/outputs/roborazzi
// Only those two tasks (or Roborazzi's own record/verify/compare tasks and -Proborazzi.test.* flags) run the golden
// tests, and then they run nothing else. Every other test run leaves them out, unless YOIN_RENDER_OUT asks for
// the review renders some of them also write.
roborazzi {
    outputDir.set(file("src/test/goldens"))
}

val goldenCategory = "com.gpo.yoin.golden.GoldenTest"
val goldenRun = gradle.startParameter.taskNames.any { it.endsWith("Goldens") || it.contains("Roborazzi") } ||
    listOf("record", "verify", "compare", "verifyAndRecord").any {
        providers.gradleProperty("roborazzi.test.$it").orNull == "true"
    }
val reviewRenders = providers.environmentVariable("YOIN_RENDER_OUT").isPresent

tasks.withType<Test>().configureEach {
    if (goldenRun) {
        useJUnit { includeCategories(goldenCategory) }
        // A screen that prints a date or a time prints it in one zone on every machine (Goldens.FixedNow).
        systemProperty("user.timezone", "UTC")
    } else if (!reviewRenders) {
        useJUnit { excludeCategories(goldenCategory) }
    }
}

tasks.register("recordGoldens") {
    group = "verification"
    description = "Records the Android render goldens into app/src/test/goldens."
    dependsOn("recordRoborazziDebug")
}

tasks.register("verifyGoldens") {
    group = "verification"
    description = "Compares the Android render goldens with app/src/test/goldens; fails on any change."
    dependsOn("verifyRoborazziDebug")
}

/*
 * The guardrail tests read source files of the whole repository (desktopApp/, ui/, .github/ …), which Gradle doesn't
 * know: a pull request that touches only those would get the unit tests' old result from the cache. They take seconds,
 * so `test` runs them once more here, every time.
 */
val sourceGuardrails = tasks.register<Test>("sourceGuardrails") {
    group = "verification"
    description = "Runs the *GuardrailTest classes against the sources as they are now, never from the cache."
    val unitTests = project.provider { tasks.named<Test>("testDebugUnitTest").get() }
    testClassesDirs = files(unitTests.map { it.testClassesDirs })
    classpath = files(unitTests.map { it.classpath })
    include("**/*GuardrailTest.class")
    outputs.upToDateWhen { false }
    outputs.cacheIf { false }
}
tasks.matching { it.name == "test" }.configureEach { dependsOn(sourceGuardrails) }
