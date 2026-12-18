package com.gpo.yoin.desktop.portability

import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.data.MusicLibrary
import com.gpo.yoin.desktop.data.androidAlbumId
import com.gpo.yoin.desktop.data.androidSongId
import com.gpo.yoin.desktop.data.provider
import com.gpo.yoin.shared.portability.memories.AlbumPick
import com.gpo.yoin.shared.portability.memories.AlbumTarget
import com.gpo.yoin.shared.portability.memories.MatchStatus
import com.gpo.yoin.shared.portability.memories.SourceRef
import com.gpo.yoin.shared.portability.memories.TrackPick
import com.gpo.yoin.shared.portability.memories.TrackTarget
import com.gpo.yoin.shared.portability.memories.TransferRules
import com.gpo.yoin.shared.transfer.MatchDecision
import com.gpo.yoin.shared.transfer.MatchTrack
import com.gpo.yoin.shared.transfer.ReviewRow
import com.gpo.yoin.shared.transfer.ReviewStatus
import com.gpo.yoin.shared.transfer.TrackMatcher
import kotlin.coroutines.cancellation.CancellationException

/** A song on the target service as matching sees it: the matcher's fields, and the album it is on there. */
data class CatalogTrack(val track: MatchTrack, val albumProvider: String? = null, val albumId: String? = null) {
    /** `provider:rawId` → its parts. */
    val provider: String get() = track.id.substringBefore(':')
    val rawId: String get() = track.id.substringAfter(':', track.id)

    val target: TrackTarget
        get() = TrackTarget(provider, rawId, track.title, track.artist, if (albumId == null) null else albumProvider ?: provider, albumId)
}

/** An album on the target service. */
data class CatalogAlbum(val provider: String, val id: String, val name: String, val artist: String?) {
    val target: AlbumTarget get() = AlbumTarget(provider, id, name, artist)
}

/**
 * The target account's catalog for a Memories transfer (Android `MemoryCatalog`, iOS `MemoryCatalog`). Failures read
 * as "nothing found". The desktop has no ISRC lookups, so matching goes by title, artist and length only.
 */
interface MemoryCatalog : AutoCloseable {
    suspend fun searchTracks(query: String): List<CatalogTrack>

    suspend fun searchAlbums(query: String): List<CatalogAlbum>

    override fun close() {}
}

/** [MemoryCatalog] over a desktop [MusicLibrary]'s search (closed with it). */
class LibraryMemoryCatalog(private val library: MusicLibrary) : MemoryCatalog {
    override suspend fun searchTracks(query: String): List<CatalogTrack> = quietly {
        library.search(query).songs.map { item ->
            val t = item.track
            val provider = t.source.provider()
            CatalogTrack(
                MatchTrack("$provider:${androidSongId(t.source, t.id)}", t.title, t.artist, t.album, t.durationMs?.let { (it / 1000).toInt() }, null),
                albumProvider = provider,
                albumId = item.albumId?.takeIf(String::isNotBlank)?.let { androidAlbumId(t.source, it) },
            )
        }
    }

    override suspend fun searchAlbums(query: String): List<CatalogAlbum> = quietly {
        library.search(query).albums.filter { it.kind == ItemKind.ALBUM }.map { a ->
            CatalogAlbum(a.source.provider(), androidAlbumId(a.source, a.id), a.title, a.subtitle?.takeIf(String::isNotBlank))
        }
    }

    override fun close() = library.close()

    private inline fun <T> quietly(block: () -> List<T>): List<T> = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        emptyList()
    }
}

/** Where one source song goes, after matching and the review. */
data class TransferTrackMatch(
    val source: SourceRef,
    /** What the source knows (title, artist, album, length); null when nothing. */
    val sourceTrack: MatchTrack?,
    val status: MatchStatus,
    val candidates: List<CatalogTrack>,
    val chosen: CatalogTrack?,
    /** From an earlier run's ledger (copied without asking again). */
    val reused: Boolean = false,
)

data class TransferAlbumMatch(
    val source: SourceRef,
    val status: MatchStatus,
    val candidates: List<CatalogAlbum>,
    val chosen: CatalogAlbum?,
)

/**
 * Android `MemoryTransfer`'s matching (as iOS `TransferMatching` ports it): every song that needs a counterpart is
 * looked up on the target (title + artist + length through the shared [TrackMatcher], then the title alone), every
 * album from the target album most of its matched songs are on, else by an album search. What is copied where is
 * :shared's ([DesktopPortability.runTransfer]).
 */
object TransferMatching {
    private val maxCandidates = TransferRules.MAX_CANDIDATES

    suspend fun match(
        draft: TransferDraft,
        catalog: MemoryCatalog?,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): Pair<List<TransferTrackMatch>, List<TransferAlbumMatch>> {
        val total = draft.tracksToMatch.size + draft.albumsToMatch.size
        var done = 0
        val searches = HashMap<String, List<CatalogTrack>>()
        suspend fun search(query: String): List<CatalogTrack> = searches.getOrPut(query) { catalog?.searchTracks(query).orEmpty() }

        val tracks = ArrayList<TransferTrackMatch>()
        for (wanted in draft.tracksToMatch) {
            val ref = wanted.source
            val source = wanted.title?.takeIf(String::isNotBlank)?.let {
                MatchTrack("${ref.provider}:${ref.id}", it, wanted.artist, wanted.album, wanted.durationSec, null)
            }
            if (catalog == null || source == null) {
                tracks += TransferTrackMatch(ref, source, MatchStatus.Unmatched, emptyList(), null)
            } else {
                var known: Map<String, CatalogTrack> = emptyMap()
                var decision: MatchDecision = MatchDecision.NotFound
                val query = TrackMatcher.searchQuery(source)
                if (query != null) {
                    val found = search(query)
                    known = found.associateBy { it.track.id }
                    decision = TrackMatcher.choose(source, found.map(CatalogTrack::track))
                }
                val titleOnly = TrackMatcher.titleQuery(source)
                if (decision is MatchDecision.NotFound && titleOnly != null && titleOnly != query) {
                    val found = search(titleOnly)
                    known = found.associateBy { it.track.id }
                    decision = TrackMatcher.choose(source, found.map(CatalogTrack::track))
                }
                tracks += when (val d = decision) {
                    is MatchDecision.Matched -> {
                        val chosen = known[d.track.id] ?: CatalogTrack(d.track)
                        TransferTrackMatch(ref, source, MatchStatus.Matched, listOf(chosen), chosen)
                    }
                    is MatchDecision.Ambiguous -> if (d.candidates.isEmpty()) {
                        TransferTrackMatch(ref, source, MatchStatus.Unmatched, emptyList(), null)
                    } else {
                        TransferTrackMatch(ref, source, MatchStatus.Uncertain, d.candidates.take(maxCandidates).map { known[it.id] ?: CatalogTrack(it) }, null)
                    }
                    MatchDecision.NotFound -> TransferTrackMatch(ref, source, MatchStatus.Unmatched, emptyList(), null)
                }
            }
            onProgress(++done, total)
        }
        val albums = ArrayList<TransferAlbumMatch>()
        for (wanted in draft.albumsToMatch) {
            albums += matchAlbum(wanted, tracks, draft.tracksToMatch, catalog)
            onProgress(++done, total)
        }
        return (tracks + reusedTracks(draft)) to albums
    }

    /** The songs an earlier run matched or picked (the ledger), as review rows that are already checked. */
    fun reusedTracks(draft: TransferDraft): List<TransferTrackMatch> = draft.reusedTracks.mapNotNull { pick ->
        val to = pick.chosen ?: return@mapNotNull null
        val facts = draft.items.trackFacts[pick.source]
        val source = facts?.let { MatchTrack("${pick.source.provider}:${pick.source.id}", it.title, it.artist, it.album, it.durationSec, null) }
        val chosen = CatalogTrack(MatchTrack("${to.provider}:${to.id}", facts?.title, facts?.artist, null, facts?.durationSec, null))
        TransferTrackMatch(pick.source, source, pick.status, listOf(chosen), chosen, reused = true)
    }

    /** Android `MemoryTransfer.matchAlbum`: the target album most of its matched songs are on, else an album search. */
    suspend fun matchAlbum(
        wanted: AlbumToMatch,
        tracks: List<TransferTrackMatch>,
        songs: List<TrackToMatch>,
        catalog: MemoryCatalog?,
    ): TransferAlbumMatch {
        val ref = wanted.source
        val sourceAlbumOf = songs.associate { it.source to it.albumId }
        // 1. Votes: where its matched songs are on the target.
        val votes = LinkedHashMap<Pair<String, String>, Pair<CatalogAlbum, Int>>()
        for (match in tracks) {
            if (match.status != MatchStatus.Matched && match.status != MatchStatus.Picked) continue
            val chosen = match.chosen ?: continue
            val albumId = chosen.albumId ?: continue
            if (match.source.provider != ref.provider || sourceAlbumOf[match.source] != ref.id) continue
            val album = CatalogAlbum(chosen.albumProvider ?: chosen.provider, albumId, chosen.track.album.orEmpty(), chosen.track.artist)
            val key = album.provider to album.id
            votes[key] = album to ((votes[key]?.second ?: 0) + 1)
        }
        val top = votes.values.maxOfOrNull { it.second }
        if (top != null) {
            val leaders = votes.values.filter { it.second == top }.map { it.first }
            val candidates = leaders.take(maxCandidates)
            return if (leaders.size == 1) {
                TransferAlbumMatch(ref, MatchStatus.Matched, candidates, candidates[0])
            } else {
                TransferAlbumMatch(ref, MatchStatus.Uncertain, candidates, null)
            }
        }
        // 2. Album search.
        val name = wanted.name?.takeIf(String::isNotBlank)
        if (catalog == null || name == null) return TransferAlbumMatch(ref, MatchStatus.Unmatched, emptyList(), null)
        val scored = catalog.searchAlbums(TrackMatcher.albumQuery(name, wanted.artist))
            .map { it to albumScore(name, wanted.artist, it) }
            .filter { it.second > 0 }
            .sortedByDescending { it.second }
        val best = scored.firstOrNull() ?: return TransferAlbumMatch(ref, MatchStatus.Unmatched, emptyList(), null)
        if (best.second >= TrackMatcher.MATCH_SCORE && TrackMatcher.sameVersion(name, best.first.name)) {
            return TransferAlbumMatch(ref, MatchStatus.Matched, listOf(best.first), best.first)
        }
        if (best.second >= TrackMatcher.AMBIGUOUS_SCORE) {
            val close = scored.takeWhile { it.second >= TrackMatcher.AMBIGUOUS_SCORE }.map { it.first }.take(maxCandidates)
            return TransferAlbumMatch(ref, MatchStatus.Uncertain, close, null)
        }
        return TransferAlbumMatch(ref, MatchStatus.Unmatched, emptyList(), null)
    }

    /** Android `albumScore`: title 0.6, credit 0.4 (0.6 when either side names no artist); floors 0.6 / 0.5. */
    fun albumScore(name: String, artist: String?, candidate: CatalogAlbum): Double {
        val title = TrackMatcher.titleSimilarity(name, candidate.name)
        if (title < 0.6) return 0.0
        val credit = if (!artist.isNullOrEmpty() && !candidate.artist.isNullOrEmpty()) TrackMatcher.artistSimilarity(artist, candidate.artist) else 0.6
        if (credit < 0.5) return 0.0
        return 0.6 * title + 0.4 * credit
    }

    /**
     * The review's rows (Android `reviewRowsOf`): matched checked, unsure unchecked with its candidates, not found empty.
     * Positions index into [tracks].
     */
    fun reviewRows(tracks: List<TransferTrackMatch>): List<ReviewRow> = tracks.mapIndexed { i, match ->
        val candidates = match.candidates.map { it.track }
        when (match.status) {
            MatchStatus.Matched, MatchStatus.Picked, MatchStatus.Direct -> {
                val shown = match.chosen?.let { listOf(it.track) } ?: candidates.take(1)
                ReviewRow(i, if (match.status == MatchStatus.Picked) ReviewStatus.Picked else ReviewStatus.Matched, shown, 0, match.chosen != null || candidates.isNotEmpty())
            }
            MatchStatus.Uncertain -> ReviewRow(i, ReviewStatus.Uncertain, candidates, 0, false)
            MatchStatus.Unmatched -> ReviewRow(i, ReviewStatus.NotFound, emptyList(), 0, false)
        }
    }

    /**
     * The picks the copy takes, with the review's decisions (Android `applyReview` + `execute`): a checked row takes its
     * chosen candidate (Picked when that isn't what matching settled on), an unchecked one copies nothing and is retried
     * next time.
     */
    fun trackPicks(tracks: List<TransferTrackMatch>, rows: List<ReviewRow>): List<TrackPick> {
        val byPosition = rows.associateBy { it.position }
        return tracks.mapIndexed { i, match ->
            val settled = match.status == MatchStatus.Matched || match.status == MatchStatus.Picked
            val row = byPosition[i] ?: return@mapIndexed TrackPick(match.source, match.status, if (settled) match.chosen?.target else null)
            val choice = row.choice
            if (row.checked && choice != null) {
                val chosen = match.chosen
                if (settled && chosen != null && chosen.track.id == choice.id) return@mapIndexed TrackPick(match.source, match.status, chosen.target)
                val picked = match.candidates.firstOrNull { it.track.id == choice.id } ?: CatalogTrack(choice)
                return@mapIndexed TrackPick(match.source, MatchStatus.Picked, picked.target)
            }
            val status = if (match.chosen != null) (if (match.candidates.isEmpty()) MatchStatus.Unmatched else MatchStatus.Uncertain) else match.status
            TrackPick(match.source, if (status == MatchStatus.Matched || status == MatchStatus.Picked) MatchStatus.Uncertain else status, null)
        }
    }

    /** The albums' picks: matched ones with their album, the rest retried next time; earlier runs' as they were. */
    fun albumPicks(albums: List<TransferAlbumMatch>, draft: TransferDraft): List<AlbumPick> =
        albums.map { AlbumPick(it.source, it.status, it.chosen?.target) } + draft.reusedAlbums
}
