package com.gpo.yoin.desktop.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.LyricsProviders
import com.gpo.yoin.desktop.data.NoAppleMusicTokens
import com.gpo.yoin.desktop.data.trackKey
import com.gpo.yoin.desktop.player.DesktopPlaybackState
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.desktop.player.FakeDesktopPlayer
import com.gpo.yoin.desktop.ported.component.LyricsTags
import com.gpo.yoin.desktop.theme.ThemeMode
import com.gpo.yoin.desktop.theme.YoinDesktopTheme
import com.gpo.yoin.shared.data.lyrics.LyricsResult
import com.gpo.yoin.shared.data.lyrics.LyricsTranslationResult
import com.gpo.yoin.shared.data.model.LyricLine
import com.gpo.yoin.shared.data.model.Lyrics
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.withTimeout

/**
 * The next song in the lyrics and in Focus, in the real composables: its lyrics start at their first line, and Focus's
 * cover stays where it is while they are looked up. Against fake lyrics; nothing plays, nothing reaches the network.
 */
@OptIn(ExperimentalTestApi::class)
class LyricsSongChangeUiTest {
    private var savedLocale: Locale = Locale.getDefault()

    @BeforeTest
    fun setUp() = Locale.setDefault(Locale.ENGLISH)

    @AfterTest
    fun tearDown() = Locale.setDefault(savedLocale)

    private val first = DesktopTrack("s1", DesktopSource.SUBSONIC, "First Song", "Kiri Ono", "Harbor Lights", null, 200_000, streamUrl = "https://example.invalid/1")
    private val second = DesktopTrack("s2", DesktopSource.SUBSONIC, "Second Song", "Kiri Ono", "Harbor Lights", null, 200_000, streamUrl = "https://example.invalid/2")

    /** 40 lines, the first at 0:30 (a long intro), one every 3 s; [synced] false: the words alone. */
    private fun lyrics(name: String, synced: Boolean = true) =
        Lyrics(synced, List(40) { LyricLine(if (synced) 30_000L + it * 3_000L else 0L, "$name line $it") })

    private class Providers(private val answers: Map<String, CompletableDeferred<Lyrics?>>) : LyricsProviders {
        override suspend fun autoFetch(title: String, artist: String, durationMs: Long?) =
            answers.getValue(title).await()?.let { LyricsResult("x", it, "qq", title) }
        override fun servesNative(providerName: String, targetLanguage: String) = false
        override fun switchCandidates(currentProviderName: String, targetLanguage: String) = emptyList<String>()
        override suspend fun translation(providerName: String, providerSongId: String?, title: String, artist: String): LyricsTranslationResult? = null
    }

    /** The first song playing at 2:00 (its line 30), the second next, its lyrics when [answer] says. */
    private fun app(answer: CompletableDeferred<Lyrics?>): YoinApp {
        val store = LocalStore(null)
        store.settings { it.copy(panelTab = "lyrics", albumTipShown = true) }
        val player = FakeDesktopPlayer(
            DesktopPlaybackState(
                queue = listOf(first, second), index = 0, isPlaying = false, positionMs = 120_000,
                positionSampledAtMs = System.nanoTime() / 1_000_000, durationMs = 200_000,
            ),
        )
        val answers = mapOf(first.title to CompletableDeferred<Lyrics?>(lyrics("First")), second.title to answer)
        return YoinApp(store, InMemorySecretStore(), NoAppleMusicTokens, player, lyricsProviders = Providers(answers))
    }

    @Test
    fun theNextSongsLyricsStartAtTheFirstLineInThePanel() = nextSongStartsAtTheTop(synced = true) { RightPanel(it, 360f) }

    @Test
    fun theNextSongsLyricsStartAtTheFirstLineInFocus() =
        nextSongStartsAtTheTop(synced = true) { FocusMode(it, ShellLayout.compute(W.toFloat(), false, false)) }

    @Test
    fun lyricsWithoutTimesStartAtTheFirstLineAndStayWhereTheyWereScrolled() =
        nextSongStartsAtTheTop(synced = false, then = { staysWhereItWasScrolled(it) }) { RightPanel(it, 360f) }

    private fun DesktopComposeUiTest.staysWhereItWasScrolled(app: YoinApp) {
        onNode(hasScrollToIndexAction() and hasAnyDescendant(hasTestTag(LyricsTags.line(0))), useUnmergedTree = true).performScrollToIndex(20)
        until("scrolled") { !exists(LyricsTags.line(0)) }
        // The same song's words change (edited, another source): the list stays where the reader is.
        runBlocking { app.lyricTools.applyText(app.itemFor(second), List(40) { "Edited line $it" }.joinToString("\n")) }
        until("the edited words") { showsText("Edited line 21") }
        frames(600)
        assertFalse(exists(LyricsTags.line(0)), "the same song's new words don't jump to the top")
    }

    private fun nextSongStartsAtTheTop(
        synced: Boolean,
        then: DesktopComposeUiTest.(YoinApp) -> Unit = {},
        content: @Composable (YoinApp) -> Unit,
    ) {
        val app = app(CompletableDeferred(lyrics("Second", synced)))
        run(app, content) {
            until("the first song at its line") { exists(LyricsTags.line(30)) && showsText("First line 30") }
            frames(600)
            // Its lyrics are fetched ahead, so the change of song and of lyrics reach the page in one frame.
            runBlocking { withTimeout(20_000) { while (app.lyricTools.cached(trackKey(second)) == null) delay(20) } }
            app.player.next()
            runBlocking { withTimeout(10_000) { app.lyrics.first { it?.first == trackKey(second) && it.second != null } } }
            frames(1_500)
            assertTrue(showsText("Second line 0"), "the new song's lyrics start at the first line")
            then(app)
        }
    }

    @Test
    fun focusKeepsItsLayoutWhileTheNextSongsLyricsAreLookedUp() {
        val answer = CompletableDeferred<Lyrics?>()
        val app = app(answer)
        run(app, { FocusMode(it, ShellLayout.compute(W.toFloat(), false, false)) }) {
            until("the first song's lyrics") { showsText("First line 30") }
            frames(600)
            assertTrue(leftOf(first.title) < 100f, "the cover's title on the left: ${leftOf(first.title)}")
            app.player.next()
            runBlocking { withTimeout(10_000) { app.lyrics.first { it?.first == trackKey(second) } } }
            until("the second song") { showsText(second.title) }
            frames(600)
            assertTrue(leftOf(second.title) < 100f, "still on the left while its lyrics load: ${leftOf(second.title)}")
            // The answer is that it has none: now the cover goes to the middle.
            answer.complete(null)
            until("centred") { leftOf(second.title) > 200f }
        }
    }

    // ------------------------------------------------------------------ harness

    /** Compose's coroutines on the test's clock (as LyricToolsUiTest): a song change is seen only when a frame is asked for. */
    private fun run(app: YoinApp, content: @Composable (YoinApp) -> Unit, steps: DesktopComposeUiTest.() -> Unit) =
        runDesktopComposeUiTest(W, H, effectContext = StandardTestDispatcher()) {
            mainClock.autoAdvance = false
            setContent {
                CompositionLocalProvider(LocalDensity provides Density(1f)) {
                    YoinDesktopTheme(SEED, ThemeMode.LIGHT) { Box(Modifier.fillMaxSize()) { content(app) } }
                }
            }
            frames(400)
            steps()
        }

    private fun DesktopComposeUiTest.frames(ms: Long) = repeat((ms / 50).toInt()) { mainClock.advanceTimeBy(50) }

    /** Frames until [ok]; the app's own work runs in real time beside them. */
    private fun DesktopComposeUiTest.until(what: String, ok: () -> Boolean) {
        repeat(600) {
            if (ok()) return
            mainClock.advanceTimeBy(50)
            runBlocking { delay(10) }
        }
        assertTrue(ok(), what)
    }

    private fun DesktopComposeUiTest.exists(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun DesktopComposeUiTest.showsText(text: String) = onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    /** The left edge of [text], where it stands furthest left (Focus's bar names the song too, on the right). */
    private fun DesktopComposeUiTest.leftOf(text: String): Float =
        onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().minOf { it.boundsInRoot.left }

    private companion object {
        const val W = 1100
        const val H = 760
        const val SEED = 0xFF6750A4.toInt()
    }
}
