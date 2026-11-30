package com.gpo.yoin.shared.albumlink

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The Swift facade's own shapes (the rules behind it are pinned by album-link.json, replayed on iOS too). */
class YoinAlbumLinksTest {
    private val f = YoinAlbumLinks

    @Test
    fun should_returnNoEdge_when_anAlbumIsPairedWithItself() {
        assertNull(f.link("spotify", "a", "a", 1L))
        assertEquals(AlbumLinkEdge("spotify", "a", "b", AlbumLinkState.Dismissed, 2L), f.dismiss("spotify", "b", "a", 2L))
    }

    @Test
    fun should_keepTheFirstIndexOfEachGroup_when_distinct() {
        val edges = listOf(f.link("spotify", "a", "b", 1L)!!)
        val refs = listOf("b", "c", "a", "d").map { AlbumRef("spotify", it) }
        assertEquals(listOf(0, 1, 3), f.distinctIndices(refs, edges))
    }

    @Test
    fun should_roundTripThePayloadText() {
        val edge = AlbumLinkEdge("applemusic", "1abc", "9xyz", AlbumLinkState.Removed, 5L)
        val text = f.syncPayloadJson(edge)
        assertEquals("""{"albumIdA":"1abc","albumIdB":"9xyz","provider":"applemusic","state":"removed","updatedAt":5}""", text)
        assertEquals(edge, f.syncParse(text))
        assertNull(f.syncParse("not json"))
        assertEquals(listOf("applemusic", "1abc", "9xyz"), f.syncKeyParts(f.syncKey(edge)))
    }

    @Test
    fun should_readUnknownPlacesAsNull_when_makingATrack() {
        assertEquals(AlbumLinkTrack("t", "Song", null, null), f.track("t", "Song", 0, 0))
        assertEquals(AlbumLinkTrack("t", "Song", 3, 2), f.track("t", "Song", 3, 2))
    }
}
