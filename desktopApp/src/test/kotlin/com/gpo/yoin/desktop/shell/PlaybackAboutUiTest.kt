package com.gpo.yoin.desktop.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.Route
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.AlbumAboutRecord
import com.gpo.yoin.desktop.data.FakeSubsonicServer
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.SubsonicSecret
import com.gpo.yoin.desktop.musickit.AppleMusicTokenSource
import com.gpo.yoin.desktop.pages.AlbumPage
import com.gpo.yoin.desktop.pages.SettingsPage
import com.gpo.yoin.desktop.pages.SettingsTags
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.desktop.player.FakeMacPlayerNative
import com.gpo.yoin.desktop.player.MacDesktopPlayer
import com.gpo.yoin.desktop.player.MacEngine
import com.gpo.yoin.desktop.player.MacPlayerEvent
import com.gpo.yoin.desktop.player.PlayMode
import com.gpo.yoin.desktop.ported.component.AlbumAboutTags
import com.gpo.yoin.ui.theme.YoinShapeTokens
import com.gpo.yoin.desktop.theme.ThemeMode
import com.gpo.yoin.desktop.theme.YoinDesktopTheme
import com.gpo.yoin.shared.albumabout.AlbumAiCredits
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Mac 0.8 WP5 / WP6 in the real composables, light and dark, with PNGs: Settings › Streaming quality (a click reaches
 * the store and the next stream URL), the toast when a song can't be played and the player skips on (the player's
 * own error path over the fake native layer), and the scrapbook's About from the phone (credits line, card, Read all).
 */
@OptIn(ExperimentalTestApi::class)
class PlaybackAboutUiTest {
    private val shots = File(System.getProperty("yoin.shots") ?: "build/ui-shots").apply { mkdirs() }
    private lateinit var subsonic: FakeSubsonicServer
    private var savedLocale: Locale = Locale.getDefault()

    @BeforeTest
    fun setUp() {
        Locale.setDefault(Locale.ENGLISH)
        subsonic = FakeSubsonicServer().apply {
            albumCount = 1
            songsPerAlbum = 6
            looks["al-0000"] = FakeSubsonicServer.AlbumLook(
                "Harbor Lights", "Kiri Ono", listOf("Morning Static", "Night Ferry", "Slow Tide", "Paper Lanterns", "Harbor Lights", "Postcards"),
                """"year":2021,"releaseDate":{"year":2021,"month":5,"day":3},"recordLabels":[{"name":"Harbor Records"}]""",
            )
        }
    }

    @AfterTest
    fun tearDown() {
        subsonic.close()
        Locale.setDefault(savedLocale)
    }

    private object NoTokens : AppleMusicTokenSource {
        override suspend fun developerToken(): String? = null
        override suspend fun userToken(): String? = null
    }

    private fun track(n: Int, title: String) = DesktopTrack(
        "al-0000-$n", DesktopSource.SUBSONIC, title, "Kiri Ono", "Harbor Lights", null, 200_000L,
        streamUrl = "http://nd/rest/stream?id=al-0000-$n&t=tok&s=salt", suffix = "flac", bitRateKbps = 980,
    )

    private fun app(native: FakeMacPlayerNative, about: List<AlbumAboutRecord> = emptyList()): YoinApp {
        val store = LocalStore(null)
        val secrets = InMemorySecretStore().apply { put("nav", SubsonicSecret("token", "salt").encode()) }
        store.update {
            it.copy(
                accounts = listOf(Account("nav", AccountKind.SUBSONIC, "Navidrome · demo", subsonic.url, "demo")),
                activeAccountId = "nav", albumAbouts = about,
            )
        }
        store.settings { it.copy(volume = 0f, playMode = PlayMode.REPEAT_ALL.name, albumTipShown = true) }
        // The real Mac player over the fake native layer: nothing is ever played.
        return YoinApp(store, secrets, NoTokens, MacDesktopPlayer(native))
    }

    @Composable
    private fun Harness(app: YoinApp, dark: Boolean, bar: Boolean, page: @Composable () -> Unit) {
        CompositionLocalProvider(LocalDensity provides Density(SCALE)) {
            YoinDesktopTheme(SEED, if (dark) ThemeMode.DARK else ThemeMode.LIGHT) {
                val m = ShellLayout.compute(W.toFloat(), false, false)
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer)) {
                    Column(Modifier.fillMaxSize()) {
                        Box(
                            Modifier.weight(1f).fillMaxWidth().padding(8.dp).clip(YoinShapeTokens.ExtraLarge)
                                .background(MaterialTheme.colorScheme.surfaceContainerLowest),
                        ) {
                            CompositionLocalProvider(LocalMainWidth provides (W - 16).toFloat()) { page() }
                        }
                        if (bar) BottomBar(app, m)
                    }
                    PopupLayer(app)
                }
            }
        }
    }

    private fun shot(name: String, test: DesktopComposeUiTest) =
        ImageIO.write(test.onAllNodes(isRoot()).onFirst().captureToImage().toAwtImage(), "png", File(shots, "$name.png"))

    private fun DesktopComposeUiTest.frames(ms: Long = 600) {
        var t = 0L
        while (t < ms) {
            mainClock.advanceTimeBy(50)
            Thread.sleep(6)
            t += 50
        }
    }

    private fun DesktopComposeUiTest.until(what: String, ok: () -> Boolean) {
        repeat(150) {
            if (ok()) return
            frames(50)
            Thread.sleep(20)
        }
        assertTrue(ok(), what)
    }

    private fun DesktopComposeUiTest.exists(tag: String) = runCatching { onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode() }.isSuccess

    private fun DesktopComposeUiTest.text(tag: String): String =
        onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString { it.text }

    // ------------------------------------------------------------------ WP5

    @Test
    fun streamingQualitySetting() {
        for (dark in listOf(false, true)) {
            val native = FakeMacPlayerNative()
            val app = app(native)
            runDesktopComposeUiTest((W * SCALE).toInt(), (H * SCALE).toInt()) {
                mainClock.autoAdvance = false
                setContent { Harness(app, dark, bar = false) { SettingsPage(app) } }
                frames(900)
                val chip = onNodeWithTag(SettingsTags.quality("192"), useUnmergedTree = true)
                chip.performScrollTo()
                frames(300)
                chip.performMouseInput { moveTo(center); press(); release() }
                frames(600)
                assertEquals("192", app.store.data.value.settings.streamQuality)
                // The next song that loads asks the server for a 192 kbps MP3.
                app.player.play(listOf(track(1, "Morning Static")))
                val url = native.lastQueue.items.single()
                assertTrue("maxBitRate=192&format=mp3&estimateContentLength=true" in url, url)
                shot("playback-quality-${if (dark) "dark" else "light"}", this)
            }
        }
    }

    // ------------------------------------------------------------------ WP15

    @Test
    fun volumeLevelingSetting() {
        for (dark in listOf(false, true)) {
            val native = FakeMacPlayerNative()
            val app = app(native)
            // Settings › Backup and migration's one-time tip, seen: it would ring that section while this scrolls past.
            app.store.settings { it.copy(backupTipShown = true) }
            runDesktopComposeUiTest((W * SCALE).toInt(), (H * SCALE).toInt()) {
                mainClock.autoAdvance = false
                setContent { Harness(app, dark, bar = false) { SettingsPage(app) } }
                frames(900)
                // A song tagged −3 dB (track) / −9 dB (album) playing By album (the default): −5 dB with the pre-amp.
                val tagged = track(1, "Morning Static").copy(
                    replayGain = com.gpo.yoin.desktop.player.TrackReplayGain(trackGainDb = -3f, albumGainDb = -9f, trackPeak = 0.9f, albumPeak = 0.95f),
                )
                app.player.play(listOf(tagged))
                assertEquals(com.gpo.yoin.desktop.player.ReplayGainRules.dbToLinear(-5f), native.gains.last().getValue("al-0000-1"), 1e-5f)
                val off = onNodeWithTag(SettingsTags.leveling("track"), useUnmergedTree = true)
                // Below the fold: scrolling there needs the clock running.
                mainClock.autoAdvance = true
                off.performScrollTo()
                waitForIdle()
                mainClock.autoAdvance = false
                frames(300)
                shot("settings-volume-leveling-${if (dark) "dark" else "light"}", this)
                // By track: kept, and the song playing follows at once (−3 dB + 4 dB = +1 dB: full scale, no mix).
                off.performMouseInput { moveTo(center); press(); release() }
                frames(600)
                assertEquals("track", app.store.data.value.settings.volumeLeveling)
                assertTrue("al-0000-1" !in native.gains.last())
                onNodeWithTag(SettingsTags.leveling("off"), useUnmergedTree = true).performMouseInput { moveTo(center); press(); release() }
                frames(600)
                assertEquals("off", app.store.data.value.settings.volumeLeveling)
                assertEquals(emptyMap(), native.gains.last())
                shot("settings-volume-leveling-off-${if (dark) "dark" else "light"}", this)
            }
        }
    }

    @Test
    fun skipToastWhenASongCantBePlayed() {
        for (dark in listOf(false, true)) {
            val native = FakeMacPlayerNative()
            val app = app(native)
            runDesktopComposeUiTest((W * SCALE).toInt(), (H * SCALE).toInt()) {
                mainClock.autoAdvance = false
                setContent {
                    Harness(app, dark, bar = true) {
                        Text("Harbor Lights", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(32.dp))
                    }
                }
                frames(600)
                app.player.play(listOf(track(1, "Morning Static"), track(2, "Night Ferry"), track(3, "Slow Tide")))
                frames(300)
                // The stream fails (a 404, a file the server can't read): the player skips on and says so.
                native.emit(MacPlayerEvent.Error(MacEngine.AV, native.lastQueue.generation, 0, "NSURLErrorDomain -1100: not found"))
                until("the skip toast") { exists(ToastTags.NEWEST) }
                frames(900)
                assertEquals("Night Ferry", app.playback.value.current?.title)
                assertTrue(app.playback.value.isPlaying)
                assertTrue(app.snack!!.text.contains("Morning Static") && app.snack!!.text.contains("Skipped"), app.snack!!.text)
                shot("playback-skip-toast-${if (dark) "dark" else "light"}", this)
            }
        }
    }

    // ------------------------------------------------------------------ WP6

    private val phoneAbout: List<AlbumAboutRecord> = run {
        fun row(kind: String, key: String, answer: String, at: Long, prompt: String? = null, title: String? = null) =
            AlbumAboutRecord("English", "subsonic", "al-0000", "Harbor Lights", "Kiri Ono", kind, key, prompt, title, answer, at, at)
        listOf(
            row("canonical", "credits", AlbumAiCredits(producers = listOf("Mika Hale"), mastering = listOf("Ono Studio"), recordedTime = "Winter 2020", recordedStudios = listOf("Pier Rooms, Yokohama")).encode(), 1_000L),
            row(
                "canonical", "blurb",
                "Kiri Ono wrote Harbor Lights over one winter of late ferries between Yokohama and the islands, and it sounds like it: " +
                    "tape hiss, brass that arrives a beat late, songs that end where the boat docks. The record found its audience slowly, " +
                    "through late-night radio, and Paper Lanterns became the one people hum on the walk home. Ono has said the title track " +
                    "was recorded in a single take with the studio door open to the harbor.",
                1_000L,
            ),
            row("ask", "who plays the trumpet", "Mika Hale, who also produced it, plays on Night Ferry and Postcards.", 2_000L, "Who plays the trumpet?", "The trumpet"),
        )
    }

    @Test
    fun scrapbookAboutFromThePhone() {
        for (dark in listOf(false, true)) {
            val app = app(FakeMacPlayerNative(), phoneAbout)
            val mode = if (dark) "dark" else "light"
            runDesktopComposeUiTest((W * SCALE).toInt(), (H * SCALE).toInt()) {
                mainClock.autoAdvance = false
                setContent { Harness(app, dark, bar = false) { AlbumPage(app, Route.Album("al-0000", DesktopSource.SUBSONIC, "al-0000-2")) } }
                until("the album and its About") { exists(AlbumAboutTags.CARD) }
                frames(1200)
                val credits = text(AlbumAboutTags.CREDITS)
                assertTrue("Harbor Records" in credits && "Mika Hale" in credits && "Ono Studio" in credits, credits)
                assertTrue(text(AlbumAboutTags.CREDITS).indexOf("Harbor Records") < credits.indexOf("Mika Hale"), "the service's label first")
                assertFalse(exists(AlbumAboutTags.RELEASED), "the list beside it ends with the release date")
                assertTrue(exists(AlbumAboutTags.READ_ALL), "a long paragraph and a question: Read all")
                shot("about-card-$mode", this)
                // Read all opens it in place: the whole paragraph, then the question asked on the phone.
                onNodeWithTag(AlbumAboutTags.CARD).performMouseInput { moveTo(center); press(); release() }
                frames(1200)
                assertEquals("Show less", text(AlbumAboutTags.READ_ALL))
                shot("about-card-open-$mode", this)
            }
        }
    }

    /** YOI-34: Apple Music's own notes as the card (no ✦, the service named), from the album's catalog attributes. */
    @Test
    fun scrapbookAboutFromApplesNotes() {
        val view = com.gpo.yoin.desktop.data.AlbumAboutView.of(
            emptyList(), "apple_music:album:100", listOf("Harbor Records"), "2021-05-03",
            serviceNotes = "Kiri Ono's third album was written on late ferries between Yokohama and the islands. " +
                "Brass arrives a beat late, tape hiss sits under every song, and each one ends where the boat docks. " +
                "Paper Lanterns became the one people hum on the walk home; the title track was cut in one take, " +
                "with the studio door open to the harbor. The record found its audience slowly, through late-night radio " +
                "and friends passing it on, and it has stayed there: a winter album that people come back to every year.",
        )
        for (dark in listOf(false, true)) {
            val mode = if (dark) "dark" else "light"
            runDesktopComposeUiTest(900, 700) {
                mainClock.autoAdvance = false
                setContent {
                    YoinDesktopTheme(SEED, if (dark) ThemeMode.DARK else ThemeMode.LIGHT) {
                        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLowest).padding(24.dp)) {
                            com.gpo.yoin.desktop.ported.component.AlbumAboutPiece(view, tilt = -1.5f)
                        }
                    }
                }
                frames(600)
                assertEquals("Apple Music", text(AlbumAboutTags.SERVICE))
                shot("about-card-apple-$mode", this)
                onNodeWithTag(AlbumAboutTags.CARD).performMouseInput { moveTo(center); press(); release() }
                frames(900)
                assertEquals("Show less", text(AlbumAboutTags.READ_ALL))
                shot("about-card-apple-open-$mode", this)
            }
        }
    }

    private companion object {
        const val SCALE = 2f
        const val W = 1440
        const val H = 900
        const val SEED = 0xFF6750A4.toInt()
    }
}
