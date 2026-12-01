package com.gpo.yoin.ui.home

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.theme.YoinTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Home's greeting is said once (owner 2026-11-30): it slides off to the right as the Memories bubble's
 * mark first comes out, stays away when the bubble has gone — and through the app going to the background
 * and back — and is back only for a new day part (or a new process; owner 2026-12-01).
 */
@RunWith(RobolectricTestRunner::class)
class HomeGreetingSlideTest {

    @get:Rule
    val rule = createComposeRule()

    private val controller = MemoryBubbleController()
    private lateinit var slide: HomeGreetingSlide
    private var dayPart by mutableStateOf(HomeDayPart.Afternoon)
    private val density = Density(2f)

    @Before
    fun reset() {
        HomeGreetingAwayLatch.awayFor = null
    }

    @After
    fun tearDown() = reset()

    private val owner = TestOwner()

    private fun setHeader(profile: MotionProfile = MotionProfile.Full) {
        owner.registry.currentState = Lifecycle.State.RESUMED
        rule.mainClock.autoAdvance = false
        rule.setContent {
            CompositionLocalProvider(LocalMotionProfile provides profile, LocalLifecycleOwner provides owner) {
                // The shell above the section switch watches the app's lifecycle too.
                rememberMemoryBubbleShell()
                YoinTheme {
                    val greeting = HomeGreeting(HomeIntro(atRest = true), "Good afternoon", dayPart)
                    slide = rememberHomeGreetingSlide(controller, greeting)!!
                }
            }
        }
        rule.mainClock.advanceTimeBy(100L)
    }

    private fun advance(ms: Long) {
        rule.mainClock.advanceTimeBy(ms)
        rule.waitForIdle()
    }

    private fun markComesOut() {
        rule.runOnIdle { runBlocking { controller.markIn.snapTo(0.05f) } }
        advance(16L)
    }

    @Test
    fun should_stayInPlace_until_theMarkComesOut() {
        setHeader()
        advance(5_000L)

        assertEquals(0f, rule.runOnIdle { slide.progress.value })
        assertTrue(rule.runOnIdle { controller.greetingUp })
    }

    @Test
    fun should_slideOffToTheRight_when_theMarkComesOut() {
        setHeader()
        markComesOut()
        advance(48L)

        val midway = rule.runOnIdle { slide.progress.value }
        assertTrue("sliding, not cut: $midway", midway > 0f && midway < 1f)
        assertTrue(rule.runOnIdle { slide.offsetPx(density, GreetingWidthPx) } > 0f)
        advance(1_000L)
        assertEquals(1f, rule.runOnIdle { slide.progress.value })
        assertEquals(1f, rule.runOnIdle { slide.gone() })
        assertFalse(rule.runOnIdle { controller.greetingUp })
    }

    @Test
    fun should_stayAway_when_theBubbleHasGone() {
        setHeader()
        markComesOut()
        advance(1_000L)
        // The bubble flies off and everything resets.
        rule.runOnIdle { runBlocking { controller.markIn.snapTo(0f) } }
        advance(10_000L)

        assertEquals(1f, rule.runOnIdle { slide.progress.value })
        assertEquals(HomeDayPart.Afternoon, HomeGreetingAwayLatch.awayFor)
    }

    @Test
    fun should_stayAway_when_theAppComesBackFromTheBackground() {
        setHeader()
        markComesOut()
        advance(1_000L)
        rule.runOnIdle { runBlocking { controller.markIn.snapTo(0f) } }
        // Out of the app and back, however long: same day part, same process.
        rule.runOnIdle { owner.registry.currentState = Lifecycle.State.CREATED }
        advance(16L)
        rule.runOnIdle { owner.registry.currentState = Lifecycle.State.RESUMED }
        advance(16L)
        advance(5_000L)

        assertEquals(HomeDayPart.Afternoon, HomeGreetingAwayLatch.awayFor)
        assertEquals(1f, rule.runOnIdle { slide.progress.value })
        assertFalse(rule.runOnIdle { controller.greetingUp })
    }

    @Test
    fun should_startAway_when_homeComesBackInTheSameVisit() {
        HomeGreetingAwayLatch.awayFor = HomeDayPart.Afternoon
        setHeader()

        assertEquals(1f, rule.runOnIdle { slide.progress.value })
        assertFalse(rule.runOnIdle { controller.greetingUp })
    }

    @Test
    fun should_comeBack_when_theDayPartMovesOn() {
        setHeader()
        markComesOut()
        advance(1_000L)
        rule.runOnIdle { runBlocking { controller.markIn.snapTo(0f) } }
        rule.runOnIdle { dayPart = HomeDayPart.Evening }
        // A frame to recompose with the new day part, then the slide back in.
        advance(16L)
        advance(1_000L)

        assertEquals(0f, rule.runOnIdle { slide.progress.value })
        assertTrue(rule.runOnIdle { controller.greetingUp })
    }

    @Test
    fun should_keepAheadOfTheTitle_when_theMarkPushesItFasterThanTheSlide() {
        setHeader()
        // The mark fully out before the greeting has moved: the title has stepped 56dp right.
        rule.runOnIdle { runBlocking { controller.markIn.snapTo(1f) } }

        val titleStep = controller.titleStepPx(density)
        val breathing = with(density) { HomeHeaderTitleBreathing.toPx() }
        assertTrue(rule.runOnIdle { slide.offsetPx(density, GreetingWidthPx) } >= titleStep - breathing)
    }

    @Test
    fun should_fadeWithoutSliding_when_motionIsReduced() {
        setHeader(MotionProfile.AdaptiveReduced)
        markComesOut()
        advance(32L)

        assertEquals(0f, rule.runOnIdle { slide.offsetPx(density, GreetingWidthPx) })
        advance(1_000L)
        assertEquals(1f, rule.runOnIdle { slide.gone() })
    }

    private class TestOwner : LifecycleOwner {
        val registry: LifecycleRegistry = LifecycleRegistry.createUnsafe(this)

        override val lifecycle: Lifecycle get() = registry
    }

    private companion object {
        const val GreetingWidthPx = 300f
    }
}
