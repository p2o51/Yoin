package com.gpo.yoin.desktop.data

import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.shared.data.model.Lyrics

/**
 * One signed-in account's library, as the desktop pages read it. Every call may throw
 * ([LibraryException] for "sign in again" / "not reachable"); pages show the failure in place.
 */
interface MusicLibrary {
    val source: DesktopSource

    /** Shown in the avatar tooltip and Settings ("Navidrome · demo@host"). */
    val label: String

    suspend fun recentlyAdded(count: Int): List<LibraryItem>

    /** Albums (and on Apple Music playlists) played lately, newest first. */
    suspend fun recentlyPlayed(count: Int): List<LibraryItem>

    /** Most-played albums. */
    suspend fun frequent(count: Int): List<LibraryItem>

    suspend fun albums(offset: Int, count: Int): List<LibraryItem>
    suspend fun artists(): List<LibraryItem>
    suspend fun playlists(): List<LibraryItem>

    /** A sample of songs for Library's Songs view. */
    suspend fun songs(count: Int): List<TrackItem>

    suspend fun favorites(): SearchHits

    suspend fun album(id: String): TrackCollection
    suspend fun playlist(id: String): TrackCollection
    suspend fun artist(id: String): ArtistPage
    suspend fun search(query: String): SearchHits

    /** The service's own lyrics for [track]; null when it has none (the app then asks :shared's providers). */
    suspend fun lyrics(track: TrackItem): Lyrics?

    /** A cover URL for a persisted [LibraryItem.coverRef] / [TrackSnapshot.coverRef]. */
    fun coverUrl(coverRef: String?, sizePx: Int = 600): String?

    fun close() {}
}

class LibraryException(val reason: Reason, message: String, cause: Throwable? = null) : Exception(message, cause) {
    enum class Reason { SIGN_IN_AGAIN, UNREACHABLE, NOT_FOUND, NOT_AVAILABLE, OTHER }
}
