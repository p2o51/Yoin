package com.gpo.yoin.shared.albumlink

import com.gpo.yoin.shared.release.AlbumCopy
import com.gpo.yoin.shared.release.AlbumDuplicates
import com.gpo.yoin.shared.search.SearchQuery
import com.gpo.yoin.shared.search.holds

/*
 * Album links (owner 51, 2026-11-29: "首先是智能提醒，然后是手动绑定"). Spotify, and sometimes an artist, lists one
 * release under several album ids; the listener's scores, notes, About, Memories and plays live on one of them,
 * and the other copy opens on an empty scrapbook. Nothing merges by itself: the scrapbook asks once ("your notes
 * are on another version — link them / not the same"), and the album menu links or unlinks by hand.
 *
 * A link is a layer over the records, never a rewrite of them: each copy keeps its own rows and new writes go to
 * the copy being viewed; a linked copy shows the others' too. Stored one row per pair (Android `album_links`,
 * synced as `album_link`), so two devices linking A–B and B–C offline end up with A, B and C linked, not with one
 * link silently lost; a group is the connected albums over live links. Unlinking or "not the same" leaves the
 * pair's row behind (removed / dismissed): a tombstone that syncs, and a decision the hint never asks again.
 *
 * Pure rules, shared by Android, iOS (through YoinShared) and the HarmonyOS Dart port; every answer is pinned by
 * shared/src/commonTest/resources/golden/album-link.json.
 */

/** One album in one account's provider: Spotify `album id`, a Subsonic album id, an Apple Music id. */
data class AlbumRef(val provider: String, val albumId: String) : Comparable<AlbumRef> {
    override fun compareTo(other: AlbumRef): Int =
        compareValuesBy(this, other, AlbumRef::provider, AlbumRef::albumId)
}

/** A pair's state. [wire] is what the table and the sync record store; never rename it. */
enum class AlbumLinkState(val wire: String) {
    /** The two are the same release: each shows the other's records. */
    Linked("linked"),

    /** Was linked, then unlinked (the album menu's 取消链接): a tombstone that syncs the unlink. */
    Removed("removed"),

    /** The hint was answered "not the same" (不是同一张): never suggested again. */
    Dismissed("dismissed"),
    ;

    companion object {
        /** The state [wire] names; null for anything else (a newer client's state is left alone, not guessed). */
        fun fromWire(wire: String?): AlbumLinkState? = entries.firstOrNull { it.wire == wire }
    }
}

/**
 * One pair as stored: [albumIdA] sorts before [albumIdB] ([AlbumLinks.edge] orders them), both in [provider].
 * [updatedAt] is when the pair last changed (epoch ms): the sync's last-writer-wins clock for the pair.
 */
data class AlbumLinkEdge(
    val provider: String,
    val albumIdA: String,
    val albumIdB: String,
    val state: AlbumLinkState,
    val updatedAt: Long,
) {
    val a: AlbumRef get() = AlbumRef(provider, albumIdA)
    val b: AlbumRef get() = AlbumRef(provider, albumIdB)

    fun touches(album: AlbumRef): Boolean = album == a || album == b

    /** The pair's other album, or null when [album] is in neither place. */
    fun other(album: AlbumRef): AlbumRef? = when (album) {
        a -> b
        b -> a
        else -> null
    }
}

/**
 * An album the listener left records on, as the hint and the 链接到… picker weigh it: what it shows ([copy], for
 * [AlbumDuplicates.likelySameRelease]), the names of the songs the records are on ([trackTitles], for "the same
 * songs") and how many records it holds ([records]: scores, notes, a review, plays — the ranking's tiebreak).
 */
data class AlbumLinkCandidate(
    val ref: AlbumRef,
    val copy: AlbumCopy,
    val trackTitles: List<String> = emptyList(),
    val records: Int = 0,
)

/** How a candidate relates to the album being viewed, best first (the order picks and ranks by). */
enum class AlbumLinkMatch {
    /** [AlbumDuplicates.likelySameRelease]: the same name, date, artist, kind, length and rating. */
    LikelySame,

    /** The same name and the same artist, though a date, a track count or a length disagrees. */
    SameName,

    /** The same artist, and the songs the records are on are this album's songs ("same-name songs"). */
    SameSongs,

    /** Nothing says they are the same: the picker lists it after the others, the hint never offers it. */
    Other,
}

/** One row of the 链接到… picker: the candidate and how it matched. */
data class AlbumLinkPick(val candidate: AlbumLinkCandidate, val match: AlbumLinkMatch)

/** A track as the link maps scores and notes: its id in its own copy, its name and its place. */
data class AlbumLinkTrack(
    val id: String,
    val title: String,
    val number: Int? = null,
    val disc: Int? = null,
)

object AlbumLinks {

    /** "The same songs" needs at least this many of the candidate's recorded songs on this album… */
    const val SAME_SONGS_MIN = 2

    /** …and at least this share of them (the rest may be bonus tracks this copy lacks). */
    const val SAME_SONGS_SHARE = 0.8

    // ── pairs ───────────────────────────────────────────────────────────────────────────────────────────

    /** The pair [x]–[y] in [provider] in its stored order (the smaller id first). */
    fun edge(provider: String, x: String, y: String, state: AlbumLinkState, updatedAt: Long): AlbumLinkEdge {
        require(x != y) { "an album is not linked to itself" }
        val (a, b) = if (x <= y) x to y else y to x
        return AlbumLinkEdge(provider, a, b, state, updatedAt)
    }

    /** Link [x] and [y] (the hint's 链接起来, or a pick in 链接到…). */
    fun link(provider: String, x: String, y: String, at: Long): AlbumLinkEdge =
        edge(provider, x, y, AlbumLinkState.Linked, at)

    /** Answer the hint "not the same" for [x] and [y]. */
    fun dismiss(provider: String, x: String, y: String, at: Long): AlbumLinkEdge =
        edge(provider, x, y, AlbumLinkState.Dismissed, at)

    /**
     * What 取消链接 on [album] writes: every live link touching it, now removed at [at]. The album leaves its
     * group; the others stay linked to each other where they had their own link.
     */
    fun unlink(edges: List<AlbumLinkEdge>, album: AlbumRef, at: Long): List<AlbumLinkEdge> =
        edges.filter { it.state == AlbumLinkState.Linked && it.touches(album) }
            .map { it.copy(state = AlbumLinkState.Removed, updatedAt = at) }
            .sortedWith(compareBy({ it.provider }, { it.albumIdA }, { it.albumIdB }))

    // ── groups ──────────────────────────────────────────────────────────────────────────────────────────

    /**
     * Every group of linked albums: the connected albums over live links, two or more each, members sorted and
     * groups ordered by their first member. Removed and dismissed pairs link nothing.
     */
    fun groups(edges: List<AlbumLinkEdge>): List<List<AlbumRef>> {
        val parent = HashMap<AlbumRef, AlbumRef>()
        fun find(x: AlbumRef): AlbumRef {
            var root = x
            while (true) {
                val up = parent[root] ?: return root
                if (up == root) return root
                root = up
            }
        }
        edges.filter { it.state == AlbumLinkState.Linked }.forEach { e ->
            val ra = find(e.a).also { parent.getOrPut(it) { it } }
            val rb = find(e.b).also { parent.getOrPut(it) { it } }
            if (ra != rb) {
                // The smaller root wins, so a group's root is stable whatever order the edges come in.
                if (ra < rb) parent[rb] = ra else parent[ra] = rb
            }
        }
        return parent.keys.groupBy(::find).values
            .map { it.sorted() }
            .filter { it.size >= 2 }
            .sortedBy { it.first() }
    }

    /** The albums [album] is linked to (not itself), sorted; empty when it is in no group. */
    fun linkedTo(edges: List<AlbumLinkEdge>, album: AlbumRef): List<AlbumRef> =
        groups(edges).firstOrNull { album in it }?.filter { it != album }.orEmpty()

    /** The one album that stands for [album]'s group (its smallest member); [album] itself when unlinked. */
    fun canonical(edges: List<AlbumLinkEdge>, album: AlbumRef): AlbumRef =
        groups(edges).firstOrNull { album in it }?.first() ?: album

    /** Every album in a group, mapped to its group's [canonical] album (unlinked albums are absent). */
    fun canonicalMap(edges: List<AlbumLinkEdge>): Map<AlbumRef, AlbumRef> =
        groups(edges).flatMap { group -> group.map { it to group.first() } }.toMap()

    /**
     * Whether the listener already answered for [x] and [y]: they are in one group, or their pair has any row
     * (linked, removed or dismissed). The hint never asks about a decided pair.
     */
    fun decided(edges: List<AlbumLinkEdge>, x: AlbumRef, y: AlbumRef): Boolean {
        if (x == y) return true
        if (edges.any { it.touches(x) && it.other(x) == y }) return true
        return linkedTo(edges, x).contains(y)
    }

    /** [items] with one item per group: the first of each group, in order (Memories, Rediscover). */
    fun <T> distinctByGroup(items: List<T>, edges: List<AlbumLinkEdge>, ref: (T) -> AlbumRef): List<T> {
        val canonical = canonicalMap(edges)
        val seen = HashSet<AlbumRef>()
        return items.filter { item ->
            val r = ref(item)
            seen.add(canonical[r] ?: r)
        }
    }

    /** How many albums [refs] are, a group counting once (the ledger's album count). */
    fun countDistinct(refs: Collection<AlbumRef>, edges: List<AlbumLinkEdge>): Int {
        val canonical = canonicalMap(edges)
        return refs.mapTo(HashSet()) { canonical[it] ?: it }.size
    }

    // ── matching ────────────────────────────────────────────────────────────────────────────────────────

    /** How [candidate] relates to the album being viewed ([current], whose tracks are [currentTitles]). */
    fun match(current: AlbumCopy, currentTitles: List<String>, candidate: AlbumLinkCandidate): AlbumLinkMatch {
        val other = candidate.copy
        if (AlbumDuplicates.likelySameRelease(current, other)) return AlbumLinkMatch.LikelySame
        val currentArtist = current.artist?.let(AlbumDuplicates::normalizedName)?.takeIf(String::isNotEmpty)
        val otherArtist = other.artist?.let(AlbumDuplicates::normalizedName)?.takeIf(String::isNotEmpty)
        val sameArtist = currentArtist != null && currentArtist == otherArtist
        val name = AlbumDuplicates.normalizedName(current.name)
        if (sameArtist && name.isNotEmpty() && name == AlbumDuplicates.normalizedName(other.name)) {
            return AlbumLinkMatch.SameName
        }
        if (sameArtist && sameSongs(currentTitles, candidate.trackTitles)) return AlbumLinkMatch.SameSongs
        return AlbumLinkMatch.Other
    }

    private fun sameSongs(currentTitles: List<String>, recorded: List<String>): Boolean {
        val here = currentTitles.map(AlbumDuplicates::normalizedName).filter(String::isNotEmpty).toHashSet()
        val theirs = recorded.map(AlbumDuplicates::normalizedName).filter(String::isNotEmpty).distinct()
        if (theirs.size < SAME_SONGS_MIN) return false
        val found = theirs.count { it in here }
        return found >= SAME_SONGS_MIN && found >= theirs.size * SAME_SONGS_SHARE
    }

    /**
     * The album the scrapbook's hint offers for [current] (nothing of the listener's on it yet): the best-matching
     * candidate with records that isn't [current], isn't in its group and whose pair isn't [decided]; likely-same
     * before same-name before same-songs, then the most records, then the smallest ref. Null when none matches.
     */
    fun suggest(
        current: AlbumRef,
        currentCopy: AlbumCopy,
        currentTitles: List<String>,
        candidates: List<AlbumLinkCandidate>,
        edges: List<AlbumLinkEdge>,
    ): AlbumLinkPick? = candidates
        .asSequence()
        .filter { it.ref != current && it.ref.provider == current.provider && it.records > 0 }
        .filterNot { decided(edges, current, it.ref) }
        .map { AlbumLinkPick(it, match(currentCopy, currentTitles, it)) }
        .filter { it.match != AlbumLinkMatch.Other }
        .sortedWith(pickOrder)
        .firstOrNull()

    /**
     * The 链接到… picker's rows for [current]: every candidate with records in its provider but [current] and the
     * albums already linked to it, filtered by [query] (its words, each in the album's name or artist, as Library's
     * search meets an album: accents, apostrophes, simplified and traditional; blank keeps all), likely matches first
     * ([AlbumLinkMatch] order), then the most records, then name.
     */
    fun pickerRows(
        current: AlbumRef,
        currentCopy: AlbumCopy,
        currentTitles: List<String>,
        candidates: List<AlbumLinkCandidate>,
        edges: List<AlbumLinkEdge>,
        query: String,
    ): List<AlbumLinkPick> {
        val linked = linkedTo(edges, current).toHashSet()
        val words = AlbumDuplicates.normalizedName(query).split(' ').filter(String::isNotEmpty)
        val typed = SearchQuery(query)
        return candidates
            .filter { it.ref != current && it.ref.provider == current.provider && it.ref !in linked && it.records > 0 }
            .filter { c ->
                val hay = AlbumDuplicates.normalizedName(c.copy.name) + " " +
                    AlbumDuplicates.normalizedName(c.copy.artist.orEmpty())
                words.all { hay.contains(it) } || typed.holds(c.copy.name, c.copy.artist)
            }
            .distinctBy { it.ref }
            .map { AlbumLinkPick(it, match(currentCopy, currentTitles, it)) }
            .sortedWith(pickOrder)
    }

    private val pickOrder: Comparator<AlbumLinkPick> = compareBy<AlbumLinkPick> { it.match.ordinal }
        .thenByDescending { it.candidate.records }
        .thenBy { AlbumDuplicates.normalizedName(it.candidate.copy.name) }
        .thenBy { it.candidate.ref }

    // ── tracks ──────────────────────────────────────────────────────────────────────────────────────────

    /**
     * Which of [current]'s tracks each of [other]'s is (other id → current id), for showing a linked copy's
     * scores and notes on this one's tracks. By name first ([AlbumDuplicates.normalizedName]; a name listed
     * twice pairs by order of appearance); a track whose name isn't here falls back to the same disc and number
     * only when both copies list the same number of tracks. One to one: a current track takes one other track.
     */
    fun mapTracks(current: List<AlbumLinkTrack>, other: List<AlbumLinkTrack>): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        val taken = HashSet<String>()
        val byName = HashMap<String, ArrayDeque<AlbumLinkTrack>>()
        current.forEach { t ->
            val key = AlbumDuplicates.normalizedName(t.title)
            if (key.isNotEmpty()) byName.getOrPut(key) { ArrayDeque() }.addLast(t)
        }
        val unmatched = ArrayList<AlbumLinkTrack>()
        other.forEach { t ->
            val queue = byName[AlbumDuplicates.normalizedName(t.title)]
            val hit = queue?.firstOrNull { it.id !in taken }
            if (hit != null) {
                queue.remove(hit)
                out[t.id] = hit.id
                taken += hit.id
            } else {
                unmatched += t
            }
        }
        if (current.size == other.size) {
            val byPlace = current.associateBy { (it.disc ?: 1) to it.number }
            unmatched.forEach { t ->
                val number = t.number ?: return@forEach
                val hit = byPlace[(t.disc ?: 1) to number] ?: return@forEach
                if (hit.id !in taken) {
                    out[t.id] = hit.id
                    taken += hit.id
                }
            }
        }
        return out
    }
}
