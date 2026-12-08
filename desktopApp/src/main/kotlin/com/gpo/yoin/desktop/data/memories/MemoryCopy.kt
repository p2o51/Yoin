package com.gpo.yoin.desktop.data.memories

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.floor

/*
 * Memories' words, ported verbatim from Android (Mac 0.8 WP16): the one date grammar (MemoryDates), the one score
 * rounding (MemoryScores), whole sentences (MemorySentences), the card's excerpt candidates (MemoryExcerpt) and
 * Yoin's own voice — the narration template, the question, the brief whose hash keys the phone's Gemini narration
 * (MemoryVoice). Pure: nothing here reads a clock, a locale or a store. To be shared with Android when Memories'
 * copy moves into :shared.
 */

// ---- ported from app/src/main/java/com/gpo/yoin/ui/memories/copy/MemoryDates.kt (verbatim)
/**
 * One date grammar for the whole Memories page, ported from the approved
 * prototype (twostate4.html: `day`, `dayZh`, `dayY`, `stats`, `entryH`):
 * - this year's dates drop the year ("Jul 26", "7月26日");
 * - any other year keeps it ("Nov 8, 2025", "2025年11月8日");
 * - diary entry headers always carry the year, like a diary page.
 *
 * "Today" is always passed in (from the coordinator's injected clock and
 * zone); nothing here reads the system clock or the default locale. Month
 * names are fixed English and Chinese tables, not DateTimeFormatter output.
 */
object MemoryDates {
    private val MONTH_SHORT = listOf(
        "Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec",
    )
    private val MONTH_EN = listOf(
        "January", "February", "March", "April", "May", "June",
        "July", "August", "September", "October", "November", "December",
    )

    /** Chinese month names. Months never take 两: 二月, never 两月 (两 is for counting only). */
    val ZH_MONTHS: List<String> = listOf(
        "一月", "二月", "三月", "四月", "五月", "六月", "七月", "八月", "九月", "十月", "十一月", "十二月",
    )

    fun localDate(epochMs: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDate()

    /** Whole calendar days from [from] to [to]; negative when [to] is earlier. */
    fun daysBetween(from: LocalDate, to: LocalDate): Int = ChronoUnit.DAYS.between(from, to).toInt()

    /** "Jul 26" this year, "Nov 8, 2025" in any other year. */
    fun day(date: LocalDate, today: LocalDate): String {
        val base = "${MONTH_SHORT[date.monthValue - 1]} ${date.dayOfMonth}"
        return if (date.year != today.year) "$base, ${date.year}" else base
    }

    /** "7月26日" this year, "2025年11月8日" in any other year (the same year rule as [day]). */
    fun dayZh(date: LocalDate, today: LocalDate): String {
        val year = if (date.year != today.year) "${date.year}年" else ""
        return "$year${date.monthValue}月${date.dayOfMonth}日"
    }

    /** Always with the year: "Nov 8, 2025". Diary entry headers use it. */
    fun dayWithYear(date: LocalDate): String = "${MONTH_SHORT[date.monthValue - 1]} ${date.dayOfMonth}, ${date.year}"

    /** Full month name: "February" / "二月". */
    fun monthName(month: Int, language: MemoryProseLanguage): String = when (language) {
        MemoryProseLanguage.ZH -> ZH_MONTHS[month - 1]
        MemoryProseLanguage.EN -> MONTH_EN[month - 1]
    }

    /** The top bar's slot A, under "Memories". Only shown for an album played in Yoin. */
    fun lastHeard(lastHeard: LocalDate, today: LocalDate): String = "Last heard ${day(lastHeard, today)}"

    /**
     * The diary footer's two numerals: how many times you played it, and how
     * many days it has been with you (first play to today). Only for an album
     * played in Yoin; a never-played album has no footer at all.
     */
    fun footer(plays: Int, firstHeard: LocalDate, today: LocalDate): MemoryFooterStats {
        val days = daysBetween(firstHeard, today)
        return MemoryFooterStats(
            plays = plays,
            playsCaption = if (plays == 1) "play" else "plays",
            days = days,
            daysCaption = "${if (days == 1) "day" else "days"} since ${day(firstHeard, today)}",
        )
    }
}

/** The diary footer: two numerals, each with a one-line caption (UI strings, English). */
data class MemoryFooterStats(
    val plays: Int,
    val playsCaption: String,
    val days: Int,
    val daysCaption: String,
)

// ---- ported from app/src/main/java/com/gpo/yoin/ui/memories/copy/MemoryScores.kt (verbatim)
/**
 * The one score rounding every Memories surface shows (the emblem's label and tier, the card, Yoin's copy,
 * the diary's track rows): JS `Math.round(score * 10) / 10`, halves up, so 9.95 shows "10.0" and earns
 * the 10.0 tier. `String.format("%.1f")` / `toFixed(1)` would show 9.95 as "9.9" on a binary float.
 *
 * A [Float] score (Room stores ratings as REAL / Float) is read through its shortest decimal form first:
 * 9.95f is 9.9499998… in binary, but the user typed 9.95.
 */
object MemoryScores {
    /** The displayed score in tenths (9.95 → 100). */
    fun tenths(score: Double): Long = floor(score * 10 + 0.5).toLong()

    fun tenths(score: Float): Long = tenths(score.toString().toDouble())

    /** One decimal: "9.0", "8.5", "10.0". */
    fun text(score: Double): String = textOfTenths(tenths(score))

    fun text(score: Float): String = textOfTenths(tenths(score))

    private fun textOfTenths(tenths: Long): String = "${tenths / 10}.${tenths % 10}"
}

// ---- ported from app/src/main/java/com/gpo/yoin/ui/memories/copy/MemorySentences.kt (verbatim)
/**
 * Whole-sentence handling for every excerpt Memories shows. Ported from the
 * approved prototype (docs/handoff/memories-showcase/twostate4.html:
 * `sentences`, `joinS`, `wlen`). The card never cuts a sentence and never
 * shows an ellipsis, so everything that picks text works in whole sentences.
 */
object MemorySentences {
    private const val FULL_STOPS = "。！？!?"
    private const val CLOSERS = "。！？!?.”’」）)"

    /**
     * Splits on 。！？.!? A "." directly before a digit (8.5) is not a full
     * stop. Closing quotes and brackets after a stop stay with its sentence.
     */
    fun split(text: String): List<String> {
        val out = mutableListOf<String>()
        val current = StringBuilder()
        var i = 0
        while (i < text.length) {
            val c = text[i]
            current.append(c)
            val next = text.getOrNull(i + 1)
            if (c in FULL_STOPS || (c == '.' && (next == null || next !in '0'..'9'))) {
                while (i + 1 < text.length && text[i + 1] in CLOSERS) {
                    i++
                    current.append(text[i])
                }
                current.toString().trim().takeIf(String::isNotEmpty)?.let(out::add)
                current.clear()
            }
            i++
        }
        current.toString().trim().takeIf(String::isNotEmpty)?.let(out::add)
        return out
    }

    /**
     * Joins sentences back into running text: a space between two sentences,
     * none after CJK text or full-width punctuation.
     *
     * Deviation from the prototype: there a closing ” or 」 never takes a
     * space, so an English sentence ending in a quote ran into the next one
     * ("He said “stay.”Then…"). Here a closing quote takes the space unless the
     * character it closes on is CJK.
     */
    fun join(sentences: List<String>): String = sentences.fold("") { acc, sentence ->
        if (acc.isEmpty() || !acc.needsSpaceAfter()) acc + sentence else "$acc $sentence"
    }

    /**
     * Weighted length for the Medium teaser cap: a Han character (and CJK or
     * full-width punctuation) counts 1, anything else 0.5. Counted per code
     * point, so an emoji is one unit of 0.5.
     */
    fun weightedLength(text: String): Double {
        var total = 0.0
        var i = 0
        while (i < text.length) {
            val codePoint = text.codePointAt(i)
            total += if (codePoint in 0x2E80..0x9FFF || codePoint in 0xF900..0xFFEF) 1.0 else 0.5
            i += Character.charCount(codePoint)
        }
        return total
    }

    private fun String.needsSpaceAfter(): Boolean {
        val last = last()
        if (last.isCjkOrFullWidth()) return false
        if (last == '”') {
            val closed = dropLast(1).lastOrNull() ?: return true
            return !closed.isCjkOrFullWidth()
        }
        return true
    }

    private fun Char.isCjkOrFullWidth(): Boolean =
        this in '\u3000'..'\u303F' || this in '\uFF00'..'\uFFEF' || this in '\u3400'..'\u9FFF'
}

// ---- ported from app/src/main/java/com/gpo/yoin/ui/memories/copy/MemoryExcerpt.kt (verbatim)
/** Type size tier of a card excerpt, by UTF-16 length (the prototype's ts-aq-s / ts-aq-m). */
enum class MemoryExcerptSize { SHORT, MEDIUM, LONG }

/** Which voice the card is quoting. The label is an app-language string at the call site. */
enum class MemoryExcerptKind { REVIEW, NOTE }

/**
 * The signature under a quote: a small label ([kind]) and an optional detail
 * (a date, or a song title and anchor). The card paints these as two levels.
 * There is no "in Diary".
 */
data class MemoryExcerptAttribution(
    val kind: MemoryExcerptKind,
    val detail: String? = null,
)

/**
 * One candidate for the card's excerpt slot. The card shows the first
 * candidate that fits; [text] null is the last resort, the attribution alone.
 * Never an ellipsis.
 */
data class MemoryExcerptCandidate(
    /** The user's words, whole sentences, without quotes; null for the attribution-only line. */
    val text: String?,
    val attribution: MemoryExcerptAttribution,
) {
    val attributionOnly: Boolean get() = text == null

    val size: MemoryExcerptSize
        get() = when {
            text == null || text.length > 60 -> MemoryExcerptSize.LONG
            text.length <= 16 -> MemoryExcerptSize.SHORT
            else -> MemoryExcerptSize.MEDIUM
        }
}

/**
 * Card excerpt candidates, best first, ported from the approved prototype
 * (twostate4.html: `excerptCands`, `noteBy`, `sortedNotes`).
 *
 * Whole sentences from the start of the review's first paragraph; with no
 * review, the first song note in album order; then the shortest song note;
 * then the attribution line alone. On a Medium window the card is a teaser at
 * any slot height: at most two sentences and about 60 weighted characters
 * ([MemorySentences.weightedLength]), the first sentence alone always allowed.
 * Phones are capped by the slot instead, so they get every sentence count.
 */
object MemoryExcerpt {
    const val MEDIUM_TEASER_MAX_SENTENCES = 2
    const val MEDIUM_TEASER_MAX_WEIGHT = 60.0

    fun candidates(input: MemoryCopyInput, capped: Boolean, today: LocalDate): List<MemoryExcerptCandidate> {
        val songNotes = input.notes.filter { note -> note.track != null }
        val out = mutableListOf<MemoryExcerptCandidate>()
        val lastAttribution: MemoryExcerptAttribution
        val review = input.review?.takeIf(String::isNotBlank)
        if (review != null) {
            lastAttribution = reviewAttribution(input.reviewWrittenOn, today)
            val sentences = MemorySentences.split(review.substringBefore('\n'))
            val most = if (capped) minOf(MEDIUM_TEASER_MAX_SENTENCES, sentences.size) else sentences.size
            for (k in most downTo 1) {
                val text = MemorySentences.join(sentences.take(k))
                if (!capped || k == 1 || MemorySentences.weightedLength(text) <= MEDIUM_TEASER_MAX_WEIGHT) {
                    out += MemoryExcerptCandidate(text, lastAttribution)
                }
            }
        } else if (songNotes.isNotEmpty()) {
            val first = albumOrder(input.notes).first { note -> note.track != null }
            lastAttribution = noteAttribution(first, today)
            out += MemoryExcerptCandidate(first.text, lastAttribution)
        } else {
            return emptyList()
        }
        songNotes.minByOrNull { note -> note.text.length }?.let { shortest ->
            out += MemoryExcerptCandidate(shortest.text, noteAttribution(shortest, today))
        }
        out += MemoryExcerptCandidate(text = null, attribution = lastAttribution)
        return out
    }

    /**
     * Album notes first, then song notes by track number; within a song,
     * anchored notes by position and unanchored ones after them.
     */
    fun albumOrder(notes: List<MemoryCopyNote>): List<MemoryCopyNote> = notes.sortedWith(
        compareBy<MemoryCopyNote> { note -> note.track?.number ?: -1 }
            .thenBy { note -> note.positionMs ?: Long.MAX_VALUE },
    )

    fun reviewAttribution(writtenOn: LocalDate?, today: LocalDate): MemoryExcerptAttribution =
        MemoryExcerptAttribution(
            kind = MemoryExcerptKind.REVIEW,
            detail = writtenOn?.let { date -> MemoryDates.day(date, today) },
        )

    /**
     * A song note's detail is the title plus its anchor ("Satellite Hearts 2:21");
     * an album note's detail is the date ("Sep 12"). Deviation from the prototype:
     * a song note without an anchor read "… 0:00" there; here it carries no time.
     */
    fun noteAttribution(note: MemoryCopyNote, today: LocalDate): MemoryExcerptAttribution {
        val track = note.track
        val detail = if (track == null) {
            MemoryDates.day(note.writtenOn, today)
        } else {
            val anchor = note.positionMs?.let { position -> " ${anchorTime(position)}" }.orEmpty()
            "${track.title}$anchor"
        }
        return MemoryExcerptAttribution(kind = MemoryExcerptKind.NOTE, detail = detail)
    }

    /** m:ss of a note's anchor, whole seconds. */
    fun anchorTime(positionMs: Long): String {
        val seconds = (positionMs / 1000L).coerceAtLeast(0L)
        return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
    }
}

// ---- ported from app/src/main/java/com/gpo/yoin/ui/memories/copy/MemoryVoice.kt (verbatim)
/** The language Yoin's own prose is written in: the narration and its question. */
enum class MemoryProseLanguage { EN, ZH }

/**
 * Where the card's title came from. The serif belongs to the titles someone wrote for this memory: Yoin's
 * [AI] title and the [USER]'s own (AlbumMemoryTitleStore). [MemoryVoice] never produces [USER]; the
 * coordinator lays the user's title over Yoin's.
 */
enum class MemoryTitleKind { AI, MOTIF, ALBUM, USER }

/** A fact Yoin has already said on this card; the narration never says one twice. */
enum class MemoryFact { PLAYS, RANGE, COVERAGE, NOTES, TOP, SCORE }

/** One song of the album, in album order. [rating] is null when unrated. */
data class MemoryCopyTrack(
    val number: Int,
    val title: String,
    val rating: Float?,
)

/** A note the user wrote: on a song ([track] set) or on the whole album ([track] null). */
data class MemoryCopyNote(
    val text: String,
    val writtenOn: LocalDate,
    val track: MemoryCopyTrack? = null,
    val positionMs: Long? = null,
)

/** Play history in Yoin only (never visits). Absent when the album was never played in Yoin. */
data class MemoryListening(
    val plays: Int,
    val firstHeard: LocalDate,
    val lastHeard: LocalDate,
)

/**
 * Everything Yoin's copy may look at for one album memory. Built by the
 * coordinator; the copy functions never touch the repository or a clock.
 */
data class MemoryCopyInput(
    val albumName: String,
    val aiTitle: String?,
    val review: String?,
    val reviewWrittenOn: LocalDate?,
    /** Oldest first. Ties within a day keep this order. */
    val notes: List<MemoryCopyNote>,
    /** Album order. */
    val tracks: List<MemoryCopyTrack>,
    val ratedTracks: Int,
    val totalTracks: Int,
    /** The user's album rating; null unless the card shows an album score. */
    val albumScore: Float?,
    val listening: MemoryListening?,
)

/** Yoin's words on one card. [narration] and [question] only exist while there is no review. */
data class MemoryVoiceCopy(
    val language: MemoryProseLanguage,
    val titleKind: MemoryTitleKind,
    val title: String,
    val narration: String?,
    val question: String?,
    val said: Set<MemoryFact>,
)

/**
 * The listening facts handed to Gemini for the narration, already phrased in
 * [language] where they are words (months, "two days ago"). Never carries
 * the review or the notes' text.
 */
data class MemoryNarrationBrief(
    val language: MemoryProseLanguage,
    val facts: List<String>,
    /**
     * A title on the card whose facts the narration must not repeat. Always null since the motif titles went
     * (owner, 2026-10-06); kept in [signal] so cached narrations stay valid.
     */
    val alreadySaid: String?,
) {
    val languageName: String
        get() = when (language) {
            MemoryProseLanguage.ZH -> "Simplified Chinese"
            MemoryProseLanguage.EN -> "English"
        }

    /** Stable text of everything that shapes the prompt; the cache key hashes it. */
    val signal: String
        get() = buildString {
            append(language.name).append('\n')
            append(alreadySaid.orEmpty()).append('\n')
            facts.forEach { fact -> append(fact).append('\n') }
        }
}

/**
 * Yoin's voice, ported from the approved prototype (twostate4.html:
 * `writesIn`, `signals`, `narrative` ①–④, `voice`, `num`).
 *
 * The rule for every line Yoin writes on a memory: second person, past tense,
 * one or two sentences, built only from local signals (play count, date span,
 * season, track names, the top-rated track). It never judges the music, never
 * quotes or paraphrases the review or the notes, and never names the mechanism
 * ("memory"). The question follows from the fact before it.
 *
 * The prototype's motif titles (counted lines such as "18 plays since August")
 * are gone (owner, 2026-10-06): the title is the AI's, else the album's name.
 *
 * Beyond the prototype (its samples were all played): an album never played
 * in Yoin has no [MemoryListening]. Then every template drops the clause that
 * needs plays or dates instead of saying "0 plays".
 */
object MemoryVoice {
    private val ZH_NUM = listOf("零", "一", "两", "三", "四", "五", "六", "七", "八", "九", "十", "十一", "十二")
    private val EN_NUM = listOf(
        "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve",
    )

    /**
     * Which script the user writes in, from the review and the notes. One Han
     * character carries about as much as two latin letters. Only Han counts as
     * Chinese: any kana or hangul means Japanese or Korean, which have no
     * templates, so Yoin falls back to the app language. Nothing written yet:
     * the app language.
     */
    fun writesIn(
        review: String?,
        noteTexts: List<String>,
        appLanguage: MemoryProseLanguage = MemoryProseLanguage.EN,
    ): MemoryProseLanguage {
        var han = 0
        var latin = 0
        (sequenceOf(review.orEmpty()) + noteTexts.asSequence()).forEach { text ->
            text.forEach { c ->
                when (c) {
                    in '\u3040'..'\u30FF', in '\uAC00'..'\uD7AF' -> return appLanguage
                    in '\u3400'..'\u9FFF' -> han++
                    in 'A'..'Z', in 'a'..'z' -> latin++
                }
            }
        }
        if (han == 0 && latin == 0) return appLanguage
        return if (han * 2 >= latin) MemoryProseLanguage.ZH else MemoryProseLanguage.EN
    }

    /** Yoin's title, narration and question, in the language the user writes in. */
    fun compose(
        input: MemoryCopyInput,
        today: LocalDate,
        appLanguage: MemoryProseLanguage = MemoryProseLanguage.EN,
    ): MemoryVoiceCopy = composeIn(
        input = input,
        today = today,
        language = writesIn(input.review, input.notes.map(MemoryCopyNote::text), appLanguage),
    )

    /** [compose] with the prose language fixed. */
    fun composeIn(input: MemoryCopyInput, today: LocalDate, language: MemoryProseLanguage): MemoryVoiceCopy {
        val signals = signals(input, today)
        val said = mutableSetOf<MemoryFact>()
        // A title is something someone wrote: the AI's (the user's lies over it later). Without one the album's
        // name stands in — owner, 2026-10-06: a counted line ("18 plays since August") is no title.
        val aiTitle = input.aiTitle?.takeIf(String::isNotBlank)
        val titleKind = if (aiTitle != null) MemoryTitleKind.AI else MemoryTitleKind.ALBUM
        val title = aiTitle ?: input.albumName
        var narration: String? = null
        var question: String? = null
        if (input.review.isNullOrBlank()) {
            val told = narrative(input, signals, language, today)
            narration = told.narration
            question = told.question
            said += told.uses
        }
        return MemoryVoiceCopy(language, titleKind, title, narration, question, said)
    }

    /**
     * The facts Gemini may narrate from, or null when there is nothing to
     * narrate (a review is on the card, or there is no listening signal at all).
     */
    fun narrationBrief(input: MemoryCopyInput, voice: MemoryVoiceCopy, today: LocalDate): MemoryNarrationBrief? {
        if (!input.review.isNullOrBlank()) return null
        val language = voice.language
        val zh = language == MemoryProseLanguage.ZH
        val signals = signals(input, today)
        val facts = mutableListOf<String>()
        input.listening?.let { listening ->
            facts += "Plays in Yoin: ${listening.plays}"
            facts += "Listening since: ${since(listening, today, language)}"
            facts += "Last played: ${ago(listening, signals, today, language)}"
        }
        if (signals.seasons >= 2) facts += "Seasons between the first and the latest play: ${signals.seasons}"
        if (input.ratedTracks > 0 && input.totalTracks > 0) {
            facts += "Tracks rated: ${input.ratedTracks} of ${input.totalTracks}"
        }
        signals.top?.let { top ->
            facts += "Highest-rated track: ${trackName(top.title, zh)}, ${score(top.rating ?: 0f)}"
        }
        input.albumScore?.let { albumScore -> facts += "Album score the listener gave: ${score(albumScore)}" }
        if (signals.notes > 0) {
            val span = signals.noteDays?.takeIf { signals.notes >= 2 }?.let { days -> ", over $days days" }.orEmpty()
            val latest = signals.latest?.track?.title
                ?.let { title -> "on the track ${trackName(title, zh)}" }
                ?: "about the whole album"
            facts += "Notes written: ${signals.notes}$span; the latest is $latest"
        }
        if (facts.isEmpty()) return null
        return MemoryNarrationBrief(
            language = language,
            facts = facts,
            alreadySaid = null,
        )
    }

    /**
     * A small count in words: 两 for two in Chinese (counting only: 两天,
     * 两条), "two" in English; numerals past twelve.
     */
    fun num(n: Int, language: MemoryProseLanguage, capitalize: Boolean = false): String = when (language) {
        MemoryProseLanguage.ZH -> ZH_NUM.getOrNull(n) ?: n.toString()
        MemoryProseLanguage.EN -> {
            val word = EN_NUM.getOrNull(n) ?: n.toString()
            if (capitalize) word.replaceFirstChar { c -> c.titlecase(Locale.ROOT) } else word
        }
    }

    internal data class Signals(
        val notes: Int,
        val coverage: Double,
        /** First to latest note, both days counted; null without notes. */
        val noteDays: Int?,
        val latest: MemoryCopyNote?,
        /** Whole seasons (91 days) between the first and the latest play; 0 when never played. */
        val seasons: Int,
        val top: MemoryCopyTrack?,
        /** Days since the latest play; null when never played. */
        val agoDays: Int?,
    )

    internal data class Told(val narration: String?, val question: String, val uses: Set<MemoryFact>)

    internal fun signals(input: MemoryCopyInput, today: LocalDate): Signals {
        val dated = input.notes.sortedBy(MemoryCopyNote::writtenOn)
        val listening = input.listening
        return Signals(
            notes = input.notes.size,
            coverage = if (input.totalTracks > 0) input.ratedTracks.toDouble() / input.totalTracks else 0.0,
            noteDays = if (dated.isEmpty()) {
                null
            } else {
                MemoryDates.daysBetween(dated.first().writtenOn, dated.last().writtenOn) + 1
            },
            latest = dated.lastOrNull(),
            seasons = listening?.let {
                floor(MemoryDates.daysBetween(it.firstHeard, it.lastHeard) / 91.0 + 0.5).toInt()
            } ?: 0,
            // the first track with the highest score, in album order
            top = input.tracks
                .filter { track -> track.rating != null }
                .reduceOrNull { best, track -> if (track.rating!! > best.rating!!) track else best },
            agoDays = listening?.let { MemoryDates.daysBetween(it.lastHeard, today) },
        )
    }

    /** "since February" / "二月以来"; a first play in another year carries it: "February 2025" / "2025年二月". */
    internal fun since(listening: MemoryListening, today: LocalDate, language: MemoryProseLanguage): String {
        val first = listening.firstHeard
        val otherYear = first.year != today.year
        val month = MemoryDates.monthName(first.monthValue, language)
        return when (language) {
            MemoryProseLanguage.ZH -> (if (otherYear) "${first.year}年" else "") + month
            MemoryProseLanguage.EN -> month + if (otherYear) " ${first.year}" else ""
        }
    }

    /** "two days ago" / "前天"; a week or more back, the date itself: "on Sep 20" / "9月20日". */
    internal fun ago(
        listening: MemoryListening,
        signals: Signals,
        today: LocalDate,
        language: MemoryProseLanguage,
    ): String {
        val n = signals.agoDays ?: MemoryDates.daysBetween(listening.lastHeard, today)
        return when (language) {
            MemoryProseLanguage.ZH -> when {
                n <= 0 -> "今天"
                n == 1 -> "昨天"
                n == 2 -> "前天"
                n < 7 -> "${ZH_NUM[n]}天前"
                else -> MemoryDates.dayZh(listening.lastHeard, today)
            }
            MemoryProseLanguage.EN -> when {
                n <= 0 -> "today"
                n == 1 -> "yesterday"
                n < 7 -> "${EN_NUM[n]} days ago"
                else -> "on ${MemoryDates.day(listening.lastHeard, today)}"
            }
        }
    }

    /** The narration + question shown when there is no review yet. */
    internal fun narrative(
        input: MemoryCopyInput,
        signals: Signals,
        language: MemoryProseLanguage,
        today: LocalDate,
    ): Told {
        val zh = language == MemoryProseLanguage.ZH
        val listening = input.listening
        val noteDays = signals.noteDays
        // ① notes, nothing rated
        if (signals.notes >= 2 && noteDays != null && input.ratedTracks == 0 && input.albumScore == null) {
            val track = signals.latest?.track?.title
            val narration = when {
                zh ->
                    "${num(noteDays, language)}天里记了${num(signals.notes, language)}条笔记，" +
                        (track?.let { "最近一条写在《$it》。" } ?: "最近一条写给整张专辑。")
                else ->
                    "${num(signals.notes, language, capitalize = true)} notes in ${num(noteDays, language)} " +
                        "day${if (noteDays > 1) "s" else ""}; " +
                        (track?.let { "the latest was on $it." } ?: "the latest was about the whole album.")
            }
            return Told(
                narration = narration,
                question = if (zh) "合起来看，这张专辑你会怎么说？" else "Put together, what would you say about the album?",
                uses = setOf(MemoryFact.NOTES),
            )
        }
        // ② rated track by track
        val top = signals.top
        if (signals.coverage >= 0.6 && top != null) {
            val topScore = score(top.rating ?: 0f)
            val topLine = if (zh) {
                "最高分是《${top.title}》的 $topScore。"
            } else {
                "${top.title} scored highest, ${article(topScore)} $topScore."
            }
            val question = if (zh) "那整张专辑呢？" else "And the album as a whole?"
            if (signals.seasons >= 2) {
                return Told(
                    narration = if (zh) {
                        "你跨了${num(signals.seasons, language)}个季节回来听，$topLine"
                    } else {
                        "You came back across ${num(signals.seasons, language)} seasons. $topLine"
                    },
                    question = question,
                    uses = setOf(MemoryFact.RANGE, MemoryFact.TOP),
                )
            }
            // the count and the top score are two facts, said as two clauses
            if (listening != null) {
                return Told(
                    narration = if (zh) {
                        "听了 ${listening.plays} 遍，$topLine"
                    } else {
                        "${playsEn(listening.plays)} in, ${top.title} is still your top track at $topScore."
                    },
                    question = question,
                    uses = setOf(MemoryFact.PLAYS, MemoryFact.TOP),
                )
            }
            return Told(narration = topLine, question = question, uses = setOf(MemoryFact.TOP))
        }
        // ③ an album score, no words yet
        val albumScore = input.albumScore
        if (albumScore != null) {
            val scoreText = score(albumScore)
            val question = if (zh) {
                "你给了 $scoreText 分，是哪里打动了你？"
            } else {
                "You gave it ${article(scoreText)} $scoreText. What earned it?"
            }
            if (listening == null) return Told(narration = null, question = question, uses = setOf(MemoryFact.SCORE))
            val ago = ago(listening, signals, today, language)
            val since = since(listening, today, language)
            return Told(
                narration = if (zh) {
                    "${since}以来听了 ${listening.plays} 遍，最近一次是$ago。"
                } else {
                    "${playsEn(listening.plays)} since $since, the last one $ago."
                },
                question = question,
                uses = setOf(MemoryFact.PLAYS, MemoryFact.RANGE, MemoryFact.SCORE),
            )
        }
        // ④ fallback
        return Told(
            narration = null,
            question = if (zh) "这张专辑，留下了什么？" else "What stays with you from this one?",
            uses = emptySet(),
        )
    }

    /** Narration then question as one paragraph: Chinese joins without a space. */
    fun paragraph(narration: String?, question: String?, language: MemoryProseLanguage): String? {
        val parts = listOfNotNull(narration?.takeIf(String::isNotBlank), question?.takeIf(String::isNotBlank))
        if (parts.isEmpty()) return null
        return parts.joinToString(if (language == MemoryProseLanguage.ZH) "" else " ")
    }

    /** One decimal with the shared Memories rounding ([MemoryScores]): 9.0, 8.5, and 9.95 → 10.0. */
    internal fun score(value: Float): String = MemoryScores.text(value)

    // Deviation from the prototype, which always wrote "a 8.5": English takes "an" before eight.
    private fun article(scoreText: String): String = if (scoreText.startsWith("8")) "an" else "a"

    // Deviation from the prototype, which wrote "1 plays": the singular for one play.
    private fun playsEn(plays: Int): String = if (plays == 1) "1 play" else "$plays plays"

    private fun trackName(title: String, zh: Boolean): String = if (zh) "《$title》" else title
}

// ---- the phone's Gemini narration, read from its synced memory_copy row (Android MemoryNarrationSource)

/** One narration and its closing question, as the phone cached them. */
data class MemoryNarrationText(val narration: String, val question: String)

/**
 * The phone's narration for a Memory, as Android reads its cache (`GeminiMemoryNarrationSource.narrate`): only when
 * the row's `promptHash` is the key of today's brief (`narration-v2:<brief.signal.hashCode()>`, Java's String hash, the
 * same on the JVM), so a stale line is never shown; the text is the tagged `[NARRATION]…[/NARRATION]
 * [QUESTION]…[/QUESTION]` (GeminiResponseParsers.parseMemoryNarration). Null: the local template speaks.
 */
object MemoryNarrationCache {
    /** Android `GeminiService.MEMORY_NARRATION_PROMPT_VERSION`. */
    const val PROMPT_VERSION = 2

    fun key(brief: MemoryNarrationBrief): String = "narration-v$PROMPT_VERSION:${brief.signal.hashCode()}"

    fun read(copyText: String?, promptHash: String?, brief: MemoryNarrationBrief?): MemoryNarrationText? {
        if (brief == null || copyText.isNullOrBlank() || promptHash != key(brief)) return null
        return parse(copyText)
    }

    fun parse(rawText: String): MemoryNarrationText? {
        fun clean(text: String?): String? = text
            ?.replace(Regex("""\s*\n\s*"""), " ")
            ?.trim()
            ?.trim('"', '“', '”')
            ?.trim()
            ?.takeIf(String::isNotEmpty)
        val narration = clean(tag(rawText, "NARRATION")) ?: return null
        val question = clean(tag(rawText, "QUESTION")) ?: return null
        if (!question.endsWith("?") && !question.endsWith("？")) return null
        return MemoryNarrationText(narration, question)
    }

    private fun tag(text: String, tag: String): String? {
        val escaped = Regex.escape(tag)
        val open = Regex("""\[\s*$escaped\s*\]""", RegexOption.IGNORE_CASE).find(text) ?: return null
        val start = open.range.last + 1
        val end = Regex("""\[\s*/\s*$escaped\s*\]""", RegexOption.IGNORE_CASE).find(text, start)?.range?.first ?: text.length
        return text.substring(start, end)
    }
}
