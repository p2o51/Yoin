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
    fun should_standBetweenTheKeysAndTheSongs_when_textsAndLinksCameBack() {
        val fold = 440f..460f
        for (space in listOf(phone, ImageSpace(1280f, 800f, top = 24f), ImageSpace(674f, 841f, hinge = fold))) {
            val before = at(space, rows = 12)
            val plan = placeImage(space, 600f / 320f, ImageWants(12, row, copied = 56f))
            assertEquals("the songs right under them: $space", plan.copiedTop + 56f + 8f, plan.rowsTop, .1f)
            assertEquals("where the songs would be", before.rowsTop - (before.toolsTop - plan.toolsTop), plan.copiedTop, .1f)
            assertTrue("nothing reaches into the bar", plan.rowsTop + plan.rowsHeight <= plan.barTop - 15.9f)
        }
        val alone = placeImage(phone, 600f / 320f, ImageWants(0, row, copied = 56f))
        assertTrue("with no song either", alone.copiedTop + 56f <= alone.barTop - 15.9f)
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
        assertTrue("its keys no narrower than they need", plan.toolsWidth >= minOf(400f, plan.columnWidth))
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
        val pan = panFor(plan.frame(plan.ratio), listOf(500f, 560f), now = 0f)
        assertTrue(500f + pan > 0f)
        assertTrue(560f + pan < plan.pictureHeight)
        assertEquals("never past its foot", plan.pictureHeight - plan.imageHeight, panFor(plan.frame(plan.ratio), listOf(plan.imageHeight), 0f))
        assertEquals("nor over its top", 0f, panFor(plan.frame(plan.ratio), listOf(4f), -80f))
        assertEquals("left as it is", -20f, panFor(plan.frame(plan.ratio), null, -20f))
        val far = -(plan.imageHeight * 2 - plan.pictureHeight)
        assertEquals("made larger there is further to go, and nothing moves it by itself", far, panFor(plan.frame(plan.ratio), listOf(4f), -9_999f, zoom = 2f), .1f)
    }

    // ---- Several pictures, and picking words (YOI-226) ----

    private fun words(space: ImageSpace, vararg ratios: Float, rows: Int = 5) =
        placeImage(space, ratios.toList(), ImageWants(rows, row, words = true, dots = ratios.size > 1))

    private val tablet = ImageSpace(800f, 1280f, top = 28f, bottom = 16f)
    private val lying = ImageSpace(1280f, 800f, top = 28f, bottom = 16f)

    @Test
    fun should_showAPictureWhole_withNoListUnderIt_when_wordsArePicked() {
        for (space in listOf(phone, tablet)) {
            val plan = words(space, 1.6f)
            val frame = plan.frame(1.6f)
            assertFalse("$space", frame.cropped)
            assertEquals("its own ratio", 1.6f, frame.height / frame.width, .01f)
            assertEquals(0f, plan.rowsHeight)
            assertTrue(plan.folds)
            assertEquals("its keys right over the bar", plan.barTop - 16f, plan.toolsTop + plan.toolsHeight, .5f)
        }
        assertTrue("larger than with the list", words(phone, 1.6f).frame(1.6f).height > at(phone, ratio = 1.6f).frame(1.6f).height)
    }

    @Test
    fun should_letALongOneScroll_readable_when_wordsArePicked() {
        for (space in listOf(phone, tablet, lying, ImageSpace(720f, 840f, hinge = 410f..430f))) {
            val frame = words(space, 9f).frame(9f)
            assertTrue("$space: ${frame.width}", frame.width >= 380f)
            assertTrue(frame.cropped)
        }
    }

    @Test
    fun should_moveNothing_fromOnePictureToTheNext() {
        val ratios = floatArrayOf(.5f, 2f, 9f)
        for (space in listOf(phone, tablet, lying)) {
            val plan = placeImage(space, ratios.toList(), ImageWants(5, row, dots = true))
            // Each is whole in the one place, or as wide as it may be, and stays in it.
            ratios.forEach { ratio ->
                val frame = plan.frame(ratio)
                assertTrue(frame.height <= plan.pictureHeight + .1f)
                assertTrue("next to it is another", plan.step > frame.width)
            }
            assertTrue("dots between the picture and its keys", plan.dotsY > plan.pictureTop + plan.pictureHeight && plan.dotsY < plan.toolsTop)
        }
    }

    @Test
    fun should_keepTheListBesideIt_onlyWhereItTakesNothingFromThePicture() {
        val tall = words(lying, 2.1f)
        assertFalse(tall.folds)
        assertTrue(tall.rowsHeight > 0f)
        assertEquals("as large as alone", tall.pictureHeight, tall.frame(2.1f).height, .5f)

        val wide = words(lying, .56f)
        assertTrue(wide.folds)
        assertEquals(0f, wide.rowsHeight)
        assertTrue("${wide.frame(.56f).width}", wide.frame(.56f).width > 900f)
        // Under it one line: the keys, then the bar's.
        assertTrue(wide.toolsLeft + wide.toolsWidth < wide.columnLeft)
        assertEquals(wide.barTop + 32f, wide.toolsTop + wide.toolsHeight / 2, .5f)
        assertTrue(wide.pictureTop + wide.pictureHeight < wide.toolsTop)
    }

    @Test
    fun should_keepTheListOnTheLowerHalf_when_halfFolded_andWordsArePicked() {
        val plan = words(ImageSpace(720f, 840f, top = 28f, bottom = 16f, hinge = 410f..430f), 1.6f)
        assertFalse(plan.folds)
        assertTrue(plan.rowsHeight > 0f)
        assertTrue(plan.pictureTop + plan.pictureHeight <= 410f)
    }
}
