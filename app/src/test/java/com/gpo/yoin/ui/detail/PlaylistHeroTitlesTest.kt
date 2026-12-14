package com.gpo.yoin.ui.detail

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaylistHeroTitlesTest {
    @Test
    fun `a long playlist lays out only the head of its titles`() {
        val songs = (1..755).toList()
        val shown = playlistHeroTitles(songs)
        assertEquals(PlaylistHeroTitleCap, shown.size)
        assertEquals(songs.take(PlaylistHeroTitleCap), shown)
    }

    @Test
    fun `a short playlist keeps every title`() {
        val songs = (1..12).toList()
        assertEquals(songs, playlistHeroTitles(songs))
    }
}
