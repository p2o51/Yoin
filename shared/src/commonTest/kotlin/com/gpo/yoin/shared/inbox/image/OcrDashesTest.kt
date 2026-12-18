package com.gpo.yoin.shared.inbox.image

import kotlin.test.Test
import kotlin.test.assertEquals

/** A dash the recognizer misread as 一, ー, －, — or – (YOI-97, the Fold) is a dash again; words stay whole. */
class OcrDashesTest {

    private fun dash(text: String) =
        RuleSongExtractor.extract(OcrText(listOf(OcrLine(text, 40, 100, 1000, 140))))
            .filter { it.rule == CandidateRule.Dash }
            .map { it.title to it.artist }

    @Test
    fun should_readASpacedMisreadDash_asADash() {
        assertEquals("海詞天空 - Beyond", OcrDashes.normalize("海詞天空 一 Beyond"))
        assertEquals("東京 - 米津玄師", OcrDashes.normalize("東京 ー 米津玄師"))
        assertEquals("晴天 - 周杰伦", OcrDashes.normalize("晴天 － 周杰伦"))
        assertEquals("Lemon - 米津玄師", OcrDashes.normalize("Lemon — 米津玄師"))
        assertEquals("Lemon - 米津玄師", OcrDashes.normalize("Lemon – 米津玄師"))
        assertEquals(listOf("海詞天空" to "Beyond"), dash("海詞天空 一 Beyond"))
        assertEquals(listOf("東京" to "米津玄師"), dash("東京 ー 米津玄師"))
    }

    @Test
    fun should_readAMisreadDash_betweenTwoScriptsOrOneSideSpaced() {
        assertEquals("Lemon - 米津玄師", OcrDashes.normalize("Lemonー米津玄師"))
        assertEquals("晴天 - 周杰伦", OcrDashes.normalize("晴天 ー周杰伦"))
        assertEquals("봄날 - BTS", OcrDashes.normalize("봄날ーBTS"))
        assertEquals(listOf("Lemon" to "米津玄師"), dash("Lemonー米津玄師"))
    }

    @Test
    fun should_keepJayZOneName() {
        assertEquals("Jay-Z", OcrDashes.normalize("JayーZ"))
        assertEquals("Jay-Z", OcrDashes.normalize("Jay－Z"))
        assertEquals(emptyList(), dash("JayーZ"))
        assertEquals(listOf("Empire State of Mind" to "Jay-Z"), dash("Empire State of Mind 一 JayーZ"))
    }

    @Test
    fun should_keepTheKatakanaLongMark_insideAWord() {
        listOf("ラーメン", "さよーならまたいつか！", "カーテンコール", "スーパーノヴァ", "ワールドイズマイン").forEach {
            assertEquals(it, OcrDashes.normalize(it))
        }
        assertEquals(emptyList(), dash("ラーメン"))
        // A long mark after Han is no long mark: a dash the rules split between Han.
        assertEquals(listOf("夜曲黄昏" to "周杰伦"), dash("夜曲黄昏ー周杰伦"))
    }

    @Test
    fun should_keepOne_insideChineseAndJapaneseWords() {
        listOf("一首歌", "第一次", "今天推荐一首歌", "推荐 一首歌", "统一された", "一つだけ", "Beyond一首歌", "唯一").forEach {
            assertEquals(it, OcrDashes.normalize(it), it)
        }
        assertEquals(emptyList(), dash("今天推荐一首歌"))
        assertEquals(emptyList(), dash("听了Beyond一首歌"))
    }

    @Test
    fun should_leaveADashAtEitherEnd() {
        assertEquals("ー東京", OcrDashes.normalize("ー東京"))
        assertEquals("東京 ー", OcrDashes.normalize("東京 ー"))
        assertEquals("一", OcrDashes.normalize("一"))
    }

    @Test
    fun should_keepEveryLineInItsPlace_when_normalizingTheText() {
        val text = OcrText(listOf(OcrLine("ラーメン", 0, 0, 10, 10), OcrLine("海詞天空 一 Beyond", 0, 20, 10, 30)))
        val fixed = text.dashesNormalized()
        assertEquals(listOf("ラーメン", "海詞天空 - Beyond"), fixed.lines.map { it.text })
        assertEquals(text.lines.map { it.top }, fixed.lines.map { it.top })
    }
}
