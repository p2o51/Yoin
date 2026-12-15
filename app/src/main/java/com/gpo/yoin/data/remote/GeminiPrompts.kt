package com.gpo.yoin.data.remote

/** Prompt builders for [GeminiService] AI calls. */
internal object GeminiPrompts {

    fun memoryCopy(
        albumName: String,
        artist: String?,
        year: Int?,
        averageRating: Float?,
        ratedSongCount: Int,
        totalSongCount: Int,
    ): String {
        val artistLine = artist?.takeIf(String::isNotBlank) ?: "Unknown artist"
        val yearLine = year?.toString() ?: "Unknown year"
        val ratingLine = averageRating
            ?.takeIf { it > 0f }
            ?.let { "%.1f / 10, based on %d of %d songs rated".format(it, ratedSongCount, totalSongCount) }
            ?: "User hasn't rated this album yet"
        return """
You are writing a single short line of poetic Chinese reflection for a music
memory card. The user is revisiting this album on a private music journal.

Album: $albumName
Artist: $artistLine
Year: $yearLine
User rating signal: $ratingLine

Write ONE line in Simplified Chinese, 30 to 60 characters, no quotes, no
emoji, no hashtags, no english, no line break. Evoke the emotional echo of
this album — not a factual summary. Avoid clichés like "经典" or "神专".
Output only the line itself.
        """.trimIndent()
    }

    fun memoryTitle(
        albumName: String,
        artist: String?,
        year: Int?,
        writingKind: String,
        writingText: String,
    ): String {
        val artistLine = artist?.takeIf(String::isNotBlank) ?: "Unknown artist"
        val yearLine = year?.toString() ?: "Unknown year"
        return """
You are titling a private music-journal entry. The user wrote the following
$writingKind about an album; give it a short title.

Album: $albumName
Artist: $artistLine
Year: $yearLine

Their $writingKind:
$writingText

Write ONE title that captures the heart of what they wrote, drawing on what
you know about this album's sound and background where it sharpens the title.
Same language as their text. At most 14 CJK characters or 34 latin characters.
No quotes, no emoji, no trailing period, no line break.
Output only the title itself.
        """.trimIndent()
    }

    fun canonicalAbout(
        title: String,
        artist: String,
        album: String,
        targetLanguage: String,
        searchLead: String,
    ): String = """
Search for and provide detailed information about the following song:

Song: $title
Artist: $artist
Album: $album

$searchLead Write all human-readable
answers in $targetLanguage. Respond strictly in the following tagged format.
If any information cannot be found, write "N/A" inside the tag.

[CREATION_TIME]
When the song was created/recorded
[/CREATION_TIME]

[CREATION_LOCATION]
Where the song was created/recorded
[/CREATION_LOCATION]

[LYRICIST]
Lyricist(s)
[/LYRICIST]

[COMPOSER]
Composer(s)
[/COMPOSER]

[PRODUCER]
Producer(s)
[/PRODUCER]

[REVIEW]
A 2-4 sentence analysis of the song including its background, musical characteristics, and cultural significance. Be insightful and professional but not overly academic.
[/REVIEW]

Respond strictly in the tagged format above. Every field must include its corresponding tags.
    """.trimIndent()

    fun askAboutSong(
        title: String,
        artist: String,
        album: String,
        question: String,
        targetLanguage: String,
        searchLead: String,
        // What the listener attached with @ (YOI-94); none leaves the prompt exactly as before.
        context: AskContext = AskContext.None,
    ): String = """
Answer the following question about the song "$title" from the album "$album" by $artist.
$searchLead
Write the title and answer in $targetLanguage.

Respond strictly in the following tagged format:

[TITLE]
A concise headline that summarises the question — no more than 8 words, no trailing punctuation. This is shown as the visual heading above your answer, so it should feel like a title, not a full sentence.
[/TITLE]

[ANSWER]
The detailed answer. No more than 120 words. Plain prose only — no citation markers, headers, or bullet points.
[/ANSWER]
${AskContextPrompt.render(context).let { block -> if (block.isEmpty()) "" else "\n$block\n" }}
Question: $question
    """.trimIndent()

    fun askTitle(
        title: String,
        artist: String,
        album: String,
        question: String,
        targetLanguage: String,
    ): String = """
Write a concise visual heading for an in-progress Gemini answer about this song.
Write the heading in $targetLanguage.

Song: $title
Artist: $artist
Album: $album
Question: $question

Return only the heading. No more than 8 words. No trailing punctuation. Do not
answer the question.
    """.trimIndent()

    fun lyricsTranslation(
        title: String,
        artist: String,
        lines: List<String>,
        targetLanguage: String,
    ): String {
        val indexedLines = lines.mapIndexed { index, line -> "[$index] $line" }
            .joinToString("\n")
        return """
Translate these lyric lines into $targetLanguage.

Song: $title
Artist: $artist

Preserve line count and meaning. Keep imagery natural, concise, and singable.
Return strictly one tagged block per source line:

[L0]translation for line 0[/L0]
[L1]translation for line 1[/L1]

Lines:
$indexedLines
        """.trimIndent()
    }

    fun releaseNames(
        title: String,
        artist: String,
        album: String?,
        durationMs: Long?,
        otherNames: List<Pair<String, String>>,
        searchLead: String,
    ): String {
        val length = durationMs?.takeIf { it > 0 }?.let { ms ->
            val seconds = ms / 1_000
            "Length: %d:%02d\n".format(seconds / 60, seconds % 60)
        }.orEmpty()
        val albumLine = album?.takeIf(String::isNotBlank)?.let { "Album: $it\n" }.orEmpty()
        val others = otherNames.takeIf { it.isNotEmpty() }?.joinToString(separator = "") { (t, a) ->
            "Also listed as: $t — $a\n"
        }.orEmpty()
        return """
A music streaming service lists a song under localized, translated or
transliterated names, and lyrics sites can't find it under them. Identify the
song and give its title and main artist exactly as it was originally released,
in the original language and script, the way lyrics sites list it.

Title: $title
Artist: $artist
$albumLine$length$others
$searchLead Respond strictly in this format:

[TITLE]original title[/TITLE]
[ARTIST]original main artist[/ARTIST]

If you are not sure which song this is, write N/A in both tags.
        """.trimIndent()
    }

    /**
     * Builds the v2 Memories narration prompt: second person, past tense, grounded strictly in
     * local listening facts, followed by a single question from the last stated fact.
     */
    fun memoryNarration(
        languageName: String,
        facts: List<String>,
        alreadySaid: String?,
    ): String {
        val factLines = facts.joinToString("\n") { fact -> "- $fact" }
        val saidLine = alreadySaid?.takeIf(String::isNotBlank)?.let { said ->
            "\nThe title already on the page reads: \"$said\". Do not repeat any fact it states.\n"
        }.orEmpty()
        return """
You are Yoin, a music app. You write a few words at the top of a listener's
private diary page for one album, speaking to the listener directly.

Listening facts recorded in the app (the only things you may mention):
$factLines
$saidLine
Rules:
- Write in $languageName.
- NARRATION: one or two short sentences, second person, past tense, built only
  from the facts above. Pick the one or two facts that say most about how they
  listened; do not list them all.
- QUESTION: one short question that follows directly from the last fact you
  stated, so the listener wants to write their own words. It ends with "?" in
  English or "？" in Chinese.
- Never judge, praise or describe the music, the artist, the album or its
  sound. Never guess at feelings, moods or reasons.
- Never quote, paraphrase or allude to anything the listener wrote. You have
  not read it.
- Never name the mechanism: no words such as "memory", "memories",
  "remember", "记忆", "回忆".
- Keep track names, months and relative dates as given.
- No quotation marks around your text, no emoji, no hashtags, no line breaks.

The voice, from other albums (never reuse their facts):
[NARRATION]37 plays since March, the last one two days ago.[/NARRATION]
[QUESTION]You gave it a 9.5. What earned it?[/QUESTION]
[NARRATION]你跨了三个季节回来听，最高分是《Undertow》的 9.0。[/NARRATION]
[QUESTION]那整张专辑呢？[/QUESTION]

Output exactly this and nothing else:
[NARRATION]...[/NARRATION]
[QUESTION]...[/QUESTION]
        """.trimIndent()
    }
}
