package com.gpo.yoin.desktop.pages

import com.gpo.yoin.desktop.data.InboxEntries
import com.gpo.yoin.desktop.data.InboxEntryRecord
import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.data.LibraryItem
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.shared.release.ReleaseKindFilter
import com.gpo.yoin.shared.release.ReleaseType
import com.gpo.yoin.shared.release.YoinReleaseMarks
import java.text.Collator
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Mac 0.8 WP17: Library's sort options and orders (Android `librarySortOptions` / `LibrarySorter`), the release kinds and
 * Explicit as read from each service, the artist page's kind filter, and the Inbox's add / dedupe / roll-off / Undo rules
 * (Android `InboxRepository`).
 */
class LibraryExtrasTest {
    private val en = Collator.getInstance(Locale.ENGLISH)

    private fun album(id: String, title: String, artist: String? = null, added: String? = null, artistId: String? = null, type: String? = null, songs: Int? = null, source: DesktopSource = DesktopSource.SUBSONIC) =
        LibraryItem(id, ItemKind.ALBUM, source, title, artist, addedAt = added, artistId = artistId, releaseType = type, songCount = songs)

    @Test
    fun should_offerAndroidsSorts_perViewAndService() {
        val (subAlbums, subPlaylists) = LibrarySorting.dated(DesktopSource.SUBSONIC)
        assertEquals(
            listOf(LibrarySort.Recents, LibrarySort.RecentlyAdded, LibrarySort.Alphabetical, LibrarySort.Creator),
            LibrarySorting.options(LibraryFilter.ALL, subAlbums, subPlaylists),
        )
        val (spAlbums, spPlaylists) = LibrarySorting.dated(DesktopSource.SPOTIFY_CONNECT)
        assertEquals(listOf(LibrarySort.Recents, LibrarySort.Alphabetical, LibrarySort.Creator), LibrarySorting.options(LibraryFilter.PLAYLISTS, spAlbums, spPlaylists), "Spotify playlists carry no library date")
        assertEquals(listOf(LibrarySort.Recents, LibrarySort.Alphabetical), LibrarySorting.options(LibraryFilter.ARTISTS, true, true))
        assertTrue(LibrarySorting.options(LibraryFilter.SONGS, true, true).isEmpty())
        assertTrue(LibrarySorting.options(LibraryFilter.INBOX, true, true).isEmpty())
        val playlists = LibrarySorting.options(LibraryFilter.PLAYLISTS, spAlbums, spPlaylists)
        assertEquals(LibrarySort.Recents, LibrarySorting.resolve("RecentlyAdded", playlists), "a choice no longer offered falls back to the first")
        assertEquals(LibrarySort.Creator, LibrarySorting.resolve("Creator", playlists))
    }

    @Test
    fun should_sortAsAndroid() {
        val items = listOf(
            album("1", "The Wall", "Pink Floyd", "2024-01-02T00:00:00Z", "a-pf"),
            album("2", "Abbey Road", "The Beatles", "2025-06-01"),
            album("3", "Blue", null, null),
            LibraryItem("a-pf", ItemKind.ARTIST, DesktopSource.SUBSONIC, "Pink Floyd"),
        )
        // Alphabetical: "The" skipped on Subsonic (Android's ignored articles), kept elsewhere.
        assertEquals(listOf("2", "3", "a-pf", "1"), LibrarySorting.sorted(items, LibrarySort.Alphabetical, emptyMap(), ignoreArticles = false, en).map { it.id })
        val beatles = items + LibraryItem("a-b", ItemKind.ARTIST, DesktopSource.SUBSONIC, "The Beatles")
        assertEquals("a-b", LibrarySorting.sorted(beatles, LibrarySort.Alphabetical, emptyMap(), ignoreArticles = true, en).map { it.id }[1], "Beatles after Abbey")
        assertEquals("a-b", LibrarySorting.sorted(beatles, LibrarySort.Alphabetical, emptyMap(), ignoreArticles = false, en).map { it.id }[3], "The Beatles among the T's")
        assertEquals("Wall", LibrarySorting.sortName("The Wall", ignoreArticles = true))
        // Recently added: newest first, an artist dated by its newest album, undated last.
        assertEquals(listOf("2", "a-pf", "1", "3"), LibrarySorting.sorted(items, LibrarySort.RecentlyAdded, emptyMap(), false, en).map { it.id })
        // Recents: last seen first, never-seen after (by Recently added).
        assertEquals(listOf("3", "1", "2", "a-pf"), LibrarySorting.sorted(items, LibrarySort.Recents, mapOf(items[2].key to 50L, items[0].key to 40L), false, en).map { it.id })
        // Creator: artist / owner / an artist's own name; none last.
        assertEquals(listOf("2", "a-pf", "1", "3"), LibrarySorting.sorted(items, LibrarySort.Creator, emptyMap(), true, en).map { it.id })
        val seen = LibrarySorting.lastSeen(mapOf("x" to 5L), mapOf("x" to 9L), listOf(items[1].copy(playedAt = "2026-01-01T00:00:00Z")))
        assertEquals(9L, seen["x"])
        assertTrue(seen.getValue(items[1].key) > 1_000_000L)
    }

    @Test
    fun should_readReleaseKindsAndFilterTheDiscography() {
        assertEquals(ReleaseType.EP, album("s", "Four", type = "single", songs = 4, source = DesktopSource.SPOTIFY_CONNECT).releaseKind, "a Spotify single of four songs is an EP")
        assertEquals(ReleaseType.Single, album("s", "One", type = "single", songs = 1, source = DesktopSource.SPOTIFY_CONNECT).releaseKind)
        assertEquals(ReleaseType.Compilation, album("c", "Best", type = "compilation").releaseKind)
        assertNull(album("u", "Unknown").releaseKind, "never guessed")
        val kinds = listOf(ReleaseType.Album, ReleaseType.EP, ReleaseType.Single)
        assertEquals(listOf(ReleaseKindFilter.All, ReleaseKindFilter.Albums, ReleaseKindFilter.SinglesAndEps), YoinReleaseMarks.offeredFilters(kinds))
        assertTrue(YoinReleaseMarks.offeredFilters(listOf(ReleaseType.Album)).isEmpty(), "one kind: no chips")
        assertTrue(YoinReleaseMarks.filterAccepts(ReleaseKindFilter.SinglesAndEps, ReleaseType.EP))
        assertTrue(!YoinReleaseMarks.filterAccepts(ReleaseKindFilter.Albums, null), "unknown kinds only in All")
        assertTrue(YoinReleaseMarks.filterAccepts(ReleaseKindFilter.All, null))
    }

    private fun entry(title: String, artist: String = "Kiri Ono", kind: String = InboxEntries.KIND_SONG) =
        InboxEntryRecord(kind = kind, title = title, artist = artist, addedAt = 0L)

    @Test
    fun should_keepTheInboxAsAndroid_dedupeRollOffAndUndo() {
        var list = emptyList<InboxEntryRecord>()
        (1..10).forEach { i -> list = InboxEntries.add(list, entry("Song $i"), now = i * 10L).first }
        assertEquals(10, list.size)
        // The same song again (case, accents and spaces folded): back to the top, nothing new.
        val (again, re) = InboxEntries.add(list, entry("  song 3 ", "Kiri  Ōno"), now = 200L)
        assertTrue(!re.created)
        assertEquals("Song 3", InboxEntries.listed(again).first().title)
        assertEquals(10, again.size)
        // An eleventh: the oldest leaves quietly; Undo brings it back and takes the new one out.
        val (full, add) = InboxEntries.add(again, entry("Night Ferry"), now = 300L)
        assertEquals(10, full.size)
        assertEquals(listOf("Song 1"), add.evicted.map { it.title })
        assertEquals("Night Ferry", InboxEntries.listed(full).first().title)
        val undone = InboxEntries.undo(full, add)
        assertTrue(undone.none { it.title == "Night Ferry" } && undone.any { it.title == "Song 1" })
        // An album and a song of one name are two entries.
        assertTrue(InboxEntries.dedupeKey(InboxEntries.KIND_ALBUM, "X", "Y") != InboxEntries.dedupeKey(InboxEntries.KIND_SONG, "X", "Y"))
    }
}
