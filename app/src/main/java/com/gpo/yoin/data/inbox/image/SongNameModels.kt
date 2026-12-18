package com.gpo.yoin.data.inbox.image

import com.google.mlkit.genai.schema.annotations.Generable
import com.google.mlkit.genai.schema.annotations.Guide
import com.gpo.yoin.data.highlight.LyricHighlightModel
import com.gpo.yoin.data.highlight.NanoAnswer
import com.gpo.yoin.data.highlight.NanoTypedAnswer
import com.gpo.yoin.shared.inbox.image.CandidateRule
import com.gpo.yoin.shared.inbox.image.CombinedExtractor
import com.gpo.yoin.shared.inbox.image.ImageNoise
import com.gpo.yoin.shared.inbox.image.OcrLine
import com.gpo.yoin.shared.inbox.image.OcrText
import com.gpo.yoin.shared.inbox.image.RuleSongExtractor
import com.gpo.yoin.shared.inbox.image.SongCandidate
import com.gpo.yoin.shared.inbox.image.SongCandidateExtractor
import com.gpo.yoin.util.runSuspendCatching
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/*
 * Song names out of a picture's text by a language model (YOI-97, 51's 2026-12-16 call): the text read on the
 * device goes to a model, never the picture. Gemini Nano on the device when it has it; else the AI service the
 * listener set up in Settings; else Yoin's own rules ([RuleSongExtractor]). What a model names is only a candidate,
 * looked for in the accounts like any other ([ImageSongFinder]).
 */

/** Who picked the names out of a picture's text; stored as [code] (`inbox_images.namesBy`). */
enum class NamesBy(val code: String) {
    /** Gemini Nano, on this device. */
    Device("device"),

    /** The AI service set up in Settings: the text read (never the picture) was sent to it. */
    Cloud("cloud"),

    /** Yoin's rules, on this device. */
    Rules("rules"),
    ;

    companion object {
        fun of(code: String?): NamesBy? = entries.firstOrNull { it.code == code }
    }
}

/** One song a model says the text names. */
data class AiSongName(val title: String, val artist: String?, val album: String?)

/** What a model said about a picture's text. */
sealed interface NamesAnswer {
    /** The songs it names (empty: none). */
    data class Named(val names: List<AiSongName>) : NamesAnswer

    /** Not now, but it will answer: Gemini Nano while Yoin is off screen (it answers only the app in front). */
    data object Later : NamesAnswer

    /** No usable answer. */
    data object None : NamesAnswer
}

/** A language model asked which songs a picture's text names: the text only, never the picture. */
fun interface SongNameModel {
    /** What it says [text] ([SongNamePrompt.layout]: the picture's text) names. */
    suspend fun names(text: String): NamesAnswer
}

/** Structured output for Gemini Nano (ML Kit GenAI Prompt API). */
@Generable(description = "Songs named in text read off a screenshot")
data class SongNamesSchema(
    @Guide(
        description = "Each song the text names, at most ${CombinedExtractor.MAX_CANDIDATES}, in the order the text names them; empty when it names none",
        maxItems = CombinedExtractor.MAX_CANDIDATES,
    )
    val songs: List<SongNameSchema>,
)

@Generable(description = "One song named in the text")
data class SongNameSchema(
    @Guide(description = "The song's title exactly as written in the text, without quotes or brackets")
    val title: String,
    @Guide(description = "The artist as written in the text, or empty when the text doesn't name one")
    val artist: String,
    @Guide(description = "The album as written in the text, or empty when the text doesn't name one")
    val album: String,
)

/** The question asked of every model, and the reading of its answer. */
object SongNamePrompt {
    /** Text past this is left out: a screenshot's song names are near its top, and the device model's window is small. */
    const val MAX_TEXT_CHARS = 2_500
    const val MAX_SONGS = CombinedExtractor.MAX_CANDIDATES
    /** Room for [MAX_SONGS] songs' JSON (about 40 tokens each with CJK titles). */
    const val MAX_OUTPUT_TOKENS = 640
    const val TEMPERATURE = 0.1f
    const val TOP_K = 8

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun systemInstruction(): String =
        "You find song names in text that was read off a phone screenshot (a social post, a music player, a playlist, " +
            "a chat). The text may be Chinese, Japanese, Korean or English and may contain reading mistakes, buttons, " +
            "counts and usernames. It keeps the screenshot's layout: one line per line on screen, top to bottom; " +
            "pieces side by side on one row are joined by \" | \"; a blank line is a gap between blocks. In lists " +
            "and playlists each song is one row or block: the title, and its artist on the line directly under it " +
            "(or beside it). A title and its artist always come from the same row or block; never pair a title " +
            "with an artist from the row above or below. List only songs the text actually names; copy titles and " +
            "artists exactly as written, without quotes or brackets; leave artist or album empty when the text " +
            "doesn't say. Never invent a song. List every song, in the order the text names them, at most $MAX_SONGS. Answer with JSON only: " +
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
            val sameRow = row != null && row.any { kotlin.math.abs(it.centerY - l.centerY) <= minOf(it.height, l.height) / 2f }
            if (sameRow) row!!.add(l) else rows += mutableListOf(l)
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
        val body = raw.trim().removeFence()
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
        return list.mapNotNull { item ->
            val song = item as? JsonObject ?: return@mapNotNull null
            val title = song.string("title") ?: return@mapNotNull null
            AiSongName(title, song.string("artist"), song.string("album"))
        }.let(::tidy)
    }

    /** Blank and noise titles out, empty artists and albums to null, each title once, at most [MAX_SONGS]. */
    fun tidy(names: List<AiSongName>): List<AiSongName> = names
        .map { n -> AiSongName(n.title.trim(), n.artist?.trim()?.takeIf(String::isNotEmpty), n.album?.trim()?.takeIf(String::isNotEmpty)) }
        .filter { it.title.isNotEmpty() && it.title.length <= MAX_TITLE && !(ImageNoise.isNoise(it.title) && !ImageNoise.isSingleSyllable(it.title)) }
        .distinctBy { ImageNoise.fold(it.title) + "|" + ImageNoise.fold(it.artist.orEmpty()) }
        .take(MAX_SONGS)

    private const val MAX_TITLE = 60

    private fun String.removeFence(): String {
        if (!startsWith("```")) return this
        return substringAfter('\n', "").substringBeforeLast("```").trim()
    }

    private fun JsonObject.string(key: String): String? =
        ((this[key] as? JsonPrimitive)?.contentOrNull)?.trim()?.takeIf { it.isNotEmpty() && it.lowercase() != "null" }
}

/**
 * Gemini Nano through the shared on-device model: structured output where AICore has it, else plain text. Nano
 * answers only the app in front: while Yoin is off screen ([onScreen] false, or AICore says so) the answer is
 * [NamesAnswer.Later]. Busy (another of Yoin's questions in its way) is asked again a few times, [busyWaitMs] apart.
 */
class NanoSongNameModel(
    private val model: LyricHighlightModel,
    private val onScreen: () -> Boolean = { true },
    private val busyWaitMs: Long = BUSY_WAIT_MS,
) : SongNameModel {
    override suspend fun names(text: String): NamesAnswer {
        repeat(BUSY_TRIES) {
            if (!onScreen()) return NamesAnswer.Later
            ask(text)?.let { return it }
            delay(busyWaitMs)
        }
        return NamesAnswer.None
    }

    /** Nano's answer; null when it was busy. */
    private suspend fun ask(text: String): NamesAnswer? {
        val typed = model.answerTyped(
            schema = SongNamesSchema::class,
            userPrompt = SongNamePrompt.userPrompt(text),
            systemInstruction = SongNamePrompt.systemInstruction(),
            maxOutputTokens = SongNamePrompt.MAX_OUTPUT_TOKENS,
            temperature = SongNamePrompt.TEMPERATURE,
            topK = SongNamePrompt.TOP_K,
        )
        return when (typed) {
            is NanoTypedAnswer.Value -> NamesAnswer.Named(SongNamePrompt.tidy(typed.value.songs.map { AiSongName(it.title, it.artist, it.album) }))
            NanoTypedAnswer.Unsupported -> when (
                val answer = model.answer(
                    prompt = SongNamePrompt.prompt(text),
                    maxOutputTokens = SongNamePrompt.MAX_OUTPUT_TOKENS,
                    temperature = SongNamePrompt.TEMPERATURE,
                    topK = SongNamePrompt.TOP_K,
                )
            ) {
                is NanoAnswer.Text -> SongNamePrompt.parse(answer.text)?.let(NamesAnswer::Named) ?: NamesAnswer.None
                NanoAnswer.Busy -> null
                NanoAnswer.NotForeground -> NamesAnswer.Later
                NanoAnswer.QuotaExhausted, is NanoAnswer.Failed -> NamesAnswer.None
            }
            NanoTypedAnswer.Busy -> null
            NanoTypedAnswer.NotForeground -> NamesAnswer.Later
            NanoTypedAnswer.QuotaExhausted, is NanoTypedAnswer.Failed -> NamesAnswer.None
        }
    }

    companion object {
        const val BUSY_TRIES = 3
        const val BUSY_WAIT_MS = 3_000L
    }
}

/** The AI service set up in Settings, through [generate] (text in, text out); a failed call is no answer. */
class CloudSongNameModel(private val generate: suspend (prompt: String) -> String) : SongNameModel {
    override suspend fun names(text: String): NamesAnswer =
        runSuspendCatching { generate(SongNamePrompt.prompt(text)) }.getOrNull()?.let(SongNamePrompt::parse)
            ?.let(NamesAnswer::Named) ?: NamesAnswer.None
}

/**
 * The names in a picture's text: a model's ([device], else [cloud]) and only the model's, even when it names none (the
 * rules topped up on top of it were most of the wrong names on the Fold, YOI-97); the rules alone when there is no
 * model, or the one there is gave no usable answer in time. A device model that fails doesn't hand the text to the
 * cloud: the listener's text leaves the device only when there is no device model.
 *
 * Gemini Nano here but Yoin off screen (Nano answers only the app in front: a picture shared in as Yoin went to the
 * background) is no reason for the rules: [read] says to wait (null), and the picture is read when Yoin is back.
 */
class ImageNameReader(
    private val device: suspend () -> SongNameModel?,
    private val cloud: suspend () -> SongNameModel?,
    private val rules: SongCandidateExtractor = RuleSongExtractor,
    private val deviceTimeoutMs: Long = DEVICE_TIMEOUT_MS,
    private val cloudTimeoutMs: Long = CLOUD_TIMEOUT_MS,
) {
    data class Read(val candidates: List<SongCandidate>, val by: NamesBy)

    /** The names in [read]; null when Gemini Nano will answer once Yoin is on screen again (leave it till then). */
    suspend fun read(read: OcrText): Read? {
        // "海阔天空 一 Beyond": the misread dash is a dash again before anyone looks for names.
        val text = read.dashesNormalized()
        if (text.isEmpty) return Read(rules.extract(text), NamesBy.Rules)
        val nano = runSuspendCatching { device() }.getOrNull()
        val (model, by, timeout) = when {
            nano != null -> Triple(nano, NamesBy.Device, deviceTimeoutMs)
            else -> runSuspendCatching { cloud() }.getOrNull()?.let { Triple(it, NamesBy.Cloud, cloudTimeoutMs) }
                ?: return Read(rules.extract(text), NamesBy.Rules)
        }
        val answer = withTimeoutOrNull(timeout) { runSuspendCatching { model.names(SongNamePrompt.layout(text)) }.getOrNull() }
        val names = when (answer) {
            is NamesAnswer.Named -> answer.names
            NamesAnswer.Later -> return null
            NamesAnswer.None, null -> return Read(rules.extract(text), NamesBy.Rules)
        }
        // A title nowhere in the text (not even nearly: a misread letter or two) was made up, not read.
        val byModel = names.filter { SongNamePrompt.writtenIn(text.text, it.title) }.map { name ->
            SongCandidate(
                title = name.title,
                artist = name.artist,
                rule = CandidateRule.Model,
                lines = linesNaming(text, name),
                album = name.album,
            )
        }
        return Read(byModel.distinctBy { it.key }.take(CombinedExtractor.MAX_CANDIDATES), by)
    }

    /** The lines the title (and the artist) were read from, for the opened picture's marks. */
    private fun linesNaming(text: OcrText, name: AiSongName): List<Int> {
        val wanted = listOfNotNull(name.title, name.artist).map(ImageNoise::fold)
        return text.lines.indices.filter { i ->
            val line = ImageNoise.fold(text.lines[i].text)
            wanted.any { it.isNotEmpty() && it in line }
        }
    }

    companion object {
        /** A long playlist's answer is a few hundred tokens: time to write it on the device. */
        const val DEVICE_TIMEOUT_MS = 40_000L
        const val CLOUD_TIMEOUT_MS = 30_000L
    }
}
