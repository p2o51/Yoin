package com.gpo.yoin.ui.nowplaying

import androidx.compose.animation.core.spring
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.junit4.v2.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The player under a closing back gesture: on the finger, and home on a spring once it lets go. */
@RunWith(RobolectricTestRunner::class)
class ClosePreviewTest {

    @get:Rule
    val rule = createComposeRule()

    private lateinit var preview: ClosePreview

    @Test
    fun should_sitWhereTheFingerPutsIt_when_gestureMovesAndSpringHomeOnRelease() {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            val scope = rememberCoroutineScope()
            preview = remember { ClosePreview(scope) }
        }
        listOf(0.1f, 0.6f, 0.45f).forEach { finger ->
            preview.follow(finger)
            assertEquals(finger, preview.progress, 0f)
        }

        preview.release(spring())
        assertEquals(0.45f, preview.progress, 0f)
        rule.mainClock.advanceTimeBy(80)
        val onTheWay = preview.progress
        assertTrue("$onTheWay", onTheWay > 0f && onTheWay < 0.45f)

        // A new gesture takes over from the spring.
        preview.follow(0.3f)
        rule.mainClock.advanceTimeBy(200)
        assertEquals(0.3f, preview.progress, 0f)

        preview.release(spring())
        rule.mainClock.advanceTimeBy(3_000)
        assertEquals(0f, preview.progress, 0f)
    }
}
