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
}
