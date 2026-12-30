package com.gpo.yoin.data.inbox.image

import com.gpo.yoin.data.local.InboxCopiedRow
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.openin.MusicLinkMetadata
import com.gpo.yoin.data.openin.OpenInRouting
import com.gpo.yoin.shared.openin.YoinCopiedLink
import com.gpo.yoin.shared.openin.YoinCopiedTextReader
import com.gpo.yoin.shared.openin.YoinMusicLink
import com.gpo.yoin.shared.openin.YoinMusicLinkKind
import com.gpo.yoin.shared.openin.YoinMusicLinkParser
import com.gpo.yoin.shared.openin.YoinTextLine
import com.gpo.yoin.shared.openin.YoinTextSong
import com.gpo.yoin.shared.openin.YoinTextSongList
import com.gpo.yoin.shared.openin.YoinTextSongRule
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/*
 * What was copied in another app and came back to an entry's pictures (YOI-226), as it is kept: a text with how its
 * lines were read ([InboxCopiedRow.TEXT]), a link to something that is no song ([InboxCopiedRow.LINK]), and the link a
 * song came by ([ImageSong.link]).
 */

private val json = Json { ignoreUnknownKeys = true }

/** A text as it was copied, and its lines as they are read now: by [rule], or put right by hand. */
@Serializable
data class CopiedText(val text: String, val rule: String = YoinTextSongRule.Auto.name, val lines: List<CopiedLine> = emptyList()) {
    val splitBy: YoinTextSongRule get() = YoinTextSongRule.entries.firstOrNull { it.name == rule } ?: YoinTextSongRule.Auto

    /** How many songs it gives. */
    val picked: Int get() = lines.count { it.isSong }

    /** The whole text read again by [rule]: what was put right by hand goes. */
    fun by(rule: YoinTextSongRule): CopiedText = of(text, YoinCopiedTextReader.split(text, rule), rule)

    /** Line [at] left out, or taken: one Yoin found no song in is its title then. */
    fun toggled(at: Int): CopiedText = changed(at) { line ->
        when {
            line.title != null -> line.copy(picked = !line.picked)
            else -> CopiedLine.of(
                line.text,
                YoinCopiedTextReader.line(line.text, splitBy) ?: YoinCopiedTextReader.line(line.text, YoinTextSongRule.WholeLine)
                    ?: YoinTextSong(line.text.trim(), null, line.text, ambiguous = false),
            )
        }
    }

    /** Title and artist of line [at] turned round. */
    fun swapped(at: Int): CopiedText = changed(at, CopiedLine::swapped)

    /** The same for every line that has both. */
    fun swapped(): CopiedText = copy(lines = lines.map(CopiedLine::swapped))

    /** Line [at] and the one after it are one song. */
    fun joined(at: Int): CopiedText {
        val first = lines.getOrNull(at) ?: return this
        val second = lines.getOrNull(at + 1) ?: return this
        val one = CopiedLine.of(first.text + "\n" + second.text, YoinCopiedTextReader.join(first.text, second.text, splitBy))
        return copy(lines = lines.take(at) + one + lines.drop(at + 2))
    }

    /** Line [at] is two, the second from [from] on. */
    fun cut(at: Int, from: Int): CopiedText {
        val line = lines.getOrNull(at) ?: return this
        // What stood between the two belongs to neither.
        val parts = listOf(line.text.take(from).trimEnd { it in BETWEEN || it.isWhitespace() }.trim(), line.text.drop(from).trimStart { it in BETWEEN || it.isWhitespace() }.trim())
        if (parts.any(String::isEmpty)) return this
        return copy(lines = lines.take(at) + parts.map { CopiedLine.of(it, YoinCopiedTextReader.line(it, splitBy)) } + lines.drop(at + 1))
    }

    private fun changed(at: Int, change: (CopiedLine) -> CopiedLine) = copy(lines = lines.mapIndexed { i, line -> if (i == at) change(line) else line })

    fun encode(): String = json.encodeToString(serializer(), this)

    companion object {
        private const val BETWEEN = "/／|｜-–—~·・,，、:："

        fun of(text: String, list: YoinTextSongList, rule: YoinTextSongRule) = CopiedText(text, rule.name, list.lines.map(CopiedLine::of))

        fun decode(row: InboxCopiedRow): CopiedText? = runCatching { json.decodeFromString(serializer(), row.contentJson) }.getOrNull()
    }
}

/** One line of the text. [title] null: Yoin found no song in it. [picked]: its song is on the list. */
@Serializable
data class CopiedLine(
    val text: String,
    val title: String? = null,
    val artist: String? = null,
    val picked: Boolean = title != null,
    /** Nothing said which of the two is the title: both ways are looked for. */
    val ambiguous: Boolean = false,
) {
    val isSong: Boolean get() = picked && title != null

    fun swapped(): CopiedLine = if (title == null || artist == null) this else copy(title = artist, artist = title, ambiguous = false)

    /** The key its song has on the list ([ImageSong.key]); null: none. */
    val songKey: String? get() = title?.let { ImageSong.copied(it, artist).key }

    companion object {
        fun of(line: YoinTextLine) = of(line.text, line.song)

        fun of(text: String, song: YoinTextSong?) = CopiedLine(text, song?.title, song?.artist, song != null, song?.ambiguous == true)
    }
}

/**
 * A link to an album, an artist, a playlist, or a page Yoin doesn't know. What it names is [read] from its service; until
 * then, or when it can't be, it goes by its [host].
 */
@Serializable
data class CopiedLink(
    val url: String,
    val host: String,
    val title: String? = null,
    val artist: String? = null,
    val coverUrl: String? = null,
    val read: Boolean = false,
) {
    /** Null: no link of a music service. */
    val music: YoinMusicLink? get() = YoinMusicLinkParser.parse(url)
    val key: String get() = music?.key ?: url

    fun encode(): String = json.encodeToString(serializer(), this)

    companion object {
        fun of(link: YoinCopiedLink) = CopiedLink(link.url, link.host, read = link.music == null)

        fun decode(row: InboxCopiedRow): CopiedLink? = runCatching { json.decodeFromString(serializer(), row.contentJson) }.getOrNull()
    }
}

/** The link a song came by, and what its service says it is once that was [read]. */
@Serializable
data class SongLink(
    val url: String,
    val read: Boolean = false,
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val coverUrl: String? = null,
    val durationSec: Int? = null,
    val isrc: String? = null,
) {
    val music: YoinMusicLink? get() = YoinMusicLinkParser.parse(url)
    val host: String get() = url.substringAfter("://").substringBefore('/').substringBefore('?').removePrefix("www.")

    fun metadata() = MusicLinkMetadata(YoinMusicLinkKind.Track, title, artist, album, isrc, durationSec, coverUrl)

    /** An account on the link's own service has the very song. */
    fun answerOn(provider: String): ImageMatch? {
        val own = music?.takeIf { OpenInRouting.providerOf(it.service) == provider } ?: return null
        return ImageMatch(
            state = ImageSong.FOUND,
            provider = provider,
            mediaId = own.id,
            title = title,
            artist = artist,
            album = album,
            coverKey = coverUrl?.let { CoverRef.toStorageKey(CoverRef.Url(it)) },
            durationSec = durationSec,
        )
    }
}
