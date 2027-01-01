package com.gpo.yoin.shared.memory

import com.gpo.yoin.shared.memory.MemoryLedgerKind.AlbumNote
import com.gpo.yoin.shared.memory.MemoryLedgerKind.AlbumRating
import com.gpo.yoin.shared.memory.MemoryLedgerKind.Review
import com.gpo.yoin.shared.memory.MemoryLedgerKind.SongNote
import com.gpo.yoin.shared.memory.MemoryLedgerKind.Title
import com.gpo.yoin.shared.memory.MemoryLedgerKind.TrackRating
import com.gpo.yoin.shared.notes.MentionKind
import com.gpo.yoin.shared.notes.NoteMarkup
import com.gpo.yoin.shared.notes.NoteMention
import com.gpo.yoin.shared.portability.memories.TransferRules
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What is one memory in two accounts after a transfer, told from the memories alone. */
class MemoryCopiesTest {
    private fun album(profile: String, name: String) =
        MemoryLedgerAlbum(profile, if (profile == "sp") "spotify" else "applemusic", "$profile-$name", name, "Artist", null)

    private fun note(
        id: String,
        profile: String,
        at: Long,
        text: String = "words",
        edited: Long = at,
        on: String? = "Blue",
        kind: MemoryLedgerKind = SongNote,
    ) = MemoryLedgerEntry("$kind:$id", kind, at, profile, on?.let { album(profile, it) }, text = text, trackTitle = "Song", editedAt = edited)

    private fun score(
        profile: String,
        song: String?,
        score: Float,
        at: Long,
        on: String? = "Blue",
        kind: MemoryLedgerKind = TrackRating,
    ) = MemoryLedgerEntry("$kind:$profile|$song|$on|$at", kind, at, profile, on?.let { album(profile, it) }, trackTitle = song, score = score)

    private fun review(profile: String, text: String, at: Long, on: String = "Blue") =
        MemoryLedgerEntry("$Review:$profile|$on", Review, at, profile, album(profile, on), text = text)

    /** A note and its copy: says Spotify was copied into Apple Music. */
    private val copied = listOf(note("n0", "sp", 10), note("mig-0", "am", 10))

    private fun together(vararg entries: MemoryLedgerEntry) =
        MemoryCopies.together(copied + entries).map { it.id } - copied.map { it.id }.toSet()

    @Test
    fun should_showOnlyTheCopy_when_neitherWasTouched() {
        assertEquals(listOf("SongNote:mig-0"), MemoryCopies.together(copied).map { it.id })
        // Its links were pointed at the new account's items a little later: still just a copy.
        val relinked = note("mig-1", "am", 20, edited = 22)
        assertEquals(listOf(relinked.id), together(note("n1", "sp", 20), relinked))
        val onAlbum = note("mig-2", "am", 30, kind = AlbumNote)
        assertEquals(listOf(onAlbum.id), together(note("n2", "sp", 30, kind = AlbumNote), onAlbum))
    }

    @Test
    fun should_showBoth_when_theOriginalWasEditedAfterwards() {
        val original = note("n1", "sp", 20, text = "more words", edited = 90_000)
        val copy = note("mig-1", "am", 20)
        assertEquals(listOf(original.id, copy.id), together(original, copy))
        // Edited on both sides, and nothing tells whether the original's edit is in the copy.
        val both = note("mig-1", "am", 20, text = "other words", edited = 200_000)
        assertEquals(listOf(original.id, both.id), together(original, both))
    }

    @Test
    fun should_letAnEditedCopyStand_when_theOriginalWasNeverEdited() {
        val copy = note("mig-1", "am", 20, text = "better words", edited = 90_000)
        assertEquals(listOf(copy.id), together(note("n1", "sp", 20), copy))
        assertEquals(false, MemoryCopies.pairs(listOf(note("n1", "sp", 20), copy)).single().same)
    }

    @Test
    fun should_tellNotesOfOneMomentApartByTheirWords() {
        // Imported in one go; the second one found no match and stayed.
        val stayed = note("n2", "sp", 20, text = "two")
        val copy = note("mig-1", "am", 20, text = "one")
        assertEquals(listOf(stayed.id, copy.id), together(note("n1", "sp", 20, text = "one"), stayed, copy))
    }

    @Test
    fun should_keepTheOriginal_when_itsCopyHasNoAlbumToShowUnder() {
        val original = note("n1", "sp", 20)
        val lost = note("mig-1", "am", 20, on = null)
        assertEquals(listOf(original.id, lost.id), together(original, lost))
    }

    @Test
    fun should_leaveNotesAlone_when_noneIsACopy() {
        val entries = listOf(note("a", "sp", 20), note("b", "am", 20))
        assertEquals(entries, MemoryCopies.together(entries))
        val oneAccount = listOf(note("a", "sp", 20), note("mig-b", "sp", 20))
        assertEquals(oneAccount, MemoryCopies.together(oneAccount))
    }

    @Test
    fun should_pairScores_byItemOrByMoment_andOnlyWithTheSameValue() {
        val sameName = score("am", "Song (Remastered)", 9f, at = 500) // rated there before the transfer
        assertEquals(listOf(sameName.id), together(score("sp", "Song", 9f, at = 50), sameName))
        val sameMoment = score("am", null, 9f, at = 50, on = "Another name")
        assertEquals(listOf(sameMoment.id), together(score("sp", "Song", 9f, at = 50), sameMoment))
        val changed = score("sp", "Song", 7f, at = 90_000)
        assertEquals(listOf(changed.id, sameMoment.id), together(changed, sameMoment))
    }

    @Test
    fun should_pairAnAlbumScore_when_itsRowGotALittleNewer() {
        val copy = score("am", null, 8f, at = 52, on = "Blau", kind = AlbumRating)
        assertEquals(listOf(copy.id), together(score("sp", null, 8f, at = 50, kind = AlbumRating), copy))
    }

    @Test
    fun should_hideNoScore_when_fewerWereCopiedThanGivenInOneMoment() {
        val one = score("sp", "One", 9f, at = 50)
        val two = score("sp", "Two", 9f, at = 50)
        val unnamed = score("am", null, 9f, at = 50)
        assertEquals(listOf(one.id, two.id, unnamed.id), together(one, two, unnamed))
        // By name there is no doubt.
        val named = score("am", "One", 9f, at = 50)
        assertEquals(listOf(two.id, named.id), together(one, two, named))
    }

    @Test
    fun should_keepEqualScoresOfTwoAccounts_when_nothingWasCopiedBetweenThem() {
        val entries = listOf(score("sp", "Song", 9f, at = 50), score("am", "Song", 9f, at = 70))
        assertEquals(entries, MemoryCopies.together(entries))
    }

    @Test
    fun should_pairScoresByTheirMoments_when_thereIsNoNoteAtAll() {
        val original = listOf(score("sp", "One", 9f, at = 50), score("sp", "Two", 8f, at = 60), score("sp", "Three", 8f, at = 70))
        val copies = listOf(score("am", null, 9f, at = 50), score("am", null, 8f, at = 60))
        assertEquals(listOf(original.last().id) + copies.map { it.id }, MemoryCopies.together(original + copies).map { it.id })
    }

    @Test
    fun should_pairTitles() {
        fun title(profile: String, text: String) = MemoryLedgerEntry("$Title:$profile", Title, 50, profile, album(profile, "Blue"), text = text)
        assertEquals(listOf("Title:am"), together(title("sp", "Winter"), title("am", "Winter")))
        assertEquals(2, together(title("sp", "Winter"), title("am", "Summer")).size)
    }

    @Test
    fun should_pairReviews_aloneOrUnderTheTargetsOwn() {
        fun song(provider: String, id: String) = NoteMarkup.serializeMention(NoteMention(MentionKind.Track, provider, id, "Song", "Artist"))
        val original = review("sp", "I like ${song("spotify", "s1")} a lot", at = 50)
        val alone = review("am", "I like ${song("applemusic", "1")} a lot", at = 51)
        assertEquals(listOf(alone.id), together(original, alone))

        val joined = review("am", TransferRules.joinReviews("My own words here.", alone.text!!, "Mika"), at = 400)
        assertEquals(listOf(joined.id), together(original, joined))
        assertEquals(false, MemoryCopies.pairs(listOf(original, joined)).single().same)

        val rewritten = review("sp", "I no longer like it", at = 90_000)
        assertEquals(listOf(rewritten.id, alone.id), together(rewritten, alone))
    }

    @Test
    fun should_keepAShortReview_when_theSameWordsWereJoinedOnAnotherAlbum() {
        val original = review("sp", "Good.", at = 50, on = "Red")
        val joined = review("am", TransferRules.joinReviews("Mine.", "Good.", "Mika"), at = 400, on = "Blue")
        assertEquals(listOf(original.id, joined.id), together(original, joined))
    }

    @Test
    fun should_keepTheSideOfTheAccountInUse_when_oneListShowsBoth() {
        val pairs = listOf(MemoryCopyPair("o1", "c1", same = true), MemoryCopyPair("o2", "c2", same = false), MemoryCopyPair("o3", "c3", same = true))
        val shown = setOf("o1", "c1", "o2", "c2", "c3")
        assertEquals(setOf("o1", "o2"), MemoryCopies.leftOut(shown, pairs) { it.startsWith("c") })
        // The original's account is in use: its own stay; a copy that says more stays beside it.
        assertEquals(setOf("c1"), MemoryCopies.leftOut(shown, pairs) { it.startsWith("o") })
    }

    @Test
    fun should_leaveOutAnAlbumCard_when_everythingOnItIsOnTheOtherOne() {
        val entries = copied + score("sp", "Song", 9f, at = 50) + score("am", "Song", 9f, at = 50)
        val pairs = MemoryCopies.pairs(entries)
        val (spotify, apple) = copied.map { it.album!!.key }
        fun leftOut(shown: Set<String>, active: String?, all: List<MemoryLedgerEntry> = entries) =
            MemoryCopies.albumsLeftOut(all, pairs, shown, active)

        assertEquals(setOf(spotify), leftOut(setOf(spotify, apple), active = "am"))
        assertEquals(setOf(spotify), leftOut(setOf(spotify, apple), active = "nav"))
        assertEquals(setOf(apple), leftOut(setOf(spotify, apple), active = "sp"))
        assertTrue(leftOut(setOf(spotify), active = "am").isEmpty(), "its copy isn't dealt")
        val stayed = score("sp", "Stayed", 5f, at = 60)
        assertTrue(leftOut(setOf(spotify, apple), "am", entries + stayed).isEmpty(), "something of its own is left")
    }
}
