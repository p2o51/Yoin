package com.gpo.yoin.desktop.app

import com.gpo.yoin.desktop.player.DesktopSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NavigatorTest {
    @Test
    fun backAndForwardWalkTheHistory() {
        val n = Navigator()
        n.go(Route.Library)
        n.go(Route.Album("a", DesktopSource.SUBSONIC))
        assertTrue(n.back())
        assertEquals(Route.Library, n.current)
        assertTrue(n.canGoForward)
        assertTrue(n.forward())
        assertEquals(Route.Album("a", DesktopSource.SUBSONIC), n.current)
        assertFalse(n.forward())
    }

    @Test
    fun goingSomewhereNewDropsTheForwardHistory() {
        val n = Navigator()
        n.go(Route.Library)
        n.back()
        n.go(Route.Settings)
        assertFalse(n.canGoForward)
    }

    @Test
    fun typingReplacesTheSearchPageInsteadOfStackingOnePerKeystroke() {
        val n = Navigator()
        n.go(Route.Search("t"))
        n.go(Route.Search("ti"))
        n.go(Route.Search("tid"))
        assertEquals(Route.Search("tid"), n.current)
        assertTrue(n.back())
        assertEquals(Route.Home, n.current)
    }

    @Test
    fun theSamePageTwiceIsOneStep() {
        val n = Navigator()
        n.go(Route.Library)
        n.go(Route.Library)
        n.back()
        assertEquals(Route.Home, n.current)
        assertFalse(n.canGoBack)
    }

    @Test
    fun backAndForwardComeBackToTheSamePlaceKey() {
        val n = Navigator()
        val home = n.currentKey
        n.go(Route.Album("a", DesktopSource.SUBSONIC))
        val album = n.currentKey
        n.back()
        assertEquals(home, n.currentKey, "Back: Home's saved state (its scroll) is found again")
        n.forward()
        assertEquals(album, n.currentKey)
    }

    @Test
    fun openingThePageAnewIsANewPlace() {
        val n = Navigator()
        n.go(Route.Album("a", DesktopSource.SUBSONIC))
        val first = n.currentKey
        n.go(Route.Library)
        n.go(Route.Album("a", DesktopSource.SUBSONIC))
        assertTrue(n.currentKey != first, "a new visit starts at the top, as in a browser")
    }

    @Test
    fun typingInSearchKeepsOnePlace() {
        val n = Navigator()
        n.go(Route.Search("t"))
        val key = n.currentKey
        n.go(Route.Search("ti"))
        assertEquals(key, n.currentKey)
    }

    @Test
    fun placesThatLeaveTheHistoryAreForgotten() {
        val n = Navigator()
        val forgotten = mutableListOf<Long>()
        n.onForget = { forgotten += it }
        n.go(Route.Library)
        n.go(Route.Settings)
        val settings = n.currentKey
        n.back()
        n.go(Route.Album("a", DesktopSource.SUBSONIC)) // the forward history (Settings) goes
        assertEquals(listOf(settings), forgotten)
        val album = n.currentKey
        n.replace(Route.Home)
        assertEquals(listOf(settings, album), forgotten)
    }

    @Test
    fun theHistoryIsBounded() {
        val n = Navigator()
        val forgotten = mutableListOf<Long>()
        n.onForget = { forgotten += it }
        repeat(Navigator.MAX_HISTORY + 5) { n.go(Route.Album("a$it", DesktopSource.SUBSONIC)) }
        assertEquals(5, forgotten.size)
        var steps = 0
        while (n.back()) steps++
        assertEquals(Navigator.MAX_HISTORY, steps)
    }
}
