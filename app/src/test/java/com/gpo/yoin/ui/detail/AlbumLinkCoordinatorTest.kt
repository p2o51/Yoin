package com.gpo.yoin.ui.detail

import app.cash.turbine.test
import com.gpo.yoin.R
import com.gpo.yoin.data.album.AlbumLinkStore
import com.gpo.yoin.data.album.AlbumScrapbookData
import com.gpo.yoin.data.local.AlbumLink
import com.gpo.yoin.data.local.AlbumLinkDao
import com.gpo.yoin.data.local.AlbumLinkNotedRow
import com.gpo.yoin.data.local.AlbumLinkPlayedRow
import com.gpo.yoin.data.local.AlbumLinkRatedRow
import com.gpo.yoin.data.local.AlbumLinkSongRow
import com.gpo.yoin.data.local.AlbumRating
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.testutil.MainDispatcherRule
import com.gpo.yoin.ui.common.UiText
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AlbumLinkCoordinatorTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(StandardTestDispatcher())

    private val testScope = CoroutineScope(SupervisorJob() + mainDispatcherRule.dispatcher)
    private val repository = mockk<YoinRepository>(relaxed = true)
    private val dao = FakeLinkDao()
    private val store = AlbumLinkStore(dao, MutableStateFlow("p1"), clock = { 500L }, io = Dispatchers.Unconfined)
    private val scrapbookData = MutableStateFlow<AlbumScrapbookData?>(AlbumScrapbookData.Empty)
    private val ownRating = MutableStateFlow<AlbumRating?>(null)
    private val messages = mutableListOf<UiText>()

    @Before
    fun setUp() {
        every { repository.resolveCoverUrl(any(), any()) } returns null
        every { repository.observeAlbumRating(any()) } returns flowOf(null)
        coEvery { repository.getAlbum(OTHER) } returns album(OTHER, "Lover", prefix = "o")
        dao.played += AlbumLinkPlayedRow("al-2", "Lover", "Taylor Swift", null, plays = 3)
        dao.rated += AlbumLinkRatedRow("al-2", rating = 8.5f, review = null)
        dao.notedSongs += AlbumLinkSongRow("al-2", "Song 2")
    }

    @After
    fun tearDown() {
        testScope.cancel()
    }

    @Test
    fun should_emitHintAndEnableCanLink_when_albumIsEmptyAndCandidateMatches() = runTest {
        val coordinator = coordinator()
        coordinator.onAlbumLoaded(album(SELF, "Lover"))
        coordinator.loadLinkOptions()

        coordinator.canLinkAlbum.test {
            assertFalse(awaitItem())
            assertTrue(awaitItem())
            cancelAndIgnoreRemainingEvents()
        }

        coordinator.linkHint.test {
            advanceUntilIdle()
            val hint = expectMostRecentItem()
            assertEquals(OTHER.toString(), hint?.albumId)
            assertEquals(1, hint?.notes)
            assertEquals(1, hint?.ratings)
            assertEquals(3, hint?.plays)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun should_suppressHint_when_albumHasOwnRecordsOrRating() = runTest {
        val coordinator = coordinator()
        coordinator.onAlbumLoaded(album(SELF, "Lover"))
        coordinator.loadLinkOptions()

        coordinator.linkHint.test {
            advanceUntilIdle()
            assertEquals(OTHER.toString(), expectMostRecentItem()?.albumId)

            ownRating.value = AlbumRating(
                profileId = "p1",
                albumId = SELF.rawId,
                provider = SELF.provider,
                rating = 7f,
                review = null,
                neoDbReviewUuid = null,
            )
            assertNull(awaitItem())

            ownRating.value = null
            assertEquals(OTHER.toString(), awaitItem()?.albumId)

            scrapbookData.value = AlbumScrapbookData(ownHasRecords = true)
            assertNull(awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun should_openFilterAndCloseLinkPicker_when_queryChanges() = runTest {
        val gate = CompletableDeferred<Unit>()
        dao.optionsGate = gate
        dao.played += AlbumLinkPlayedRow("al-9", "Midnights", "Taylor Swift", null, plays = 20)
        val coordinator = coordinator()
        coordinator.onAlbumLoaded(album(SELF, "Lover"))

        coordinator.linkPicker.test {
            assertNull(awaitItem())

            coordinator.openLinkPicker()
            val loading = awaitItem()
            assertTrue(loading?.loading == true)

            gate.complete(Unit)
            val loaded = awaitItem()
            assertFalse(loaded?.loading == true)
            assertEquals(listOf(OTHER.toString(), "subsonic:al-9"), loaded?.rows?.map { it.albumId })
            assertEquals(listOf(true, false), loaded?.rows?.map { it.likely })

            coordinator.setLinkPickerQuery("midn")
            val filtered = awaitItem()
            assertEquals(listOf("subsonic:al-9"), filtered?.rows?.map { it.albumId })

            coordinator.closeLinkPicker()
            assertNull(awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun should_linkAndUnlinkWithMessages_when_writesSucceed() = runTest {
        val coordinator = coordinator()
        coordinator.onAlbumLoaded(album(SELF, "Lover"))

        coordinator.albumLinked.test {
            assertFalse(awaitItem())

            coordinator.linkTo(OTHER.toString())
            assertTrue(awaitItem())
            assertEquals(listOf<UiText>(UiText.Res(R.string.detail_album_link_done)), messages)

            coordinator.unlinkAlbum()
            assertFalse(awaitItem())
            assertEquals(
                listOf<UiText>(
                    UiText.Res(R.string.detail_album_link_done),
                    UiText.Res(R.string.detail_album_unlink_done),
                ),
                messages,
            )
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun should_mapLinkedTracksAndInheritMarks_when_linkedCopyExists() = runTest {
        every { repository.observeAlbumRating(OTHER) } returns flowOf(
            AlbumRating(
                profileId = "p1",
                albumId = OTHER.rawId,
                provider = OTHER.provider,
                rating = 9f,
                review = "Classic",
                reviewUpdatedAt = 777L,
                neoDbReviewUuid = null,
            ),
        )
        dao.rows.value = listOf(AlbumLink("p1", "subsonic", "al-1", "al-2", "linked", 100L))

        val coordinator = coordinator()
        val selfAlbum = album(SELF, "Lover")
        coordinator.onAlbumLoaded(selfAlbum)

        val linked = coordinator.linkedQuery(selfAlbum, OTHER)
        assertEquals("Lover", linked.albumName)
        assertEquals(
            (1..3).associate { MediaId("subsonic", "o$it") to MediaId("subsonic", "t$it") },
            linked.trackMap,
        )

        coordinator.linkedMarks().test {
            advanceUntilIdle()
            assertEquals(LinkedAlbumMarks(rating = 9f, review = "Classic", reviewAt = 777L), expectMostRecentItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun should_notEmitSuccessMessage_when_linkWriteIsCancelled() = runTest {
        val cancellingStore = mockk<AlbumLinkStore>(relaxed = true)
        every { cancellingStore.observeEdges(any()) } returns flowOf(emptyList())
        coEvery { cancellingStore.link(any(), any()) } throws CancellationException("cancelled")

        val coordinator = AlbumLinkCoordinator(
            scope = testScope,
            repository = repository,
            albumLinks = cancellingStore,
            scrapbookData = scrapbookData,
            ownRating = ownRating,
            onMessage = { messages += it },
        )
        coordinator.onAlbumLoaded(album(SELF, "Lover"))

        coordinator.linkTo(OTHER.toString())
        advanceUntilIdle()

        assertTrue(messages.isEmpty())
    }

    @Test
    fun should_saveTheHintsAnswer_when_thePageClosesDuringTheWrite() = answeredAsThePageCloses { answer ->
        answer()
        testScope.cancel()
    }

    @Test
    fun should_saveTheHintsAnswer_when_thePageClosedJustBefore() = answeredAsThePageCloses { answer ->
        testScope.cancel()
        answer()
    }

    private fun answeredAsThePageCloses(close: (answer: () -> Unit) -> Unit) = runTest {
        val gate = CompletableDeferred<Unit>()
        dao.writeGate = gate
        val coordinator = coordinator()
        coordinator.onAlbumLoaded(album(SELF, "Lover"))
        advanceUntilIdle()

        close {
            coordinator.linkTo(OTHER.toString())
            coordinator.dismissLinkHint(THIRD.toString())
        }
        advanceUntilIdle()
        assertTrue(dao.rows.value.isEmpty())
        gate.complete(Unit)
        advanceUntilIdle()

        assertEquals(
            mapOf("al-2" to "linked", "al-3" to "dismissed"),
            dao.rows.value.associate { it.albumIdB to it.state },
        )
    }

    private fun coordinator() = AlbumLinkCoordinator(
        scope = testScope,
        repository = repository,
        albumLinks = store,
        scrapbookData = scrapbookData,
        ownRating = ownRating,
        onMessage = { messages += it },
    )

    private fun album(id: MediaId, name: String, prefix: String = "t") = Album(
        id = id,
        name = name,
        artist = "Taylor Swift",
        artistId = null,
        coverArt = null,
        songCount = 3,
        durationSec = 600,
        year = 2019,
        genre = null,
        tracks = (1..3).map { n ->
            Track(
                id = MediaId("subsonic", "$prefix$n"),
                title = "Song $n",
                artist = "Taylor Swift",
                artistId = null,
                album = name,
                albumId = id,
                coverArt = null,
                durationSec = 200,
                trackNumber = n,
                year = 2019,
                genre = null,
                userRating = null,
            )
        },
    )

    private class FakeLinkDao : AlbumLinkDao {
        val rows = MutableStateFlow<List<AlbumLink>>(emptyList())
        val played = mutableListOf<AlbumLinkPlayedRow>()
        val noted = mutableListOf<AlbumLinkNotedRow>()
        val rated = mutableListOf<AlbumLinkRatedRow>()
        val notedSongs = mutableListOf<AlbumLinkSongRow>()
        val ratedSongs = mutableListOf<AlbumLinkSongRow>()
        var optionsGate: CompletableDeferred<Unit>? = null
        var writeGate: CompletableDeferred<Unit>? = null

        override fun observe(profileId: String, provider: String): Flow<List<AlbumLink>> =
            rows.map { list -> list.filter { it.profileId == profileId && it.provider == provider } }

        override suspend fun forAccount(profileId: String, provider: String) =
            rows.value.filter { it.profileId == profileId && it.provider == provider }

        override suspend fun allLinked() = rows.value.filter { it.state == "linked" }

        override suspend fun upsert(rows: List<AlbumLink>) {
            writeGate?.await()
            val keyed = this.rows.value.associateBy { listOf(it.profileId, it.provider, it.albumIdA, it.albumIdB) }
                .toMutableMap()
            rows.forEach { keyed[listOf(it.profileId, it.provider, it.albumIdA, it.albumIdB)] = it }
            this.rows.value = keyed.values.toList()
        }

        override suspend fun playedAlbums(profileId: String, provider: String): List<AlbumLinkPlayedRow> {
            optionsGate?.await()
            return played.toList()
        }
        override suspend fun notedAlbums(profileId: String, provider: String) = noted.toList()
        override suspend fun ratedAlbums(profileId: String, provider: String) = rated.toList()
        override suspend fun notedSongs(profileId: String, provider: String) = notedSongs.toList()
        override suspend fun ratedSongs(profileId: String, provider: String) = ratedSongs.toList()
    }

    private companion object {
        val SELF = MediaId("subsonic", "al-1")
        val OTHER = MediaId("subsonic", "al-2")
        val THIRD = MediaId("subsonic", "al-3")
    }
}
