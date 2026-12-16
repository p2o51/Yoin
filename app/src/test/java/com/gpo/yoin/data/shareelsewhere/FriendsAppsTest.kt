package com.gpo.yoin.data.shareelsewhere

import com.gpo.yoin.shared.openin.YoinMusicLinkService.AmazonMusic
import com.gpo.yoin.shared.openin.YoinMusicLinkService.AppleMusic
import com.gpo.yoin.shared.openin.YoinMusicLinkService.NetEaseMusic
import com.gpo.yoin.shared.openin.YoinMusicLinkService.QQMusic
import com.gpo.yoin.shared.openin.YoinMusicLinkService.Qobuz
import com.gpo.yoin.shared.openin.YoinMusicLinkService.Spotify
import com.gpo.yoin.shared.openin.YoinMusicLinkService.Tidal
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FriendsAppsTest {
    private val subject = ShareSubject(kind = ShareKind.Track, title = "夜に駆ける", artist = "YOASOBI", sourceService = Spotify.name)

    @Test
    fun should_putFriendsAppsFirstInTheirOrder_when_listingServices() {
        val all = YoinMusicLinkService.entries.toSet()
        assertEquals(
            listOf(NetEaseMusic, Tidal, AppleMusic, QQMusic, YoinMusicLinkService.Deezer, AmazonMusic, Qobuz, YoinMusicLinkService.LineMusic),
            ShareElsewhereServices.forSubject(subject, all, friends = listOf(NetEaseMusic, Tidal)),
        )
        // A friend's app that is the subject's own service or switched off is left out, the rest keep their order.
        assertEquals(
            listOf(QQMusic, AppleMusic, NetEaseMusic),
            ShareElsewhereServices.forSubject(subject, setOf(AppleMusic, QQMusic, NetEaseMusic), friends = listOf(Spotify, Tidal, QQMusic)),
        )
    }

    @Test
    fun should_keepPanelOrder_when_noFriendsChosen() {
        assertEquals(
            ShareElsewhereServices.forSubject(subject, YoinMusicLinkService.entries.toSet()),
            ShareElsewhereServices.forSubject(subject, YoinMusicLinkService.entries.toSet(), friends = emptyList()),
        )
    }

    @Test
    fun should_showFriendsTilesFirstWhateverTheirState() {
        val state = ShareElsewhereState(
            subject = subject,
            query = subject.defaultQuery,
            slots = listOf(
                ServiceSlot(QQMusic, ServiceResult.Loading),
                ServiceSlot(AppleMusic, ServiceResult.Found(listOf(ShareCandidate(AppleMusic, ShareKind.Track, "夜に駆ける", "YOASOBI", "https://a")))),
                ServiceSlot(NetEaseMusic, ServiceResult.Empty),
            ),
            aggregate = AggregateState.Unavailable,
            friends = setOf(QQMusic),
        )
        assertEquals(listOf(QQMusic, AppleMusic, NetEaseMusic), state.cards.map { it.service })
        // Without friends: the panel's order, whatever each one found.
        assertEquals(listOf(QQMusic, AppleMusic, NetEaseMusic), state.copy(friends = emptySet()).cards.map { it.service })
        val reordered = state.copy(slots = listOf(state.slots[1], state.slots[2], state.slots[0]))
        assertEquals(listOf(QQMusic, AppleMusic, NetEaseMusic), reordered.cards.map { it.service })
    }

    @Test
    fun should_askOnce_onlyAfterTheLanding_andNeverAfterAnAnswerOrSkip() {
        val store = InMemoryFriendsAppsStore()
        // A fresh install mid-landing, or the landing on screen: no.
        assertFalse(shouldAskFriendsApps(landingDone = false, landingShowing = false, store = store))
        assertFalse(shouldAskFriendsApps(landingDone = true, landingShowing = true, store = store))
        // An existing install after the update: yes, once.
        assertTrue(shouldAskFriendsApps(landingDone = true, landingShowing = false, store = store))
        store.markPromptSeen()
        assertFalse(shouldAskFriendsApps(landingDone = true, landingShowing = false, store = store))
        // Chosen in Settings before the page came: no.
        val chosen = InMemoryFriendsAppsStore(apps = listOf(QQMusic))
        assertFalse(shouldAskFriendsApps(landingDone = true, landingShowing = false, store = chosen))
    }
}
