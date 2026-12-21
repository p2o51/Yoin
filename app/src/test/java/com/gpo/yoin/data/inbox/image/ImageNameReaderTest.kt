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

        override suspend fun names(text: String): NamesAnswer {
            calls++
            asked = text
            return answer()?.let(NamesAnswer::Named) ?: NamesAnswer.None
        }
    }

    /** The names now (no wait for Yoin to be on screen expected). */
    private suspend fun ImageNameReader.readNow(text: OcrText): ImageNameReader.Read = read(text)!!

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
        assertEquals(listOf("アイドル", "糸", "First Love", "踊り子", "満ちてゆく", "カタオモイ"), names.map { it.title })
        assertNull("\"null\" is no artist", names[1].artist)
    }

    @Test
    fun should_keepAWholePlaylist_upToTwelve_when_tidying() {
        val names = (1..15).map { AiSongName("Song $it", "Artist $it", null) }
        assertEquals(names.take(12), SongNamePrompt.tidy(names))
        assertTrue(SongNamePrompt.systemInstruction().contains("at most 12"))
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
        ImageNameReader(device = { nano }, cloud = { null }).readNow(playlist)
        assertEquals("東京 | 3:52\n米津玄師\n\n晴天 | 4:29\n周杰伦", nano.asked)
    }

    // ---- Who is asked ----

    @Test
    fun should_askTheDeviceModelFirst_when_thisDeviceHasIt() = runTest {
        val nano = FakeModel { listOf(AiSongName("さよーならまたいつか！", "米津玄師", null)) }
        val cloud = FakeModel { error("the cloud must not be asked") }
        val read = ImageNameReader(device = { nano }, cloud = { cloud }).readNow(weibo)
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
        val nano = FakeModel { listOf(AiSongName("晚风吹过的耳机", "YOASOBI", "THE BOOK 3")) }
        val read = ImageNameReader(device = { nano }, cloud = { null }).readNow(weibo)
        assertEquals(NamesBy.Device, read.by)
        assertEquals(listOf("晚风吹过的耳机"), read.candidates.map { it.title })
        assertEquals("THE BOOK 3", read.candidates.first().album)
    }

    @Test
    fun should_findNoNames_when_theModelSaysThereAreNone() = runTest {
        val nano = FakeModel { emptyList() }
        val read = ImageNameReader(device = { nano }, cloud = { null }).readNow(weibo)
        assertEquals(NamesBy.Device, read.by)
        assertEquals(emptyList<String>(), read.candidates.map { it.title })

        val cloud = FakeModel { emptyList() }
        val byCloud = ImageNameReader(device = { null }, cloud = { cloud }).readNow(weibo)
        assertEquals(NamesBy.Cloud, byCloud.by)
        assertTrue(byCloud.candidates.isEmpty())
    }

    @Test
    fun should_keepTheTextOnTheDevice_when_theDeviceModelFails() = runTest {
        val nano = FakeModel { null }
        val cloud = FakeModel { listOf(AiSongName("x", null, null)) }
        val read = ImageNameReader(device = { nano }, cloud = { cloud }).readNow(weibo)
        assertEquals(NamesBy.Rules, read.by)
        assertEquals(0, cloud.calls)
        assertTrue(read.candidates.any { it.title == "さよーならまたいつか！" && it.rule == CandidateRule.Possessive })
    }

    @Test
    fun should_askTheCloudService_when_thereIsNoDeviceModel() = runTest {
        val cloud = FakeModel { listOf(AiSongName("さよーならまたいつか！", "米津玄師", null)) }
        val read = ImageNameReader(device = { null }, cloud = { cloud }).readNow(weibo)
        assertEquals(NamesBy.Cloud, read.by)
        assertEquals(1, cloud.calls)
    }

    @Test
    fun should_useTheRules_when_noModelIsThere() = runTest {
        val read = ImageNameReader(device = { null }, cloud = { null }).readNow(weibo)
        assertEquals(NamesBy.Rules, read.by)
        assertEquals("さよーならまたいつか！" to "米津玄師", read.candidates.first().let { it.title to it.artist })
    }

    @Test
    fun should_fallBackToTheRules_when_aModelTakesTooLongOrThrows() = runTest {
        val slow = FakeModel { awaitCancellation() }
        val late = ImageNameReader(device = { slow }, cloud = { null }, deviceTimeoutMs = 1_000).readNow(weibo)
        assertEquals(NamesBy.Rules, late.by)
        assertFalse(late.candidates.isEmpty())

        val broken = CloudSongNameModel { error("HTTP 500") }
        val failed = ImageNameReader(device = { null }, cloud = { broken }).readNow(weibo)
        assertEquals(NamesBy.Rules, failed.by)

        val noDevice = ImageNameReader(device = { error("no AICore") }, cloud = { null }).readNow(weibo)
        assertEquals(NamesBy.Rules, noDevice.by)
    }

    @Test
    fun should_askNoModel_when_nothingWasRead() = runTest {
        val nano = FakeModel { emptyList() }
        val read = ImageNameReader(device = { nano }, cloud = { null }).readNow(OcrText(emptyList()))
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
        assertEquals(NamesAnswer.Named(listOf(AiSongName("밤편지", "아이유", null))), cloud.names("출근길에 아이유의 ‘밤편지’"))
        assertTrue(sent!!.contains("출근길에 아이유의 ‘밤편지’"))
        assertTrue("the text only, asked for JSON", sent!!.contains("JSON"))
    }

    // ---- Gemini Nano ----

    private class FakeNano(
        private val typed: NanoTypedAnswer<SongNamesSchema>,
        private val plain: NanoAnswer = NanoAnswer.Failed(null),
    ) : LyricHighlightModel {
        var plainCalls = 0
        var typedCalls = 0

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
        ): NanoTypedAnswer<T> {
            typedCalls++
            return typed as NanoTypedAnswer<T>
        }
    }

    @Test
    fun should_readStructuredOutput_when_nanoHasIt() = runTest {
        val nano = FakeNano(NanoTypedAnswer.Value(SongNamesSchema(listOf(SongNameSchema("First Love", "宇多田ヒカル", "")))))
        assertEquals(NamesAnswer.Named(listOf(AiSongName("First Love", "宇多田ヒカル", null))), NanoSongNameModel(nano).names("…"))
        assertEquals(0, nano.plainCalls)
    }

    @Test
    fun should_readPlainText_when_nanoHasNoStructuredOutput() = runTest {
        val nano = FakeNano(NanoTypedAnswer.Unsupported, NanoAnswer.Text("{\"songs\":[{\"title\":\"踊り子\",\"artist\":\"Vaundy\"}]}"))
        assertEquals(NamesAnswer.Named(listOf(AiSongName("踊り子", "Vaundy", null))), NanoSongNameModel(nano).names("…"))
        assertEquals(1, nano.plainCalls)
    }

    @Test
    fun should_giveNoAnswer_when_nanoStaysBusyOrRefuses() = runTest {
        val busy = FakeNano(NanoTypedAnswer.Busy)
        assertEquals(NamesAnswer.None, NanoSongNameModel(busy).names("…"))
        assertEquals("asked again while busy", NanoSongNameModel.BUSY_TRIES, busy.typedCalls)
        assertEquals(NamesAnswer.None, NanoSongNameModel(FakeNano(NanoTypedAnswer.Unsupported, NanoAnswer.QuotaExhausted)).names("…"))
    }

    // ---- Gemini Nano while Yoin is off screen (the Fold: pictures read in the background got the rules) ----

    @Test
    fun should_answerLater_when_yoinIsOffScreen() = runTest {
        val nano = FakeNano(NanoTypedAnswer.Value(SongNamesSchema(listOf(SongNameSchema("First Love", "宇多田ヒカル", "")))))
        assertEquals(NamesAnswer.Later, NanoSongNameModel(nano, onScreen = { false }).names("…"))
        assertEquals("AICore isn't asked from the background", 0, nano.typedCalls)
        // AICore turning the app away (it went to the background mid-question) is the same.
        assertEquals(NamesAnswer.Later, NanoSongNameModel(FakeNano(NanoTypedAnswer.NotForeground)).names("…"))
        assertEquals(NamesAnswer.Later, NanoSongNameModel(FakeNano(NanoTypedAnswer.Unsupported, NanoAnswer.NotForeground)).names("…"))
    }

    @Test
    fun should_waitForNano_notTheRulesOrTheCloud_when_yoinIsOffScreen() = runTest {
        var onScreen = false
        val nano = NanoSongNameModel(
            FakeNano(NanoTypedAnswer.Value(SongNamesSchema(listOf(SongNameSchema("さよーならまたいつか！", "米津玄師", ""))))),
            onScreen = { onScreen },
        )
        val cloud = FakeModel { error("the cloud must not be asked") }
        val reader = ImageNameReader(device = { nano }, cloud = { cloud })
        assertNull("left for Nano, not read by the rules", reader.read(weibo))
        assertEquals(0, cloud.calls)

        onScreen = true
        val read = reader.readNow(weibo)
        assertEquals(NamesBy.Device, read.by)
        assertEquals(listOf("さよーならまたいつか！"), read.candidates.map { it.title })
    }

    @Test
    fun should_useTheRules_when_nanoIsNotOnThisDevice_evenOffScreen() = runTest {
        // Not supported or not downloaded: the device model is null, and the rules read the picture at once.
        val read = ImageNameReader(device = { null }, cloud = { null }).readNow(weibo)
        assertEquals(NamesBy.Rules, read.by)
        assertTrue(read.candidates.isNotEmpty())
    }

    // ---- Names made up (the Fold: "EEG3I") ----

    @Test
    fun should_dropATitleTheTextDoesNotHave_andKeepOnesNearlyThere() = runTest {
        val nano = FakeModel {
            listOf(
                AiSongName("EEG3I", "Elena", null),
                AiSongName("さよーならまたいつか!", "米津玄師", null),
                AiSongName("さよならまたいつか", "米津玄師", null),
            )
        }
        val read = ImageNameReader(device = { nano }, cloud = { null }).readNow(weibo)
        assertEquals(NamesBy.Device, read.by)
        assertEquals(listOf("さよーならまたいつか!", "さよならまたいつか"), read.candidates.map { it.title })
    }

    @Test
    fun should_tellATitleWrittenInTheText_fromOneThatIsNot() {
        val text = "Night Ferry - Kiri Ono\n周杰伦《晴天》\nJAY-Z\nラーメン"
        assertTrue(SongNamePrompt.writtenIn(text, "night ferry"))
        assertTrue(SongNamePrompt.writtenIn(text, "晴天"))
        assertTrue(SongNamePrompt.writtenIn(text, "Jay Z"))
        assertTrue("one letter misread", SongNamePrompt.writtenIn(text, "Night Ferrv"))
        assertFalse(SongNamePrompt.writtenIn(text, "EEG3I"))
        assertFalse(SongNamePrompt.writtenIn(text, "雨"))
        assertFalse(SongNamePrompt.writtenIn(text, "Lemon"))
    }

    // ---- The Pixel 11 Pro retest (2026-12-21), picture 08: "Recently played" ----

    private fun line(text: String, x: Int, y: Int, size: Int) = OcrLine(text, x, y, x + text.length * size * 3 / 4, y + size)

    private val recent = OcrText(
        listOf(line("最近播放", 60, 160, 60)) +
            listOf("Intro" to "洛天依", "Tides" to "Tuno", "假面的告白" to "伊能静", "Hello" to "Adele").flatMapIndexed { i, (title, artist) ->
                listOf(line(title, 240, 338 + i * 220, 52), line(artist, 240, 408 + i * 220, 38))
            } +
            line("乐正续 · 便糖少女303 · 周杰伦 都在你的推荐里", 60, 1240, 36),
    )

    @Test
    fun should_putBackTheIntroRow_andDoubtTheFooter_when_nanoNamesThePicture() = runTest {
        val nano = FakeModel {
            listOf(
                AiSongName("Tides", "Tuno", null),
                AiSongName("假面的告白", "伊能静", null),
                AiSongName("Hello", "Adele", null),
                AiSongName("乐正续·便糖少女303", "周杰伦", null),
            )
        }
        val read = ImageNameReader(device = { nano }, cloud = { null }).readNow(recent)
        assertEquals(listOf("Intro", "Tides", "假面的告白", "Hello", "乐正续·便糖少女303"), read.candidates.map { it.title })
        assertEquals(listOf(false, false, false, false, true), read.candidates.map { it.doubtful })
        // Kept with the picture as it was read, so a look-up tried again still doubts it.
        assertEquals(read.candidates, ImageName.decode(ImageName.encode(read.candidates)))
    }
}
