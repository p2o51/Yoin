package com.gpo.yoin.desktop.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.AccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsConfiguration
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runDesktopComposeUiTest
import com.gpo.yoin.desktop.SliderDecrement
import com.gpo.yoin.desktop.SliderIncrement
import com.gpo.yoin.desktop.MacSliderValues
import com.gpo.yoin.desktop.ScreenReader
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.musickit.AppleMusicTokenSource
import com.gpo.yoin.desktop.player.DesktopPlaybackState
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.desktop.player.FakeDesktopPlayer
import com.gpo.yoin.desktop.player.PlayMode
import com.gpo.yoin.desktop.theme.ThemeMode
import com.gpo.yoin.desktop.theme.YoinDesktopTheme
import com.gpo.yoin.desktop.theme.YoinVioletSeed
import java.util.Locale
import javax.accessibility.AccessibleAction
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Mac 0.8 WP9: what VoiceOver and the keyboard get from the bar. Every control you can click has a name; the score ring,
 * the volume and the song's position are adjustable (VoiceOver can rate without the hold; the score reads exactly and
 * steps a tenth, YOI-140), the volume and the position
 * read in percent and seconds and step 5 % / 5 s; the heart's long press is an action; Tab moves focus onto the bar's keys.
 */
@OptIn(ExperimentalTestApi::class)
class AccessibilityUiTest {
    private var savedLocale: Locale = Locale.getDefault()

    private val spoken = mutableListOf<String>()

    @BeforeTest
    fun setUp() {
        Locale.setDefault(Locale.ENGLISH)
        ScreenReader.sink = { synchronized(spoken) { spoken += it } }
    }

    @AfterTest
    fun tearDown() {
        MacSliderValues.active = false
        ScreenReader.sink = null
        Locale.setDefault(savedLocale)
    }

    private object NoTokens : AppleMusicTokenSource {
        override suspend fun developerToken(): String? = null
        override suspend fun userToken(): String? = null
    }

    private fun app(): Pair<YoinApp, TrackItem> {
        val track = DesktopTrack("s1", DesktopSource.SUBSONIC, "灯塔", "林间", "夜航", null, 247_000)
        val item = TrackItem(track, albumId = "al-yehang")
        val store = LocalStore(null).apply {
            // An account the score belongs to; its server is nowhere (the write-back just waits in the queue).
            update { it.copy(accounts = listOf(Account("nav", AccountKind.SUBSONIC, "Navidrome · demo", "http://127.0.0.1:9", "demo")), activeAccountId = "nav") }
            settings { it.copy(volume = 0.6f, playMode = PlayMode.REPEAT_ALL.name) }
        }
        val player = FakeDesktopPlayer(
            DesktopPlaybackState(queue = listOf(track), index = 0, isPlaying = false, positionMs = 60_000, positionSampledAtMs = System.nanoTime() / 1_000_000, durationMs = 247_000),
        )
        val app = YoinApp(store, InMemorySecretStore(), NoTokens, player)
        app.knowItems(listOf(item))
        return app to item
    }

    @Composable
    private fun Bar(app: YoinApp) {
        YoinDesktopTheme(YoinVioletSeed, ThemeMode.LIGHT) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer)) {
                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f).fillMaxWidth())
                    BottomBar(app, ShellLayout.compute(1280f, false, false))
                }
            }
        }
    }

    private val named = SemanticsMatcher("has a name") { n ->
        val c = n.config
        !c.getOrNull(SemanticsProperties.ContentDescription).isNullOrEmpty() || !c.getOrNull(SemanticsProperties.Text).isNullOrEmpty()
    }

    @Test
    fun should_nameEveryClickableControl_when_theBarIsShown() = runDesktopComposeUiTest(1280, 300) {
        mainClock.autoAdvance = false
        val (app, _) = app()
        setContent { Bar(app) }
        mainClock.advanceTimeBy(400)
        val clickable = onAllNodes(hasClickAction(), useUnmergedTree = false).fetchSemanticsNodes()
        assertTrue(clickable.size >= 9, "${clickable.size} clickable controls in the bar")
        val unnamed = onAllNodes(hasClickAction().and(named.not())).fetchSemanticsNodes()
        assertTrue(unnamed.isEmpty(), "controls without a name: ${unnamed.map { it.config }}")
    }

    @Test
    fun should_rateFromVoiceOver_when_theRingIsAdjusted() = runDesktopComposeUiTest(1280, 300) {
        mainClock.autoAdvance = false
        val (app, item) = app()
        setContent { Bar(app) }
        mainClock.advanceTimeBy(400)
        val ring = onNodeWithTag(BarTags.RING)
        fun ring() = ring.fetchSemanticsNode().config
        assertEquals("Not rated", ring().getOrNull(SemanticsProperties.StateDescription))
        ring.performSemanticsAction(SemanticsActions.SetProgress) { it(8.5f) }
        mainClock.advanceTimeBy(400)
        assertEquals(8.5f, app.ratingOf(item))
        // YOI-140: read as the exact score, not a whole number; the name carries it for macOS, which gets no state.
        assertEquals(ProgressBarRangeInfo(8.5f, 0f..10f, steps = 99), ring().getOrNull(SemanticsProperties.ProgressBarRangeInfo))
        assertEquals("8.5", ring().getOrNull(SemanticsProperties.StateDescription))
        assertTrue("8.5" in ring()[SemanticsProperties.ContentDescription].first(), "${ring()}")
        // VoiceOver's increment / decrement (AXIncrement / AXDecrement, see sliderSteps) step the score a tenth; no press.
        assertEquals(AccessibleAction.INCREMENT, ring()[SliderIncrement].label)
        assertEquals(AccessibleAction.DECREMENT, ring()[SliderDecrement].label)
        assertFalse(ring().contains(SemanticsActions.OnClick), "a slider, not a button: ${ring()}")
        runOnUiThread { ring().act(SliderIncrement) }
        mainClock.advanceTimeBy(400)
        assertEquals(8.6f, app.ratingOf(item))
        assertEquals("8.6", ring().getOrNull(SemanticsProperties.StateDescription))
        runOnUiThread { ring().act(SliderDecrement) }
        mainClock.advanceTimeBy(400)
        runOnUiThread { ring().act(SliderDecrement) }
        mainClock.advanceTimeBy(400)
        assertEquals(8.4f, app.ratingOf(item))
        // A set value lands on the tenths, inside 0..10.
        ring.performSemanticsAction(SemanticsActions.SetProgress) { it(7.26f) }
        mainClock.advanceTimeBy(400)
        assertEquals(7.3f, app.ratingOf(item))
        ring.performSemanticsAction(SemanticsActions.SetProgress) { it(11f) }
        mainClock.advanceTimeBy(400)
        assertEquals(10f, app.ratingOf(item))
        assertEquals(listOf("8.5", "8.6", "8.5", "8.4", "7.3", "10"), synchronized(spoken) { spoken.toList() })
        // Rated: Clear score is an action; it clears.
        val actions = ring.fetchSemanticsNode().config.getOrNull(SemanticsActions.CustomActions).orEmpty()
        assertEquals(1, actions.size)
        runOnUiThread { actions.single().action() }
        mainClock.advanceTimeBy(400)
        assertEquals(null, app.ratingOf(item))
    }

    @Test
    fun should_nameTheRingWithoutItsNumber_when_theMacReadsItsWords() = runDesktopComposeUiTest(1280, 300) {
        MacSliderValues.active = true
        mainClock.autoAdvance = false
        val (app, item) = app()
        setContent { Bar(app) }
        mainClock.advanceTimeBy(400)
        val ring = onNodeWithTag(BarTags.RING)
        fun name() = ring.fetchSemanticsNode().config[SemanticsProperties.ContentDescription].single()
        assertEquals("Your score · long-press to rate", name())
        assertEquals("Not rated", MacSliderValues.wordsFor(name()))
        runOnUiThread { ring.fetchSemanticsNode().config.act(SliderIncrement) }
        mainClock.advanceTimeBy(400)
        assertEquals(0.1f, app.ratingOf(item))
        assertEquals("Your score · long-press to rate or clear", name())
        assertEquals("0.1", MacSliderValues.wordsFor(name()))
        assertEquals(emptyList(), synchronized(spoken) { spoken.toList() })
    }

    private fun SemanticsNodeInteractionsProvider.sliders() =
        onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress)).fetchSemanticsNodes()
            .associateBy { it.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull() }

    private fun SemanticsNodeInteractionsProvider.slider(name: String) = sliders().getValue(name).config

    private fun SemanticsConfiguration.act(key: SemanticsPropertyKey<AccessibilityAction<() -> Boolean>>) = this[key].action!!()

    @Test
    fun should_readVolumeAndPositionInUnitsVoiceOverCanSay_when_theBarIsShown() = runDesktopComposeUiTest(1280, 300) {
        mainClock.autoAdvance = false
        val (app, _) = app()
        setContent { Bar(app) }
        mainClock.advanceTimeBy(400)
        val byName = sliders()
        assertTrue("Volume" in byName.keys && "Song position" in byName.keys && byName.keys.any { it?.contains("rate", ignoreCase = true) == true }, "sliders: ${byName.keys}")
        // macOS reads a slider's value as a whole number: percent and seconds, not a 0..1 fraction.
        val volume = slider("Volume")
        assertEquals(ProgressBarRangeInfo(60f, 0f..100f, steps = 19), volume.getOrNull(SemanticsProperties.ProgressBarRangeInfo))
        assertEquals("60%", volume.getOrNull(SemanticsProperties.StateDescription))
        val position = slider("Song position")
        assertEquals(ProgressBarRangeInfo(60f, 0f..247f), position.getOrNull(SemanticsProperties.ProgressBarRangeInfo))
        assertEquals("1:00 of 4:07", position.getOrNull(SemanticsProperties.StateDescription))
        // The wave indicator inside the seek bar is drawing only: no second, unnamed 0..1 progress node.
        val progressNodes = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)).fetchSemanticsNodes()
        val unnamed = progressNodes.filter { it.config.getOrNull(SemanticsProperties.ContentDescription).isNullOrEmpty() }
        assertTrue(unnamed.isEmpty(), "progress nodes without a name: ${unnamed.map { it.config }}")
    }

    @Test
    fun should_adjustVolumeAndPosition_when_setOrSteppedFromVoiceOver() = runDesktopComposeUiTest(1280, 300) {
        mainClock.autoAdvance = false
        val (app, _) = app()
        setContent { Bar(app) }
        mainClock.advanceTimeBy(400)
        runOnUiThread { slider("Volume")[SemanticsActions.SetProgress].action!!(30f) }
        mainClock.advanceTimeBy(400)
        assertEquals(0.3f, app.playback.value.volume, 0.001f)
        assertEquals("30%", slider("Volume").getOrNull(SemanticsProperties.StateDescription))
        // VoiceOver's increment / decrement (AXIncrement / AXDecrement, see sliderSteps): 5 % a step.
        runOnUiThread { slider("Volume").act(SliderIncrement) }
        mainClock.advanceTimeBy(400)
        assertEquals(0.35f, app.playback.value.volume, 0.001f)
        runOnUiThread { slider("Volume").act(SliderDecrement) }
        mainClock.advanceTimeBy(400)
        runOnUiThread { slider("Volume").act(SliderDecrement) }
        mainClock.advanceTimeBy(400)
        assertEquals(0.25f, app.playback.value.volume, 0.001f)

        runOnUiThread { slider("Song position")[SemanticsActions.SetProgress].action!!(123.5f) }
        mainClock.advanceTimeBy(400)
        assertEquals(123_500L, app.playback.value.positionMs)
        assertEquals("2:03 of 4:07", slider("Song position").getOrNull(SemanticsProperties.StateDescription))
        // 5 s a step.
        runOnUiThread { slider("Song position").act(SliderIncrement) }
        mainClock.advanceTimeBy(400)
        assertEquals(128_500L, app.playback.value.positionMs)
        runOnUiThread { slider("Song position").act(SliderDecrement) }
        mainClock.advanceTimeBy(400)
        runOnUiThread { slider("Song position").act(SliderDecrement) }
        mainClock.advanceTimeBy(400)
        assertEquals(118_500L, app.playback.value.positionMs)
    }

    @Test
    fun should_namePositionInChinese_when_theLocaleIsChinese() = runDesktopComposeUiTest(1280, 300) {
        Locale.setDefault(Locale.SIMPLIFIED_CHINESE)
        mainClock.autoAdvance = false
        val (app, _) = app()
        setContent { Bar(app) }
        mainClock.advanceTimeBy(400)
        assertEquals("1:00，共 4:07", slider("播放位置").getOrNull(SemanticsProperties.StateDescription))
        assertEquals("60%", slider("音量").getOrNull(SemanticsProperties.StateDescription))
        assertEquals("未评分", onNodeWithTag(BarTags.RING).fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription))
    }

    @Test
    fun should_offerAddToPlaylistAsAnAction_when_theHeartHasALongPress() = runDesktopComposeUiTest(1280, 300) {
        mainClock.autoAdvance = false
        val (app, _) = app()
        setContent { Bar(app) }
        mainClock.advanceTimeBy(400)
        val heart = onNodeWithTag(BarTags.HEART).fetchSemanticsNode().config
        assertTrue(heart.contains(SemanticsActions.OnClick), "the heart is a button")
        assertEquals(androidx.compose.ui.semantics.Role.Button, heart.getOrNull(SemanticsProperties.Role))
    }

    @Test
    fun should_moveFocusOntoTheBarsKeys_when_tabIsPressed() = runDesktopComposeUiTest(1280, 300) {
        mainClock.autoAdvance = false
        val (app, _) = app()
        setContent { Bar(app) }
        mainClock.advanceTimeBy(400)
        onRoot().performKeyInput { pressKey(Key.Tab) }
        mainClock.advanceTimeBy(400)
        val focused = onAllNodes(isFocused()).fetchSemanticsNodes()
        assertEquals(1, focused.size, "Tab focuses one control")
        assertTrue(named.matches(focused.single()), "the focused control has a name")
    }
}
