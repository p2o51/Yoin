package com.gpo.yoin.ui.memories.ledger

import app.cash.turbine.test
import com.gpo.yoin.data.local.AlbumLink
import com.gpo.yoin.data.local.AlbumMemoryTitle
import com.gpo.yoin.data.local.AlbumNote
import com.gpo.yoin.data.local.AlbumRating
import com.gpo.yoin.data.local.LedgerAlbumFactRow
import com.gpo.yoin.data.local.LedgerAiTitleRow
import com.gpo.yoin.data.local.LedgerSongNoteRow
import com.gpo.yoin.data.local.LedgerTrackRatingRow
import com.gpo.yoin.data.local.MemoryLedgerDao
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.profile.ProfileCredentials
import com.gpo.yoin.data.profile.ProfileManager
import com.gpo.yoin.data.profile.ProviderKind
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.testutil.FakeMusicSource
import com.gpo.yoin.testutil.MainDispatcherRule
import com.gpo.yoin.testutil.testAlbum
import com.gpo.yoin.testutil.testProfile
import com.gpo.yoin.testutil.testTrack
import com.gpo.yoin.ui.settings.ProfileCard
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MemoryLedgerViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(StandardTestDispatcher())

    private class FakeMemoryLedgerDao : MemoryLedgerDao {
        val changesFlow = MutableStateFlow(1L)
        var albumNotesData: List<AlbumNote> = emptyList()
        var songNotesData: List<LedgerSongNoteRow> = emptyList()
        var albumRatingsData: List<AlbumRating> = emptyList()
        var trackRatingsData: List<LedgerTrackRatingRow> = emptyList()
        var titlesData: List<AlbumMemoryTitle> = emptyList()
        var albumLinksData: List<AlbumLink> = emptyList()
        var aiTitlesData: List<LedgerAiTitleRow> = emptyList()
        var albumFactsData: List<LedgerAlbumFactRow> = emptyList()

        override suspend fun albumNotes(): List<AlbumNote> = albumNotesData
        override suspend fun songNotes(): List<LedgerSongNoteRow> = songNotesData
        override suspend fun albumRatings(): List<AlbumRating> = albumRatingsData
        override suspend fun trackRatings(): List<LedgerTrackRatingRow> = trackRatingsData
        override suspend fun titles(): List<AlbumMemoryTitle> = titlesData
        override suspend fun albumLinks(): List<AlbumLink> = albumLinksData
        override suspend fun aiTitles(): List<LedgerAiTitleRow> = aiTitlesData
        override suspend fun albumFacts(): List<LedgerAlbumFactRow> = albumFactsData
        override fun changes(): Flow<Long> = changesFlow
    }

    private fun uniqueSuffix(): String = "t${caseCounter.incrementAndGet()}"

    @Test
    fun should_emitLocalEntriesFirstThenResolveUnlinkedTracks_when_activeSourceKnowsTrack() = runTest {
        val tag = uniqueSuffix()
        val profileId = "prof-$tag"
        val songId = "song-$tag"
        val albumId = "album-$tag"

        val dao = FakeMemoryLedgerDao().apply {
            trackRatingsData = listOf(
                LedgerTrackRatingRow(
                    profileId = profileId,
                    provider = MediaId.PROVIDER_SPOTIFY,
                    songId = songId,
                    rating = 8.5f,
                    updatedAt = Instant.parse("2026-11-10T12:00:00Z").toEpochMilli(),
                    linkedAlbumId = null,
                    title = null,
                ),
            )
        }
        val source = FakeMusicSource(
            id = MediaId.PROVIDER_SPOTIFY,
            profileId = profileId,
        ).apply {
            fakeLibrary.tracksById[MediaId.spotify(songId)] = testTrack(
                id = MediaId.spotify(songId),
                title = "Resolved Title",
                artist = "Resolved Artist",
                album = "Resolved Album",
                albumId = MediaId.spotify(albumId),
                coverArt = CoverRef.Url("https://i.scdn.co/resolved.jpg"),
            )
        }
        val profiles = mockk<ProfileManager>(relaxed = true) {
            every { activeProfileId } returns MutableStateFlow(profileId)
            every { activeSource } returns MutableStateFlow(source)
            every { profiles } returns MutableStateFlow(listOf(testProfile(id = profileId, provider = MediaId.PROVIDER_SPOTIFY)))
        }
        val repository = mockk<YoinRepository>(relaxed = true) {
            coEvery { getCachedAlbumFor(any(), any()) } returns null
        }
        val cards = MutableStateFlow(
            listOf(
                ProfileCard(
                    id = profileId,
                    displayName = "Mika",
                    subtitle = null,
                    provider = ProviderKind.SPOTIFY,
                    isActive = true,
                ),
            ),
        )

        val viewModel = MemoryLedgerViewModel(
            dao = dao,
            profiles = profiles,
            profileCards = cards,
            repository = repository,
            zone = { ZoneId.of("UTC") },
            today = { LocalDate.of(2026, 11, 10) },
            ioDispatcher = mainDispatcherRule.dispatcher,
        )

        viewModel.state.test {
            assertNull(awaitItem())

            val initial = awaitItem()!!
            assertEquals(1, initial.entries.size)
            assertNull(initial.entries.single().album)

            val resolved = awaitItem()!!
            val entry = resolved.entries.single()
            assertEquals("Resolved Album", entry.album?.name)
            assertEquals("Resolved Title", entry.trackTitle)
            assertEquals("https://i.scdn.co/resolved.jpg", resolved.coverUrls[entry.album!!.key])
        }
    }

    @Test
    fun should_stopResolvingUnknownTracksAndRetryTransientFailures_when_lookupOutcomeDiffers() = runTest {
        val tag = uniqueSuffix()
        val profileId = "prof-err-$tag"
        val songId = "song-err-$tag"
        var failLookup = true
        val lookups = mutableListOf<MediaId>()

        val dao = FakeMemoryLedgerDao().apply {
            trackRatingsData = listOf(
                LedgerTrackRatingRow(
                    profileId = profileId,
                    provider = MediaId.PROVIDER_SPOTIFY,
                    songId = songId,
                    rating = 9.0f,
                    updatedAt = Instant.parse("2026-11-10T10:00:00Z").toEpochMilli(),
                    linkedAlbumId = null,
                ),
            )
        }
        val source = object : FakeMusicSource(id = MediaId.PROVIDER_SPOTIFY, profileId = profileId) {
            override fun library() = object : com.gpo.yoin.testutil.FakeMusicLibrary() {
                override suspend fun getTrack(id: MediaId) = run {
                    lookups += id
                    if (failLookup) throw IOException("offline")
                    testTrack(
                        id = id,
                        title = "Recovered Song",
                        artist = "Artist",
                        album = "Recovered Album",
                        albumId = MediaId.spotify("al-rec-$tag"),
                    )
                }
            }
        }
        val profiles = mockk<ProfileManager>(relaxed = true) {
            every { activeProfileId } returns MutableStateFlow(profileId)
            every { activeSource } returns MutableStateFlow(source)
            every { profiles } returns MutableStateFlow(listOf(testProfile(id = profileId, provider = MediaId.PROVIDER_SPOTIFY)))
        }
        val repository = mockk<YoinRepository>(relaxed = true) {
            coEvery { getCachedAlbumFor(any(), any()) } returns null
        }
        val cards = MutableStateFlow(
            listOf(ProfileCard(profileId, "Spotify", null, ProviderKind.SPOTIFY, isActive = true)),
        )

        val viewModel = MemoryLedgerViewModel(
            dao = dao,
            profiles = profiles,
            profileCards = cards,
            repository = repository,
            zone = { ZoneId.of("UTC") },
            today = { LocalDate.of(2026, 11, 10) },
            ioDispatcher = mainDispatcherRule.dispatcher,
        )

        viewModel.state.test {
            assertNull(awaitItem())
            // First emission: lookup failed transiently so album remains null.
            val first = awaitItem()!!
            assertNull(first.entries.single().album)
            assertEquals(1, lookups.size)

            // Reload after network recovers: failed song wasn't cached as Unknown, so it resolves now.
            failLookup = false
            dao.changesFlow.value = 2L
            val recovered = awaitItem()!!
            assertEquals("Recovered Album", recovered.entries.single().album?.name)
            assertEquals(2, lookups.size)
        }
    }

    @Test
    fun should_resolveSubsonicAndUrlCoversAndOrderActiveProfileFirst_when_loadingMultiProfileLedger() = runTest {
        val tag = uniqueSuffix()
        val subProfileId = "sub-$tag"
        val spotProfileId = "spot-$tag"
        val removedProfileId = "gone-$tag"
        val nowMs = Instant.parse("2026-11-12T08:00:00Z").toEpochMilli()

        val dao = FakeMemoryLedgerDao().apply {
            albumNotesData = listOf(
                AlbumNote("an-sub", subProfileId, "al-sub", MediaId.PROVIDER_SUBSONIC, "warm vinyl", nowMs, nowMs, "Sub Album", "Sub Artist"),
                AlbumNote("an-spot", spotProfileId, "al-spot", MediaId.PROVIDER_SPOTIFY, "late drive", nowMs + 1_000L, nowMs + 1_000L, "Spot Album", "Spot Artist"),
                AlbumNote("an-gone", removedProfileId, "al-gone", MediaId.PROVIDER_SUBSONIC, "orphaned", nowMs, nowMs, "Gone", "Nobody"),
            )
        }
        val subProfile = testProfile(id = subProfileId, provider = MediaId.PROVIDER_SUBSONIC, displayName = "Navidrome")
        val spotProfile = testProfile(id = spotProfileId, provider = MediaId.PROVIDER_SPOTIFY, displayName = "Spotify")
        val profiles = mockk<ProfileManager>(relaxed = true) {
            every { activeProfileId } returns MutableStateFlow(spotProfileId)
            every { activeSource } returns MutableStateFlow(null)
            every { profiles } returns MutableStateFlow(listOf(subProfile, spotProfile))
            every { decodeCredentials(subProfile) } returns ProfileCredentials.Subsonic(
                serverUrl = "https://music.example.com",
                username = "alice",
                password = "secret",
            )
        }
        val repository = mockk<YoinRepository>(relaxed = true) {
            coEvery { getCachedAlbumFor(subProfileId, MediaId.subsonic("al-sub")) } returns testAlbum(
                id = MediaId.subsonic("al-sub"),
                name = "Sub Album",
                artist = "Sub Artist",
                coverArt = CoverRef.SourceRelative("cov-42"),
            )
            coEvery { getCachedAlbumFor(spotProfileId, MediaId.spotify("al-spot")) } returns testAlbum(
                id = MediaId.spotify("al-spot"),
                name = "Spot Album",
                artist = "Spot Artist",
                coverArt = CoverRef.Url("https://i.scdn.co/spot.jpg"),
            )
        }
        val cards = MutableStateFlow(
            listOf(
                ProfileCard(subProfileId, "Navidrome", "music.example.com", ProviderKind.SUBSONIC, isActive = false, title = "alice"),
                ProfileCard(spotProfileId, "Spotify", null, ProviderKind.SPOTIFY, isActive = true),
                ProfileCard("empty-prof", "Unused", null, ProviderKind.APPLE_MUSIC, isActive = false),
            ),
        )

        val viewModel = MemoryLedgerViewModel(
            dao = dao,
            profiles = profiles,
            profileCards = cards,
            repository = repository,
            zone = { ZoneId.of("UTC") },
            today = { LocalDate.of(2026, 11, 12) },
            ioDispatcher = mainDispatcherRule.dispatcher,
        )

        viewModel.state.test {
            assertNull(awaitItem())
            val loaded = awaitItem()!!
            // Removed profile's note is dropped; unused profile is omitted from ledger profiles.
            assertEquals(2, loaded.entries.size)
            assertEquals(listOf(spotProfileId, subProfileId), loaded.profiles.map { it.id })
            assertEquals(spotProfileId, loaded.activeProfileId)

            val subKey = loaded.entries.first { it.profileId == subProfileId }.album!!.key
            val spotKey = loaded.entries.first { it.profileId == spotProfileId }.album!!.key
            val subUrl = loaded.coverUrls[subKey]
            assertNotNull(subUrl)
            assertTrue(subUrl!!.startsWith("https://music.example.com/rest/getCoverArt"))
            assertTrue(subUrl.contains("id=cov-42"))
            assertEquals("https://i.scdn.co/spot.jpg", loaded.coverUrls[spotKey])
        }
    }

    @Test
    fun should_bucketGridDatesByInjectedTimezoneAndToday_when_timestampCrossesMonthBoundary() = runTest {
        val tag = uniqueSuffix()
        val profileId = "tz-$tag"
        // 2026-10-31T16:30:00Z is Nov 1 in Asia/Tokyo (+09:00) and Oct 31 in America/Los_Angeles (-08:00).
        val boundaryMs = Instant.parse("2026-10-31T16:30:00Z").toEpochMilli()

        val dao = FakeMemoryLedgerDao().apply {
            albumNotesData = listOf(
                AlbumNote("an-tz", profileId, "al-tz", MediaId.PROVIDER_SPOTIFY, "midnight", boundaryMs, boundaryMs, "Night", "Artist"),
            )
        }
        val profiles = mockk<ProfileManager>(relaxed = true) {
            every { activeProfileId } returns MutableStateFlow(profileId)
            every { activeSource } returns MutableStateFlow(null)
            every { profiles } returns MutableStateFlow(listOf(testProfile(id = profileId, provider = MediaId.PROVIDER_SPOTIFY)))
        }
        val repository = mockk<YoinRepository>(relaxed = true) {
            coEvery { getCachedAlbumFor(any(), any()) } returns null
        }
        val cards = MutableStateFlow(
            listOf(ProfileCard(profileId, "Spotify", null, ProviderKind.SPOTIFY, isActive = true)),
        )

        val tokyoZone = ZoneId.of("Asia/Tokyo")
        val tokyoToday = LocalDate.of(2026, 11, 1)
        val tokyoVm = MemoryLedgerViewModel(
            dao = dao,
            profiles = profiles,
            profileCards = cards,
            repository = repository,
            zone = { tokyoZone },
            today = { tokyoToday },
            ioDispatcher = mainDispatcherRule.dispatcher,
        )

        tokyoVm.state.test {
            assertNull(awaitItem())
            val state = awaitItem()!!
            assertEquals(tokyoZone, state.zone)
            assertEquals(tokyoToday, state.today)
            val activeCells = state.grid.cells.filter { it.entries > 0 }
            assertEquals(listOf(LocalDate.of(2026, 11, 1)), activeCells.map { it.start })
        }

        val laZone = ZoneId.of("America/Los_Angeles")
        val laToday = LocalDate.of(2026, 10, 31)
        val laVm = MemoryLedgerViewModel(
            dao = dao,
            profiles = profiles,
            profileCards = cards,
            repository = repository,
            zone = { laZone },
            today = { laToday },
            ioDispatcher = mainDispatcherRule.dispatcher,
        )

        laVm.state.test {
            assertNull(awaitItem())
            val state = awaitItem()!!
            assertEquals(laZone, state.zone)
            assertEquals(laToday, state.today)
            val activeCells = state.grid.cells.filter { it.entries > 0 }
            assertEquals(listOf(LocalDate.of(2026, 10, 1)), activeCells.map { it.start })
        }
    }

    private companion object {
        val caseCounter = AtomicInteger(0)
    }
}
