package com.gpo.yoin.shared.inbox.image

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlin.math.abs

/*
 * Song names out of a picture's text by a language model (YOI-97, 51's 2026-12-16 call): the text read on the device
 * goes to a model, never the picture. The question and the reading of the answer, as Android's app module asks it
 * (data/inbox/image/SongNameModels.kt), here so iOS asks Apple's on-device model, or the AI service set up in
 * Settings, the same question and reads the answer the same way. What a model names is only a candidate, looked for
 * in the accounts like any other ([ImageSongJudge]). Android asks and reads through this one too (YOI-142: the
 * picture's layout, the model's answer alone, made-up titles dropped, up to twelve songs; the rows of a longer chart are the rules' to add, YOI-226).
 */

/** One song a model says the text names. */
data class AiSongName(val title: String, val artist: String?, val album: String?)

/** The question asked of every model, and the reading of its answer. */
object SongNamePrompt {
    /** Text past this is left out: a screenshot's song names are near its top, and a device model's window is small. */
    const val MAX_TEXT_CHARS = 2_500

    /**
     * No more songs than this are asked of a model: their JSON is what [MAX_OUTPUT_TOKENS] holds. A chart's other rows
     * are added by the rules ([candidates]).
     */
    const val MAX_SONGS = 12

    /** Room for [MAX_SONGS] songs' JSON (about 40 tokens each with CJK titles). */
    const val MAX_OUTPUT_TOKENS = 640
    const val TEMPERATURE = 0.1f
    const val TOP_K = 8

    private const val MAX_TITLE = 60

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun systemInstruction(): String =
        "You find song names in text that was read off a phone screenshot (a social post, a music player, a playlist, " +
            "a chat). The text may be Chinese, Japanese, Korean or English and may contain reading mistakes, buttons, " +
            "counts and usernames. It keeps the screenshot's layout: one line per line on screen, top to bottom; " +
            "pieces side by side on one row are joined by \" | \"; a blank line is a gap between blocks. In lists " +
            "and playlists each song is one row or block: the title, and its artist on the line directly under it " +
            "(or beside it). A title and its artist always come from the same row or block; never pair a title " +
            "with an artist from the row above or below. A row laid out like the songs around it is a song too, even " +
            "with a title like Intro, Outro or Interlude; a username, a caption or a line listing several artists is " +
            "not. List only songs the text actually names; copy titles and " +
            "artists exactly as written, without quotes or brackets; leave artist or album empty when the text " +
            "doesn't say. Never invent a song. List every song, in the order the text names them, at most " +
            "$MAX_SONGS. Answer with JSON only: " +
            "{\"songs\":[{\"title\":\"…\",\"artist\":\"…\",\"album\":\"…\"}]}"

    /** [text] is the picture's text as [layout] lays it out. */
    fun userPrompt(text: String): String = "Text:\n" + text.take(MAX_TEXT_CHARS)

    /**
     * The picture's lines as the model reads them (YOI-97: Nano paired 東京 with the next row's artist): one line per
     * row on screen, top to bottom; lines side by side on one row joined by " | "; a blank line where the picture
     * leaves a gap taller than [BLOCK_GAP] of a line, so a playlist's rows read as blocks of title over artist.
     */
    fun layout(text: OcrText): String {
        val lines = text.lines.filter { it.text.isNotBlank() }
        if (lines.isEmpty()) return ""
        val line = lines.map { it.height }.sorted()[lines.size / 2]
        val rows = ArrayList<MutableList<OcrLine>>()
        for (l in lines) {
            val row = rows.lastOrNull()
            if (row != null && row.any { abs(it.centerY - l.centerY) <= minOf(it.height, l.height) / 2f }) {
                row.add(l)
            } else {
                rows += mutableListOf(l)
            }
        }
        return buildString {
            rows.forEachIndexed { i, row ->
                if (i > 0) {
                    val gap = row.minOf { it.top } - rows[i - 1].maxOf { it.bottom }
                    append(if (gap > line * BLOCK_GAP) "\n\n" else "\n")
                }
                append(row.sortedBy { it.left }.joinToString(" | ") { it.text.trim() })
            }
        }
    }

    /** A gap this many lines tall (the median line's height) or more ends a block. */
    private const val BLOCK_GAP = 0.8f

    /**
     * Whether [title] is written in [text], or nearly: the same letters and digits (case, width and spacing aside),
     * or at least half of its letter pairs there (a model that mended a misread character or two). A title made up
     * (the Fold's "EEG3I") isn't.
     */
    fun writtenIn(text: String, title: String): Boolean {
        val t = lettersOf(title)
        if (t.isEmpty()) return false
        val h = lettersOf(text)
        if (t in h) return true
        if (t.length < 2) return false
        val pairs = t.windowed(2)
        val there = h.windowed(2).toHashSet()
        return pairs.count { it in there } * 2 >= pairs.size
    }

    private fun lettersOf(text: String): String = ImageNoise.fold(text).filter(Char::isLetterOrDigit)

    /** One prompt for models with no system instruction. */
    fun prompt(text: String): String = systemInstruction() + "\n\n" + userPrompt(text)

    /** Reads `{"songs":[…]}` (or a bare array), in a code fence or not; null when it isn't that. */
    fun parse(raw: String): List<AiSongName>? {
        val body = removeFence(raw.trim())
        val start = body.indexOfFirst { it == '{' || it == '[' }
        if (start < 0) return null
        val end = body.lastIndexOf(if (body[start] == '{') '}' else ']')
        if (end <= start) return null
        val root = runCatching { json.parseToJsonElement(body.substring(start, end + 1)) }.getOrNull() ?: return null
        val list = when (root) {
            is JsonArray -> root
            is JsonObject -> root["songs"] as? JsonArray ?: return null
            else -> return null
        }
        return tidy(
            list.mapNotNull { item ->
                val song = item as? JsonObject ?: return@mapNotNull null
                val title = song.string("title") ?: return@mapNotNull null
                AiSongName(title, song.string("artist"), song.string("album"))
            },
        )
    }

    /** Blank and noise titles out, empty artists and albums to null, each title once, at most [MAX_SONGS]. */
    fun tidy(names: List<AiSongName>): List<AiSongName> = names
        .map { n ->
            AiSongName(
                n.title.trim(),
                n.artist?.trim()?.takeIf { it.isNotEmpty() && it.lowercase() != "null" },
                n.album?.trim()?.takeIf { it.isNotEmpty() && it.lowercase() != "null" },
            )
        }
        .filter {
            it.title.isNotEmpty() && it.title.length <= MAX_TITLE &&
                !(ImageNoise.isNoise(it.title) && !ImageNoise.isSingleSyllable(it.title))
        }
        .distinctBy { ImageNoise.fold(it.title) + "|" + ImageNoise.fold(it.artist.orEmpty()) }
        .take(MAX_SONGS)

    /**
     * The candidates a model's [names] make in [text]: the model's and only the model's, even when it names none (the
     * rules topped up on top of it were most of the wrong names on the Fold, YOI-97), but for the rows of the list it
     * names that it left out: a chart's, and any list's once it named as many as it may ([MAX_SONGS]). [read]: the
     * same lines with a chart's places still there ([OcrText.forNames]). Each is marked with the lines it was read from, each song once, at most [CombinedExtractor.MAX_CANDIDATES]. A title nowhere in the text (not
     * even nearly: a misread letter or two, [writtenIn]) was made up, not read, and is left out. Weighed against the
     * picture's rows ([ModelRows]): a name that doesn't sit like a song is shown only if a search finds it, and a
     * row the model skipped is put back.
     */
    fun candidates(text: OcrText, names: List<AiSongName>, read: OcrText = text): List<SongCandidate> {
        val byModel = names.filter { writtenIn(text.text, it.title) }.map { said ->
            val (name, swappable) = parted(unbroken(text, said))
            SongCandidate(
                title = name.title,
                artist = name.artist,
                rule = CandidateRule.Model,
                lines = linesNaming(text, name),
                swappable = swappable,
                album = name.album,
            )
        }
        val rules = RuleSongExtractor.read(read)
        return ModelRows.settle(
            text = text,
            names = byModel.distinctSongs(),
            chart = rules.rows,
            others = if (names.size >= MAX_SONGS) rules.names - rules.rows.toSet() else emptyList(),
        )
    }

    /**
     * The lines the title (and the artist) were read from, for the opened picture's marks; both lines of a title broken
     * over two.
     */
    fun linesNaming(text: OcrText, name: AiSongName): List<Int> {
        val wanted = listOfNotNull(name.title, name.artist).map(ImageNoise::fold).filter(String::isNotEmpty)
        val lines = text.lines.map { ImageNoise.fold(it.text) }
        val title = ImageNoise.fold(name.title)
        val broken = lines.zipWithNext().withIndex().filter { (_, pair) ->
            val (a, b) = pair
            title.isNotEmpty() && title !in a && title !in b && title in a + (if (spaced(a, b)) " " else "") + b
        }.flatMap { listOf(it.index, it.index + 1) }
        return lines.indices.filter { i -> i in broken || wanted.any { it in lines[i] } }
    }

    /** Whether [before] and [after], one line's end and the next one's beginning, are two words: Latin ones are. */
    internal fun spaced(before: String, after: String): Boolean =
        before.lastOrNull()?.let(::isLatin) == true && after.firstOrNull()?.let(::isLatin) == true

    /** A title the picture breaks over two lines of running text has no space there ("また明日の駅" / "で" is one word). */
    private fun unbroken(text: OcrText, name: AiSongName): AiSongName {
        var title = name.title
        var at = title.indexOf(' ')
        while (at > 0) {
            val before = title.substring(0, at)
            val after = title.substring(at + 1)
            val broken = !spaced(before, after) && text.lines.none { "$before $after" in it.text } && text.lines.zipWithNext().any { (a, b) ->
                a.text.trimEnd().endsWith(before.substringAfterLast(' ')) && b.text.trimStart().startsWith(after.substringBefore(' ')) &&
                    // Not a title over its artist, each a line of its own.
                    (a.text.trim() != before || b.text.trim() != after)
            }
            if (broken) title = before + after
            at = title.indexOf(' ', if (broken) at else at + 1)
        }
        return if (title == name.title) name else name.copy(title = title)
    }

    private val BAR = Regex("""\s*[|｜]\s*""")
    private val SLASH = Regex("""\s+/\s*|\s*/\s+|\s*/\s*""")

    /**
     * A model leaves what parts title and artist in the title ("Paper Moonrise |白瀬ナギ"): a bar always parts them; a
     * slash when there is a space beside it or Chinese, Japanese or Korean ("AC/DC" is a name), and no artist was named or
     * that very one stands there. The second is true when either may be the title.
     */
    private fun parted(name: AiSongName): Pair<AiSongName, Boolean> {
        val bars = name.title.split(BAR).filter { it.any(Char::isLetterOrDigit) }
        val parts = when {
            bars.size >= 2 -> bars
            BAR.containsMatchIn(name.title) -> return name.copy(title = bars.firstOrNull() ?: name.title) to false
            else -> {
                val at = SLASH.find(name.title) ?: return name to false
                val sides = listOf(name.title.substring(0, at.range.first).trim(), name.title.substring(at.range.last + 1).trim())
                val named = name.artist != null && sides.any { sameName(it, name.artist) }
                val parts = at.value.length > 1 || !isLatin(sides[0].lastOrNull() ?: 'a') || !isLatin(sides[1].firstOrNull() ?: 'a')
                if (sides.any { side -> side.none(Char::isLetter) } || !named && (!parts || name.artist != null)) return name to false
                sides
            }
        }
        val artist = name.artist ?: return name.copy(title = parts[0], artist = parts[1]) to true
        return name.copy(title = parts.firstOrNull { !sameName(it, artist) } ?: parts[0]) to false
    }

    private fun sameName(a: String, b: String): Boolean = lettersOf(a) == lettersOf(b)

    private fun isLatin(c: Char): Boolean = c.isLetterOrDigit() && c.code < 0x250

    private fun removeFence(text: String): String {
        if (!text.startsWith("```")) return text
        return text.substringAfter('\n', "").substringBeforeLast("```").trim()
    }

    private fun JsonObject.string(key: String): String? =
        ((this[key] as? JsonPrimitive)?.contentOrNull)?.trim()?.takeIf { it.isNotEmpty() && it.lowercase() != "null" }
}
