package com.gpo.yoin

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import kotlin.io.path.extension
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.name
import kotlin.io.path.readLines
import kotlin.io.path.readText
import kotlin.streams.asSequence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Mechanically enforces repository-wide architectural boundaries that previously lived as prose
 * in `AGENTS.md` and `docs/ARCHITECTURE.md`.
 */
class ArchitectureGuardrailTest {

    private val allowedManifestPermissions = setOf(
        "android.permission.INTERNET",
        "android.permission.ACCESS_NETWORK_STATE",
        "android.permission.CHANGE_WIFI_MULTICAST_STATE",
        "android.permission.FOREGROUND_SERVICE",
        "android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK",
        "android.permission.FOREGROUND_SERVICE_DATA_SYNC",
        "android.permission.RECEIVE_BOOT_COMPLETED",
        "android.permission.POST_NOTIFICATIONS",
        "android.permission.POST_PROMOTED_NOTIFICATIONS",
        "android.permission.RECORD_AUDIO", // Inbox song recognition (ShazamKit / YOI-8)
        "android.permission.CAMERA", // Inbox "+" panel's viewfinder (Inbox v3), asked when 拍照 is tapped
        "android.permission.VIBRATE",
    )

    private val forbiddenProviderMediaDtos = setOf(
        "com.gpo.yoin.data.remote.Song",
        "com.gpo.yoin.data.remote.AlbumId3",
        "com.gpo.yoin.data.remote.AlbumWithSongsId3",
        "com.gpo.yoin.data.remote.ArtistId3",
        "com.gpo.yoin.data.remote.ArtistWithAlbumsId3",
        "com.gpo.yoin.data.remote.PlaylistWithSongs",
        "com.gpo.yoin.data.remote.applemusic.AppleMusicSong",
        "com.gpo.yoin.data.remote.applemusic.AppleMusicAlbum",
        "com.gpo.yoin.data.remote.applemusic.AppleMusicArtist",
        "com.gpo.yoin.data.remote.applemusic.AppleMusicPlaylist",
    )

    private val singleProviderOrSyntheticEntityAllowlist = setOf(
        "SpotifyHomeAlbumCache",
        "SpotifyHomeArtistCache",
        "SpotifyLibraryAlbumCache",
        "SpotifyLibraryArtistCache",
        "SpotifyLibraryPlaylistCache",
        "SpotifyLibraryTrackCache",
        "LyricsCache",
        "LyricsTranslationCache",
    )

    private val multiplatformAndroidx =
        listOf("lifecycle", "navigation3", "navigationevent", "savedstate", "annotation", "collection", "graphics.shapes")

    private val androidOnlyCompose = Regex(
        """\.(LocalContext|LocalView|LocalConfiguration|LocalResources|ComposeView|AbstractComposeView|""" +
            """nativeCanvas|as(Android|Compose)\w+|asImageBitmap|toAndroid\w+|dynamic(Light|Dark)ColorScheme)$|""" +
            """\.ui\.viewinterop\.""",
    )

    private val androidQualifiedName = Regex("""(?<![\w."])android\.[a-z]+\.""")

    @Test
    fun should_keepCommonMainPureMultiplatform_when_scanningSharedModule() {
        val root = resolveProjectRoot()
        val commonMain = root.resolve("shared/src/commonMain")
        val forbiddenImport = Regex("""^\s*import\s+(android\.|androidx\.|java\.|platform\.|kotlinx\.cinterop\.)""")
        val violations = mutableListOf<String>()

        walkKotlinFiles(commonMain).forEach { file ->
            file.readLines().forEachIndexed { idx, line ->
                if (forbiddenImport.containsMatchIn(line)) {
                    violations += "${file.rel(root)}:${idx + 1}: $line"
                }
            }
        }

        assertTrue(
            "Platform imports leaked into shared/src/commonMain:\n${violations.joinToString("\n")}",
            violations.isEmpty(),
        )
    }

    /**
     * Getting the UI ready to share with the desktop app (KMP): a UI file that touches Android directly can't move
     * into a shared module. The files that already do are listed in [ANDROID_UI_BASELINE]; the list may only shrink.
     *
     * New UI code keeps Android out, or puts the Android part in its own `*Android.kt` file (activities are Android by
     * nature and exempt). `R` / `stringResource`, Coil and `java.*` are still allowed: they have no shared
     * replacement in the project yet.
     */
    @Test
    fun should_keepNewUiFilesFreeOfAndroid_when_scanningUi() {
        val root = resolveProjectRoot()
        val uiDir = root.resolve("app/src/main/java/com/gpo/yoin/ui")
        val baseline = root.resolve(ANDROID_UI_BASELINE).readLines().filter { it.isNotBlank() && !it.startsWith("#") }
        val offenders = walkKotlinFiles(uiDir)
            .filterNot { it.name.endsWith("Activity.kt") || it.name.endsWith("Android.kt") }
            .mapNotNull { file ->
                file.readLines().firstOrNull(::touchesAndroid)?.let { line ->
                    uiDir.relativize(file).invariantSeparatorsPathString to line.trim()
                }
            }
            .toMap()

        val added = (offenders.keys - baseline.toSet()).sorted()
        assertTrue(
            "These UI files use Android directly. Move that part into a `*Android.kt` file " +
                "(or, for a file that was only renamed or split, update $ANDROID_UI_BASELINE):\n" +
                added.joinToString("\n") { "$it: ${offenders[it]}" },
            added.isEmpty(),
        )
        assertEquals(
            "These files no longer use Android directly (or are gone): remove them from $ANDROID_UI_BASELINE",
            emptyList<String>(),
            baseline.filterNot(offenders::containsKey),
        )
    }

    @Test
    fun should_tellAndroidFromSharedCode_when_readingALine() {
        listOf(
            "import android.content.Context",
            "import androidx.activity.compose.BackHandler",
            "import androidx.core.net.toUri",
            "import androidx.compose.ui.platform.LocalContext",
            "import androidx.compose.ui.viewinterop.AndroidView",
            "import androidx.compose.ui.graphics.asImageBitmap",
            "    if (android.os.Build.VERSION.SDK_INT >= 33) {",
        ).forEach { assertTrue("Should count as Android: $it", touchesAndroid(it)) }
        listOf(
            "import androidx.compose.material3.Text",
            "import androidx.compose.ui.platform.LocalDensity",
            "import androidx.compose.ui.res.stringResource",
            "import androidx.lifecycle.ViewModel",
            "import com.gpo.yoin.R",
            " * Same curve as android.view.animation.PathInterpolator.",
            "    val a = 1 // android.os.SystemClock is not used here",
        ).forEach { assertTrue("Should not count as Android: $it", !touchesAndroid(it)) }
    }

    @Test
    fun should_notLeakProviderMediaDtos_when_scanningDomainModelsAndUi() {
        val root = resolveProjectRoot()
        val modelDir = root.resolve("app/src/main/java/com/gpo/yoin/data/model")
        val uiDir = root.resolve("app/src/main/java/com/gpo/yoin/ui")
        val violations = mutableListOf<String>()

        walkKotlinFiles(modelDir).forEach { file ->
            file.readLines().forEachIndexed { idx, line ->
                val trimmed = line.trim()
                if (
                    trimmed.startsWith("import com.gpo.yoin.data.remote.") ||
                    trimmed.startsWith("import com.gpo.yoin.data.source.")
                ) {
                    violations += "${file.rel(root)}:${idx + 1}: $trimmed"
                }
            }
        }

        walkKotlinFiles(uiDir).forEach { file ->
            file.readLines().forEachIndexed { idx, line ->
                val trimmed = line.trim()
                if (trimmed.startsWith("import ")) {
                    val imported = trimmed.removePrefix("import ").trim()
                    if (
                        imported in forbiddenProviderMediaDtos ||
                        imported.startsWith("com.gpo.yoin.data.source.spotify.dto.")
                    ) {
                        violations += "${file.rel(root)}:${idx + 1}: $trimmed"
                    }
                }
            }
        }

        assertTrue(
            "Provider transport DTOs leaked across neutral domain/UI boundaries:\n${violations.joinToString("\n")}",
            violations.isEmpty(),
        )
    }

    @Test
    fun should_includeProviderColumn_when_roomEntityStoresRemoteMediaIds() {
        val root = resolveProjectRoot()
        val dataDir = root.resolve("app/src/main/java/com/gpo/yoin/data")
        val entityRegex = Regex("""@Entity(?:\([^)]*\))?\s*(?:data\s+)?class\s+(\w+)\s*\((.*?)\n\)""", RegexOption.DOT_MATCHES_ALL)
        val remoteIdFields = listOf("songId", "albumId", "artistId", "playlistId", "trackId")
        val violations = mutableListOf<String>()

        walkKotlinFiles(dataDir).forEach { file ->
            val text = file.readText()
            if ("@Entity" !in text) return@forEach
            entityRegex.findAll(text).forEach { match ->
                val className = match.groupValues[1]
                val body = match.groupValues[2]
                if (className in singleProviderOrSyntheticEntityAllowlist) return@forEach
                val referencesRemoteId = remoteIdFields.any { field -> Regex("""\bval\s+$field\s*:""").containsMatchIn(body) }
                val declaresProvider = Regex("""\bval\s+(?:provider|trackProvider)\s*:""").containsMatchIn(body)
                if (referencesRemoteId && !declaresProvider) {
                    violations += "${file.rel(root)}: @Entity $className references a remote entity ID without a `provider` column"
                }
            }
        }

        assertTrue(
            "Room @Entity multi-provider isolation violations:\n${violations.joinToString("\n")}",
            violations.isEmpty(),
        )
    }

    @Test
    fun should_keepRepositoryCollaboratorsAcyclicAndBounded_when_scanningDataRepository() {
        val root = resolveProjectRoot()
        val repoDir = root.resolve("app/src/main/java/com/gpo/yoin/data/repository")
        val violations = mutableListOf<String>()

        walkKotlinFiles(repoDir)
            .filter { it.name != "YoinRepository.kt" }
            .forEach { file ->
                val lines = file.readLines()
                if (lines.size > 750) {
                    violations += "${file.rel(root)} has ${lines.size} lines (max 750 for extracted collaborators)"
                }
                lines.forEachIndexed { idx, line ->
                    val code = line.substringBefore("//").trim()
                    if (Regex("""\bval\s+\w+\s*:\s*YoinRepository\b""").containsMatchIn(code)) {
                        violations += "${file.rel(root)}:${idx + 1} injects YoinRepository (creates cycle)"
                    }
                }
            }

        assertTrue(
            "Repository decomposition violations:\n${violations.joinToString("\n")}",
            violations.isEmpty(),
        )
    }

    @Test
    fun should_matchDeclaredManifestPermissionsAndPredictiveBackOptIn_when_checkingAndroidManifest() {
        val root = resolveProjectRoot()
        val manifest = root.resolve("app/src/main/AndroidManifest.xml").readText()

        val declaredPermissions = Regex("""<uses-permission\s+android:name="([^"]+)"""")
            .findAll(manifest)
            .map { it.groupValues[1] }
            .toSet()

        assertEquals(
            "AndroidManifest.xml permissions changed — update Play Data Safety & privacy policy before modifying allowlist",
            allowedManifestPermissions,
            declaredPermissions,
        )

        assertTrue(
            "Application must keep android:enableOnBackInvokedCallback=\"true\"",
            manifest.contains("""android:enableOnBackInvokedCallback="true""""),
        )

        val detailActivityBlocks = Regex("""<activity\b[^>]*DetailActivity[^>]*>""", RegexOption.DOT_MATCHES_ALL)
            .findAll(manifest)
            .map { it.value }
            .toList()
        assertTrue("Expected DetailActivity declarations in AndroidManifest.xml", detailActivityBlocks.isNotEmpty())
        detailActivityBlocks.forEach { block ->
            assertTrue(
                "Every *DetailActivity must declare @style/Theme.Yoin.DetailTranslucent so persistent bottom-bar predictive back works:\n$block",
                block.contains("@style/Theme.Yoin.DetailTranslucent"),
            )
        }
    }

    private fun touchesAndroid(line: String): Boolean {
        val code = line.trim()
        if (code.startsWith("*") || code.startsWith("/*") || code.startsWith("//")) return false
        if (!code.startsWith("import ")) return androidQualifiedName.containsMatchIn(code.substringBefore("//"))
        val imported = code.removePrefix("import ").substringBefore(" as ").trim()
        return when {
            imported.startsWith("android.") -> true
            imported.startsWith("androidx.compose.") -> androidOnlyCompose.containsMatchIn(imported)
            imported.startsWith("androidx.") -> multiplatformAndroidx.none { imported.startsWith("androidx.$it.") }
            else -> false
        }
    }

    private fun walkKotlinFiles(dir: Path): Sequence<Path> =
        Files.walk(dir).asSequence().filter { Files.isRegularFile(it) && it.extension == "kt" }

    private fun resolveProjectRoot(): Path {
        val userDir = Paths.get(System.getProperty("user.dir")).toAbsolutePath().normalize()
        return if (Files.exists(userDir.resolve("app/src/main/java"))) userDir else userDir.parent
    }

    private fun Path.rel(root: Path): String = root.relativize(this.normalize()).invariantSeparatorsPathString

    private companion object {
        const val ANDROID_UI_BASELINE = "app/src/test/resources/architecture/android-ui-baseline.txt"
    }
}
