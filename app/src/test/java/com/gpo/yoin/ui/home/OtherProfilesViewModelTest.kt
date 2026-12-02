package com.gpo.yoin.ui.home

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import com.gpo.yoin.data.local.ActivityEventDao
import com.gpo.yoin.data.local.OtherProfilePlayAggregate
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.profile.ProfileCredentials
import com.gpo.yoin.data.profile.ProfileManager
import com.gpo.yoin.data.profile.ProviderKind
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.source.spotify.SpotifyElsewhere
import com.gpo.yoin.player.PlaybackManager
import com.gpo.yoin.testutil.FakeMusicSource
import com.gpo.yoin.testutil.MainDispatcherRule
import com.gpo.yoin.testutil.testAlbum
import com.gpo.yoin.testutil.testPlaylist
import com.gpo.yoin.testutil.testProfile
import com.gpo.yoin.testutil.testTrack
import com.gpo.yoin.ui.settings.ProfileCard
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class OtherProfilesViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(StandardTestDispatcher())

    private lateinit var context: Context
    private lateinit var noticeStore: OtherProfilesNoticeStore

    private val subProfile = testProfile(id = "p-sub", provider = MediaId.PROVIDER_SUBSONIC, displayName = "Navidrome")
    private val spotProfile = testProfile(id = "p-sp", provider = MediaId.PROVIDER_SPOTIFY, displayName = "Spotify")

    private val cardsFlow = MutableStateFlow(
        listOf(
            ProfileCard("p-active", "Apple", null, ProviderKind.APPLE_MUSIC, isActive = true),
            ProfileCard("p-sub", "Navidrome", "music.example", ProviderKind.SUBSONIC, isActive = false, title = "alice"),
            ProfileCard("p-sp", "Spotify", null, ProviderKind.SPOTIFY, isActive = false, title = "Mika"),
        ),
    )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("home_other_profiles", Context.MODE_PRIVATE).edit().clear().commit()
        noticeStore = OtherProfilesNoticeStore(context)
    }

    @After
    fun tearDown() {
        context.getSharedPreferences("home_other_profiles", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun should_peekSpotifyElsewhereDeduplicateInFlightAndDismiss_when_invoked() = runTest {
        val peekGate = CompletableDeferred<SpotifyElsewhere?>()
        var peekCalls = 0
        val elsewhere = SpotifyElsewhere(
            profileId = "p-sp",
            trackTitle = "Everything In Its Right Place",
            artistName = "Radiohead",
            coverUrl = "https://i.scdn.co/kid-a.jpg",
            isPlaying = true,
        )
        val activeProfileId = MutableStateFlow<String?>("p-active")
        val profiles = mockk<ProfileManager>(relaxed = true) {
            every { this@mockk.activeProfileId } returns activeProfileId
            every { activeSource } returns MutableStateFlow(null)
            every { profiles } returns MutableStateFlow(listOf(subProfile, spotProfile))
            coEvery { peekSpotifyElsewhere() } coAnswers {
                peekCalls++
                peekGate.await()
            }
        }
        val dao = mockk<ActivityEventDao>(relaxed = true) {
            every { observeOtherProfilesMostPlayed(any(), any()) } returns MutableStateFlow(emptyList())
        }
        val viewModel = OtherProfilesViewModel(
            activityEvents = dao,
            profiles = profiles,
            profileCards = cardsFlow,
            playback = mockk(relaxed = true),
            repository = mockk(relaxed = true),
            noticeStore = noticeStore,
            clock = { 100_000L },
            ioDispatcher = mainDispatcherRule.dispatcher,
        )

        viewModel.spotifyElsewhere.test {
            assertNull(awaitItem())

            viewModel.peekSpotifyElsewhere()
            runCurrent()
            // Second peek while first is active is ignored.
            viewModel.peekSpotifyElsewhere()
            runCurrent()
            assertEquals(1, peekCalls)

            peekGate.complete(elsewhere)
            assertEquals(elsewhere, awaitItem())

            viewModel.dismissSpotifyElsewhere()
            assertNull(awaitItem())
        }
    }

    @Test
    fun should_cancelInFlightPeekAndClearElsewhere_when_activeProfileSwitches() = runTest {
        val peekGate = CompletableDeferred<SpotifyElsewhere?>()
        val activeProfileId = MutableStateFlow<String?>("p-active")
        val profiles = mockk<ProfileManager>(relaxed = true) {
            every { this@mockk.activeProfileId } returns activeProfileId
            every { activeSource } returns MutableStateFlow(null)
            every { profiles } returns MutableStateFlow(listOf(subProfile, spotProfile))
            coEvery { peekSpotifyElsewhere() } coAnswers { peekGate.await() }
        }
        val dao = mockk<ActivityEventDao>(relaxed = true) {
            every { observeOtherProfilesMostPlayed(any(), any()) } returns MutableStateFlow(emptyList())
        }
        val viewModel = OtherProfilesViewModel(
            activityEvents = dao,
            profiles = profiles,
            profileCards = cardsFlow,
            playback = mockk(relaxed = true),
            repository = mockk(relaxed = true),
            noticeStore = noticeStore,
            clock = { 100_000L },
            ioDispatcher = mainDispatcherRule.dispatcher,
        )
        runCurrent()

        viewModel.peekSpotifyElsewhere()
        runCurrent()

        // Switching accounts cancels the peek and drops any late reply.
        activeProfileId.value = "p-sub"
        runCurrent()
        peekGate.complete(
            SpotifyElsewhere("p-sp", "Stale Track", "Artist", null, isPlaying = true),
        )
        advanceUntilIdle()

        assertNull(viewModel.spotifyElsewhere.value)
    }

    @Test
    fun should_resolveSubsonicAndUrlCoversAndEmitEmptyWhenNoActiveProfile_when_collectingItems() = runTest {
        val rows = listOf(
            OtherProfilePlayAggregate(
                profileId = "p-sub",
                provider = MediaId.PROVIDER_SUBSONIC,
                entityType = "ALBUM",
                entityId = "al-1",
                title = "Sub Album",
                subtitle = "Sub Artist",
                coverArtId = "cov-77",
                playCount = 12,
                lastAt = 50_000L,
            ),
            OtherProfilePlayAggregate(
                profileId = "p-sp",
                provider = MediaId.PROVIDER_SPOTIFY,
                entityType = "PLAYLIST",
                entityId = "spotify:pl-9",
                title = "Spot Mix",
                subtitle = "Mika",
                coverArtId = "https://i.scdn.co/pl-9.jpg",
                playCount = 8,
                lastAt = 40_000L,
            ),
        )
        val activeProfileId = MutableStateFlow<String?>("p-active")
        val profiles = mockk<ProfileManager>(relaxed = true) {
            every { this@mockk.activeProfileId } returns activeProfileId
            every { activeSource } returns MutableStateFlow(null)
            every { profiles } returns MutableStateFlow(listOf(subProfile, spotProfile))
            every { decodeCredentials(subProfile) } returns ProfileCredentials.Subsonic(
                serverUrl = "https://music.example",
                username = "alice",
                password = "pw",
            )
        }
        val dao = mockk<ActivityEventDao>(relaxed = true) {
            every { observeOtherProfilesMostPlayed(eq("p-active"), any()) } returns MutableStateFlow(rows)
        }
        val viewModel = OtherProfilesViewModel(
            activityEvents = dao,
            profiles = profiles,
            profileCards = cardsFlow,
            playback = mockk(relaxed = true),
            repository = mockk(relaxed = true),
            noticeStore = noticeStore,
            clock = { 100_000L },
            ioDispatcher = mainDispatcherRule.dispatcher,
        )

        viewModel.items.test {
            assertEquals(emptyList<OtherProfileItem>(), awaitItem())

            val items = awaitItem()
            assertEquals(2, items.size)
            val subItem = items.first { it.profileId == "p-sub" }
            val subCoverUrl = subItem.coverUrl
            assertNotNull(subCoverUrl)
            assertTrue(subCoverUrl!!.startsWith("https://music.example/rest/getCoverArt"))
            assertTrue(subCoverUrl.contains("id=cov-77"))

            val spotItem = items.first { it.profileId == "p-sp" }
            assertEquals("https://i.scdn.co/pl-9.jpg", spotItem.coverUrl)

            activeProfileId.value = null
            assertEquals(emptyList<OtherProfileItem>(), awaitItem())
        }
    }

    @Test
    fun should_persistNoticeAndGuardPlayByActiveProfileAndProvider_when_userInteracts() = runTest {
        val activeProfileId = MutableStateFlow<String?>("p-sub")
        val subSource = FakeMusicSource(id = MediaId.PROVIDER_SUBSONIC, profileId = "p-sub")
        val activeSource = MutableStateFlow<MusicSource?>(subSource)
        val profiles = mockk<ProfileManager>(relaxed = true) {
            every { this@mockk.activeProfileId } returns activeProfileId
            every { this@mockk.activeSource } returns activeSource
            every { profiles } returns MutableStateFlow(listOf(subProfile, spotProfile))
        }
        val albumTracks = listOf(testTrack(id = MediaId.subsonic("t1")))
        val playlistTracks = listOf(testTrack(id = MediaId.subsonic("t2")))
        val repository = mockk<YoinRepository>(relaxed = true) {
            coEvery { getAlbum(MediaId.subsonic("al-1")) } returns testAlbum(
                id = MediaId.subsonic("al-1"),
                tracks = albumTracks,
            )
            coEvery { getPlaylist(MediaId.subsonic("pl-1")) } returns testPlaylist(
                id = MediaId.subsonic("pl-1"),
                tracks = playlistTracks,
            )
        }
        val loaderSlot = slot<suspend () -> List<com.gpo.yoin.data.model.Track>>()
        val playback = mockk<PlaybackManager>(relaxed = true) {
            every {
                playWhenLoaded(
                    source = any(),
                    activityContext = any(),
                    explicitStart = any(),
                    load = capture(loaderSlot),
                )
            } returns Unit
        }
        val dao = mockk<ActivityEventDao>(relaxed = true) {
            every { observeOtherProfilesMostPlayed(any(), any()) } returns MutableStateFlow(emptyList())
        }

        val viewModel = OtherProfilesViewModel(
            activityEvents = dao,
            profiles = profiles,
            profileCards = cardsFlow,
            playback = playback,
            repository = repository,
            noticeStore = noticeStore,
            ioDispatcher = mainDispatcherRule.dispatcher,
        )

        assertFalse(viewModel.noticeSeen.value)
        viewModel.markNoticeSeen()
        assertTrue(viewModel.noticeSeen.value)
        assertTrue(noticeStore.seen)

        // Mismatched profile is ignored.
        val wrongProfileItem = OtherProfileItem(
            profileId = "p-sp",
            profileName = "Spotify",
            kind = OtherProfileItem.Kind.Album,
            provider = MediaId.PROVIDER_SPOTIFY,
            rawId = "al-x",
            title = "Other",
            subtitle = "Artist",
            coverKey = null,
            coverUrl = null,
        )
        viewModel.play(wrongProfileItem)
        advanceUntilIdle()
        verify(exactly = 0) { playback.playWhenLoaded(any(), any(), any(), any()) }

        // Matching profile + provider dispatches Album playback and loads album tracks.
        val albumItem = OtherProfileItem(
            profileId = "p-sub",
            profileName = "Navidrome",
            kind = OtherProfileItem.Kind.Album,
            provider = MediaId.PROVIDER_SUBSONIC,
            rawId = "al-1",
            title = "My Album",
            subtitle = "Artist",
            coverKey = "cov-1",
            coverUrl = null,
        )
        viewModel.play(albumItem)
        advanceUntilIdle()
        verify(exactly = 1) {
            playback.playWhenLoaded(
                source = subSource,
                activityContext = ActivityContext.Album(
                    albumId = "al-1",
                    albumName = "My Album",
                    artistName = "Artist",
                    coverArtId = "cov-1",
                ),
                explicitStart = false,
                load = any(),
            )
        }
        assertEquals(albumTracks, loaderSlot.captured.invoke())

        // Playlist kind dispatches Playlist context.
        val playlistItem = albumItem.copy(kind = OtherProfileItem.Kind.Playlist, rawId = "pl-1", title = "My Mix")
        viewModel.play(playlistItem)
        advanceUntilIdle()
        verify(exactly = 1) {
            playback.playWhenLoaded(
                source = subSource,
                activityContext = ActivityContext.Playlist(
                    playlistId = "pl-1",
                    playlistName = "My Mix",
                    coverArtId = "cov-1",
                ),
                explicitStart = false,
                load = any(),
            )
        }
        assertEquals(playlistTracks, loaderSlot.captured.invoke())
    }
}
