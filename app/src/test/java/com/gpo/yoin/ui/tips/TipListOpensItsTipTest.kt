package com.gpo.yoin.ui.tips

import android.content.Context
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.R
import com.gpo.yoin.ui.home.HomeBubbleTip
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Every row of Settings › Tips opens its own tip, and stays there: the row's intent names the tip, the
 * page resolves that name to the same tip, and the pager — its demo playing, its neighbours composed
 * beside it — still shows that tip's position a few seconds on (a demo next door once pulled the pager
 * onto itself: Album About opened on Filter by release type).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-w800dp-h1280dp")
class TipListOpensItsTipTest {

    @get:Rule
    val rule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun should_nameItsOwnTip_when_aRowsIntentIsResolved() {
        val tips = HomeBubbleTip.available()
        tips.forEach { tip ->
            val name = TipActivity.intent(context, tip).getStringExtra("tip")
            assertEquals(tip, tips.firstOrNull { it.name == name })
        }
    }

    @Test
    fun should_stayOnItsOwnPage_when_everyTipIsOpenedAndLeftToPlay() {
        val tips = HomeBubbleTip.available()
        rule.mainClock.autoAdvance = false
        var start by mutableStateOf<HomeBubbleTip?>(null)
        rule.setContent {
            YoinTheme {
                CompositionLocalProvider(LocalTipReadStore provides InMemoryTipReadStore()) {
                    start?.let { tip ->
                        key(tip) { TipScreen(startTip = tip, onBackClick = {}, modifier = Modifier.fillMaxSize()) }
                    }
                }
            }
        }
        val wrong = mutableListOf<String>()
        tips.forEachIndexed { index, tip ->
            start = null
            Snapshot.sendApplyNotifications()
            rule.mainClock.advanceTimeBy(100)
            start = tip
            Snapshot.sendApplyNotifications()
            // Past the page's settle and well into its demo (and its neighbours' first frames).
            rule.mainClock.advanceTimeBy(6_000)
            val position = context.getString(R.string.tip_position, index + 1, tips.size)
            val shown = runCatching { rule.onNodeWithText(position).assertExists() }.isSuccess
            if (!shown) wrong += tip.name
        }
        assertEquals("tips that did not stay on their own page", emptyList<String>(), wrong)
    }

    @Test
    fun should_openOnItsTitleAndPlayItsSteps_when_aSteppedTipIsOpened() {
        val tips = HomeBubbleTip.available()
        rule.mainClock.autoAdvance = false
        var start by mutableStateOf<HomeBubbleTip?>(null)
        rule.setContent {
            YoinTheme {
                CompositionLocalProvider(LocalTipReadStore provides InMemoryTipReadStore()) {
                    start?.let { tip ->
                        key(tip) { TipScreen(startTip = tip, onBackClick = {}, modifier = Modifier.fillMaxSize()) }
                    }
                }
            }
        }
        // The 2026-12-03 tips: opened from their rows, on their own page and title, then left to play every step.
        listOf(HomeBubbleTip.LibraryCollection to 20_000L, HomeBubbleTip.MagicSharing to 29_000L).forEach { (tip, loop) ->
            start = null
            Snapshot.sendApplyNotifications()
            rule.mainClock.advanceTimeBy(100)
            start = tip
            Snapshot.sendApplyNotifications()
            rule.mainClock.advanceTimeBy(1_000)
            val position = context.getString(R.string.tip_position, tips.indexOf(tip) + 1, tips.size)
            rule.onNodeWithText(position).assertExists()
            rule.onNodeWithText(context.getString(tip.title)).assertExists()
            rule.mainClock.advanceTimeBy(loop)
            rule.onNodeWithText(position).assertExists()
            rule.onNodeWithText(context.getString(tip.title)).assertExists()
        }
    }
}
