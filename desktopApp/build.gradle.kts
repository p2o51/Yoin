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
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation(project(":shared"))
    implementation(compose.desktop.currentOs)
    implementation(libs.cmp.material3)
    implementation(libs.kotlinx.coroutines.core)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:${libs.versions.kotlinxCoroutines.get()}")
    implementation("net.java.dev.jna:jna:5.19.1")

    testImplementation(libs.kotlin.test)
    testImplementation(libs.junit)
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
        ).forEach { key ->
            providers.gradleProperty(key).orNull?.let { jvmArgs += "-D$key=$it" }
        }
        nativeDistributions {
            appResourcesRootDir.set(macPlayerResources)
            // jlink keeps only listed modules: java.net.http for the Worker token fetch / REST.
            modules("java.net.http")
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
                    extraKeysRawXml = """
                        <key>NSAppleMusicUsageDescription</key>
                        <string>Yoin plays and shows your Apple Music library.</string>
                    """.trimIndent()
                }
            }
        }
    }
}
