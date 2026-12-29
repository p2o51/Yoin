package com.gpo.yoin.data.inbox.image

import com.gpo.yoin.data.inbox.InboxAccounts
import com.gpo.yoin.data.local.InboxImageRow
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.transfer.TrackMatcher
import com.gpo.yoin.shared.inbox.image.CandidateRule
import com.gpo.yoin.shared.inbox.image.ImageNoise
import com.gpo.yoin.shared.inbox.image.ImageSongJudge
import com.gpo.yoin.shared.inbox.image.ImageSongMatching
import com.gpo.yoin.shared.inbox.image.ImageVerdict
import com.gpo.yoin.shared.inbox.image.JudgedSong
import com.gpo.yoin.shared.inbox.image.SongCandidate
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
 * many of them each of its lines gave), not a name the app read by itself: it outlives a new reading.
 *
 * [also]: where else on the picture it is named.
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
) {
    val found: Boolean get() = state == FOUND && mediaId != null

    /** What to search for it again (换一首): the words read. */
    val query: String get() = words ?: listOfNotNull(candidateTitle, candidateArtist).joinToString(" ")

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
 * can't be reached counts as no answer, and when no account answered at all the whole check is left for later (null).
 */
class ImageSongFinder(
    private val accounts: InboxAccounts,
    /** How long one account gets for one name before it counts as not reached ([ImageSongJudge.find]). */
    private val accountTimeoutMs: Long = ImageSongJudge.ACCOUNT_TIMEOUT_MS,
) {

    /** A search hit in one account: the [track] and the service it came from. */
    private data class Hit(val track: Track, val provider: String)

    /** Whether there is any account to look in (none: [find]'s null is no account to ask, not none answering). */
    suspend fun hasAccounts(): Boolean = accounts.profiles().isNotEmpty()

    /** Each candidate with every account's answer to it (one that found it for sure ends the asking). */
    suspend fun find(candidates: List<SongCandidate>, readText: String): List<ImageSong>? {
        val profiles = accounts.profiles()
        val answers = HashMap<Pair<SongCandidate, String>, ImageMatch>()
        val found = judge.find(candidates, profiles, accountTimeoutMs) { profile, candidate ->
            accounts.withSource(profile.id) { source ->
                judged(source, candidate, readText).also { answers[candidate to profile.id] = it.match() }
            }
        } ?: return null
        return candidates.zip(found).mapNotNull { (candidate, best) ->
            val judged = best?.second
            val hit = judged?.hit
            // A weak name (big letters alone, one Latin word: "qhe" off a keyboard) shows only once a search finds it.
            if (!judge.keeps(candidate, judged?.takeIf { hit != null }?.verdict)) return@mapNotNull null
            ImageSong(
                key = candidate.key,
                candidateTitle = judged?.takeIf { hit != null }?.title ?: candidate.title,
                candidateArtist = if (hit != null) judged.artist else candidate.artist,
                state = ImageSong.NOT_FOUND,
                lines = candidate.lines,
            ).withAnswers(profiles.mapNotNull { p -> answers[candidate to p.id]?.let { p.id to it } }.toMap())
        }
    }

    /**
     * What [profileId]'s account has for [song]: by the song another account was told it is, or found for sure; else by
     * the words it was added with, or the name read. Null when that account couldn't be asked. Throws only on cancellation.
     */
    suspend fun answerIn(profileId: String, song: ImageSong, readText: String): ImageMatch? = try {
        withTimeoutOrNull(accountTimeoutMs) {
            accounts.withSource(profileId) { source ->
                val known = song.answers.values.filter { it.found && it.title != null }.sortedBy { !it.fixed }.firstOrNull()
                val byName = known?.let { judged(source, SongCandidate(it.title!!, it.artist, CandidateRule.Labeled), readText).match() }
                when {
                    byName?.mediaId != null -> byName
                    song.words != null -> judgedWords(source, song.words, song.wordsPerLine, readText).match()
                    byName != null -> byName
                    else -> judged(source, SongCandidate(song.candidateTitle, song.candidateArtist, CandidateRule.Labeled), readText).match()
                }
            }
        }
    } catch (c: CancellationException) {
        throw c
    } catch (_: Exception) {
        null
    }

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
