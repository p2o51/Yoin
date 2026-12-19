package com.gpo.yoin.ui.newname

import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.ui.library.LibraryCell
import com.gpo.yoin.ui.library.LibraryTab
import com.gpo.yoin.ui.library.LibraryUiState
import com.gpo.yoin.ui.library.libraryCollection
import com.gpo.yoin.ui.library.withDraft
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** YOI-146's naming prototypes: the debug switch, B's card, and where B's card goes in Library. */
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
    fun should_putTheCardFirstInPlaceOfTheEmptyMessage_when_drafting() {
        val playlist = Playlist(MediaId.subsonic("p"), "Mine", "me", null, null, null)
        val empty = libraryCollection(state(emptyList()), emptyList(), com.gpo.yoin.ui.component.ReleaseKindFilter.All)
        val drafted = empty.withDraft()
        assertEquals(listOf(LibraryCell.Head, LibraryCell.Draft), drafted.cells)

        val full = libraryCollection(state(listOf(playlist)), emptyList(), com.gpo.yoin.ui.component.ReleaseKindFilter.All)
        val withCard = full.withDraft()
        assertEquals(listOf(LibraryCell.Head, LibraryCell.Draft, LibraryCell.PlaylistCell(playlist)), withCard.cells)
        assertEquals(full.leadingItems + 1, withCard.leadingItems)
    }

    @Test
    fun should_keepTodaysEmptyCover_when_thereIsNoName() {
        assertEquals(0, newNameTone(""))
        assertTrue(newNameTone("L") in 1..3)
        assertEquals(newNameTone("L"), newNameTone("l"))
    }

    private fun state(playlists: List<Playlist>) = LibraryUiState.Content(
        selectedTab = LibraryTab.Playlists,
        artists = emptyList(),
        albums = emptyList(),
        songs = emptyList(),
        playlists = playlists,
        favorites = null,
        searchQuery = "",
        searchResults = null,
        isSearching = false,
    )
}
