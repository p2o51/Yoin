package com.gpo.yoin.desktop.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.test.MouseButton
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.PanelTab
import com.gpo.yoin.desktop.app.Route
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.FakeSubsonicServer
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.LyricsProviders
import com.gpo.yoin.desktop.data.NoAppleMusicTokens
import com.gpo.yoin.desktop.data.SubsonicSecret
import com.gpo.yoin.desktop.data.TranslationLanguages
import com.gpo.yoin.desktop.pages.PageTags
import com.gpo.yoin.desktop.pages.PlaylistPage
import com.gpo.yoin.desktop.pages.SettingsPage
import com.gpo.yoin.desktop.pages.SettingsTags
import com.gpo.yoin.desktop.player.DesktopPlaybackState
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.desktop.player.FakeDesktopPlayer
import com.gpo.yoin.desktop.ported.component.LyricsTags
import com.gpo.yoin.desktop.ported.theme.YoinShapeTokens
import com.gpo.yoin.desktop.theme.ThemeMode
import com.gpo.yoin.desktop.theme.YoinDesktopTheme
import com.gpo.yoin.shared.data.lyrics.LyricsResult
import com.gpo.yoin.shared.data.lyrics.LyricsTranslationResult
import com.gpo.yoin.shared.data.model.LyricLine
import com.gpo.yoin.shared.data.model.Lyrics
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
 * Mac 0.8 WP11 / WP12 in the real composables with the mouse, light and dark, PNGs to -Pyoin.shots: the lyrics'
 * Translate key → each line's translation unrolls under it (panel and Focus), Settings › Lyrics; a playlist page's ⋯
 * menu (Copy link, Rename…, Delete playlist…), the Rename popover, Remove from playlist with Undo, the delete confirm
 * dialog — against a fake Subsonic server and fake lyrics providers (nothing reaches the network, nothing plays).
 */
@OptIn(ExperimentalTestApi::class)
class LyricsLinksUiTest {
    private val shots = File(System.getProperty("yoin.shots") ?: "build/ui-shots").apply { mkdirs() }
    private var savedLocale: Locale = Locale.getDefault()
    private lateinit var subsonic: FakeSubsonicServer

    @BeforeTest
    fun setUp() {
        savedLocale = Locale.getDefault()
        Locale.setDefault(Locale.ENGLISH)
        subsonic = FakeSubsonicServer()
    }

    @AfterTest
    fun tearDown() {
        subsonic.close()
        Locale.setDefault(savedLocale)
    }

    // ------------------------------------------------------------------ WP11

    private val lines = listOf(
        LyricLine(1_000, "Paper lanterns on the water"), LyricLine(6_000, "Every light a little slower"),
        LyricLine(11_000, "I keep the harbor in my pocket"), LyricLine(16_000, "Fold it when the ferry's gone"),
        LyricLine(21_000, "Morning static, morning static"), LyricLine(26_000, "Sing it back the way you found it"),
    )
    private val translated = mapOf(
        0 to "水面上的纸灯笼", 1 to "每一盏灯都慢一点", 2 to "我把港口放进口袋", 3 to "渡轮走了就把它折起来", 4 to "清晨的杂音，清晨的杂音",
    )
    private val song = DesktopTrack("s1", DesktopSource.SUBSONIC, "Paper Lanterns", "Kiri Ono", "Harbor Lights", null, 200_000)

    private class Providers(private val lyrics: Lyrics, private val translations: Map<Int, String>) : LyricsProviders {
        override suspend fun autoFetch(title: String, artist: String, durationMs: Long?) = LyricsResult("x", lyrics, "qq", "qq-7")
        override fun servesNative(providerName: String, targetLanguage: String) = providerName == "qq" && TranslationLanguages.isChinese(targetLanguage)
        override fun switchCandidates(currentProviderName: String, targetLanguage: String) = emptyList<String>()
        override suspend fun translation(providerName: String, providerSongId: String?, title: String, artist: String) =
            LyricsTranslationResult("x", lyrics, "y", translations, "qq", "qq-7")
    }

    private fun lyricsApp(): YoinApp {
        val store = LocalStore(null).apply {
            settings { it.copy(translationLanguage = TranslationLanguages.SIMPLIFIED_CHINESE, panelTab = "lyrics", albumTipShown = true) }
        }
        val player = FakeDesktopPlayer(
            DesktopPlaybackState(queue = listOf(song), index = 0, isPlaying = false, positionMs = 12_000, positionSampledAtMs = System.nanoTime() / 1_000_000, durationMs = 200_000),
        )
        return YoinApp(store, InMemorySecretStore(), NoAppleMusicTokens, player, lyricsProviders = Providers(Lyrics(true, lines), translated))
    }

    @Test
    fun translateShowsEachLinesTranslationUnderIt() {
        for (dark in listOf(false, true)) {
            val app = lyricsApp()
            val mode = if (dark) "dark" else "light"
            run(app, dark, content = {
                Row(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f))
                    RightPanel(app, 400f)
                }
            }) { test ->
                test.until("the lyrics and the Translate key") { test.exists(LyricsKeyTags.TRANSLATE) }
                assertFalse(test.exists(LyricsTags.TRANSLATION))
                test.tap(LyricsKeyTags.TRANSLATE)
                test.until("translated") { app.showTranslation }
                test.until("the translations shown") { test.exists(LyricsTags.TRANSLATION) }
                test.frames(1_600)
                assertTrue(app.showTranslation)
                test.until("the toast") { app.snack?.text == "Lyrics translated" }
                test.shot("lyrics-translated-$mode")
                // Again: hidden (folded back), nothing asked again.
                test.tap(LyricsKeyTags.TRANSLATE)
                test.frames(1_600)
                assertFalse(app.showTranslation)
                assertFalse(test.exists(LyricsTags.TRANSLATION))
            }
        }
    }

    @Test
    fun focusShowsTheTranslationsToo() {
        for (dark in listOf(false, true)) {
            val app = lyricsApp()
            val mode = if (dark) "dark" else "light"
            run(app, dark, padded = false, content = {
                FocusMode(app, ShellLayout.compute(W.toFloat(), false, false))
            }) { test ->
                test.until("the Translate key in Focus") { test.exists(LyricsKeyTags.TRANSLATE) }
                app.translateLyrics()
                test.until("the translations") { test.exists(LyricsTags.TRANSLATION) }
                test.frames(1_800)
                test.shot("focus-translated-$mode")
            }
        }
    }

    @Test
    fun settingsPicksTheTranslationLanguage() {
        for (dark in listOf(false, true)) {
            val store = LocalStore(null)
            val app = YoinApp(store, InMemorySecretStore(), NoAppleMusicTokens, FakeDesktopPlayer(), lyricsProviders = Providers(Lyrics(true, lines), translated))
            // Settings › Backup and migration's one-time tip, seen: it would ring that section while this scrolls past.
            store.settings { it.copy(backupTipShown = true) }
            val mode = if (dark) "dark" else "light"
            run(app, dark, content = { SettingsPage(app) }) { test ->
                val chip = test.onNodeWithTag(SettingsTags.language(TranslationLanguages.TRADITIONAL_CHINESE))
                // Below the fold: scrolling there needs the clock running.
                test.test.mainClock.autoAdvance = true
                chip.performScrollTo()
                test.test.waitForIdle()
                test.test.mainClock.autoAdvance = false
                test.frames(400)
                chip.performMouseInput { click(center) }
                test.frames(500)
                assertEquals(TranslationLanguages.TRADITIONAL_CHINESE, store.data.value.settings.translationLanguage)
                assertEquals(TranslationLanguages.TRADITIONAL_CHINESE, app.translationLanguage)
                test.shot("settings-lyrics-$mode")
            }
        }
    }

    // ------------------------------------------------------------------ WP12

    private val copied = mutableListOf<String>()

    private fun playlistApp(): YoinApp {
        subsonic.albumCount = 1
        subsonic.songsPerAlbum = 4
        subsonic.playlists.clear()
        subsonic.playlistWrites.clear()
        subsonic.playlists["pl-1"] = FakeSubsonicServer.Playlist("Late Ferries", "demo").also { it.songs += listOf("al-0000-1", "al-0000-2", "al-0000-3", "al-0000-1") }
        val store = LocalStore(null)
        val secrets = InMemorySecretStore().apply { put("nav", SubsonicSecret("token", "salt").encode()) }
        store.update {
            it.copy(accounts = listOf(Account("nav", AccountKind.SUBSONIC, "Navidrome · demo", subsonic.url, "demo")), activeAccountId = "nav")
        }
        store.settings { it.copy(albumTipShown = true) }
        return YoinApp(store, secrets, NoAppleMusicTokens, FakeDesktopPlayer(), copyText = { copied += it })
    }

    @Test
    fun playlistMenuRenameRemoveAndDelete() {
        for (dark in listOf(false, true)) {
            val app = playlistApp()
            val mode = if (dark) "dark" else "light"
            run(app, dark, content = { PlaylistPage(app, Route.Playlist("pl-1", DesktopSource.SUBSONIC)) }) { test ->
                test.until("the playlist") { test.exists(PageTags.row(3)) }
                // ⋯ → the playlist's menu: Copy link (a server share), Rename…, Delete playlist….
                test.tap(PageTags.MORE)
                assertTrue(test.exists(MenuTags.row("Copy link")))
                assertTrue(test.exists(MenuTags.row("Rename…")))
                assertTrue(test.exists(MenuTags.row("Delete playlist…")))
                test.shot("playlist-menu-$mode")
                test.tap(MenuTags.row("Copy link"))
                test.until("the link") { copied.isNotEmpty() }
                assertEquals("${subsonic.url}/share/${subsonic.shareCalls.size}", copied.last())
                assertEquals(listOf("pl-1"), subsonic.shareCalls.last())
                test.until("Link copied") { app.snack?.text == "Link copied" }

                // Rename… → the popover under the title; Rename takes the new name to the server.
                test.tap(PageTags.MORE)
                test.tap(MenuTags.row("Rename…"))
                test.until("the rename popover") { test.exists(RenameTags.FIELD) }
                test.onNodeWithTag(RenameTags.FIELD).performTextReplacement("Night Ferries")
                test.frames(300)
                test.shot("playlist-rename-$mode")
                test.tap(RenameTags.CONFIRM)
                test.until("renamed on the server") { subsonic.playlists.getValue("pl-1").name == "Night Ferries" }
                test.until("Renamed") { app.snack?.text == "Renamed" }
                assertEquals("Night Ferries", test.text(PageTags.TITLE))

                // Remove from playlist on the second copy of song 1 (row 3): that copy goes, Undo puts it back.
                test.rightTap(PageTags.row(3))
                assertTrue(test.exists(MenuTags.row("Remove from playlist")))
                test.tap(MenuTags.row("Remove from playlist"))
                test.until("removed on the server") { subsonic.playlists.getValue("pl-1").songs.size == 3 }
                assertEquals(listOf("al-0000-1", "al-0000-2", "al-0000-3"), subsonic.playlists.getValue("pl-1").songs.toList())
                test.until("the toast with Undo") { test.exists(ToastTags.NEWEST_ACTION) && app.snack?.text == "Removed from Night Ferries" }
                test.until("the row gone") { !test.exists(PageTags.row(3)) }
                test.frames(600)
                test.shot("playlist-removed-$mode")
                test.tap(ToastTags.NEWEST_ACTION)
                test.until("put back") { subsonic.playlists.getValue("pl-1").songs.size == 4 }
                assertEquals(listOf("al-0000-1", "al-0000-2", "al-0000-3", "al-0000-1"), subsonic.playlists.getValue("pl-1").songs.toList())
                test.until("the row back") { test.exists(PageTags.row(3)) }

                // Delete playlist… → Android's confirm; Delete removes it.
                test.tap(PageTags.MORE)
                test.tap(MenuTags.row("Delete playlist…"))
                test.until("the confirm dialog") { test.exists(DialogTags.CONFIRM) }
                test.frames(500)
                test.shot("playlist-delete-$mode")
                assertTrue("pl-1" in subsonic.playlists, "nothing deleted before the confirm")
                test.tap(DialogTags.CONFIRM)
                test.until("deleted on the server") { "pl-1" !in subsonic.playlists }
                test.until("Playlist deleted") { app.snack?.text == "Playlist deleted" }
                assertTrue("pl-1" in app.hiddenPlaylists)
            }
        }
    }

    // ------------------------------------------------------------------ harness

    private class Ui(val test: DesktopComposeUiTest, val shots: File) {
        fun frames(ms: Long = 400) {
            var t = 0L
            while (t < ms) {
                test.mainClock.advanceTimeBy(50)
                Thread.sleep(6)
                t += 50
            }
        }

        fun until(what: String, ok: () -> Boolean) {
            repeat(200) {
                if (ok()) return
                frames(50)
                Thread.sleep(10)
            }
            assertTrue(ok(), what)
        }

        fun exists(tag: String) = test.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

        fun onNodeWithTag(tag: String) = test.onNodeWithTag(tag, useUnmergedTree = true)

        fun tap(tag: String) {
            test.onNodeWithTag(tag, useUnmergedTree = true).performMouseInput { click(center) }
            frames(450)
        }

        fun rightTap(tag: String) {
            test.onNodeWithTag(tag, useUnmergedTree = true).performMouseInput { click(center, MouseButton.Secondary) }
            frames(450)
        }

        fun text(tag: String): String =
            test.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString { it.text }

        fun shot(name: String) {
            ImageIO.write(test.onAllNodes(isRoot()).onFirst().captureToImage().toAwtImage(), "png", File(shots, "$name.png"))
        }
    }

    /** Runs [content] in the theme with the popup layer over it, then [steps]; one window per call. */
    private fun run(app: YoinApp, dark: Boolean, padded: Boolean = true, content: @Composable () -> Unit, steps: (Ui) -> Unit) =
        runDesktopComposeUiTest((W * SCALE).toInt(), (H * SCALE).toInt()) {
            mainClock.autoAdvance = false
            setContent { Harness(app, dark, padded, content) }
            val ui = Ui(this, shots)
            ui.frames(800)
            steps(ui)
        }

    @Composable
    private fun Harness(app: YoinApp, dark: Boolean, padded: Boolean, content: @Composable () -> Unit) {
        CompositionLocalProvider(LocalDensity provides Density(SCALE)) {
            YoinDesktopTheme(SEED, if (dark) ThemeMode.DARK else ThemeMode.LIGHT) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer)) {
                    if (padded) {
                        Column(Modifier.fillMaxSize()) {
                            Box(
                                Modifier.weight(1f).fillMaxWidth().padding(8.dp).clip(YoinShapeTokens.ExtraLarge)
                                    .background(MaterialTheme.colorScheme.surfaceContainerLowest),
                            ) {
                                CompositionLocalProvider(LocalMainWidth provides (W - 16).toFloat()) { content() }
                            }
                        }
                    } else {
                        Box(Modifier.fillMaxSize().fillMaxHeight()) { content() }
                    }
                    PopupLayer(app)
                }
            }
        }
    }

    private companion object {
        const val SCALE = 2f
        const val W = 1280
        const val H = 820
        const val SEED = 0xFF6750A4.toInt()
    }
}
