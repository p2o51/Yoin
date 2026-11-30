package com.gpo.yoin.ui.detail

import android.os.SystemClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
class ScrapbookFocusRequestNewPageTest {

    @Test
    fun should_leaveANoteLinksRequest_toTheWindowItOpens() {
        val pageBehind = SystemClock.elapsedRealtime()
        ShadowSystemClock.advanceBy(Duration.ofMillis(500))
        ScrapbookFocusRequest.request("subsonic:t2", newPageOnly = true)

        // the album page already open behind Now Playing doesn't take it
        assertNull(ScrapbookFocusRequest.takeFor(listOf("subsonic:t2"), pageOpenedAt = pageBehind))
        ShadowSystemClock.advanceBy(Duration.ofMillis(100))
        val newPage = SystemClock.elapsedRealtime()
        assertEquals("subsonic:t2", ScrapbookFocusRequest.takeFor(listOf("subsonic:t2"), pageOpenedAt = newPage)?.songId)

        ScrapbookFocusRequest.requestAlbum("subsonic:al-1", newPageOnly = true)
        assertFalse(ScrapbookFocusRequest.takeForAlbum("subsonic:al-1", pageOpenedAt = pageBehind))
        ShadowSystemClock.advanceBy(Duration.ofMillis(100))
        assertTrue(ScrapbookFocusRequest.takeForAlbum("subsonic:al-1", pageOpenedAt = SystemClock.elapsedRealtime()))
    }

    @Test
    fun should_openOnTheScrapbook_when_aRequestWaitsForTheNewPage() {
        ScrapbookFocusRequest.requestAlbum("subsonic:al-2")
        val opened = SystemClock.elapsedRealtime()
        // Only looks: the page's own effect still takes it.
        assertTrue(ScrapbookFocusRequest.waitsFor("subsonic:al-2", emptyList(), opened))
        assertFalse(ScrapbookFocusRequest.waitsFor("subsonic:al-3", emptyList(), opened))
        assertTrue(ScrapbookFocusRequest.takeForAlbum("subsonic:al-2", opened))
        assertFalse(ScrapbookFocusRequest.waitsFor("subsonic:al-2", emptyList(), opened))

        ScrapbookFocusRequest.request("subsonic:t9")
        assertTrue(ScrapbookFocusRequest.waitsFor("subsonic:al-4", listOf("subsonic:t9"), opened))
        // Stale: no longer opens there.
        ShadowSystemClock.advanceBy(Duration.ofSeconds(11))
        assertFalse(ScrapbookFocusRequest.waitsFor("subsonic:al-4", listOf("subsonic:t9"), SystemClock.elapsedRealtime()))
        assertNull(ScrapbookFocusRequest.takeFor(listOf("subsonic:t9")))
    }
}
