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

    private fun walkKotlinFiles(dir: Path): Sequence<Path> =
        Files.walk(dir).asSequence().filter { Files.isRegularFile(it) && it.extension == "kt" }

    private fun resolveProjectRoot(): Path {
        val userDir = Paths.get(System.getProperty("user.dir")).toAbsolutePath().normalize()
        return if (Files.exists(userDir.resolve("app/src/main/java"))) userDir else userDir.parent
    }

    private fun Path.rel(root: Path): String = root.relativize(this.normalize()).invariantSeparatorsPathString
}
