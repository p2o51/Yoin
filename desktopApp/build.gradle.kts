import org.jetbrains.compose.desktop.application.dsl.TargetFormat

/*
 * :desktopApp — feasibility spike for a macOS Yoin built with Compose
 * Multiplatform desktop (JVM). It opens the desktop shell skeleton (left rail,
 * main area, bottom player bar) on Material 3 and links :shared's jvm() target.
 * See docs/mac-compose-spike.md. Not shipped; Android is unaffected.
 *
 *   ./gradlew :desktopApp:run                    # window
 *   ./gradlew :desktopApp:createDistributable    # build/compose/binaries/main/app/Yoin.app
 *
 * The Apple Music bridge (mac/MusicKitBridge, Swift) is optional: point
 * -Pyoin.musickitBridge=<path to libYoinMusicKitBridge.dylib> at a built copy.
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

compose.desktop {
    application {
        mainClass = "com.gpo.yoin.desktop.MainKt"
        // Packaging needs jpackage, which Android Studio's JBR lacks: -Pyoin.jpackageJdk=<JDK home>
        // (e.g. ~/.gradle/jdks/temurin-25/Contents/Home). `run` works on any JDK 21+.
        providers.gradleProperty("yoin.jpackageJdk").orNull?.let { javaHome = it }
        // Spike switches, passed through as system properties (see AppleMusicBridge.kt).
        listOf("yoin.musickitBridge", "yoin.musickitToken", "yoin.musickitSelfTest", "yoin.testSongId").forEach { key ->
            providers.gradleProperty(key).orNull?.let { jvmArgs += "-D$key=$it" }
        }
        nativeDistributions {
            appResourcesRootDir.set(macPlayerResources)
            // jlink keeps only listed modules: java.net.http for the Worker token fetch.
            modules("java.net.http")
            targetFormats(TargetFormat.Dmg)
            packageName = "Yoin"
            packageVersion = "1.0.0"
            macOS {
                bundleID = "com.gpo.yoin.desktop.spike"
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
