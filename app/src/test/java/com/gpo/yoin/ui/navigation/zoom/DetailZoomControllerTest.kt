package com.gpo.yoin.ui.navigation.zoom

import com.gpo.yoin.ui.detail.DetailPageKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The card ↔ page hand-off must never lose (or mix up) its key: the tapped card is claimed by
 * exactly its own push, stays active while its page is composed, and goes quiet afterwards.
 */
class DetailZoomControllerTest {

    private var now = 10_000L
    private val controller = DetailZoomController(clock = { now })

    private val activities = DetailZoomKey(DetailZoomSurface.HomeActivities, DetailPageKind.Album, "subsonic:al-1")
    private val jumpBackIn = DetailZoomKey(DetailZoomSurface.HomeJumpBackIn, DetailPageKind.Album, "subsonic:al-1")

    @Test
    fun should_claimTheTappedCard_when_theMatchingPageIsPushed() {
        controller.noteTap(activities, "https://cover/1?size=320")

        assertEquals(activities.value, controller.claim(DetailPageKind.Album, "subsonic:al-1"))
        assertEquals("https://cover/1?size=320", controller.coverModel(activities.value))
    }

    @Test
    fun should_keepTwoSurfacesApart_when_oneAlbumIsOnTwoHomeSections() {
        controller.noteTap(jumpBackIn, null)

        val claimed = controller.claim(DetailPageKind.Album, "subsonic:al-1")

        assertEquals(jumpBackIn.value, claimed)
        assertTrue(controller.isActive(jumpBackIn.value))
        // The same album's card in Activities never attaches zoom modifiers: it cannot fly.
        assertFalse(controller.isActive(activities.value))
    }

    @Test
    fun should_notClaim_when_thePushIsForAnotherPage() {
        controller.noteTap(activities, null)

        assertNull(controller.claim(DetailPageKind.Album, "subsonic:al-2"))
        assertNull(controller.claim(DetailPageKind.Artist, "subsonic:al-1"))
    }

    @Test
    fun should_notClaim_when_theTapIsStale() {
        controller.noteTap(activities, null)
        now += DetailZoomTokens.ClaimWindowMs + 1

        // Now Playing's "Go to album" for the same album, much later: no zoom from the old card.
        assertNull(controller.claim(DetailPageKind.Album, "subsonic:al-1"))
    }

    @Test
    fun should_releaseTheEarlierCard_when_anotherCardIsTapped() {
        controller.noteTap(activities, null)
        controller.noteTap(jumpBackIn, null)

        assertFalse(controller.isActive(activities.value))
        assertTrue(controller.isActive(jumpBackIn.value))
    }

    @Test
    fun should_keepTheKeyActive_while_itsPageIsComposed() {
        controller.noteTap(activities, null)
        val key = requireNotNull(controller.claim(DetailPageKind.Album, "subsonic:al-1"))

        controller.attachPage(key)
        controller.setPresented(key, true)
        // A later tap elsewhere (or none) does not drop the page's card.
        controller.noteTap(jumpBackIn, null)
        assertTrue(controller.isActive(key))
        assertTrue(controller.isPresented(key))

        controller.detachPage(key)
        assertFalse(controller.isActive(key))
        assertFalse(controller.isPresented(key))
    }

    @Test
    fun should_reactivateTheKey_when_aRestoredRoutesPageComposesAgain() {
        // After process death the route still carries its key; there is no tap.
        val restored = activities.value
        assertFalse(controller.isActive(restored))

        controller.attachPage(restored)

        assertTrue(controller.isActive(restored))
    }

    @Test
    fun should_countHolds_when_thePageIsAttachedTwice() {
        // Two composed copies (a pop's exiting page and a pane copy) — one detach must not drop it.
        controller.attachPage(activities.value)
        controller.attachPage(activities.value)
        controller.detachPage(activities.value)

        assertTrue(controller.isActive(activities.value))
    }

    @Test
    fun should_forgetAReplacedSourceRecord_only_when_itIsTheSameOne() {
        val first = DetailZoomSourceRecord()
        val second = DetailZoomSourceRecord()
        controller.registerSource(activities.value, first)
        controller.registerSource(activities.value, second)

        // The first card leaving (a list refresh re-creating it) must not drop the second.
        controller.unregisterSource(activities.value, first)

        assertTrue(controller.source(activities.value) === second)
    }

    @Test
    fun should_buildDistinctValues_when_surfaceKindOrIdDiffers() {
        val keys = setOf(
            activities.value,
            jumpBackIn.value,
            activities.copy(kind = DetailPageKind.Playlist).value,
            activities.copy(id = "subsonic:al-2").value,
        )
        assertEquals(4, keys.size)
    }
}
