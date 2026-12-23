package com.gpo.yoin.ui.home

import com.gpo.yoin.data.highlight.LyricHighlightSelector
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.shared.echoes.EchoPickKind
import com.gpo.yoin.testutil.testTrack
import com.gpo.yoin.ui.echoes.EchoCard
import com.gpo.yoin.ui.library.LibraryEntityMenuTarget
import com.gpo.yoin.ui.memories.MemoryEntityType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Which item each Home card's menu is about (YOI-163). */
class HomeCardMenuTargetsTest {

    private fun widget(target: HomeWidgetTarget, stableId: String = "grid", type: MemoryEntityType = MemoryEntityType.ALBUM) =
        HomeWidgetCard(
            stableId = stableId,
            entityType = type,
            title = "Blue Rev",
            subtitle = "Alvvays",
            coverArtUrl = "https://img.example/c.jpg",
            coverKey = "https://img.example/c.jpg",
            target = target,
        )

    @Test
    fun should_carryTheAlbumAsTheInboxNeedsIt_when_jumpBackInAlbum() {
        val card = widget(HomeWidgetTarget.AlbumDetail("spotify:g1"))
        val menu = card.cardMenu() as HomeCardMenu.Entity
        val album = (menu.target as LibraryEntityMenuTarget.AlbumTarget).album
        assertEquals(MediaId.spotify("g1"), album.id)
        assertEquals("Blue Rev", album.name)
        assertEquals("Alvvays", album.artist)
        assertEquals(CoverRef.Url("https://img.example/c.jpg"), album.coverArt)
        assertEquals(card, menu.hides)
        assertNull(menu.goToAlbum)
    }

    @Test
    fun should_goToTheMemorysAlbum_when_memoryCard() {
        val named = widget(HomeWidgetTarget.MemoryFocus(1L, MediaId.spotify("m1"))).cardMenu() as HomeCardMenu.Entity
        assertEquals(MediaId.spotify("m1"), named.goToAlbum)
        // A snapshot without the album id: its stable id still says which.
        val stored = widget(HomeWidgetTarget.MemoryFocus(1L), stableId = "${MEMORY_CARD_PREFIX}subsonic:m2").cardMenu() as HomeCardMenu.Entity
        assertEquals(MediaId.subsonic("m2"), stored.goToAlbum)
        // Neither: nothing to open a menu on.
        assertNull(widget(HomeWidgetTarget.MemoryFocus(1L)).cardMenu())
    }

    @Test
    fun should_giveTheSongsMenuWithTheHideRows_when_jumpBackInSong() {
        val song = testTrack(id = MediaId.spotify("t1"))
        val card = widget(HomeWidgetTarget.PlaySong(song), type = MemoryEntityType.SONG)
        assertEquals(HomeCardMenu.Song(song, hides = card), card.cardMenu())
    }

    @Test
    fun should_haveNoMenu_when_theEchoIsAnotherAccounts() {
        val album = echo(song = false)
        assertNull(album.cardMenu("other", null))
        val menu = album.cardMenu("p1", null) as HomeCardMenu.Entity
        assertEquals(MediaId.spotify("al1"), (menu.target as LibraryEntityMenuTarget.AlbumTarget).album.id)

        val song = echo(song = true).cardMenu("p1", null) as HomeCardMenu.Song
        assertEquals(MediaId.spotify("s1"), song.track.id)
        assertEquals(MediaId.spotify("al1"), song.track.albumId)
    }

    @Test
    fun should_shareTheCardsLines_firstOneTimed() {
        val card = HomeLyricHighlight(
            songId = MediaId.spotify("l1"),
            title = "Paper Lanterns",
            artist = "Mira Hale",
            album = "Tides",
            albumId = null,
            coverKey = null,
            durationMs = 200_000L,
            text = "Hold the night a little longer,\nthe morning can wait",
            startMs = 30_000L,
            kind = LyricHighlightSelector.Bucket.HEAVY,
        )
        val content = card.shareContent("https://img.example/c.jpg")
        assertEquals("Paper Lanterns", content.song.title)
        assertEquals("https://img.example/c.jpg", content.song.coverArtUrl)
        assertEquals(
            listOf(30_000L to "Hold the night a little longer,", null to "the morning can wait"),
            content.lyrics!!.lines.map { it.startMs to it.text },
        )
        assertEquals(card, (card.cardMenu() as HomeCardMenu.Song).lyric)
    }

    private fun echo(song: Boolean) = EchoCard(
        key = "w:1",
        kind = EchoPickKind.Writing,
        label = "",
        band = "",
        detail = "",
        words = null,
        title = if (song) "Pharmacist" else "Blue Rev",
        subtitle = "",
        eyebrow = "",
        byline = "",
        footer = "",
        score = null,
        song = song,
        songKey = "p1|spotify|s1".takeIf { song },
        albumKey = "p1|spotify|al1",
        coverKey = null,
        artist = "Alvvays",
        albumName = "Blue Rev",
    )
}
