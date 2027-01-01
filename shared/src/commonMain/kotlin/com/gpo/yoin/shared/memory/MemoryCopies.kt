package com.gpo.yoin.shared.memory

import com.gpo.yoin.shared.notes.MentionMatcher
import com.gpo.yoin.shared.notes.NoteMarkup
import com.gpo.yoin.shared.portability.memories.MigrationIds
import com.gpo.yoin.shared.portability.memories.TransferRules
import com.gpo.yoin.shared.transfer.TrackMatcher

/*
 * After a transfer (「转移 Memories」) a memory is there twice: in the account it was written in, and as its copy in
 * the other one. Where several accounts are shown together the copy stands for both (YOI-248); an account looked at
 * alone shows all of its own.
 *
 * The copies are told from the memories themselves, not from the transfer's ledger: that stays on the device that
 * ran it, and an account's scope (what a copy's id is made from) changes when it starts to sync. What a copy keeps
 * syncs with it, so every device tells the same ones:
 *  - a note: its id says it is a copy ([MigrationIds.PREFIX]), and it keeps when the original was written;
 *  - a review: the original's words, alone or under the target's own (TransferRules.joinReviews);
 *  - a score, a title: the same value, on the same item by name or given at the same moment; only between accounts
 *    that one was copied into the other ([MemoryCopyDirections]).
 * An original changed after it was copied says something its copy doesn't: no pair, both are shown.
 */

/**
 * Two entries ([MemoryLedgerEntry.id]) that are one memory: the [original] and its [copy]. [same]: the copy still
 * says just what the original does; otherwise the copy was edited, or stands under the target's own review.
 */
data class MemoryCopyPair(val original: String, val copy: String, val same: Boolean)

/** Which account was copied into which, told by the notes: how many of one's the other holds copies of. */
class MemoryCopyDirections internal constructor(private val votes: Map<Pair<String, String>, Int>) {
    /** Above 0: [from]'s memories were copied into [to]; below 0: the other way; 0: nothing says so. */
    internal fun between(from: String, to: String): Int = (votes[from to to] ?: 0) - (votes[to to from] ?: 0)
}

object MemoryCopies {
    /** A copy whose links were pointed at its account later is a few ms newer than the original; an edit is not. */
    private const val SAME_SPAN_MS = 1_000L

    /** Shorter words than this may be said of two albums: a joined review then needs the album's name as well. */
    private const val TELLING_WORDS = 12

    private val noteKinds = setOf(MemoryLedgerKind.AlbumNote, MemoryLedgerKind.SongNote)
    private val valueKinds = setOf(MemoryLedgerKind.AlbumRating, MemoryLedgerKind.TrackRating, MemoryLedgerKind.Title)

    /** [entries] as they read together: without the originals a copy stands for. */
    fun together(entries: List<MemoryLedgerEntry>, pairs: List<MemoryCopyPair> = pairs(entries)): List<MemoryLedgerEntry> {
        if (pairs.isEmpty()) return entries
        val originals = pairs.mapTo(HashSet()) { it.original }
        return entries.filterNot { it.id in originals }
    }

    /**
     * Of a list [shown] for the account in use, what to leave out so nothing is there twice: its own side stays
     * ([inUse]), else the copy. A copy that says more than the original in use stays beside it.
     */
    fun leftOut(shown: Set<String>, pairs: List<MemoryCopyPair>, inUse: (id: String) -> Boolean): Set<String> =
        pairs.filter { it.original in shown && it.copy in shown }
            .mapNotNullTo(HashSet()) { pair ->
                when {
                    !inUse(pair.original) -> pair.original
                    pair.same -> pair.copy
                    else -> null
                }
            }

    /**
     * Of the albums [shown] as one card each ([MemoryLedgerAlbum.key]), those with nothing of their own to say: every
     * memory on them is on the other account's card too. An album of [activeProfileId] always stays.
     */
    fun albumsLeftOut(
        entries: List<MemoryLedgerEntry>,
        pairs: List<MemoryCopyPair>,
        shown: Set<String>,
        activeProfileId: String?,
    ): Set<String> {
        if (pairs.isEmpty()) return emptySet()
        val byId = entries.associateBy { it.id }
        val onCards = pairs.filter { byId[it.original]?.album?.key in shown && byId[it.copy]?.album?.key in shown }
        val originals = onCards.mapTo(HashSet()) { it.original }
        val copiesOfOwn = onCards
            .filter { it.same && byId[it.original]?.profileId == activeProfileId }
            .mapTo(HashSet()) { it.copy }
        return entries.filter { it.album != null && it.profileId != activeProfileId && it.album.key in shown }
            .groupBy { it.album!!.key }
            .filterValues { on -> on.all { it.id in originals } || on.all { it.id in copiesOfOwn } }
            .keys
    }

    /** What the notes among [entries] say about which account was copied into which. */
    fun directions(entries: List<MemoryLedgerEntry>): MemoryCopyDirections {
        val votes = HashMap<Pair<String, String>, Int>()
        noteTwins(entries) { original, copy ->
            val way = original.profileId to copy.profileId
            votes[way] = (votes[way] ?: 0) + 1
        }
        return MemoryCopyDirections(votes)
    }

    /**
     * Every original among [entries] (all accounts shown) with the copy that stands for it. [directions]: from a
     * larger list, when [entries] is a part of it.
     */
    fun pairs(
        entries: List<MemoryLedgerEntry>,
        directions: MemoryCopyDirections = directions(entries),
    ): List<MemoryCopyPair> {
        val profiles = entries.mapTo(LinkedHashSet()) { it.profileId }
        if (profiles.size < 2) return emptyList()
        val out = ArrayList<MemoryCopyPair>()
        noteTwins(entries) { original, copy -> if (standsFor(copy, original)) out += pair(original, copy) }
        reviews(entries, directions, out)
        val values = entries.filter { it.kind in valueKinds }.groupBy { it.profileId }
        profiles.forEachIndexed { i, a ->
            profiles.drop(i + 1).forEach { b -> values(values[a].orEmpty(), values[b].orEmpty(), directions.between(a, b), out) }
        }
        return out
    }

    private fun noteTwins(entries: List<MemoryLedgerEntry>, each: (original: MemoryLedgerEntry, copy: MemoryLedgerEntry) -> Unit) {
        entries.filter { it.kind in noteKinds }.groupBy { it.kind to it.at }.values.forEach { written ->
            if (written.size < 2) return@forEach
            val (copies, originals) = written.partition(::isCopy)
            copies.groupBy { it.profileId }.forEach { (to, theirs) ->
                originals.groupBy { it.profileId }.forEach { (from, own) ->
                    if (from != to) {
                        // Several written in one moment (an import): the words tell them apart.
                        val left = match(own, theirs, { words(it.text) }, each)
                        left.singleOrPair()?.let { (original, copy) -> each(original, copy) }
                    }
                }
            }
        }
    }

    /** An original not edited since it was copied, as far as the two can tell; when in doubt both are shown. */
    private fun standsFor(copy: MemoryLedgerEntry, original: MemoryLedgerEntry): Boolean {
        if (!placed(copy, original)) return false
        val was = original.editedAt ?: original.at
        val now = copy.editedAt ?: copy.at
        // A newer copy was edited itself; whether the original was too, before or after, only one never edited tells.
        return now - was in 0 until SAME_SPAN_MS || (now > was && was == original.at)
    }

    private fun reviews(entries: List<MemoryLedgerEntry>, directions: MemoryCopyDirections, out: MutableList<MemoryCopyPair>) {
        val reviews = entries.filter { it.kind == MemoryLedgerKind.Review && !it.text.isNullOrBlank() }
        val alone = reviews.groupBy { words(it.text) }
        val under = HashMap<String, MutableList<MemoryLedgerEntry>>()
        reviews.forEach { holder ->
            TransferRules.joinedReviews(holder.text.orEmpty()).forEach { under.getOrPut(words(it)) { ArrayList() } += holder }
        }
        reviews.forEach { original ->
            val said = words(original.text)
            alone[said].orEmpty().forEach { copy ->
                val way = directions.between(original.profileId, copy.profileId)
                val age = copy.at - original.at
                if (copy.profileId != original.profileId && placed(copy, original)) {
                    val moment = age in 0 until SAME_SPAN_MS
                    // Nothing else says which was first: the account with more reviews was copied from.
                    val first = way > 0 || (way == 0 && moment && copiedFrom(original, copy, reviews))
                    if (first && (moment || sameAlbum(original, copy))) out += pair(original, copy)
                }
            }
            under[said].orEmpty().forEach { holder ->
                if (holder.profileId != original.profileId && holder.at >= original.at &&
                    (said.length >= TELLING_WORDS || sameAlbum(original, holder))
                ) {
                    out += MemoryCopyPair(original.id, holder.id, same = false)
                }
            }
        }
    }

    /** Scores and titles between two accounts; [way] as [MemoryCopyDirections.between]. */
    private fun values(a: List<MemoryLedgerEntry>, b: List<MemoryLedgerEntry>, way: Int, out: MutableList<MemoryCopyPair>) {
        fun moment(entry: MemoryLedgerEntry) = Triple(entry.kind, value(entry), entry.at)
        if (a.isEmpty() || b.isEmpty()) return
        if (way == 0) {
            val moments = a.mapTo(HashSet(), ::moment)
            if (b.none { moment(it) in moments }) return
        }
        val fromA = if (way != 0) way > 0 else copiedFrom(a.first(), b.first(), a + b)
        val originals = if (fromA) a else b
        val copies = if (fromA) b else a
        val each = { original: MemoryLedgerEntry, copy: MemoryLedgerEntry ->
            if (placed(copy, original)) out += pair(original, copy)
        }
        val named = match(originals, copies, ::itemKey, each) { one, other -> sameItem(one, other) }
        val timed = match(named.originals, named.copies, ::moment, each, whole = true)
        // A score sits in one row with the review: pointing the review's links elsewhere makes the row a little newer.
        val near = timed.copies.filter { it.kind == MemoryLedgerKind.AlbumRating }.groupBy(::value)
        timed.originals.filter { it.kind == MemoryLedgerKind.AlbumRating }.groupBy(::value).forEach { (value, scored) ->
            scored.forEach { original ->
                near[value].orEmpty().singleOrNull { it.at - original.at in 1 until SAME_SPAN_MS }
                    ?.takeIf { copy -> scored.count { copy.at - it.at in 1 until SAME_SPAN_MS } == 1 }
                    ?.let { each(original, it) }
            }
        }
    }

    private class Left(val originals: List<MemoryLedgerEntry>, val copies: List<MemoryLedgerEntry>) {
        fun singleOrPair(): Pair<MemoryLedgerEntry, MemoryLedgerEntry>? {
            val original = originals.singleOrNull() ?: return null
            return copies.singleOrNull()?.let { original to it }
        }
    }

    /**
     * Each original with one copy of the same [key] (a null key has none) that [fits]; returns what is left. [whole]: a
     * key with fewer copies than originals pairs none of them, since nothing says which were copied.
     */
    private fun <K : Any> match(
        originals: List<MemoryLedgerEntry>,
        copies: List<MemoryLedgerEntry>,
        key: (MemoryLedgerEntry) -> K?,
        each: (original: MemoryLedgerEntry, copy: MemoryLedgerEntry) -> Unit,
        whole: Boolean = false,
        fits: (MemoryLedgerEntry, MemoryLedgerEntry) -> Boolean = { _, _ -> true },
    ): Left {
        val byKey = HashMap<K, MutableList<MemoryLedgerEntry>>()
        copies.forEach { copy -> key(copy)?.let { byKey.getOrPut(it) { ArrayList() } += copy } }
        val keys = originals.map(key)
        val asked = if (whole) keys.groupingBy { it }.eachCount() else emptyMap()
        val left = ArrayList<MemoryLedgerEntry>()
        val used = HashSet<String>()
        originals.forEachIndexed { index, original ->
            val own = keys[index]
            val there = own?.let(byKey::get)
            val at = when {
                there == null || (whole && there.size < asked.getValue(own)) -> -1
                else -> there.indexOfFirst { it.id !in used && fits(original, it) }
            }
            if (at < 0) {
                left += original
            } else {
                val copy = there!![at]
                used += copy.id
                each(original, copy)
            }
        }
        return Left(left, copies.filterNot { it.id in used })
    }

    private fun pair(original: MemoryLedgerEntry, copy: MemoryLedgerEntry): MemoryCopyPair {
        val age = (copy.editedAt ?: copy.at) - (original.editedAt ?: original.at)
        return MemoryCopyPair(original.id, copy.id, same = age in 0 until SAME_SPAN_MS)
    }

    private fun isCopy(note: MemoryLedgerEntry): Boolean = note.id.substringAfter(':').startsWith(MigrationIds.PREFIX)

    /** A copy whose album isn't known yet shows nowhere by album: it can't stand for an original that does. */
    private fun placed(copy: MemoryLedgerEntry, original: MemoryLedgerEntry): Boolean = copy.album != null || original.album == null

    /** Nothing but the moments says two accounts belong together: the one with more in it was copied from. */
    private fun copiedFrom(one: MemoryLedgerEntry, other: MemoryLedgerEntry, all: List<MemoryLedgerEntry>): Boolean {
        val ours = all.count { it.profileId == one.profileId }
        val theirs = all.count { it.profileId == other.profileId }
        return if (ours != theirs) ours > theirs else one.profileId < other.profileId
    }

    /** The words alone: a copy's links name the other account's items. */
    private fun words(text: String?): String = NoteMarkup.plainText(text.orEmpty()).trim()

    private fun value(entry: MemoryLedgerEntry): String = entry.score?.toString() ?: entry.text.orEmpty().trim()

    private fun nameOf(entry: MemoryLedgerEntry): String? =
        (if (entry.kind == MemoryLedgerKind.TrackRating) entry.trackTitle else entry.album?.name)?.takeIf(String::isNotBlank)

    /** What [MentionMatcher.titlesMatch] compares, as a key; null without a name. */
    private fun itemKey(entry: MemoryLedgerEntry): List<Any>? {
        val name = nameOf(entry) ?: return null
        val title = TrackMatcher.normalizeTitle(name).takeIf(String::isNotEmpty) ?: return null
        return listOf(entry.kind, value(entry), title, TrackMatcher.versionTags(name))
    }

    private fun sameItem(one: MemoryLedgerEntry, other: MemoryLedgerEntry): Boolean = when (one.kind) {
        MemoryLedgerKind.TrackRating -> one.album == null || other.album == null || sameAlbum(one, other)
        else -> sameAlbum(one, other)
    }

    private fun sameAlbum(one: MemoryLedgerEntry, other: MemoryLedgerEntry): Boolean =
        MentionMatcher.titlesMatch(one.album?.name, other.album?.name) &&
            MentionMatcher.artistsMatch(one.album?.artist, other.album?.artist)
}
