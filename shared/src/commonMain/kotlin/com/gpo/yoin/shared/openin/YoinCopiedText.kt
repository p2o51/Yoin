package com.gpo.yoin.shared.openin

/*
 * What a text copied in another app is (YOI-226): the owner goes from a picture in the Inbox to Google Lens, copies
 * anything, comes back, and Yoin knows by itself what it holds. Android and iOS read the same rules from here
 * (docs/copied-text.md).
 */

/** What [YoinCopiedTextReader] takes a text for. */
enum class YoinCopiedKind {
    /** Songs ([YoinCopiedText.list]), and the links to something else that stood with them. */
    Songs,

    /** Links, nothing else ([YoinCopiedText.links]). */
    Links,

    /** One name ([YoinCopiedText.name]). */
    Name,

    /** Nothing Yoin could look for. */
    Nothing,
}

/** One link of the text. [music] null: an address Yoin doesn't know, which stands with its [host] as the name. */
data class YoinCopiedLink(val url: String, val host: String, val music: YoinMusicLink?) {
    /** What de-duplication keys on. */
    val key: String get() = music?.key ?: url

    /** A link to one song is a song; everything else is a link to something else. */
    val isSong: Boolean get() = music?.kind == YoinMusicLinkKind.Track
}

data class YoinCopiedText(
    val kind: YoinCopiedKind,
    val list: YoinTextSongList = YoinTextSongList(null, emptyList()),
    val links: List<YoinCopiedLink> = emptyList(),
    /** One name's lines as they were copied, without what was said around it. */
    val name: List<String> = emptyList(),
)

object YoinCopiedTextReader {

    /** Longer than this is no name. */
    private const val MAX_NAME = 80

    /** A list without numbers and artists: this many short lines. */
    private const val BARE_LINES = 3
    private const val BARE_LENGTH = 48

    /** The text of 500 songs; what is longer isn't read further. */
    const val MAX_TEXT = 60_000

    /**
     * - A list of songs is its songs. A link to an album, an artist or a playlist in it stands beside them; the links
     *   of its songs don't count.
     * - Else a link counts, whatever stands around it.
     * - Else one or two short lines are one name, and three or more short lines a list.
     */
    fun read(text: String): YoinCopiedText {
        val shown = text.take(MAX_TEXT)
        val links = YoinMusicLinkParser.findAll(shown).map { YoinCopiedLink(it.url, hostOf(it.url), it) }
        val list = split(shown, YoinTextSongRule.Auto)
        val songs = list.songs
        val certain = list.isList && songs.none { it.title.length > MAX_NAME }
        if (links.isNotEmpty()) {
            return if (certain && songs.size > links.size.coerceAtMost(2)) {
                YoinCopiedText(YoinCopiedKind.Songs, list, links.filterNot { it.isSong })
            } else {
                YoinCopiedText(YoinCopiedKind.Links, links = links)
            }
        }
        if (certain) return YoinCopiedText(YoinCopiedKind.Songs, list)
        address(shown)?.let { return YoinCopiedText(YoinCopiedKind.Links, links = listOf(it)) }
        if (songs.size >= BARE_LINES && songs.count { it.title.length <= BARE_LENGTH } * 10 >= songs.size * 8) {
            return YoinCopiedText(YoinCopiedKind.Songs, list)
        }
        val name = songs.map { song -> YoinTextSongListParser.clean(song.line) ?: song.title }
        if (name.size in 1..2 && name.sumOf { it.length } <= MAX_NAME) return YoinCopiedText(YoinCopiedKind.Name, name = name)
        return YoinCopiedText(YoinCopiedKind.Nothing)
    }

    /** [text] split into songs by [rule], line by line: what "split again" shows. */
    fun split(text: String, rule: YoinTextSongRule): YoinTextSongList {
        val list = YoinTextSongListParser.parse(text.take(MAX_TEXT), rule)
        return list.copy(
            songs = list.songs.map(::tidy),
            lines = list.lines.map { line -> line.copy(song = line.song?.let(::tidy)) },
        )
    }

    /** One line read on its own; null when it holds no song. */
    fun line(line: String, rule: YoinTextSongRule): YoinTextSong? = YoinTextSongListParser.parseLine(line, rule)?.let(::tidy)

    /**
     * Two lines read as one song: their own separator when they have one, else the first is the title and the second
     * the artist.
     */
    fun join(first: String, second: String, rule: YoinTextSongRule): YoinTextSong? {
        val whole = first.trim() + "\n" + second.trim()
        val read = line(whole.replace('\n', ' '), rule)
        if (read?.artist != null || rule == YoinTextSongRule.WholeLine) return read?.copy(line = whole)
        val title = YoinTextSongListParser.clean(first)
        val artist = YoinTextSongListParser.clean(second)
        if (title == null || artist == null) return read?.copy(line = whole)
        val song = YoinTextSong(title, artist, whole, ambiguous = true)
        return if (rule == YoinTextSongRule.ArtistFirst) song.swapped() else song
    }

    /** A quotation mark left alone at an end (`Glass Harbour"`). */
    private fun tidy(song: YoinTextSong): YoinTextSong = song.copy(title = unquoted(song.title), artist = song.artist?.let(::unquoted))

    private fun unquoted(s: String): String {
        val end = s.lastOrNull() ?: return s
        val cut = when {
            end == '"' && s.count { it == '"' } == 1 -> s.dropLast(1)
            s.first() == '"' && s.count { it == '"' } == 1 -> s.drop(1)
            end == '”' && '“' !in s -> s.dropLast(1)
            s.first() == '“' && '”' !in s -> s.drop(1)
            else -> s
        }.trim()
        return cut.ifEmpty { s }
    }

    private val addressRe = Regex("""^(?i)(?:https?://)?((?:[a-z0-9-]+\.)+[a-z]{2,})(?::\d+)?(?:[/?#]\S*)?$""")

    /** A text that is one address and nothing else. */
    private fun address(text: String): YoinCopiedLink? {
        val url = text.trim()
        if (url.any(Char::isWhitespace)) return null
        val host = addressRe.find(url)?.groupValues?.get(1) ?: return null
        val whole = url.startsWith("http", ignoreCase = true)
        if (!whole && '/' !in url) return null
        return YoinCopiedLink(if (whole) url else "https://$url", host.lowercase().removePrefix("www."), null)
    }

    private fun hostOf(url: String): String =
        url.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore(':').lowercase().removePrefix("www.")
}
