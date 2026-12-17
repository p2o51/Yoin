package com.gpo.yoin.data.inbox.image

import com.gpo.yoin.data.inbox.InboxAccounts
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.transfer.TrackMatcher
import com.gpo.yoin.shared.inbox.image.ImageSongJudge
import com.gpo.yoin.shared.inbox.image.ImageSongMatching
import com.gpo.yoin.shared.inbox.image.ImageVerdict
import com.gpo.yoin.shared.inbox.image.SongCandidate
import kotlin.coroutines.cancellation.CancellationException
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
 * [dismissed]: torn off (✕); [fixed]: picked by hand (改).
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
) {
    val found: Boolean get() = state == FOUND && mediaId != null

    /** What to search for it again (改, 换一首): the words read. */
    val query: String get() = listOfNotNull(candidateTitle, candidateArtist).joinToString(" ")

    companion object {
        // ImageVerdict's codes.
        const val FOUND = "found"
        const val REVIEW = "review"
        const val NOT_FOUND = "not_found"

        private val json = Json { ignoreUnknownKeys = true }
        private val serializer = ListSerializer(serializer())

        fun encode(songs: List<ImageSong>): String = json.encodeToString(serializer, songs)

        fun decode(raw: String?): List<ImageSong> =
            raw?.let { runCatching { json.decodeFromString(serializer, it) }.getOrNull() }.orEmpty()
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
class ImageSongFinder(private val accounts: InboxAccounts) {

    /** A search hit in one account: the [track] and the service it came from. */
    private data class Hit(val track: Track, val provider: String)

    suspend fun find(candidates: List<SongCandidate>, readText: String): List<ImageSong>? {
        val profiles = accounts.profiles()
        val found = judge.find(candidates, profiles) { profile, candidate ->
            accounts.withSource(profile.id) { source ->
                judge.judge(
                    candidate = candidate,
                    readText = readText,
                    search = { query -> source.library().search(query).tracks.map { Hit(it, source.id) } },
                    titleOf = { it.track.title },
                    artistOf = { it.track.artist },
                )
            }
        } ?: return null
        return candidates.zip(found).mapNotNull { (candidate, best) ->
            val judged = best?.second
            val hit = judged?.hit
            // A weak name (big letters alone, one Latin word: "qhe" off a keyboard) shows only once a search finds it.
            if (!judge.keeps(candidate, judged?.takeIf { hit != null }?.verdict)) return@mapNotNull null
            if (judged == null || hit == null) {
                ImageSong(candidate.key, candidate.title, candidate.artist, ImageSong.NOT_FOUND, candidate.lines)
            } else {
                songOf(candidate, judged.verdict.code, hit.track, best.first.id, hit.provider, judged.title, judged.artist)
            }
        }
    }

    /**
     * [song] in [profileId]'s account (全部收进歌单 adds to the account in use): its own id when it was found there, else
     * the first of that account's search hits sure to be it (the shared verdict: found, with the artist the song has,
     * or one [readText] names). Null when that account hasn't it, or couldn't be asked. Throws only on cancellation.
     */
    suspend fun idIn(profileId: String, song: ImageSong, readText: String): MediaId? {
        val provider = song.provider
        val mediaId = song.mediaId
        if (song.profileId == profileId && provider != null && mediaId != null) return MediaId(provider, mediaId)
        val title = song.title ?: return null
        return try {
            accounts.withSource(profileId) { source ->
                source.library().search(listOfNotNull(title, song.artist).joinToString(" ")).tracks
                    .take(SEARCH_DEPTH)
                    .firstOrNull { judge.verdict(title, song.artist, readText, it.title, it.artist) == ImageVerdict.Found }
                    ?.id
            }
        } catch (c: CancellationException) {
            throw c
        } catch (_: Exception) {
            null
        }
    }

    /** The search results for [query] in each account, the one in use first: the 改 picker's list. */
    suspend fun choices(query: String, perAccount: Int = 5): List<ImageSongChoice> = accounts.profiles().flatMap { profile ->
        try {
            accounts.withSource(profile.id) { source ->
                source.library().search(query).tracks.take(perAccount).map { ImageSongChoice(profile.id, it) }
            }.orEmpty()
        } catch (c: CancellationException) {
            throw c
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun songOf(
        candidate: SongCandidate,
        state: String,
        track: Track,
        profileId: String,
        provider: String,
        title: String,
        artist: String?,
    ) = ImageSong(
        key = candidate.key,
        candidateTitle = title,
        candidateArtist = artist,
        state = state,
        lines = candidate.lines,
        profileId = profileId,
        provider = provider,
        mediaId = track.id.rawId,
        title = track.title,
        artist = track.artist,
        album = track.album,
        coverKey = CoverRef.toStorageKey(track.coverArt),
        durationSec = track.durationSec,
    )

    /** This app's [TrackMatcher], as the verdicts always used it. */
    private object AppMatching : ImageSongMatching {
        override fun titleSimilarity(a: String?, b: String?): Double = TrackMatcher.titleSimilarity(a, b)

        override fun artistSimilarity(a: String?, b: String?): Double = TrackMatcher.artistSimilarity(a, b)

        override fun splitArtists(artist: String): List<String> = TrackMatcher.splitArtists(artist)
    }

    companion object {
        private val judge = ImageSongJudge(AppMatching)

        /** How many of a search's songs are weighed. */
        const val SEARCH_DEPTH = ImageSongJudge.SEARCH_DEPTH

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
