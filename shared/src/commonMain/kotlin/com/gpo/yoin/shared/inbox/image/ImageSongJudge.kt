package com.gpo.yoin.shared.inbox.image

import com.gpo.yoin.shared.transfer.TrackMatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/*
 * What a name read off an Inbox picture comes to in the listener's accounts (YOI-97): Android's verdicts and search
 * order, moved here so the desktop judges the same hits the same way. Only the rules: no language model.
 */

/**
 * A name's verdict: [Found] (one confident match: a sticker on the wall), [Review] (a likely song, not sure enough:
 * the same title by someone the picture doesn't name, say) and [NotFound]. [code] is how it is stored.
 */
enum class ImageVerdict(val code: String) {
    Found("found"),
    Review("review"),
    NotFound("not_found"),
    ;

    companion object {
        fun of(code: String?): ImageVerdict? = entries.firstOrNull { it.code == code }
    }
}

/** The title and artist comparisons a verdict is made with: Android passes its own TrackMatcher's. */
interface ImageSongMatching {
    fun titleSimilarity(a: String?, b: String?): Double

    fun artistSimilarity(a: String?, b: String?): Double

    fun splitArtists(artist: String): List<String>
}

/** The shared [TrackMatcher]'s comparisons (the desktop's and iOS's). */
object SharedImageSongMatching : ImageSongMatching {
    override fun titleSimilarity(a: String?, b: String?): Double = TrackMatcher.titleSimilarity(a, b)

    override fun artistSimilarity(a: String?, b: String?): Double = TrackMatcher.artistSimilarity(a, b)

    override fun splitArtists(artist: String): List<String> = TrackMatcher.splitArtists(artist)
}

/**
 * A candidate judged in one account: its [verdict], the [hit] it is ([verdict] [ImageVerdict.NotFound]: none), and
 * the [title] and [artist] the search that found it was made with (a swapped "A - B" the other way round).
 */
data class JudgedSong<T>(val verdict: ImageVerdict, val hit: T?, val title: String, val artist: String?)

/**
 * Looks the candidates up in the listener's accounts, the one in use first, with each service's own search, and
 * judges each hit (Rebecca and the recognition research, 2026-12-16):
 *
 * - [ImageVerdict.Found]: the title matches and so does the artist: the one the name carries when it carries one
 *   (a playlist's row: 花火 by 米津玄師, never the 花火 by another singer the list names further down), else one the
 *   picture names anywhere (a post that says 米津玄師 above 《さよーならまたいつか！》).
 * - [ImageVerdict.Review]: the title matches but not who sings it (a same-title cover is likely), or the title only
 *   nearly matches.
 * - [ImageVerdict.NotFound]: nothing near.
 */
class ImageSongJudge(private val matching: ImageSongMatching = SharedImageSongMatching) {

    /**
     * Each candidate's best answer across [accounts] (in order): the first [ImageVerdict.Found] stops the search, a
     * [ImageVerdict.Review] beats a [ImageVerdict.NotFound]. [judgeIn] judges one candidate in one account (null, a
     * throw, or no answer in [timeoutMs]: that account couldn't be asked; after a null or a timeout it isn't asked
     * about the rest of the list either). They are asked through [asking]: a few at a time, from the top of the picture
     * ([readText]: its lines), an account that wants a rest ([idOf]: who it is) asked again after it.
     *
     * Null for a candidate no account answered; null for the whole list when no account answered at all (the check is
     * left for later). [onAnswer] is told each candidate's as it comes, and how long an account that would have been
     * asked for it still rests (null: none does). Throws only on cancellation.
     */
    suspend fun <A : Any, T> find(
        candidates: List<SongCandidate>,
        accounts: List<A>,
        timeoutMs: Long = ACCOUNT_TIMEOUT_MS,
        asking: AccountAsking = AccountAsking(),
        idOf: (A) -> Any = { it },
        readText: String = "",
        onAnswer: (SongCandidate, Pair<A, JudgedSong<T>>?, restMs: Long?) -> Unit = { _, _, _ -> },
        judgeIn: suspend (A, SongCandidate) -> JudgedSong<T>?,
    ): List<Pair<A, JudgedSong<T>>?>? {
        if (accounts.isEmpty()) return null
        // An account that couldn't be asked (offline, signed out, too slow) isn't waited on again for each name.
        val down = MutableStateFlow(emptySet<Any>())
        suspend fun look(candidate: SongCandidate): Pair<A, JudgedSong<T>>? {
            var best: Pair<A, JudgedSong<T>>? = null
            var restMs: Long? = null
            for (account in accounts) {
                val id = idOf(account)
                if (id in down.value) continue
                val judged = when (val answer = asking.ask(id, timeoutMs) { if (id in down.value) null else judgeIn(account, candidate) }) {
                    is AccountAsking.Answer.Given -> answer.value
                    AccountAsking.Answer.Silent -> {
                        down.update { it + id }
                        continue
                    }
                    // A search that failed (offline fails fast; one odd name may fail alone): this name only.
                    AccountAsking.Answer.Failed -> continue
                    is AccountAsking.Answer.Resting -> {
                        restMs = minOf(restMs ?: Long.MAX_VALUE, answer.waitMs)
                        continue
                    }
                }
                val sofar = best?.second?.verdict
                if (sofar == null || judged.verdict == ImageVerdict.Found || sofar == ImageVerdict.NotFound && judged.verdict == ImageVerdict.Review) {
                    best = account to judged
                }
                if (judged.verdict == ImageVerdict.Found) break
            }
            onAnswer(candidate, best, restMs)
            return best
        }
        val read = readText.lines()
        val songs = arrayOfNulls<Pair<A, JudgedSong<T>>>(candidates.size)
        coroutineScope {
            candidates.indices.sortedBy { placeOf(candidates[it].title, candidates[it].lines, read) }.forEach { i ->
                // Each is in its account's queue before the next one starts.
                launch(start = CoroutineStart.UNDISPATCHED) { songs[i] = look(candidates[i]) }
            }
        }
        return songs.toList().takeIf { all -> all.any { it != null } }
    }

    /**
     * [candidate] in one account: a search for title and artist (the other way round too when the text doesn't say
     * which is which), and when that finds it for no one sure, for the title alone (a service that matches every word
     * finds nothing for "微光 周杰伦"), then, with nothing near yet, for the artist alone (a misread title, "别怕，末来会来",
     * finds nothing however it is searched; the artist's songs hold it), and last, when the title has characters a
     * reader mixes up ([OcrConfusables]), for the title as it likely was (藩多粒 → 潘多拉; to check at best). The
     * first [ImageVerdict.Found] of the first
     * [SEARCH_DEPTH] songs ([TITLE_SEARCH_DEPTH] of a search for one side alone, a name with no artist's included: a
     * common title's song may be well down the list), else the first [ImageVerdict.Review]. [readText] is the
     * picture's whole text. [searchSongs] is the artist-alone search, asking the service for that many songs (an
     * artist's songs run past a service's default page: Subsonic's 20); by default [search].
     */
    suspend fun <T> judge(
        candidate: SongCandidate,
        readText: String,
        search: suspend (String) -> List<T>,
        titleOf: (T) -> String?,
        artistOf: (T) -> String?,
        searchSongs: suspend (query: String, count: Int) -> List<T> = { query, _ -> search(query) },
    ): JudgedSong<T> {
        val orders = buildList {
            add(candidate.title to candidate.artist)
            if (candidate.swappable && candidate.artist != null) add(candidate.artist to candidate.title)
        }
        // One search per words: the other order's title is this order's artist.
        val searched = HashMap<String, List<T>>()
        suspend fun hits(query: String, depth: Int) = searched.getOrPut(query) { search(query) }.take(depth)
        suspend fun songsOf(artist: String) = searched.getOrPut("\u0000" + artist) { searchSongs(artist, TITLE_SEARCH_DEPTH) }
            .take(TITLE_SEARCH_DEPTH)
        var review: JudgedSong<T>? = null
        for ((title, artist) in orders) {
            val query = listOfNotNull(title, artist).joinToString(" ")
            val depth = if (artist == null) TITLE_SEARCH_DEPTH else SEARCH_DEPTH
            // Each search, and whether what it turns up is only ever to check.
            val searches = buildList<Pair<Boolean, suspend () -> List<T>>> {
                add(false to suspend { hits(query, depth) })
                if (artist != null) add(false to suspend { hits(title, TITLE_SEARCH_DEPTH) })
                // A swappable name's other order searches its artist alone already.
                if (artist != null && !candidate.swappable) add(false to suspend { if (review == null) songsOf(artist) else emptyList() })
                // A title with characters a reader mixes up, searched as it likely was (藩多粒 → 潘多拉): an artist's
                // songs can run far past any page. A guess, so a song it finds is to check, never found.
                val mended = OcrConfusables.fold(title)
                if (mended != title) {
                    val mendedQuery = listOfNotNull(mended, artist).joinToString(" ")
                    add(true to suspend { if (review == null) hits(mendedQuery, depth) else emptyList() })
                }
            }
            for ((guessed, found) in searches) {
                for (hit in found()) {
                    when (verdict(title, artist, readText, titleOf(hit), artistOf(hit))) {
                        ImageVerdict.Found -> if (!guessed) {
                            return JudgedSong(ImageVerdict.Found, hit, title, artist)
                        } else if (review == null) {
                            review = JudgedSong(ImageVerdict.Review, hit, title, artist)
                        }
                        ImageVerdict.Review -> if (review == null) review = JudgedSong(ImageVerdict.Review, hit, title, artist)
                        ImageVerdict.NotFound -> Unit
                    }
                }
            }
        }
        return review ?: JudgedSong(ImageVerdict.NotFound, null, candidate.title, candidate.artist)
    }

    /**
     * The words a listener picked (or typed) for one song, in one account: a title, or a title and who sings it, in
     * either order and with nothing to say where the one ends ("微光 周杰伦", "Kiri Ono Night Ferry"). They are searched
     * as they are, each hit weighed against every way to read them; when none is it for sure, the likeliest readings are
     * looked for as a name read off the picture is ([judge]). [lineBreaks]: how many words each picked line holds, where
     * one line is the title and the next the artist. [readText] is the picture's whole text.
     */
    suspend fun <T> judgeWords(
        words: String,
        lineBreaks: List<Int>,
        readText: String,
        search: suspend (String) -> List<T>,
        titleOf: (T) -> String?,
        artistOf: (T) -> String?,
        searchSongs: suspend (query: String, count: Int) -> List<T> = { query, _ -> search(query) },
    ): JudgedSong<T> {
        val asked = words.trim()
        val readings = readingsOf(asked, lineBreaks)
        val searched = HashMap<String, List<T>>()
        val once: suspend (String) -> List<T> = { query -> searched.getOrPut(query) { search(query) } }
        // Who sings it may be among the words themselves: they needn't be the picture's.
        val text = asked + "\n" + readText
        for (hit in once(asked).take(SEARCH_DEPTH)) {
            for ((title, artist) in readings) {
                if (verdict(title, artist, text, titleOf(hit), artistOf(hit)) == ImageVerdict.Found) {
                    return JudgedSong(ImageVerdict.Found, hit, title, artist)
                }
            }
        }
        var review: JudgedSong<T>? = null
        for ((title, artist) in readings.take(MAX_READINGS)) {
            val candidate = SongCandidate(title, artist, CandidateRule.Labeled)
            val judged = judge(candidate, text, once, titleOf, artistOf, searchSongs)
            if (judged.verdict == ImageVerdict.Found) return judged
            if (judged.verdict == ImageVerdict.Review && review == null) review = judged
        }
        return review ?: JudgedSong(ImageVerdict.NotFound, null, asked, null)
    }

    /**
     * How [words] can be read, likeliest first: a title and its artist where a line ends, the same the other way round,
     * all of it one title, then every other place to part them.
     */
    private fun readingsOf(words: String, lineBreaks: List<Int>): List<Pair<String, String?>> {
        val parts = words.split(Regex("""\s+""")).filter(String::isNotEmpty)
        fun parted(at: Int) = parts.take(at).joinToString(" ") to parts.drop(at).joinToString(" ")
        val all = 1 until parts.size
        val byLine = lineBreaks.runningReduce(Int::plus).dropLast(1).filter { it in all }
        val likely = byLine.ifEmpty { all.filter { parts.size == 2 } }
        return buildList {
            likely.forEach { at ->
                val (a, b) = parted(at)
                add(a to b)
                add(b to a)
            }
            add(words to null)
            all.filterNot { it in likely }.forEach { at ->
                val (a, b) = parted(at)
                add(a to b)
                add(b to a)
            }
        }
    }

    /**
     * The verdict on a song ([trackTitle] by [trackArtist]) for a candidate [title] by [artist] read off a picture.
     * A name that says who sings it is found only by that artist: the picture naming another one elsewhere (周杰伦 a
     * few rows down a playlist) says nothing about this row. A name without one is found by an artist the picture
     * names anywhere. A title that is the song's only without its subtitle ("Cherish" for "Cherish (My Love)") or
     * only with a misread character put right ([nearlyTheTitle]) is never more than [ImageVerdict.Review].
     */
    fun verdict(title: String, artist: String?, readText: String, trackTitle: String?, trackArtist: String?): ImageVerdict {
        val titleScore = matching.titleSimilarity(title, trackTitle)
        if (titleScore < TITLE_NEAR) return if (nearlyTheTitle(title, trackTitle)) ImageVerdict.Review else ImageVerdict.NotFound
        val artistAgrees = if (artist.isNullOrBlank()) {
            artistNamedIn(readText, trackArtist)
        } else {
            matching.artistSimilarity(artist, trackArtist) >= ARTIST_SURE
        }
        return if (titleScore >= TITLE_SURE && artistAgrees) ImageVerdict.Found else ImageVerdict.Review
    }

    /**
     * Whether [title] is [trackTitle] once a subtitle in brackets or after a dash is left off either one ("Cherish"
     * and "Cherish (My Love)", a cover's "Cherish (My Lov" cut off by its edge), or once characters a reader mixes up
     * are taken as one ([OcrConfusables]: 藩多粒 for 潘多拉). Two letters at least: one character is anything's near
     * miss.
     */
    fun nearlyTheTitle(title: String, trackTitle: String?): Boolean {
        if (trackTitle.isNullOrBlank()) return false
        val bare = withoutSubtitle(title)
        val trackBare = withoutSubtitle(trackTitle)
        if (lettersIn(bare) < 2 || lettersIn(trackBare) < 2) return false
        if ((bare != title.trim() || trackBare != trackTitle.trim()) && matching.titleSimilarity(bare, trackBare) >= TITLE_SURE) return true
        val a = OcrConfusables.fold(bare)
        val b = OcrConfusables.fold(trackBare)
        return (a != bare || b != trackBare) && matching.titleSimilarity(a, b) >= TITLE_NEAR
    }

    /**
     * Whether a candidate's answer is shown: a weak one ([SongCandidate.weak]: big letters alone, one Latin word) only
     * when a search found it (found or to check); a not-found weak one ("qhe" off a keyboard) is left out quietly.
     */
    fun keeps(candidate: SongCandidate, verdict: ImageVerdict?): Boolean =
        !candidate.weak || (verdict != null && verdict != ImageVerdict.NotFound)

    /** Whether one of [artist]'s names (a "A & B" line split) is written in [text], however it was cased. */
    fun artistNamedIn(text: String, artist: String?): Boolean {
        if (artist.isNullOrBlank()) return false
        val haystack = ImageNoise.fold(text).replace(" ", "")
        return matching.splitArtists(artist).map { ImageNoise.fold(it).replace(" ", "") }
            .any { it.length >= 2 && it in haystack }
    }

    private fun lettersIn(text: String): Int = text.count(Char::isLetterOrDigit)

    /** [title] without a subtitle: in brackets (closed or cut off at the end), or after a spaced dash. */
    private fun withoutSubtitle(title: String): String =
        title.replace(CLOSED_PART, " ").replace(OPEN_PART, " ").replace(DASH_PART, "").trim()

    companion object {
        private val CLOSED_PART = Regex("""[(\[（【〔][^)\]）】〕]*[)\]）】〕]""")
        private val OPEN_PART = Regex("""\s*[(\[（【〔][^)\]）】〕]*$""")
        private val DASH_PART = Regex("""\s+[-–—~～]\s+.*$""")

        /** How many of a search's songs are weighed. */
        const val SEARCH_DEPTH = 8

        /** How many of a title-only search's songs are weighed (one page of a service's answer; no more searches). */
        const val TITLE_SEARCH_DEPTH = 25

        /** How long one account gets to answer for one name before it counts as not reached. */
        const val ACCOUNT_TIMEOUT_MS = 15_000L

        /** How many readings of a listener's words are searched for on their own. */
        private const val MAX_READINGS = 3

        private const val TITLE_SURE = 0.9
        private const val TITLE_NEAR = 0.75
        private const val ARTIST_SURE = 0.6
    }
}
