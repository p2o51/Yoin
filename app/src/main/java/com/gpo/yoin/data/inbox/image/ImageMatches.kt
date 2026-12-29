package com.gpo.yoin.data.inbox.image

import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.shared.inbox.image.ImageNoise
import com.gpo.yoin.shared.inbox.image.OcrLine
import kotlinx.serialization.Serializable

/*
 * What each account has for a song of a picture (YOI-226: the page plays the songs from the account the listener
 * chooses, and each account has its own answer). [ImageSong]'s own fields hold one of them, the best (what the wall
 * shows); the others wait in [ImageSong.matches].
 */

/** One account's answer: [state] as [ImageSong.state], and the song it has. [saved], [fixed]: as there, for this one. */
@Serializable
data class ImageMatch(
    val state: String,
    val provider: String? = null,
    val mediaId: String? = null,
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val coverKey: String? = null,
    val durationSec: Int? = null,
    val saved: Boolean = false,
    val fixed: Boolean = false,
) {
    val found: Boolean get() = state == ImageSong.FOUND && mediaId != null

    companion object {
        val NONE = ImageMatch(ImageSong.NOT_FOUND)

        fun of(track: Track, state: String, saved: Boolean = false, fixed: Boolean = false) = ImageMatch(
            state = state,
            provider = track.id.provider,
            mediaId = track.id.rawId,
            title = track.title,
            artist = track.artist,
            album = track.album,
            coverKey = CoverRef.toStorageKey(track.coverArt),
            durationSec = track.durationSec,
            saved = saved,
            fixed = fixed,
        )
    }
}

/** Words of the picture a song was put together from: [start] until [end] in [line]. */
@Serializable
data class ImageSpan(val line: Int, val start: Int, val end: Int)

/** Every account's answer, by its id; an account that isn't here wasn't asked, or didn't answer. */
val ImageSong.answers: Map<String, ImageMatch>
    get() = profileId?.let { matches + (it to match()) } ?: matches

private fun ImageSong.match() =
    ImageMatch(state, provider, mediaId, title, artist, album, coverKey, durationSec, saved, fixed)

/** This song as [profileId]'s account has it; [ImageSong.UNLOOKED] when that account hasn't answered. */
fun ImageSong.inAccount(profileId: String): ImageSong =
    if (this.profileId == profileId) this else with(profileId, matches[profileId] ?: ImageMatch(ImageSong.UNLOOKED)).copy(matches = answers - profileId)

private fun ImageSong.with(profileId: String?, match: ImageMatch): ImageSong = copy(
    state = match.state,
    profileId = profileId,
    provider = match.provider,
    mediaId = match.mediaId,
    title = match.title,
    artist = match.artist,
    album = match.album,
    coverKey = match.coverKey,
    durationSec = match.durationSec,
    saved = match.saved,
    fixed = match.fixed,
)

/** With [answers] taken in: the song's own fields are the best of all there are (the one they were, among equals). */
fun ImageSong.withAnswers(answers: Map<String, ImageMatch>): ImageSong {
    val all = this.answers + answers
    if (all.isEmpty()) return this
    val best = all.entries.minWith(compareBy({ rank(it.value) }, { it.key != profileId }))
    // Nowhere: no account's in particular.
    if (best.value.mediaId == null) return with(null, ImageMatch(best.value.state)).copy(matches = all)
    return with(best.key, best.value).copy(matches = all - best.key)
}

fun ImageSong.withAnswer(profileId: String, match: ImageMatch): ImageSong = withAnswers(mapOf(profileId to match))

private fun rank(match: ImageMatch): Int = when {
    match.found -> 0
    match.mediaId != null -> 1
    else -> 2
}

/**
 * [track] is the song, in [profileId]'s account (the listener picked it). What the other accounts found by themselves was
 * for the name as it was read, so they are asked again, for this song; what was picked or kept there stays. Another song
 * than before isn't in the library because the old one was.
 */
fun ImageSong.corrected(profileId: String, track: Track): ImageSong {
    val before = answers[profileId]
    val same = before?.mediaId == track.id.rawId && before.provider == track.id.provider
    val others = if (same) answers else answers.filter { (id, it) -> id == profileId || it.fixed || it.saved }
    val match = ImageMatch.of(track, ImageSong.FOUND, saved = same && before?.saved == true, fixed = true)
    return with(null, ImageMatch(ImageSong.UNLOOKED)).copy(matches = others, dismissed = false).withAnswer(profileId, match)
}

/** The account's answer changed ([change]); as it was when that account has none. */
fun ImageSong.changed(profileId: String, change: (ImageMatch) -> ImageMatch): ImageSong =
    answers[profileId]?.let { withAnswer(profileId, change(it)) } ?: this

/** The listener had a hand in it: kept, picked or put right in some account. */
val ImageSong.touched: Boolean get() = answers.values.any { it.saved || it.fixed }

/** Whether [words] name this song: the same ones it was added with or read by, or what was found for them. */
fun ImageSong.reads(words: String): Boolean {
    val asked = letters(words)
    if (asked.isEmpty()) return false
    val names = listOf(this.words to null, candidateTitle to candidateArtist) + answers.values.map { it.title to it.artist }
    return names.any { (title, artist) ->
        val t = letters(title.orEmpty())
        val a = letters(artist.orEmpty())
        t.isNotEmpty() && (asked == t || asked == t + a || asked == a + t)
    }
}

private fun letters(text: String): String = ImageNoise.fold(text).filter(Char::isLetterOrDigit)

/** Added by hand, its words looked for again in [lines]: the picture was read anew, and its lines are others now. */
fun ImageSong.readAgain(lines: List<OcrLine>): ImageSong {
    val names = listOfNotNull(words ?: candidateTitle, title, artist).map(::letters)
    val own = lines.indices.filter { i ->
        letters(lines[i].text).let { line -> line.length > 1 && names.any { name -> name.length > 1 && (line in name || name in line) } }
    }
    return copy(lines = own, spans = emptyList())
}

/** The provider's own id of the song, once there is one. */
val ImageSong.id: MediaId? get() = provider?.let { p -> mediaId?.let { MediaId(p, it) } }
