package com.gpo.yoin.data.album

import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.shared.albumlink.AlbumLinkEdge
import com.gpo.yoin.shared.albumlink.AlbumLinkTrack
import com.gpo.yoin.shared.albumlink.AlbumLinks
import com.gpo.yoin.shared.albumlink.AlbumRef
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/**
 * A song's score from the copies its album is linked to (album links, owner 2026-11-29), for the places that show
 * one song's score outside the album page: Now Playing (owner 2026-11-30, 「音乐链接好像歌曲评分没有链接」 — a song
 * scored on one copy showed no score while playing the linked one). The album page already lays the linked copies'
 * scores onto its tracks ([mergeLinkedScrapbook]); this is the same pairing ([AlbumLinks.mapTracks] over the two
 * copies' track lists) for a single track. Read-only: a score given here lands on the playing song, and its own
 * score always wins over a linked one.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LinkedSongRatings(
    /** The active account's album link pairs in a provider ([AlbumLinkStore.observeEdges]). */
    private val edges: (provider: String) -> Flow<List<AlbumLinkEdge>>,
    /** An album's tracks (the repository's cached detail path); null when it can't be read. */
    private val albumTracks: suspend (MediaId) -> List<Track>?,
    /** One song's own score, live; null when it has none. */
    private val rating: (MediaId) -> Flow<Float?>,
) {
    /** [track]'s score on the first linked copy that has one, live; null when unlinked or none has one. */
    fun observe(track: Track): Flow<Float?> {
        val albumId = track.albumId ?: return flowOf(null)
        val self = AlbumRef(albumId.provider, albumId.rawId)
        return edges(albumId.provider)
            .map { all -> AlbumLinks.linkedTo(all, self) }
            .distinctUntilChanged()
            .flatMapLatest { linked ->
                if (linked.isEmpty()) {
                    flowOf(emptyList())
                } else {
                    flow { emit(counterparts(track, albumId, linked)) }
                }
            }
            .flatMapLatest { ids ->
                if (ids.isEmpty()) {
                    flowOf(null)
                } else {
                    combine(ids.map(rating)) { scores -> scores.firstOrNull { it != null } }
                }
            }
            .distinctUntilChanged()
    }

    /** The tracks on the [linked] copies that are [track] on its own album, by [AlbumLinks.mapTracks]. */
    private suspend fun counterparts(track: Track, albumId: MediaId, linked: List<AlbumRef>): List<MediaId> {
        val current = read(albumId)?.map { it.toLinkTrack() } ?: return emptyList()
        val self = track.id.toString()
        return linked.mapNotNull { ref ->
            val other = read(MediaId(ref.provider, ref.albumId)) ?: return@mapNotNull null
            val map = AlbumLinks.mapTracks(current = current, other = other.map { it.toLinkTrack() })
            val otherId = map.entries.firstOrNull { it.value == self }?.key ?: return@mapNotNull null
            other.firstOrNull { it.id.toString() == otherId }?.id
        }
    }

    private suspend fun read(id: MediaId): List<Track>? = try {
        albumTracks(id)
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (_: Exception) {
        null
    }

    companion object {
        /** No links (previews, tests, hosts without a store). */
        val None = LinkedSongRatings(edges = { flowOf(emptyList()) }, albumTracks = { null }, rating = { flowOf(null) })
    }
}

/** A track as the album link rules pair it ([AlbumLinks.mapTracks]). */
internal fun Track.toLinkTrack() = AlbumLinkTrack(
    id = id.toString(),
    title = title.orEmpty(),
    number = trackNumber,
    disc = discNumber,
)
