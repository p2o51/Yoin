package com.gpo.yoin.desktop.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.AlbumRatingRecord
import com.gpo.yoin.desktop.data.FakeSubsonicServer
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.LocalRating
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.LyricsProviders
import com.gpo.yoin.desktop.data.Note
import com.gpo.yoin.desktop.data.PlayRecord
import com.gpo.yoin.desktop.data.SubsonicSecret
import com.gpo.yoin.desktop.data.TrackSnapshot
import com.gpo.yoin.desktop.data.TranslationLanguages
import com.gpo.yoin.desktop.musickit.AppleMusicTokenSource
import com.gpo.yoin.desktop.player.DesktopPlaybackState
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.desktop.player.FakeDesktopPlayer
import com.gpo.yoin.desktop.theme.ThemeMode
import com.gpo.yoin.desktop.theme.YoinDesktopTheme
import com.gpo.yoin.shared.data.lyrics.LyricsResult
import com.gpo.yoin.shared.data.lyrics.LyricsTranslationResult
import com.gpo.yoin.shared.data.model.LyricLine
import com.gpo.yoin.shared.data.model.Lyrics
import java.awt.image.BufferedImage
import java.io.File
import java.time.ZoneOffset
import javax.imageio.ImageIO
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred

/**
 * The whole window over a made-up library (a fake server with generated covers, a silent player, made-up lyrics with a
 * translation), at any size and resizable while it runs: what YOI-250's UI tests and pictures stand on.
 */
@OptIn(ExperimentalTestApi::class)
internal class RoomsAndFocusStage(private val shots: File = File(System.getProperty("yoin.shots") ?: "build/ui-shots")) : AutoCloseable {
    val subsonic = FakeSubsonicServer().apply {
        covers = true
        albumCount = ALBUMS.size
        songsPerAlbum = 10
        artistName = "Kiri Ono"
        ALBUMS.forEachIndexed { i, (name, artist) -> looks["al-%04d".format(i)] = FakeSubsonicServer.AlbumLook(name, artist, SONGS, """"year":${2015 + i % 10}""") }
        playlists["pl-1"] = FakeSubsonicServer.Playlist("Evening walk", "demo", java.util.concurrent.CopyOnWriteArrayList(listOf("al-0000-1", "al-0001-2")))
        playlists["pl-2"] = FakeSubsonicServer.Playlist("Morning Static", "demo", java.util.concurrent.CopyOnWriteArrayList(listOf("al-0002-1")))
    }

    init {
        shots.mkdirs()
    }

    override fun close() = subsonic.close()

    private object NoTokens : AppleMusicTokenSource {
        override suspend fun developerToken(): String? = null
        override suspend fun userToken(): String? = null
    }

    /** Lyrics with a translation; [gate] holds the translation back until it is completed. */
    class Words(private val lines: List<LyricLine>, private val gate: CompletableDeferred<Unit>? = null) : LyricsProviders {
        override suspend fun autoFetch(title: String, artist: String, durationMs: Long?) = LyricsResult("x", Lyrics(true, lines), "qq", "qq-7")
        override fun servesNative(providerName: String, targetLanguage: String) = true
        override fun switchCandidates(currentProviderName: String, targetLanguage: String) = emptyList<String>()
        override suspend fun translation(providerName: String, providerSongId: String?, title: String, artist: String): LyricsTranslationResult {
            gate?.await()
            return LyricsTranslationResult("x", Lyrics(true, lines), "x", TRANSLATIONS, "qq", "qq-7")
        }
    }

    fun track(n: Int = 0, title: String = "Paper Lanterns", artist: String = "Kiri Ono") = DesktopTrack(
        "al-%04d-%d".format(n, n + 1), DesktopSource.SUBSONIC, title, artist, ALBUMS[n].first,
        "${subsonic.url}/rest/getCoverArt?id=al-%04d&size=600".format(n), 220_000,
    )

    fun app(
        queue: List<DesktopTrack> = listOf(track()),
        positionMs: Long = 22_000,
        libraryOpen: Boolean = false,
        playing: Boolean = false,
        words: LyricsProviders = Words(LINES),
    ): YoinApp {
        val store = LocalStore(null)
        val secrets = InMemorySecretStore().apply { put("nav", SubsonicSecret("token", "salt").encode()) }
        val hour = 3_600_000L
        store.update {
            it.copy(
                accounts = listOf(Account("nav", AccountKind.SUBSONIC, "Navidrome · demo", subsonic.url, "demo")),
                activeAccountId = "nav",
                plays = (0 until 6).map { i ->
                    val album = "al-%04d".format(i)
                    val (name, artist) = ALBUMS[i]
                    PlayRecord(TrackSnapshot("$album-1", DesktopSource.SUBSONIC, SONGS[0], artist, name, album, "ar-1", album), "nav", NOW - (i * 7 + 1) * hour)
                },
                albumRatings = listOf(
                    AlbumRatingRecord("nav", "subsonic", "al-0000", 9.1f, "Written for the walk home along the water.", NOW - 3 * 24 * hour, NOW - 3 * 24 * hour),
                    AlbumRatingRecord("nav", "subsonic", "al-0002", 8.2f, "A quiet one.", NOW - 9 * 24 * hour, NOW - 9 * 24 * hour),
                    AlbumRatingRecord("nav", "subsonic", "al-0003", 8.8f, "Loud and bright.", NOW - 12 * 24 * hour, NOW - 12 * 24 * hour),
                ),
                localRatings = listOf(
                    LocalRating("nav", "subsonic", "al-0000-2", 9.3f, 5, updatedAt = NOW - 48 * hour),
                    LocalRating("nav", "subsonic", "al-0000-4", 8.8f, 4, updatedAt = NOW - 48 * hour),
                ),
                notes = mapOf(
                    "subsonic:al-0000-4" to listOf(Note(id = "n1", atMs = 74_000, text = "The lanterns come in on the second verse", accountId = "nav", createdAt = NOW - 50 * hour, title = "Paper Lanterns")),
                ),
                albumNotes = mapOf(
                    "subsonic:album:al-0000" to listOf(Note(id = "a1", text = "Low tide at six, nobody on the pier.", accountId = "nav", createdAt = NOW - 60 * hour, title = "Harbor Lights", artist = "Kiri Ono")),
                ),
            )
        }
        store.settings {
            it.copy(
                volume = 0.6f, albumTipShown = true, libraryTipShown = true, railExpanded = libraryOpen, libraryWidth = 300f,
                translationLanguage = TranslationLanguages.SIMPLIFIED_CHINESE, panelTab = "lyrics",
            )
        }
        val player = FakeDesktopPlayer(
            DesktopPlaybackState(
                queue = queue, index = 0, isPlaying = playing, positionMs = positionMs,
                positionSampledAtMs = System.nanoTime() / 1_000_000, durationMs = 220_000, volume = 0.6f,
            ),
        )
        return YoinApp(store, secrets, NoTokens, player, clock = { NOW }, zone = ZoneOffset.UTC, lyricsProviders = words)
    }

    /** The window while it runs: [width] × [height] dp, changeable. */
    inner class Window(val test: DesktopComposeUiTest, val app: YoinApp, private val scale: Float) {
        var width by mutableStateOf(0f)
        var height by mutableStateOf(0f)

        /**
         * Painted only for a picture. The test renderer draws the whole window in software for every 16 ms of its clock,
         * moving or not: about 20 ms each with Focus open, twice that on CI's Windows, where the longer tests ran out of
         * time. Composition, layout, motion, pointer and semantics run in every frame all the same.
         */
        var painted by mutableStateOf(false)
            private set

        fun frames(ms: Long) {
            var t = 0L
            while (t < ms) {
                test.mainClock.advanceTimeBy(16)
                Thread.sleep(1)
                t += 16
            }
        }

        fun until(what: String, ok: () -> Boolean) {
            repeat(250) {
                if (ok()) return
                frames(48)
                Thread.sleep(12)
            }
            assertTrue(ok(), what)
        }

        /** Covers come over HTTP: give them time to land. */
        fun settle(ms: Long = 1_600) = repeat((ms / 80).toInt()) {
            frames(48)
            Thread.sleep(25)
        }

        fun exists(tag: String) = test.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

        /** Whether VoiceOver finds it: what is cleared from the semantics isn't there. */
        fun readable(tag: String) = test.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

        /** What has the keyboard, in dp; empty when nothing (or the whole window) has. */
        fun focused(): List<Rect> = test.onAllNodes(isFocused(), useUnmergedTree = true).fetchSemanticsNodes()
            .map { n -> n.boundsInRoot.let { Rect(it.left / scale, it.top / scale, it.right / scale, it.bottom / scale) } }

        fun press(key: Key) {
            test.onNodeWithTag(STAGE).performKeyInput { pressKey(key) }
            frames(64)
        }

        /** A node's place in the window, in dp; with Focus open its own, not the hidden window's of the same name. */
        fun bounds(tag: String): Rect = (if (readable(tag)) test.onAllNodesWithTag(tag) else test.onAllNodesWithTag(tag, useUnmergedTree = true)).onLast().fetchSemanticsNode().boundsInRoot
            .let { Rect(it.left / scale, it.top / scale, it.right / scale, it.bottom / scale) }

        /** A node's top and height in px, unclipped; null when it isn't there. */
        fun place(tag: String): Pair<Float, Float>? =
            test.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().firstOrNull()?.let { it.positionInRoot.y to it.size.height.toFloat() }

        /** The pointer to ([x], [y]) dp. */
        fun point(x: Float, y: Float) {
            test.onNodeWithTag(STAGE).performMouseInput { moveTo(Offset(x * scale, y * scale)) }
            frames(32)
        }

        fun clickAt(x: Float, y: Float) {
            test.onNodeWithTag(STAGE).performMouseInput { moveTo(Offset(x * scale, y * scale)); press(); release() }
            frames(64)
        }

        fun click(tag: String) = bounds(tag).center.let { clickAt(it.x, it.y) }

        fun image(): BufferedImage {
            painted = true
            Snapshot.sendApplyNotifications()
            val all = test.onNodeWithTag(STAGE).captureToImage().toAwtImage()
            painted = false
            return all.getSubimage(0, 0, (width * scale).toInt().coerceAtMost(all.width), (height * scale).toInt().coerceAtMost(all.height))
        }

        fun shot(name: String) {
            ImageIO.write(image(), "png", File(shots, "$name.png"))
        }
    }

    fun run(app: YoinApp, w: Int, h: Int, dark: Boolean = false, scale: Float = 1.5f, maxW: Int = w, maxH: Int = h, steps: Window.() -> Unit) =
        runDesktopComposeUiTest((maxW * scale).toInt(), (maxH * scale).toInt()) {
            mainClock.autoAdvance = false
            val window = Window(this, app, scale).also {
                it.width = w.toFloat()
                it.height = h.toFloat()
            }
            setContent {
                CompositionLocalProvider(LocalDensity provides Density(scale)) {
                    YoinDesktopTheme(SEED, if (dark) ThemeMode.DARK else ThemeMode.LIGHT) {
                        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer).testTag(STAGE), contentAlignment = Alignment.TopStart) {
                            Box(Modifier.requiredSize(window.width.dp, window.height.dp).drawWithContent { if (window.painted) drawContent() }) { YoinShell(app) }
                        }
                    }
                }
            }
            window.frames(300)
            window.steps()
        }

    companion object {
        const val STAGE = "stage"
        const val SEED = 0xFF6750A4.toInt()
        const val NOW = 1_800_000_000_000L

        val SONGS = listOf("Morning Static", "Night Ferry", "Slow Tide", "Paper Lanterns", "Harbor Lights", "Postcards", "Tidepools", "Gull", "Shoal", "Drift")
        val ALBUMS = listOf(
            "Harbor Lights" to "Kiri Ono", "Low Tide" to "Kiri Ono", "Night Market" to "Mira Sato", "Paper Lanterns" to "Kiri Ono",
            "Slow Weather" to "Hana Ito", "Glass Garden" to "Mira Sato", "Postcards" to "Tomo Aoki", "Blue Hour" to "Hana Ito",
            "Small Rooms" to "Tomo Aoki", "June Rain" to "Kiri Ono", "Lighthouse" to "Mira Sato", "Echo Park" to "Hana Ito",
            "Long Shadows" to "Tomo Aoki", "First Snow" to "Mira Sato", "Ferry Home" to "Kiri Ono", "Window Seat" to "Hana Ito",
        )

        /** Made-up lines, some long enough to take two rows. */
        val LINES: List<LyricLine> = listOf(
            "Paper lanterns on the water", "Every light a little slower than the one that went before it",
            "I keep the harbor in my pocket", "Fold it when the ferry's gone", "Morning static, morning static",
            "Sing it back the way you found it, sing it slowly to the shore", "Every window holds a weather", "Every weather holds a name",
            "Count the boats and count them over", "None of them is coming in", "Paper lanterns, paper lanterns",
            "Hold the night a little longer", "Someone left the kettle singing", "Someone left the radio on",
            "All the streets run down to water", "All the water runs to dawn", "Paper lanterns on the water", "One by one and then they're gone",
        ).mapIndexed { i, t -> LyricLine(1_000L + i * 5_000L, t) }

        val TRANSLATIONS: Map<Int, String> = listOf(
            "水面上的纸灯笼", "每一盏光都比前一盏慢一点点，慢慢地熄在水里", "我把港口收进口袋", "等渡船走了再把它折好", "清晨的电流声，清晨的电流声",
            "照你找到它的样子唱回去，慢慢唱给岸边听", "每扇窗里都有一种天气", "每种天气都有名字", "数一数船，再数一遍", "没有一艘要进港",
            "纸灯笼啊，纸灯笼", "把夜晚再留久一点", "有人忘了炉上的水壶", "有人忘了关收音机", "所有的街都通向水边", "所有的水都流向黎明", "水面上的纸灯笼", "一盏一盏，然后都不见了",
        ).mapIndexed { i, t -> i to t }.toMap()
    }
}
