import org.jetbrains.compose.desktop.application.dsl.TargetFormat

/*
 * :desktopApp — Yoin for macOS on Compose Multiplatform desktop (JVM): the desktop
 * shell on Material 3, :shared's jvm() target, and the Swift player
 * (mac/YoinMacPlayer) over JNA. See docs/mac-player.md and docs/mac-compose-spike.md.
 * Not shipped yet; Android is unaffected.
 *
 *   ./gradlew :desktopApp:run                    # window (builds + loads the Swift player)
 *   ./gradlew :desktopApp:signMacApp -Pyoin.jpackageJdk=<JDK 17+ with jpackage>
 *                                                # build/compose/binaries/main/app/Yoin.app,
 *                                                # signed as com.gpo.yoin.mac (Apple Music needs it)
 */
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    jvmToolchain(21)
}

// Every UI icon is YoinSymbols (AGENTS.md "Icons"). Its Kotlin is plain Compose, so the desktop app
// compiles the sibling checkout's sources directly (never copied into this repo) until yoin-symbols
// publishes a KMP artifact. -PyoinSymbolsDir overrides the location, as for the Android build.
val yoinSymbolsSources = rootProject.file(
    providers.gradleProperty("yoinSymbolsDir").getOrElse("../yoin-symbols") +
        "/android/yoin-symbols/src/main/kotlin",
)
check(yoinSymbolsSources.isDirectory) { "Yoin Symbols not found at $yoinSymbolsSources (clone p2o51/yoin-symbols next to Yoin)" }
sourceSets.main { kotlin.srcDir(yoinSymbolsSources) }

dependencies {
    implementation(project(":shared"))
    implementation(compose.desktop.currentOs)
    implementation(compose.components.resources)
    implementation(libs.cmp.material3)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:${libs.versions.kotlinxCoroutines.get()}")
    implementation("net.java.dev.jna:jna:5.19.1")
    // JetBrains Runtime API: the custom title bar that centres the traffic lights on Yoin's top row.
    // A no-op on other JDKs (JBR.isWindowDecorationsSupported() is false): the system title bar stays.
    implementation("org.jetbrains.runtime:jbr-api:1.9.0")

    testImplementation(libs.kotlin.test)
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
    // Compose UI tests of the bar (BottomBarUiTest): mouse input, captureToImage screenshots.
    testImplementation(compose.desktop.uiTestJUnit4)
}

tasks.test {
    // -Pyoin.shots=<dir>: where BottomBarUiTest writes its PNGs (default build/ui-shots).
    systemProperty("yoin.shots", providers.gradleProperty("yoin.shots").getOrElse(layout.buildDirectory.dir("ui-shots").get().asFile.absolutePath))
}

compose.resources {
    packageOfResClass = "com.gpo.yoin.desktop.res"
    generateResClass = always
}

// The Swift player (mac/YoinMacPlayer: MusicKit, AVQueuePlayer, Now Playing, media keys, Apple Music
// tokens), built with SwiftPM and shipped in the app's resources (macOS only).
val macPlayerDir = rootProject.layout.projectDirectory.dir("mac/YoinMacPlayer")
val buildMacPlayer by tasks.registering(Exec::class) {
    onlyIf { System.getProperty("os.name").startsWith("Mac") }
    workingDir(macPlayerDir)
    commandLine("swift", "build", "-c", "release", "--product", "YoinMacPlayer")
    inputs.dir(macPlayerDir.dir("Sources"))
    inputs.file(macPlayerDir.file("Package.swift"))
    outputs.file(macPlayerDir.file(".build/release/libYoinMacPlayer.dylib"))
}
val macPlayerResources = layout.buildDirectory.dir("mac-player-resources")
val copyMacPlayer by tasks.registering(Copy::class) {
    dependsOn(buildMacPlayer)
    from(macPlayerDir.file(".build/release/libYoinMacPlayer.dylib"))
    into(macPlayerResources.map { it.dir("macos-arm64") })
}
tasks.matching { it.name == "prepareAppResources" }.configureEach { dependsOn(copyMacPlayer) }

// createDistributable, then re-sign the .app with the local Apple Development identity (mac/sign-app.sh):
// MusicKit only mints the developer token for a team-signed com.gpo.yoin.mac.
val signMacApp by tasks.registering(Exec::class) {
    group = "distribution"
    description = "Signs Yoin.app with the local Apple Development identity (mac/sign-app.sh)."
    onlyIf { System.getProperty("os.name").startsWith("Mac") }
    dependsOn("createDistributable")
    commandLine(
        "bash", rootProject.file("mac/sign-app.sh").absolutePath,
        layout.buildDirectory.dir("compose/binaries/main/app/Yoin.app").get().asFile.absolutePath,
    )
}

compose.desktop {
    application {
        mainClass = "com.gpo.yoin.desktop.MainKt"
        // Packaging needs jpackage, which Android Studio's JBR lacks: -Pyoin.jpackageJdk=<JDK home>
        // (e.g. ~/.gradle/jdks/temurin-25/Contents/Home). `run` works on any JDK 21+.
        providers.gradleProperty("yoin.jpackageJdk").orNull?.let { javaHome = it }
        // Debug switches, passed through as system properties (see YoinMacLib.kt, PlayerSelfTest.kt).
        listOf(
            "yoin.macPlayerLib", "yoin.musickitBridge", "yoin.musickitToken", "yoin.musickitSelfTest",
            "yoin.testSongId", "yoin.playerSelfTest", "yoin.playerSelfTestUrls",
            // UI: a separate data dir (tests, screenshots), the silent player, window size, a start page.
            "yoin.desktop.dataDir", "yoin.desktop.logDir", "yoin.fakePlayer", "yoin.windowWidth", "yoin.windowHeight", "yoin.dev.route",
            "yoin.dev.play", "yoin.dev.theme", "yoin.dev.demoMarks", "yoin.dev.signin", "yoin.dev.rateDemo",
            "yoin.dev.marks", "yoin.dev.queue", "yoin.dev.popup", "yoin.dev.notes", "yoin.dev.libraryBench", "yoin.desktop.cacheDir",
            // Spotify against a fake server (scripts/mac/mock_spotify_desktop.py): its bases, and a sign-in at launch.
            "yoin.spotify.apiBase", "yoin.spotify.authBase", "yoin.dev.spotify", "yoin.dev.spotifySteps",
            // Cloud sync against a fake Google (scripts/mac/mock_google_oauth.py + iosApp/tools/sync/fake_drive.py).
            "yoin.google.authBase", "yoin.google.driveBase", "yoin.dev.google", "yoin.dev.syncSteps",
        ).forEach { key ->
            providers.gradleProperty(key).orNull?.let { jvmArgs += "-D$key=$it" }
        }
        nativeDistributions {
            appResourcesRootDir.set(macPlayerResources)
            // jlink keeps only listed modules: java.net.http for the Worker token fetch / REST.
            // jdk.crypto.ec: TLS to the Apple Music API and https servers; jdk.unsupported: kotlinx / skiko.
            modules("java.instrument", "java.management", "java.net.http", "jdk.unsupported", "jdk.crypto.ec")
            targetFormats(TargetFormat.Dmg)
            packageName = "Yoin"
            packageVersion = "1.0.0"
            macOS {
                // The App ID registered with MusicKit (shared with the SwiftUI YoinMac): with a team
                // signature (signMacApp) MusicKit mints the developer token itself.
                bundleID = "com.gpo.yoin.mac"
                minimumSystemVersion = "14.0"
                infoPlist {
                    // MusicKit's authorization prompt text (same words as iosApp/project.yml).
                    // yoin:// brings Spotify's sign-in back (yoin://auth/spotify/callback, as on Android and iOS);
                    // the "Yoin Mac" Google client's reversed id brings Google's sign-in back (cloud sync).
                    extraKeysRawXml = """
                        <key>NSAppleMusicUsageDescription</key>
                        <string>Yoin plays and shows your Apple Music library.</string>
                        <key>CFBundleURLTypes</key>
                        <array>
                            <dict>
                                <key>CFBundleURLName</key>
                                <string>com.gpo.yoin.mac.auth</string>
                                <key>CFBundleURLSchemes</key>
                                <array>
                                    <string>yoin</string>
                                </array>
                            </dict>
                            <dict>
                                <key>CFBundleURLName</key>
                                <string>com.gpo.yoin.mac.google</string>
                                <key>CFBundleURLSchemes</key>
                                <array>
                                    <string>com.googleusercontent.apps.747031130557-jc008vcot35888b7aj057fptkhd8lnkt</string>
                                </array>
                            </dict>
                        </array>
                    """.trimIndent()
                }
            }
        }
    }
}
