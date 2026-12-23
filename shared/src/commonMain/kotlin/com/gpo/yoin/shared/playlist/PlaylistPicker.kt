package com.gpo.yoin.shared.playlist

import com.gpo.yoin.shared.search.SearchQuery
import com.gpo.yoin.shared.search.holds

/**
 * The rules of "Add to playlist" (Spotify's "Saved in" sheet), shared so the apps agree: Android's
 * `PlaylistPickerSheet` and the Mac's `PlaylistPopover` (desktopApp, `shell/PlaylistPopover.kt`) stage
 * the same toggles, order the same rows and say the same thing when Done is pressed.
 *
 * Nothing here talks to a service. A playlist is known by its id string; the app keeps the id → row
 * mapping.
 */

/** The sheet's two orders. [Recent] is the default (owner 2026-12-07, YOI-49). */
enum class PlaylistPickerSort { Recent, Alphabetical }

/**
 * One playlist as the picker orders it.
 *
 * [updatedAtMs] is when it last changed, where the service can tell (Subsonic `changed`; Spotify:
 * the newest `added_at` among its items, read with its Saved in scan); null when unknown.
 * [libraryIndex] is its place in the service's own list (Spotify `/me/playlists`, which is the
 * user's library order: newest created or followed first), the tie-break and the fallback.
 */
data class PickerPlaylist(
    val id: String,
    val name: String,
    val updatedAtMs: Long?,
    val libraryIndex: Int,
)

object PlaylistPickerOrder {
    /**
     * [Recent]: newest change first; playlists with no known time after them, in library order.
     * [Alphabetical]: by name, case- and accent-blind as far as plain Kotlin goes (the apps may
     * collate further), ties in library order.
     */
    fun sort(playlists: List<PickerPlaylist>, sort: PlaylistPickerSort): List<PickerPlaylist> = when (sort) {
        PlaylistPickerSort.Recent -> playlists.sortedWith(
            compareBy<PickerPlaylist> { it.updatedAtMs == null }
                .thenByDescending { it.updatedAtMs ?: Long.MIN_VALUE }
                .thenBy { it.libraryIndex },
        )
        PlaylistPickerSort.Alphabetical -> playlists.sortedWith(
            compareBy<PickerPlaylist> { it.name.trim().lowercase() }.thenBy { it.libraryIndex },
        )
    }

    /** Whether Recent can mean anything: some playlist has a time. Otherwise it is library order. */
    fun hasTimes(playlists: List<PickerPlaylist>): Boolean = playlists.any { it.updatedAtMs != null }

    /** Whether [name] holds every word of [query], as Library search reads a row. A blank query matches everything. */
    fun matches(name: String, query: String): Boolean = matches(name, SearchQuery(query))

    internal fun matches(name: String, typed: SearchQuery): Boolean = typed.isBlank || typed.holds(name)
}

/**
 * The rows the sheet shows, in order: [savedIn] (the playlists that held the song when the sheet
 * opened — fixed for the sheet's life, so a toggle never moves a row) and [others]. While a query is
 * in, everything that matches is in [others] and [savedIn] is empty, as on the Mac.
 */
data class PickerSections(val savedIn: List<String>, val others: List<String>)

/**
 * What the user has staged, nothing written yet. [holding] is what the service holds (a playlist
 * missing from it is not known to hold the song); [staged] the rows the user flipped; [creates] new
 * playlists to make on Done, newest first, each pre-selected; [likedInitial] the heart when the
 * sheet opened (null: no Liked row — several songs, or a service without favourites).
 */
data class PlaylistPicks(
    val holding: Map<String, Boolean> = emptyMap(),
    val staged: Map<String, Boolean> = emptyMap(),
    val creates: List<String> = emptyList(),
    val likedInitial: Boolean? = null,
    val likedStaged: Boolean? = null,
) {
    fun isOn(id: String): Boolean = staged[id] ?: holding[id] ?: false

    fun isPending(id: String): Boolean = staged[id]?.let { it != (holding[id] ?: false) } == true

    val likedOn: Boolean get() = likedStaged ?: likedInitial ?: false

    val likedPending: Boolean get() = likedStaged != null && likedStaged != likedInitial

    val changeCount: Int
        get() = staged.keys.count(::isPending) + creates.size + (if (likedPending) 1 else 0)

    fun toggle(id: String): PlaylistPicks {
        val next = !isOn(id)
        val held = holding[id] ?: false
        return copy(staged = if (next == held) staged - id else staged + (id to next))
    }

    fun toggleLiked(): PlaylistPicks {
        if (likedInitial == null) return this
        val next = !likedOn
        return copy(likedStaged = if (next == likedInitial) null else next)
    }

    /**
     * A new playlist named [name] (trimmed), pre-selected; a blank name or one already staged
     * (case-blind) changes nothing.
     */
    fun stageCreate(name: String): PlaylistPicks {
        val t = name.trim()
        if (t.isEmpty() || creates.any { it.equals(t, ignoreCase = true) }) return this
        return copy(creates = listOf(t) + creates)
    }

    fun unstageCreate(name: String): PlaylistPicks = copy(creates = creates - name)

    /**
     * Answers from the Saved in scan. A staged flip that now matches what the service holds stops
     * being a change (the user ticked a row the scan then found already ticked).
     */
    fun withHolding(answers: Map<String, Boolean>): PlaylistPicks {
        val merged = holding + answers
        return copy(
            holding = merged,
            staged = staged.filter { (id, on) -> on != (merged[id] ?: false) },
        )
    }

    /** What Done writes. Order: creates (oldest first), then the flipped playlists in [order]. */
    fun plan(order: List<String> = staged.keys.toList()): PlaylistEditPlan {
        val pending = order.filter(::isPending) + staged.keys.filter { it !in order && isPending(it) }
        return PlaylistEditPlan(
            adds = pending.filter { staged[it] == true },
            removes = pending.filter { staged[it] == false },
            creates = creates.reversed(),
            like = likedStaged.takeIf { likedPending },
        )
    }

    /** The sheet's rows for [sorted] (already in the chosen order) and [query]. */
    fun sections(sorted: List<PickerPlaylist>, query: String): PickerSections {
        if (query.isNotBlank()) {
            val typed = SearchQuery(query)
            return PickerSections(emptyList(), sorted.filter { PlaylistPickerOrder.matches(it.name, typed) }.map { it.id })
        }
        val (saved, rest) = sorted.partition { holding[it.id] == true }
        return PickerSections(saved.map { it.id }, rest.map { it.id })
    }
}

/** The writes Done makes: playlist ids to add the songs to / take them out of, names to create, the heart. */
data class PlaylistEditPlan(
    val adds: List<String> = emptyList(),
    val removes: List<String> = emptyList(),
    val creates: List<String> = emptyList(),
    val like: Boolean? = null,
) {
    val isEmpty: Boolean get() = adds.isEmpty() && removes.isEmpty() && creates.isEmpty() && like == null
}

/**
 * The one line after Done (the Mac's `commitPlaylistEdits`): "Added to X", "Added to X and N more",
 * "Removed from X", "Removed from X and N more", or "Updated N playlists" for a mix. Liked Songs counts
 * as a playlist here.
 */
sealed interface PlaylistEditSummary {
    data class Added(val first: String, val more: Int) : PlaylistEditSummary
    data class Removed(val first: String, val more: Int) : PlaylistEditSummary
    data class Updated(val count: Int) : PlaylistEditSummary

    companion object {
        fun of(added: List<String>, removed: List<String>): PlaylistEditSummary? = when {
            added.isEmpty() && removed.isEmpty() -> null
            removed.isEmpty() -> Added(added.first(), added.size - 1)
            added.isEmpty() -> Removed(removed.first(), removed.size - 1)
            else -> Updated(added.size + removed.size)
        }
    }
}
