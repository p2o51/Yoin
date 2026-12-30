package com.gpo.yoin.data.inbox.image

import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.transfer.TrackMatcher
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

/** Where the picture names a song: [title] by [artist] as read in [lines], or the words chosen there ([spans]). */
@Serializable
data class ImagePlace(val title: String, val artist: String? = null, val lines: List<Int> = emptyList(), val spans: List<ImageSpan> = emptyList())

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

/** Without the accounts that hadn't it for sure: they are asked again, by what it is called now. */
internal fun ImageSong.foundOnly(): ImageSong {
    val found = answers.filterValues { it.found }
    return if (found.size == answers.size) this else with(null, ImageMatch(ImageSong.UNLOOKED)).copy(matches = emptyMap()).withAnswers(found)
}

/** The listener had a hand in it: kept, picked or put right in some account. */
val ImageSong.touched: Boolean get() = answers.values.any { it.saved || it.fixed }

/** Whether [words] name this song: the same ones it was added with or read by, or what was found for them. */
fun ImageSong.reads(words: String): Boolean {
    val asked = letters(words)
    if (asked.isEmpty()) return false
    val names = listOf(this.words to null, candidateTitle to candidateArtist) + also.map { it.title to it.artist } + answers.values.map { it.title to it.artist }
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
    return copy(lines = own, spans = emptyList(), also = emptyList())
}

/** What an account is asked for it: the words, or the song the listener said it is. */
internal val ImageSong.asked: Any
    get() = listOf(query) + answers.values.filter { it.fixed }.map { it.title to it.artist }.distinct()

// ---- One song, one row: a picture may name it twice, and the listener put it there before it was read ----

/** The picture names it where [other] is, too. */
internal fun ImageSong.alsoAt(other: ImageSong): ImageSong {
    val place = ImagePlace(other.candidateTitle, other.candidateArtist, other.lines, other.spans)
    return copy(also = (also + place + other.also).distinct())
}

/** Whether [title] by [artist] is what it is called at another of its places. */
internal fun ImageSong.alsoNamed(title: String, artist: String?): Boolean =
    also.any { ImageNoise.fold(it.title) == ImageNoise.fold(title) && ImageNoise.fold(it.artist.orEmpty()) == ImageNoise.fold(artist.orEmpty()) }

/** Whether [read], looked up by its name, is still the song the listener settled on. */
internal fun ImageSong.isStill(read: ImageSong): Boolean {
    val picked = answers.filterValues { it.fixed }
    return picked.isEmpty() || picked.any { (id, it) -> read.answers[id]?.let { r -> r.mediaId == it.mediaId && r.provider == it.provider } == true }
}

/** The names read, with one row for a song named twice: a found one takes in the others that are it. */
internal fun List<ImageSong>.oneRowEach(): List<ImageSong> {
    val rows = ArrayList<ImageSong>()
    // The found ones first, so a likely one finds its row wherever it stands; then the picture's order again.
    sortedBy { !it.found }.forEach { song ->
        val at = rows.indexOfFirst { it.found && it.isReadAs(song) }
        if (at < 0) rows += song else rows[at] = rows[at].alsoAt(song)
    }
    return rows.sortedBy { row -> indexOfFirst { it.key == row.key } }
}

/** Whether [other], another name of the picture, is this found song. */
internal fun ImageSong.isReadAs(other: ImageSong): Boolean {
    if (!oneSongAs(other)) return false
    val by = candidateArtist
    val otherBy = other.candidateArtist
    // The same title by two artists, one of whom the account doesn't have: two songs.
    if (by != null && otherBy != null && TrackMatcher.artistSimilarity(by, otherBy) < SAME_ARTIST) return false
    if (candidateTitle.filter(Char::isDigit) != other.candidateTitle.filter(Char::isDigit)) return false
    return other.found || TrackMatcher.titleSimilarity(candidateTitle, other.candidateTitle) >= SAME_TITLE
}

/** Both are one song in some account, and two in none. Another version of it (live, remastered) is another song. */
internal fun ImageSong.oneSongAs(other: ImageSong): Boolean {
    val pairs = answers.mapNotNull { (id, it) -> other.answers[id]?.let { o -> it to o } }.filter { (a, b) -> a.found && b.mediaId != null }
    if (pairs.none { (a, b) -> a.mediaId == b.mediaId } || pairs.any { (a, b) -> b.found && a.mediaId != b.mediaId }) return false
    return TrackMatcher.versionTags(words ?: candidateTitle) == TrackMatcher.versionTags(other.words ?: other.candidateTitle)
}

/**
 * Whether [read], read off the picture by itself, was found as the song a copied text names here: another release of it will
 * do (First Love, First Love (Remastered 2014)), as long as neither was written with a version.
 */
internal fun ImageSong.isFoundAs(read: ImageSong): Boolean =
    from != null && candidateArtist != null && read.answers.values.any { it.found && sameSong(read, it, candidateTitle, candidateArtist) }

/** Whether [title] by [artist], what this song of a text is called or was found as, is what [read] was [found] as. */
internal fun ImageSong.sameSong(read: ImageSong, found: ImageMatch, title: String?, artist: String?): Boolean =
    TrackMatcher.normalizeTitle(title.orEmpty()).let { it.isNotEmpty() && it == TrackMatcher.normalizeTitle(found.title.orEmpty()) } &&
        !artist.isNullOrBlank() && !found.artist.isNullOrBlank() && TrackMatcher.artistSimilarity(artist, found.artist) >= ONE_ARTIST &&
        TrackMatcher.versionTags(query) == TrackMatcher.versionTags(read.query)

/** What the listener put on the list takes in the same song read off the picture by itself; it is never the one to go. */
internal fun List<ImageSong>.takenIn(): List<ImageSong> {
    val own = filter { it.added }.toMutableList()
    if (own.isEmpty()) return this
    val rest = filterNot { it.added }.filter { read ->
        if (read.byHand || read.touched || read.dismissed) return@filter true
        val at = own.indexOfFirst {
            it.alsoNamed(read.candidateTitle, read.candidateArtist) || !it.dismissed && (it.reads(read.query) || it.oneSongAs(read) && read.found || it.isFoundAs(read))
        }
        if (at < 0) return@filter true
        own[at] = own[at].alsoAt(read).let { mine -> mine.withAnswers(read.answers.filterKeys { it !in mine.answers && mine.isStill(read) }) }
        false
    }
    return own + rest
}

private const val SAME_TITLE = .85
private const val SAME_ARTIST = .6

/** Two releases of a song: an artist as good as written the same. */
private const val ONE_ARTIST = .9

/** The provider's own id of the song, once there is one. */
val ImageSong.id: MediaId? get() = provider?.let { p -> mediaId?.let { MediaId(p, it) } }
