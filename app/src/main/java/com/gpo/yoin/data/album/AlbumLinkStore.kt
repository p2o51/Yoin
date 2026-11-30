package com.gpo.yoin.data.album

import com.gpo.yoin.data.local.AlbumLink
import com.gpo.yoin.data.local.AlbumLinkDao
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.ReleaseDate
import com.gpo.yoin.shared.albumlink.AlbumLinkCandidate
import com.gpo.yoin.shared.albumlink.AlbumLinkEdge
import com.gpo.yoin.shared.albumlink.AlbumLinks
import com.gpo.yoin.shared.albumlink.AlbumRef
import com.gpo.yoin.shared.release.AlbumCopy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/*
 * Album links on Android (owner 2026-11-29; rules in :shared AlbumLinks): the active account's pairs, the three
 * writes (link, unlink, "not the same"), and the listener's albums with records that the scrapbook's hint and the
 * 链接到… picker choose from. Writes only ever touch album_links: the records a link joins are never rewritten.
 */

/** What the listener left on one album: notes (song notes, album notes, a review), scores, plays. */
data class AlbumLinkCounts(
    /** Song notes on its tracks + album notes + 1 for a review. */
    val notes: Int = 0,
    /** Scored tracks + 1 for an album score. */
    val ratings: Int = 0,
    /** Plays in Yoin. */
    val plays: Int = 0,
) {
    /** The ranking's weight: every note and score, and the plays as one. */
    val records: Int get() = notes + ratings + if (plays > 0) 1 else 0

    val isEmpty: Boolean get() = notes == 0 && ratings == 0 && plays == 0
}

/** One album with records in the active account, as the hint and the picker show it. */
data class AlbumLinkOption(
    val id: MediaId,
    val name: String,
    val artist: String,
    /** [CoverRef.toStorageKey] of its cover; null when Yoin never saw one. */
    val coverKey: String?,
    val year: Int?,
    val counts: AlbumLinkCounts,
    val candidate: AlbumLinkCandidate,
)

@OptIn(ExperimentalCoroutinesApi::class)
class AlbumLinkStore(
    private val dao: AlbumLinkDao,
    private val activeProfileId: StateFlow<String?>,
    /** [profileId]'s disk copy of an album's detail, never the network (YoinRepository.getCachedAlbumFor). */
    private val cachedAlbum: suspend (profileId: String, id: MediaId) -> Album? = { _, _ -> null },
    private val clock: () -> Long = System::currentTimeMillis,
    /** Where [options] decodes the cached details (hundreds of JSON rows for a long-used account). */
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {

    /** The active account's pairs in [provider], live; empty without an account. */
    fun observeEdges(provider: String): Flow<List<AlbumLinkEdge>> = activeProfileId
        .flatMapLatest { profileId ->
            if (profileId.isNullOrBlank()) {
                flowOf(emptyList())
            } else {
                dao.observe(profileId, provider).map { rows -> rows.mapNotNull(AlbumLink::toEdge) }
            }
        }
        .distinctUntilChanged()

    /** Link [album] and [other] (the hint's 链接起来, a pick in 链接到…). */
    suspend fun link(album: MediaId, other: MediaId) = write { profileId ->
        listOf(AlbumLinks.link(album.provider, album.rawId, other.rawId, clock()))
            .takeIf { album.provider == other.provider && album.rawId != other.rawId }
            .orEmpty()
            .map { AlbumLink.of(profileId, it) }
    }

    /** 取消链接: every live link touching [album] becomes removed (the tombstone syncs the unlink). */
    suspend fun unlink(album: MediaId) = write { profileId ->
        val edges = dao.forAccount(profileId, album.provider).mapNotNull(AlbumLink::toEdge)
        AlbumLinks.unlink(edges, AlbumRef(album.provider, album.rawId), clock()).map { AlbumLink.of(profileId, it) }
    }

    /** The hint answered 不是同一张 for [album] and [other]: never suggested again. */
    suspend fun dismiss(album: MediaId, other: MediaId) = write { profileId ->
        listOf(AlbumLinks.dismiss(album.provider, album.rawId, other.rawId, clock()))
            .takeIf { album.provider == other.provider && album.rawId != other.rawId }
            .orEmpty()
            .map { AlbumLink.of(profileId, it) }
    }

    private suspend fun write(rows: suspend (profileId: String) -> List<AlbumLink>) {
        val profileId = activeProfileId.value?.takeIf(String::isNotBlank) ?: return
        val out = rows(profileId)
        if (out.isNotEmpty()) dao.upsert(out)
    }

    /** Every account's live pairs, by account (the ledger counts a linked album once). */
    suspend fun linkedEdgesByProfile(): Map<String, List<AlbumLinkEdge>> =
        dao.allLinked().groupBy({ it.profileId }, { it.toEdge() }).mapValues { (_, edges) -> edges.filterNotNull() }

    /**
     * The active account's albums in [provider] with any record (a note, a score, a review, a play), each named
     * from Yoin's plays, an album note or the album's cached detail (an album none of them names is left out: the
     * picker couldn't show it). The cached detail also gives the release date, track count, length and rating the
     * likely-same rule weighs. Disk only, never the network.
     */
    suspend fun options(provider: String): List<AlbumLinkOption> = withContext(io) { readOptions(provider) }

    private suspend fun readOptions(provider: String): List<AlbumLinkOption> {
        val profileId = activeProfileId.value?.takeIf(String::isNotBlank) ?: return emptyList()
        val acc = LinkedHashMap<String, Acc>()
        fun acc(stored: String?): Acc? {
            val id = stored?.takeIf(String::isNotBlank)?.let { MediaId.storedRawId(provider, it) } ?: return null
            return acc.getOrPut(id) { Acc(id) }
        }
        dao.playedAlbums(profileId, provider).forEach { row ->
            acc(row.albumId)?.apply {
                plays += row.plays
                name = name ?: row.albumName.takeIf(String::isNotBlank)
                artist = artist ?: row.artist.takeIf(String::isNotBlank)
                coverKey = coverKey ?: row.coverArtId?.takeIf(String::isNotBlank)
            }
        }
        dao.notedAlbums(profileId, provider).forEach { row ->
            acc(row.albumId)?.apply {
                notes += row.notes
                name = name ?: row.albumName?.takeIf(String::isNotBlank)
                artist = artist ?: row.artist?.takeIf(String::isNotBlank)
            }
        }
        dao.ratedAlbums(profileId, provider).forEach { row ->
            acc(row.albumId)?.apply {
                if (row.rating > 0f) ratings += 1
                if (!row.review.isNullOrBlank()) notes += 1
            }
        }
        dao.notedSongs(profileId, provider).forEach { row ->
            acc(row.albumId)?.apply {
                notes += 1
                row.title?.takeIf(String::isNotBlank)?.let(titles::add)
            }
        }
        dao.ratedSongs(profileId, provider).forEach { row ->
            acc(row.albumId)?.apply {
                ratings += 1
                row.title?.takeIf(String::isNotBlank)?.let(titles::add)
            }
        }
        return acc.values.take(MAX_OPTIONS).mapNotNull { a ->
            val id = MediaId(provider, a.id)
            val cached = try {
                cachedAlbum(profileId, id)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                null
            }
            val name = a.name ?: cached?.name?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            val artist = a.artist ?: cached?.artist.orEmpty()
            val counts = AlbumLinkCounts(notes = a.notes, ratings = a.ratings, plays = a.plays)
            AlbumLinkOption(
                id = id,
                name = name,
                artist = artist,
                coverKey = a.coverKey ?: CoverRef.toStorageKey(cached?.coverArt),
                year = cached?.year ?: cached?.releaseDate?.year,
                counts = counts,
                candidate = AlbumLinkCandidate(
                    ref = AlbumRef(provider, a.id),
                    copy = cached?.toAlbumCopy()?.copy(name = name, artist = artist.ifBlank { null })
                        ?: AlbumCopy(name, artist.ifBlank { null }, null, null, null, null, null),
                    trackTitles = a.titles.distinct(),
                    records = counts.records,
                ),
            )
        }
    }

    private class Acc(val id: String) {
        var name: String? = null
        var artist: String? = null
        var coverKey: String? = null
        var notes = 0
        var ratings = 0
        var plays = 0
        val titles = ArrayList<String>()
    }

    companion object {
        /** The picker never reads more albums than this (an account with years of notes stays quick). */
        const val MAX_OPTIONS = 600
    }
}

/** What [AlbumLinks] weighs of this album: name, artist, date at its precision, track count, length, marks. */
fun Album.toAlbumCopy(): AlbumCopy = AlbumCopy(
    name = name,
    artist = artist?.takeIf(String::isNotBlank),
    releaseDate = releaseDate?.isoText() ?: year?.takeIf { it > 0 }?.toString(),
    trackCount = listOfNotNull(songCount, tracks.size.takeIf { it > 0 }).maxOrNull(),
    durationSec = durationSec?.takeIf { it > 0 }
        ?: tracks.takeIf { it.isNotEmpty() && it.all { t -> (t.durationSec ?: 0) > 0 } }?.sumOf { it.durationSec ?: 0 },
    rating = contentRating,
    kind = releaseType,
)

/** "2023-10-27", "2023-10" or "2023", at the date's own precision. */
internal fun ReleaseDate.isoText(): String = buildString {
    append(year.toString().padStart(4, '0'))
    month?.let { append('-').append(it.toString().padStart(2, '0')) }
    day?.let { append('-').append(it.toString().padStart(2, '0')) }
}
