package com.gpo.yoin.data.inbox.image

import com.gpo.yoin.shared.inbox.image.OcrLine
import com.gpo.yoin.shared.inbox.image.OcrMerge
import com.gpo.yoin.shared.inbox.image.OcrText
import org.junit.Assert.assertEquals
import org.junit.Test

/** The Chinese, Japanese and Korean readings of one picture, made one (YOI-97). */
class OcrMergeTest {

    @Test
    fun should_keepKanaReading_when_bothModelsReadTheSameLine() {
        val zh = listOf(OcrLine("米津玄師的《さよ一なら》", 40, 100, 900, 140))
        val ja = listOf(OcrLine("米津玄師的《さよーなら》", 42, 101, 898, 141))
        val merged = OcrMerge.merge(zh, ja)
        // Both have kana: the Chinese model's (it reads 的 and Chinese better)...
        assertEquals(listOf("米津玄師的《さよ一なら》"), merged.map { it.text })
        // ...but one that lost its kana loses to the Japanese reading.
        val lost = OcrMerge.merge(listOf(OcrLine("夜仁駆什為", 40, 100, 400, 140)), listOf(OcrLine("夜に駆ける", 40, 100, 400, 140)))
        assertEquals(listOf("夜に駆ける"), lost.map { it.text })
    }

    @Test
    fun should_keepHangulReading_when_onlyTheKoreanModelReadItAsHangul() {
        // Neither the Chinese nor the Japanese model writes Hangul: they make shapes of it.
        val zh = listOf(OcrLine("Bl2iP 卫OFO|", 40, 100, 600, 160, confidence = 0.4f), OcrLine("ILLIT", 40, 180, 300, 210))
        val ja = listOf(OcrLine("ビレオン コヤンイ", 40, 100, 600, 160, confidence = 0.35f))
        val ko = listOf(
            OcrLine("빌려온 고양이", 40, 100, 600, 160, confidence = 0.9f),
            OcrLine("ILLIT", 40, 180, 300, 210),
            OcrLine("아일릿", 320, 180, 450, 210, confidence = 0.95f),
        )
        assertEquals(listOf("빌려온 고양이", "ILLIT", "아일릿"), OcrMerge.merge(zh, emptyList(), ko).map { it.text })
        // The Japanese model's kana for it wins over the Chinese reading, and loses to the surer Korean one.
        assertEquals(listOf("빌려온 고양이", "ILLIT", "아일릿"), OcrMerge.merge(zh, ja, ko).map { it.text })
    }

    @Test
    fun should_keepKanaReading_when_theKoreanModelIsLessSure() {
        val ja = listOf(OcrLine("夜に駆ける", 40, 100, 600, 160, confidence = 0.9f))
        val ko = listOf(OcrLine("야니가케루", 40, 100, 600, 160, confidence = 0.5f))
        assertEquals(listOf("夜に駆ける"), OcrMerge.merge(emptyList(), ja, ko).map { it.text })
    }

    @Test
    fun should_keepChineseReading_when_theKoreanModelMisreadsItLessSurely() {
        val zh = listOf(OcrLine("冬天循环的歌", 40, 100, 600, 160, confidence = 0.92f))
        val ko = listOf(OcrLine("동천순환", 40, 100, 600, 160, confidence = 0.3f))
        assertEquals(listOf("冬天循环的歌"), OcrMerge.merge(zh, emptyList(), ko).map { it.text })
    }

    @Test
    fun should_neverLetHangulReplaceALineTheOthersReadAsChinese_evenWhenAsSure() {
        // ML Kit's confidences tie (or are missing): the Korean model's Hangul for Han is made up ("1커 - 몸☆1").
        val zh = listOf(OcrLine("在晴天 - 周杰伦", 40, 100, 600, 160), OcrLine("夜曲黄昏 -周杰伦", 40, 200, 600, 260))
        val ja = listOf(OcrLine("在晴天 - 周杰伦", 40, 100, 600, 160), OcrLine("夜曲黄昏 -周杰伦", 40, 200, 600, 260))
        val ko = listOf(OcrLine("1커 - 몸☆1", 40, 100, 600, 160), OcrLine("야곡황혼 주걸륜", 40, 200, 600, 260))
        assertEquals(listOf("在晴天 - 周杰伦", "夜曲黄昏 -周杰伦"), OcrMerge.merge(zh, ja, ko).map { it.text })
        // Even surer: both other recognizers read the line in their own script.
        val surer = ko.map { it.copy(confidence = 1f) }
        val unsure = zh.map { it.copy(confidence = 0.5f) }
        assertEquals(listOf("在晴天 - 周杰伦", "夜曲黄昏 -周杰伦"), OcrMerge.merge(unsure, unsure, surer).map { it.text })
        // Only the Chinese model there: the same.
        assertEquals(listOf("在晴天 - 周杰伦", "夜曲黄昏 -周杰伦"), OcrMerge.merge(zh, emptyList(), ko).map { it.text })
    }

    @Test
    fun should_keepTheOtherReading_when_theKoreanOneIsHangulGluedToDigitsOrSymbols() {
        val zh = listOf(OcrLine("Bl2iP 卫OFO|", 40, 100, 600, 160, confidence = 0.4f))
        val ko = listOf(OcrLine("1커 몸☆1", 40, 100, 600, 160, confidence = 0.9f))
        assertEquals(listOf("Bl2iP 卫OFO|"), OcrMerge.merge(zh, emptyList(), ko).map { it.text })
    }

    @Test
    fun should_needTheKoreanModelSurer_overALineWithHan_andAsSure_overLatinShapes() {
        val han = listOf(OcrLine("Bl2iP 卫OFO|", 40, 100, 600, 160, confidence = 0.6f))
        val latin = listOf(OcrLine("Bl2iP OFO|", 40, 100, 600, 160, confidence = 0.6f))
        val ko = listOf(OcrLine("빌려온 고양이", 40, 100, 600, 160, confidence = 0.6f))
        assertEquals(listOf("Bl2iP 卫OFO|"), OcrMerge.merge(han, emptyList(), ko).map { it.text })
        assertEquals(listOf("빌려온 고양이"), OcrMerge.merge(latin, emptyList(), ko).map { it.text })
    }

    @Test
    fun should_tellLinesMostlyHanOrKana() {
        assertEquals(true, OcrMerge.mostlyHanOrKana("在晴天 - 周杰伦"))
        assertEquals(true, OcrMerge.mostlyHanOrKana("花火とカセット－米津玄師"))
        assertEquals(false, OcrMerge.mostlyHanOrKana("Bl2iP 卫OFO|"))
        assertEquals(false, OcrMerge.mostlyHanOrKana("빌려온 고양이"))
        assertEquals(false, OcrMerge.mostlyHanOrKana("123 - !"))
    }

    @Test
    fun should_keepLinesOnlyOneModelSaw_when_merging() {
        val zh = listOf(OcrLine("微博正文", 300, 40, 600, 80))
        val ja = listOf(OcrLine("いいね", 40, 900, 200, 940))
        assertEquals(listOf("微博正文", "いいね"), OcrMerge.merge(zh, ja).map { it.text })
    }

    @Test
    fun should_readTopToBottomThenLeftToRight_when_linesShareARow() {
        val lines = listOf(
            OcrLine("赞 2.1万", 700, 500, 900, 540),
            OcrLine("转发 128", 40, 502, 240, 538),
            OcrLine("标题", 40, 100, 300, 160),
        )
        assertEquals(listOf("标题", "转发 128", "赞 2.1万"), OcrMerge.readingOrder(lines).map { it.text })
    }

    @Test
    fun should_roundTrip_when_linesStoredAsJson() {
        val lines = listOf(OcrLine("夜に駆ける", 1, 2, 3, 4))
        assertEquals(lines, OcrText.decode(OcrText.encode(lines)))
        assertEquals(emptyList<OcrLine>(), OcrText.decode("not json"))
    }
}
