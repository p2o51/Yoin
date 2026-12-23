package com.gpo.yoin.shared.playlist

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlaylistPickerTest {

    private fun p(id: String, name: String = id, at: Long? = null, index: Int = 0) = PickerPlaylist(id, name, at, index)

    @Test
    fun should_sortNewestChangeFirst_andUnknownTimesAfterInLibraryOrder_when_recent() {
        val list = listOf(
            p("a", at = null, index = 0),
            p("b", at = 100, index = 1),
            p("c", at = 300, index = 2),
            p("d", at = null, index = 3),
            p("e", at = 300, index = 4),
        )
        assertEquals(listOf("c", "e", "b", "a", "d"), PlaylistPickerOrder.sort(list, PlaylistPickerSort.Recent).map { it.id })
    }

    @Test
    fun should_sortByNameCaseBlind_withLibraryOrderTieBreak_when_alphabetical() {
        val list = listOf(p("1", "beta", index = 0), p("2", "Alpha", index = 1), p("3", "alpha", index = 2), p("4", " Gamma", index = 3))
        assertEquals(listOf("2", "3", "1", "4"), PlaylistPickerOrder.sort(list, PlaylistPickerSort.Alphabetical).map { it.id })
    }

    @Test
    fun should_keepLibraryOrder_when_recentHasNoTimes() {
        val list = listOf(p("x", index = 0), p("y", index = 1), p("z", index = 2))
        assertFalse(PlaylistPickerOrder.hasTimes(list))
        assertEquals(listOf("x", "y", "z"), PlaylistPickerOrder.sort(list.reversed(), PlaylistPickerSort.Recent).map { it.id })
    }

    @Test
    fun should_planAddsAndRemoves_when_rowsFlipped() {
        val picks = PlaylistPicks(holding = mapOf("held" to true, "free" to false))
            .toggle("held") // remove
            .toggle("free") // add
            .toggle("unknown") // add (not known to hold it)
        val plan = picks.plan(order = listOf("unknown", "free", "held"))
        assertEquals(listOf("unknown", "free"), plan.adds)
        assertEquals(listOf("held"), plan.removes)
        assertEquals(3, picks.changeCount)
        assertTrue(picks.isPending("held"))
        assertFalse(picks.isOn("held"))
    }

    @Test
    fun should_dropTheChange_when_rowToggledBack() {
        val picks = PlaylistPicks(holding = mapOf("a" to true)).toggle("a").toggle("a")
        assertTrue(picks.plan().isEmpty)
        assertEquals(0, picks.changeCount)
        assertTrue(picks.isOn("a"))
    }

    @Test
    fun should_forgetAStagedAdd_when_scanFindsItAlreadyThere() {
        val picks = PlaylistPicks().toggle("a").toggle("b").withHolding(mapOf("a" to true, "b" to false))
        assertEquals(listOf("b"), picks.plan().adds)
        assertTrue(picks.isOn("a"))
        assertFalse(picks.isPending("a"))
    }

    @Test
    fun should_stageNewPlaylistsPreselected_dedupedCaseBlind_andCreateOldestFirst() {
        val picks = PlaylistPicks().stageCreate(" Runs ").stageCreate("runs").stageCreate("").stageCreate("Night")
        assertEquals(listOf("Night", "Runs"), picks.creates)
        assertEquals(listOf("Runs", "Night"), picks.plan().creates)
        assertEquals(2, picks.changeCount)
        assertEquals(listOf("Runs"), picks.unstageCreate("Night").creates)
    }

    @Test
    fun should_stageTheHeart_onlyWhenThereIsALikedRow() {
        assertNull(PlaylistPicks().toggleLiked().plan().like)
        val liked = PlaylistPicks(likedInitial = true)
        assertEquals(false, liked.toggleLiked().plan().like)
        assertNull(liked.toggleLiked().toggleLiked().plan().like)
        assertTrue(liked.likedOn)
        assertFalse(liked.toggleLiked().likedOn)
    }

    @Test
    fun should_putHeldPlaylistsInSavedIn_andEverythingMatchingInOthers_whenSearching() {
        val sorted = listOf(p("a", "Road"), p("b", "Night"), p("c", "Road trip"))
        val picks = PlaylistPicks(holding = mapOf("b" to true, "c" to false)).toggle("a")
        assertEquals(PickerSections(listOf("b"), listOf("a", "c")), picks.sections(sorted, ""))
        // A toggle never moves a row: "b" stays in Saved in after it is unticked.
        assertEquals(PickerSections(listOf("b"), listOf("a", "c")), picks.toggle("b").sections(sorted, ""))
        assertEquals(PickerSections(emptyList(), listOf("a", "c")), picks.sections(sorted, "road"))
    }

    @Test
    fun should_findAPlaylist_byItsWordsWhateverTheirOrderOrSpelling() {
        assertTrue(PlaylistPickerOrder.matches("Beyoncé – Road Trip", "road beyonce"))
        assertTrue(PlaylistPickerOrder.matches("我的華語歌", "华语"))
        assertTrue(PlaylistPickerOrder.matches("Anything", " "))
        assertFalse(PlaylistPickerOrder.matches("Road Trip", "road home"))
    }

    @Test
    fun should_summarizeLikeTheMac() {
        assertNull(PlaylistEditSummary.of(emptyList(), emptyList()))
        assertEquals(PlaylistEditSummary.Added("A", 0), PlaylistEditSummary.of(listOf("A"), emptyList()))
        assertEquals(PlaylistEditSummary.Added("A", 2), PlaylistEditSummary.of(listOf("A", "B", "C"), emptyList()))
        assertEquals(PlaylistEditSummary.Removed("B", 1), PlaylistEditSummary.of(emptyList(), listOf("B", "C")))
        assertEquals(PlaylistEditSummary.Updated(3), PlaylistEditSummary.of(listOf("A"), listOf("B", "C")))
    }
}
