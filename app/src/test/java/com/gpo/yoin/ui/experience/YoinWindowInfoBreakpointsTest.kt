package com.gpo.yoin.ui.experience

import androidx.window.core.layout.WindowSizeClass
import org.junit.Assert.assertEquals
import org.junit.Test

/** :ui:core writes the window breakpoints out; they are androidx.window's. */
class YoinWindowInfoBreakpointsTest {
    @Test
    fun should_matchWindowSizeClass() {
        assertEquals(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND, WidthMediumDp)
        assertEquals(WindowSizeClass.WIDTH_DP_EXPANDED_LOWER_BOUND, WidthExpandedDp)
        assertEquals(WindowSizeClass.HEIGHT_DP_MEDIUM_LOWER_BOUND, HeightMediumDp)
    }
}
