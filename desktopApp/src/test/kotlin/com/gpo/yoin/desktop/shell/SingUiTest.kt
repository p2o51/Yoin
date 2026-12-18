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
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.SliderDecrement
import com.gpo.yoin.desktop.SliderIncrement
import com.gpo.yoin.desktop.app.PanelTab
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.LyricsProviders
import com.gpo.yoin.desktop.data.NoAppleMusicTokens
import com.gpo.yoin.desktop.player.DesktopPlaybackState
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.desktop.player.FakeDesktopPlayer
import com.gpo.yoin.desktop.player.sing.DesktopSingController
import com.gpo.yoin.desktop.player.sing.DesktopSingEngine
import com.gpo.yoin.desktop.player.sing.FakeSingNative
import com.gpo.yoin.desktop.player.sing.FakeSong
import com.gpo.yoin.desktop.player.sing.SingMode
import com.gpo.yoin.desktop.player.sing.SingSongFiles
import com.gpo.yoin.desktop.ported.theme.YoinShapeTokens
import com.gpo.yoin.desktop.theme.ThemeMode
import com.gpo.yoin.desktop.theme.YoinDesktopTheme
import com.gpo.yoin.shared.data.lyrics.LyricsResult
import com.gpo.yoin.shared.data.lyrics.LyricsTranslationResult
import com.gpo.yoin.shared.sing.SingCache
import com.gpo.yoin.shared.sing.SingGainCurve
import com.gpo.yoin.shared.sing.SingVocalTrack
import java.io.File
import java.nio.file.Files
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/**
 * Sing for a song without lyrics, and Sing to accessibility, in the real composables (light and dark, PNGs to
 * -Pyoin.shots): the Lyrics tab's empty state keeps a Sing pill (mic → capsule → mic), Playback › Sing brings up the
 * Lyrics tab, the capsule is a slider whose value is a percent with increment / decrement and ↑ / ↓, and Exit Sing is a
 * button. A fake separator (nothing plays, nothing reaches the network).
 */
@OptIn(ExperimentalTestApi::class)
class SingUiTest {
    private val shots = File(System.getProperty("yoin.shots") ?: "build/ui-shots").apply { mkdirs() }
    private val root: File = Files.createTempDirectory("sing-ui").toFile()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var savedLocale: Locale = Locale.getDefault()

    @BeforeTest
    fun setUp() {
        savedLocale = Locale.getDefault()
        Locale.setDefault(Locale.ENGLISH)
    }

    @AfterTest
    fun tearDown() {
        Locale.setDefault(savedLocale)
        scope.cancel()
        root.deleteRecursively()
    }

    private val song = DesktopTrack(
        "s1", DesktopSource.SUBSONIC, "Paper Lanterns", "Kiri Ono", "Harbor Lights", null, 30_000,
        streamUrl = "http://nd/rest/stream?id=s1", suffix = "flac",
    )

    /** No lyrics anywhere. */
    private object NoLyricsAnywhere : LyricsProviders {
        override suspend fun autoFetch(title: String, artist: String, durationMs: Long?): LyricsResult? = null
        override fun servesNative(providerName: String, targetLanguage: String) = false
        override fun switchCandidates(currentProviderName: String, targetLanguage: String) = emptyList<String>()
        override suspend fun translation(providerName: String, providerSongId: String?, title: String, artist: String): LyricsTranslationResult? = null
    }

    private fun app(panelOpen: Boolean = true): YoinApp {
        val store = LocalStore(null)
        store.settings { it.copy(panelTab = if (panelOpen) "lyrics" else "about", panelOpen = panelOpen, albumTipShown = true) }
        val player = FakeDesktopPlayer(
            DesktopPlaybackState(queue = listOf(song), index = 0, isPlaying = false, positionMs = 2_000, positionSampledAtMs = System.nanoTime() / 1_000_000, durationMs = 30_000),
        )
        val native = FakeSingNative(mapOf("s1.flac" to FakeSong(seconds = 30.0)))
        val files = SingSongFiles { _, _ -> File(root, "s1.flac").also { if (!it.exists()) it.writeText("x") } }
        val engine = DesktopSingEngine(
            native, { native.openModel(root, root) }, "model1", SingCache(File(root, "vocal"), suffix = SingVocalTrack.SUFFIX),
            File(root, "work"), files, scope, log = {},
        )
        val sing = DesktopSingController(scope, engine, native, player.state, { song to song.streamUrl!! })
        return YoinApp(store, InMemorySecretStore(), NoAppleMusicTokens, player, lyricsProviders = NoLyricsAnywhere, sing = sing)
    }

    @Test
    fun aSongWithoutLyricsKeepsSingAndItsLevel() {
        for (dark in listOf(false, true)) {
            val app = app()
            val sing = assertNotNull(app.sing)
            val mode = if (dark) "dark" else "light"
            run(dark, content = { Panel(app) }) { test ->
                test.until("the empty state with the Sing pill") { test.exists(LyricsToolTags.EMPTY_FIND) && test.exists(SingTags.PILL) }
                assertTrue(test.exists(SingTags.KEY), "the mic key, Sing off")
                test.frames(600)
                test.shot("sing-no-lyrics-off-$mode")
                test.tap(SingTags.KEY)
                assertTrue(sing.enabled)
                test.until("the capsule") { test.exists(SingTags.CAPSULE) }
                test.until("the vocal ready") { sing.mode is SingMode.Ready }
                test.frames(600)
                test.shot("sing-no-lyrics-on-$mode")
                test.tap(SingTags.EXIT)
                assertFalse(sing.enabled, "the mic left of the capsule turns Sing off")
                test.until("the mic key back") { test.exists(SingTags.KEY) && !test.exists(SingTags.CAPSULE) }
            }
        }
    }

    @Test
    fun playbackSingBringsUpTheLyricsTab() {
        val app = app(panelOpen = false)
        val sing = assertNotNull(app.sing)
        run(dark = false, content = { Panel(app) }) { test ->
            test.until("availability") { sing.keyVisible }
            assertFalse(app.panelOpen)
            test.ui { app.toggleSing() }
            assertTrue(sing.enabled)
            assertTrue(app.panelOpen, "Sing on shows the panel")
            assertEquals(PanelTab.LYRICS, app.panelTab)
            test.until("the capsule in the panel") { test.exists(SingTags.CAPSULE) }
            test.ui { app.toggleSing() }
            assertFalse(sing.enabled)
            assertTrue(app.panelOpen, "Sing off leaves the panel as it is")
        }
    }

    @Test
    fun theCapsuleIsASliderInPercentAndExitIsAButton() {
        val app = app()
        val sing = assertNotNull(app.sing)
        run(dark = false, content = { Panel(app) }) { test ->
            test.until("the Sing pill") { test.exists(SingTags.KEY) }
            test.tap(SingTags.KEY)
            test.until("the capsule") { test.exists(SingTags.CAPSULE) }
            val capsule = test.onNodeWithTag(SingTags.CAPSULE)
            fun range() = capsule.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]
            fun state() = capsule.fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription)
            val start = singPercent(SingGainCurve.DEFAULT_POSITION)
            assertEquals(34, start)
            assertEquals(start.toFloat(), range().current)
            assertEquals(0f..100f, range().range)
            assertEquals("$start%", state())
            assertEquals(listOf("Vocal volume"), capsule.fetchSemanticsNode().config[SemanticsProperties.ContentDescription])

            // VoiceOver's increment / decrement (AXIncrement / AXDecrement, see sliderSteps).
            capsule.performSemanticsAction(SliderIncrement)
            test.frames(200)
            assertEquals(start + 5, range().current.toInt())
            assertEquals("${start + 5}%", state())
            capsule.performSemanticsAction(SliderDecrement)
            test.frames(200)
            capsule.performSemanticsAction(SliderDecrement)
            test.frames(200)
            // Back to 12 %, then on past the snap around it in one press.
            assertEquals(start - 10, range().current.toInt())
            // Set value: a percent.
            capsule.performSemanticsAction(SemanticsActions.SetProgress) { it(80f) }
            test.frames(200)
            assertEquals(0.8f, sing.level.position, 1e-4f)
            assertEquals(80f, range().current)

            // The keyboard: ↑ / ↓ once the capsule has focus.
            capsule.performSemanticsAction(SemanticsActions.RequestFocus)
            test.frames(200)
            capsule.performKeyInput { pressKey(Key.DirectionUp) }
            test.frames(100)
            assertEquals(85, singPercent(sing.level.position))
            capsule.performKeyInput { pressKey(Key.DirectionDown) }
            capsule.performKeyInput { pressKey(Key.DirectionDown) }
            test.frames(100)
            assertEquals(75, singPercent(sing.level.position))

            // Exit Sing: a button of its own, pressable from accessibility.
            val exit = test.onNodeWithTag(SingTags.EXIT).fetchSemanticsNode().config
            assertEquals(Role.Button, exit[SemanticsProperties.Role])
            assertEquals(listOf("Exit Sing"), exit[SemanticsProperties.ContentDescription])
            test.onNodeWithTag(SingTags.EXIT).performSemanticsAction(SemanticsActions.OnClick)
            test.frames(200)
            assertFalse(sing.enabled)
        }
    }

    // ------------------------------------------------------------------ harness

    @Composable
    private fun Panel(app: YoinApp) {
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f))
            if (app.panelOpen) RightPanel(app, 360f)
        }
    }

    private class Ui(val test: DesktopComposeUiTest) {
        lateinit var shots: File

        fun frames(ms: Long = 400) {
            var t = 0L
            while (t < ms) {
                test.mainClock.advanceTimeBy(50)
                Thread.sleep(6)
                t += 50
            }
        }

        fun until(what: String, ok: () -> Boolean) {
            repeat(600) {
                if (ok()) return
                frames(50)
                Thread.sleep(10)
            }
            assertTrue(ok(), what)
        }

        /** [block] on the UI thread, then a few frames. */
        fun ui(block: () -> Unit) {
            test.runOnUiThread(block)
            frames(200)
        }

        fun exists(tag: String) = test.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

        fun onNodeWithTag(tag: String) = test.onNodeWithTag(tag, useUnmergedTree = true)

        fun tap(tag: String) {
            onNodeWithTag(tag).performMouseInput { click(center) }
            frames(450)
        }

        fun shot(name: String) {
            ImageIO.write(test.onAllNodes(isRoot()).onFirst().captureToImage().toAwtImage(), "png", File(shots, "$name.png"))
        }
    }

    private fun run(dark: Boolean, content: @Composable () -> Unit, steps: (Ui) -> Unit) =
        runDesktopComposeUiTest((W * SCALE).toInt(), (H * SCALE).toInt()) {
            mainClock.autoAdvance = false
            setContent { Harness(dark, content) }
            val ui = Ui(this).also { it.shots = shots }
            ui.frames(800)
            steps(ui)
        }

    @Composable
    private fun Harness(dark: Boolean, content: @Composable () -> Unit) {
        CompositionLocalProvider(LocalDensity provides Density(SCALE)) {
            YoinDesktopTheme(SEED, if (dark) ThemeMode.DARK else ThemeMode.LIGHT) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer)) {
                    Column(Modifier.fillMaxSize()) {
                        Box(
                            Modifier.weight(1f).fillMaxWidth().padding(8.dp).clip(YoinShapeTokens.ExtraLarge)
                                .background(MaterialTheme.colorScheme.surfaceContainerLowest),
                        ) {
                            CompositionLocalProvider(LocalMainWidth provides (W - 16).toFloat()) { content() }
                        }
                    }
                }
            }
        }
    }

    private companion object {
        const val SCALE = 2f
        const val W = 900
        const val H = 560
        const val SEED = 0xFF6750A4.toInt()
    }
}
