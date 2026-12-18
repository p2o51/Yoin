package com.gpo.yoin.shared.inbox.image

import com.gpo.yoin.shared.transfer.TrackMatcher
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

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
     * about the rest of the list either). Null for a candidate no account answered; null for the whole list when no
     * account answered at all (the check is left for later). Throws only on cancellation.
     */
    suspend fun <A, T> find(
        candidates: List<SongCandidate>,
        accounts: List<A>,
        timeoutMs: Long = ACCOUNT_TIMEOUT_MS,
        judgeIn: suspend (A, SongCandidate) -> JudgedSong<T>?,
    ): List<Pair<A, JudgedSong<T>>?>? {
        if (accounts.isEmpty()) return null
        var answered = false
        // An account that couldn't be asked (offline, signed out, too slow) isn't waited on again for each name.
        val down = HashSet<Int>()
        val songs = candidates.map { candidate ->
            var best: Pair<A, JudgedSong<T>>? = null
            for ((i, account) in accounts.withIndex()) {
                if (i in down) continue
                val judged = try {
                    // Null: no answer in time, or no account to ask (no source for it): not waited on again.
                    withTimeoutOrNull(timeoutMs) { judgeIn(account, candidate) } ?: run {
                        down += i
                        null
                    }
                } catch (c: CancellationException) {
                    throw c
                } catch (_: Exception) {
                    // A search that failed (offline fails fast; one odd name may fail alone): this name only.
                    null
                } ?: continue
                answered = true
                if (judged.verdict == ImageVerdict.Found) {
                    best = account to judged
                    break
                }
                val sofar = best?.second?.verdict
                if (sofar == null || (sofar == ImageVerdict.NotFound && judged.verdict == ImageVerdict.Review)) {
                    best = account to judged
                }
            }
            best
        }
        return songs.takeIf { answered }
    }

    /**
     * [candidate] in one account: a search for title and artist (the other way round too when the text doesn't say
     * which is which), and when that finds it for no one sure, for the title alone (a service that matches every word
     * finds nothing for "微光 周杰伦"); the first [ImageVerdict.Found] of the first [SEARCH_DEPTH] songs
     * ([TITLE_SEARCH_DEPTH] of a title-only search: a common title's song may be well down the list), else the first
     * [ImageVerdict.Review]. [readText] is the picture's whole text.
     */
    suspend fun <T> judge(
        candidate: SongCandidate,
        readText: String,
        search: suspend (String) -> List<T>,
        titleOf: (T) -> String?,
        artistOf: (T) -> String?,
    ): JudgedSong<T> {
        val orders = buildList {
            add(candidate.title to candidate.artist)
            if (candidate.swappable && candidate.artist != null) add(candidate.artist to candidate.title)
        }
        var review: JudgedSong<T>? = null
        for ((title, artist) in orders) {
            val query = listOfNotNull(title, artist).joinToString(" ")
            val searches = buildList {
                add(suspend { search(query).take(SEARCH_DEPTH) })
                if (artist != null) add(suspend { search(title).take(TITLE_SEARCH_DEPTH) })
            }
            for (hits in searches) {
                for (hit in hits()) {
                    when (verdict(title, artist, readText, titleOf(hit), artistOf(hit))) {
                        ImageVerdict.Found -> return JudgedSong(ImageVerdict.Found, hit, title, artist)
                        ImageVerdict.Review -> if (review == null) review = JudgedSong(ImageVerdict.Review, hit, title, artist)
                        ImageVerdict.NotFound -> Unit
                    }
                }
            }
        }
        return review ?: JudgedSong(ImageVerdict.NotFound, null, candidate.title, candidate.artist)
    }

    /**
     * The verdict on a song ([trackTitle] by [trackArtist]) for a candidate [title] by [artist] read off a picture.
     * A name that says who sings it is found only by that artist: the picture naming another one elsewhere (周杰伦 a
     * few rows down a playlist) says nothing about this row. A name without one is found by an artist the picture
     * names anywhere.
     */
    fun verdict(title: String, artist: String?, readText: String, trackTitle: String?, trackArtist: String?): ImageVerdict {
        val titleScore = matching.titleSimilarity(title, trackTitle)
        if (titleScore < TITLE_NEAR) return ImageVerdict.NotFound
        val artistAgrees = if (artist.isNullOrBlank()) {
            artistNamedIn(readText, trackArtist)
        } else {
            matching.artistSimilarity(artist, trackArtist) >= ARTIST_SURE
        }
        return if (titleScore >= TITLE_SURE && artistAgrees) ImageVerdict.Found else ImageVerdict.Review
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

    companion object {
        /** How many of a search's songs are weighed. */
        const val SEARCH_DEPTH = 8

        /** How many of a title-only search's songs are weighed (one page of a service's answer; no more searches). */
        const val TITLE_SEARCH_DEPTH = 25

        /** How long one account gets to answer for one name before it counts as not reached. */
        const val ACCOUNT_TIMEOUT_MS = 15_000L

        private const val TITLE_SURE = 0.9
        private const val TITLE_NEAR = 0.75
        private const val ARTIST_SURE = 0.6
    }
}
