package com.gpo.yoin.data.openin

import app.cash.turbine.test
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.shared.openin.YoinMusicLink
import com.gpo.yoin.shared.openin.YoinMusicLinkKind
import com.gpo.yoin.shared.openin.YoinMusicLinkParser
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenInCoordinatorTest {

    private val spotifyLink = YoinMusicLinkParser.parse("https://open.spotify.com/track/0VjIjW4GlUZAMYd2vXMi3b")!!
    private val shortLink = YoinMusicLinkParser.parse("https://spotify.link/ZbMi8QkTZDb")!!
    private val metadata = MusicLinkMetadata(YoinMusicLinkKind.Track, "Blinding Lights", "The Weeknd")

    private class FakeLookup(
        val followed: Map<String, YoinMusicLink?> = emptyMap(),
        val metadata: MusicLinkMetadata? = null,
    ) : MusicLinkLookup {
        val resolved = mutableListOf<String>()
        override suspend fun resolve(link: YoinMusicLink): YoinMusicLink? {
            if (!link.needsRedirectResolution) return link
            resolved += link.url
            return followed[link.url]
        }

        override suspend fun metadata(link: YoinMusicLink): MusicLinkMetadata? = metadata
    }

    private fun profile(id: String, provider: String) = Profile(id, provider, "$provider $id", "{}", createdAt = 0)

    private fun TestScope.coordinator(lookup: MusicLinkLookup, profiles: List<Profile>, active: String? = profiles.firstOrNull()?.id) =
        OpenInCoordinator(
            scope = backgroundScope,
            lookup = lookup,
            profiles = { profiles },
            activeProfileId = { active },
        )

    @Test
    fun should_showRichHitPrompt_when_activeAccountMatchesLinkService() = runTest(UnconfinedTestDispatcher()) {
        val openIn = coordinator(FakeLookup(metadata = metadata), listOf(profile("sp", MediaId.PROVIDER_SPOTIFY)))

        assertTrue(openIn.offerClipboard(spotifyLink))
        advanceUntilIdle()

        val prompt = openIn.prompt.value!!
        assertEquals(OpenInTarget.Hit("sp", "spotify sp", MediaId.PROVIDER_SPOTIFY), prompt.target)
        assertEquals(metadata, prompt.metadata)
        assertTrue(prompt.listens)
        assertEquals(1, prompt.accounts.size)
        assertTrue(prompt.accounts.single().isCurrent)
        assertTrue(prompt.accounts.single().directOpen)
    }

    @Test
    fun should_defaultToCurrentAccount_and_listAllProfilesInPrompt_when_multipleProfilesExist() = runTest(UnconfinedTestDispatcher()) {
        val nav = profile("nav", MediaId.PROVIDER_SUBSONIC)
        val sp = profile("sp", MediaId.PROVIDER_SPOTIFY)
        val openIn = coordinator(FakeLookup(metadata = metadata), listOf(nav, sp), active = "nav")

        openIn.offerClipboard(spotifyLink)
        advanceUntilIdle()

        val prompt = openIn.prompt.value!!
        assertEquals(OpenInTarget.Found("nav", "subsonic nav", MediaId.PROVIDER_SUBSONIC), prompt.target)
        assertEquals(listOf("nav", "sp"), prompt.accounts.map { it.profileId })
        assertEquals(listOf(true, false), prompt.accounts.map { it.isCurrent })
        assertEquals(listOf(false, true), prompt.accounts.map { it.directOpen })
    }

    @Test
    fun should_offerNothing_when_thereIsNoAccountYet() = runTest(UnconfinedTestDispatcher()) {
        val openIn = coordinator(FakeLookup(), emptyList())

        assertFalse(openIn.offerClipboard(spotifyLink))
        assertNull(openIn.prompt.value)
    }

    @Test
    fun should_followShortLink_when_promptIsFilled() = runTest(UnconfinedTestDispatcher()) {
        val lookup = FakeLookup(followed = mapOf(shortLink.url to spotifyLink), metadata = metadata)
        val openIn = coordinator(lookup, listOf(profile("sp", MediaId.PROVIDER_SPOTIFY)))

        openIn.offerClipboard(shortLink)
        advanceUntilIdle()

        assertEquals(spotifyLink, openIn.prompt.value?.link)
        assertTrue(openIn.prompt.value!!.resolved)
    }

    @Test
    fun should_requestHitOpen_when_hitPromptIsAccepted() = runTest(UnconfinedTestDispatcher()) {
        val openIn = coordinator(FakeLookup(metadata = metadata), listOf(profile("sp", MediaId.PROVIDER_SPOTIFY)))
        openIn.offerClipboard(spotifyLink)
        advanceUntilIdle()

        openIn.requests.test {
            openIn.accept()
            assertEquals(
                OpenInRequest.OpenHit(spotifyLink, OpenInTarget.Hit("sp", "spotify sp", MediaId.PROVIDER_SPOTIFY)),
                awaitItem(),
            )
        }
        assertNull(openIn.prompt.value)
    }

    @Test
    fun should_searchTargetOnChosenProfile_when_acceptProfileSwitchesAccount() = runTest(UnconfinedTestDispatcher()) {
        val profiles = listOf(profile("sp", MediaId.PROVIDER_SPOTIFY), profile("nav", MediaId.PROVIDER_SUBSONIC))
        val openIn = coordinator(FakeLookup(metadata = metadata), profiles, active = "sp")
        openIn.offerClipboard(spotifyLink)
        advanceUntilIdle()

        openIn.requests.test {
            openIn.acceptProfile("nav")
            assertEquals(
                OpenInRequest.SearchTarget(
                    OpenInTarget.Found("nav", "subsonic nav", MediaId.PROVIDER_SUBSONIC),
                    "Blinding Lights The Weeknd",
                    metadata,
                ),
                awaitItem(),
            )
        }
    }

    @Test
    fun should_requestHitOnChosenProfile_when_acceptProfilePicksMatchingAccount() = runTest(UnconfinedTestDispatcher()) {
        val profiles = listOf(profile("nav", MediaId.PROVIDER_SUBSONIC), profile("sp", MediaId.PROVIDER_SPOTIFY))
        val openIn = coordinator(FakeLookup(metadata = metadata), profiles, active = "nav")
        openIn.offerClipboard(spotifyLink)
        advanceUntilIdle()

        openIn.requests.test {
            openIn.acceptProfile("sp")
            assertEquals(
                OpenInRequest.OpenHit(spotifyLink, OpenInTarget.Hit("sp", "spotify sp", MediaId.PROVIDER_SPOTIFY)),
                awaitItem(),
            )
        }
    }

    @Test
    fun should_searchTargetNotPlayback_when_foundPromptIsAccepted() = runTest(UnconfinedTestDispatcher()) {
        val openIn = coordinator(FakeLookup(metadata = metadata), listOf(profile("nav", MediaId.PROVIDER_SUBSONIC)))
        openIn.offerClipboard(spotifyLink)
        advanceUntilIdle()

        openIn.requests.test {
            openIn.accept()
            assertEquals(
                OpenInRequest.SearchTarget(
                    OpenInTarget.Found("nav", "subsonic nav", MediaId.PROVIDER_SUBSONIC),
                    "Blinding Lights The Weeknd",
                    metadata,
                ),
                awaitItem(),
            )
        }
    }

    @Test
    fun should_searchCatalog_when_crossServiceLinkAcceptedOnSpotifyOrAppleMusic() = runTest(UnconfinedTestDispatcher()) {
        val tidal = YoinMusicLinkParser.parse("https://tidal.com/browse/track/251380837")!!
        val openIn = coordinator(FakeLookup(metadata = metadata), listOf(profile("sp", MediaId.PROVIDER_SPOTIFY)))
        openIn.offerClipboard(tidal)
        advanceUntilIdle()

        openIn.requests.test {
            openIn.accept()
            assertEquals(
                OpenInRequest.SearchTarget(
                    OpenInTarget.Found("sp", "spotify sp", MediaId.PROVIDER_SPOTIFY),
                    "Blinding Lights The Weeknd",
                    metadata,
                ),
                awaitItem(),
            )
        }
    }

    @Test
    fun should_fallBackToUrlSlug_when_metadataIsMissingOnAccept() = runTest(UnconfinedTestDispatcher()) {
        val qobuz = YoinMusicLinkParser.parse("https://open.qobuz.com/album/after-hours/0060250883329")!!
        val openIn = coordinator(FakeLookup(metadata = null), listOf(profile("am", MediaId.PROVIDER_APPLE_MUSIC)))
        openIn.offerClipboard(qobuz)
        advanceUntilIdle()

        openIn.requests.test {
            openIn.accept()
            assertEquals(
                OpenInRequest.SearchTarget(
                    OpenInTarget.Found("am", "applemusic am", MediaId.PROVIDER_APPLE_MUSIC),
                    "after hours",
                ),
                awaitItem(),
            )
        }
    }

    @Test
    fun should_clearPrompt_when_dismissed() = runTest(UnconfinedTestDispatcher()) {
        val openIn = coordinator(FakeLookup(), listOf(profile("sp", MediaId.PROVIDER_SPOTIFY)))
        openIn.offerClipboard(spotifyLink)

        openIn.dismiss()

        assertNull(openIn.prompt.value)
    }

    @Test
    fun should_openAtOnceWithoutTheCard_when_theShareSheetAsksToOpenInYoin() = runTest(UnconfinedTestDispatcher()) {
        val openIn = coordinator(FakeLookup(metadata = metadata), listOf(profile("sp", MediaId.PROVIDER_SPOTIFY)))
        val playlist = YoinMusicLinkParser.parse("https://open.spotify.com/playlist/37i9dQZF1DXdbXrPNafg9d")!!

        openIn.requests.test {
            assertEquals(
                OpenInWay.Hit(OpenInTarget.Hit("sp", "spotify sp", MediaId.PROVIDER_SPOTIFY)),
                openIn.openKeptUrl(playlist.canonicalUrl),
            )
            assertEquals(OpenInRequest.OpenHit(playlist, OpenInTarget.Hit("sp", "spotify sp", MediaId.PROVIDER_SPOTIFY)), awaitItem())
            assertNull(openIn.prompt.value)

            // Text with no link: Library search, as the old share target did.
            openIn.openShared("  a band I heard  ")
            assertEquals(OpenInRequest.SearchLibrary("a band I heard"), awaitItem())
        }
    }

    @Test
    fun should_showPromptCardWithAccounts_when_sharedLinkMatchesActiveAccount() = runTest(UnconfinedTestDispatcher()) {
        val profiles = listOf(profile("nav", MediaId.PROVIDER_SUBSONIC), profile("am", MediaId.PROVIDER_APPLE_MUSIC))
        val openIn = coordinator(FakeLookup(metadata = metadata), profiles, active = "am")
        val apple = YoinMusicLinkParser.parse("https://music.apple.com/us/album/after-hours/1499378108")!!

        openIn.requests.test {
            openIn.offerShared("After Hours on Apple Music ${apple.url}")
            advanceUntilIdle()

            val prompt = openIn.prompt.value!!
            assertTrue(prompt.fromShare)
            assertEquals(OpenInTarget.Hit("am", "applemusic am", MediaId.PROVIDER_APPLE_MUSIC), prompt.target)
            assertEquals(listOf("am", "nav"), prompt.accounts.map { it.profileId })
            expectNoEvents()

            openIn.accept()
            assertEquals(
                OpenInRequest.OpenHit(apple, OpenInTarget.Hit("am", "applemusic am", MediaId.PROVIDER_APPLE_MUSIC)),
                awaitItem(),
            )
        }
    }

    @Test
    fun should_switchAccountFromSharedLinkCard_when_anotherProfileIsPicked() = runTest(UnconfinedTestDispatcher()) {
        val profiles = listOf(profile("nav", MediaId.PROVIDER_SUBSONIC), profile("sp", MediaId.PROVIDER_SPOTIFY))
        val openIn = coordinator(FakeLookup(metadata = metadata), profiles, active = "nav")

        openIn.requests.test {
            openIn.offerShared("https://open.spotify.com/track/0VjIjW4GlUZAMYd2vXMi3b?si=1")
            advanceUntilIdle()

            val prompt = openIn.prompt.value!!
            assertTrue(prompt.fromShare)
            assertEquals(OpenInTarget.Found("nav", "subsonic nav", MediaId.PROVIDER_SUBSONIC), prompt.target)

            openIn.acceptProfile("sp")
            assertEquals(
                OpenInRequest.OpenHit(
                    spotifyLink.copy(url = "https://open.spotify.com/track/0VjIjW4GlUZAMYd2vXMi3b?si=1"),
                    OpenInTarget.Hit("sp", "spotify sp", MediaId.PROVIDER_SPOTIFY),
                ),
                awaitItem(),
            )
        }
    }

    @Test
    fun should_notFallbackSilently_when_acceptProfileTargetsRemovedAccount() = runTest(UnconfinedTestDispatcher()) {
        var currentProfiles = listOf(profile("nav", MediaId.PROVIDER_SUBSONIC), profile("sp", MediaId.PROVIDER_SPOTIFY))
        val openIn = OpenInCoordinator(
            scope = backgroundScope,
            lookup = FakeLookup(metadata = metadata),
            profiles = { currentProfiles },
            activeProfileId = { "nav" },
        )
        openIn.offerClipboard(spotifyLink)
        advanceUntilIdle()

        currentProfiles = listOf(profile("nav", MediaId.PROVIDER_SUBSONIC))
        openIn.requests.test {
            openIn.acceptProfile("sp")
            advanceUntilIdle()
            expectNoEvents()
        }
    }

    @Test
    fun should_searchLibrary_when_sharedTextHasNoMusicLink() = runTest(UnconfinedTestDispatcher()) {
        val openIn = coordinator(FakeLookup(), listOf(profile("nav", MediaId.PROVIDER_SUBSONIC)))

        openIn.requests.test {
            openIn.offerShared("  Blinding Lights\n The Weeknd ")
            assertEquals(OpenInRequest.SearchLibrary("Blinding Lights The Weeknd"), awaitItem())
        }
    }

    @Test
    fun should_searchTheRestOfTheText_when_sharedShortLinkLeadsNowhere() = runTest(UnconfinedTestDispatcher()) {
        val openIn = coordinator(FakeLookup(), listOf(profile("sp", MediaId.PROVIDER_SPOTIFY)))

        openIn.requests.test {
            openIn.offerShared("Mr. Brightside https://spotify.link/ZbMi8QkTZDb")
            assertEquals(OpenInRequest.SearchLibrary("Mr. Brightside"), awaitItem())
        }
    }

    @Test
    fun should_reuseInFlightMetadataLookup_when_acceptedBeforeFillCompletes() = runTest(UnconfinedTestDispatcher()) {
        val gate = kotlinx.coroutines.CompletableDeferred<MusicLinkMetadata?>()
        var metadataCalls = 0
        val slowLookup = object : MusicLinkLookup {
            override suspend fun resolve(link: YoinMusicLink) = link
            override suspend fun metadata(link: YoinMusicLink): MusicLinkMetadata? {
                metadataCalls += 1
                return gate.await()
            }
        }
        val openIn = coordinator(slowLookup, listOf(profile("sp", MediaId.PROVIDER_SPOTIFY)))
        val tidal = YoinMusicLinkParser.parse("https://tidal.com/browse/track/251380837")!!
        openIn.offerClipboard(tidal)

        openIn.requests.test {
            openIn.accept()
            gate.complete(metadata)
            assertEquals(
                OpenInRequest.SearchTarget(
                    OpenInTarget.Found("sp", "spotify sp", MediaId.PROVIDER_SPOTIFY),
                    "Blinding Lights The Weeknd",
                    metadata,
                ),
                awaitItem(),
            )
        }
        assertEquals(1, metadataCalls)
    }

    @Test
    fun should_carryUnresolvedLink_when_foundLinkHasNoMetadataOrSlug() = runTest(UnconfinedTestDispatcher()) {
        val amazon = YoinMusicLinkParser.parse("https://music.amazon.co.jp/albums/B0BQ8G6Q1Z")!!
        val openIn = coordinator(FakeLookup(), listOf(profile("am", MediaId.PROVIDER_APPLE_MUSIC)))

        openIn.offerShared(amazon.url)
        advanceUntilIdle()

        openIn.requests.test {
            openIn.accept()
            assertEquals(
                OpenInRequest.SearchTarget(
                    target = OpenInTarget.Found("am", "applemusic am", MediaId.PROVIDER_APPLE_MUSIC),
                    query = "",
                    metadata = null,
                    unresolvedLink = amazon,
                ),
                awaitItem(),
            )
        }
    }

    @Test
    fun should_leaveALinkAloneAndSearchTheRest_when_itsServiceIsTurnedOff() = runTest(UnconfinedTestDispatcher()) {
        val openIn = OpenInCoordinator(
            scope = backgroundScope,
            lookup = FakeLookup(metadata = metadata),
            profiles = { listOf(profile("sp", MediaId.PROVIDER_SPOTIFY)) },
            activeProfileId = { "sp" },
            serviceEnabled = { it != YoinMusicLinkService.Spotify },
        )

        openIn.requests.test {
            openIn.offerShared("Blinding Lights ${spotifyLink.url}")
            assertEquals(OpenInRequest.SearchLibrary("Blinding Lights"), awaitItem())
        }
        assertNull(openIn.prompt.value)
    }

    // ── Playlists and artists: never searched by their name (owner 2026-12-08) ─────────────────────────────

    private val spotifyPlaylist = YoinMusicLinkParser.parse("https://open.spotify.com/playlist/37i9dQZF1DXdbXrPNafg9d")!!
    private val spotifyArtist = YoinMusicLinkParser.parse("https://open.spotify.com/artist/1Xyo4u8uXC1ZmMpatF05PJ")!!
    private val netEasePlaylist = YoinMusicLinkParser.parse("https://music.163.com/playlist?id=19723756")!!

    @Test
    fun should_openThePlaylistOnItsServicesAccount_when_anotherAccountIsInUse() = runTest(UnconfinedTestDispatcher()) {
        val profiles = listOf(profile("nav", MediaId.PROVIDER_SUBSONIC), profile("sp", MediaId.PROVIDER_SPOTIFY))
        val openIn = coordinator(FakeLookup(metadata = metadata), profiles, active = "nav")

        openIn.requests.test {
            val way = openIn.openKept(spotifyPlaylist)
            val hit = OpenInTarget.Hit("sp", "spotify sp", MediaId.PROVIDER_SPOTIFY)
            assertEquals(OpenInWay.Hit(hit), way)
            assertEquals(OpenInRequest.OpenHit(spotifyPlaylist, hit), awaitItem())
        }
    }

    @Test
    fun should_leaveTheLinkToTheCaller_when_noAccountOpensThePlaylistOrArtist() = runTest(UnconfinedTestDispatcher()) {
        val openIn = coordinator(FakeLookup(metadata = metadata), listOf(profile("nav", MediaId.PROVIDER_SUBSONIC)))

        openIn.requests.test {
            assertEquals(OpenInWay.External(spotifyPlaylist.canonicalUrl), openIn.openKept(spotifyPlaylist))
            assertEquals(OpenInWay.External(spotifyArtist.canonicalUrl), openIn.openKept(spotifyArtist))
            assertEquals(OpenInWay.SharedPlaylist, openIn.openKept(netEasePlaylist))
            advanceUntilIdle()
            // Nothing searched.
            expectNoEvents()
        }
    }

    @Test
    fun should_stillSearchASong_when_keptFromAnotherService() = runTest(UnconfinedTestDispatcher()) {
        val openIn = coordinator(FakeLookup(metadata = metadata), listOf(profile("nav", MediaId.PROVIDER_SUBSONIC)))

        openIn.requests.test {
            assertEquals(OpenInWay.Routed, openIn.openKept(spotifyLink))
            assertEquals(
                OpenInRequest.SearchTarget(OpenInTarget.Found("nav", "subsonic nav", MediaId.PROVIDER_SUBSONIC), "Blinding Lights The Weeknd", metadata),
                awaitItem(),
            )
        }
    }

    @Test
    fun should_followAShortLinkFirst_when_itIsKept() = runTest(UnconfinedTestDispatcher()) {
        val lookup = FakeLookup(followed = mapOf(shortLink.url to spotifyPlaylist))
        val openIn = coordinator(lookup, listOf(profile("nav", MediaId.PROVIDER_SUBSONIC)))

        assertEquals(OpenInWay.External(spotifyPlaylist.canonicalUrl), openIn.openKept(shortLink))
    }

    @Test
    fun should_openTheLinkOutsideYoin_when_theCardsPlaylistHasNoAccount() = runTest(UnconfinedTestDispatcher()) {
        val openIn = coordinator(FakeLookup(metadata = metadata), listOf(profile("nav", MediaId.PROVIDER_SUBSONIC)))
        openIn.offerClipboard(spotifyPlaylist)
        advanceUntilIdle()

        openIn.requests.test {
            openIn.accept()
            assertEquals(OpenInRequest.OpenExternal(spotifyPlaylist.canonicalUrl), awaitItem())
        }
    }

    @Test
    fun should_openTheInboxPlaylistPage_when_theCardsNetEasePlaylistHasNoAccount() = runTest(UnconfinedTestDispatcher()) {
        val openIn = coordinator(FakeLookup(metadata = metadata), listOf(profile("sp", MediaId.PROVIDER_SPOTIFY)))
        openIn.offerClipboard(netEasePlaylist)
        advanceUntilIdle()

        openIn.requests.test {
            openIn.accept()
            assertEquals(OpenInRequest.OpenSharedPlaylist(netEasePlaylist), awaitItem())
        }
    }

    @Test
    fun should_openTheCardsArtistOnItsServicesAccount_when_anotherIsInUse() = runTest(UnconfinedTestDispatcher()) {
        val profiles = listOf(profile("nav", MediaId.PROVIDER_SUBSONIC), profile("sp", MediaId.PROVIDER_SPOTIFY))
        val openIn = coordinator(FakeLookup(metadata = metadata), profiles, active = "nav")
        openIn.offerClipboard(spotifyArtist)
        advanceUntilIdle()

        openIn.requests.test {
            openIn.accept()
            assertEquals(
                OpenInRequest.OpenHit(spotifyArtist, OpenInTarget.Hit("sp", "spotify sp", MediaId.PROVIDER_SPOTIFY)),
                awaitItem(),
            )
        }
    }
}
