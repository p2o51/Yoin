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
    // keeps distinct NavKey / SaveableState / ViewModelStore scopes.
    @Serializable
    data class Album(val albumId: String, val instanceId: Long = 0L) : YoinRoute

    @Serializable
    data class Artist(val artistId: String, val instanceId: Long = 0L) : YoinRoute

    @Serializable
    data class Playlist(val playlistId: String, val instanceId: Long = 0L) : YoinRoute

    @Serializable
    data class Blend(val blendId: String, val instanceId: Long = 0L) : YoinRoute
}

/** The two main content sections selectable via the Button Group. */
enum class YoinSection { HOME, LIBRARY }

/** Whether [route] is the page on show. */
internal fun List<NavKey>.endsWith(route: NavKey): Boolean = lastOrNull() == route
