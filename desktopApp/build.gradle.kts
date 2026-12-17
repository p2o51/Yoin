import java.util.Properties
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.result.ResolvedComponentResult
import org.gradle.api.artifacts.result.ResolvedDependencyResult
import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import java.io.File as JFile
import java.net.URI
import java.security.MessageDigest
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory

/*
 * :desktopApp — Yoin for macOS and Windows on Compose Multiplatform desktop (JVM): the desktop
 * shell on Material 3, :shared's jvm() target, and the player — on the Mac the Swift player
 * (mac/YoinMacPlayer) over JNA, on Windows libVLC (LGPL-2.1+) over Yoin's own JNA binding, bundled with the app.
 * See docs/mac-player.md, docs/mac-compose-spike.md and docs/windows.md. Not shipped yet; Android is unaffected.
 *
 *   ./gradlew :desktopApp:run                    # window (builds + loads the Swift player on a Mac)
 *   ./gradlew :desktopApp:signMacApp -Pyoin.jpackageJdk=<JDK 17+ with jpackage>
 *                                                # build/compose/binaries/main/app/Yoin.app,
 *                                                # signed as com.gpo.yoin.mac (Apple Music needs it)
 *   gradlew :desktopApp:packageMsi               # on Windows: build/compose/binaries/main/msi/Yoin-*.msi
 *                                                # (unsigned, with libVLC from fetchVlc)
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

// The build host decides the platform: Compose packages for the OS it runs on (Yoin.app on a Mac, the MSI on Windows).
val hostOs: String = System.getProperty("os.name").orEmpty()
val isMacHost = hostOs.startsWith("Mac")
val isWindowsHost = hostOs.startsWith("Windows")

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
    // JNA also binds libVLC for the player off the Mac (player/LibVlcJna.kt): no vlcj (GPL-3.0), so the Windows app
    // is Apache-2.0 code plus LGPL-2.1+ libVLC (docs/windows.md, Licenses).
    implementation("net.java.dev.jna:jna:5.19.1")
    // Windows' DPAPI for account secrets (data/DpapiSecretStore.kt), off the Mac only (the Mac has the Keychain).
    val jnaPlatform = "net.java.dev.jna:jna-platform:5.19.1"
    compileOnly(jnaPlatform)
    testImplementation(jnaPlatform)
    if (!isMacHost) runtimeOnly(jnaPlatform)
    // JetBrains Runtime API: the custom title bar that centres the traffic lights on Yoin's top row.
    // A no-op on other JDKs (JBR.isWindowDecorationsSupported() is false): the system title bar stays.
    implementation("org.jetbrains.runtime:jbr-api:1.9.0")
    // An audio file put in the Inbox: its title, artist, album, length and cover from its tags (data/InboxSources.kt),
    // as Android's MediaMetadataRetriever reads them. LGPL-2.1, used as the unmodified jar (About › Licenses).
    implementation("net.jthink:jaudiotagger:3.0.1")
    // Sing on Windows (YOI-139, groundwork): Lyra-Sing-Lite on ONNX Runtime's CPU kernels (MIT;
    // player/sing/OnnxSeparationModel.kt). Compile-only until Windows Sing is switched on: the app doesn't carry its
    // 55 MB jar yet, and the model then reports itself unavailable. The tests run it on the bundled model.
    compileOnly(libs.onnxruntime.jvm)
    testImplementation(libs.onnxruntime.jvm)

    testImplementation(libs.kotlin.test)
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
    // Compose UI tests of the bar (BottomBarUiTest): mouse input, captureToImage screenshots.
    testImplementation(compose.desktop.uiTestJUnit4)
}

// ---- Version -------------------------------------------------------------------------------------------------
// The app's version is 0.8.0, but jpackage on macOS refuses a version whose first number is 0, so the bundle is built
// as packageVersion 1.0.0 and patchMacInfoPlist writes CFBundleShortVersionString / CFBundleVersion before signing.
// The About window reads the same numbers from yoin-build.properties (generated below).
val yoinVersion = "0.8.0"
val yoinBuildNumber: Provider<String> = providers.gradleProperty("yoin.buildNumber").orElse(
    providers.exec {
        commandLine("git", "rev-list", "--count", "HEAD")
        isIgnoreExitValue = true
    }.standardOutput.asText.map { it.trim().ifEmpty { "0" } },
)
val yoinCommit: Provider<String> = providers.exec {
    commandLine("git", "rev-parse", "--short=9", "HEAD")
    isIgnoreExitValue = true
}.standardOutput.asText.map { it.trim() }

// Google's "Desktop app" OAuth client for cloud sync sign-in off the Mac (loopback redirect, YOI-80; the Mac's iOS-type
// client can't take one). Never committed: a Gradle property, the environment (CI secrets) or local.properties.
val localProperties = Properties().apply {
    rootProject.file("local.properties").takeIf { it.isFile }?.inputStream()?.use { load(it) }
}
fun buildSecret(key: String, env: String): Provider<String> = providers.gradleProperty(key)
    .orElse(providers.environmentVariable(env))
    .orElse(providers.provider { localProperties.getProperty(key).orEmpty() })

/** Writes yoin-build.properties (version, build number, commit, Google's desktop client) onto the classpath. */
abstract class YoinBuildInfo : DefaultTask() {
    @get:Input abstract val version: Property<String>
    @get:Input abstract val buildNumber: Property<String>
    @get:Input abstract val commit: Property<String>
    @get:Input abstract val googleDesktopClientId: Property<String>
    @get:Input abstract val googleDesktopClientSecret: Property<String>
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction
    fun write() {
        val f = outputDir.file("yoin-build.properties").get().asFile
        f.parentFile.mkdirs()
        val props = Properties()
        props["version"] = version.get()
        props["build"] = buildNumber.get()
        props["commit"] = commit.get()
        googleDesktopClientId.get().trim().takeIf { it.isNotEmpty() }?.let { props["googleDesktopClientId"] = it }
        googleDesktopClientSecret.get().trim().takeIf { it.isNotEmpty() }?.let { props["googleDesktopClientSecret"] = it }
        f.outputStream().use { props.store(it, null) }
    }
}

val generateBuildInfo = tasks.register<YoinBuildInfo>("generateBuildInfo") {
    // Windows installs and lists the app as 0.8.<build> (the MSI's version, see windows { } below), so its About says
    // the same number (Leon's SurfacePro check: About said 0.8.0 under an 0.8.5 install). The Mac keeps 0.8.0 (build n).
    val onWindows = System.getProperty("os.name").startsWith("Windows")
    version.set(
        if (onWindows) yoinBuildNumber.map { "${yoinVersion.substringBeforeLast('.')}.${it.toIntOrNull()?.coerceIn(0, 65535) ?: 0}" } else providers.provider { yoinVersion },
    )
    buildNumber.set(yoinBuildNumber)
    commit.set(yoinCommit)
    googleDesktopClientId.set(buildSecret("yoin.google.desktopClientId", "YOIN_GOOGLE_DESKTOP_CLIENT_ID"))
    googleDesktopClientSecret.set(buildSecret("yoin.google.desktopClientSecret", "YOIN_GOOGLE_DESKTOP_CLIENT_SECRET"))
    outputDir.set(layout.buildDirectory.dir("generated/yoin-build-info"))
}

// ---- Open-source licenses ------------------------------------------------------------------------------------
// Every Maven module on the runtime classpath, read from the dependency graph with the licenses its POM declares,
// written to oss/modules.tsv (group, name, version, SPDX ids, project URL). The About window's licenses view groups
// them and shows each license's full text from src/main/resources/licenses/. A module whose POM names no license
// (or one this table doesn't know) fails the build, so a new dependency can't ship without its notice.
// Components that aren't Maven modules (the Java runtime, Skia inside skiko, the fonts, Yoin Symbols, the code
// :shared ports from AndroidX and Material Color Utilities) are listed in the app (OssCatalog.kt).
abstract class OssModules : DefaultTask() {
    /** "group:name:version\t<pom path>" for each module on the runtime classpath. */
    @get:Input abstract val poms: ListProperty<String>

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val pomFiles: ConfigurableFileCollection

    /** "group" or "group:name" → SPDX id(s) for modules whose POM (or its parent) doesn't say. */
    @get:Input abstract val overrides: MapProperty<String, String>

    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    private fun spdx(name: String, url: String): String? {
        val s = "$name $url".lowercase()
        return when {
            "apache" in s && "2" in s -> "Apache-2.0"
            "lgpl" in s || "lesser general public" in s -> "LGPL-2.1-or-later"
            // No GPL entry on purpose: a GPL module (vlcj was one, until YOI-80) is unknown here and fails the build.
            "mit" in s.split(Regex("[^a-z]+")) || "opensource.org/licenses/mit" in s -> "MIT"
            "bsd" in s && ("3" in s || "new" in s || "revised" in s) -> "BSD-3-Clause"
            "eclipse public license" in s || "epl" in s.split(Regex("[^a-z]+")) -> "EPL-1.0"
            else -> null
        }
    }

    @TaskAction
    fun write() {
        val factory = DocumentBuilderFactory.newInstance()
        val rows = sortedSetOf<String>()
        val unknown = mutableListOf<String>()
        poms.get().forEach { line ->
            val (gav, path) = line.split("\t")
            val (group, name, version) = gav.split(":")
            val doc = factory.newDocumentBuilder().parse(JFile(path))
            val project = doc.documentElement
            fun child(parent: org.w3c.dom.Element, tag: String): org.w3c.dom.Element? =
                (0 until parent.childNodes.length).map { parent.childNodes.item(it) }
                    .firstOrNull { it is org.w3c.dom.Element && it.tagName == tag } as? org.w3c.dom.Element
            val ids = sortedSetOf<String>()
            child(project, "licenses")?.getElementsByTagName("license")?.let { list ->
                for (i in 0 until list.length) {
                    val l = list.item(i) as org.w3c.dom.Element
                    val n = child(l, "name")?.textContent.orEmpty().trim()
                    val u = child(l, "url")?.textContent.orEmpty().trim()
                    val id = spdx(n, u)
                    if (id == null) unknown += "$gav: \"$n\" $u" else ids += id
                }
            }
            if (ids.isEmpty()) {
                (overrides.get()["$group:$name"] ?: overrides.get()[group])?.split(",")?.let { ids += it }
            }
            if (ids.isEmpty()) unknown += "$gav: no <licenses> in its POM"
            val url = child(project, "url")?.textContent.orEmpty().trim()
            rows += listOf(group, name, version, ids.joinToString(","), url).joinToString("\t")
        }
        check(unknown.isEmpty()) {
            "Open-source licenses: add these to OssModules' table or overrides (desktopApp/build.gradle.kts):\n" +
                unknown.joinToString("\n")
        }
        val out = outputDir.file("oss/modules.tsv").get().asFile
        out.parentFile.mkdirs()
        out.writeText(rows.joinToString("\n", postfix = "\n"))
    }
}

val runtimeModules: Provider<List<ModuleComponentIdentifier>> = configurations.named("runtimeClasspath")
    .flatMap { it.incoming.resolutionResult.rootComponent }
    .map { root ->
        val seen = HashSet<Any>()
        val modules = LinkedHashSet<ModuleComponentIdentifier>()
        fun walk(c: ResolvedComponentResult) {
            if (!seen.add(c.id)) return
            (c.id as? ModuleComponentIdentifier)?.let { modules += it }
            c.dependencies.filterIsInstance<ResolvedDependencyResult>().forEach { walk(it.selected) }
        }
        walk(root)
        modules.toList()
    }
val depHandler = dependencies
val ossPoms: Configuration = configurations.detachedConfiguration().apply {
    isTransitive = false
    dependencies.addAllLater(runtimeModules.map { ids -> ids.map { depHandler.create("${it.group}:${it.module}:${it.version}@pom") } })
}

val generateOssModules = tasks.register<OssModules>("generateOssModules") {
    poms.set(
        ossPoms.incoming.artifacts.resolvedArtifacts.map { set ->
            set.mapNotNull { a ->
                (a.id.componentIdentifier as? ModuleComponentIdentifier)?.let { "${it.group}:${it.module}:${it.version}\t${a.file.absolutePath}" }
            }.sorted()
        },
    )
    pomFiles.from(ossPoms)
    // slf4j-api declares its license (MIT) only in its parent POM.
    overrides.set(mapOf("org.slf4j" to "MIT"))
    outputDir.set(layout.buildDirectory.dir("generated/yoin-oss"))
}

sourceSets.main {
    resources.srcDir(generateBuildInfo.map { it.outputDir })
    resources.srcDir(generateOssModules.map { it.outputDir })
}

tasks.test {
    // -Pyoin.shots=<dir>: where BottomBarUiTest writes its PNGs (default build/ui-shots).
    systemProperty("yoin.shots", providers.gradleProperty("yoin.shots").getOrElse(layout.buildDirectory.dir("ui-shots").get().asFile.absolutePath))
    // -Pyoin.vlcDir=<libVLC folder>: VlcSmokeTest plays a real file through it (the Windows CI job; skipped without).
    providers.gradleProperty("yoin.vlcDir").orNull?.let { systemProperty("yoin.vlcDir", it) }
    // -Pyoin.singE2E=<audio file> (a Mac, with -Pyoin.macPlayerLib=<libYoinMacPlayer.dylib>): DesktopSingEndToEndTest
    // separates it with the real Core ML model and reports the ready time and the real-time factor (skipped without).
    listOf("yoin.singE2E", "yoin.macPlayerLib").forEach { k -> providers.gradleProperty(k).orNull?.let { systemProperty(k, it) } }
    systemProperty("yoin.singModelZip", rootProject.layout.projectDirectory.file("iosApp/OnDemandResources/LyraSingLite.mlpackage.zip").asFile.absolutePath)
    // Windows Sing's ONNX model (OnnxSeparationModelTest runs it; skipped without the file).
    systemProperty("yoin.singOnnx", layout.projectDirectory.file("sing-model/lyra_sing_lite_fp32.onnx").asFile.absolutePath)
}

compose.resources {
    packageOfResClass = "com.gpo.yoin.desktop.res"
    generateResClass = always
}

// The app's native resources, one folder per platform (Compose takes the build host's: macos-arm64 on a Mac,
// windows-x64 on Windows), so the Mac app carries only the Swift player and the Windows app only libVLC.
val appResources = layout.buildDirectory.dir("app-resources")

// The Swift player (mac/YoinMacPlayer: MusicKit, AVQueuePlayer, Now Playing, media keys, Apple Music
// tokens), built with SwiftPM and shipped in the app's resources (macOS only).
val macPlayerDir = rootProject.layout.projectDirectory.dir("mac/YoinMacPlayer")
val buildMacPlayer by tasks.registering(Exec::class) {
    // A local copy: the configuration cache can't keep a reference to the build script.
    val mac = isMacHost
    onlyIf { mac }
    workingDir(macPlayerDir)
    commandLine("swift", "build", "-c", "release", "--product", "YoinMacPlayer")
    inputs.dir(macPlayerDir.dir("Sources"))
    inputs.file(macPlayerDir.file("Package.swift"))
    outputs.file(macPlayerDir.file(".build/release/libYoinMacPlayer.dylib"))
}
val copyMacPlayer by tasks.registering(Copy::class) {
    val mac = isMacHost
    onlyIf { mac }
    dependsOn(buildMacPlayer)
    from(macPlayerDir.file(".build/release/libYoinMacPlayer.dylib"))
    // Sing's model (Lyra-Sing-Lite, Core ML): iOS's package, pinned by its SHA-256 in player/sing/MacSeparationModel.kt.
    from(rootProject.layout.projectDirectory.file("iosApp/OnDemandResources/LyraSingLite.mlpackage.zip"))
    into(appResources.map { it.dir("macos-arm64") })
}
tasks.matching { it.name == "prepareAppResources" }.configureEach { dependsOn(copyMacPlayer) }

// Sing's model for Windows (YOI-139): Lyra-Sing-Lite as fp32 ONNX, pinned by its SHA-256 in
// player/sing/OnnxSeparationModel.kt. Only the Windows app carries it (the Mac has the Core ML zip above).
val copyWindowsSingModel by tasks.registering(Copy::class) {
    val windows = isWindowsHost
    onlyIf { windows }
    from(layout.projectDirectory.file("sing-model/lyra_sing_lite_fp32.onnx"))
    into(appResources.map { it.dir("windows-x64/sing") })
}
tasks.matching { it.name == "prepareAppResources" }.configureEach { dependsOn(copyWindowsSingModel) }

// ---- libVLC for Windows --------------------------------------------------------------------------------------
// The official VLC build for Windows x64 (videolan.org), pinned by version and SHA-256, unpacked into the app's
// resources as vlc/: libvlc.dll, libvlccore.dll and only the plugins an audio player needs (licenses/libvlc-files.tsv),
// with VLC's COPYING.txt and, in vlc/licenses/, the table of files kept with their licenses, the TLS notice and the
// LGPL 2.1, LGPL 3.0 and GPL 3.0 texts. Every file kept is LGPL-2.1-or-later VLC code; the TLS plugin's Nettle and
// GMP are used under the LGPL 3.0 (see the table, FetchVlc's comment and docs/windows.md, Licenses); no GPL plugin
// is shipped. VlcLibrary finds it there at run time, so users don't need VLC installed.
// Windows hosts only; -Pyoin.vlcZip=<file> uses a downloaded zip.
val vlcVersion = "3.0.24"
val vlcSha256 = "fcf30850371ad10c9373cc4f0f4501e7dee49e3e9ae9f20c72fb2661a1ca6323"

abstract class FetchVlc : DefaultTask() {
    @get:Input abstract val version: Property<String>
    @get:Input abstract val sha256: Property<String>
    @get:Input @get:Optional abstract val localZip: Property<String>
    @get:Internal abstract val cacheDir: DirectoryProperty
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    /**
     * src/main/resources/licenses/libvlc-files.tsv: every file kept from the zip (libvlc.dll, libvlccore.dll and the
     * plugins, plugins/<folder>/lib<name>_plugin.dll) with its licenses and the third-party code built in. Everything
     * else is left out. The same table feeds the licenses view (OssCatalog), so a DLL can't ship without its notice.
     * The plugins cover playback of the files and streams Yoin hands libVLC (MP3, AAC / ALAC in MP4, FLAC, Ogg Vorbis /
     * Opus / Speex, WAV / AIFF / AU / CAF, WMA, Matroska audio, TTA; APE, WavPack and Musepack through FFmpeg's demuxers
     * in avcodec) from files and http(s).
     *
     * Licences (YOI-80, checked for VLC 3.0.24): each plugin declares "GNU Lesser General Public License, version 2.1
     * or later" in the DLL (vlc_entry_license) and every source file VLC builds it from carries the LGPL-2.1+ header
     * (opus_header.c: BSD, Xiph). Third-party code linked into them: FFmpeg (avcodec; LGPL-2.1+, VLC's contrib build has
     * no --enable-gpl), mpg123 (LGPL-2.1), libebml / libmatroska (mkv; LGPL-2.1+), FLAC, libogg, libvorbis, libopus,
     * Speex, SpeexDSP (BSD-3-Clause), zlib; and in gnutls (the TLS that https:// streams need): GnuTLS 3.8.13 and
     * libtasn1 (LGPL-2.1+), Nettle 3.10.2, GMP 6.3.0 and parts of libunistring (each LGPL-3.0-or-later OR
     * GPL-2.0-or-later; Yoin uses them under the LGPL 3.0 and ships its text and the GPL 3.0's, [licenseTexts]).
     * Left out on purpose, GPL-2.0+: faad (libfaad2; AAC goes to avcodec), mad (libmad; MP3 goes to mpg123), mpc
     * demux (Musepack goes to avcodec), sid (libsidplay2), dolby_surround_decoder, headphone_channel_mixer, mono,
     * t140, the misc/ logger / stats / audioscrobbler / export / vod_rtsp and every control/, gui/, lua/ and
     * services_discovery/ plugin.
     */
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val fileTable: RegularFileProperty

    /** The license texts and notices copied next to the DLLs (vlc/licenses/), so the installed folder carries them. */
    @get:InputFiles @get:PathSensitive(PathSensitivity.NAME_ONLY) abstract val licenseTexts: ConfigurableFileCollection

    @TaskAction
    fun fetch() {
        val v = version.get()
        val rows = fileTable.get().asFile.readLines().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split("\t") }
        val tableVersion = rows.firstOrNull { it[0] == "vlc" }?.getOrNull(1)
        check(tableVersion == v) { "${fileTable.get().asFile.name} describes VLC $tableVersion, fetchVlc downloads $v: update the table (and vlc-tls-NOTICE.txt)" }
        val keptFiles = rows.map { it[0] }.filter { it != "vlc" }.toSet()
        check(rows.all { it[0] == "vlc" || (it.size >= 2 && it[1].isNotBlank()) }) { "A file in ${fileTable.get().asFile.name} has no license" }
        val zip = localZip.orNull?.let(::JFile) ?: cacheDir.file("vlc-$v-win64.zip").get().asFile.also { f ->
            if (!f.isFile || sha(f) != sha256.get()) {
                f.parentFile.mkdirs()
                val url = "https://download.videolan.org/pub/videolan/vlc/$v/win64/vlc-$v-win64.zip"
                logger.lifecycle("Downloading $url")
                URI(url).toURL().openStream().use { input -> f.outputStream().use { input.copyTo(it) } }
            }
        }
        val actual = sha(zip)
        check(actual == sha256.get()) { "VLC zip ${zip.name}: SHA-256 $actual, expected ${sha256.get()}" }
        val out = outputDir.get().asFile
        out.deleteRecursively()
        out.mkdirs()
        val prefix = "vlc-$v/"
        var count = 0
        val found = mutableSetOf<String>()
        ZipFile(zip).use { z ->
            for (e in z.entries()) {
                if (e.isDirectory || !e.name.startsWith(prefix)) continue
                val rel = e.name.removePrefix(prefix)
                val keep = when {
                    rel == "COPYING.txt" || rel == "AUTHORS.txt" || rel == "THANKS.txt" -> true
                    rel in keptFiles -> found.add(rel)
                    else -> false
                }
                if (!keep) continue
                val target = JFile(out, rel)
                target.parentFile.mkdirs()
                z.getInputStream(e).use { input -> target.outputStream().use { input.copyTo(it) } }
                count++
            }
        }
        check(JFile(out, "libvlc.dll").isFile) { "libvlc.dll not found in ${zip.name}" }
        // A new VLC version that renamed or dropped a plugin must not ship without it unnoticed.
        check(found == keptFiles) { "Files missing from ${zip.name}: ${(keptFiles - found).sorted()}" }
        val legal = JFile(out, "licenses").apply { mkdirs() }
        licenseTexts.files.forEach { it.copyTo(JFile(legal, it.name), overwrite = true) }
        // No plugins cache (plugins.dat, from VLC's vlc-cache-gen): it records each plugin's modification time, and
        // installing the MSI gives the files new ones, so libVLC found it stale, printed an error per plugin (330 lines)
        // and scanned them all anyway (Leon's SurfacePro test, 12-14). Without it libVLC just scans.
        logger.lifecycle("libVLC $v: $count files in $out")
    }

    private fun sha(f: JFile): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { input ->
            val buf = ByteArray(1 shl 16)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}

val fetchVlc = tasks.register<FetchVlc>("fetchVlc") {
    group = "distribution"
    description = "Puts libVLC $vlcVersion for Windows x64 (videolan.org, SHA-256 checked) into the app's resources (vlc/)."
    val wanted = isWindowsHost || providers.gradleProperty("yoin.vlcZip").isPresent
    onlyIf { wanted }
    version.set(vlcVersion)
    sha256.set(vlcSha256)
    localZip.set(providers.gradleProperty("yoin.vlcZip"))
    cacheDir.set(layout.buildDirectory.dir("vlc-download"))
    outputDir.set(appResources.map { it.dir("windows-x64/vlc") })
    val licenses = layout.projectDirectory.dir("src/main/resources/licenses")
    fileTable.set(licenses.file("libvlc-files.tsv"))
    licenseTexts.from(listOf("libvlc-files.tsv", "vlc-tls-NOTICE.txt", "LGPL-2.1.txt", "LGPL-3.0.txt", "GPL-3.0.txt").map { licenses.file(it) })
}
tasks.matching { it.name == "prepareAppResources" }.configureEach { dependsOn(fetchVlc) }

// The bundle's version: jpackage builds it as packageVersion (it refuses 0.x on macOS), so the real one is written
// into Info.plist here, after createDistributable and before signing (the signature seals Info.plist).
val macInfoPlist = layout.buildDirectory.file("compose/binaries/main/app/Yoin.app/Contents/Info.plist")
val patchMacInfoPlist = tasks.register<Exec>("patchMacInfoPlist") {
    group = "distribution"
    description = "Writes CFBundleShortVersionString $yoinVersion and CFBundleVersion (the build number) into Yoin.app's Info.plist."
    val mac = isMacHost
    onlyIf { mac }
    dependsOn("createDistributable")
    commandLine(
        "/usr/libexec/PlistBuddy",
        "-c", "Set :CFBundleShortVersionString $yoinVersion",
        "-c", "Set :CFBundleVersion ${yoinBuildNumber.get()}",
        macInfoPlist.get().asFile.absolutePath,
    )
}

// createDistributable, patchMacInfoPlist, then re-sign the .app with the local Apple Development identity (mac/sign-app.sh):
// MusicKit only mints the developer token for a team-signed com.gpo.yoin.mac.
val signMacApp by tasks.registering(Exec::class) {
    group = "distribution"
    description = "Signs Yoin.app with the local Apple Development identity (mac/sign-app.sh)."
    val mac = isMacHost
    onlyIf { mac }
    dependsOn(patchMacInfoPlist)
    commandLine(
        "bash", rootProject.file("mac/sign-app.sh").absolutePath,
        layout.buildDirectory.dir("compose/binaries/main/app/Yoin.app").get().asFile.absolutePath,
    )
}

// YOI-80: the MSI's Start menu and desktop shortcuts carry Yoin's AppUserModelID (System.AppUserModel.ID), the one
// the app gives its process (WindowsAppIdentity.APP_ID), so Windows' media flyout and lock screen name the app "Yoin"
// with its icon instead of "Yoin.exe". jpackage writes the shortcuts in code with no way to add a property, so
// scripts/windows/msi-app-id.ps1 adds the MsiShortcutProperty rows (what WiX's <ShortcutProperty> compiles to) to
// the built MSI, right after packageMsi / packageReleaseMsi.
val windowsAppId = "com.gpo.yoin.Yoin"
for ((packageTask, dir) in listOf("packageMsi" to "main", "packageReleaseMsi" to "main-release")) {
    val stamp = tasks.register<Exec>("${packageTask}AppId") {
        group = "distribution"
        description = "Gives the shortcuts of the MSI from $packageTask the AppUserModelID $windowsAppId."
        val windows = isWindowsHost
        onlyIf { windows }
        commandLine(
            "powershell", "-NoProfile", "-ExecutionPolicy", "Bypass",
            "-File", rootProject.file("scripts/windows/msi-app-id.ps1").absolutePath,
            "-MsiDir", layout.buildDirectory.dir("compose/binaries/$dir/msi").get().asFile.absolutePath,
            "-AppId", windowsAppId,
        )
    }
    tasks.matching { it.name == packageTask }.configureEach { finalizedBy(stamp) }
}

// A DLNA renderer that plays nothing, answering SSDP on the real group, for trying Play on without a speaker
// (src/test/kotlin/com/gpo/yoin/desktop/dlna/FakeDlnaRenderer.kt; it logs the SOAP actions and whether each stream
// URL answers). Run it beside `:desktopApp:run`: ./gradlew :desktopApp:runFakeDlnaRenderer [-PdlnaName=<name>]
tasks.register<JavaExec>("runFakeDlnaRenderer") {
    group = "application"
    description = "Runs a fake DLNA renderer on this computer's network (no audio) for manual checks of Play on."
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.gpo.yoin.desktop.dlna.FakeDlnaRendererKt")
    args(providers.gradleProperty("dlnaName").getOrElse("Yoin Fake Renderer"))
}

compose.desktop {
    application {
        mainClass = "com.gpo.yoin.desktop.MainKt"
        // Packaging needs jpackage, which Android Studio's JBR lacks: -Pyoin.jpackageJdk=<JDK home>
        // (e.g. ~/.gradle/jdks/temurin-25/Contents/Home). `run` works on any JDK 21+.
        providers.gradleProperty("yoin.jpackageJdk").orNull?.let { javaHome = it }
        // The Dock's name for the app under `gradle run` (the packaged app's comes from its bundle). macOS's JVM only:
        // any other refuses to start with it.
        if (isMacHost) jvmArgs += "-Xdock:name=Yoin"
        // Debug switches, passed through as system properties (see YoinMacLib.kt, PlayerSelfTest.kt).
        listOf(
            "yoin.macPlayerLib", "yoin.musickitBridge", "yoin.musickitToken", "yoin.musickitSelfTest",
            "yoin.testSongId", "yoin.playerSelfTest", "yoin.playerSelfTestUrls", "yoin.vlcDir",
            // UI: a separate data dir (tests, screenshots), the silent player, window size, a start page.
            "yoin.desktop.dataDir", "yoin.desktop.logDir", "yoin.fakePlayer", "yoin.windowWidth", "yoin.windowHeight", "yoin.dev.route",
            "yoin.dev.play", "yoin.dev.theme", "yoin.dev.demoMarks", "yoin.dev.signin", "yoin.dev.rateDemo",
            "yoin.dev.marks", "yoin.dev.inboxUnlimited", "yoin.dev.queue", "yoin.dev.popup", "yoin.dev.notes", "yoin.dev.reduceMotion", "yoin.dev.libraryBench", "yoin.dev.latency", "yoin.dev.motion", "yoin.desktop.cacheDir", "yoin.dev.dlnaLoopback",
            // Spotify against a fake server (scripts/mac/mock_spotify_desktop.py): its bases, and a sign-in at launch.
            "yoin.spotify.apiBase", "yoin.spotify.authBase", "yoin.dev.spotify", "yoin.dev.spotifySteps",
            // Cloud sync against a fake Google (scripts/mac/mock_google_oauth.py + iosApp/tools/sync/fake_drive.py).
            "yoin.google.authBase", "yoin.google.driveBase", "yoin.dev.google", "yoin.dev.syncSteps",
        ).forEach { key ->
            providers.gradleProperty(key).orNull?.let { jvmArgs += "-D$key=$it" }
        }
        nativeDistributions {
            appResourcesRootDir.set(appResources)
            // jlink keeps only listed modules: java.net.http for the Worker token fetch / REST.
            // jdk.crypto.ec: TLS to the Apple Music API and https servers; jdk.unsupported: kotlinx / skiko.
            // java.logging: jaudiotagger (the Inbox's audio file tags) logs through java.util.logging.
            modules("java.instrument", "java.logging", "java.management", "java.net.http", "jdk.unsupported", "jdk.crypto.ec")
            // Each host builds its own: the DMG on a Mac, the MSI on Windows.
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi)
            packageName = "Yoin"
            vendor = "Yoin"
            description = "Yoin music player"
            copyright = "Copyright 2026 Chen Wuyi"
            // jpackage refuses a first number of 0 on macOS: the real version (yoinVersion) goes into Info.plist
            // through patchMacInfoPlist before signing.
            packageVersion = "1.0.0"
            windows {
                // MSI versions are major.minor.build (≤ 255.255.65535): the app's 0.8 and the build number, so each
                // build upgrades the one before it (same upgradeUuid: Windows replaces, never installs side by side).
                // The app's own version (app\Yoin.cfg) is the MSI's too, so Windows shows one number everywhere; About
                // still says 0.8.0 (build n).
                val msiVersion = "${yoinVersion.substringBeforeLast('.')}.${yoinBuildNumber.get().toIntOrNull()?.coerceIn(0, 65535) ?: 0}"
                packageVersion = msiVersion
                msiPackageVersion = msiVersion
                upgradeUuid = "CE839BE1-468C-44B3-B968-8AECE659A1F4"
                // Per user: %LOCALAPPDATA%\Yoin (Leon's SurfacePro install, 12-14), no administrator prompt.
                perUserInstall = true
                dirChooser = false
                menu = true
                menuGroup = "Yoin"
                shortcut = true
                iconFile.set(project.file("icons/Yoin.ico"))
            }
            macOS {
                // The App ID registered with MusicKit (shared with the SwiftUI YoinMac): with a team
                // signature (signMacApp) MusicKit mints the developer token itself.
                bundleID = "com.gpo.yoin.mac"
                minimumSystemVersion = "14.0"
                infoPlist {
                    // MusicKit's authorization prompt text (same words as iosApp/project.yml); the Local Network prompt
                    // (macOS 15+) for DLNA discovery and control (Play on).
                    // yoin:// brings Spotify's sign-in back (yoin://auth/spotify/callback, as on Android and iOS);
                    // the "Yoin Mac" Google client's reversed id brings Google's sign-in back (cloud sync).
                    extraKeysRawXml = """
                        <key>NSAppleMusicUsageDescription</key>
                        <string>Yoin plays and shows your Apple Music library.</string>
                        <key>NSLocalNetworkUsageDescription</key>
                        <string>Yoin finds DLNA speakers on your network and plays your Navidrome music on them.</string>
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
