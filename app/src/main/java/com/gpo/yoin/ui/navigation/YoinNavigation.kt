package com.gpo.yoin.ui.navigation

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

/**
 * Type-safe navigation routes for Yoin.
 *
 * The app boots into a single Shell route that owns the floating button group plus the
 * Home/Library section switch. Settings and details use pushed routes; Now Playing and
 * Memories live as shell-owned overlays instead of separate top-level destinations.
 *
 * All subtypes are [NavKey] so they can ride in [androidx.navigation3.runtime.rememberNavBackStack]
 * and survive process death thanks to [@Serializable].
 */
@Serializable
sealed interface YoinRoute : NavKey {

    @Serializable
    data object Shell : YoinRoute

    // Full-screen detail routes hosted inside the shell's Navigation 3 NavDisplay when
    // DetailNav3Transitions.enabled is on. Each push stamps a unique instanceId so
    // revisiting an entity deeper on the stack (e.g. Album A -> Artist B -> Album A)
    // keeps distinct NavKey / SaveableState / ViewModelStore scopes. zoomKey names the
    // Home / Library card the page zooms out of and back into (ui/navigation/zoom);
    // it rides in the route, so it survives recomposition, rotation and process death.
    @Serializable
    data class Album(val albumId: String, val instanceId: Long = 0L, val zoomKey: String? = null) : YoinRoute

    @Serializable
    data class Artist(val artistId: String, val instanceId: Long = 0L, val zoomKey: String? = null) : YoinRoute

    @Serializable
    data class Playlist(val playlistId: String, val instanceId: Long = 0L, val zoomKey: String? = null) : YoinRoute
}

/** The card a detail route zooms out of and back into, when it has one. */
internal val YoinRoute.zoomKeyOrNull: String?
    get() = when (this) {
        is YoinRoute.Album -> zoomKey
        is YoinRoute.Artist -> zoomKey
        is YoinRoute.Playlist -> zoomKey
        YoinRoute.Shell -> null
    }

/** The two main content sections selectable via the Button Group. */
enum class YoinSection { HOME, LIBRARY }
