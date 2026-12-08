package com.gpo.yoin.ui.navigation

import android.content.Context
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * YOI-65: album / artist / playlist pages open as their own Activities by default (Pattern B in
 * `.claude/skills/predictive-back`), so their back is the AOSP preview (scale toward 0.9 under the
 * finger, the rest after release) and the bar morph stays pixel-locked. The in-window Navigation 3
 * stack is only #468's opt-in beta. 0.6.5 (43) wrote #510's `detail_transition_style`; that key must
 * not turn the in-window stack back on after the revert.
 */
@RunWith(RobolectricTestRunner::class)
class DetailPagesDefaultTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val prefs get() = context.getSharedPreferences("yoin_ui_preferences", Context.MODE_PRIVATE)

    @Before
    fun setUp() {
        prefs.edit { clear() }
        DetailNav3Transitions.resetLoadedForTest()
    }

    @After
    fun tearDown() {
        prefs.edit { clear() }
        DetailNav3Transitions.resetForTest(enabled = false)
    }

    @Test
    fun nothingStored_detailPagesAreActivities() {
        DetailNav3Transitions.ensureLoaded(context)
        assertFalse(DetailNav3Transitions.enabled)
    }

    @Test
    fun zoomOrSlideStoredBy043_stillActivities() {
        for (style in listOf("zoom", "slide")) {
            prefs.edit { clear().putString("detail_transition_style", style) }
            DetailNav3Transitions.resetLoadedForTest()
            DetailNav3Transitions.ensureLoaded(context)
            assertFalse("detail_transition_style=$style", DetailNav3Transitions.enabled)
        }
    }

    @Test
    fun betaSwitchOn_inWindowStack() {
        prefs.edit { putBoolean(DetailNav3Transitions.KEY_ENABLED, true) }
        DetailNav3Transitions.ensureLoaded(context)
        assertTrue(DetailNav3Transitions.enabled)
    }
}
