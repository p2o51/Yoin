package com.gpo.yoin.data.inbox.image

import com.google.mlkit.genai.schema.annotations.Generable
import com.google.mlkit.genai.schema.annotations.Guide
import com.gpo.yoin.data.highlight.LyricHighlightModel
import com.gpo.yoin.data.highlight.NanoAnswer
import com.gpo.yoin.data.highlight.NanoTypedAnswer
import com.gpo.yoin.shared.inbox.image.CombinedExtractor
import com.gpo.yoin.shared.inbox.image.OcrText
import com.gpo.yoin.shared.inbox.image.RuleSongExtractor
import com.gpo.yoin.shared.inbox.image.SongCandidate
import com.gpo.yoin.shared.inbox.image.SongCandidateExtractor
import com.gpo.yoin.util.runSuspendCatching
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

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

/** One song a model says the text names (`:shared`'s, as iOS reads it). */
typealias AiSongName = com.gpo.yoin.shared.inbox.image.AiSongName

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

/**
 * The question asked of every model, the picture's text as it is laid out for it, and the reading of its answer:
 * `:shared`'s, so iOS asks and reads the same.
 */
typealias SongNamePrompt = com.gpo.yoin.shared.inbox.image.SongNamePrompt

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
        // "海阔天空 一 Beyond": the misread dash is a dash again before anyone looks for names, and a chart's places are gone.
        val text = read.forNames()
        if (text.isEmpty) return Read(rules.extract(read), NamesBy.Rules)
        val nano = runSuspendCatching { device() }.getOrNull()
        val (model, by, timeout) = when {
            nano != null -> Triple(nano, NamesBy.Device, deviceTimeoutMs)
            else -> runSuspendCatching { cloud() }.getOrNull()?.let { Triple(it, NamesBy.Cloud, cloudTimeoutMs) }
                ?: return Read(rules.extract(read), NamesBy.Rules)
        }
        val answer = withTimeoutOrNull(timeout) { runSuspendCatching { model.names(SongNamePrompt.layout(text)) }.getOrNull() }
        val names = when (answer) {
            is NamesAnswer.Named -> answer.names
            NamesAnswer.Later -> return null
            NamesAnswer.None, null -> return Read(rules.extract(read), NamesBy.Rules)
        }
        // A title nowhere in the text (not even nearly: a misread letter or two) was made up, not read; a name that
        // doesn't sit like the picture's songs shows only if a search finds it; a row the model skipped is put back.
        return Read(SongNamePrompt.candidates(text, names), by)
    }

    companion object {
        /** A long playlist's answer is a few hundred tokens: time to write it on the device. */
        const val DEVICE_TIMEOUT_MS = 40_000L
        const val CLOUD_TIMEOUT_MS = 30_000L
    }
}
