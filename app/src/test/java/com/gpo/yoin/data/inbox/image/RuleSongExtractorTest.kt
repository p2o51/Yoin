package com.gpo.yoin.data.inbox.image

import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.shared.inbox.image.CandidateRule
import com.gpo.yoin.shared.inbox.image.CombinedExtractor
import com.gpo.yoin.shared.inbox.image.ImageNoise
import com.gpo.yoin.shared.inbox.image.OcrLine
import com.gpo.yoin.shared.inbox.image.OcrText
import com.gpo.yoin.shared.inbox.image.RuleSongExtractor
import com.gpo.yoin.testutil.testTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The song names read out of a screenshot's text (YOI-97): Chinese, Japanese and Korean posts, players and share cards. */
class RuleSongExtractorTest {

    private fun lines(vararg text: String): OcrText =
        OcrText(text.mapIndexed { i, t -> OcrLine(t, left = 40, top = 100 + i * 60, right = 1000, bottom = 140 + i * 60) })

    private fun extract(text: OcrText) = RuleSongExtractor.extract(text).map { it.title to it.artist }

    @Test
    fun should_readArtistAndTitle_when_chinesePostNamesThemWithDe() {
        val found = extract(
            lines(
                "晚风吹过的耳机",
                "下班路上随机到米津玄師的《さよーならまたいつか！》，前奏一出来直接愣在地铁口。",
                "评论区说 YOASOBI 的《アイドル》也要补，今晚就循环这两首。",
                "转发 128",
                "赞 2.1万",
            ),
        )
        assertTrue(found.toString(), "さよーならまたいつか！" to "米津玄師" in found)
        assertTrue(found.toString(), "アイドル" to "YOASOBI" in found)
    }

    @Test
    fun should_readArtistAndTitle_when_japaneseUsesNoParticleOrKatakanaArtist() {
        val found = extract(
            lines(
                "YOASOBIの「夜に駆ける」を聴いてる",
                "今日はずっとヨルシカ「ただ君に晴れ」",
            ),
        )
        assertTrue(found.toString(), "夜に駆ける" to "YOASOBI" in found)
        assertTrue(found.toString(), "ただ君に晴れ" to "ヨルシカ" in found)
    }

    @Test
    fun should_readLabelledLines_when_songPageSaysTitleAndSinger() {
        val found = RuleSongExtractor.extract(lines("歌名：晴天", "歌手：周杰伦", "12:03"))
        assertEquals("晴天", found.first().title)
        assertEquals("周杰伦", found.first().artist)
        assertEquals(CandidateRule.Labeled, found.first().rule)
        assertEquals(listOf(0, 1), found.first().lines)
    }

    @Test
    fun should_readTitleOverArtist_when_playerShowsThemByLetterSize() {
        val text = OcrText(
            listOf(
                OcrLine("夜に駆ける", left = 80, top = 900, right = 600, bottom = 960),
                OcrLine("YOASOBI", left = 80, top = 975, right = 320, bottom = 1011),
                OcrLine("下一首", left = 80, top = 1200, right = 200, bottom = 1230),
                OcrLine("播放列表", left = 300, top = 1200, right = 480, bottom = 1230),
            ),
        )
        val found = RuleSongExtractor.extract(text)
        assertEquals("夜に駆ける" to "YOASOBI", found.first().title to found.first().artist)
        assertEquals(CandidateRule.Layout, found.first().rule)
    }

    @Test
    fun should_readHangulTitleOverArtist_when_aKoreanPlayerShowsThemByLetterSize() {
        // A Melon-style now-playing card: the Hangul title large, the group a little smaller below, then buttons.
        val text = OcrText(
            listOf(
                OcrLine("빌려온 고양이", left = 80, top = 900, right = 640, bottom = 960),
                OcrLine("ILLIT (아일릿)", left = 80, top = 975, right = 420, bottom = 1011),
                OcrLine("좋아요 1.2만", left = 80, top = 1200, right = 300, bottom = 1230),
                OcrLine("가사", left = 400, top = 1200, right = 470, bottom = 1230),
                OcrLine("다음 곡", left = 560, top = 1200, right = 680, bottom = 1230),
            ),
        )
        val found = RuleSongExtractor.extract(text)
        val top = found.first()
        assertEquals("빌려온 고양이", top.title)
        assertEquals("ILLIT (아일릿)", top.artist)
        assertEquals(CandidateRule.Layout, top.rule)
        assertTrue(found.toString(), found.none { it.title == "좋아요 1.2만" || it.title == "가사" || it.title == "다음 곡" })
    }

    @Test
    fun should_readArtistAndTitle_when_koreanPostUsesUiAndSingleQuotes() {
        val found = extract(
            lines(
                "출근길에 아이유의 ‘밤편지’ 듣는 중",
                "요즘 ILLIT ‘Magnetic’ 무한 반복",
                "곡명: 봄날",
                "가수: 방탄소년단",
                "댓글 128",
            ),
        )
        assertTrue(found.toString(), "밤편지" to "아이유" in found)
        assertTrue(found.toString(), "Magnetic" to "ILLIT" in found)
        assertTrue(found.toString(), "봄날" to "방탄소년단" in found)
        assertTrue(found.toString(), found.none { it.first == "댓글 128" })
        // One bracketed Hangul syllable is a whole title, as 《糸》 is.
        assertTrue(extract(lines("오늘의 노래 ‘봄’")).toString(), extract(lines("오늘의 노래 ‘봄’")).any { it.first == "봄" })
    }

    @Test
    fun should_tryBothWays_when_lineIsArtistDashTitle() {
        val found = RuleSongExtractor.extract(lines("晴天 - 周杰伦")).single()
        assertEquals("晴天", found.title)
        assertEquals("周杰伦", found.artist)
        assertTrue(found.swappable)
    }

    @Test
    fun should_keepSingleCharacterTitle_when_itIsInBrackets() {
        val found = extract(lines("中島みゆき的《糸》真的好听"))
        assertTrue(found.toString(), found.any { it.first == "糸" })
    }

    @Test
    fun should_skipPostLabels_when_bracketsHoldTags() {
        val found = extract(lines("【4K 现场】藤井風《死ぬのがいいわ》"))
        assertTrue(found.toString(), found.any { it.first == "死ぬのがいいわ" })
        assertFalse(found.toString(), found.any { it.first.contains("现场") })
    }

    @Test
    fun should_findNothing_when_textIsOnlyCountsTimesAndButtons() {
        assertTrue(extract(lines("21:06", "赞 2.1万", "转发 128", "评论", "いいね", "12-14")).isEmpty())
    }

    @Test
    fun should_readTitleAcrossLines_when_bracketBreaksOverTwo() {
        val found = extract(lines("米津玄師的《さよーならまた", "いつか！》，前奏一出来"))
        assertTrue(found.toString(), "さよーならまたいつか！" to "米津玄師" in found)
    }

    @Test
    fun should_sendEveryName_upToThirty_when_textNamesMany() {
        val nine = lines(*Array(9) { "《第${"一二三四五六七八九"[it]}首歌》" })
        assertEquals(9, RuleSongExtractor.extract(nine).size)
        val many = lines(*Array(35) { "《Song ${'A' + it % 26}${'A' + it / 26}》" })
        assertEquals(30, CombinedExtractor.MAX_CANDIDATES)
        assertEquals(CombinedExtractor.MAX_CANDIDATES, RuleSongExtractor.extract(many).size)
    }

    @Test
    fun should_tellNoiseFromNames_when_judgingWords() {
        listOf("赞 2.1万", "3.2w", "21:06", "评论", "1,024 likes", "https://t.cn/x", "转发").forEach {
            assertTrue(it, ImageNoise.isNoise(it))
        }
        listOf("夜に駆ける", "米津玄師", "Lemon", "晴天").forEach { assertFalse(it, ImageNoise.isNoise(it)) }
    }

    @Test
    fun should_judgeFoundReviewNotFound_when_titleAndArtistAgreeOrNot() {
        val lemon = testTrack(MediaId.subsonic("1"), title = "Lemon", artist = "米津玄師")
        // Title and the artist the text names: found.
        assertEquals(ImageSong.FOUND, ImageSongFinder.verdict("Lemon", "米津玄師", "", lemon))
        // The text gives no artist, but the picture names the singer elsewhere: found.
        assertEquals(ImageSong.FOUND, ImageSongFinder.verdict("Lemon", null, "米津玄師\n《Lemon》", lemon))
        // Same title, nothing says who: likely, to be checked (a same-title cover is common).
        assertEquals(ImageSong.REVIEW, ImageSongFinder.verdict("Lemon", null, "今天听了《Lemon》", lemon))
        // Another song: not found.
        assertEquals(ImageSong.NOT_FOUND, ImageSongFinder.verdict("晴天", "周杰伦", "", lemon))
    }
}
