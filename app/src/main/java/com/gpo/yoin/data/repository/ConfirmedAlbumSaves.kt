package com.gpo.yoin.data.repository

import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.LibraryMembership
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.source.AlbumInLibrary
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.data.source.LibraryAddUnconfirmedException
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.source.ServiceFeatureCatalog
import com.gpo.yoin.util.runSuspendCatching
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update

/**
 * Albums saved to a library that says only later whether it has them ([confirmsAlbumSaves]: Apple Music). Nothing is
 * shown as saved before the library has it, and every answer is kept under the account that was asked: a switch in the
 * middle of an add leaves the other account's albums as they were.
 */
internal class ConfirmedAlbumSaves(
    private val activeSource: StateFlow<MusicSource?>,
    private val activeProfileId: StateFlow<String?>,
    /** Outlives the page: one left mid-add still ends in the right state, and Library hears of it. */
    private val scope: CoroutineScope,
    private val clock: () -> Long,
    private val songStates: MutableStateFlow<Map<LibraryStateKey, LibraryMembership>>,
    private val libraryRevisions: MutableStateFlow<Map<String, Long>>,
    private val onInvalidateAlbumDetail: (MediaId) -> Unit,
) {
    private val albumStates = MutableStateFlow<Map<LibraryStateKey, LibraryMembership>>(emptyMap())
    private val working = MutableStateFlow<Set<LibraryStateKey>>(emptySet())
    private val adds = ConcurrentHashMap<LibraryStateKey, Deferred<Result<Unit>>>()

    /** The latest read of each album; an older one still out is dropped when it lands. */
    private val reads = ConcurrentHashMap<LibraryStateKey, Read>()

    private class Read(val startedAtMs: Long)

    fun observe(profileId: String, albumId: MediaId): Flow<AlbumSavedState> {
        if (albumId.rawId.startsWith("library:")) return flowOf(AlbumSavedState.Saved)
        val key = LibraryStateKey(profileId, albumId)
        return combine(albumStates, working) { states, adding ->
            when (states[key]) {
                LibraryMembership.Added -> AlbumSavedState.Saved
                LibraryMembership.Pending -> AlbumSavedState.Saving
                LibraryMembership.NotAdded -> if (key in adding) AlbumSavedState.Saving else AlbumSavedState.NotSaved
                LibraryMembership.Unknown, null -> if (key in adding) AlbumSavedState.Saving else AlbumSavedState.Unknown
            }
        }.distinctUntilChanged()
    }

    /**
     * Asks the service what the library has of [album] now, whatever was known: it may have been added or removed in
     * the service's own app a moment ago. Only a page's several calls as it opens count as one ([SAME_OPENING_MS]).
     * A failed read leaves what was known.
     */
    suspend fun refresh(album: Album) {
        val source = activeSource.value ?: return
        val profileId = activeProfileId.value ?: return
        if (!source.confirmsAlbumSaves() || source.id != album.id.provider) return
        if (album.id.rawId.startsWith("library:")) return
        read(source, profileId, album, sinceLastMs = SAME_OPENING_MS)
    }

    private suspend fun read(source: MusicSource, profileId: String, album: Album, sinceLastMs: Long) {
        val key = LibraryStateKey(profileId, album.id)
        if (adds.containsKey(key)) return
        val now = clock()
        if (reads[key]?.let { now - it.startedAtMs < sinceLastMs } == true) return
        val read = Read(now)
        reads[key] = read
        val songsBefore = songStates.value
        val answer = runSuspendCatching { source.writeActions().albumInLibrary(album.id).getOrThrow() }.getOrNull() ?: return
        if (reads[key] !== read || adds.containsKey(key)) return
        // Between accounts the source and the profile change one after the other: an answer may not be this account's.
        if (activeSource.value !== source || activeProfileId.value != profileId) return
        val albumBefore = albumStates.value[key]
        albumStates.update { it + (key to answer.membership) }
        val songsChanged = keepSongs(profileId, album, answer, songsBefore)
        val albumChanged = albumBefore != null && albumBefore != answer.membership
        if (songsChanged || albumChanged) libraryChanged(profileId, album.id)
    }

    /**
     * Puts [album] in the library. A second call while one is under way waits for that one. The state shows
     * [AlbumSavedState.Saving] until the library has it or the add has failed.
     */
    suspend fun add(source: MusicSource, profileId: String, album: Album): Result<Unit> {
        val key = LibraryStateKey(profileId, album.id)
        val add = adds.computeIfAbsent(key) {
            working.update { it + key }
            scope.async(start = CoroutineStart.LAZY) { addNow(source, key, album) }
        }
        return add.await()
    }

    private suspend fun addNow(source: MusicSource, key: LibraryStateKey, album: Album): Result<Unit> {
        // A read still out was asked before the add.
        reads.remove(key)
        val result = try {
            runSuspendCatching { source.writeActions().saveAlbum(album).getOrThrow() }.onSuccess { membership ->
                albumStates.update { it + (key to membership) }
                if (membership == LibraryMembership.Added) {
                    keepSongs(key.profileId, album, AlbumInLibrary(membership), songStates.value)
                    libraryChanged(key.profileId, album.id)
                }
            }
        } finally {
            // In this order: a tap in between still finds this add, not a new one whose mark is then taken away.
            working.update { it - key }
            adds.remove(key)
        }
        // Some of its songs may have gone in.
        if (result.exceptionOrNull() is LibraryAddUnconfirmedException) {
            read(source, key.profileId, album, sinceLastMs = 0L)
        }
        return result.map { }
    }

    /** The album's songs as [answer] has them; whether that changed any that was known. */
    private fun keepSongs(
        profileId: String,
        album: Album,
        answer: AlbumInLibrary,
        before: Map<LibraryStateKey, LibraryMembership>,
    ): Boolean {
        if (answer.membership == LibraryMembership.Unknown) return false
        val whole = answer.membership == LibraryMembership.Added
        val found = album.tracks.map { it.id }
            .filter { it.provider == album.id.provider && !it.rawId.startsWith("library:") }
            .associate { id ->
                LibraryStateKey(profileId, id) to
                    if (whole || id in answer.songs) LibraryMembership.Added else LibraryMembership.NotAdded
            }
        var changed = false
        songStates.update { states ->
            // A song being added, or added since the album was asked about, knows better.
            val news = found.filter { (key, state) ->
                states[key] != state && (
                    state == LibraryMembership.Added ||
                        states[key] != LibraryMembership.Pending && states[key] == before[key]
                    )
            }
            changed = news.keys.any { states[it].let { known -> known != null && known != LibraryMembership.Unknown } }
            states + news
        }
        return changed
    }

    /** Library reads its lists again, and the album page's kept copy, which carries the songs' old marks, goes. */
    private fun libraryChanged(profileId: String, albumId: MediaId) {
        libraryRevisions.update { it + (profileId to ((it[profileId] ?: 0L) + 1L)) }
        if (activeProfileId.value == profileId) onInvalidateAlbumDetail(albumId)
    }

    private companion object {
        /** Loading, resuming and coming to the top each ask as a page opens; leaving for another app takes longer. */
        const val SAME_OPENING_MS = 1_000L
    }
}

/** See [com.gpo.yoin.data.source.ServiceFeatures.confirmsAlbumSaves]. */
internal fun MusicSource.confirmsAlbumSaves(): Boolean =
    Capability.ALBUM_SAVE in capabilities && ServiceFeatureCatalog.forProvider(id).confirmsAlbumSaves
