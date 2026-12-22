package com.gpo.yoin.ui.navigation.pane

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which column a change of account ends (YOI-157). */
class DetailPaneStateTest {
    private val pane = DetailPaneState()

    @Test
    fun should_end_a_column_opened_before_the_switch() {
        pane.noteOpened(configurationRevision = 3)
        assertTrue(pane.outlivedBy(configurationRevision = 4))
    }

    @Test
    fun should_keep_the_album_opened_as_the_switch_landed() {
        pane.noteOpened(configurationRevision = 3)
        pane.noteOpened(configurationRevision = 4)
        assertFalse(pane.outlivedBy(configurationRevision = 4))
        assertTrue(pane.outlivedBy(configurationRevision = 5))
    }
}
