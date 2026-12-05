package com.gpo.yoin.desktop.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.gpo.yoin.desktop.player.DesktopSource

/** The one main page the window shows. */
sealed interface Route {
    data object Home : Route
    data object Library : Route
    /**
     * An album page; [focusTrackId] opens its scrapbook on that song's entries, [scrapbook] opens the scrapbook at its
     * start (回响's written echoes open the album there, as Android's scrapbook page).
     */
    data class Album(val id: String, val source: DesktopSource, val focusTrackId: String? = null, val scrapbook: Boolean = false) : Route
    data class Playlist(val id: String, val source: DesktopSource) : Route
    data class Artist(val id: String, val source: DesktopSource) : Route
    data class Search(val query: String = "") : Route
    /**
     * Memories (Mac 0.8 WP16): the deck of album Memories with each one's diary; [focus] (a Memory's key) is dealt first
     * (Home's deck opens the card clicked). Android's Memories overlay, a page in the Mac's main column.
     */
    data class Memories(val focus: String? = null) : Route
    /** All Memories (Mac 0.8 WP16): the ledger — the wall, the stats and the Timeline / Cards / List of every account. */
    data object MemoryLedger : Route
    data object Settings : Route
    data object SignIn : Route
}

/**
 * Back / forward history like a browser (and Spotify's two chevrons): [go] pushes and clears forward,
 * going to the page already shown does nothing, [back] / [forward] move along the history.
 */
class Navigator(start: Route = Route.Home) {
    var current: Route by mutableStateOf(start)
        private set
    private val backStack = mutableStateListOf<Route>()
    private val forwardStack = mutableStateListOf<Route>()

    val canGoBack: Boolean get() = backStack.isNotEmpty()
    val canGoForward: Boolean get() = forwardStack.isNotEmpty()

    fun go(route: Route) {
        if (route == current) return
        // Typing in Search replaces the search page instead of stacking a page per keystroke.
        if (route is Route.Search && current is Route.Search) {
            current = route
            return
        }
        backStack += current
        forwardStack.clear()
        current = route
    }

    /** Back to the root pages (Home / Library): the history starts over from there. */
    fun root(route: Route) {
        if (route == current) return
        go(route)
    }

    fun back(): Boolean {
        val prev = backStack.removeLastOrNull() ?: return false
        forwardStack += current
        current = prev
        return true
    }

    fun forward(): Boolean {
        val next = forwardStack.removeLastOrNull() ?: return false
        backStack += current
        current = next
        return true
    }

    /** Replace the current page (sign-in finished → Home), dropping it from history. */
    fun replace(route: Route) {
        current = route
    }
}
