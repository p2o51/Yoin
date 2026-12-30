package com.gpo.yoin.data.openin

import app.cash.turbine.test
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.shared.openin.YoinMusicLink
import com.gpo.yoin.shared.openin.YoinMusicLinkKind
import com.gpo.yoin.shared.openin.YoinMusicLinkParser
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the card's button says ([OpenInPrompt.action]), the accounts its menu offers and what its tap asks of the shell,
 * for each kind of link and set of accounts (YOI-233): a playlist's or artist's name is never searched, in word or deed.
 */
class OpenInCardActionTest {

    private val nav = profile("nav", MediaId.PROVIDER_SUBSONIC)
    private val sp = profile("sp", MediaId.PROVIDER_SPOTIFY)
    private val am = profile("am", MediaId.PROVIDER_APPLE_MUSIC)

    private var followed: YoinMusicLink? = null
    private var gate = CompletableDeferred(Unit)

    private fun profile(id: String, provider: String) = Profile(id, provider, id, "{}", createdAt = 0)

    private fun TestScope.coordinator(accounts: () -> List<Profile>) = OpenInCoordinator(
        scope = backgroundScope,
        lookup = object : MusicLinkLookup {
            override suspend fun resolve(link: YoinMusicLink): YoinMusicLink? {
                if (!link.needsRedirectResolution) return link
                gate.await()
                return followed
            }

            override suspend fun metadata(link: YoinMusicLink) = MusicLinkMetadata(link.kind, "Late Trains", "Mira Sol")
        },
        profiles = { accounts() },
        activeProfileId = { accounts().firstOrNull()?.id },
    )

    /** The first of [accounts] is the one in use. The same link shared into Yoin is offered no differently. */
    private fun check(
        url: String,
        accounts: List<Profile>,
        action: OpenInAction,
        menu: List<String>,
        request: (YoinMusicLink) -> OpenInRequest,
    ) = listOf(false, true).forEach { fromShare ->
        runTest(UnconfinedTestDispatcher()) {
            val name = "$url on ${accounts.map { it.id }} fromShare=$fromShare"
            val link = YoinMusicLinkParser.findFirst(url)!!
            val openIn = coordinator { accounts }
            if (fromShare) openIn.offerShared(url) else assertTrue(name, openIn.offerClipboard(link))
            advanceUntilIdle()

            val prompt = openIn.prompt.value!!
            assertEquals(name, fromShare, prompt.fromShare)
            assertEquals(name, action, prompt.action)
            assertEquals(name, menu, prompt.accounts.map { it.profileId })
            openIn.requests.test {
                openIn.accept()
                assertEquals(name, request(link), awaitItem())
            }
        }
    }

    private fun hit(account: Profile): (YoinMusicLink) -> OpenInRequest =
        { OpenInRequest.OpenHit(it, OpenInTarget.Hit(account.id, account.displayName, account.provider)) }

    private fun songs(): (YoinMusicLink) -> OpenInRequest = { OpenInRequest.OpenSharedPlaylist(it) }

    private fun outside(): (YoinMusicLink) -> OpenInRequest = { OpenInRequest.OpenExternal(it.canonicalUrl) }

    private fun search(account: Profile): (YoinMusicLink) -> OpenInRequest = {
        OpenInRequest.SearchTarget(
            OpenInTarget.Found(account.id, account.displayName, account.provider),
            "Late Trains Mira Sol",
            MusicLinkMetadata(it.kind, "Late Trains", "Mira Sol"),
        )
    }

    @Test
    fun should_offerTheSameChoiceOnTheAccountSearched_when_theLinkIsPastedIntoSearch() = runTest(UnconfinedTestDispatcher()) {
        val url = "https://open.spotify.com/album/4yP0hdKOZPNshxUOjY0cZj"
        val openIn = coordinator { listOf(nav, am) }
        assertTrue(openIn.offerPasted(YoinMusicLinkParser.parse(url)!!, query = url, profileId = "am"))
        advanceUntilIdle()

        val prompt = openIn.prompt.value!!
        assertEquals(url, prompt.pastedQuery)
        assertEquals("am", prompt.target.profileId)
        assertEquals(OpenInAction.Search, prompt.action)
        assertEquals(listOf("am", "nav"), prompt.accounts.map { it.profileId })
        openIn.requests.test {
            openIn.accept()
            assertEquals(search(am)(prompt.link), awaitItem())
        }
    }

    @Test
    fun should_openInYoin_withNoMenu_when_yoinReadsThePlaylistsSongs() {
        for (url in listOf(QQ_PLAYLIST, NETEASE_PLAYLIST, NETEASE_PROGRAM)) {
            for (accounts in listOf(listOf(nav), listOf(sp), listOf(am, nav), listOf(nav, sp, am))) {
                check(url, accounts, OpenInAction.Open, menu = emptyList(), songs())
            }
        }
    }

    @Test
    fun should_openInYoin_onTheServicesOwnAccount_when_thereIsOne() {
        for (url in listOf(SPOTIFY_PLAYLIST, SPOTIFY_ARTIST)) {
            check(url, listOf(sp), OpenInAction.Open, menu = listOf("sp"), hit(sp))
            check(url, listOf(sp, nav), OpenInAction.Open, menu = listOf("sp"), hit(sp))
            // Another account in use: it isn't offered, it would search the name.
            check(url, listOf(nav, sp, am), OpenInAction.Open, menu = listOf("sp"), hit(sp))
        }
        check(APPLE_PLAYLIST, listOf(nav, am), OpenInAction.Open, menu = listOf("am"), hit(am))
    }

    @Test
    fun should_offerEveryAccountOnTheService_when_thereAreSeveral() {
        val second = profile("sp2", MediaId.PROVIDER_SPOTIFY)
        check(SPOTIFY_PLAYLIST, listOf(second, nav, sp), OpenInAction.Open, menu = listOf("sp2", "sp"), hit(second))
    }

    @Test
    fun should_sayItLeavesYoin_withNoMenu_when_nothingHereOpensThePlaylistOrArtist() {
        for (url in listOf(SPOTIFY_PLAYLIST, SPOTIFY_ARTIST, APPLE_PLAYLIST, DEEZER_PLAYLIST, QQ_ARTIST)) {
            check(url, listOf(nav), OpenInAction.Outside, menu = emptyList(), outside())
        }
        check(SPOTIFY_PLAYLIST, listOf(am, nav), OpenInAction.Outside, menu = emptyList(), outside())
        check(DEEZER_PLAYLIST, listOf(nav, sp, am), OpenInAction.Outside, menu = emptyList(), outside())
    }

    @Test
    fun should_stillSearchOrOpenASongOrAlbum_withEveryAccountInTheMenu() {
        for (url in listOf(SPOTIFY_TRACK, SPOTIFY_ALBUM)) {
            check(url, listOf(nav, sp), OpenInAction.Search, menu = listOf("nav", "sp"), search(nav))
            check(url, listOf(sp, nav), OpenInAction.Open, menu = listOf("sp", "nav"), hit(sp))
        }
        check(QQ_TRACK, listOf(sp, nav), OpenInAction.Search, menu = listOf("sp", "nav"), search(sp))
    }

    @Test
    fun should_changeTheWord_when_aShortLinkTurnsOutAPlaylist() = runTest(UnconfinedTestDispatcher()) {
        gate = CompletableDeferred()
        followed = YoinMusicLinkParser.parse(QQ_PLAYLIST)
        val openIn = coordinator { listOf(nav, sp) }
        openIn.offerClipboard(YoinMusicLinkParser.parse(SHORT_LINK)!!)
        assertEquals(OpenInAction.Search, openIn.prompt.value?.action)
        assertEquals(2, openIn.prompt.value?.accounts?.size)

        gate.complete(Unit)
        advanceUntilIdle()

        assertEquals(OpenInAction.Open, openIn.prompt.value?.action)
        assertEquals(emptyList<OpenInAccountChoice>(), openIn.prompt.value?.accounts)
    }

    @Test
    fun should_notSearchThePlaylistsName_when_anAccountWasPickedBeforeTheShortLinkWasFollowed() = runTest(UnconfinedTestDispatcher()) {
        gate = CompletableDeferred()
        followed = YoinMusicLinkParser.parse(QQ_PLAYLIST)
        val openIn = coordinator { listOf(nav, sp) }
        openIn.offerClipboard(YoinMusicLinkParser.parse(SHORT_LINK)!!)

        openIn.requests.test {
            openIn.acceptProfile("sp")
            gate.complete(Unit)
            assertEquals(OpenInRequest.OpenSharedPlaylist(followed!!), awaitItem())
        }
    }

    @Test
    fun should_goOutside_when_theAccountTheCardMeantIsGoneByTheTap() = runTest(UnconfinedTestDispatcher()) {
        var accounts = listOf(nav, sp)
        val openIn = coordinator { accounts }
        val link = YoinMusicLinkParser.parse(SPOTIFY_PLAYLIST)!!
        openIn.offerClipboard(link)
        advanceUntilIdle()
        accounts = listOf(nav)

        openIn.requests.test {
            openIn.accept()
            assertEquals(OpenInRequest.OpenExternal(link.canonicalUrl), awaitItem())
        }
    }

    private companion object {
        const val QQ_PLAYLIST = "https://i2.y.qq.com/n3/other/pages/share/personalized_playlist_v2/index.html?" +
            "platform=11&appshare=android_qq&hosteuin=oSynthetic0000**&id=7326220501&ADTAG=h5_share_personalized_playlist"
        const val NETEASE_PLAYLIST = "https://music.163.com/playlist?id=19723756"
        const val NETEASE_PROGRAM = "https://music.163.com/#/program?id=3735550455"
        const val SPOTIFY_PLAYLIST = "https://open.spotify.com/playlist/37i9dQZF1DXdbXrPNafg9d"
        const val SPOTIFY_ARTIST = "https://open.spotify.com/artist/1Xyo4u8uXC1ZmMpatF05PJ"
        const val SPOTIFY_ALBUM = "https://open.spotify.com/album/4yP0hdKOZPNshxUOjY0cZj"
        const val SPOTIFY_TRACK = "https://open.spotify.com/track/0VjIjW4GlUZAMYd2vXMi3b"
        const val APPLE_PLAYLIST = "https://music.apple.com/us/playlist/todays-hits/pl.f4d106fed2bd41149aaacabb233eb5eb"
        const val DEEZER_PLAYLIST = "https://www.deezer.com/playlist/1111111111"
        const val QQ_ARTIST = "https://y.qq.com/n/ryqq/singer/000aHmbL2aPXWH"
        const val QQ_TRACK = "https://y.qq.com/n/ryqq/songDetail/000aHmbL2aPXWH"
        const val SHORT_LINK = "https://spotify.link/ZbMi8QkTZDb"
    }
}
