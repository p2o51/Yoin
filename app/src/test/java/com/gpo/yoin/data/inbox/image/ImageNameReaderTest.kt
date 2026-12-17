package com.gpo.yoin.data.inbox.image

import com.gpo.yoin.data.highlight.LyricHighlightModel
import com.gpo.yoin.data.highlight.NanoAnswer
import com.gpo.yoin.data.highlight.NanoStatus
import com.gpo.yoin.data.highlight.NanoTypedAnswer
import com.gpo.yoin.shared.inbox.image.CandidateRule
import com.gpo.yoin.shared.inbox.image.OcrLine
import com.gpo.yoin.shared.inbox.image.OcrText
import kotlin.reflect.KClass
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Song names out of a picture's text by a model (Nano, else the AI service in Settings), else the rules (YOI-97). */
class ImageNameReaderTest {

    private val weibo = OcrText(
        listOf(
            OcrLine("晚风吹过的耳机", 40, 100, 600, 140),
            OcrLine("下班路上随机到米津玄師的《さよーならまたいつか！》，前奏一出来直接愣在地铁口。", 40, 160, 1000, 200),
            OcrLine("转发 128", 40, 600, 200, 640),
        ),
    )

    private class FakeModel(private val answer: suspend () -> List<AiSongName>?) : SongNameModel {
        var asked: String? = null
        var calls = 0

        override suspend fun names(text: String): List<AiSongName>? {
            calls++
            asked = text
            return answer()
        }
    }

    // ---- The answer's reading ----

    @Test
    fun should_readSongs_when_answerIsJsonFencedOrBare() {
        val fenced = "```json\n{\"songs\":[{\"title\":\"さよーならまたいつか！\",\"artist\":\"米津玄師\",\"album\":\"\"}]}\n```"
        assertEquals(listOf(AiSongName("さよーならまたいつか！", "米津玄師", null)), SongNamePrompt.parse(fenced))
        val bare = "Here: [{\"title\":\"밤편지\",\"artist\":\"아이유\",\"album\":\"Palette\"}]"
        assertEquals(listOf(AiSongName("밤편지", "아이유", "Palette")), SongNamePrompt.parse(bare))
        assertEquals(emptyList<AiSongName>(), SongNamePrompt.parse("{\"songs\":[]}"))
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
        assertEquals(listOf("アイドル", "糸", "First Love", "踊り子", "満ちてゆく"), names.map { it.title })
        assertNull("\"null\" is no artist", names[1].artist)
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
        ).let(com.gpo.yoin.shared.inbox.image.OcrMerge::readingOrder),
    )

    @Test
    fun should_keepTheRowsApart_when_layingOutAPlaylist() {
        val laid = SongNamePrompt.layout(playlist)
        assertEquals("東京 | 3:52\n米津玄師\n\n晴天 | 4:29\n周杰伦", laid)
        val user = SongNamePrompt.userPrompt(laid)
        assertTrue(user.startsWith("Text:\n東京 | 3:52\n米津玄師\n\n晴天"))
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
    fun should_askTheModelWithTheLaidOutText() = runTest {
        val nano = FakeModel { emptyList() }
        ImageNameReader(device = { nano }, cloud = { null }).read(playlist)
        assertEquals("東京 | 3:52\n米津玄師\n\n晴天 | 4:29\n周杰伦", nano.asked)
    }

    // ---- Who is asked ----

    @Test
    fun should_askTheDeviceModelFirst_when_thisDeviceHasIt() = runTest {
        val nano = FakeModel { listOf(AiSongName("さよーならまたいつか！", "米津玄師", null)) }
        val cloud = FakeModel { error("the cloud must not be asked") }
        val read = ImageNameReader(device = { nano }, cloud = { cloud }).read(weibo)
        assertEquals(NamesBy.Device, read.by)
        assertEquals(0, cloud.calls)
        assertEquals(SongNamePrompt.layout(weibo), nano.asked)
        val top = read.candidates.first()
        assertEquals("さよーならまたいつか！" to "米津玄師", top.title to top.artist)
        assertEquals(CandidateRule.Model, top.rule)
        assertEquals("the line it was read from, for the picture's marks", listOf(1), top.lines)
    }

    @Test
    fun should_useOnlyTheModelsAnswer_when_theModelAnswered() = runTest {
        // The rules would add 《さよーならまたいつか！》: what the model says stands on its own (the Fold's wrong names).
        val nano = FakeModel { listOf(AiSongName("アイドル", "YOASOBI", "THE BOOK 3")) }
        val read = ImageNameReader(device = { nano }, cloud = { null }).read(weibo)
        assertEquals(NamesBy.Device, read.by)
        assertEquals(listOf("アイドル"), read.candidates.map { it.title })
        assertEquals("THE BOOK 3", read.candidates.first().album)
    }

    @Test
    fun should_findNoNames_when_theModelSaysThereAreNone() = runTest {
        val nano = FakeModel { emptyList() }
        val read = ImageNameReader(device = { nano }, cloud = { null }).read(weibo)
        assertEquals(NamesBy.Device, read.by)
        assertEquals(emptyList<String>(), read.candidates.map { it.title })

        val cloud = FakeModel { emptyList() }
        val byCloud = ImageNameReader(device = { null }, cloud = { cloud }).read(weibo)
        assertEquals(NamesBy.Cloud, byCloud.by)
        assertTrue(byCloud.candidates.isEmpty())
    }

    @Test
    fun should_keepTheTextOnTheDevice_when_theDeviceModelFails() = runTest {
        val nano = FakeModel { null }
        val cloud = FakeModel { listOf(AiSongName("x", null, null)) }
        val read = ImageNameReader(device = { nano }, cloud = { cloud }).read(weibo)
        assertEquals(NamesBy.Rules, read.by)
        assertEquals(0, cloud.calls)
        assertTrue(read.candidates.any { it.title == "さよーならまたいつか！" && it.rule == CandidateRule.Possessive })
    }

    @Test
    fun should_askTheCloudService_when_thereIsNoDeviceModel() = runTest {
        val cloud = FakeModel { listOf(AiSongName("さよーならまたいつか！", "米津玄師", null)) }
        val read = ImageNameReader(device = { null }, cloud = { cloud }).read(weibo)
        assertEquals(NamesBy.Cloud, read.by)
        assertEquals(1, cloud.calls)
    }

    @Test
    fun should_useTheRules_when_noModelIsThere() = runTest {
        val read = ImageNameReader(device = { null }, cloud = { null }).read(weibo)
        assertEquals(NamesBy.Rules, read.by)
        assertEquals("さよーならまたいつか！" to "米津玄師", read.candidates.first().let { it.title to it.artist })
    }

    @Test
    fun should_fallBackToTheRules_when_aModelTakesTooLongOrThrows() = runTest {
        val slow = FakeModel { awaitCancellation() }
        val late = ImageNameReader(device = { slow }, cloud = { null }, deviceTimeoutMs = 1_000).read(weibo)
        assertEquals(NamesBy.Rules, late.by)
        assertFalse(late.candidates.isEmpty())

        val broken = CloudSongNameModel { error("HTTP 500") }
        val failed = ImageNameReader(device = { null }, cloud = { broken }).read(weibo)
        assertEquals(NamesBy.Rules, failed.by)

        val noDevice = ImageNameReader(device = { error("no AICore") }, cloud = { null }).read(weibo)
        assertEquals(NamesBy.Rules, noDevice.by)
    }

    @Test
    fun should_askNoModel_when_nothingWasRead() = runTest {
        val nano = FakeModel { emptyList() }
        val read = ImageNameReader(device = { nano }, cloud = { null }).read(OcrText(emptyList()))
        assertEquals(NamesBy.Rules, read.by)
        assertEquals(0, nano.calls)
    }

    @Test
    fun should_sendThePromptAndReadTheReply_when_askingTheCloudService() = runTest {
        var sent: String? = null
        val cloud = CloudSongNameModel { prompt ->
            sent = prompt
            "{\"songs\":[{\"title\":\"밤편지\",\"artist\":\"아이유\",\"album\":\"\"}]}"
        }
        assertEquals(listOf(AiSongName("밤편지", "아이유", null)), cloud.names("출근길에 아이유의 ‘밤편지’"))
        assertTrue(sent!!.contains("출근길에 아이유의 ‘밤편지’"))
        assertTrue("the text only, asked for JSON", sent!!.contains("JSON"))
    }

    // ---- Gemini Nano ----

    private class FakeNano(
        private val typed: NanoTypedAnswer<SongNamesSchema>,
        private val plain: NanoAnswer = NanoAnswer.Failed(null),
    ) : LyricHighlightModel {
        var plainCalls = 0

        override suspend fun status() = NanoStatus.AVAILABLE
        override suspend fun baseModelName() = "nano-v4"
        override suspend fun download() = true
        override suspend fun answer(prompt: String): NanoAnswer {
            plainCalls++
            return plain
        }

        @Suppress("UNCHECKED_CAST")
        override suspend fun <T : Any> answerTyped(
            schema: KClass<T>,
            userPrompt: String,
            systemInstruction: String?,
            maxOutputTokens: Int,
            temperature: Float,
            topK: Int,
        ): NanoTypedAnswer<T> = typed as NanoTypedAnswer<T>
    }

    @Test
    fun should_readStructuredOutput_when_nanoHasIt() = runTest {
        val nano = FakeNano(NanoTypedAnswer.Value(SongNamesSchema(listOf(SongNameSchema("First Love", "宇多田ヒカル", "")))))
        assertEquals(listOf(AiSongName("First Love", "宇多田ヒカル", null)), NanoSongNameModel(nano).names("…"))
        assertEquals(0, nano.plainCalls)
    }

    @Test
    fun should_readPlainText_when_nanoHasNoStructuredOutput() = runTest {
        val nano = FakeNano(NanoTypedAnswer.Unsupported, NanoAnswer.Text("{\"songs\":[{\"title\":\"踊り子\",\"artist\":\"Vaundy\"}]}"))
        assertEquals(listOf(AiSongName("踊り子", "Vaundy", null)), NanoSongNameModel(nano).names("…"))
        assertEquals(1, nano.plainCalls)
    }

    @Test
    fun should_giveNoAnswer_when_nanoIsBusyOrRefuses() = runTest {
        assertNull(NanoSongNameModel(FakeNano(NanoTypedAnswer.Busy)).names("…"))
        assertNull(NanoSongNameModel(FakeNano(NanoTypedAnswer.NotForeground)).names("…"))
        assertNull(NanoSongNameModel(FakeNano(NanoTypedAnswer.Unsupported, NanoAnswer.QuotaExhausted)).names("…"))
    }
}
