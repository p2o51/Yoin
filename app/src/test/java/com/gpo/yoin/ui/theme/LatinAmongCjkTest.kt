package com.gpo.yoin.ui.theme

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which chip labels are set larger among CJK ones (YOI-146: Blend between 收件箱 and 播放列表). */
class LatinAmongCjkTest {

    @Test
    fun should_matchLatinOnlyLabels() {
        assertTrue("Blend".isLatinOnly())
        assertTrue("Apple Music".isLatinOnly())
        assertTrue("Singles & EPs".isLatinOnly())
    }

    @Test
    fun should_leaveCjkMixedAndLetterlessLabelsAlone() {
        assertFalse("播放列表".isLatinOnly())
        assertFalse("单曲与 EP".isLatinOnly())
        assertFalse("新建 Blend".isLatinOnly())
        assertFalse("アルバム".isLatinOnly())
        assertFalse("7/10".isLatinOnly())
        assertFalse("".isLatinOnly())
    }
}
