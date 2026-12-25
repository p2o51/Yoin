package com.gpo.yoin.ui.addpanel

import androidx.compose.ui.geometry.Offset
import com.gpo.yoin.ui.inbox.bracketsAround
import com.gpo.yoin.ui.inbox.placeShotPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where the add panel's pieces lie: always in the window, never on each other, whatever there is to hold. */
class AddPanelGeometryTest {
    private data class Window(val name: String, val w: Float, val h: Float, val floor: Float = h)

    private val windows = listOf(
        Window("phone", 412f, 915f),
        Window("small", 360f, 640f),
        Window("phone, keyboard up", 412f, 915f, floor = 560f),
        Window("landscape", 915f, 412f),
        Window("fold", 673f, 841f),
        Window("tablet", 800f, 1280f),
        Window("tablet landscape", 1280f, 800f),
    )

    private fun Window.button() = AddRect(w - 16f - ButtonSize, h - 100f - ButtonSize, ButtonSize, ButtonSize, ButtonCorner)
    private fun Window.space() = AddSpace(w, h, top = 24f, start = 0f, floor = floor)
    private fun Window.place(layout: AddLayout) = placeAddPanel(button(), space(), layout)

    private fun AddRect.holds(other: AddRect) = other.x >= x - .01f && other.y >= y - .01f && other.right <= right + .01f && other.bottom <= bottom + .01f
    private fun AddRect.meets(other: AddRect) = x < other.right - .01f && other.x < right - .01f && y < other.bottom - .01f && other.y < bottom - .01f

    @Test
    fun should_growFromTheButtonsOwnCorner() {
        windows.forEach { window ->
            val at = window.place(AddLayout(AddStage.Menu))
            assertEquals(window.name, at.button.right + 8f, at.panel.right, .01f)
            assertEquals(window.name, at.button.bottom + 8f, at.panel.bottom, .01f)
        }
    }

    @Test
    fun should_stayInTheWindow_atEveryStage() {
        for (window in windows) {
            for (stage in AddStage.entries) {
                for (rows in listOf(0f, 64f, 400f)) {
                    val at = window.place(AddLayout(stage, rows = rows))
                    assertTrue("${window.name} $stage $rows: ${at.panel}", at.panel.y >= 24f && at.panel.x >= 0f && at.panel.bottom <= window.floor)
                }
            }
        }
    }

    @Test
    fun should_keepTheKeysApart_theMostUsedLowest() {
        for (window in windows) {
            val at = window.place(AddLayout(AddStage.Menu))
            if (!at.keysFit) continue
            val keys = at.keys.filterNotNull()
            assertEquals(4, keys.size)
            keys.forEach { assertTrue("${window.name} $it in ${at.panel}, over ${at.bar}", at.panel.holds(it) && !it.meets(at.bar)) }
            for (i in keys.indices) for (j in i + 1 until keys.size) assertFalse("${window.name} $i $j", keys[i].meets(keys[j]))
            val (camera, photos, listen, audio) = keys
            assertEquals("a thin gap", MeetGap, camera.y - photos.bottom, .01f)
            assertEquals("the corners that meet", listOf(MeetCorner, MeetCorner), listOf(camera.tl, photos.bl))
            assertTrue("${window.name} $listen $audio", listen.y > audio.y && listen.h >= audio.h - .01f)
            assertEquals("音频 is round", audio.w, audio.h, .01f)
        }
    }

    @Test
    fun should_fillInForAKeyThatIsntThere() {
        val at = windows.first().place(AddLayout(AddStage.Menu, keys = setOf(AddKey.Photos, AddKey.Audio)))
        assertNull(at.keys[AddKey.Camera.ordinal])
        assertNull(at.keys[AddKey.Listen.ordinal])
        assertEquals(at.keys[AddKey.Photos.ordinal]!!.h, at.keys[AddKey.Audio.ordinal]!!.h, .01f)
    }

    @Test
    fun should_putTheRowsUnderThePhoto_clearOfTheBar() {
        for (window in windows) {
            val at = window.place(AddLayout(AddStage.Shot, rows = 128f))
            assertFalse(window.name, at.rows.meets(at.stage) || at.rows.meets(at.bar))
            assertTrue(window.name, at.stage.h > 0f)
        }
    }

    @Test
    fun should_beTheButton_closed_andEverythingInIt() {
        val window = windows.first()
        val at = window.place(AddLayout(AddStage.Menu))
        val moment = AddMoment(
            open = 0f, height = at.panel.h, stageY = at.stage.y, stageH = at.stage.h, menu = 1f, grow = List(4) { 0f }, pressed = List(4) { 0f },
            buttonPressed = 0f, hush = 0f, shutter = 0f, act = 0f, shutterPressed = 0f, naming = 0f, page = 0f, shrunk = 0f, drag = 0f,
        )
        val frame = at.frame(window.button(), moment)
        assertEquals(window.button(), frame.ground)
        frame.keys.filterNotNull().forEach { assertTrue(frame.ground.holds(it)) }
        assertTrue(frame.ground.holds(frame.bar))
    }

    @Test
    fun should_drawTheBarInWithThePanel_whateverItHasBecome() {
        val window = windows.first { it.name == "tablet" }
        val at = window.place(AddLayout(AddStage.Camera))
        for ((shutter, act) in listOf(0f to 0f, 1f to 0f, 1f to 1f)) for (open in listOf(1f, .8f, .55f, .2f)) {
            val moment = AddMoment(
                open = open, height = at.panel.h, stageY = at.stage.y, stageH = at.stage.h, menu = 0f, grow = listOf(1f, 0f, 0f, 0f), pressed = List(4) { 0f },
                buttonPressed = 0f, hush = 0f, shutter = shutter, act = act, shutterPressed = 0f, naming = 0f, page = 0f, shrunk = 0f, drag = 0f,
            )
            val frame = at.frame(window.button(), moment)
            assertTrue("open $open, shutter $shutter, act $act: ${frame.bar} in ${frame.ground}", frame.ground.holds(frame.bar))
        }
    }

    @Test
    fun should_mirror_forARightToLeftWindow() {
        val rect = AddRect(300f, 10f, 100f, 50f, 1f, 2f, 3f, 4f)
        assertEquals(AddRect(12f, 10f, 100f, 50f, 2f, 1f, 4f, 3f), rect.mirrored(412f))
        assertEquals(rect, rect.mirrored(412f).mirrored(412f))
    }

    // ── the photo's results ──

    @Test
    fun should_putThePrintAndItsSongs_clearOfTheCloseKey() {
        for (window in windows.filter { it.floor == it.h }) {
            for (count in 0..5) {
                val places = window.place(AddLayout(AddStage.Print))
                val page = placeShotPage(places, window.space(), count, words = 48f)
                val name = "${window.name} $count"
                assertTrue(name, page.print.y >= 24f && page.print.x >= 0f && page.print.right <= window.w)
                assertFalse("$name print over ✕", page.print.meets(places.button))
                assertFalse("$name songs over ✕", page.tiles.meets(places.button))
                assertFalse("$name songs over print", page.tiles.meets(page.print))
                assertTrue(name, page.tiles.right <= window.w)
            }
        }
    }

    // ── the brackets ──

    @Test
    fun should_takeHoldOfACode_howeverItIsTurned() {
        fun square(vararg at: Pair<Float, Float>) = at.map { Offset(it.first, it.second) }
        val upright = square(.4f to .4f, .6f to .4f, .6f to .5f, .4f to .5f)
        val pose = bracketsAround(upright, 400f, 400f)!!
        assertEquals(0f, pose.x, .01f)
        assertEquals(-20f, pose.y, .01f)
        assertEquals(0f, pose.tilt, .01f)
        assertTrue(pose.w > 80f && pose.h > 40f && pose.w > pose.h)

        // The same code upside down or on its side: never more than an eighth of a turn from upright.
        for (by in 1..3) {
            val turned = bracketsAround(List(4) { upright[(it + by) % 4] }, 400f, 400f)!!
            assertEquals(pose.w, turned.w, .01f)
            assertEquals(pose.h, turned.h, .01f)
            assertTrue(turned.tilt in -45f..45f)
        }
        assertNull(bracketsAround(upright.take(3), 400f, 400f))
    }
}
