package com.gpo.yoin.shared.inbox.image

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A model's names weighed against the picture's rows: the Pixel 11 Pro retest's pictures (2026-12-21), laid out as
 * the test images were drawn (build/nano-pixel/test-images/gen.py), with what Nano answered for them.
 */
class ModelRowsTest {

    /** A line [size] tall at [x], [y], about as wide as its characters. */
    private fun line(text: String, x: Int, y: Int, size: Int) = OcrLine(text, x, y, x + text.length * size * 3 / 4, y + size)

    private val statusBar = listOf(line("21:08", 60, 40, 40), line("5G 84%", 860, 40, 36))

    private fun songs(text: OcrText, vararg names: Pair<String, String?>) =
        SongNamePrompt.candidates(text, names.map { (title, artist) -> AiSongName(title, artist, null) })

    // Picture 08: "Recently played", four rows, and a footer naming artists (misread).
    private val recent = OcrText(
        statusBar + line("最近播放", 60, 160, 60) +
            listOf("Intro" to "洛天依", "Tides" to "Tuno", "假面的告白" to "伊能静", "Hello" to "Adele").flatMapIndexed { i, (title, artist) ->
                val y = 320 + i * 220
                listOf(line(title, 240, y + 18, 52), line(artist, 240, y + 88, 38))
            } +
            line("乐正续 · 便糖少女303 · 周杰伦 都在你的推荐里", 60, 1240, 36),
    )

    @Test
    fun should_putBackARowNanoSkipped_when_itsTitleIsAGenericWord() {
        val read = songs(recent, "Tides" to "Tuno", "假面的告白" to "伊能静", "Hello" to "Adele")
        assertEquals(listOf("Intro", "Tides", "假面的告白", "Hello"), read.map { it.title })
        assertEquals("洛天依", read.first().artist)
        assertFalse(read.first().weak, "a row like its neighbours is no guess")
        assertEquals(listOf(3, 4), read.first().lines, "the Intro line and the 洛天依 line")
    }

    @Test
    fun should_showTheFooterLine_onlyIfASearchFindsIt() {
        val read = songs(recent, "Tides" to "Tuno", "假面的告白" to "伊能静", "Hello" to "Adele", "乐正续·便糖少女303" to "周杰伦")
        val footer = read.single { it.title == "乐正续·便糖少女303" }
        assertTrue(footer.doubtful)
        assertFalse(ImageSongJudge().keeps(footer, ImageVerdict.NotFound))
        assertTrue(ImageSongJudge().keeps(footer, ImageVerdict.Review))
        // Hello by Adele is a row like the others: shown even when the library hasn't it.
        assertFalse(read.single { it.title == "Hello" }.weak)
    }

    // Picture 06: a post naming the song in brackets, under the poster's username.
    private val post = OcrText(
        statusBar + listOf(
            line("小鹿不吃香菜", 200, 185, 44),
            line("2小时前 · 上海", 200, 245, 32),
            line("下班路上随机到硬糖少女303的", 60, 360, 52),
            line("《了不起的女孩》", 60, 450, 52),
            line("前奏一响直接破防了，", 60, 540, 52),
            line("单曲循环了一整晚。", 60, 630, 52),
            line("赞 2.1万    评论 873    收藏", 60, 1520, 36),
        ),
    )

    @Test
    fun should_showTheUsername_onlyIfASearchFindsIt() {
        val read = songs(post, "了不起的女孩" to "硬糖少女303", "小鹿不吃香菜" to null)
        assertFalse(read.single { it.title == "了不起的女孩" }.doubtful)
        assertTrue(read.single { it.title == "小鹿不吃香菜" }.doubtful)
    }

    @Test
    fun should_showTheUsername_onlyIfASearchFindsIt_when_theModelGaveTheBracketedSongNoArtist() {
        // Nano may name 《了不起的女孩》 without its artist; then no name has one to weigh the username against.
        val read = songs(post, "了不起的女孩" to null, "小鹿不吃香菜" to null)
        assertFalse(read.single { it.title == "了不起的女孩" }.doubtful)
        assertTrue(read.single { it.title == "小鹿不吃香菜" }.doubtful)
    }

    // Picture 04: sixteen rows; the row-4 ⋮ glyph read as 凶; Nano named 凶 for row 4 and skipped INTRO.
    private val rows16 = listOf(
        "撞" to "火箭少女101", "关不住" to "伊能静", "Intro" to "乐正绫", "INTRO" to "阿良良木健, 洛天依",
        "Tides" to "Tuno", "晴天" to "周杰伦", "Light" to "火箭少女101", "Mamihlapinatapai" to "ILLIT",
        "潘多拉パンドーラー" to "JUSF周存", "别怕，未来会来" to "硬糖少女303", "三月雨" to "洛天依", "水时计" to "乐正绫",
        "Last Natsu" to "KAII, 洛天依", "地平线" to "Tuno桐音", "MAO!" to "洛天依, 神山羊", "Libra" to "JUSF周存",
    )
    private val playlist = OcrText(
        statusBar + line("我喜欢的音乐", 60, 160, 64) + line("16首 · 播放全部", 60, 260, 38) +
            rows16.flatMapIndexed { i, (title, artist) ->
                val y = 380 + i * 200
                listOfNotNull(
                    line("${i + 1}", 70, y + 50, 38),
                    line(title, 330, y + 18, 50),
                    line("凶", 980, y + 50, 46).takeIf { i == 3 },
                    line(artist, 330, y + 88, 36),
                )
            },
    )

    @Test
    fun should_dropAMisreadGlyph_forTheNextRow_inAPlaylist() {
        val named = rows16.take(3) + ("凶" to "阿良良木健,洛天依") + rows16.subList(4, 12)
        val read = songs(playlist, *named.toTypedArray())
        // INTRO shares its title with row 3's Intro (each title once), so the twelve are rows 1–3 and 5–13.
        assertEquals((rows16.take(3) + rows16.subList(4, 13)).map { it.first }, read.map { it.title })
        assertTrue(read.none { it.doubtful })
        // The one-character title in a row of its own stays: 撞 is a song.
        assertFalse(read.first().weak)
    }

    @Test
    fun should_putBackRowsNanoSkipped_inTheirPlace() {
        val named = rows16.take(5) + rows16.subList(6, 12)
        val read = songs(playlist, *named.toTypedArray())
        assertEquals(rows16.take(13).map { it.first }.filterNot { it == "INTRO" }, read.map { it.title })
        assertEquals("周杰伦", read.single { it.title == "晴天" }.artist)
    }

    @Test
    fun should_markOneCharacter_unlessItIsARowOrBracketed() {
        // Picture 01: a cover, 撞 large over 火箭少女101.
        val cover = OcrText(listOf(line("撞", 80, 820, 150), line("火箭少女101", 86, 1010, 64)))
        assertFalse(songs(cover, "撞" to "火箭少女101").single().doubtful)
        val bracketed = OcrText(listOf(line("今天单曲循环中島みゆき的《糸》", 40, 100, 40)))
        assertFalse(songs(bracketed, "糸" to "中島みゆき").single().doubtful)
        val glyph = OcrText(listOf(line("凶", 980, 100, 46), line("阿良良木健, 洛天依", 330, 140, 36)))
        assertTrue(songs(glyph, "凶" to "阿良良木健, 洛天依").single().doubtful)
    }

    @Test
    fun should_leaveRealSongsAlone_inTheOtherPictures() {
        // Picture 03: a lyric screen, centred; the lyric lines are never put back as rows.
        val lyric = OcrText(
            statusBar + listOf(
                line("正在播放", 460, 200, 40),
                line("关不住", 430, 330, 84),
                line("伊能静", 470, 450, 46),
                line("窗外的雨停了又落下", 300, 760, 48),
                line("我在旧书里找你的名字", 290, 900, 48),
            ),
        )
        assertEquals(listOf("关不住"), songs(lyric, "关不住" to "伊能静").map { it.title })
        assertFalse(songs(lyric, "关不住" to "伊能静").single().doubtful)

        // Picture 13: a post naming three songs in its sentences.
        val three = OcrText(
            statusBar + listOf(
                line("今晚的歌单分享", 60, 180, 52),
                line("今天在循环火箭少女101的《Light》", 60, 340, 48),
                line("还有 Tides - Tuno", 60, 460, 48),
                line("以及 三月雨 - 洛天依", 60, 580, 48),
                line("晚安～", 60, 700, 48),
            ),
        )
        val read = songs(three, "Light" to "火箭少女101", "Tides" to "Tuno", "三月雨" to "洛天依")
        assertEquals(listOf("Light", "Tides", "三月雨"), read.map { it.title })
        assertTrue(read.none { it.doubtful })

        // Picture 10: two rows, and a footer naming other artists: nothing put back, nothing marked.
        val trap = OcrText(
            statusBar + listOf(
                line("Light", 240, 338, 52), line("洛天依", 240, 408, 38),
                line("Tides", 240, 558, 52), line("言和", 240, 628, 38),
                line("火箭少女101 和 Tuno 也唱过", 60, 840, 36),
            ),
        )
        val rows = songs(trap, "Light" to "洛天依", "Tides" to "言和")
        assertEquals(listOf("Light", "Tides"), rows.map { it.title })
        assertTrue(rows.none { it.doubtful })
    }

    @Test
    fun should_takeAnArtistLineThatGoesOnToTheAlbum_asTheRowsArtist() {
        val list = OcrText(
            listOf("晴天" to "周杰伦 · 叶惠美", "Lemon" to "米津玄師 · STRAY SHEEP", "花火" to "宇多田ヒカル · 花火").flatMapIndexed { i, (t, a) ->
                listOf(line(t, 200, 300 + i * 200, 48), line(a, 200, 360 + i * 200, 34))
            } + line("小鹿不吃香菜", 60, 1000, 34),
        )
        val read = songs(list, "晴天" to "周杰伦", "Lemon" to "米津玄師", "花火" to "宇多田ヒカル", "小鹿不吃香菜" to "周杰伦")
        assertEquals(listOf(false, false, false, true), read.map { it.doubtful })
    }

    @Test
    fun should_tellTheModelAGenericTitleInARowIsASong() {
        assertTrue(SongNamePrompt.systemInstruction().contains("Intro, Outro or Interlude"))
    }
}
