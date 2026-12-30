package com.gpo.yoin.ui.library

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable

/** Where each account's library was left, by the view it was in: going back to an account goes back there. */
internal class LibraryAccountPlaces {
    private class Place(var tab: LibraryTab, val grid: LazyGridState)

    private var shown: String? = null
    private val places = LinkedHashMap<String, Place>()

    /** [accountId]'s grid. An account that comes back in another [tab] than it was left in starts at the top. */
    fun grid(accountId: String?, tab: LibraryTab): LazyGridState {
        val account = accountId.orEmpty()
        val left = places[account]
        val place = if (left == null || (shown != null && shown != account && left.tab != tab)) {
            Place(tab, LazyGridState()).also { places[account] = it }
        } else {
            left
        }
        shown = account
        place.tab = tab
        return place.grid
    }

    companion object {
        val Saver: Saver<LibraryAccountPlaces, Any> = listSaver(
            save = { state ->
                state.places.flatMap { (account, place) ->
                    listOf(account, place.tab.name, place.grid.firstVisibleItemIndex, place.grid.firstVisibleItemScrollOffset)
                }
            },
            restore = { saved ->
                LibraryAccountPlaces().apply {
                    saved.chunked(4).forEach { (account, tab, index, offset) ->
                        places[account as String] =
                            Place(LibraryTab.valueOf(tab as String), LazyGridState(index as Int, offset as Int))
                    }
                }
            },
        )
    }
}

@Composable
internal fun rememberLibraryAccountGrid(accountId: String?, tab: LibraryTab): LazyGridState =
    rememberSaveable(saver = LibraryAccountPlaces.Saver) { LibraryAccountPlaces() }.grid(accountId, tab)
