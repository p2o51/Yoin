package com.gpo.yoin.shared.inbox.image

import kotlin.test.Test
import kotlin.test.assertEquals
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
    fun should_putTheModelsNamesFirst_then_fillWithTheRules() {
        val candidates = SongNamePrompt.candidates(weibo, listOf(AiSongName("アイドル", "YOASOBI", "THE BOOK 3")))
        assertEquals(listOf("アイドル", "さよーならまたいつか！"), candidates.map { it.title })
        assertEquals(CandidateRule.Model, candidates.first().rule)
        assertEquals("THE BOOK 3", candidates.first().album)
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
