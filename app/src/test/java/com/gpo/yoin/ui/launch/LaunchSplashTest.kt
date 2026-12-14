package com.gpo.yoin.ui.launch

import androidx.compose.ui.geometry.Rect
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LaunchSplashTest {

    private val target = LaunchSplash.MarkTarget(Rect(42f, 192f, 210f, 360f), listOf(1, 2, 3), -1)

    @After
    fun tearDown() {
        LaunchSplash.skip()
        LaunchSplash.idle()
    }

    @Test
    fun a_fresh_launch_waits_and_a_landing_hands_over() {
        LaunchSplash.begin()
        assertTrue(LaunchSplash.coversHome)
        assertFalse(LaunchSplash.homeShown)
        assertFalse(LaunchSplash.homeReady)

        LaunchSplash.onHomeShown()
        LaunchSplash.reportMark(target)
        LaunchSplash.onHomeReady()
        assertEquals(target, LaunchSplash.markTarget)

        LaunchSplash.land()
        assertEquals(LaunchSplash.Phase.Landed, LaunchSplash.phase)
        assertFalse(LaunchSplash.coversHome)
        assertNull(LaunchSplash.markTarget)
    }

    @Test
    fun a_skip_after_the_landing_changes_nothing_and_a_late_mark_is_ignored() {
        LaunchSplash.begin()
        LaunchSplash.land()
        LaunchSplash.skip()
        assertEquals(LaunchSplash.Phase.Landed, LaunchSplash.phase)

        LaunchSplash.reportMark(target)
        assertNull(LaunchSplash.markTarget)
    }

    @Test
    fun a_skip_lets_home_bloom_on_its_own() {
        LaunchSplash.begin()
        LaunchSplash.reportMark(target)
        LaunchSplash.skip()
        assertEquals(LaunchSplash.Phase.Skipped, LaunchSplash.phase)
        assertNull(LaunchSplash.markTarget)
        LaunchSplash.land()
        assertEquals(LaunchSplash.Phase.Skipped, LaunchSplash.phase)
    }

    @Test
    fun a_recreated_activity_waits_for_nothing() {
        LaunchSplash.begin()
        LaunchSplash.idle()
        assertEquals(LaunchSplash.Phase.Idle, LaunchSplash.phase)
        assertFalse(LaunchSplash.coversHome)
    }

    @Test
    fun a_new_launch_starts_over() {
        LaunchSplash.begin()
        LaunchSplash.onHomeShown()
        LaunchSplash.onHomeReady()
        LaunchSplash.land()

        LaunchSplash.begin()
        assertTrue(LaunchSplash.coversHome)
        assertFalse(LaunchSplash.homeShown)
        assertFalse(LaunchSplash.homeReady)
    }
}
