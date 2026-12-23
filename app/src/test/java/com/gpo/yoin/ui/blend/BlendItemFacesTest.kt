package com.gpo.yoin.ui.blend

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** An item's title goes from its place on one face to its place on the other, and nothing is composed on the way. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w400dp-h400dp-mdpi")
class BlendItemFacesTest {

    @get:Rule
    val rule = createComposeRule()

    private var turned by mutableStateOf(false)
    private var frontX = 0f
    private var backX = 0f
    private var composed = 0

    @Test
    fun the_title_travels_as_one_and_the_faces_are_not_composed_again() {
        rule.setContent {
            YoinTheme {
                BlendItemFaces(
                    showBack = turned,
                    front = { Face(start = 20) { frontX = it } },
                    back = { Face(start = 60) { backX = it } },
                )
            }
        }
        rule.waitForIdle()
        assertEquals(20f, frontX, 0.5f)

        rule.mainClock.autoAdvance = false
        turned = true
        rule.waitForIdle()
        repeat(2) { rule.mainClock.advanceTimeByFrame() }
        composed = 0
        val path = List(6) {
            rule.mainClock.advanceTimeByFrame()
            assertEquals("both titles on one spot", frontX, backX, 0.5f)
            backX
        }
        assertEquals("nothing is composed on the way", 0, composed)
        assertTrue("it is on its way: $path", path.first() in 20f..59f)
        assertTrue("one way only: $path", path.zipWithNext().all { (a, b) -> b >= a })

        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertEquals(60f, backX, 0.5f)
    }

    @Composable
    private fun Face(start: Int, onX: (Float) -> Unit) {
        SideEffect { composed++ }
        Box(Modifier.height(48.dp).padding(start = start.dp)) {
            Text("Title", Modifier.blendFaceTitle().onGloballyPositioned { onX(it.positionInRoot().x) })
        }
    }
}
