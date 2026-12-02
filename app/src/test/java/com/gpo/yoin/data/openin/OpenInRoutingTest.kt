package com.gpo.yoin.data.openin

import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.shared.openin.YoinMusicLinkParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OpenInRoutingTest {

    private val spotifyTrack = YoinMusicLinkParser.parse("https://open.spotify.com/track/0VjIjW4GlUZAMYd2vXMi3b")!!
    private val appleSong = YoinMusicLinkParser.parse("https://music.apple.com/us/album/x/1499378108?i=1499378615")!!
    private val appleAlbum = YoinMusicLinkParser.parse("https://music.apple.com/us/album/after-hours/1499378108")!!

    private fun profile(id: String, provider: String, createdAt: Long = 0L) =
        Profile(id = id, provider = provider, displayName = "$provider $id", credentialsJson = "{}", createdAt = createdAt)

    @Test
    fun should_preferActiveOrSoleProfile_when_routingDefaultTarget() {
        val profiles = listOf(profile("nav", MediaId.PROVIDER_SUBSONIC), profile("sp", MediaId.PROVIDER_SPOTIFY))

        assertEquals(
            OpenInTarget.Found("nav", "subsonic nav", MediaId.PROVIDER_SUBSONIC),
            OpenInRouting.route(spotifyTrack, profiles, activeProfileId = "nav"),
        )
        assertEquals(
            OpenInTarget.Hit("sp", "spotify sp", MediaId.PROVIDER_SPOTIFY),
            OpenInRouting.route(spotifyTrack, profiles, activeProfileId = "sp"),
        )
        assertEquals(
            OpenInTarget.Found("nav", "subsonic nav", MediaId.PROVIDER_SUBSONIC),
            OpenInRouting.route(appleSong, listOf(profile("nav", MediaId.PROVIDER_SUBSONIC)), activeProfileId = null),
        )
        assertNull(OpenInRouting.route(spotifyTrack, emptyList(), activeProfileId = null))
    }

    @Test
    fun should_routeExplicitProfile_when_switchingAccountsFromSplitButton() {
        val nav = profile("nav", MediaId.PROVIDER_SUBSONIC)
        val sp = profile("sp", MediaId.PROVIDER_SPOTIFY)
        val am = profile("am", MediaId.PROVIDER_APPLE_MUSIC)

        assertEquals(OpenInTarget.Hit("sp", "spotify sp", MediaId.PROVIDER_SPOTIFY), OpenInRouting.routeToProfile(spotifyTrack, sp))
        assertEquals(OpenInTarget.Found("nav", "subsonic nav", MediaId.PROVIDER_SUBSONIC), OpenInRouting.routeToProfile(spotifyTrack, nav))
        assertEquals(OpenInTarget.Found("am", "applemusic am", MediaId.PROVIDER_APPLE_MUSIC), OpenInRouting.routeToProfile(spotifyTrack, am))
        assertEquals(OpenInTarget.Hit("am", "applemusic am", MediaId.PROVIDER_APPLE_MUSIC), OpenInRouting.routeToProfile(appleSong, am))
    }

    @Test
    fun should_fallBackToOldestProfile_when_activeProfileIsMissing() {
        val profiles = listOf(
            profile("sp-old", MediaId.PROVIDER_SPOTIFY, createdAt = 1),
            profile("sp-new", MediaId.PROVIDER_SPOTIFY, createdAt = 2),
        )

        assertEquals("sp-new", (OpenInRouting.route(spotifyTrack, profiles, "sp-new") as OpenInTarget.Hit).profileId)
        assertEquals("sp-old", (OpenInRouting.route(spotifyTrack, profiles, "missing") as OpenInTarget.Hit).profileId)
    }

    @Test
    fun should_openTracksInAlbumAndOpenEverythingElse_when_hitOpens() {
        assertEquals(
            OpenInHitAction.OpenTrack(MediaId(MediaId.PROVIDER_SPOTIFY, "0VjIjW4GlUZAMYd2vXMi3b")),
            OpenInRouting.hitAction(spotifyTrack),
        )
        assertEquals(
            OpenInHitAction.OpenTrack(MediaId(MediaId.PROVIDER_APPLE_MUSIC, "1499378615")),
            OpenInRouting.hitAction(appleSong),
        )
        assertEquals(
            OpenInHitAction.OpenAlbum(MediaId(MediaId.PROVIDER_APPLE_MUSIC, "1499378108")),
            OpenInRouting.hitAction(appleAlbum),
        )
        assertEquals(
            OpenInHitAction.OpenArtist(MediaId(MediaId.PROVIDER_SPOTIFY, "1Xyo4u8uXC1ZmMpatF05PJ")),
            OpenInRouting.hitAction(YoinMusicLinkParser.parse("spotify:artist:1Xyo4u8uXC1ZmMpatF05PJ")!!),
        )
        assertEquals(
            OpenInHitAction.OpenPlaylist(MediaId(MediaId.PROVIDER_APPLE_MUSIC, "pl.f4d106fed2bd41149aaacabb233eb5eb")),
            OpenInRouting.hitAction(
                YoinMusicLinkParser.parse("https://music.apple.com/us/playlist/x/pl.f4d106fed2bd41149aaacabb233eb5eb")!!,
            ),
        )
    }

    @Test
    fun should_haveNoAction_when_shortLinkIsNotFollowedYet() {
        assertNull(OpenInRouting.hitAction(YoinMusicLinkParser.parse("https://spotify.link/ZbMi8QkTZDb")!!))
    }

    @Test
    fun should_routeSearchOnlyServicesToFoundEvenWhenSpotifyOrAppleAccountExists() {
        val profiles = listOf(profile("sp", MediaId.PROVIDER_SPOTIFY), profile("am", MediaId.PROVIDER_APPLE_MUSIC))
        val links = listOf(
            "https://tidal.com/browse/track/251380837",
            "https://open.qobuz.com/track/19512572",
            "https://y.qq.com/n/ryqq/songDetail/0039MnYb0qxYhV",
            "https://music.163.com/#/song?id=186016",
            "https://music.amazon.com/albums/B0859G244V",
            "https://music.line.me/webapp/track/mt0000000018a74c07",
        ).map { YoinMusicLinkParser.parse(it)!! }

        for (link in links) {
            assertEquals(OpenInTarget.Found("sp", "spotify sp", MediaId.PROVIDER_SPOTIFY), OpenInRouting.route(link, profiles, "sp"))
            assertNull(OpenInRouting.hitAction(link))
        }
    }
}
