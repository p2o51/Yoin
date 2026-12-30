package com.gpo.yoin.shared.inbox.image

import com.gpo.yoin.shared.transfer.TrackMatcher

/*
 * The flat facade iOS reads the Inbox pictures' rules through (YOI-97 on iOS): Android's merge of the recognizers'
 * readings, the song-name rules, the model question and the reading of its answer, the verdicts and 选词's word
 * tiles, all as plain functions. Swift calls it as `YoinInboxPictures.shared.…`; every argument is passed (Swift sees
 * no Kotlin defaults) and sets come as lists. The app keeps the reading (Vision), the model calls, the searches and
 * the storage.
 */
object YoinInboxPictures {
    /** No more than this many names from one picture go to search. */
    const val maxCandidates: Int = CombinedExtractor.MAX_CANDIDATES

    /** No more than this many are asked of a model. */
    const val maxModelSongs: Int = SongNamePrompt.MAX_SONGS

    /** How many of a search's songs are weighed. */
    const val searchDepth: Int = ImageSongJudge.SEARCH_DEPTH

    const val modelMaxOutputTokens: Int = SongNamePrompt.MAX_OUTPUT_TOKENS
    const val modelTemperature: Float = SongNamePrompt.TEMPERATURE

    private val judge = ImageSongJudge(SharedImageSongMatching)

    // ── What was read ───────────────────────────────────────────────────────────────────────────────

    /** One line read, [left]..[right] × [top]..[bottom] in the picture's pixels; [confidence] 0..1. */
    fun line(text: String, left: Int, top: Int, right: Int, bottom: Int, confidence: Float): OcrLine =
        OcrLine(text, left, top, right, bottom, confidence)

    /** The three recognizers' readings of one picture as one, in reading order (Android's [OcrMerge]). */
    fun merge(chinese: List<OcrLine>, japanese: List<OcrLine>, korean: List<OcrLine>): List<OcrLine> =
        OcrMerge.merge(chinese, japanese, korean)

    /** The lines as plain text, one per line. */
    fun text(lines: List<OcrLine>): String = OcrText(lines).text

    // ── The names in it ─────────────────────────────────────────────────────────────────────────────

    /** Yoin's own rules: the names in [lines], most telling first. */
    fun rules(lines: List<OcrLine>): List<SongCandidate> = RuleSongExtractor.extract(OcrText(lines))

    fun modelInstructions(): String = SongNamePrompt.systemInstruction()

    /**
     * [lines] as the model reads them (Android `ImageNameReader`): misread dashes put right and a chart's places left out
     * ([OcrText.forNames]), then the picture's layout ([SongNamePrompt.layout]: one line per row, " | " between pieces on a row, a blank line between
     * blocks). What [modelUserPrompt] and [modelPrompt] take.
     */
    fun modelText(lines: List<OcrLine>): String = SongNamePrompt.layout(OcrText(lines).forNames())

    /** The input paired with [modelInstructions]. */
    fun modelUserPrompt(text: String): String = SongNamePrompt.userPrompt(text)

    /** The one-string prompt (instructions and text) for a service with no separate instructions. */
    fun modelPrompt(text: String): String = SongNamePrompt.prompt(text)

    /** A model's plain-text answer read; null when it isn't the JSON asked for. */
    fun parseModelAnswer(raw: String): List<AiSongName>? = SongNamePrompt.parse(raw)

    fun songName(title: String, artist: String?, album: String?): AiSongName = AiSongName(title, artist, album)

    /** A structured answer's names cleaned up as [parseModelAnswer]'s are. */
    fun tidy(names: List<AiSongName>): List<AiSongName> = SongNamePrompt.tidy(names)

    /**
     * The candidates a model's [names] make in [lines]: the model's alone, even none (the rules only when no model
     * answered) but for a list's rows it left out, a title the text doesn't have dropped as made up ([SongNamePrompt.writtenIn]).
     */
    fun candidates(lines: List<OcrLine>, names: List<AiSongName>): List<SongCandidate> =
        OcrText(lines).let { SongNamePrompt.candidates(it.forNames(), names, read = it) }

    // ── What a search found ─────────────────────────────────────────────────────────────────────────

    /** "found", "review" or "not_found" for [trackTitle] by [trackArtist] against a candidate read off a picture. */
    fun verdict(title: String, artist: String?, readText: String, trackTitle: String?, trackArtist: String?): String =
        judge.verdict(title, artist, readText, trackTitle, trackArtist).code

    /** Whether one of [artist]'s names is written in [text], however it was cased. */
    fun artistNamedIn(text: String, artist: String?): Boolean = judge.artistNamedIn(text, artist)

    /** A version a catalogue spells in a title ("live", "remix"), lower-cased: what the 改 picker tags. */
    fun versionTags(title: String?): List<String> = TrackMatcher.versionTags(title).toList()

    /** The same name however it was written: what a candidate is kept under. */
    fun key(text: String): String = ImageNoise.fold(text)

    // ── 选词 ─────────────────────────────────────────────────────────────────────────────────────────

    /** [text]'s word tiles (Foundation's word breaker on iOS); [characters]: 逐字. */
    fun words(text: String, characters: Boolean): List<WordTile> = WordTiles.words(text, characters, platformWordBreaker)

    /** The picked tiles joined as one search, as they were written. */
    fun join(text: String, tiles: List<WordTile>, picked: List<Int>): String = WordTiles.join(text, tiles, picked.toSet())

    /** The tiles a slide from [from] to [to] crosses. */
    fun range(from: Int, to: Int): List<Int> = WordTiles.range(from, to).sorted()
}
