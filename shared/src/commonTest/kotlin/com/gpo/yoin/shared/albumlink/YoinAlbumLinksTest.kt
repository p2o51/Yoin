package com.gpo.yoin.shared.albumlink

import com.gpo.yoin.shared.release.AlbumCopy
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
    fun should_findAnAlbumAsLibrarySearchDoes_when_thePickerIsSearched() {
        fun copy(name: String, artist: String?) = AlbumCopy(name, artist, null, null, null, null, null)
        fun album(id: String, name: String, artist: String) =
            AlbumLinkCandidate(AlbumRef("subsonic", id), copy(name, artist), records = 1)
        val albums = listOf(
            album("jay", "葉惠美", "周杰倫"),
            album("bjork", "Début", "Björk"),
            album("sgt", "Sgt. Pepper’s Lonely Hearts Club Band", "The Beatles"),
        )
        fun found(query: String) = f.pickerRows(
            AlbumRef("subsonic", "now"), copy("Other", null), emptyList(), albums, emptyList(), query,
        ).map { it.candidate.ref.albumId }.toSet()

        assertEquals(setOf("jay"), found("叶惠美 周杰伦"))
        assertEquals(setOf("jay"), found("周杰倫"))
        assertEquals(setOf("bjork"), found("bjork debut"))
        assertEquals(setOf("sgt"), found("beatles peppers"))
        assertEquals(setOf("sgt"), found("PEPPER'S"))
        // As before: a piece of a word, marks and all, and nothing typed.
        assertEquals(setOf("sgt"), found("sgt. pepp"))
        assertEquals(setOf("jay", "bjork", "sgt"), found(" "))
        assertEquals(emptySet(), found("叶惠美 bjork"))
        assertEquals(emptySet(), found("debt"))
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
