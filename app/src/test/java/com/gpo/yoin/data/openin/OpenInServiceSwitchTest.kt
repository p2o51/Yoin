package com.gpo.yoin.data.openin

import app.cash.turbine.test
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.shared.openin.YoinMusicLink
import com.gpo.yoin.shared.openin.YoinMusicLinkParser
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * Settings › Smart assist › Magic links: each app's switch (owner 2026-12-02, all on by default). One case per
 * [YoinMusicLinkService]: turned off, its link is left alone on the clipboard and in Open in Yoin (the rest of
 * a share is searched); on, it is offered as before.
 */
@RunWith(Parameterized::class)
class OpenInServiceSwitchTest(private val service: YoinMusicLinkService, private val url: String) {

    private val link: YoinMusicLink = YoinMusicLinkParser.parse(url)!!

    private object NoLookup : MusicLinkLookup {
        override suspend fun resolve(link: YoinMusicLink): YoinMusicLink = link
        override suspend fun metadata(link: YoinMusicLink): MusicLinkMetadata? = null
    }

    private fun TestScope.coordinator(off: Set<YoinMusicLinkService>) = OpenInCoordinator(
        scope = backgroundScope,
        lookup = NoLookup,
        profiles = { listOf(Profile("sp", MediaId.PROVIDER_SPOTIFY, "Spotify", "{}", createdAt = 0)) },
        activeProfileId = { "sp" },
        serviceEnabled = { it !in off },
    )

    @Test
    fun should_parseAsItsOwnService() {
        assertEquals(service, link.service)
    }

    @Test
    fun should_notOfferTheClipboardLink_when_itsServiceIsOff() = runTest(UnconfinedTestDispatcher()) {
        val openIn = coordinator(off = setOf(service))
        assertFalse(openIn.offerClipboard(link))
        assertFalse(openIn.offerPasted(link, query = url, profileId = null))
        advanceUntilIdle()
        assertNull(openIn.prompt.value)
    }

    @Test
    fun should_searchOnlyTheRestOfAShare_when_itsServiceIsOff() = runTest(UnconfinedTestDispatcher()) {
        val openIn = coordinator(off = setOf(service))
        openIn.requests.test {
            openIn.offerShared("Night Garden $url")
            assertEquals(OpenInRequest.SearchLibrary("Night Garden"), awaitItem())
        }
        assertNull(openIn.prompt.value)
    }

    @Test
    fun should_offerTheLink_when_onlyOtherServicesAreOff() = runTest(UnconfinedTestDispatcher()) {
        val openIn = coordinator(off = YoinMusicLinkService.entries.toSet() - service)
        assertTrue(openIn.offerClipboard(link))
        advanceUntilIdle()
        assertNotNull(openIn.prompt.value)
        assertEquals(service, openIn.prompt.value!!.link.service)
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun services(): List<Array<Any>> {
            val urls = mapOf(
                YoinMusicLinkService.Spotify to "https://open.spotify.com/track/0VjIjW4GlUZAMYd2vXMi3b",
                YoinMusicLinkService.AppleMusic to "https://music.apple.com/us/album/after-hours/1499378108",
                YoinMusicLinkService.Tidal to "https://tidal.com/browse/track/147569388",
                YoinMusicLinkService.Qobuz to "https://open.qobuz.com/track/100642716",
                YoinMusicLinkService.QQMusic to "https://y.qq.com/n/ryqq/songDetail/0039MnYb0qxYhV",
                YoinMusicLinkService.NetEaseMusic to "https://music.163.com/#/artist?id=6452",
                YoinMusicLinkService.AmazonMusic to "https://music.amazon.co.jp/albums/B076YSK8CS",
                YoinMusicLinkService.LineMusic to "https://music.line.me/album/mb0000000001740a8f",
                YoinMusicLinkService.Deezer to "https://www.deezer.com/fr/track/4034974241",
            )
            // Every service the parser knows has a case: a new one fails here until it is added.
            assertEquals(YoinMusicLinkService.entries.toSet(), urls.keys)
            return urls.map { (service, url) -> arrayOf(service, url) }
        }
    }
}
