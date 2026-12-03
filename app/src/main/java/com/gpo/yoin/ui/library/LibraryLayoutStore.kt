package com.gpo.yoin.ui.library

import android.content.Context
import androidx.core.content.edit

/** How Library's collection lays its cells out: covers in a grid (the default), or rows. */
enum class LibraryLayout { Grid, List }

/**
 * The collection's layout, one for every filter (Spotify's Your Library: the
 * switch is the collection's, not a filter's) and every account: a way of
 * looking, not something about the library. Kept on this device in its own
 * SharedPreferences file, like [LibrarySortStore]'s orders.
 */
interface LibraryLayoutStore {
    fun layout(): LibraryLayout

    fun setLayout(layout: LibraryLayout)

    /** Process-local, for previews and tests. */
    class InMemory(private var current: LibraryLayout = LibraryLayout.Grid) : LibraryLayoutStore {
        override fun layout(): LibraryLayout = current

        override fun setLayout(layout: LibraryLayout) {
            current = layout
        }
    }
}

class SharedPrefsLibraryLayoutStore(context: Context) : LibraryLayoutStore {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    // A value a later build dropped reads as the default.
    override fun layout(): LibraryLayout =
        prefs.getString(KEY, null)?.let { stored -> LibraryLayout.entries.firstOrNull { it.name == stored } }
            ?: LibraryLayout.Grid

    override fun setLayout(layout: LibraryLayout) {
        prefs.edit { putString(KEY, layout.name) }
    }

    private companion object {
        const val PREFS_NAME = "yoin_library_layout"
        const val KEY = "layout"
    }
}
