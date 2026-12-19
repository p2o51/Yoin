package com.gpo.yoin.ui.newname

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** YOI-146's naming: Blend's debug switch, B's card, and the cover's colour. */
class NewNameLabTest {

    @Test
    fun should_alwaysBeTheDialog_when_theBuildIsNotDebug() {
        val store = NewNameLabStore.inMemory(debug = false)
        store.select(NewNameVariant.Sheet)
        assertEquals(NewNameVariant.Dialog, store.variant.value)
    }

    @Test
    fun should_startOnTheDialogAndFollowTheSwitch_when_theBuildIsDebug() {
        val store = NewNameLabStore.inMemory(debug = true)
        assertEquals(NewNameVariant.Dialog, store.variant.value)
        store.select(NewNameVariant.InPlace)
        assertEquals(NewNameVariant.InPlace, store.variant.value)
    }

    @Test
    fun should_createTheTrimmedName_when_theCardIsCommitted() {
        val draft = NewNameDraftState()
        draft.start()
        draft.name = "  Late drives "
        assertEquals("Late drives", draft.commit())
        assertFalse(draft.drafting)
        assertEquals("Late drives", draft.pendingName)
        assertTrue(draft.shown)
        // A second commit (focus leaving after Done) creates nothing more.
        assertNull(draft.commit())
        draft.settle()
        assertFalse(draft.shown)
    }

    @Test
    fun should_takeTheCardAway_when_theNameIsEmptyOrBackIsPressed() {
        val empty = NewNameDraftState()
        empty.start()
        empty.name = "   "
        assertNull(empty.commit())
        assertFalse(empty.shown)

        val back = NewNameDraftState()
        back.start()
        back.name = "Half typed"
        back.cancel()
        assertFalse(back.shown)
        assertNull(back.commit())
    }

    @Test
    fun should_keepTodaysEmptyCover_when_thereIsNoName() {
        assertEquals(0, newNameTone(""))
        assertTrue(newNameTone("L") in 1..3)
        assertEquals(newNameTone("L"), newNameTone("l"))
    }
}
