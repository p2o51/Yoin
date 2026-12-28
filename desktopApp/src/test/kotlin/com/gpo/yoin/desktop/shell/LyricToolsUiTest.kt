package com.gpo.yoin.desktop.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.MouseButton
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.LyricsPick
import com.gpo.yoin.desktop.data.LyricsProviders
import com.gpo.yoin.desktop.data.NoAppleMusicTokens
import com.gpo.yoin.desktop.data.TranslationLanguages
import com.gpo.yoin.desktop.data.trackKey
import com.gpo.yoin.desktop.player.DesktopPlaybackState
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.desktop.player.FakeDesktopPlayer
import com.gpo.yoin.desktop.ported.component.LyricsTags
import com.gpo.yoin.ui.theme.YoinShapeTokens
import com.gpo.yoin.desktop.theme.ThemeMode
import com.gpo.yoin.desktop.theme.YoinDesktopTheme
import com.gpo.yoin.shared.data.lyrics.LrcParser
import com.gpo.yoin.shared.data.lyrics.LyricsCandidate
import com.gpo.yoin.shared.data.lyrics.LyricsResult
import com.gpo.yoin.shared.data.lyrics.LyricsSearchSong
import com.gpo.yoin.shared.data.lyrics.LyricsTranslationResult
import com.gpo.yoin.shared.data.lyrics.ProviderSection
import com.gpo.yoin.shared.data.model.LyricLine
import com.gpo.yoin.shared.data.model.Lyrics
import com.gpo.yoin.desktop.share.ShareCardPng
import com.gpo.yoin.shared.share.ShareFormat
import com.gpo.yoin.shared.share.ShareTone
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.StandardTestDispatcher

/**
 * The lyric tools in the real composables with the mouse, light and dark, PNGs to -Pyoin.shots: the tool pill at the
 * foot of the panel's Lyrics tab (Find lyrics · Translate · Select), picking lines (✓ then clicks, ⇧-click, a drag),
 * Copy with the song's credit, a line's right-click menu, Find lyrics (search → apply, kept for the song), Edit lyrics,
 * the lyrics card, the empty state's Find / Paste, and Focus's pill — against fake lyrics providers (nothing reaches
 * the network, nothing plays).
 */
@OptIn(ExperimentalTestApi::class)
class LyricToolsUiTest {
    private val shots = File(System.getProperty("yoin.shots") ?: "build/ui-shots").apply { mkdirs() }
    private var savedLocale: Locale = Locale.getDefault()
    private val savedCopy = LyricsCardOutput.copy

    @BeforeTest
    fun setUp() {
        savedLocale = Locale.getDefault()
        Locale.setDefault(Locale.ENGLISH)
    }

    @AfterTest
    fun tearDown() {
        Locale.setDefault(savedLocale)
        LyricsCardOutput.copy = savedCopy
    }

    private val lines = listOf(
        LyricLine(1_000, "Paper lanterns on the water"), LyricLine(6_000, "Every light a little slower"),
        LyricLine(11_000, "I keep the harbor in my pocket"), LyricLine(16_000, "Fold it when the ferry's gone"),
        LyricLine(21_000, "Morning static, morning static"), LyricLine(26_000, "Sing it back the way you found it"),
        LyricLine(31_000, "Every window holds a weather"), LyricLine(36_000, "Every weather holds a name"),
    )
    private val song = DesktopTrack("s1", DesktopSource.SUBSONIC, "Paper Lanterns", "Kiri Ono", "Harbor Lights", null, 200_000)
    private val betterLrc = "[00:01.00]Lanterns, paper, on the water\n[00:06.00]Every light a little slower\n[00:11.00]Harbor, pocket, ferry gone"

    private class Providers(private val lyrics: Lyrics?, private val better: String) : LyricsProviders {
        override suspend fun autoFetch(title: String, artist: String, durationMs: Long?) = lyrics?.let { LyricsResult("x", it, "qq", "qq-7") }
        override fun servesNative(providerName: String, targetLanguage: String) = false
        override fun switchCandidates(currentProviderName: String, targetLanguage: String) = emptyList<String>()
        override suspend fun translation(providerName: String, providerSongId: String?, title: String, artist: String): LyricsTranslationResult? = null
        override suspend fun search(query: String, song: LyricsSearchSong) = listOf(
            ProviderSection(
                "qq",
                listOfNotNull(
                    lyrics?.let { LyricsCandidate("qq", "qq-7", "Paper Lanterns", "Kiri Ono") },
                    LyricsCandidate("qq", "qq-8", "Paper Lanterns (Live)", "Kiri Ono"),
                ),
                null,
            ),
            ProviderSection("netease", listOf(LyricsCandidate("netease", "ne-9", "Paper Lanterns", "Kiri Ono & The Ferries")), null),
            ProviderSection("huawei", emptyList(), null),
            ProviderSection("lrclib", emptyList(), "timeout"),
        )
        override suspend fun fetchSelected(providerName: String, songId: String) =
            if (songId == "ne-9") LyricsResult(better, LrcParser.parse(better), providerName, songId) else null
    }

    private val copied = mutableListOf<String>()

    private fun app(lyrics: Lyrics? = Lyrics(true, lines), store: LocalStore = LocalStore(null)): com.gpo.yoin.desktop.app.YoinApp {
        store.settings { it.copy(translationLanguage = TranslationLanguages.SIMPLIFIED_CHINESE, panelTab = "lyrics", albumTipShown = true) }
        val player = FakeDesktopPlayer(
            DesktopPlaybackState(queue = listOf(song), index = 0, isPlaying = false, positionMs = 12_000, positionSampledAtMs = System.nanoTime() / 1_000_000, durationMs = 200_000),
        )
        return com.gpo.yoin.desktop.app.YoinApp(
            store, InMemorySecretStore(), NoAppleMusicTokens, player, lyricsProviders = Providers(lyrics, betterLrc), copyText = { copied += it },
        )
    }

    @Test
    fun pickLinesThenCopyThem() {
        for (dark in listOf(false, true)) {
            val app = app()
            val mode = if (dark) "dark" else "light"
            copied.clear()
            run(app, dark, content = { Panel(app) }) { test ->
                test.until("the tool pill") { test.exists(LyricsToolTags.PILL) && test.exists(LyricsTags.line(3)) }
                assertTrue(test.exists(LyricsToolTags.FIND))
                assertTrue(test.exists(LyricsToolTags.TRANSLATE))
                assertTrue(test.exists(LyricsToolTags.SELECT))
                test.frames(1_200)
                test.shot("lyrics-tools-$mode")

                // ✓: select mode — the bar reads the count, clicks pick instead of seeking.
                test.tap(LyricsToolTags.SELECT)
                test.until("select mode") { app.lyricTools.selecting && test.exists(LyricsToolTags.DONE) }
                assertEquals("0 / 15", test.text(LyricsToolTags.COUNT))
                test.tap(LyricsTags.line(1))
                test.shiftTap(LyricsTags.line(3))
                test.tap(LyricsTags.line(5))
                assertEquals(setOf(1, 2, 3, 5), app.lyricTools.selected)
                assertEquals(12_000L, app.player.state.value.positionMs.coerceAtLeast(12_000L), "picking doesn't seek")
                test.until("the count") { test.text(LyricsToolTags.COUNT) == "4 / 15" }
                test.frames(800)
                test.shot("lyrics-selected-$mode")

                // ⌘C (Ctrl+C on Windows): the lines, a gap where the pick skips, the credit; select mode ends.
                test.key(java.awt.event.KeyEvent.VK_C, shortcut = true)
                test.until("copied") { copied.isNotEmpty() }
                assertEquals(
                    "Every light a little slower\nI keep the harbor in my pocket\nFold it when the ferry's gone\n\nSing it back the way you found it\n\n— Paper Lanterns\nKiri Ono",
                    copied.last(),
                )
                assertFalse(app.lyricTools.selecting)
                test.until("the toast") { app.snack?.text == "Copied 4 lines" }

                // A drag across lines picks them without ✓ first.
                test.drag(LyricsTags.line(2), LyricsTags.line(4))
                assertTrue(app.lyricTools.selecting)
                assertEquals(setOf(2, 3, 4), app.lyricTools.selected)
                // Esc ends picking.
                test.key(java.awt.event.KeyEvent.VK_ESCAPE)
                assertFalse(app.lyricTools.selecting)

                // A line's right-click menu: Play from here, Copy line, Select, Translate, Find / Edit lyrics….
                test.rightTap(LyricsTags.line(4))
                test.until("the line's menu") { app.menu != null }
                assertTrue(test.exists(MenuTags.row("Play from here")))
                assertTrue(test.exists(MenuTags.row("Select")))
                assertTrue(test.exists(MenuTags.row("Share as image…")))
                assertTrue(test.exists(MenuTags.row("Find lyrics…")))
                test.frames(400)
                test.shot("lyrics-line-menu-$mode")
                test.tap(MenuTags.row("Copy line"))
                test.until("one line copied") { copied.last() == "Morning static, morning static\n\n— Paper Lanterns\nKiri Ono" }
            }
        }
    }

    @Test
    fun findLyricsAppliesAndKeepsThePick() {
        for (dark in listOf(false, true)) {
            val store = LocalStore(null)
            val app = app(store = store)
            val mode = if (dark) "dark" else "light"
            run(app, dark, content = { Panel(app) }) { test ->
                test.until("the tool pill") { test.exists(LyricsToolTags.FIND) && test.exists(LyricsTags.line(3)) }
                test.tap(LyricsToolTags.FIND)
                test.until("the results") { test.exists(FindLyricsTags.row("netease", "ne-9")) }
                assertEquals("Paper Lanterns Kiri Ono", test.text(FindLyricsTags.FIELD))
                test.frames(800)
                test.shot("lyrics-find-$mode")
                test.tap(FindLyricsTags.row("netease", "ne-9"))
                test.until("applied") { app.lyricTools.currentLines().firstOrNull()?.text == "Lanterns, paper, on the water" }
                test.until("closed") { app.popover == null }
                test.until("the toast") { app.snack?.text == "Lyrics applied from NetEase" }
                val pick = store.data.value.lyricsPicks[trackKey(song)]
                assertNotNull(pick)
                assertEquals("netease", pick.provider)

                // Edit lyrics: the shown lyrics as LRC; Apply keeps your text.
                test.tap(LyricsToolTags.SELECT)
                test.tap(LyricsToolTags.EDIT)
                test.until("the editor") { test.exists(EditLyricsTags.FIELD) }
                assertTrue(test.text(EditLyricsTags.FIELD).startsWith("[00:01.00]Lanterns, paper, on the water"))
                test.onNodeWithTag(EditLyricsTags.FIELD).performTextReplacement("[00:01.00]My own first line\n[00:05.00]My own second line")
                test.frames(400)
                test.shot("lyrics-edit-$mode")
                test.tap(EditLyricsTags.APPLY)
                test.until("edited") { app.lyricTools.currentLines().map { it.text } == listOf("My own first line", "My own second line") }
                assertEquals(LyricsPick.MANUAL, store.data.value.lyricsPicks.getValue(trackKey(song)).provider)
            }
        }
    }

    @Test
    fun lyricsCardCopiesAnImage() {
        for (dark in listOf(false, true)) {
            val app = app()
            val mode = if (dark) "dark" else "light"
            val images = mutableListOf<ShareCardPng>()
            LyricsCardOutput.copy = { images += it; true }
            run(app, dark, content = { Panel(app) }) { test ->
                test.until("the lines") { test.exists(LyricsTags.line(3)) }
                test.drag(LyricsTags.line(0), LyricsTags.line(2))
                test.tap(LyricsTags.line(5))
                assertEquals(setOf(0, 1, 2, 5), app.lyricTools.selected)
                test.tap(LyricsToolTags.CARD)
                test.until("the card") { test.exists(LyricsCardTags.CARD) }
                test.frames(900)
                test.shot("lyrics-card-$mode")
                // The share toolkit's style: the Lyrics tones and Card / Story, as the song and album images.
                assertTrue(test.exists(ShareTags.tone(ShareTone.Deep)))
                test.tap(ShareTags.tone(ShareTone.Deep))
                test.tap(ShareTags.format(ShareFormat.Story))
                test.frames(900)
                test.shot("lyrics-card-story-$mode")
                test.tap(ShareTags.format(ShareFormat.Card))
                test.frames(600)
                test.tap(LyricsCardTags.COPY)
                test.until("the image") { images.isNotEmpty() }
                assertEquals(1_440, images.single().width)
                assertTrue(images.single().height > 600, "four lines and the header fit: ${images.single().height}")
                test.until("the toast") { app.snack?.text == "Image copied" }
                assertFalse(app.lyricTools.selecting)
                if (!dark) File(shots, "lyrics-card-export.png").writeBytes(images.single().bytes)

                // A line's right-click Share as image…: that line alone as a card.
                test.until("the card closed") { app.popover == null }
                test.frames(800) // the popover's exit runs out before the next click
                test.rightTap(LyricsTags.line(4))
                test.until("the line's menu") { app.menu != null }
                test.tap(MenuTags.row("Share as image…"))
                test.until("the card for one line") { (app.popover as? com.gpo.yoin.desktop.app.Popover.LyricsCard)?.card?.lines == listOf("Morning static, morning static") }
                assertEquals(setOf(4), app.lyricTools.selected)
                // The pick bar's Copy key copies too.
                test.key(java.awt.event.KeyEvent.VK_ESCAPE)
                test.tap(LyricsToolTags.COPY)
                test.until("copied from the key") { copied.lastOrNull()?.startsWith("Morning static, morning static") == true }
            }
        }
    }

    @Test
    fun noLyricsOffersFindAndPaste() {
        for (dark in listOf(false, true)) {
            val app = app(lyrics = null)
            val mode = if (dark) "dark" else "light"
            run(app, dark, content = { Panel(app) }) { test ->
                test.until("the empty state") { test.exists(LyricsToolTags.EMPTY_FIND) }
                assertTrue(test.exists(LyricsToolTags.EMPTY_PASTE))
                test.frames(600)
                test.shot("lyrics-empty-$mode")
                test.tap(LyricsToolTags.EMPTY_PASTE)
                test.until("the editor") { test.exists(EditLyricsTags.FIELD) }
                test.onNodeWithTag(EditLyricsTags.FIELD).performTextReplacement("A line of my own\nAnother one")
                test.frames(300)
                test.tap(EditLyricsTags.APPLY)
                test.until("the pasted lines") { test.exists(LyricsTags.line(1)) }
                assertEquals(listOf("A line of my own", "Another one"), app.lyricTools.currentLines().map { it.text })
            }
        }
    }

    @Test
    fun focusHasTheToolsAndThePick() {
        for (dark in listOf(false, true)) {
            val app = app()
            val mode = if (dark) "dark" else "light"
            run(app, dark, padded = false, content = { FocusMode(app, ShellLayout.compute(W.toFloat(), false, false)) }) { test ->
                test.until("the pill in Focus") { test.exists(LyricsToolTags.PILL) && test.exists(LyricsTags.line(4)) }
                app.lyricTools.enterSelect(3)
                app.lyricTools.toggle(4)
                test.frames(1_200)
                assertTrue(test.exists(LyricsToolTags.COPY))
                test.shot("focus-selected-$mode")
            }
        }
    }

    // ------------------------------------------------------------------ harness

    @Composable
    private fun Panel(app: com.gpo.yoin.desktop.app.YoinApp) {
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f))
            RightPanel(app, 360f)
        }
    }

    private class Ui(val test: DesktopComposeUiTest, val shots: File) {
        fun frames(ms: Long = 400) {
            var t = 0L
            while (t < ms) {
                test.mainClock.advanceTimeBy(50)
                Thread.sleep(6)
                t += 50
            }
        }

        // Generous: the providers answer on Dispatchers.IO in real time, which a loaded machine slows.
        fun until(what: String, ok: () -> Boolean) {
            repeat(600) {
                if (ok()) return
                frames(50)
                Thread.sleep(10)
            }
            assertTrue(ok(), what)
        }

        fun exists(tag: String) = test.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

        fun onNodeWithTag(tag: String) = test.onNodeWithTag(tag, useUnmergedTree = true)

        fun tap(tag: String) {
            onNodeWithTag(tag).performMouseInput { click(center) }
            frames(450)
        }

        fun shiftTap(tag: String) {
            onNodeWithTag(tag).performKeyInput { keyDown(androidx.compose.ui.input.key.Key.ShiftLeft) }
            onNodeWithTag(tag).performMouseInput { click(center) }
            onNodeWithTag(tag).performKeyInput { keyUp(androidx.compose.ui.input.key.Key.ShiftLeft) }
            frames(450)
        }

        fun rightTap(tag: String) {
            onNodeWithTag(tag).performMouseInput { click(center, MouseButton.Secondary) }
            frames(450)
        }

        /** Press on [from]'s middle, move to [to]'s, let go. */
        fun drag(from: String, to: String) {
            val a = onNodeWithTag(from).fetchSemanticsNode().boundsInRoot.center
            val b = onNodeWithTag(to).fetchSemanticsNode().boundsInRoot.center
            test.onAllNodes(isRoot()).onFirst().performMouseInput {
                moveTo(a)
                press(MouseButton.Primary)
                val steps = 8
                for (i in 1..steps) moveTo(Offset(a.x + (b.x - a.x) * i / steps, a.y + (b.y - a.y) * i / steps))
                release(MouseButton.Primary)
            }
            frames(450)
        }

        fun key(code: Int, shortcut: Boolean = false) {
            val mods = when {
                !shortcut -> 0
                com.gpo.yoin.desktop.DesktopOs.isMac -> java.awt.event.InputEvent.META_DOWN_MASK
                else -> java.awt.event.InputEvent.CTRL_DOWN_MASK
            }
            val e = java.awt.event.KeyEvent(java.awt.Canvas(), java.awt.event.KeyEvent.KEY_PRESSED, 0L, mods, code, java.awt.event.KeyEvent.CHAR_UNDEFINED)
            check(handleShortcut(app!!, e)) { "key $code not taken" }
            frames(300)
        }

        var app: com.gpo.yoin.desktop.app.YoinApp? = null

        fun text(tag: String): String {
            val config = onNodeWithTag(tag).fetchSemanticsNode().config
            val edit = config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.EditableText)?.text
            return edit ?: config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text).orEmpty().joinToString { it.text }
        }

        fun shot(name: String) {
            ImageIO.write(test.onAllNodes(isRoot()).onFirst().captureToImage().toAwtImage(), "png", File(shots, "$name.png"))
        }
    }

    /**
     * Runs [content] in the theme with the popup layer over it, then [steps]; one window per call. Compose's coroutines
     * run on the test's thread, as they do on the app's UI thread: unconfined, a provider's answer wrote its state from
     * Dispatchers.IO in the middle of a frame, and Find lyrics stayed on "No lyrics found.".
     */
    private fun run(app: com.gpo.yoin.desktop.app.YoinApp, dark: Boolean, padded: Boolean = true, content: @Composable () -> Unit, steps: (Ui) -> Unit) =
        runDesktopComposeUiTest((W * SCALE).toInt(), (H * SCALE).toInt(), effectContext = StandardTestDispatcher()) {
            mainClock.autoAdvance = false
            setContent { Harness(app, dark, padded, content) }
            val ui = Ui(this, shots).also { it.app = app }
            ui.frames(800)
            steps(ui)
        }

    @Composable
    private fun Harness(app: com.gpo.yoin.desktop.app.YoinApp, dark: Boolean, padded: Boolean, content: @Composable () -> Unit) {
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
                        Box(Modifier.fillMaxSize()) { content() }
                    }
                    PopupLayer(app)
                }
            }
        }
    }

    private companion object {
        const val SCALE = 2f
        const val W = 1100
        const val H = 760
        const val SEED = 0xFF6750A4.toInt()
    }
}
