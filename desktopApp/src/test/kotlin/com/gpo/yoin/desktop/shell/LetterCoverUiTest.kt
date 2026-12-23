package com.gpo.yoin.desktop.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.Anchors
import com.gpo.yoin.desktop.app.PlaylistTarget
import com.gpo.yoin.desktop.app.Popover
import com.gpo.yoin.desktop.app.Route
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.FakeSubsonicServer
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.Settings
import com.gpo.yoin.desktop.data.SubsonicSecret
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.image.CoverImage
import com.gpo.yoin.desktop.musickit.AppleMusicTokenSource
import com.gpo.yoin.desktop.pages.LibraryFilter
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.desktop.player.FakeMacPlayerNative
import com.gpo.yoin.desktop.player.MacDesktopPlayer
import com.gpo.yoin.desktop.ported.component.BackdropArtwork
import com.gpo.yoin.desktop.ported.component.letterCoverColors
import com.gpo.yoin.desktop.ported.theme.YoinArtworkShapes
import com.gpo.yoin.desktop.theme.ReduceMotion
import com.gpo.yoin.desktop.theme.ThemeMode
import com.gpo.yoin.desktop.theme.YoinDesktopTheme
import com.gpo.yoin.shared.library.YoinMonogram
import com.gpo.yoin.shared.tokens.YoinTokens
import com.gpo.yoin.symbols.YoinSymbols
import java.io.File
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A playlist with no artwork wears its letter cover (Android's LetterCover): the same letter and tone as Android and
 * iOS for a name, the face and the shape behind it in that tone's containers, drawn both when there is no artwork and
 * when it fails to load. PNGs of the covers and of the real pages, light and dark, into -Pyoin.shots (`letter-*`).
 */
@OptIn(ExperimentalTestApi::class)
class LetterCoverUiTest {
    private val shots = File(System.getProperty("yoin.shots") ?: "build/ui-shots").apply { mkdirs() }
    private lateinit var subsonic: FakeSubsonicServer
    private var savedLocale: Locale = Locale.getDefault()

    @BeforeTest
    fun setUp() {
        Locale.setDefault(Locale.ENGLISH)
        ReduceMotion.setForTest(false)
        // Its getCoverArt answers an error: pl-1 .. pl-3 have songs, so their covers are asked for and fail; the
        // empty ones never ask (the server would answer a stock placeholder).
        subsonic = FakeSubsonicServer().apply {
            albumCount = 6
            listOf("late drives" to 2, "陈的歌单" to 3, "🎧🎶" to 1, "Mornings" to 0, "night" to 0, "夜航" to 0).forEachIndexed { i, (name, songs) ->
                playlists["pl-${i + 1}"] = FakeSubsonicServer.Playlist(name, "demo", CopyOnWriteArrayList(List(songs) { "al-0000-${it + 1}" }))
            }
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

    /** The names, letters and tones of :shared's LetterCoverTest, Android's NewNameCoverTest and iOS's LetterCoverTests. */
    @Test
    fun theLetterAndToneMatchTheOtherPlatforms() {
        VECTORS.forEach { (name, letter, tone) ->
            assertEquals(letter, YoinMonogram.of(name), "letter of \"$name\"")
            assertEquals(tone, YoinTokens.LetterCover.tone(YoinMonogram.of(name)), "tone of \"$name\"")
        }
    }

    @Test
    fun theFaceAndShapeTakeTheTonesContainers() = runDesktopComposeUiTest((520 * SCALE).toInt(), (260 * SCALE).toInt()) {
        lateinit var scheme: ColorScheme
        mainClock.autoAdvance = false
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(SCALE)) {
                YoinDesktopTheme(SEED, ThemeMode.LIGHT) {
                    scheme = MaterialTheme.colorScheme
                    Row(Modifier.fillMaxSize().background(scheme.surface)) {
                        NAMES.forEachIndexed { i, name ->
                            Column {
                                BackdropArtwork(null, ItemKind.PLAYLIST, Modifier.testTag("none-$i"), size = 100.dp, letterName = name)
                                BackdropArtwork("${subsonic.url}/missing-$i.png", ItemKind.PLAYLIST, Modifier.testTag("failed-$i"), size = 100.dp, letterName = name)
                            }
                        }
                    }
                }
            }
        }
        repeat(30) { frames(48); Thread.sleep(20) }
        val image = onAllNodes(isRoot()).onFirst().captureToImage().toAwtImage()
        fun at(tag: String, fx: Float, fy: Float): Int {
            val b = onNodeWithTag(tag).getBoundsInRoot()
            return image.getRGB(((b.left.value + 100 * fx) * SCALE).toInt(), ((b.top.value + 100 * fy) * SCALE).toInt())
        }
        NAMES.forEachIndexed { i, name ->
            val colors = letterCoverColors(YoinMonogram.of(name), scheme)
            // The cover's start edge, clear of the letter; the shape's bump over the cover's top edge.
            assertNear(colors.face, at("none-$i", 0.36f, 0.64f), "$name: no artwork, the face")
            assertNear(colors.face, at("failed-$i", 0.36f, 0.64f), "$name: failed artwork, the face")
            assertNear(colors.backdrop, at("none-$i", 0.2f, 0.4f), "$name: the shape behind it")
        }
    }

    @Test
    fun covers_inPictures() {
        for (dark in listOf(false, true)) {
            runDesktopComposeUiTest((760 * SCALE).toInt(), (330 * SCALE).toInt()) {
                mainClock.autoAdvance = false
                setContent {
                    CompositionLocalProvider(LocalDensity provides Density(SCALE)) {
                        YoinDesktopTheme(SEED, if (dark) ThemeMode.DARK else ThemeMode.LIGHT) {
                            Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).padding(20.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                    NAMES.forEach { BackdropArtwork(null, ItemKind.PLAYLIST, size = 128.dp, letterName = it) }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                    NAMES.forEach { CoverImage(null, Modifier.size(80.dp), YoinArtworkShapes.Thumb, fallbackIcon = YoinSymbols.Playlist, letterName = it) }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                    NAMES.forEach { CoverImage(null, Modifier.size(36.dp), YoinArtworkShapes.Thumb, fallbackIcon = YoinSymbols.Playlist, letterName = it) }
                                }
                            }
                        }
                    }
                }
                frames(400)
                shot("covers", dark)
            }
        }
    }

    @Test
    fun pages_inPictures() {
        scene("home") { }
        scene("library", { it.copy(libraryFilter = LibraryFilter.PLAYLISTS.name) }) {
            onAllNodesWithTag(LibraryPanelTags.FULL_SCREEN, useUnmergedTree = true).onFirst().performMouseInput { moveTo(center); press(); release() }
        }
        scene("playlist") { app -> app.nav.go(Route.Playlist("pl-2", DesktopSource.SUBSONIC)) }
        scene("picker") { app ->
            val track = DesktopTrack("al-0000-1", DesktopSource.SUBSONIC, "Song 1", "Artist", "Album", null, 200_000L)
            app.popover = Popover.AddToPlaylist(PlaylistTarget.of(TrackItem(track, number = 1, albumId = "al-0000")), Anchors.HEART)
            until("the playlists") { onAllNodesWithTag(PlaylistTags.row("pl-1"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        }
    }

    private fun scene(
        name: String,
        settings: (Settings) -> Settings = { it },
        steps: DesktopComposeUiTest.(YoinApp) -> Unit,
    ) {
        for (dark in listOf(false, true)) {
            val store = LocalStore(null)
            val secrets = InMemorySecretStore().apply { put("nav", SubsonicSecret("token", "salt").encode()) }
            store.update { it.copy(accounts = listOf(Account("nav", AccountKind.SUBSONIC, "Navidrome · demo", subsonic.url, "demo")), activeAccountId = "nav") }
            store.settings { settings(it.copy(volume = 0f, albumTipShown = true, libraryTipShown = true, railExpanded = true, libraryWidth = 320f)) }
            val app = YoinApp(store, secrets, NoTokens, MacDesktopPlayer(FakeMacPlayerNative()))
            runDesktopComposeUiTest((1280 * SCALE).toInt(), (860 * SCALE).toInt()) {
                mainClock.autoAdvance = false
                setContent {
                    CompositionLocalProvider(LocalDensity provides Density(SCALE)) {
                        YoinDesktopTheme(SEED, if (dark) ThemeMode.DARK else ThemeMode.LIGHT) {
                            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer)) { YoinShell(app) }
                        }
                    }
                }
                until("the Library") { onAllNodesWithTag(LibraryPanelTags.PANEL, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
                steps(app)
                repeat(40) { frames(48); Thread.sleep(25) }
                shot(name, dark)
            }
        }
    }

    private fun assertNear(want: Color, got: Int, what: String) {
        val w = want.toArgb()
        val off = listOf(16, 8, 0).maxOf { abs((w shr it and 0xFF) - (got shr it and 0xFF)) }
        assertTrue(off <= 4, "$what: ${Integer.toHexString(got)}, want ${Integer.toHexString(w)}")
    }

    private fun DesktopComposeUiTest.shot(name: String, dark: Boolean) =
        ImageIO.write(onAllNodes(isRoot()).onFirst().captureToImage().toAwtImage(), "png", File(shots, "letter-$name-${if (dark) "dark" else "light"}.png"))

    private fun DesktopComposeUiTest.frames(ms: Long) {
        var t = 0L
        while (t < ms) {
            mainClock.advanceTimeBy(16)
            Thread.sleep(3)
            t += 16
        }
    }

    private fun DesktopComposeUiTest.until(what: String, ok: () -> Boolean) {
        repeat(250) {
            if (ok()) return
            frames(48)
            Thread.sleep(12)
        }
        assertTrue(ok(), what)
    }

    private companion object {
        const val SCALE = 2f
        const val SEED = 0xFF6750A4.toInt()

        /** A Latin letter in each tone, a Chinese one, and a name with no letter. */
        val NAMES = listOf("late drives", "Mornings", "night", "陈的歌单", "🎧🎶")

        val VECTORS = listOf(
            Triple("late drives", "L", 1), Triple("Mornings", "M", 2), Triple("night", "N", 3), Triple("陈的歌单", "陈", 1),
            Triple("  「夜」", "夜", 1), Triple("こもれび", "こ", 3), Triple("노래", "노", 1), Triple("#7 server", "7", 2),
            Triple("...And Justice", "A", 2), Triple("élodie", "É", 3), Triple("e\u0301lodie", "E", 3), Triple("ßeta", "ß", 2),
            Triple("\u01C6ungla", "\u01C5", 2), Triple("ი", "ი", 2), Triple("🎧 Chen", "C", 1), Triple("👨‍👩‍👧 3am", "3", 1),
            Triple("½ price", "P", 2), Triple("② two", "T", 3), Triple("٣ nights", "٣", 1), Triple("𠮷野家", "𠮷", 1),
            Triple("𝓁𝑜𝓋𝑒", "𝓁", 3), Triple("𐐨x", "𐐀", 2), Triple("", "", 0), Triple("  ", "", 0), Triple("🎧🎶", "", 0),
            Triple("❤️", "", 0), Triple(" · ", "", 0),
        )
    }
}
