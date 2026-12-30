package com.gpo.yoin.desktop.shell

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The ? sheet's filter: which shortcuts stay lit, and what is marked in them. */
class ShortcutFinderTest {

    private fun lit(filter: String, label: String) = ShortcutFinder(filter).marks(label).map(label::substring)

    @Test
    fun should_findAShortcut_whateverTheOrderAndWidthOfTheWordsTyped() {
        assertTrue(ShortcutFinder("track next").finds("Next track"))
        assertEquals(listOf("Next track"), lit("track next", "Next track"))
        assertEquals(listOf("Add", "playlist"), lit("playlist add", "Add to playlist"))
        assertTrue(ShortcutFinder("ｎｅｘｔ").finds("Next track"))
        assertEquals(listOf("Next"), lit("ｎｅｘｔ", "Next track"))
        assertTrue(ShortcutFinder("播放 暫停").finds("暂停或播放"))
        assertEquals(listOf("歌词"), lit("歌詞", "复制歌词"))
    }

    @Test
    fun should_leaveTheRestDim() {
        assertFalse(ShortcutFinder("next album").finds("Next track"))
        assertEquals(emptyList(), lit("next album", "Next track"))
        assertFalse(ShortcutFinder("搜索").finds("复制歌词"))
    }

    @Test
    fun should_lightEveryRowUnmarked_when_nothingIsTyped() {
        assertTrue(ShortcutFinder("  ").finds("Next track"))
        assertEquals(emptyList(), lit("  ", "Next track"))
    }
}
