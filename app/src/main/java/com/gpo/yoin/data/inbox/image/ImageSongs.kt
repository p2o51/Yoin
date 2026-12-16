package com.gpo.yoin.data.inbox.image

import com.gpo.yoin.data.inbox.InboxAccounts
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.transfer.TrackMatcher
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
 * judges each hit (Rebecca and the recognition research, 2026-12-16):
 *
 * - [ImageSong.FOUND]: the title matches and so does the artist, either the one the text gives or one the picture
 *   names anywhere (a post that says 米津玄師 above 《さよーならまたいつか！》).
 * - [ImageSong.REVIEW]: the title matches but nothing in the picture says who sings it (a same-title cover is
 *   likely), or the title only nearly matches.
 * - [ImageSong.NOT_FOUND]: nothing near.
 *
 * Stops at the first account that finds it for sure. Throws only on cancellation; an account that can't be reached
 * counts as no answer, and when no account answered at all the whole check is left for later (null).
 */
class ImageSongFinder(private val accounts: InboxAccounts) {

    suspend fun find(candidates: List<SongCandidate>, readText: String): List<ImageSong>? {
        val profiles = accounts.profiles()
        if (profiles.isEmpty()) return null
        var answered = false
        val songs = candidates.map { candidate ->
            var best: ImageSong? = null
            for (profile in profiles) {
                val judged = try {
                    accounts.withSource(profile.id) { source -> judge(candidate, readText, source, profile.id) }
                } catch (c: CancellationException) {
                    throw c
                } catch (_: Exception) {
                    null
                } ?: continue
                answered = true
                if (judged.state == ImageSong.FOUND) {
                    best = judged
                    break
                }
                if (best == null || (best.state == ImageSong.NOT_FOUND && judged.state == ImageSong.REVIEW)) best = judged
            }
            best ?: ImageSong(candidate.key, candidate.title, candidate.artist, ImageSong.NOT_FOUND, candidate.lines)
        }
        return songs.takeIf { answered }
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

    private suspend fun judge(candidate: SongCandidate, readText: String, source: MusicSource, profileId: String): ImageSong {
        val orders = buildList {
            add(candidate.title to candidate.artist)
            if (candidate.swappable && candidate.artist != null) add(candidate.artist to candidate.title)
        }
        var review: Pair<Track, Pair<String, String?>>? = null
        for ((title, artist) in orders) {
            val query = listOfNotNull(title, artist).joinToString(" ")
            val tracks = source.library().search(query).tracks.take(SEARCH_DEPTH).ifEmpty {
                if (artist != null) source.library().search(title).tracks.take(SEARCH_DEPTH) else emptyList()
            }
            for (track in tracks) {
                when (verdict(title, artist, readText, track)) {
                    ImageSong.FOUND -> return songOf(candidate, ImageSong.FOUND, track, profileId, source.id, title, artist)
                    ImageSong.REVIEW -> if (review == null) review = track to (title to artist)
                }
            }
        }
        val near = review ?: return ImageSong(candidate.key, candidate.title, candidate.artist, ImageSong.NOT_FOUND, candidate.lines)
        return songOf(candidate, ImageSong.REVIEW, near.first, profileId, source.id, near.second.first, near.second.second)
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

    companion object {
        /** How many of a search's songs are weighed. */
        const val SEARCH_DEPTH = 8

        private const val TITLE_SURE = 0.9
        private const val TITLE_NEAR = 0.75
        private const val ARTIST_SURE = 0.6

        /**
         * [ImageSong.FOUND], [ImageSong.REVIEW] or [ImageSong.NOT_FOUND] for [track] against a candidate [title] by
         * [artist] read off a picture whose whole text is [readText].
         */
        fun verdict(title: String, artist: String?, readText: String, track: Track): String {
            val titleScore = TrackMatcher.titleSimilarity(title, track.title)
            if (titleScore < TITLE_NEAR) return ImageSong.NOT_FOUND
            val artistSaid = artist != null && TrackMatcher.artistSimilarity(artist, track.artist) >= ARTIST_SURE
            val artistInPicture = artistNamedIn(readText, track.artist)
            return when {
                titleScore >= TITLE_SURE && (artistSaid || artistInPicture) -> ImageSong.FOUND
                else -> ImageSong.REVIEW
            }
        }

        /** Whether one of [artist]'s names (a "A & B" line split) is written in [text], however it was cased. */
        fun artistNamedIn(text: String, artist: String?): Boolean {
            if (artist.isNullOrBlank()) return false
            val haystack = ImageNoise.fold(text).replace(" ", "")
            return TrackMatcher.splitArtists(artist).map { ImageNoise.fold(it).replace(" ", "") }
                .any { it.length >= 2 && it in haystack }
        }
    }
}
