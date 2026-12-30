package com.gpo.yoin.ui.inbox.image

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where an opened picture's parts lie: on a phone, a tablet both ways, a phone on its side and half folded. */
class InboxImagePlanTest {
    private val phone = ImageSpace(412f, 915f, top = 44f, bottom = 16f)
    private val row = 64f

    private fun at(
        space: ImageSpace,
        ratio: Float = 600f / 320f,
        rows: Int = 5,
        big: Boolean = false,
        extra: Float = 0f,
        bar: Boolean = true,
        tools: Float = 56f,
        rowHeight: Float = row,
    ) = placeImage(space, ratio, ImageWants(rows, rowHeight, extra, tools, bar, big))

    @Test
    fun should_showEverySong_when_theyFit() {
        val plan = at(phone)
        assertEquals(5 * row, plan.rowsHeight)
        assertEquals("the rows end over the bar", plan.barTop - 16f, plan.rowsTop + plan.rowsHeight, .1f)
        assertEquals("its keys right under the picture", plan.pictureTop + plan.pictureHeight + 12f, plan.toolsTop, .1f)
        assertEquals("the list under them", plan.toolsTop + 56f + 16f, plan.rowsTop, .1f)
        assertTrue("the picture shows only part of itself", plan.grows)
    }

    @Test
    fun should_leaveHalfARowShowing_when_thereAreMore() {
        val plan = at(phone, rows = 12)
        assertEquals(.5f, (plan.rowsHeight / row) % 1f, .001f)
        assertTrue(plan.pictureHeight >= 240f)
    }

    @Test
    fun should_giveThePictureAllTheRoom_when_enlarged() {
        val plan = at(phone, big = true)
        assertEquals(0f, plan.rowsHeight)
        assertTrue(plan.pictureHeight > at(phone).pictureHeight)
        assertTrue("a tap takes it back", plan.grows)
    }

    @Test
    fun should_standTogetherAtTheTop_when_thereIsRoom() {
        val plan = at(phone, ratio = .6f, rows = 2)
        assertEquals(plan.imageHeight, plan.pictureHeight, .1f)
        assertEquals(plan.toolsTop + 56f + 16f, plan.rowsTop, .1f)
        assertTrue("air is left over the bar, not between them", plan.rowsTop + plan.rowsHeight < plan.barTop - 16f)
    }

    @Test
    fun should_makeRoomForThePrints_cutWhereverTheListEnds() {
        val prints = 250f
        val all = at(ImageSpace(412f, 1400f), ratio = .6f, rows = 2, extra = prints)
        assertEquals(2 * row + prints, all.rowsHeight)
        val some = at(phone, rows = 2, extra = prints)
        assertTrue("more than the songs shows", some.rowsHeight > 2 * row)
        assertEquals(some.barTop - 16f, some.rowsTop + some.rowsHeight, .1f)
    }

    @Test
    fun should_useTheBarsPlace_when_thereIsNoBar() {
        assertTrue(at(phone, rows = 12, bar = false).rowsHeight > at(phone, rows = 12).rowsHeight)
    }

    @Test
    fun should_letThePictureGiveFirst_when_theTypeIsLarge() {
        val plan = at(phone, rows = 6, rowHeight = 112f, tools = 116f)
        assertTrue(plan.pictureHeight >= 140f)
        assertTrue("a row and a half at least: ${plan.rowsHeight}", plan.rowsHeight >= 1.5f * 112f)
    }

    @Test
    fun should_keepEverythingOnScreen_when_theKeyboardIsUp() {
        val plan = at(phone.copy(bottom = 340f), rows = 4)
        assertTrue(plan.pictureHeight >= 0f)
        assertTrue(plan.rowsTop >= plan.pictureTop + plan.pictureHeight)
        assertTrue(plan.rowsHeight >= row)
        assertTrue(plan.barTop + 64f <= 915f - 340f)
    }

    @Test
    fun should_showThePictureWhole_when_aTabletStands() {
        val plan = at(ImageSpace(800f, 1280f, top = 28f, bottom = 16f))
        assertEquals(plan.imageHeight, plan.pictureHeight, .5f)
        assertEquals(400f, plan.pictureLeft + plan.pictureWidth / 2, .5f)
        assertEquals(640f, plan.columnWidth)
        assertTrue("its keys no narrower than they need", plan.toolsWidth >= minOf(336f, plan.columnWidth))
    }

    @Test
    fun should_standSideBySide_when_aTabletLies() {
        val plan = at(ImageSpace(1280f, 800f, top = 28f, bottom = 16f))
        assertTrue(plan.columnLeft > plan.pictureLeft + plan.pictureWidth)
        assertEquals("the keys' foot is the bar's", plan.barTop + 64f, plan.toolsTop + plan.toolsHeight, .5f)
        assertEquals(plan.pictureTop, plan.rowsTop)
        assertEquals("in the middle", 1280f, plan.toolsLeft + plan.columnLeft + plan.columnWidth, .5f)
        assertFalse(plan.grows)
    }

    @Test
    fun should_clearTheRoundButtons_when_aPhoneLies() {
        val plan = at(ImageSpace(915f, 412f, top = 24f, bottom = 16f, low = true))
        assertTrue("beside the back button", plan.pictureLeft >= 24f + 48f)
        assertTrue("and the menu", plan.columnLeft + plan.columnWidth <= 915f - 24f - 48f)
        assertTrue("${plan.pictureHeight}", plan.pictureHeight > 200f)
        assertTrue(plan.rowsHeight >= row)
    }

    @Test
    fun should_keepOffTheHinge_when_halfFolded() {
        val plan = at(ImageSpace(720f, 840f, top = 28f, bottom = 16f, hinge = 410f..430f))
        assertTrue(plan.pictureTop + plan.pictureHeight <= 410f)
        assertTrue(plan.toolsTop >= 430f)
        assertTrue(plan.rowsTop >= plan.toolsTop + plan.toolsHeight)
        assertTrue(plan.rowsTop + plan.rowsHeight <= plan.barTop)
    }

    @Test
    fun should_letALongScreenshotScroll_ratherThanShrink() {
        for (space in listOf(ImageSpace(800f, 1280f), ImageSpace(1280f, 800f), ImageSpace(720f, 840f, hinge = 410f..430f))) {
            val plan = at(space, ratio = 9f)
            assertTrue("$space", plan.pictureWidth >= 280f)
            assertTrue(plan.imageHeight > plan.pictureHeight)
        }
    }

    @Test
    fun should_moveThePicture_soTheNamesAreSeen() {
        val plan = at(phone)
        val pan = panFor(plan, listOf(500f, 560f), now = 0f)
        assertTrue(500f + pan > 0f)
        assertTrue(560f + pan < plan.pictureHeight)
        assertEquals("never past its foot", plan.pictureHeight - plan.imageHeight, panFor(plan, listOf(plan.imageHeight), 0f))
        assertEquals("nor over its top", 0f, panFor(plan, listOf(4f), -80f))
        assertEquals("left as it is", -20f, panFor(plan, null, -20f))
        val far = -(plan.imageHeight * 2 - plan.pictureHeight)
        assertEquals("made larger there is further to go, and nothing moves it by itself", far, panFor(plan, listOf(4f), -9_999f, zoom = 2f), .1f)
    }
}
