package com.gpo.yoin.shared.inbox.image

import com.gpo.yoin.shared.transfer.TrackMatcher
import kotlin.math.abs

/*
 * A model's names weighed against where they sit in the picture (the Pixel 11 Pro retest, 2026-12-21). Nano named
 * text that is in the picture but is no song (a post's username, a footer listing artists, one misread glyph), and
 * skipped a playlist's "Intro" row as if it were a heading. A list's songs sit as rows of the same shape: the title,
 * and its artist under it (or beside it). Names that don't are kept only if a search finds them; rows of that shape
 * the model left out are put back.
 */
object ModelRows {

    /** Where a name's title ([title]) and artist ([artist]) were read; [stacked]: the artist under the title. */
    private data class Row(val title: Int, val artist: Int, val stacked: Boolean)

    private val BRACKETS = listOf(
        "《" to "》", "「" to "」", "『" to "』", "“" to "”", "\"" to "\"", "〈" to "〉", "＂" to "＂", "【" to "】", "‘" to "’",
    )

    /**
     * [names] (a model's, in its order) settled against [text]: a name marked [SongCandidate.doubtful] when it isn't
     * bracketed in the text and isn't a row of its own (title, artist under or beside it), and it is one character,
     * or the picture's other names are such rows, or it has no artist while others have one or are bracketed. Rows
     * shaped like the names' rows (aligned with them, letters as tall) that the model left out are put back in their
     * place, and so are the rows the rules read of the same list: of its [chart] when two of its rows are among the
     * names, and of [others] those in line with the names' rows. At most [limit], the doubtful ones left out first.
     */
    fun settle(
        text: OcrText,
        names: List<SongCandidate>,
        chart: List<SongCandidate> = emptyList(),
        others: List<SongCandidate> = emptyList(),
        limit: Int = CombinedExtractor.MAX_CANDIDATES,
    ): List<SongCandidate> {
        val lines = text.lines
        val rows = names.map { rowOf(lines, it) }
        val shaped = rows.filterNotNull()
        val listLike = shaped.size >= 2
        val someArtist = names.any { it.artist != null }
        // A post that brackets its song (《了不起的女孩》) says which words are one, whether the model gave it an artist
        // or not: a name with no artist beside it is as doubtful as beside one with an artist (the poster's username).
        val someBracketed = names.any { bracketedIn(text.text, it.title) }
        // Each name with the line it sits at (its title's), to put the rows left out in their place.
        val settled = names.mapIndexed { k, name ->
            val doubtful = rows[k] == null && !bracketedIn(text.text, name.title) &&
                (letters(name.title).length == 1 || listLike || ((someArtist || someBracketed) && name.artist == null))
            (if (doubtful) name.copy(doubtful = true) else name) to (rows[k]?.title ?: name.lines.minOrNull())
        }.toMutableList()
        fun putBack(rows: List<SongCandidate>) = rows.forEach { row ->
            val at = row.lines.first()
            val before = settled.indexOfFirst { (_, line) -> line != null && line > at }
            // Another song of the same title: the lines are this row's, not both's.
            settled.indices.filter { letters(settled[it].first.title) == letters(row.title) }.forEach { i ->
                val (name, line) = settled[i]
                settled[i] = name.copy(lines = name.lines - row.lines.toSet()) to line
            }
            if (before < 0) settled += row to at else settled.add(before, row to at)
        }
        val ruled = leftOut(names, chart).takeIf { chart.size - it.size >= 2 }.orEmpty() +
            leftOut(names, others.filter { it.artist != null && inLine(lines, it, shaped) })
        putBack(ruled)
        val stacked = shaped.filter { it.stacked }
        if (stacked.size >= 2) putBack(skippedRows(lines, names + ruled, stacked))
        val unique = settled.map { it.first }.distinctSongs().toMutableList()
        while (unique.size > limit) {
            val drop = unique.indexOfLast { it.doubtful }
            if (drop < 0) break
            unique.removeAt(drop)
        }
        return unique.take(limit)
    }

    /** Where [name] sits as a row: its title a line of its own, its artist one under it or beside it. */
    private fun rowOf(lines: List<OcrLine>, name: SongCandidate): Row? {
        val artist = name.artist ?: return null
        for (i in lines.indices) {
            // "晴天 - 周杰伦" read as one line.
            val whole = letters(lines[i].text)
            if (whole.isNotEmpty() && (whole == letters(name.title) + letters(artist) || whole == letters(artist) + letters(name.title))) {
                return Row(i, i, stacked = false)
            }
            if (!matches(lines[i].text, name.title)) continue
            for (j in lines.indices) {
                if (j == i || !matches(lines[j].text, artist, leading = true)) continue
                if (under(lines[i], lines[j])) return Row(i, j, stacked = true)
                if (beside(lines[i], lines[j])) return Row(i, j, stacked = false)
            }
        }
        return null
    }

    /** Those of [rows] that none of [names] is: each name is one row, the one most like it. */
    private fun leftOut(names: List<SongCandidate>, rows: List<SongCandidate>): List<SongCandidate> {
        val named = HashSet<Int>()
        val told = HashSet<Int>()
        names.indices.flatMap { n -> rows.indices.map { r -> Triple(n, r, likeness(names[n], rows[r])) } }
            .filter { it.third >= NEARLY }
            .sortedByDescending { it.third }
            .forEach { (n, r) -> if (n !in named && r !in told) { named += n; told += r } }
        return rows.filterIndexed { r, _ -> r !in told }
    }

    /** How alike a [name] and a [row] are: 2 for the same title and artist (either way round), 1.5 for the same title. */
    private fun likeness(name: SongCandidate, row: SongCandidate): Double {
        val title = letters(name.title)
        val artist = letters(name.artist.orEmpty())
        val rowTitle = letters(row.title)
        val rowArtist = letters(row.artist.orEmpty())
        return when {
            title == rowTitle && artist == rowArtist || title == rowArtist && artist == rowTitle -> 2.0
            title == rowTitle -> 1.5
            else -> maxOf(TrackMatcher.similarity(title + artist, rowTitle + rowArtist), TrackMatcher.similarity(title + artist, rowArtist + rowTitle))
        }
    }

    /** Whether [name] begins where the titles of two of [rows] or more do, in letters as tall. */
    private fun inLine(lines: List<OcrLine>, name: SongCandidate, rows: List<Row>): Boolean {
        if (rows.size < 2) return false
        val line = lines.getOrNull(name.lines.firstOrNull() ?: return false) ?: return false
        val height = median(rows.map { lines[it.title].height })
        return asTall(line.height, height) && abs(line.left - median(rows.map { lines[it.title].left })) <= height
    }

    /**
     * Rows the model left out ("Intro" over 洛天依): a line aligned with the named rows' titles and as tall, with a
     * line as tall as their artists under it, neither one a named row's nor noise.
     */
    private fun skippedRows(lines: List<OcrLine>, names: List<SongCandidate>, rows: List<Row>): List<SongCandidate> {
        val used = HashSet<Int>()
        rows.forEach { used += it.title; used += it.artist }
        lines.indices.filterTo(used) { i -> names.any { matches(lines[i].text, it.title) } }
        val titleHeight = median(rows.map { lines[it.title].height })
        val artistHeight = median(rows.map { lines[it.artist].height })
        val titleLeft = median(rows.map { lines[it.title].left })
        val found = ArrayList<SongCandidate>()
        for (i in lines.indices) {
            if (i in used) continue
            val title = lines[i]
            if (!asTall(title.height, titleHeight) || abs(title.left - titleLeft) > titleHeight) continue
            val j = (i + 1 until lines.size).firstOrNull { it !in used && under(title, lines[it]) } ?: continue
            val artist = lines[j]
            if (!asTall(artist.height, artistHeight)) continue
            val t = title.text.trim()
            val a = artist.text.trim()
            if (t.length > MAX_TITLE || ImageNoise.isNoise(t) || ImageNoise.isJunk(t) || ImageNoise.isNoise(a) || ImageNoise.isJunk(a)) continue
            found += SongCandidate(t, a, CandidateRule.Model, listOf(i, j))
            used += i
            used += j
        }
        return found
    }

    /** [artist] under [title]: below it, not far, and lined up with it (by its start, or centred under it). */
    private fun under(title: OcrLine, artist: OcrLine): Boolean =
        artist.top >= title.top + title.height / 2 &&
            artist.top - title.bottom <= title.height * 3 / 2 &&
            (abs(artist.left - title.left) <= title.height || abs(center(artist) - center(title)) <= title.height)

    /** [artist] beside [title] on its row, after it. */
    private fun beside(title: OcrLine, artist: OcrLine): Boolean =
        abs(title.centerY - artist.centerY) <= minOf(title.height, artist.height) / 2f && artist.left >= title.right - title.height

    private fun center(line: OcrLine): Int = (line.left + line.right) / 2

    private fun asTall(height: Int, reference: Int): Boolean = height * 5 >= reference * 4 && height * 4 <= reference * 5

    private fun median(values: List<Int>): Int = values.sorted()[values.size / 2]

    /**
     * Whether [line] is [name] (case, width, spacing and marks aside): the same letters, give or take a number before
     * or after it (a row's place, a song's length), or nearly the same (a misread letter in a longer name). [leading]:
     * or the line starts with it (an artist line that goes on to the album, "周杰伦 · 叶惠美").
     */
    private fun matches(line: String, name: String, leading: Boolean = false): Boolean {
        val l = letters(line)
        val n = letters(name)
        if (n.isEmpty()) return false
        if (l == n) return true
        if (leading && n.length >= 2 && l.startsWith(n)) return true
        if (l.startsWith(n) && l.substring(n.length).all(Char::isDigit)) return true
        if (l.endsWith(n) && l.substring(0, l.length - n.length).all(Char::isDigit)) return true
        return n.length >= 3 && TrackMatcher.similarity(l, n) >= NEARLY
    }

    /** Whether [text] puts [title] in brackets or quotes (《糸》). */
    fun bracketedIn(text: String, title: String): Boolean {
        val folded = ImageNoise.fold(text)
        val t = ImageNoise.fold(title)
        return t.isNotEmpty() && BRACKETS.any { (open, close) -> ImageNoise.fold(open + t + close) in folded }
    }

    private fun letters(text: String): String = ImageNoise.fold(text).filter(Char::isLetterOrDigit)

    private const val NEARLY = 0.7
    private const val MAX_TITLE = 60
}
