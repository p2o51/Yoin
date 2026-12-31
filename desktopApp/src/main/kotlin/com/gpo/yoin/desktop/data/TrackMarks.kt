package com.gpo.yoin.desktop.data

import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.shared.data.TrackRatingScale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable

/**
 * One track score, Android's `local_ratings` row (`data/local/LocalRating.kt`): [rating] 0.0–10.0 or null
 * for a clear (the row stays, so the clear reaches the server too); [serverRating] the 0–5 stars a
 * Subsonic server gets; [needsSync] until the server has taken it. Keyed by (account, provider, song),
 * with Android's provider tokens and song ids ([androidSongId]), so cloud sync can carry it unchanged.
 */
@Serializable
data class LocalRating(
    val accountId: String,
    val provider: String,
    val songId: String,
    val rating: Float?,
    val serverRating: Int,
    val needsSync: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis(),
) {
    fun sameSong(other: LocalRating) = accountId == other.accountId && provider == other.provider && songId == other.songId
}

/** Android's `MediaId` provider token for a Mac source. */
fun DesktopSource.provider(): String = when (this) {
    DesktopSource.SUBSONIC -> "subsonic"
    DesktopSource.APPLE_MUSIC -> "applemusic"
    DesktopSource.SPOTIFY_CONNECT -> "spotify"
}

fun sourceOfProvider(provider: String): DesktopSource? = DesktopSource.entries.firstOrNull { it.provider() == provider }

fun DesktopSource.accountKind(): AccountKind? = when (this) {
    DesktopSource.SUBSONIC -> AccountKind.SUBSONIC
    DesktopSource.APPLE_MUSIC -> AccountKind.APPLE_MUSIC
    DesktopSource.SPOTIFY_CONNECT -> AccountKind.SPOTIFY
}

/**
 * The song id Android keys a Mac track by (`MediaId.rawId`): Subsonic's own id; on Apple Music the catalog
 * id (digits), and a library song MusicKit knows no catalog id for as `library:<id>`; on Spotify the bare track
 * id (the Mac's id is its URI, `spotify:track:<id>`).
 */
fun androidSongId(source: DesktopSource, macId: String): String = when {
    source == DesktopSource.SPOTIFY_CONNECT -> macId.removePrefix(SPOTIFY_TRACK_PREFIX)
    source != DesktopSource.APPLE_MUSIC -> macId
    macId.isAppleCatalogId() || macId.startsWith(LIBRARY_PREFIX) -> macId
    else -> LIBRARY_PREFIX + macId
}

/** [androidSongId] back to the id the Mac plays and keys the track by. */
fun macTrackId(source: DesktopSource, songId: String): String = when (source) {
    DesktopSource.APPLE_MUSIC -> songId.removePrefix(LIBRARY_PREFIX)
    DesktopSource.SPOTIFY_CONNECT -> if (songId.startsWith(SPOTIFY_TRACK_PREFIX)) songId else SPOTIFY_TRACK_PREFIX + songId
    DesktopSource.SUBSONIC -> songId
}

fun String.isAppleCatalogId() = isNotEmpty() && all(Char::isDigit)

private const val LIBRARY_PREFIX = "library:"
private const val SPOTIFY_TRACK_PREFIX = "spotify:track:"

/**
 * What the heart writes on a service (Android `Capability.FAVORITES` / `LIBRARY_ADD`): Subsonic stars the
 * song; Spotify saves it to Liked Songs (`PUT` / `DELETE /v1/me/library`); Apple Music has no heart — its slot
 * adds the song to the Apple Music library, as Android's Now Playing library button does.
 */
enum class HeartKind { FAVORITE, LIBRARY_ADD, NONE }

fun DesktopSource.heartKind(): HeartKind = when (this) {
    DesktopSource.SUBSONIC -> HeartKind.FAVORITE
    DesktopSource.APPLE_MUSIC -> HeartKind.LIBRARY_ADD
    DesktopSource.SPOTIFY_CONNECT -> HeartKind.FAVORITE
}

/** Android `LibraryMembership`: whether Apple Music has the song in the user's library. */
enum class LibraryMembership { UNKNOWN, NOT_ADDED, PENDING, ADDED }

/**
 * What a library has of an album (Android `AlbumInLibrary`). [membership] speaks of the whole of it: an album only some
 * of whose songs are there is NOT_ADDED. [songs]: the ids of those of its songs that are.
 */
data class AlbumInLibrary(val membership: LibraryMembership, val songs: Set<String> = emptySet())

/** The service accepted a library add, and the library still didn't have it at the end of the wait. */
class LibraryAddUnconfirmedException : Exception("The service accepted it, but the library doesn't have it")

/** What a song's heart slot shows. */
sealed interface Heart {
    data class Favorite(val liked: Boolean) : Heart
    data class Library(val membership: LibraryMembership, val working: Boolean) : Heart
    data object None : Heart

    /** Filled (liked / in the library): the slot's tinted face. */
    val on: Boolean get() = (this as? Favorite)?.liked == true || (this as? Library)?.membership == LibraryMembership.ADDED
}

/** What a heart write told the user (Android's Now Playing messages). */
enum class MarkEvent { FAVORITE_SAVE_FAILED, FAVORITE_REMOVE_FAILED, LIBRARY_ADDED, LIBRARY_PENDING, LIBRARY_ADD_FAILED }

/** The account the app is connected to and its library: the only one writes go to (Android's active source). */
data class MarkConnection(val accountId: String, val library: MusicLibrary)

/** Session state the hearts are drawn from; [TrackMarks.heartOf] reads a song's heart from it. */
data class HeartState(
    /** Track key → starred, learned this session (a write the server took, or the server's answer). */
    val starred: Map<String, Boolean> = emptyMap(),
    val membership: Map<String, LibraryMembership> = emptyMap(),
    /** Track keys with a heart write in flight. */
    val working: Set<String> = emptySet(),
)

/**
 * Scores and hearts as Android keeps them (`FavoritesAndRatingsRepository`, `NowPlayingTrackActionsController`):
 *
 * - **Scores** are local-first: stored at once ([LocalStore.putRating], owed to the server), then pushed to
 *   the connected account one at a time, a push overtaken by a newer score for the song skipped; the
 *   server's yes clears the debt only while the row still holds that score. Subsonic gets round(score / 2)
 *   stars ([TrackRatingScale]); Apple Music has no rating API, so its scores stay owed and local (and cloud
 *   sync's). [syncPendingRatings] resends what's owed when an account connects.
 * - **Hearts** are the service's own: Subsonic `star` / `unstar`, shown once the server took it (the song's
 *   `starred` flag otherwise, re-read with `getSong` when it starts playing); on Apple Music the slot adds
 *   the song to the library (`POST /v1/me/library`, confirmed by polling) and shows whether it's there.
 */
class TrackMarks(
    private val store: LocalStore,
    private val connection: () -> MarkConnection?,
    private val scope: CoroutineScope,
    private val onEvent: (MarkEvent) -> Unit = {},
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val _hearts = MutableStateFlow(HeartState())
    val hearts: StateFlow<HeartState> = _hearts.asStateFlow()

    // ------------------------------------------------------------------------------------- scores

    private val ratingStores = Any()
    private val ratingPushes = Mutex()
    private val ratingRetries = Mutex()

    /** Per song, the newest stored score whose push has not run yet. */
    private val newestRatings = ConcurrentHashMap<RatingKey, LocalRating>()

    /** Scores [track] (clamped to 0…10): stored now, then sent to its server. */
    fun setRating(track: DesktopTrack, score: Float): Job = writeRating(track, TrackRatingScale.clamp(score))

    /** Clears [track]'s score back to "not rated"; the row stays so the clear syncs and the server's goes too. */
    fun clearRating(track: DesktopTrack): Job = writeRating(track, null)

    private fun writeRating(track: DesktopTrack, rating: Float?): Job = scope.launch(start = CoroutineStart.UNDISPATCHED) {
        val pending = storeRating(track, rating) ?: return@launch
        pushRating(pending)
    }

    private fun storeRating(track: DesktopTrack, rating: Float?): LocalRating? {
        val account = store.data.value.accountFor(track.source) ?: return null
        val pending = LocalRating(
            accountId = account.id,
            provider = track.source.provider(),
            songId = androidSongId(track.source, track.id),
            rating = rating,
            serverRating = TrackRatingScale.serverStars(rating),
            needsSync = true,
            updatedAt = clock(),
        )
        synchronized(ratingStores) {
            store.putRating(pending)
            newestRatings[RatingKey(pending)] = pending
        }
        return pending
    }

    private suspend fun pushRating(pending: LocalRating) {
        ratingPushes.withLock {
            val key = RatingKey(pending)
            if (newestRatings[key] !== pending) return
            try {
                val c = connection() ?: return
                if (c.accountId != pending.accountId || c.library.source.provider() != pending.provider) return
                val sent = send { c.library.setRating(pending.songId, pending.serverRating) }
                if (sent == null) store.markRatingSynced(pending.accountId, pending.provider, pending.songId, pending.rating)
            } finally {
                newestRatings.remove(key, pending)
            }
        }
    }

    /**
     * Resends the connected account's owed scores one at a time (Android `syncPendingRatings`), stopping
     * when the service takes no ratings, the account changes, or [RETRY_MAX_FAILURES] fail in a row.
     */
    suspend fun syncPendingRatings() {
        if (!ratingRetries.tryLock()) return
        try {
            val c = connection() ?: return
            var failuresInARow = 0
            for (waiting in store.ratingsNeedingSync(c.accountId, c.library.source.provider())) {
                val goOn = ratingPushes.withLock {
                    if (connection() != c) return@withLock false
                    if (newestRatings.containsKey(RatingKey(waiting))) return@withLock true
                    val row = store.data.value.ratingRow(waiting.accountId, waiting.provider, waiting.songId)
                    if (row == null || !row.needsSync) return@withLock true
                    when (val error = send { c.library.setRating(row.songId, row.serverRating) }) {
                        null -> {
                            store.markRatingSynced(row.accountId, row.provider, row.songId, row.rating)
                            failuresInARow = 0
                        }
                        is UnsupportedOperationException -> return@withLock false
                        else -> failuresInARow++
                    }
                    failuresInARow < RETRY_MAX_FAILURES
                }
                if (!goOn) return
            }
        } finally {
            ratingRetries.unlock()
        }
    }

    // ------------------------------------------------------------------------------------- hearts

    /** Write counter per song: an answer read before the newest write never overrides it. */
    private val writes = ConcurrentHashMap<String, Long>()
    private val writeClock = AtomicLong()

    /** A song's heart from [state] (Compose passes the collected [hearts]). */
    fun heartOf(item: TrackItem, state: HeartState = hearts.value): Heart = when (item.track.source.heartKind()) {
        HeartKind.FAVORITE -> Heart.Favorite(state.starred[item.key] ?: item.starred)
        HeartKind.LIBRARY_ADD -> Heart.Library(
            state.membership[item.key] ?: if (item.track.id.isAppleCatalogId()) LibraryMembership.UNKNOWN else LibraryMembership.ADDED,
            item.key in state.working,
        )
        HeartKind.NONE -> Heart.None
    }

    /** The heart's click (and ⌘D): like / unlike on Subsonic, add to the library on Apple Music. */
    fun toggle(item: TrackItem): Job? = when (val heart = heartOf(item)) {
        is Heart.Favorite -> setFavorite(item, !heart.liked)
        is Heart.Library -> if (heart.membership == LibraryMembership.ADDED) null else addToLibrary(item)
        Heart.None -> null
    }

    /** Stars or unstars [item] on its server; the heart follows once the server took it (Android, Subsonic). */
    fun setFavorite(item: TrackItem, favorite: Boolean): Job? {
        val key = item.key
        val c = connection()?.takeIf { it.library.source == item.track.source && it.library.heart == HeartKind.FAVORITE }
        if (c == null) {
            onEvent(if (favorite) MarkEvent.FAVORITE_SAVE_FAILED else MarkEvent.FAVORITE_REMOVE_FAILED)
            return null
        }
        if (!claim(key)) return null
        // Spotify's heart flips at once and goes back if Spotify refuses (Android: optimistic over the saved-tracks
        // mirror); Subsonic's follows the server's answer.
        val optimistic = item.track.source == DesktopSource.SPOTIFY_CONNECT
        val before = heartOf(item).let { (it as? Heart.Favorite)?.liked ?: !favorite }
        if (optimistic) _hearts.update { it.copy(starred = it.starred + (key to favorite)) }
        return scope.launch {
            try {
                val error = send { c.library.setStarred(item, favorite) }
                if (error == null) {
                    writes[key] = writeClock.incrementAndGet()
                    _hearts.update { it.copy(starred = it.starred + (key to favorite)) }
                } else {
                    if (optimistic) _hearts.update { it.copy(starred = it.starred + (key to before)) }
                    onEvent(if (favorite) MarkEvent.FAVORITE_SAVE_FAILED else MarkEvent.FAVORITE_REMOVE_FAILED)
                }
            } finally {
                release(key)
            }
        }
    }

    /** Adds [item] to the Apple Music library (Android `addCurrentToLibrary`); a song already there is left alone. */
    fun addToLibrary(item: TrackItem): Job? {
        val key = item.key
        val c = connection()?.takeIf { it.library.source == item.track.source && it.library.heart == HeartKind.LIBRARY_ADD }
        if (c == null) {
            onEvent(MarkEvent.LIBRARY_ADD_FAILED)
            return null
        }
        if (heartOf(item).let { it is Heart.Library && it.membership == LibraryMembership.ADDED }) return null
        if (!claim(key)) return null
        return scope.launch {
            try {
                var added: LibraryMembership? = null
                val error = send { added = c.library.addToLibrary(item) }
                val membership = added
                if (error == null && membership != null) {
                    if (connection() == c) _hearts.update { it.copy(membership = it.membership + (key to membership)) }
                    onEvent(if (membership == LibraryMembership.ADDED) MarkEvent.LIBRARY_ADDED else MarkEvent.LIBRARY_PENDING)
                } else if (connection() == c) {
                    onEvent(MarkEvent.LIBRARY_ADD_FAILED)
                }
            } finally {
                release(key)
            }
        }
    }

    /**
     * Re-reads [item]'s heart from its service as it starts playing: Subsonic's `starred` (`getSong`),
     * Apple Music's library membership (Android `refreshLibraryMembership`). Quiet on failure.
     */
    fun refresh(item: TrackItem): Job? {
        val c = connection()?.takeIf { it.library.source == item.track.source } ?: return null
        val key = item.key
        val before = writes[key]
        return scope.launch {
            when (c.library.heart) {
                HeartKind.FAVORITE -> {
                    var starred: Boolean? = null
                    if (send { starred = c.library.isStarred(item) } != null) return@launch
                    val answer = starred ?: return@launch
                    if (connection() != c || writes[key] != before || key in _hearts.value.working) return@launch
                    _hearts.update { it.copy(starred = it.starred + (key to answer)) }
                }
                HeartKind.LIBRARY_ADD -> {
                    var membership: LibraryMembership? = null
                    if (send { membership = c.library.libraryMembership(item) } != null) return@launch
                    val answer = membership ?: return@launch
                    if (connection() != c || key in _hearts.value.working) return@launch
                    _hearts.update { s ->
                        // A pending add stays pending until Apple Music shows the song (Android keeps Pending).
                        if (s.membership[key] == LibraryMembership.PENDING && answer == LibraryMembership.NOT_ADDED) s
                        else s.copy(membership = s.membership + (key to answer))
                    }
                }
                HeartKind.NONE -> Unit
            }
        }
    }

    /**
     * The songs an album being added brings along show it meanwhile, as one added alone does: those of [items] not in the
     * library yet and not being added already. [albumAddEnded] takes back the ones returned here.
     */
    fun albumAddStarted(items: List<TrackItem>): Set<String> {
        val songs = items.filter { (heartOf(it) as? Heart.Library)?.membership?.let { m -> m != LibraryMembership.ADDED } == true }
        return songs.mapTo(HashSet()) { it.key }.filterTo(HashSet(), ::claim)
    }

    fun albumAddEnded(keys: Set<String>) = _hearts.update { it.copy(working = it.working - keys) }

    /**
     * The library has [added] of an album's songs and not the others of [album] (track keys, asked when [before] was what
     * was known). Returns whether that changed any song known otherwise. A song being added knows better.
     */
    fun learnLibrary(added: Set<String>, album: Set<String>, before: HeartState): Boolean {
        var changed = false
        _hearts.update { s ->
            val news = added.associateWith { LibraryMembership.ADDED } + (album - added)
                .filter { s.membership[it] == LibraryMembership.ADDED && before.membership[it] == LibraryMembership.ADDED && it !in s.working }
                .associateWith { LibraryMembership.NOT_ADDED }
            changed = news.any { (key, state) -> s.membership[key].let { it != null && it != LibraryMembership.UNKNOWN && it != state } }
            s.copy(membership = s.membership + news)
        }
        return changed
    }

    /** Forgets what this session learned (Android `clearOnProfileSwitch`). */
    fun clearOnAccountSwitch() {
        _hearts.value = HeartState()
    }

    private fun claim(key: String): Boolean {
        var claimed = false
        _hearts.update { s ->
            claimed = key !in s.working
            if (claimed) s.copy(working = s.working + key) else s
        }
        return claimed
    }

    private fun release(key: String) = _hearts.update { it.copy(working = it.working - key) }

    /** Runs a service call: null when it went through, else what it threw (cancellation still cancels). */
    private suspend fun send(block: suspend () -> Unit): Throwable? = try {
        block()
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        e
    }

    private data class RatingKey(val accountId: String, val provider: String, val songId: String) {
        constructor(r: LocalRating) : this(r.accountId, r.provider, r.songId)
    }

    companion object {
        const val RETRY_MAX_FAILURES = 3
    }
}
