package com.gpo.yoin.shared.inbox.image

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The model's question and the reading of its answer (YOI-97), as Android's ImageNameReaderTest checks them. */
class SongNamePromptTest {

    private val weibo = OcrText(
        listOf(
            OcrLine("晚风吹过的耳机", 40, 100, 600, 140),
            OcrLine("下班路上随机到米津玄師的《さよーならまたいつか！》，前奏一出来直接愣在地铁口。", 40, 160, 1000, 200),
            OcrLine("转发 128", 40, 600, 200, 640),
        ),
    )

    @Test
    fun should_readSongs_when_answerIsJsonFencedOrBare() {
        val fenced = "```json\n{\"songs\":[{\"title\":\"さよーならまたいつか！\",\"artist\":\"米津玄師\",\"album\":\"\"}]}\n```"
        assertEquals(listOf(AiSongName("さよーならまたいつか！", "米津玄師", null)), SongNamePrompt.parse(fenced))
        val bare = "Here: [{\"title\":\"밤편지\",\"artist\":\"아이유\",\"album\":\"Palette\"}]"
        assertEquals(listOf(AiSongName("밤편지", "아이유", "Palette")), SongNamePrompt.parse(bare))
        assertEquals(emptyList(), SongNamePrompt.parse("{\"songs\":[]}"))
    }

    @Test
    fun should_giveNoAnswer_when_answerIsNotTheShapeAsked() {
        assertNull(SongNamePrompt.parse("I couldn't find any songs."))
        assertNull(SongNamePrompt.parse("{\"tracks\":[{\"title\":\"x\"}]}"))
        assertNull(SongNamePrompt.parse("{\"songs\": [ {\"title\": "))
    }

    @Test
    fun should_dropNoiseBlanksAndRepeats_when_tidying() {
        val names = SongNamePrompt.parse(
            """{"songs":[
                {"title":"  ","artist":"A"},
                {"title":"转发 128","artist":null},
                {"title":"アイドル","artist":"YOASOBI"},
                {"title":"アイドル","artist":"yoasobi"},
                {"title":"糸","artist":"null"},
                {"title":"First Love","artist":"宇多田ヒカル"},
                {"title":"踊り子","artist":"Vaundy"},
                {"title":"満ちてゆく","artist":"藤井風"},
                {"title":"カタオモイ","artist":"Aimer"}
            ]}""",
        )!!
        assertEquals(listOf("アイドル", "糸", "First Love", "踊り子", "満ちてゆく", "カタオモイ"), names.map { it.title })
        assertNull(names[1].artist, "\"null\" is no artist")
    }

    @Test
    fun should_useOnlyTheModelsNames_when_theModelAnswered() {
        // The rules would add 《さよーならまたいつか！》: what the model says stands on its own (the Fold's wrong names).
        val candidates = SongNamePrompt.candidates(weibo, listOf(AiSongName("晚风吹过的耳机", "YOASOBI", "THE BOOK 3")))
        assertEquals(listOf("晚风吹过的耳机"), candidates.map { it.title })
        assertEquals(CandidateRule.Model, candidates.first().rule)
        assertEquals("THE BOOK 3", candidates.first().album)
        assertTrue(SongNamePrompt.candidates(weibo, emptyList()).isEmpty(), "no song named is no song, not the rules'")
    }

    @Test
    fun should_dropATitleTheTextDoesNotHave_andKeepOnesNearlyThere() {
        val names = listOf(
            AiSongName("EEG3I", "Elena", null),
            AiSongName("さよーならまたいつか!", "米津玄師", null),
            AiSongName("さよならまたいつか", "米津玄師", null),
        )
        assertEquals(
            listOf("さよーならまたいつか!", "さよならまたいつか"),
            SongNamePrompt.candidates(weibo, names).map { it.title },
        )
    }

    @Test
    fun should_tellATitleWrittenInTheText_fromOneThatIsNot() {
        val text = "Night Ferry - Kiri Ono\n周杰伦《晴天》\nJAY-Z\nラーメン"
        assertTrue(SongNamePrompt.writtenIn(text, "night ferry"))
        assertTrue(SongNamePrompt.writtenIn(text, "晴天"))
        assertTrue(SongNamePrompt.writtenIn(text, "Jay Z"))
        assertTrue(SongNamePrompt.writtenIn(text, "Night Ferrv"), "one letter misread")
        assertFalse(SongNamePrompt.writtenIn(text, "EEG3I"))
        assertFalse(SongNamePrompt.writtenIn(text, "雨"))
        assertFalse(SongNamePrompt.writtenIn(text, "Lemon"))
    }

    @Test
    fun should_keepAWholePlaylist_thoughAModelNamesTwelve() {
        val names = (1..15).map { AiSongName("Song $it", "Artist $it", null) }
        assertEquals(names.take(12), SongNamePrompt.tidy(names))
        assertTrue(SongNamePrompt.systemInstruction().contains("at most 12"))
        assertTrue(SongNamePrompt.systemInstruction().contains("in the order the text names them"))
        assertEquals(640, SongNamePrompt.MAX_OUTPUT_TOKENS)
        val text = OcrText(
            names.mapIndexed { i, n -> OcrLine("${n.title} - ${n.artist}", 40, 100 + i * 60, 600, 140 + i * 60) },
        )
        assertEquals(names.map { it.title }, SongNamePrompt.candidates(text, SongNamePrompt.tidy(names)).map { it.title })
    }

    // ---- The question ----

    /** A two-line playlist: each song's title over its artist, the rows a little apart (the Fold's 東京). */
    private val playlist = OcrText(
        listOf(
            OcrLine("東京", 160, 300, 400, 340),
            OcrLine("米津玄師", 160, 348, 420, 378),
            OcrLine("3:52", 900, 310, 980, 340),
            OcrLine("晴天", 160, 440, 400, 480),
            OcrLine("周杰伦", 160, 488, 420, 518),
            OcrLine("4:29", 900, 450, 980, 480),
        ).let(OcrMerge::readingOrder),
    )

    @Test
    fun should_keepTheRowsApart_when_layingOutAPlaylist() {
        val laid = SongNamePrompt.layout(playlist)
        assertEquals("東京 | 3:52\n米津玄師\n\n晴天 | 4:29\n周杰伦", laid)
        assertTrue(SongNamePrompt.userPrompt(laid).startsWith("Text:\n東京 | 3:52\n米津玄師\n\n晴天"))
        assertEquals("", SongNamePrompt.layout(OcrText(listOf(OcrLine("  ", 0, 0, 10, 10)))))
    }

    @Test
    fun should_tellTheModelATitleAndItsArtistShareARow() {
        val system = SongNamePrompt.systemInstruction()
        assertTrue(system.contains("artist on the line directly under it"))
        assertTrue(system.contains("same row or block"))
        assertTrue(system.contains("blank line"))
        assertTrue(SongNamePrompt.prompt(SongNamePrompt.layout(playlist)).endsWith("晴天 | 4:29\n周杰伦"))
    }

    @Test
    fun should_layOutTheText_andPutMisreadDashesRight_throughTheFacade() {
        val lines = playlist.lines.map { YoinInboxPictures.line(it.text, it.left, it.top, it.right, it.bottom, 1f) }
        assertEquals("東京 | 3:52\n米津玄師\n\n晴天 | 4:29\n周杰伦", YoinInboxPictures.modelText(lines))
        val dashed = listOf(YoinInboxPictures.line("海阔天空 一 Beyond", 40, 100, 600, 140, 1f))
        assertEquals("海阔天空 - Beyond", YoinInboxPictures.modelText(dashed))
        assertEquals(640, YoinInboxPictures.modelMaxOutputTokens)
        assertEquals(12, YoinInboxPictures.maxModelSongs)
    }

    @Test
    fun should_markTheLinesTheNameWasReadFrom() {
        val candidates = SongNamePrompt.candidates(weibo, listOf(AiSongName("さよーならまたいつか！", "米津玄師", null)))
        assertEquals(listOf(1), candidates.first().lines)
        assertEquals(1, candidates.count { it.title == "さよーならまたいつか！" }, "the rules' reading of the same title is dropped")
    }

    @Test
    fun should_sendTheTextOnly_and_askForJson() {
        val prompt = SongNamePrompt.prompt("출근길에 아이유의 ‘밤편지’")
        assertTrue(prompt.contains("출근길에 아이유의 ‘밤편지’"))
        assertTrue(prompt.contains("JSON"))
        assertTrue(SongNamePrompt.userPrompt("x".repeat(4_000)).length <= SongNamePrompt.MAX_TEXT_CHARS + 6)
    }

    @Test
    fun should_readTheSameThroughTheFacade() {
        val lines = weibo.lines.map { YoinInboxPictures.line(it.text, it.left, it.top, it.right, it.bottom, 1f) }
        assertEquals("さよーならまたいつか！", YoinInboxPictures.rules(lines).first().title)
        assertEquals("found", YoinInboxPictures.verdict("Lemon", "米津玄師", "Lemon 米津玄師", "Lemon", "米津玄師"))
        assertEquals("review", YoinInboxPictures.verdict("Lemon", null, "Lemon", "Lemon", "Someone Else"))
        assertEquals("not_found", YoinInboxPictures.verdict("Lemon", null, "Lemon", "Orange Days", "Someone"))
        assertEquals(listOf(2, 3, 4), YoinInboxPictures.range(4, 2))
    }
}
