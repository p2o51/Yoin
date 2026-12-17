package com.gpo.yoin.desktop.pages

import kotlin.test.Test
import kotlin.test.assertEquals

/** The Inbox field's "nothing" (YOI-97): one line, never the search card's and the Inbox's stacked. */
class InboxSearchNoteTest {
    @Test
    fun oneLine_whenNothingIsFoundAnywhere() {
        assertEquals(SearchNote.Both, searchNote(libraryNone = true, inboxNone = true, hasEntries = true))
    }

    @Test
    fun eachPlaceSpeaksOnlyForItself() {
        assertEquals(SearchNote.Inbox, searchNote(libraryNone = false, inboxNone = true, hasEntries = true))
        // The library has nothing, the Inbox has it: the scrapbook shows it, no "No results" over it.
        assertEquals(SearchNote.None, searchNote(libraryNone = true, inboxNone = false, hasEntries = true))
        assertEquals(SearchNote.None, searchNote(libraryNone = false, inboxNone = false, hasEntries = true))
    }

    @Test
    fun anEmptyInbox_leavesItToTheSearchCard() {
        assertEquals(SearchNote.Library, searchNote(libraryNone = true, inboxNone = true, hasEntries = false))
        assertEquals(SearchNote.None, searchNote(libraryNone = false, inboxNone = true, hasEntries = false))
    }
}
