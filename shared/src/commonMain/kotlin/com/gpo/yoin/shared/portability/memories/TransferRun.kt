package com.gpo.yoin.shared.portability.memories

import com.gpo.yoin.shared.notes.MentionKind
import com.gpo.yoin.shared.transfer.MatchDecision
import com.gpo.yoin.shared.transfer.MatchTrack
import com.gpo.yoin.shared.transfer.TrackMatcher
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

enum class LeftKind { Track, Album }

/**
 * A song or album whose Memories stay in the source account: [Uncertain][MatchStatus.Uncertain] with up to three
 * [choices] to pick from, or [Unmatched][MatchStatus.Unmatched].
 */
data class LeftItem(
    val kind: LeftKind,
    val ref: SourceRef,
    val status: MatchStatus,
    val title: String?,
    val artist: String?,
    val durationSec: Int? = null,
    val choices: List<LeftChoice> = emptyList(),
)

/** One offer for a [LeftItem]; an album's [title] is its name. */
data class LeftChoice(
    val ref: TargetRef,
    val title: String?,
    val artist: String?,
    val album: String? = null,
    val albumId: String? = null,
    val durationSec: Int? = null,
)

/**
 * Where a run is, in Memories (notes, scores, reviews, titles: what a person wrote; the AI's words and the track to
 * album links go along uncounted). [moved] + [unsure] + [notFound] of [total] are settled.
 */
data class TransferProgress(
    val total: Int,
    val moved: Int,
    val unsure: Int = 0,
    val notFound: Int = 0,
    val left: List<LeftItem> = emptyList(),
    /** Why the run is resting, when it is ([PauseReason.Limited] or [PauseReason.Offline]); it goes on by itself. */
    val waiting: PauseReason? = null,
) {
    val done: Int get() = moved + unsure + notFound

    /** What stays in the source account. */
    val stays: Int get() = total - moved
}

/** The target account as a run writes it: each call is one transaction, kept in the ledger as soon as it is done. */
interface TransferSink {
    /** Copies [items] where [tracks] / [albums] say and stores [settled] with them; the ledger entries stored. */
    suspend fun write(
        items: MemoryItems,
        tracks: List<TrackPick>,
        albums: List<AlbumPick>,
        ledger: Map<String, String>,
        mentions: TransferMentions,
        settled: Map<String, String>,
    ): Map<String, String>

    /** [MemoryTransferApplier.relink] over [items]; the ledger entries stored. */
    suspend fun relink(items: MemoryItems, ledger: Map<String, String>, mentions: TransferMentions): Map<String, String>

    /** The album the target account knows [track] to be on (a track to album link), if any. */
    suspend fun albumOf(track: TargetRef): String?
}

/**
 * One 转移 Memories run (YOI-248), written in portions: [BATCH] songs are matched, what is sure is copied at once,
 * then the next; then albums, then the links in the notes. What isn't sure or isn't found stays where it is and is
 * reported as [TransferProgress.left]; nothing waits for a person. Copy, never move: the source is only read.
 *
 * Interrupted at any point, a new run with the stored ledger goes on where this one was. A service's limit is
 * waited out ([TransferPause]); only when that takes too long does the run stop ([TransferStopped]).
 *
 * Not for several threads: run it on one (its questions to the services run side by side all the same).
 *
 * @param sourceKey the source account's key as every device knows it ([TransferMentions]).
 * @param seen what an interrupted run already looked for without success: not asked again.
 */
class TransferRun(
    private val source: TransferAccount,
    private val target: TransferAccount,
    private val items: MemoryItems,
    private val sourceKey: String?,
    ledger: Map<String, String>,
    private val catalog: TransferCatalog,
    private val sink: TransferSink,
    private val clock: () -> Long,
    seen: List<LeftItem> = emptyList(),
    private val onProgress: suspend (TransferProgress) -> Unit = {},
) {
    private val ledger = LinkedHashMap(ledger)
    private val left = LinkedHashMap<Pair<LeftKind, SourceRef>, LeftItem>().apply { seen.forEach { put(it.kind to it.ref, it) } }

    private val tracks = HashMap<SourceRef, TargetRef>()
    private val albums = HashMap<SourceRef, TargetRef>()
    private val artists = HashMap<SourceRef, TargetRef>()

    /** What this run's matches were, by song: the album votes and the artists' ids come from them. */
    private val found = HashMap<SourceRef, CatalogTrack>()
    private val described = HashMap<SourceRef, CatalogTrack?>()

    private val mentioned = TransferMentions.toMatch(items, source, target, sourceKey)
    private val mentionedTracks = mentioned.filter { it.kind == MentionKind.Track }.associateBy { it.ref }
    private val mentionedAlbums = mentioned.filter { it.kind == MentionKind.Album }.associateBy { it.ref }
    private val linkedAlbums = HashMap<SourceRef, String>().apply {
        items.trackAlbumLinks.forEach { link -> if (link.track !in this) put(link.track, link.albumId) }
    }
    private val noteNames = HashMap<SourceRef, SourceNote>().apply {
        items.songNotes.forEach { note -> if (note.title.isNotBlank() && note.track !in this) put(note.track, note) }
    }
    private val playedAlbums = HashMap<SourceRef, Pair<String, String?>>().apply {
        items.trackFacts.forEach { (ref, facts) ->
            val id = facts.albumId?.let { TransferRules.storedRawId(ref.provider, it) } ?: return@forEach
            val name = facts.album?.takeIf(String::isNotBlank) ?: return@forEach
            val album = SourceRef(ref.provider, id)
            if (album !in this) put(album, name to facts.artist)
        }
    }
    private val asking = Semaphore(PARALLEL)
    private val rest = Rest()

    private val mentions = TransferMentions(source, target, sourceKey, tracks::get, albums::get, artists::get)

    /** Runs to the end. @throws TransferStopped when a service can't be asked for too long. */
    suspend fun run(): TransferProgress {
        recall()
        report()
        copyDirect()
        moveSongs()
        matchMentionedTracks()
        moveAlbums()
        matchArtists()
        finish()
        return progress().also { onProgress(it) }
    }

    /**
     * The person picked [picks] among the unsure ones: their Memories are copied now, and links to them follow.
     */
    suspend fun settle(picks: Map<LeftItem, LeftChoice>): TransferProgress {
        recall()
        val songs = picks.filterKeys { it.kind == LeftKind.Track }
        val records = picks.filterKeys { it.kind == LeftKind.Album }
        songs.forEach { (item, choice) -> tracks[item.ref] = choice.ref }
        records.forEach { (item, choice) -> albums[item.ref] = choice.ref }
        write(
            part(songs.keys.mapTo(HashSet()) { it.ref }, records.keys.mapTo(HashSet()) { it.ref }),
            songs.map { (item, choice) -> trackPick(item.ref, MatchStatus.Picked, choice.toTrack()) },
            records.map { (item, choice) ->
                AlbumPick(
                    item.ref,
                    MatchStatus.Picked,
                    AlbumTarget(choice.ref.provider, choice.ref.id, choice.title.orEmpty(), choice.artist),
                )
            },
        )
        picks.keys.forEach { left.remove(it.kind to it.ref) }
        finish()
        return progress().also { onProgress(it) }
    }

    // ------------------------------------------------------------------ steps

    /** What earlier runs found, from the ledger. */
    private fun recall() {
        fun target(value: String): TargetRef? =
            if (value.startsWith(TransferLedger.MATCHED) || value.startsWith(TransferLedger.CHOSEN)) {
                TransferRules.parseTarget(value.substringAfter('|'))
            } else {
                null
            }
        for ((key, value) in ledger) {
            val to = target(value) ?: continue
            val kind = key.substringBefore(':')
            val ref = TransferRules.parseTarget(key.substringAfter(':'))?.let { SourceRef(it.provider, it.id) } ?: continue
            when (kind) {
                "track" -> tracks[ref] = to
                "album" -> albums[ref] = to
                "artist" -> artists[ref] = to
            }
        }
    }

    private fun pending(): MemoryItems = TransferRules.pendingItems(items, ledger)

    private fun direct(ref: SourceRef) = TransferRules.compatible(source, target, ref)

    /** What needs no matching: the ids mean the same there. */
    private suspend fun copyDirect() {
        val pending = pending()
        pending.songRefs().filter(::direct).chunked(DIRECT_BATCH).forEach { refs ->
            write(part(refs.toHashSet(), emptySet()), emptyList(), emptyList())
            report()
        }
        pending.albums.filter(::direct).chunked(DIRECT_BATCH).forEach { refs ->
            write(part(emptySet(), refs.toHashSet()), emptyList(), emptyList())
            report()
        }
    }

    /** Songs with a note or a score, the latest written first. */
    private suspend fun moveSongs() {
        val pending = pending()
        val latest = HashMap<SourceRef, Long>()
        pending.songNotes.forEach { latest[it.track] = maxOf(latest[it.track] ?: 0L, it.updatedAt) }
        pending.trackRatings.forEach { latest[it.track] = maxOf(latest[it.track] ?: 0L, it.updatedAt) }
        val refs = pending.songRefs()
            .filter { !direct(it) && (LeftKind.Track to it) !in left }
            .sortedByDescending { latest[it] ?: 0L }
        refs.chunked(BATCH).forEach { batch ->
            val picks = matchTracks(batch)
            write(part(batch.toHashSet(), emptySet()), picks, emptyList())
            report()
        }
    }

    /** Songs only mentioned in notes: matched so the links can follow, nothing else is written for them. */
    private suspend fun matchMentionedTracks() {
        val refs = mentionedTracks.keys.filter { it !in tracks && (LeftKind.Track to it) !in left }
        refs.chunked(BATCH).forEach { batch -> keep(matchTracks(batch, offer = false)) }
    }

    private suspend fun moveAlbums() {
        val pending = pending()
        val placing = items.songRefs().filter(::direct).mapNotNull { song -> linkedAlbums[song]?.let { SourceRef(song.provider, it) } }
        // Albums only mentioned (or only placing a song) first, so the last portion written is somebody's Memories.
        val written = pending.writtenAlbums()
        val own = written.filterNot(::direct)
        val only = (mentionedAlbums.keys + placing).filter { !direct(it) && it !in written }.toSet()
        val votes = albumVotes()
        only.filter { it !in albums }.chunked(BATCH).forEach { batch -> keep(emptyList(), matchAlbums(batch, votes, offer = false)) }
        // An album with nothing but the AI's words goes along when its songs say where; nobody is asked for it.
        pending.albums.filter { !direct(it) && it !in written && it !in only && it !in albums }.forEach { ref ->
            sureVote(albumNameOf(ref)?.first, votes[ref].orEmpty())?.let { albums[ref] = it.album }
        }
        own.filter { (LeftKind.Album to it) !in left }.chunked(BATCH).forEach { batch ->
            val picks = matchAlbums(batch, votes)
            write(part(emptySet(), batch.toHashSet()), emptyList(), picks)
            report()
        }
    }

    private suspend fun matchArtists() {
        val refs = mentioned.filter { it.kind == MentionKind.Artist && it.ref !in artists }
        if (refs.isEmpty()) return
        val byName = artistsOfMatchedSongs()
        each(refs) { item ->
            val name = TrackMatcher.normalizeArtist(item.title)
            val to = byName[name]
                ?: ask(emptyList()) { catalog.searchArtists(item.title) }
                    .filter { TrackMatcher.normalizeArtist(it.name) == name }
                    .distinctBy { it.ref }
                    // Two artists of one name: a link to the wrong one is worse than one to the old account.
                    .singleOrNull()?.ref
            item to to
        }.forEach { (item, to) -> if (to != null) artists[item.ref] = to }
        sinkOnly(refs.associate { TransferRules.artistKey(it.ref) to TransferRules.ledgerValue(MatchStatus.Matched, artists[it.ref]) })
    }

    /** What goes along at the end (track to album links, titles of other Memories), and the links in the notes. */
    private suspend fun finish() {
        val pending = pending()
        val memorable = items.songRefs()
        fun goes(type: String, provider: String, id: String): Boolean {
            val ref = SourceRef(provider, id)
            return direct(ref) || (type == TransferRules.ENTITY_ALBUM && ref in albums)
        }
        write(
            MemoryItems(
                memoryTitles = pending.memoryTitles.filter { goes(it.entityType, it.provider, it.entityId) },
                memoryCopies = pending.memoryCopies.filter { goes(it.entityType, it.provider, it.entityId) },
                trackAlbumLinks = pending.trackAlbumLinks.filter { it.track in memorable && (direct(it.track) || it.track in tracks) },
            ),
            tracks.map { (ref, to) ->
                TrackPick(ref, statusOf(TransferRules.trackKey(ref)), TrackTarget(to.provider, to.id, null, null, null, null))
            },
            albums.map { (ref, to) -> AlbumPick(ref, statusOf(TransferRules.albumKey(ref)), AlbumTarget(to.provider, to.id, "", null)) },
        )
        ledger += sink.relink(items, ledger, mentions)
    }

    // ------------------------------------------------------------------ songs

    private suspend fun matchTracks(refs: List<SourceRef>, offer: Boolean = true): List<TrackPick> {
        val out = HashMap<SourceRef, TrackPick>()
        refs.forEach { ref -> tracks[ref]?.let { out[ref] = TrackPick(ref, statusOf(TransferRules.trackKey(ref)), reused(it)) } }
        val open = refs.filter { it !in out }
        // Nothing here names the song: ask its own service.
        each(open.filter { nameOf(it) == null && it !in described }) { ref -> ref to describe(ref) }
        val sources = open.associateWith(::matchTrackOf)
        val decided = HashMap<SourceRef, MatchDecision>()
        val seen = HashMap<String, CatalogTrack>()

        fun decide(ref: SourceRef, decision: MatchDecision) {
            val before = decided[ref]
            if (before == null || before == MatchDecision.NotFound || decision is MatchDecision.Matched) decided[ref] = decision
        }

        suspend fun byIsrc(asked: List<SourceRef>) {
            val codes = asked.mapNotNull { ref -> sources[ref]?.isrc ?: described[ref]?.isrc }.distinct()
            if (codes.isEmpty()) return
            val answers = codes.chunked(ISRC_BATCH).flatMap { chunk -> ask(emptyMap()) { catalog.tracksByIsrc(chunk) }.entries }
                .associate { it.key.uppercase() to it.value }
            for (ref in asked) {
                val code = sources[ref]?.isrc ?: described[ref]?.isrc ?: continue
                val candidates = answers[code.uppercase()].orEmpty()
                candidates.forEach { seen[it.ref.toString()] = it }
                val song = sources[ref] ?: continue
                decide(ref, TrackMatcher.chooseByIsrc(song, candidates.map(::candidate)))
            }
        }

        // 1. The same recording by its ISRC, where one is known already; 2. a search by title and artist.
        byIsrc(open.filter { sources[it]?.isrc != null })
        each(open.filter { sources[it] != null && decided[it] !is MatchDecision.Matched }) { ref ->
            val song = sources.getValue(ref)!!
            val query = TrackMatcher.searchQuery(song)
            val answers = ArrayList<CatalogTrack>()
            suspend fun search(words: String): MatchDecision {
                val songs = ask(emptyList()) { catalog.searchTracks(words) }
                answers += songs
                // Of equals, the one on the same album: that places the song right too.
                return onlySure(song, TrackMatcher.choose(song, songs.sortedByDescending { sameAlbumName(song.album, it.album) }.map(::candidate)))
            }
            var decision = query?.let { search(it) } ?: MatchDecision.NotFound
            val titleOnly = TrackMatcher.titleQuery(song)
            if (decision == MatchDecision.NotFound && titleOnly != null && titleOnly != query) decision = search(titleOnly)
            Triple(ref, decision, answers)
        }.forEach { (ref, decision, answers) ->
            answers.forEach { seen[it.ref.toString()] = it }
            decide(ref, decision)
        }
        // 3. Still not sure: ask the source for the ISRC (only now, so a large library isn't one lookup per song).
        val unsure = open.filter { decided[it] !is MatchDecision.Matched && sources[it] != null && it !in described }
        each(unsure) { ref -> ref to describe(ref) }
        byIsrc(unsure.filter { described[it]?.isrc != null })

        for (ref in open) {
            val song = sources[ref]
            val decision = decided[ref] ?: MatchDecision.NotFound
            when {
                decision is MatchDecision.Matched -> {
                    val to = seen.getValue(decision.track.id)
                    tracks[ref] = to.ref
                    found[ref] = to
                    out[ref] = trackPick(ref, MatchStatus.Matched, to)
                }
                else -> {
                    val offers = (decision as? MatchDecision.Ambiguous)?.candidates.orEmpty().mapNotNull { seen[it.id] }
                    val status = if (offers.isEmpty()) MatchStatus.Unmatched else MatchStatus.Uncertain
                    out[ref] = TrackPick(ref, status, null)
                    if (offer) {
                        left[LeftKind.Track to ref] = LeftItem(
                            LeftKind.Track,
                            ref,
                            status,
                            song?.title,
                            song?.artist,
                            song?.durationSec,
                            offers.take(TransferRules.MAX_CANDIDATES).map { it.toChoice() },
                        )
                    }
                }
            }
        }
        return refs.map(out::getValue)
    }

    private suspend fun describe(ref: SourceRef): CatalogTrack? {
        if (ref in described) return described[ref]
        return askSource { catalog.describeTrack(ref) }.also { described[ref] = it }
    }

    /** The names known here for a song: Yoin's plays, the note on it, the mention of it. */
    private fun nameOf(ref: SourceRef): MatchTrack? {
        val facts = items.trackFacts[ref]
        val note = noteNames[ref]
        val mention = mentionedTracks[ref]
        val title = facts?.title?.takeIf(String::isNotBlank) ?: note?.title ?: mention?.title?.takeIf(String::isNotBlank) ?: return null
        return MatchTrack(
            id = ref.toString(),
            title = title,
            artist = facts?.artist?.takeIf(String::isNotBlank) ?: note?.artist?.takeIf(String::isNotBlank) ?: mention?.artist,
            album = facts?.album ?: mention?.album,
            durationSec = facts?.durationSec,
            isrc = null,
        )
    }

    private fun matchTrackOf(ref: SourceRef): MatchTrack? {
        val known = nameOf(ref)
        val own = described[ref] ?: return known
        return MatchTrack(
            id = ref.toString(),
            title = known?.title ?: own.title?.takeIf(String::isNotBlank) ?: return null,
            artist = known?.artist ?: own.artist,
            album = known?.album ?: own.album,
            durationSec = known?.durationSec ?: own.durationSec,
            isrc = own.isrc,
        )
    }

    // ------------------------------------------------------------------ albums

    private class Vote(val album: TargetRef, var songs: Int, var name: String?, var artist: String?)

    /** For each source album, the target albums its matched songs are on, most songs first. */
    private suspend fun albumVotes(): Map<SourceRef, List<Vote>> {
        val votes = HashMap<SourceRef, LinkedHashMap<TargetRef, Vote>>()
        for ((ref, to) in tracks) {
            val albumId = linkedAlbums[ref] ?: items.trackFacts[ref]?.albumId ?: described[ref]?.albumId ?: continue
            val song = found[ref]
            val targetAlbum = TransferRules.targetOf(to.provider, song?.albumId ?: sink.albumOf(to) ?: continue) ?: continue
            val vote = votes.getOrPut(SourceRef(ref.provider, TransferRules.storedRawId(ref.provider, albumId))) { LinkedHashMap() }
                .getOrPut(targetAlbum) { Vote(targetAlbum, 0, null, null) }
            vote.songs++
            vote.name = vote.name ?: song?.album
            vote.artist = vote.artist ?: song?.artist
        }
        return votes.mapValues { (_, byAlbum) -> byAlbum.values.sortedByDescending { it.songs } }
    }

    private suspend fun matchAlbums(
        refs: List<SourceRef>,
        votes: Map<SourceRef, List<Vote>>,
        offer: Boolean = true,
    ): List<AlbumPick> = each(refs) { ref -> matchAlbum(ref, votes[ref].orEmpty()) }.map { (ref, match) ->
        val to = match.chosen
        if (to != null) {
            albums[ref] = to.ref
        } else if (offer) {
            left[LeftKind.Album to ref] = LeftItem(
                LeftKind.Album,
                ref,
                match.status,
                match.name,
                match.artist,
                choices = match.offers.take(TransferRules.MAX_CANDIDATES).map { LeftChoice(it.ref, it.name, it.artist) },
            )
        }
        AlbumPick(ref, match.status, to)
    }

    private class AlbumFound(
        val status: MatchStatus,
        val chosen: AlbumTarget?,
        val name: String?,
        val artist: String?,
        val offers: List<CatalogAlbum> = emptyList(),
    )

    private suspend fun matchAlbum(ref: SourceRef, votes: List<Vote>): Pair<SourceRef, AlbumFound> {
        albums[ref]?.let { to ->
            return ref to AlbumFound(statusOf(TransferRules.albumKey(ref)), AlbumTarget(to.provider, to.id, "", null), null, null)
        }
        val known = albumNameOf(ref) ?: askSource { catalog.describeAlbum(ref) }?.let { it.name to it.artist }
        val name = known?.first?.takeIf(String::isNotBlank)
        val artist = known?.second?.takeIf(String::isNotBlank)
        fun voted(vote: Vote) = AlbumFound(
            MatchStatus.Matched,
            AlbumTarget(vote.album.provider, vote.album.id, vote.name.orEmpty(), vote.artist),
            name,
            artist,
        )

        // 1. The album most of its matched songs are on, when it has the same name.
        val leaders = votes.takeWhile { it.songs == votes.first().songs }
        leaders.firstOrNull { sameAlbumName(name, it.name) }?.let { return ref to voted(it) }

        // 2. A search by its name and artist.
        val scored = if (name == null) {
            emptyList()
        } else {
            ask(emptyList()) { catalog.searchAlbums(TrackMatcher.albumQuery(name, artist)) }
                .map { it to albumScore(name, artist, it) }
                .filter { it.second >= TrackMatcher.AMBIGUOUS_SCORE }
                .sortedByDescending { it.second }
        }
        val best = scored.firstOrNull()
        if (best != null && best.second >= TrackMatcher.MATCH_SCORE && TrackMatcher.sameVersion(name, best.first.name) && sameTitle(name, best.first.name)) {
            return ref to AlbumFound(
                MatchStatus.Matched,
                AlbumTarget(best.first.ref.provider, best.first.ref.id, best.first.name, best.first.artist),
                name,
                artist,
            )
        }

        // 3. Another name there (「范特西」 and Fantasy), but several of its songs are on it.
        sureVote(name, votes)?.let { return ref to voted(it) }

        val offered = leaders.map { CatalogAlbum(it.album, it.name.orEmpty(), it.artist) }.filter { it.name.isNotBlank() }
        val offers = (offered + scored.map { it.first }).distinctBy { it.ref }
        return ref to AlbumFound(if (offers.isEmpty()) MatchStatus.Unmatched else MatchStatus.Uncertain, null, name, artist, offers)
    }

    /** The names known here for an album: Yoin's plays and album notes, the mention of it, one of its songs. */
    private fun albumNameOf(ref: SourceRef): Pair<String, String?>? =
        items.albumFacts[ref]?.takeIf { it.name.isNotBlank() }?.let { it.name to it.artist }
            ?: mentionedAlbums[ref]?.let { it.title to it.artist }
            ?: playedAlbums[ref]

    /** The one album ahead in [votes], when that settles it: several songs, or the same name. */
    private fun sureVote(name: String?, votes: List<Vote>): Vote? {
        val leaders = votes.takeWhile { it.songs == votes.first().songs }
        return leaders.singleOrNull()?.takeIf { it.songs >= SURE_VOTES } ?: leaders.firstOrNull { sameAlbumName(name, it.name) }
    }

    /**
     * A search's match, or an offer when its title isn't quite the song's: nobody looks at a match before it is
     * copied, and "No. 5" is close to "No. 6". A length that fits settles it, unless the numbers differ.
     */
    private fun onlySure(song: MatchTrack, decision: MatchDecision): MatchDecision {
        val to = (decision as? MatchDecision.Matched)?.track ?: return decision
        val timed = (song.durationSec ?: 0) > 0 && (to.durationSec ?: 0) > 0
        val sure = sameTitle(song.title, to.title) || (timed && numbersIn(song.title) == numbersIn(to.title))
        return if (sure) decision else MatchDecision.Ambiguous(listOf(to))
    }

    private fun sameTitle(a: String?, b: String?): Boolean =
        TrackMatcher.normalizeTitle(a.orEmpty()).replace(" ", "") == TrackMatcher.normalizeTitle(b.orEmpty()).replace(" ", "")

    private fun numbersIn(title: String?): List<String> =
        Regex("\\d+").findAll(TrackMatcher.normalizeTitle(title.orEmpty())).map { it.value }.toList()

    private fun sameAlbumName(a: String?, b: String?): Boolean =
        !a.isNullOrBlank() && !b.isNullOrBlank() && TrackMatcher.sameVersion(a, b) &&
            TrackMatcher.titleSimilarity(a, b) >= TrackMatcher.MATCH_SCORE

    private fun albumScore(name: String, artist: String?, candidate: CatalogAlbum): Double {
        val title = TrackMatcher.titleSimilarity(name, candidate.name)
        if (title < 0.6) return 0.0
        val credit = if (artist.isNullOrBlank() || candidate.artist.isNullOrBlank()) {
            0.6
        } else {
            TrackMatcher.artistSimilarity(artist, candidate.artist)
        }
        if (credit < 0.5) return 0.0
        return 0.6 * title + 0.4 * credit
    }

    // ------------------------------------------------------------------ artists

    /**
     * Source artist name → the target's artist, from the matched songs: both credits name one artist, or lead with
     * the same one. Works across scripts too (「周杰伦」 and Jay Chou on the same song). Two answers: none.
     */
    private fun artistsOfMatchedSongs(): Map<String, TargetRef> {
        val out = HashMap<String, MutableSet<TargetRef>>()
        for ((ref, to) in found) {
            val id = to.artistId ?: continue
            val credit = matchTrackOf(ref)?.artist ?: continue
            val theirs = TrackMatcher.splitArtists(to.artist.orEmpty())
            val ours = TrackMatcher.splitArtists(credit)
            val lead = TrackMatcher.normalizeArtist(ours.firstOrNull() ?: continue)
            val sameLead = theirs.firstOrNull()?.let(TrackMatcher::normalizeArtist) == lead
            val target = TransferRules.targetOf(to.ref.provider, TransferRules.storedRawId(to.ref.provider, id)) ?: continue
            if (sameLead || (ours.size == 1 && theirs.size == 1)) out.getOrPut(lead) { LinkedHashSet() } += target
            // A name with a comma or an "&" in it is one artist all the same.
            val whole = TrackMatcher.normalizeArtist(credit)
            if (whole != lead && whole == TrackMatcher.normalizeArtist(to.artist.orEmpty())) out.getOrPut(whole) { LinkedHashSet() } += target
        }
        return out.mapNotNull { (name, ids) -> ids.singleOrNull()?.let { name to it } }.toMap()
    }

    // ------------------------------------------------------------------ writing

    private fun part(songs: Set<SourceRef>, records: Set<SourceRef>): MemoryItems {
        val pending = pending()
        fun album(type: String, provider: String, id: String) = type == TransferRules.ENTITY_ALBUM && SourceRef(provider, id) in records
        return MemoryItems(
            songNotes = pending.songNotes.filter { it.track in songs },
            trackRatings = pending.trackRatings.filter { it.track in songs },
            albumRatings = pending.albumRatings.filter { it.album in records },
            albumReviews = pending.albumReviews.filter { it.album in records },
            albumNotes = pending.albumNotes.filter { it.album in records },
            albumTitles = pending.albumTitles.filter { it.album in records },
            memoryTitles = pending.memoryTitles.filter { album(it.entityType, it.provider, it.entityId) },
            memoryCopies = pending.memoryCopies.filter { album(it.entityType, it.provider, it.entityId) },
        )
    }

    private suspend fun write(items: MemoryItems, tracks: List<TrackPick>, albums: List<AlbumPick>) {
        if (TransferRules.countItems(items) == 0 && tracks.isEmpty() && albums.isEmpty()) return
        ledger += sink.write(items, tracks, albums, ledger, mentions, emptyMap())
    }

    /** Matches nothing is written for (songs and albums only mentioned): remembered for the next run. */
    private suspend fun keep(tracks: List<TrackPick>, albums: List<AlbumPick> = emptyList()) = sinkOnly(
        tracks.associate { TransferRules.trackKey(it.source) to TransferRules.ledgerValue(it.status, it.chosen?.ref) } +
            albums.associate { TransferRules.albumKey(it.source) to TransferRules.ledgerValue(it.status, it.chosen?.ref) },
    )

    private suspend fun sinkOnly(entries: Map<String, String>) {
        if (entries.isEmpty()) return
        ledger += sink.write(MemoryItems(), emptyList(), emptyList(), ledger, mentions, entries)
    }

    private fun statusOf(key: String): MatchStatus =
        if (ledger[key]?.startsWith(TransferLedger.CHOSEN) == true) MatchStatus.Picked else MatchStatus.Matched

    private suspend fun reused(to: TargetRef): TrackTarget =
        TrackTarget(to.provider, to.id, null, null, to.provider, null).let { track ->
            sink.albumOf(to)?.let { track.copy(albumId = it) } ?: track.copy(albumProvider = null)
        }

    private fun trackPick(ref: SourceRef, status: MatchStatus, to: CatalogTrack) = TrackPick(
        ref,
        status,
        TrackTarget(to.ref.provider, to.ref.id, to.title, to.artist, to.albumId?.let { to.ref.provider }, to.albumId),
    )

    private fun candidate(track: CatalogTrack) =
        MatchTrack(track.ref.toString(), track.title, track.artist, track.album, track.durationSec, track.isrc)

    private fun CatalogTrack.toChoice() = LeftChoice(ref, title, artist, album, albumId, durationSec)

    private fun LeftChoice.toTrack() = CatalogTrack(ref, title, artist, null, album, albumId, durationSec)

    // ------------------------------------------------------------------ progress

    private suspend fun report(waiting: PauseReason? = null) = onProgress(progress().copy(waiting = waiting))

    private fun progress(): TransferProgress = progressOf(items, ledger, left.values.toList())

    // ------------------------------------------------------------------ asking the services

    private suspend fun <T, R> each(list: List<T>, block: suspend (T) -> R): List<R> = coroutineScope {
        list.map { item -> async { asking.withPermit { block(item) } } }.awaitAll()
    }

    /** When nobody is to be asked, and how long the run has been waiting since the last answer. */
    private class Rest {
        var until = 0L
        var waited = 0L
        var tries = 0
    }

    private suspend fun <T> ask(fallback: T, block: suspend () -> T): T {
        while (true) {
            while (true) {
                val wait = rest.until - clock()
                if (wait <= 0) break
                delay(wait)
            }
            try {
                return block().also {
                    if (rest.tries > 0) {
                        rest.tries = 0
                        rest.waited = 0
                        report()
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (pause: TransferPause) {
                pauseFor(pause)
            } catch (_: Exception) {
                return fallback
            }
        }
    }

    private suspend fun pauseFor(pause: TransferPause) {
        if (pause.reason == PauseReason.SignedOut) throw TransferStopped(pause.reason)
        // Another question ran into the same limit a moment ago: its rest is this one's.
        if (rest.until > clock()) return
        val wait = pause.retryAfterMs?.coerceAtLeast(1_000L) ?: (FIRST_WAIT_MS shl rest.tries.coerceAtMost(5))
        if (rest.waited + wait > MAX_WAIT_MS) throw TransferStopped(pause.reason)
        rest.tries++
        rest.waited += wait
        rest.until = clock() + wait
        report(waiting = pause.reason)
    }

    private var sourceSilent = false

    /** The source only fills gaps (names, ISRC): when it can't answer for long, the run does without it. */
    private suspend fun <T> askSource(block: suspend () -> T?): T? {
        var tries = 0
        while (!sourceSilent) {
            try {
                return block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (pause: TransferPause) {
                val wait = pause.retryAfterMs ?: FIRST_WAIT_MS
                if (pause.reason == PauseReason.SignedOut || wait > MAX_SOURCE_WAIT_MS || ++tries > 2) sourceSilent = true else delay(wait)
            } catch (_: Exception) {
                return null
            }
        }
        return null
    }

    companion object {
        /** Songs or albums matched and written at a time. */
        const val BATCH = 20
        private const val DIRECT_BATCH = 200
        private const val ISRC_BATCH = 25
        private const val PARALLEL = 4

        /** This many songs on one album there settle it, whatever it is called. */
        private const val SURE_VOTES = 2

        private const val FIRST_WAIT_MS = 5_000L
        private const val MAX_WAIT_MS = 30 * 60_000L
        private const val MAX_SOURCE_WAIT_MS = 60_000L

        private fun MemoryItems.songRefs(): Set<SourceRef> = LinkedHashSet<SourceRef>().apply {
            songNotes.forEach { add(it.track) }
            trackRatings.forEach { add(it.track) }
        }

        private fun MemoryItems.writtenAlbums(): Set<SourceRef> = LinkedHashSet<SourceRef>().apply {
            albumRatings.forEach { add(it.album) }
            albumReviews.forEach { add(it.album) }
            albumNotes.forEach { add(it.album) }
            albumTitles.forEach { add(it.album) }
        }

        /** How many of [items] a person wrote: notes, scores, reviews, titles. */
        fun countMemories(items: MemoryItems): Int =
            items.songNotes.size + items.trackRatings.size + items.albumRatings.size + items.albumReviews.size +
                items.albumNotes.size + items.albumTitles.size

        /** The state of a transfer from what is stored: [ledger] says what was copied, [left] what was looked for in vain. */
        fun progressOf(items: MemoryItems, ledger: Map<String, String>, left: List<LeftItem>): TransferProgress {
            val pending = TransferRules.pendingItems(items, ledger)
            val total = countMemories(items)
            val status = left.associate { (it.kind to it.ref) to it.status }
            var unsure = 0
            var notFound = 0
            fun count(kind: LeftKind, ref: SourceRef) {
                when (status[kind to ref]) {
                    MatchStatus.Uncertain -> unsure++
                    null -> Unit
                    else -> notFound++
                }
            }
            pending.songNotes.forEach { count(LeftKind.Track, it.track) }
            pending.trackRatings.forEach { count(LeftKind.Track, it.track) }
            pending.albumRatings.forEach { count(LeftKind.Album, it.album) }
            pending.albumReviews.forEach { count(LeftKind.Album, it.album) }
            pending.albumNotes.forEach { count(LeftKind.Album, it.album) }
            pending.albumTitles.forEach { count(LeftKind.Album, it.album) }
            return TransferProgress(total, total - countMemories(pending), unsure, notFound, left)
        }
    }
}
