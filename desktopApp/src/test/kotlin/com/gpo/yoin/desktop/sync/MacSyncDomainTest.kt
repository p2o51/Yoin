package com.gpo.yoin.desktop.sync

import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.Note
import com.gpo.yoin.desktop.data.PlayRecord
import com.gpo.yoin.desktop.data.TrackSnapshot
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.shared.sync.adapters.AlbumNoteRow
import com.gpo.yoin.shared.sync.adapters.SongNoteRow
import com.gpo.yoin.shared.sync.adapters.TrackRatingRow
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Test

class MacSyncDomainTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined)

    @Test
    fun should_mapNoteKeysToAndroidIds_when_readingAndWriting() {
        assertEquals(NoteKeys.Ref("subsonic", "s-1"), NoteKeys.parseTrack("subsonic:s-1"))
        assertEquals(NoteKeys.Ref("applemusic", "1440857781"), NoteKeys.parseTrack("apple_music:1440857781"))
        assertEquals(NoteKeys.Ref("applemusic", "library:i.abc"), NoteKeys.parseTrack("apple_music:i.abc"))
        assertEquals(NoteKeys.Ref("spotify", "4uLU6hMCjMI75M1A2tKUQC"), NoteKeys.parseTrack("spotify_connect:spotify:track:4uLU6hMCjMI75M1A2tKUQC"))
        assertEquals("apple_music:i.abc", NoteKeys.track("applemusic", "library:i.abc"))
        assertEquals("spotify_connect:spotify:track:4uLU", NoteKeys.track("spotify", "4uLU"))
        assertEquals("subsonic:album:al-1", NoteKeys.album("subsonic", "al-1"))
        assertEquals("apple_music:album:l.xyz", NoteKeys.album("applemusic", "library:l.xyz"))
        assertEquals("spotify_connect:album:abc", NoteKeys.album("spotify", "abc"))
        assertEquals(NoteKeys.Ref("applemusic", "library:l.xyz"), NoteKeys.parseAlbum("apple_music:album:l.xyz"))
        assertEquals(NoteKeys.Ref("spotify", "abc"), NoteKeys.parseAlbum("spotify_connect:album:abc"))
        assertNull(NoteKeys.parseAlbum("subsonic:playlist:p1"), "playlist scrapbooks stay on the Mac")
        // A provider the Mac doesn't play round-trips.
        assertEquals(NoteKeys.Ref("jellyfin", "x:1"), NoteKeys.parseTrack(NoteKeys.track("jellyfin", "x:1")))
        assertEquals(NoteKeys.Ref("jellyfin", "a1"), NoteKeys.parseAlbum(NoteKeys.album("jellyfin", "a1")))
    }

    @Test
    fun should_giveOldNotesTheirServicesAccount_once_withWhatThePlaysRemember() {
        val store = LocalStore(null, scope)
        store.update {
            it.copy(
                plays = listOf(PlayRecord(TrackSnapshot("t1", DesktopSource.SUBSONIC, "Harbor Lights", "Band", "Harbor", "al-1"))),
                notes = mapOf("subsonic:t1" to listOf(Note(id = "old", text = "before accounts"))),
                albumNotes = mapOf("subsonic:album:al-1" to listOf(Note(id = "old-album", text = "album"))),
            )
        }
        assertNull(store.data.value.notes["subsonic:t1"]!!.single().accountId, "no account yet: left as it is")
        store.update { it.copy(accounts = listOf(Account("s1", AccountKind.SUBSONIC, "S", "https://m.example", "me"))) }
        val note = store.data.value.notes["subsonic:t1"]!!.single()
        assertEquals("s1", note.accountId)
        assertEquals("Harbor Lights", note.title)
        assertEquals("Band", note.artist)
        val album = store.data.value.albumNotes["subsonic:album:al-1"]!!.single()
        assertEquals("s1", album.accountId)
        assertEquals("Harbor", album.title)
        // A second account of the service later doesn't move it.
        store.update { it.copy(accounts = it.accounts + Account("s2", AccountKind.SUBSONIC, "S2", "https://n.example", "me"), activeAccountId = "s2") }
        assertEquals("s1", store.data.value.notes["subsonic:t1"]!!.single().accountId)
    }

    @Test
    fun should_readBackExactlyWhatSyncWrote() {
        val store = LocalStore(null, scope)
        store.update { it.copy(accounts = listOf(Account("s1", AccountKind.SUBSONIC, "S", "https://m.example", "me"))) }
        val domain = MacSyncDomain(store)
        val note = SongNoteRow("n1", "s1", "t9", "subsonic", "text", 10L, 20L, "Title", "Artist", 5_000L)
        assertTrue(domain.putNote(note))
        assertEquals(note, domain.note("n1"))
        assertEquals(listOf(note), domain.notes("s1"))
        assertEquals("text", store.data.value.notes["subsonic:t9"]!!.single().text)
        val album = AlbumNoteRow("a1", "s1", "al-9", "subsonic", "album text", 10L, 30L, "Album", "Artist")
        assertTrue(domain.putAlbumNote(album))
        assertEquals(album, domain.albumNote("a1"))
        // An edit replaces in place; a delete only touches the given account's note.
        domain.putNote(note.copy(content = "edited", updatedAt = 40L))
        assertEquals("edited", domain.note("n1")!!.content)
        assertEquals(1, store.data.value.notes["subsonic:t9"]!!.size)
        domain.deleteNote("n1", "other")
        assertEquals("edited", domain.note("n1")?.content)
        domain.deleteNote("n1", "s1")
        assertNull(domain.note("n1"))

        val rating = TrackRatingRow("subsonic", "t9", 7.3, 99L)
        domain.putTrackRating("s1", rating)
        assertEquals(rating, domain.trackRating("s1", "subsonic", "t9"))
        val row = store.data.value.localRatings.single()
        assertEquals(7.3f, row.rating)
        assertEquals(4, row.serverRating)
        assertFalse(row.needsSync)
        domain.putTrackRating("s1", rating.copy(rating = null, updatedAt = 100L))
        assertNull(domain.trackRating("s1", "subsonic", "t9")!!.rating, "a clear is kept as a row")
        assertEquals(1, domain.profiles().size)
        assertEquals("https://m.example", domain.profiles().single().subsonicServerUrl)
    }
}
