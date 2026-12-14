package com.gpo.yoin.ui.home

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.profile.ProfileManager
import com.gpo.yoin.data.source.MadeForYouSource
import com.gpo.yoin.data.source.MusicSource
import com.gpo.yoin.data.source.spotify.MadeForYouKind
import com.gpo.yoin.data.source.spotify.MadeForYouPlaylist
import com.gpo.yoin.data.source.spotify.SpotifyContentBridge
import com.gpo.yoin.data.source.spotify.SpotifyContentBrowser
import com.gpo.yoin.data.source.spotify.SpotifyContentItem
import com.gpo.yoin.data.source.spotify.SpotifyContentPage
import com.gpo.yoin.data.source.spotify.SpotifyPlayingContext
import com.gpo.yoin.testutil.FakeMusicSource
import com.gpo.yoin.testutil.MainDispatcherRule
import io.mockk.every
import io.mockk.mockk
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class MadeForYouViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(StandardTestDispatcher())

    private lateinit var context: Context
    private lateinit var store: MadeForYouStore

    private class FakeAppleMadeForYouSource(
        profileId: String,
        private val fetch: suspend () -> List<MadeForYouPlaylist>,
    ) : FakeMusicSource(id = MediaId.PROVIDER_APPLE_MUSIC, profileId = profileId), MadeForYouSource {
        override suspend fun madeForYou(): List<MadeForYouPlaylist> = fetch()
    }

    private fun appleMix(id: String, title: String) = MadeForYouPlaylist(
        rawId = id,
        title = title,
        subtitle = "Personalized",
        imageUrl = "https://img.example/$id.jpg",
        kind = MadeForYouKind.AppleMix,
        provider = MediaId.PROVIDER_APPLE_MUSIC,
    )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("home_made_for_you", Context.MODE_PRIVATE).edit().clear().commit()
        store = MadeForYouStore(context)
        SpotifyContentBridge.resetForTest()
    }

    @After
    fun tearDown() {
        SpotifyContentBridge.resetForTest()
        context.getSharedPreferences("home_made_for_you", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun should_retryWithBackoffSchedule0_5_10_20_30s_when_readsFailThenSucceed() = runTest {
        val attemptsAt = mutableListOf<Long>()
        val expected = listOf(appleMix("pl.pm-1", "Favorites Mix"))
        var remainingFailures = 3
        val source = FakeAppleMadeForYouSource("p-am") {
            attemptsAt += testScheduler.currentTime
            if (remainingFailures-- > 0) throw IOException("cold start timeout")
            expected
        }
        val activeProfileId = MutableStateFlow<String?>("p-am")
        val activeSource = MutableStateFlow<MusicSource?>(source)
        val profiles = mockk<ProfileManager>(relaxed = true) {
            every { this@mockk.activeProfileId } returns activeProfileId
            every { this@mockk.activeSource } returns activeSource
        }

        val viewModel = MadeForYouViewModel(
            profiles = profiles,
            store = store,
            elapsedRealtimeMs = { testScheduler.currentTime + 1_000L },
            ioDispatcher = mainDispatcherRule.dispatcher,
        )

        viewModel.items.test {
            assertEquals(emptyList<MadeForYouPlaylist>(), awaitItem())

            // Attempt 1 at 0ms fails.
            runCurrent()
            assertEquals(listOf(0L), attemptsAt)

            // Attempt 2 waits 5s.
            advanceTimeBy(4_999L)
            runCurrent()
            assertEquals(1, attemptsAt.size)
            advanceTimeBy(1L)
            runCurrent()
            assertEquals(listOf(0L, 5_000L), attemptsAt)

            // Attempt 3 waits 10s (total 15s).
            advanceTimeBy(10_000L)
            runCurrent()
            assertEquals(listOf(0L, 5_000L, 15_000L), attemptsAt)

            // Attempt 4 waits 20s (total 35s) and succeeds.
            advanceTimeBy(20_000L)
            assertEquals(expected, awaitItem())
            assertEquals(listOf(0L, 5_000L, 15_000L, 35_000L), attemptsAt)
        }
        assertEquals(expected, store.load("p-am"))
    }

    @Test
    fun should_stopAfterFiveRetries_when_everyAttemptFails() = runTest {
        val attemptsAt = mutableListOf<Long>()
        val source = FakeAppleMadeForYouSource("p-am") {
            attemptsAt += testScheduler.currentTime
            throw IOException("always offline")
        }
        val profiles = mockk<ProfileManager>(relaxed = true) {
            every { activeProfileId } returns MutableStateFlow("p-am")
            every { activeSource } returns MutableStateFlow(source)
        }

        val viewModel = MadeForYouViewModel(
            profiles = profiles,
            store = store,
            elapsedRealtimeMs = { testScheduler.currentTime + 1_000L },
            ioDispatcher = mainDispatcherRule.dispatcher,
        )

        advanceUntilIdle()
        // Delays: 0 + 5_000 + 10_000 + 20_000 + 30_000 = 65_000ms.
        assertEquals(listOf(0L, 5_000L, 15_000L, 35_000L, 65_000L), attemptsAt)
        assertTrue(viewModel.items.value.isEmpty())
    }

    @Test
    fun should_throttleOnHomeShownForTenMinutes_when_usingVirtualClock() = runTest {
        var nowMs = 1_000L
        var reads = 0
        val source = FakeAppleMadeForYouSource("p-am") {
            reads++
            listOf(appleMix("pl.pm-$reads", "Mix #$reads"))
        }
        val profiles = mockk<ProfileManager>(relaxed = true) {
            every { activeProfileId } returns MutableStateFlow("p-am")
            every { activeSource } returns MutableStateFlow(source)
        }

        val viewModel = MadeForYouViewModel(
            profiles = profiles,
            store = store,
            elapsedRealtimeMs = { nowMs },
            ioDispatcher = mainDispatcherRule.dispatcher,
        )
        advanceUntilIdle()
        assertEquals(1, reads)
        assertEquals("Mix #1", viewModel.items.value.single().title)

        // 9m 59.999s later: still throttled.
        nowMs += 10L * 60L * 1_000L - 1L
        viewModel.onHomeShown()
        advanceUntilIdle()
        assertEquals(1, reads)

        // Exactly 10m later: refreshes again.
        nowMs += 1L
        viewModel.onHomeShown()
        advanceUntilIdle()
        assertEquals(2, reads)
        assertEquals("Mix #2", viewModel.items.value.single().title)
    }

    @Test
    fun should_discardStaleProfileReadAndClearOnUnsupportedProvider_when_profileSwitchesMidFlight() = runTest {
        val staleGate = CompletableDeferred<List<MadeForYouPlaylist>>()
        val staleSource = FakeAppleMadeForYouSource("p-am-1") { staleGate.await() }
        val freshItems = listOf(appleMix("pl.pm-fresh", "Fresh Mix"))
        val freshSource = FakeAppleMadeForYouSource("p-am-2") { freshItems }
        val cachedForProfile2 = listOf(appleMix("pl.pm-cached", "Cached Mix"))
        store.save("p-am-2", cachedForProfile2)

        val activeProfileId = MutableStateFlow<String?>("p-am-1")
        val activeSource = MutableStateFlow<MusicSource?>(staleSource)
        val profiles = mockk<ProfileManager>(relaxed = true) {
            every { this@mockk.activeProfileId } returns activeProfileId
            every { this@mockk.activeSource } returns activeSource
        }

        val viewModel = MadeForYouViewModel(
            profiles = profiles,
            store = store,
            elapsedRealtimeMs = { 10_000L },
            ioDispatcher = mainDispatcherRule.dispatcher,
        )
        runCurrent()

        // Switch profile while p-am-1's read is suspended.
        activeProfileId.value = "p-am-2"
        activeSource.value = freshSource
        staleGate.complete(listOf(appleMix("pl.pm-stale", "Stale Mix")))
        advanceUntilIdle()

        assertEquals(freshItems, viewModel.items.value)
        assertTrue(store.load("p-am-1").isEmpty())
        assertEquals(freshItems, store.load("p-am-2"))

        // Switching to Subsonic (no Made For You support) clears the shelf.
        activeProfileId.value = "p-sub"
        activeSource.value = FakeMusicSource(id = MediaId.PROVIDER_SUBSONIC, profileId = "p-sub")
        advanceUntilIdle()
        assertTrue(viewModel.items.value.isEmpty())
    }

    @Test
    fun should_readSpotifyHubViaContentBridge_when_activeSourceIsSpotify() = runTest {
        SpotifyContentBridge.browser = SpotifyContentBrowser { _, _, _ ->
            Result.success(
                SpotifyContentPage(
                    items = listOf(
                        SpotifyContentItem(
                            uri = "spotify:playlist:37i9dQZF1E35abc",
                            title = "Daily Mix 1",
                            subtitle = "Radiohead, Blur",
                            imageUrl = "https://i.scdn.co/dm1",
                            playable = true,
                        ),
                    ),
                    total = 1,
                ),
            )
        }
        val profiles = mockk<ProfileManager>(relaxed = true) {
            every { activeProfileId } returns MutableStateFlow("p-sp")
            every { activeSource } returns MutableStateFlow(
                FakeMusicSource(id = MediaId.PROVIDER_SPOTIFY, profileId = "p-sp"),
            )
        }

        val viewModel = MadeForYouViewModel(
            profiles = profiles,
            store = store,
            elapsedRealtimeMs = { 5_000L },
            ioDispatcher = mainDispatcherRule.dispatcher,
        )
        advanceUntilIdle()

        assertEquals(1, viewModel.items.value.size)
        assertEquals(MadeForYouKind.DailyMix, viewModel.items.value.single().kind)
        assertEquals("Daily Mix 1", viewModel.items.value.single().title)
    }

    @Test
    fun should_roundTripSpotifyAndApplePlaylistsAndRecoverFromCorruptJson_when_usingMadeForYouStore() {
        val spotifyDaylist = MadeForYouPlaylist(
            rawId = "37i9dQZF1EP6YuccBxUcC1",
            title = "late night indie",
            subtitle = "dreamy tunes",
            imageUrl = "https://pickasso.spotifycdn.com/daylist.jpg",
            kind = MadeForYouKind.Daylist,
            provider = MediaId.PROVIDER_SPOTIFY,
        )
        val appleFavorites = MadeForYouPlaylist(
            rawId = "pl.pm-favorites",
            title = "Favorites Mix",
            subtitle = "Updated Tuesday",
            imageUrl = null,
            kind = MadeForYouKind.AppleMix,
            provider = MediaId.PROVIDER_APPLE_MUSIC,
        )

        store.save("p-mixed", listOf(spotifyDaylist, appleFavorites))
        assertEquals(listOf(spotifyDaylist, appleFavorites), store.load("p-mixed"))
        assertEquals("daylist", spotifyDaylist.cardSubtitle())
        assertEquals("Apple Music", appleFavorites.cardSubtitle())

        // Corrupt JSON degrades safely to an empty list instead of throwing.
        context.getSharedPreferences("home_made_for_you", Context.MODE_PRIVATE)
            .edit()
            .putString("p-corrupt", "{not-a-json-array")
            .commit()
        assertEquals(emptyList<MadeForYouPlaylist>(), store.load("p-corrupt"))
    }

    // --- Spotify's radios (owner 2026-12-05) ---

    private fun spotifyProfiles(profileId: String = "p-sp") = mockk<ProfileManager>(relaxed = true) {
        every { activeProfileId } returns MutableStateFlow(profileId)
        every { activeSource } returns MutableStateFlow(FakeMusicSource(id = MediaId.PROVIDER_SPOTIFY, profileId = profileId))
    }

    private fun item(uri: String, title: String, subtitle: String = "", image: String? = null) =
        SpotifyContentItem(uri = uri, title = title, subtitle = subtitle, imageUrl = image, playable = true)

    /** Spotify's app as App Remote reads it: the Made For You hub, Home's sections, the songs' covers. */
    private class FakeSpotify : SpotifyContentBrowser {
        val reads = mutableListOf<String>()
        var radiosFail = false

        private val tree = mapOf(
            "spotify:genre:0JQ5DAt0tbjZptfcdMSKl3" to listOf(
                SpotifyContentItem("spotify:playlist:37i9dQZEVXcDKfauVfjjas", "Discover Weekly", "", "https://i.scdn.co/dw", true),
                SpotifyContentItem("spotify:playlist:37i9dQZF1E36GY2ncdnlLE", "Daily Mix 1", "DJ_Dave", "https://i.scdn.co/dm1", true),
            ),
            "spotify:section:afternoon" to listOf(
                SpotifyContentItem("spotify:playlist:37i9dQZF1E36GY2ncdnlLE", "Daily Mix 1", "DJ_Dave", "https://i.scdn.co/dm1", true),
            ),
            "spotify:section:stations" to listOf(
                SpotifyContentItem("spotify:playlist:37i9dQZF1E4ve3cX73IjxB", "Yves Radio", "PinkPantheress", "https://i.scdn.co/yves", true),
                SpotifyContentItem("spotify:playlist:37i9dQZF1E4AmdoYf3abXY", "Kim Petras Radio", "Troye Sivan", "https://i.scdn.co/kim", true),
            ),
            "spotify:playlist:37i9dQZF1E8NrE3co9wTLn" to listOf(
                SpotifyContentItem("spotify:track:43qlhwe1QGcr1T7eeXcRqn", "More", "ILLIT", "https://i.scdn.co/more-song", true),
            ),
        )

        override suspend fun children(uri: String, limit: Int, offset: Int): Result<SpotifyContentPage> {
            reads += uri
            val items = tree[uri] ?: return Result.failure(IOException("unknown $uri"))
            return Result.success(SpotifyContentPage(items.drop(offset).take(limit), items.size))
        }

        override suspend fun recommended(type: String): Result<SpotifyContentPage> {
            reads += "recommended:$type"
            if (radiosFail) return Result.failure(IOException("no answer"))
            val sections = listOf(
                SpotifyContentItem("spotify:section:afternoon", "Good afternoon", "", null, false),
                SpotifyContentItem("spotify:section:stations", "Recommended Stations", "", null, false),
            )
            return Result.success(SpotifyContentPage(sections, sections.size))
        }
    }

    @Test
    fun should_putRadiosAfterTheAccountsOwnPlaylists_when_spotifyListsThem() = runTest {
        val spotify = FakeSpotify()
        SpotifyContentBridge.browser = spotify

        val viewModel = MadeForYouViewModel(
            profiles = spotifyProfiles(),
            store = store,
            elapsedRealtimeMs = { 5_000L },
            ioDispatcher = mainDispatcherRule.dispatcher,
            spotifyPlaying = MutableStateFlow(null),
        )
        advanceUntilIdle()

        assertEquals(
            listOf("Discover Weekly", "Daily Mix 1", "Yves Radio", "Kim Petras Radio"),
            viewModel.items.value.map { it.title },
        )
        assertEquals(MadeForYouKind.Radio, viewModel.items.value[2].kind)
        assertEquals("PinkPantheress", viewModel.items.value[2].cardSubtitle())
        // Kept for the next start, and for the playlist page (which only has an id).
        assertEquals(viewModel.items.value, store.load("p-sp"))
        assertEquals("Yves Radio", SpotifyContentBridge.known("37i9dQZF1E4ve3cX73IjxB")?.title)
    }

    @Test
    fun should_showThePlayingRadioFirst_rememberIt_and_findItACover() = runTest {
        val spotify = FakeSpotify()
        SpotifyContentBridge.browser = spotify
        val playing = MutableStateFlow<SpotifyPlayingContext?>(null)
        var nowMs = 5_000L
        val viewModel = MadeForYouViewModel(
            profiles = spotifyProfiles(),
            store = store,
            elapsedRealtimeMs = { nowMs },
            ioDispatcher = mainDispatcherRule.dispatcher,
            spotifyPlaying = playing,
        )
        advanceUntilIdle()
        val readsBefore = spotify.reads.size

        // Spotify starts a song radio ("Go to song radio" in Spotify): it shows at once, with no read.
        playing.value = SpotifyPlayingContext("spotify:playlist:37i9dQZF1E8NrE3co9wTLn", "More Radio")
        advanceUntilIdle()
        assertEquals(readsBefore, spotify.reads.size)
        assertEquals(
            listOf("Discover Weekly", "Daily Mix 1", "More Radio", "Yves Radio", "Kim Petras Radio"),
            viewModel.items.value.map { it.title },
        )
        assertEquals("Spotify", viewModel.items.value[2].cardSubtitle())
        assertEquals(listOf("37i9dQZF1E8NrE3co9wTLn"), store.loadRadios("p-sp").map { it.rawId })

        // Spotify moves on to an album: the radio stays, remembered.
        playing.value = SpotifyPlayingContext("spotify:album:5z3r0mH5guiXBrN8z3iEWh", "Detour")
        advanceUntilIdle()
        assertEquals("More Radio", viewModel.items.value[2].title)

        // The next read gives it its first song's cover (it had none from the player context).
        nowMs += 10L * 60 * 1_000
        viewModel.onHomeShown()
        advanceUntilIdle()
        assertEquals("https://i.scdn.co/more-song", viewModel.items.value[2].imageUrl)
        assertEquals("https://i.scdn.co/more-song", store.loadRadios("p-sp").single().imageUrl)
    }

    @Test
    fun should_keepTheRememberedRadio_when_appRemoteIsNotConnectedAtTheNextStart() = runTest {
        store.saveRadios(
            "p-sp",
            listOf(MadeForYouPlaylist("37i9dQZF1E8NrE3co9wTLn", "More Radio", "", "https://i.scdn.co/m", MadeForYouKind.Radio)),
        )
        store.save(
            "p-sp",
            listOf(MadeForYouPlaylist("37i9dQZEVXcDKfauVfjjas", "Discover Weekly", "", null, MadeForYouKind.DiscoverWeekly)),
        )
        // No App Remote: every read fails, the shelf shows what it had.
        SpotifyContentBridge.browser = null

        val viewModel = MadeForYouViewModel(
            profiles = spotifyProfiles(),
            store = store,
            elapsedRealtimeMs = { 5_000L },
            ioDispatcher = mainDispatcherRule.dispatcher,
            spotifyPlaying = MutableStateFlow(null),
        )
        advanceUntilIdle()

        assertEquals(listOf("Discover Weekly", "More Radio"), viewModel.items.value.map { it.title })
        assertEquals("https://i.scdn.co/m", viewModel.items.value[1].imageUrl)
        // The playlist page can name it (it only has an id).
        assertEquals("More Radio", SpotifyContentBridge.known("37i9dQZF1E8NrE3co9wTLn")?.title)
    }

    @Test
    fun should_keepTheLastRadios_when_theyCannotBeReadThisTime() = runTest {
        val spotify = FakeSpotify()
        SpotifyContentBridge.browser = spotify
        var nowMs = 5_000L
        val viewModel = MadeForYouViewModel(
            profiles = spotifyProfiles(),
            store = store,
            elapsedRealtimeMs = { nowMs },
            ioDispatcher = mainDispatcherRule.dispatcher,
            spotifyPlaying = MutableStateFlow(null),
        )
        advanceUntilIdle()
        val first = viewModel.items.value

        spotify.radiosFail = true
        nowMs += 10L * 60 * 1_000
        viewModel.onHomeShown()
        advanceUntilIdle()

        assertEquals(first, viewModel.items.value)
    }

    @Test
    fun should_readNothing_while_theShelfIsOff() = runTest {
        val spotify = FakeSpotify()
        SpotifyContentBridge.browser = spotify
        val viewModel = MadeForYouViewModel(
            profiles = spotifyProfiles(),
            store = store,
            elapsedRealtimeMs = { 5_000L },
            ioDispatcher = mainDispatcherRule.dispatcher,
            spotifyPlaying = MutableStateFlow(null),
        )
        viewModel.setShelfOn(false)
        advanceUntilIdle()
        viewModel.onHomeShown()
        advanceUntilIdle()
        assertEquals(emptyList<String>(), spotify.reads)

        viewModel.setShelfOn(true)
        advanceUntilIdle()
        assertTrue(spotify.reads.isNotEmpty())
        assertEquals(4, viewModel.items.value.size)
    }

    @Test
    fun should_notShowSpotifysRadio_on_anotherServicesShelf() = runTest {
        val playing = MutableStateFlow<SpotifyPlayingContext?>(
            SpotifyPlayingContext("spotify:playlist:37i9dQZF1E8NrE3co9wTLn", "More Radio"),
        )
        val expected = listOf(appleMix("pl.pm-1", "Favorites Mix"))
        val profiles = mockk<ProfileManager>(relaxed = true) {
            every { activeProfileId } returns MutableStateFlow("p-am")
            every { activeSource } returns MutableStateFlow(FakeAppleMadeForYouSource("p-am") { expected })
        }

        val viewModel = MadeForYouViewModel(
            profiles = profiles,
            store = store,
            elapsedRealtimeMs = { 5_000L },
            ioDispatcher = mainDispatcherRule.dispatcher,
            spotifyPlaying = playing,
        )
        advanceUntilIdle()

        assertEquals(expected, viewModel.items.value)
        assertTrue(store.loadRadios("p-am").isEmpty())
    }

    @Test
    fun should_roundTripARadioToldByItsTitle_when_usingMadeForYouStore() {
        val titled = MadeForYouPlaylist("37i9dQZF1EZzzzzzzzzzzzzz", "周杰伦 电台", "", null, MadeForYouKind.Radio)
        store.save("p-sp", listOf(titled))
        store.saveRadios("p-sp", listOf(titled))
        assertEquals(listOf(titled), store.load("p-sp"))
        assertEquals(listOf(titled), store.loadRadios("p-sp"))
        assertNull(store.loadRadios("p-other").firstOrNull())
    }
}
