package com.gpo.yoin.shared.notes

/*
 * 被提及 (backlinks), pure: for an album (its songs included), a song or an artist, every song note, album note and
 * review that mentions it, newest first. The rules are Android's (app/data/notes/NoteBacklinks.kt) with YOI-100's
 * cross-account rule, lifted here so the desktop (and any port) reads the same list:
 *  - a mention on the target's own provider matches by id; on Spotify / Apple Music also by name, since a
 *    catalogue id and a library id (or a reissue) can be the same record; a Subsonic id stays id-only;
 *  - a mention from another provider (or naming another account whose id means nothing here) matches by name
 *    ([MentionMatcher]);
 *  - a track mention counts toward its album;
 *  - a writing on the target's own page is left out (only when it is the account in use's);
 *  - a writing from another account on this device ([NoteBacklinkWriting.elsewhere]) counts only where its mention
 *    names this item on this account: the target's service, and an id that means the same item on every account
 *    or an `acc` naming the target's account ([countsAcrossAccounts]).
 * Each platform keeps its own payload for a writing ([NoteBacklinkWriting.payload]: where to open it, its cover).
 */

/** What a 被提及 list is for, by Android's ids (MediaId provider + raw id). */
sealed interface NoteBacklinkTarget {
    val provider: String
    val id: String

    /** [tracks]: the album's songs, so a mention of one of them counts toward the album. */
    data class Album(
        override val provider: String,
        override val id: String,
        val title: String,
        val artist: String?,
        val tracks: List<NoteBacklinkTrack> = emptyList(),
    ) : NoteBacklinkTarget

    data class Track(
        override val provider: String,
        override val id: String,
        val title: String,
        val artist: String?,
        val album: String? = null,
    ) : NoteBacklinkTarget

    data class Artist(override val provider: String, override val id: String, val name: String) : NoteBacklinkTarget
}

/** One of an album's songs, as the album's 被提及 reads it. */
data class NoteBacklinkTrack(val provider: String, val id: String, val title: String, val artist: String?)

/** What a writing is. */
enum class NoteBacklinkKind { SongNote, AlbumNote, Review }

/**
 * One writing as the backlink list reads it: what it is ([kind]) and where it sits ([provider], [itemId]: the song a
 * note is on, the album an album note or review is on; [albumId]: a song note's album when known), its words and
 * time, and whether it was written in another account on this device ([elsewhere]). [payload]: the platform's own.
 */
data class NoteBacklinkWriting<T>(
    val kind: NoteBacklinkKind,
    val provider: String,
    val itemId: String,
    val albumId: String?,
    val text: String,
    val at: Long,
    val elsewhere: Boolean,
    val payload: T,
)

/**
 * One 被提及 clipping: the writing, a one-line [snippet] (plain words, " · " between lines), the [mentions] in it that
 * point at the target, and where their names sit in the snippet ([marks]).
 */
data class NoteBacklinkHit<T>(
    val writing: NoteBacklinkWriting<T>,
    val snippet: String,
    val mentions: List<NoteMention>,
    val marks: List<IntRange>,
)

object NoteBacklinks {
    private const val SPOTIFY = "spotify"
    private const val APPLE_MUSIC = "applemusic"

    /** Services whose same-service mentions with another id are also matched by name (catalogue vs library ids, reissues). */
    private val nameMatchedServices = setOf(SPOTIFY, APPLE_MUSIC)

    /**
     * The writings among [writings] that mention [target], newest first. [accountKey]: the key of the account the
     * target belongs to (what a mention's `acc` names), so a mention of another server's song of the same id isn't
     * one; null when not known.
     */
    fun <T> find(writings: List<NoteBacklinkWriting<T>>, target: NoteBacklinkTarget, accountKey: String?): List<NoteBacklinkHit<T>> =
        writings.asSequence()
            .filterNot { !it.elsewhere && owns(target, it) }
            .mapNotNull { writing ->
                if (writing.text.isBlank() || !NoteMarkup.hasMentions(writing.text)) return@mapNotNull null
                val points: (NoteMention) -> Boolean = { mention ->
                    (!writing.elsewhere || countsAcrossAccounts(target, mention, accountKey)) && isMentionedBy(target, mention, accountKey)
                }
                val hits = NoteMarkup.mentions(writing.text).filter(points)
                if (hits.isEmpty()) {
                    null
                } else {
                    val snippet = NoteMarkup.snippetWithMentions(writing.text)
                    val marks = snippet.mentions.filter { points(it.mention) }.map { it.start until it.end }
                    NoteBacklinkHit(writing, snippet.text, hits, marks)
                }
            }
            .sortedWith(compareByDescending<NoteBacklinkHit<T>> { it.writing.at }.thenBy { it.writing.kind }.thenBy { it.writing.itemId })
            .toList()

    /**
     * Whether [mention] points at [target]: by id on the target's provider, by name on any other. On Spotify and
     * Apple Music a same-service mention whose id differs may still be this item, so names are compared there too; a
     * Subsonic id is the server's own and stays id-only. A mention that names another account whose id means nothing
     * here (another Subsonic server's) is matched by name, as another service's is.
     */
    fun isMentionedBy(target: NoteBacklinkTarget, mention: NoteMention, accountKey: String?): Boolean {
        val idFits = MentionAccounts.idFits(mention, MentionAccountRef("", target.provider, accountKey))
        val idMatches = idFits && when (target) {
            is NoteBacklinkTarget.Album -> when (mention.kind) {
                MentionKind.Album -> mention.id == target.id
                MentionKind.Track -> target.tracks.any { it.provider == mention.provider && it.id == mention.id }
                MentionKind.Artist -> false
            }
            is NoteBacklinkTarget.Track -> mention.kind == MentionKind.Track && mention.id == target.id
            is NoteBacklinkTarget.Artist -> mention.kind == MentionKind.Artist && mention.id == target.id
        }
        if (idMatches) return true
        if (idFits && target.provider !in nameMatchedServices) return false
        return when (target) {
            is NoteBacklinkTarget.Album -> when (mention.kind) {
                MentionKind.Album -> MentionMatcher.namesMatchAlbum(mention, target.title, target.artist)
                MentionKind.Track -> MentionMatcher.trackMentionOnAlbum(mention, target.title, target.artist) ||
                    target.tracks.any { MentionMatcher.namesMatchTrack(mention, it.title, it.artist ?: target.artist, target.title) }
                MentionKind.Artist -> false
            }
            is NoteBacklinkTarget.Track -> MentionMatcher.namesMatchTrack(mention, target.title, target.artist, target.album)
            is NoteBacklinkTarget.Artist -> MentionMatcher.namesMatchArtist(mention, target.name)
        }
    }

    /**
     * Whether [mention], written in another account on this device, names an item of the target's account (YOI-100):
     * the target's service, and an id that means the same item on every account (Spotify, an Apple Music catalogue
     * id) or an `acc` naming this account ([accountKey]). A Subsonic id without `acc` meant the writer's own server;
     * another service's item is another account's thing, not matched by name across accounts.
     */
    fun countsAcrossAccounts(target: NoteBacklinkTarget, mention: NoteMention, accountKey: String?): Boolean {
        if (mention.provider != target.provider) return false
        if (MentionAccounts.idIsGlobal(mention.provider, mention.id)) return true
        return accountKey != null && mention.account == accountKey
    }

    /** A writing that already sits on the target's own page. */
    private fun owns(target: NoteBacklinkTarget, w: NoteBacklinkWriting<*>): Boolean {
        if (w.provider != target.provider) return false
        return when (target) {
            is NoteBacklinkTarget.Album -> when (w.kind) {
                NoteBacklinkKind.AlbumNote, NoteBacklinkKind.Review -> w.itemId == target.id
                NoteBacklinkKind.SongNote -> w.albumId == target.id || target.tracks.any { it.provider == w.provider && it.id == w.itemId }
            }
            is NoteBacklinkTarget.Track -> w.kind == NoteBacklinkKind.SongNote && w.itemId == target.id
            is NoteBacklinkTarget.Artist -> false
        }
    }
}
