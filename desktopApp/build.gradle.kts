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
}

// The Swift bridge, built with SwiftPM and shipped in the app's resources (macOS only).
val musicKitBridgeDir = rootProject.layout.projectDirectory.dir("mac/MusicKitBridge")
val buildMusicKitBridge by tasks.registering(Exec::class) {
    onlyIf { System.getProperty("os.name").startsWith("Mac") }
    workingDir(musicKitBridgeDir)
    commandLine("swift", "build", "-c", "release", "--product", "YoinMusicKitBridge")
    inputs.dir(musicKitBridgeDir.dir("Sources"))
    inputs.file(musicKitBridgeDir.file("Package.swift"))
    outputs.file(musicKitBridgeDir.file(".build/release/libYoinMusicKitBridge.dylib"))
}
val musicKitResources = layout.buildDirectory.dir("musickit-resources")
val copyMusicKitBridge by tasks.registering(Copy::class) {
    dependsOn(buildMusicKitBridge)
    from(musicKitBridgeDir.file(".build/release/libYoinMusicKitBridge.dylib"))
    into(musicKitResources.map { it.dir("macos-arm64") })
}
tasks.matching { it.name == "prepareAppResources" }.configureEach { dependsOn(copyMusicKitBridge) }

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
            appResourcesRootDir.set(musicKitResources)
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
