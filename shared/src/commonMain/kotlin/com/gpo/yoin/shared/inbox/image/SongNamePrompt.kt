package com.gpo.yoin.shared.inbox.image

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/*
 * Song names out of a picture's text by a language model (YOI-97, 51's 2026-12-16 call): the text read on the device
 * goes to a model, never the picture. The question and the reading of the answer, as Android's app module asks it
 * (data/inbox/image/SongNameModels.kt), here so iOS asks Apple's on-device model, or the AI service set up in
 * Settings, the same question and reads the answer the same way. What a model names is only a candidate, looked for
 * in the accounts like any other ([ImageSongJudge]). Android still keeps its own copy for now.
 */

/** One song a model says the text names. */
data class AiSongName(val title: String, val artist: String?, val album: String?)

/** The question asked of every model, and the reading of its answer. */
object SongNamePrompt {
    /** Text past this is left out: a screenshot's song names are near its top, and a device model's window is small. */
    const val MAX_TEXT_CHARS = 2_500
    const val MAX_SONGS = CombinedExtractor.MAX_CANDIDATES
    const val MAX_OUTPUT_TOKENS = 320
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
            "counts and usernames. List only songs the text actually names; copy titles and artists exactly as " +
            "written, without quotes or brackets; leave artist or album empty when the text doesn't say. Never " +
            "invent a song. At most $MAX_SONGS, most likely first. Answer with JSON only: " +
            "{\"songs\":[{\"title\":\"…\",\"artist\":\"…\",\"album\":\"…\"}]}"

    fun userPrompt(text: String): String = "Text:\n" + text.take(MAX_TEXT_CHARS)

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
     * The candidates a model's [names] make in [text]: the model's first (each marked with the lines it was read
     * from), then the rules' to fill the rest, each title once, at most [CombinedExtractor.MAX_CANDIDATES].
     */
    fun candidates(text: OcrText, names: List<AiSongName>, rules: SongCandidateExtractor = RuleSongExtractor): List<SongCandidate> {
        val byModel = names.map { name ->
            SongCandidate(
                title = name.title,
                artist = name.artist,
                rule = CandidateRule.Model,
                lines = linesNaming(text, name),
                album = name.album,
            )
        }
        return (byModel + rules.extract(text)).distinctBy { it.key }.take(CombinedExtractor.MAX_CANDIDATES)
    }

    /** The lines the title (and the artist) were read from, for the opened picture's marks. */
    fun linesNaming(text: OcrText, name: AiSongName): List<Int> {
        val wanted = listOfNotNull(name.title, name.artist).map(ImageNoise::fold)
        return text.lines.indices.filter { i ->
            val line = ImageNoise.fold(text.lines[i].text)
            wanted.any { it.isNotEmpty() && it in line }
        }
    }

    private fun removeFence(text: String): String {
        if (!text.startsWith("```")) return text
        return text.substringAfter('\n', "").substringBeforeLast("```").trim()
    }

    private fun JsonObject.string(key: String): String? =
        ((this[key] as? JsonPrimitive)?.contentOrNull)?.trim()?.takeIf { it.isNotEmpty() && it.lowercase() != "null" }
}
