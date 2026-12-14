package com.gpo.yoin.desktop.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Note edit and delete (Mac 0.8 WP3) against Android's rules (`NotesAndMemoriesRepository`): an edit trims and stamps
 * `updatedAt` with the clock; blank words delete; Align to now moves only the second; Undo of a delete re-inserts the
 * note stamped `max(now, updatedAt + 1)`; mention links come through any edit byte for byte.
 */
class NoteEditsTest {
    private val mention = com.gpo.yoin.shared.notes.NoteMarkup.serializeMention(
        com.gpo.yoin.shared.notes.NoteMention(com.gpo.yoin.shared.notes.MentionKind.Track, "subsonic", "al-harbor-t2", "Night Ferry", "Kiri Ono"),
    )
    private fun store() = LocalStore(null).also { s ->
        s.addNote("subsonic:t1", Note(id = "n1", atMs = 30_000, text = "first $mention", createdAt = 1_000L, accountId = "a", title = "T", artist = "A"))
        s.addNote("subsonic:t1", Note(id = "n2", atMs = 60_000, text = "second", createdAt = 2_000L, accountId = "a"))
        s.addAlbumNote("subsonic:album:al", Note(id = "s1", text = "sticky", createdAt = 3_000L, accountId = "a"))
    }

    private fun LocalStore.note(id: String) = data.value.notes.values.flatten().firstOrNull { it.id == id }
    private fun LocalStore.sticky(id: String) = data.value.albumNotes.values.flatten().firstOrNull { it.id == id }

    @Test
    fun anEditTrimsTheWordsAndStampsTheClock_keepingIdCreatedAtAndMentions() {
        val s = store()
        val change = s.editNote("subsonic:t1", "n1", "  now with $mention and more \n", now = 50_000L)
        assertEquals("first $mention", change!!.before.text)
        assertFalse(change.deleted)
        val n = s.note("n1")!!
        assertEquals("now with $mention and more", n.text, "trimmed; the mention link untouched")
        assertEquals(50_000L, n.updatedAt)
        assertEquals(1_000L, n.createdAt)
        assertEquals(30_000L, n.atMs, "an edit keeps the second")
        assertEquals("a", n.accountId)
        assertEquals("T", n.title)
    }

    @Test
    fun anUnchangedEditWritesNothing() {
        val s = store()
        assertNull(s.editNote("subsonic:t1", "n2", " second ", now = 9L))
        assertNull(s.note("n2")!!.updatedAt, "not stamped: nothing to sync")
        assertNull(s.editNote("subsonic:t1", "missing", "x"))
    }

    @Test
    fun alignToNowMovesOnlyTheSecond() {
        val s = store()
        s.editNote("subsonic:t1", "n2", "second", atMs = 95_000L, now = 7_000L)
        val n = s.note("n2")!!
        assertEquals(95_000L, n.atMs)
        assertEquals("second", n.text)
        assertEquals(7_000L, n.updatedAt)
    }

    @Test
    fun blankWordsDeleteAndUndoRestoresNewerThanTheDelete() {
        val s = store()
        s.editNote("subsonic:t1", "n2", "x", now = 10_000L)
        val change = s.editNote("subsonic:t1", "n2", "   ", now = 20_000L)!!
        assertTrue(change.deleted)
        assertNull(s.note("n2"))
        // Undo at a clock behind the note's last edit still lands newer than that edit (Android restoreNote).
        s.restoreNote("subsonic:t1", change.before, now = 5_000L)
        val back = s.note("n2")!!
        assertEquals("x", back.text)
        assertEquals(10_001L, back.updatedAt)
        s.deleteNote("subsonic:t1", "n2")
        s.restoreNote("subsonic:t1", back, now = 99_000L)
        assertEquals(99_000L, s.note("n2")!!.updatedAt)
    }

    @Test
    fun deletingTheLastNoteDropsTheSongsList() {
        val s = store()
        s.deleteNote("subsonic:t1", "n1")
        s.deleteNote("subsonic:t1", "n2")
        assertFalse("subsonic:t1" in s.data.value.notes)
        assertNull(s.deleteNote("subsonic:t1", "n2"), "nothing left to delete")
    }

    @Test
    fun albumNotesFollowTheSameRules() {
        val s = store()
        s.editAlbumNote("subsonic:album:al", "s1", " new words ", now = 40_000L)
        assertEquals("new words", s.sticky("s1")!!.text)
        assertEquals(40_000L, s.sticky("s1")!!.updatedAt)
        val gone = s.deleteAlbumNote("subsonic:album:al", "s1")!!
        assertNull(s.sticky("s1"))
        assertFalse("subsonic:album:al" in s.data.value.albumNotes)
        s.restoreAlbumNote("subsonic:album:al", gone.before, now = 41_000L)
        assertEquals(41_000L, s.sticky("s1")!!.updatedAt)
        assertEquals("new words", s.sticky("s1")!!.text)
        assertTrue(s.editAlbumNote("subsonic:album:al", "s1", "")!!.deleted)
    }
}
