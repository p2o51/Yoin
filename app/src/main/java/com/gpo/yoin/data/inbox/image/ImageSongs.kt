package com.gpo.yoin.data.inbox.image

import com.gpo.yoin.data.inbox.InboxAccounts
import com.gpo.yoin.data.inbox.InboxMatcher
import com.gpo.yoin.data.inbox.LinkedPlaylistReader
import com.gpo.yoin.data.local.InboxImageRow
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.transfer.TrackMatcher
import com.gpo.yoin.shared.inbox.image.AccountAsking
import com.gpo.yoin.shared.inbox.image.CandidateRule
import com.gpo.yoin.shared.inbox.image.ImageNoise
import com.gpo.yoin.shared.inbox.image.ImageSongJudge
import com.gpo.yoin.shared.inbox.image.ImageSongMatching
import com.gpo.yoin.shared.inbox.image.ImageVerdict
import com.gpo.yoin.shared.inbox.image.JudgedSong
import com.gpo.yoin.shared.inbox.image.SongCandidate
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * A name read off an Inbox image and what Yoin's search made of it (YOI-97). Every candidate keeps a state the
 * listener can see: [FOUND] (one confident match: a sticker on the wall), [REVIEW] (a likely song, not sure enough:
 * the same title by someone the picture doesn't name, say) and [NOT_FOUND]. Nothing is dropped quietly.
 *
 * The song is the one in [profileId]'s account ([provider], [mediaId]); [coverKey] is its cover there
 * ([CoverRef.toStorageKey]: a public URL, or an id only that account draws). [saved]: put in that library from here;
 * [dismissed]: torn off (✕); [fixed]: picked by hand (改). What the other accounts have is in [matches].
 *
 * [added]: put on the list by the listener out of the picture's [words] ([spans]: where they stand; [wordsPerLine]: how
 * many of them each of its lines gave), not a name the app read by itself: it outlives a new reading. [addedAt]: when, the
 * newest on top.
 *
 * [also]: where else on the picture it is named.
 *
 * [from]: the text it came in with, copied in another app ([com.gpo.yoin.data.local.InboxCopiedRow]); [swappable]: that
 * text didn't say which of the two names is the title. [link]: the link it came by.
 */
@Serializable
data class ImageSong(
    val key: String,
    val candidateTitle: String,
    val candidateArtist: String? = null,
    val state: String,
    val lines: List<Int> = emptyList(),
    val profileId: String? = null,
    val provider: String? = null,
    val mediaId: String? = null,
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val coverKey: String? = null,
    val durationSec: Int? = null,
    val saved: Boolean = false,
    val dismissed: Boolean = false,
    val fixed: Boolean = false,
    val matches: Map<String, ImageMatch> = emptyMap(),
    val added: Boolean = false,
    val words: String? = null,
    val spans: List<ImageSpan> = emptyList(),
    val wordsPerLine: List<Int> = emptyList(),
    val also: List<ImagePlace> = emptyList(),
    val addedAt: Long? = null,
    val from: String? = null,
    val swappable: Boolean = false,
    val link: SongLink? = null,
) {
    val found: Boolean get() = state == FOUND && mediaId != null

    /** What to search for it again (换一首): the words read. */
    val query: String get() = words ?: listOfNotNull(candidateTitle, candidateArtist).joinToString(" ")

    /** What it is called before an account has it: its title and artist where they are known apart, else its words. */
    val calledTitle: String get() = if (added && words == null) candidateTitle.ifEmpty { link?.host.orEmpty() } else query
    val calledArtist: String? get() = candidateArtist.takeIf { added && words == null }

    /** Not a name the app read off the picture: the listener put it there. */
    val byHand: Boolean get() = added || key.startsWith(BY_HAND)

    /** As the player takes it; null when no song was found for it. */
    fun toTrack(): Track? = Track(
        id = MediaId(provider ?: return null, mediaId ?: return null),
        title = title ?: candidateTitle,
        artist = artist,
        artistId = null,
        album = album,
        albumId = null,
        coverArt = coverKey?.let(CoverRef::fromStorageKey),
        durationSec = durationSec,
        trackNumber = null,
        year = null,
        genre = null,
        userRating = null,
    )

    /**
     * What 改 opens searching for: the song a search turned up for it (水时计 by 乐正绫, not the misread "水时计 冈乐正续"
     * that finds nothing), else the words read.
     */
    val fixQuery: String get() = title?.takeIf { mediaId != null }?.let { listOfNotNull(it, artist).joinToString(" ") } ?: query

    companion object {
        // ImageVerdict's codes.
        const val FOUND = "found"
        const val REVIEW = "review"
        const val NOT_FOUND = "not_found"

        /** A name picked out but not looked for yet: no account could be asked ([InboxImageRow.SONGS_UNREACHED]). */
        const val UNLOOKED = "unlooked"

        /** The key of a song picked for words of the picture before there was [ImageSong.added]. */
        private const val BY_HAND = "hand:"

        private const val ADDED = "add:"
        private const val LINKED = "link:"

        /** A song put together from [words]: all of them are its key, so one title by two artists is two songs. */
        fun added(words: String, wordsPerLine: List<Int> = emptyList(), spans: List<ImageSpan> = emptyList()): ImageSong {
            val said = words.trim().replace(Regex("\\s+"), " ")
            return ImageSong(
                key = ADDED + ImageNoise.fold(said),
                candidateTitle = said,
                state = UNLOOKED,
                lines = spans.map { it.line }.distinct(),
                added = true,
                words = said,
                spans = spans,
                wordsPerLine = wordsPerLine,
            )
        }

        /** A song of a copied text: its title and artist are known apart, unless the text gave the title alone. */
        fun copied(title: String, artist: String?, swappable: Boolean = false, from: String? = null): ImageSong =
            if (artist == null) {
                added(title).copy(from = from)
            } else {
                added("$title $artist").copy(candidateTitle = title, candidateArtist = artist, words = null, swappable = swappable, from = from)
            }

        /** A song that came as a link: its service is asked what it is. */
        fun linked(key: String, url: String) =
            ImageSong(key = LINKED + key, candidateTitle = "", state = UNLOOKED, added = true, link = SongLink(url))

        /** [candidate] as a name not looked for yet. */
        fun unlooked(candidate: SongCandidate) =
            ImageSong(candidate.key, candidate.title, candidate.artist, UNLOOKED, candidate.lines)

        private val json = Json { ignoreUnknownKeys = true }
        private val serializer = ListSerializer(serializer())

        fun encode(songs: List<ImageSong>): String = json.encodeToString(serializer, songs)

        fun decode(raw: String?): List<ImageSong> =
            raw?.let { runCatching { json.decodeFromString(serializer, it) }.getOrNull() }.orEmpty()
    }
}

/**
 * A name picked out of a picture's words, as it is kept ([InboxImageRow.namesJson]): what a model (or the rules) said,
 * so a look-up that failed is tried again without asking the model again.
 */
@Serializable
data class ImageName(
    val title: String,
    val artist: String? = null,
    val album: String? = null,
    val rule: String,
    val lines: List<Int> = emptyList(),
    val swappable: Boolean = false,
    val doubtful: Boolean = false,
    val sharesTitle: Boolean = false,
) {
    fun candidate() = SongCandidate(
        title = title,
        artist = artist,
        rule = CandidateRule.entries.firstOrNull { it.name == rule } ?: CandidateRule.Model,
        lines = lines,
        swappable = swappable,
        album = album,
        doubtful = doubtful,
        sharesTitle = sharesTitle,
    )

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        private val serializer = ListSerializer(serializer())

        fun of(candidate: SongCandidate) =
            ImageName(
                candidate.title, candidate.artist, candidate.album, candidate.rule.name, candidate.lines, candidate.swappable,
                candidate.doubtful, candidate.sharesTitle,
            )

        fun encode(candidates: List<SongCandidate>): String = json.encodeToString(serializer, candidates.map(::of))

        /** The names kept; null when none were (not picked out yet, or kept before there was a place for them). */
        fun decode(raw: String?): List<SongCandidate>? =
            raw?.let { runCatching { json.decodeFromString(serializer, it) }.getOrNull() }?.map { it.candidate() }
    }
}

/** A song a search turned up for a candidate, as the 改 picker lists it. */
data class ImageSongChoice(val profileId: String, val track: Track) {
    val versionTags: Set<String> get() = TrackMatcher.versionTags(track.title)
}

/**
 * Looks the candidates up in the listener's accounts, the one in use first, with each service's own search, and
 * judges each hit by the shared rules ([ImageSongJudge]: found, to check, not found), with this app's own
 * [TrackMatcher]. Stops at the first account that finds it for sure. Throws only on cancellation; an account that
 * can't be reached counts as no answer, and a name no account answered for is left for later: it isn't "not found".
 */
class ImageSongFinder(
    private val accounts: InboxAccounts,
    /** How long one account gets for one name before it counts as not reached ([ImageSongJudge.find]). */
    private val accountTimeoutMs: Long = ImageSongJudge.ACCOUNT_TIMEOUT_MS,
    /** Every picture's questions, and the page's: a few at a time to each account, none while it wants to be left alone. */
    private val asking: AccountAsking = AccountAsking(restOf = LinkedPlaylistReader::rateLimitWaitMs),
) {

    /** A search hit in one account: the [track] and the service it came from. */
    private data class Hit(val track: Track, val provider: String)

    /** Whether there is any account to look in (none: nothing [find] leaves is worth trying again). */
    suspend fun hasAccounts(): Boolean = accounts.profiles().isNotEmpty()

    /**
     * What a look-up came to. [settled]: each name answered, with its song (null: a weak name no search backed, not
     * shown). [left]: the names still to be asked about, with what is known so far; [restMs]: in how long, when an
     * account asked to be left alone; [failed]: some for another reason.
     */
    class Looked(val settled: Map<SongCandidate, ImageSong?>, val left: Map<SongCandidate, ImageSong>, val restMs: Long?, val failed: Boolean) {
        /** The songs to show; null when no account answered for any name. */
        val songs: List<ImageSong>? get() = if (settled.isEmpty() && left.isNotEmpty()) null else settled.values.filterNotNull()
    }

    /**
     * Each candidate with every account's answer to it (one that found it for sure ends the asking). What isn't
     * answered in [timeoutMs] is left, and so is a name an account that rests may have.
     */
    suspend fun find(candidates: List<SongCandidate>, readText: String, timeoutMs: Long = Long.MAX_VALUE): Looked {
        val profiles = accounts.profiles()
        val answers: MutableMap<Pair<SongCandidate, String>, ImageMatch> = ConcurrentHashMap()
        val best: MutableMap<SongCandidate, JudgedSong<Hit>> = ConcurrentHashMap()
        val rests: MutableMap<SongCandidate, Long> = ConcurrentHashMap()
        withTimeoutOrNull(timeoutMs) {
            judge.find<Profile, Hit>(
                candidates = candidates,
                accounts = profiles,
                timeoutMs = accountTimeoutMs,
                asking = asking,
                idOf = { it.id },
                readText = readText,
                onAnswer = { candidate, found, restMs ->
                    restMs?.let { rests[candidate] = it }
                    found?.let { best[candidate] = it.second }
                },
            ) { profile, candidate ->
                accounts.withSource(profile.id) { source ->
                    judged(source, candidate, readText).also { answers[candidate to profile.id] = it.match() }
                }
            }
        }
        fun songOf(candidate: SongCandidate, judged: JudgedSong<Hit>?): ImageSong {
            val hit = judged?.hit
            return ImageSong(
                key = candidate.key,
                candidateTitle = if (hit != null) judged.title else candidate.title,
                candidateArtist = if (hit != null) judged.artist else candidate.artist,
                state = ImageSong.UNLOOKED,
                lines = candidate.lines,
            )
        }
        val settled = LinkedHashMap<SongCandidate, ImageSong?>()
        val left = LinkedHashMap<SongCandidate, ImageSong>()
        for (candidate in candidates) {
            val judged = best[candidate]
            val known = profiles.mapNotNull { p -> answers[candidate to p.id]?.let { p.id to it } }.toMap()
            if (judged == null || judged.hit == null && candidate in rests) {
                left[candidate] = songOf(candidate, null).copy(matches = known)
            } else {
                // A weak name (big letters alone, one Latin word: "qhe" off a keyboard) shows only once a search finds it.
                settled[candidate] = songOf(candidate, judged).withAnswers(known)
                    .takeIf { judge.keeps(candidate, judged.takeIf { it.hit != null }?.verdict) }
            }
        }
        return Looked(settled, left, restMs = left.keys.mapNotNull { rests[it] }.minOrNull(), failed = left.keys.any { it !in rests })
    }

    /** How long [profileId]'s account still wants to be left alone; 0: it can be asked. */
    suspend fun restMs(profileId: String): Long = asking.restMs(profileId)

    /**
     * What [profileId]'s account has for [song]: by the song another account was told it is, or found for sure; else by
     * the words it was added with, or the name read. Null when that account couldn't be asked, or rests ([restMs]). Throws
     * only on cancellation.
     */
    suspend fun answerIn(profileId: String, song: ImageSong, readText: String): ImageMatch? {
        val answer = asking.ask(profileId, accountTimeoutMs) {
            accounts.withSource(profileId) { source ->
                val fixed = song.answers.values.any { it.fixed }
                song.link?.takeUnless { fixed }?.let { link -> return@withSource link.answerOn(source.id) ?: byLink(link, source) }
                val known = song.answers.values.filter { it.found && it.title != null }.sortedBy { !it.fixed }.firstOrNull()
                val byName = known?.let { judged(source, SongCandidate(it.title!!, it.artist, CandidateRule.Labeled), readText).match() }
                when {
                    byName?.mediaId != null -> byName
                    song.words != null -> judgedWords(source, song.words, song.wordsPerLine, readText).match()
                    byName != null -> byName
                    else -> judged(
                        source,
                        SongCandidate(song.candidateTitle, song.candidateArtist, CandidateRule.Labeled, swappable = song.swappable),
                        readText,
                    ).match()
                }
            }
        }
        return (answer as? AccountAsking.Answer.Given)?.value
    }

    /** The song a [link] names, on another service: by its recording, else by its names. */
    private suspend fun byLink(link: SongLink, source: MusicSource): ImageMatch =
        matcher.findTrack(link.metadata(), source)?.let { ImageMatch.of(it, ImageSong.FOUND) } ?: ImageMatch.NONE

    private val matcher = InboxMatcher()

    private suspend fun judged(source: MusicSource, candidate: SongCandidate, readText: String): JudgedSong<Hit> = judge.judge(
        candidate = candidate,
        readText = readText,
        search = { query -> source.library().search(query).tracks.map { Hit(it, source.id) } },
        searchSongs = { query, count -> source.library().searchSongs(query, count).tracks.map { Hit(it, source.id) } },
        titleOf = { it.track.title },
        artistOf = { it.track.artist },
    )

    private suspend fun judgedWords(source: MusicSource, words: String, perLine: List<Int>, readText: String): JudgedSong<Hit> = judge.judgeWords(
        words = words,
        lineBreaks = perLine,
        readText = readText,
        search = { query -> source.library().search(query).tracks.map { Hit(it, source.id) } },
        searchSongs = { query, count -> source.library().searchSongs(query, count).tracks.map { Hit(it, source.id) } },
        titleOf = { it.track.title },
        artistOf = { it.track.artist },
    )

    private fun JudgedSong<Hit>.match(): ImageMatch =
        hit?.let { ImageMatch.of(it.track, verdict.code).copy(provider = it.provider) } ?: ImageMatch.NONE

    /**
     * [song] in [profileId]'s account (全部添加到播放列表): its own id when that account found it, else the first of the
     * account's search hits sure to be it ([answerIn]). Null when that account hasn't it, or couldn't be asked. Throws
     * only on cancellation.
     */
    suspend fun idIn(profileId: String, song: ImageSong, readText: String): MediaId? {
        val here = song.inAccount(profileId)
        if (here.state != ImageSong.UNLOOKED) return here.id.takeIf { here.found }
        return answerIn(profileId, song, readText)?.takeIf { it.found }?.let { MediaId(it.provider!!, it.mediaId!!) }
    }

    /** The search results for [query] in [profileId]'s account: what 换一首 chooses from. Null: it couldn't be asked. */
    suspend fun choices(profileId: String, query: String, count: Int): List<ImageSongChoice>? = try {
        withTimeoutOrNull(accountTimeoutMs) {
            accounts.withSource(profileId) { source ->
                source.library().search(query).tracks.take(count).map { ImageSongChoice(profileId, it) }
            }
        }
    } catch (c: CancellationException) {
        throw c
    } catch (_: Exception) {
        null
    }

    /** This app's [TrackMatcher], as the verdicts always used it. */
    private object AppMatching : ImageSongMatching {
        override fun titleSimilarity(a: String?, b: String?): Double = TrackMatcher.titleSimilarity(a, b)

        override fun artistSimilarity(a: String?, b: String?): Double = TrackMatcher.artistSimilarity(a, b)

        override fun splitArtists(artist: String): List<String> = TrackMatcher.splitArtists(artist)
    }

    companion object {
        private val judge = ImageSongJudge(AppMatching)

        /**
         * [ImageSong.FOUND], [ImageSong.REVIEW] or [ImageSong.NOT_FOUND] for [track] against a candidate [title] by
         * [artist] read off a picture whose whole text is [readText].
         */
        fun verdict(title: String, artist: String?, readText: String, track: Track): String =
            judge.verdict(title, artist, readText, track.title, track.artist).code

        /** Whether one of [artist]'s names (a "A & B" line split) is written in [text], however it was cased. */
        fun artistNamedIn(text: String, artist: String?): Boolean = judge.artistNamedIn(text, artist)
    }
}
