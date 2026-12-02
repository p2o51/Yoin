package com.gpo.yoin.ui.detail

import com.gpo.yoin.data.album.AlbumLinkStore
import com.gpo.yoin.data.album.AlbumScrapbookData
import com.gpo.yoin.data.album.AlbumScrapbookQuery
import com.gpo.yoin.data.album.AlbumScrapbookSource
import com.gpo.yoin.data.local.AlbumLink
import com.gpo.yoin.data.local.AlbumLinkDao
import com.gpo.yoin.data.local.AlbumLinkNotedRow
import com.gpo.yoin.data.local.AlbumLinkPlayedRow
import com.gpo.yoin.data.local.AlbumLinkRatedRow
import com.gpo.yoin.data.local.AlbumLinkSongRow
import com.gpo.yoin.data.local.AlbumRating
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.LibraryMembership
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.testutil.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Album links on the album page: the scrapbook's hint, linking, and a linked copy's records (owner 2026-11-29). */
@OptIn(ExperimentalCoroutinesApi::class)
class AlbumDetailViewModelLinkTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule(StandardTestDispatcher())

    private val repository = mockk<YoinRepository>(relaxed = true)
    private val queries = mutableListOf<AlbumScrapbookQuery>()
    private var ownData = AlbumScrapbookData.Empty
    private val source = AlbumScrapbookSource { query ->
        queries += query
        flowOf(if (query.linked.isEmpty()) ownData else ownData.copy(linked = query.linked.map { it.albumId }))
    }
    private val dao = FakeLinkDao()
    private val store = AlbumLinkStore(dao, MutableStateFlow("p1"), clock = { 500L }, io = kotlinx.coroutines.Dispatchers.Unconfined)

    @Before
    fun setUp() {
        coEvery { repository.getAlbum(SELF) } returns album(SELF, "Lover")
        coEvery { repository.getAlbum(OTHER) } returns album(OTHER, "Lover", prefix = "o")
        every { repository.favoriteOverrides } returns MutableStateFlow(emptyMap())
        every { repository.trackLibraryStates } returns MutableStateFlow<Map<MediaId, LibraryMembership>>(emptyMap())
        every { repository.observeAlbumRating(any()) } returns flowOf(null)
        every { repository.observeTracksWithNotes(any()) } returns flowOf(emptySet())
        every { repository.resolveCoverUrl(any(), any()) } returns null
        // The other copy holds a note on "Song 2", an album score and two plays.
        dao.played += AlbumLinkPlayedRow("al-2", "Lover", "Taylor Swift", null, plays = 2)
        dao.rated += AlbumLinkRatedRow("al-2", rating = 8f, review = null)
        dao.notedSongs += AlbumLinkSongRow("al-2", "Song 2")
    }

    @Test
    fun should_offerTheOtherCopy_when_thisAlbumHoldsNothing() = runTest {
        val viewModel = viewModel()
        val book = book(viewModel)

        val hint = book.pieces.filterIsInstance<ScrapPiece.LinkHint>().single().hint
        assertEquals(OTHER.toString(), hint.albumId)
        assertEquals("Lover", hint.name)
        assertEquals(1, hint.notes)
        assertEquals(1, hint.ratings)
        assertEquals(2, hint.plays)
        // Right under the opening.
        assertTrue(book.pieces[1] is ScrapPiece.LinkHint)
        assertTrue(viewModel.canLinkAlbum.value)
        assertFalse(viewModel.albumLinked.value)
    }

    @Test
    fun should_notOfferAnything_when_thisAlbumHasItsOwnRecords() = runTest {
        ownData = AlbumScrapbookData(ownHasRecords = true)
        val viewModel = viewModel()

        assertTrue(book(viewModel).pieces.none { it is ScrapPiece.LinkHint })
    }

    @Test
    fun should_notOfferAnything_when_thisAlbumHasItsOwnScore() = runTest {
        every { repository.observeAlbumRating(SELF) } returns flowOf(rating(SELF, 7f))
        val viewModel = viewModel()

        assertTrue(book(viewModel).pieces.none { it is ScrapPiece.LinkHint })
    }

    @Test
    fun should_rememberNotTheSame_andNeverAskAgain() = runTest {
        val viewModel = viewModel()
        book(viewModel)

        viewModel.editScrapbook(ScrapEdit.DismissLinkHint(OTHER.toString()))
        advanceUntilIdle()

        assertEquals(listOf(AlbumLink("p1", "subsonic", "al-1", "al-2", "dismissed", 500L)), dao.rows.value)
        assertTrue(book(viewModel).pieces.none { it is ScrapPiece.LinkHint })
    }

    @Test
    fun should_showTheLinkedCopysRecords_onThisAlbumsTracks_when_linked() = runTest {
        every { repository.observeAlbumRating(OTHER) } returns flowOf(rating(OTHER, 8.5f))
        val viewModel = viewModel()
        book(viewModel)

        viewModel.editScrapbook(ScrapEdit.LinkAlbum(OTHER.toString()))
        advanceUntilIdle()

        assertEquals(listOf(AlbumLink("p1", "subsonic", "al-1", "al-2", "linked", 500L)), dao.rows.value)
        val linked = queries.last().linked.single()
        assertEquals(OTHER, linked.albumId)
        assertEquals(
            (1..3).associate { MediaId("subsonic", "o$it") to MediaId("subsonic", "t$it") },
            linked.trackMap,
        )
        val book = book(viewModel)
        assertTrue(book.pieces.none { it is ScrapPiece.LinkHint })
        val linkedPiece = book.pieces.filterIsInstance<ScrapPiece.Linked>().single()
        assertEquals(listOf("Lover"), linkedPiece.names)
        assertEquals(listOf(ScrapPiece.LinkedCopy(OTHER, "Lover")), linkedPiece.copies)
        assertTrue(viewModel.albumLinked.value)
        // The other copy's album score shows here while this one has none.
        assertEquals(8.5f, (viewModel.uiState.value as AlbumDetailUiState.Content).userRating)
    }

    @Test
    fun should_leaveTheGroup_when_unlinked() = runTest {
        dao.rows.value = listOf(AlbumLink("p1", "subsonic", "al-1", "al-2", "linked", 100L))
        val viewModel = viewModel()
        book(viewModel)
        assertTrue(viewModel.albumLinked.value)

        viewModel.unlinkAlbum()
        advanceUntilIdle()

        assertEquals(listOf(AlbumLink("p1", "subsonic", "al-1", "al-2", "removed", 500L)), dao.rows.value)
        assertFalse(viewModel.albumLinked.value)
        assertTrue(queries.last().linked.isEmpty())
    }

    @Test
    fun should_listLikelyMatchesFirst_inThePicker() = runTest {
        dao.played += AlbumLinkPlayedRow("al-9", "Midnights", "Taylor Swift", null, plays = 40)
        val viewModel = viewModel()
        val job = collect(viewModel.linkPicker) {}
        book(viewModel)

        viewModel.openLinkPicker()
        advanceUntilIdle()
        val rows = requireNotNull(viewModel.linkPicker.value).rows
        assertEquals(listOf(OTHER.toString(), "subsonic:al-9"), rows.map { it.albumId })
        assertEquals(listOf(true, false), rows.map { it.likely })

        viewModel.setLinkPickerQuery("midn")
        advanceUntilIdle()
        assertEquals(listOf("subsonic:al-9"), requireNotNull(viewModel.linkPicker.value).rows.map { it.albumId })

        viewModel.linkTo("subsonic:al-9")
        advanceUntilIdle()
        assertNull(viewModel.linkPicker.value)
        assertEquals("linked", dao.rows.value.single { it.albumIdB == "al-9" }.state)
        job.cancel()
    }

    // ── helpers ─────────────────────────────────────────────────────────────────────────────────────────

    private fun TestScope.book(viewModel: AlbumDetailViewModel): AlbumScrapbook {
        val jobs = listOf(
            collect(viewModel.scrapbook) {},
            collect(viewModel.albumLinked) {},
            collect(viewModel.canLinkAlbum) {},
        )
        advanceUntilIdle()
        val state = viewModel.scrapbook.value
        jobs.forEach { it.cancel() }
        return (state as AlbumScrapbookUiState.Ready).book
    }

    private fun <T> TestScope.collect(flow: Flow<T>, block: (T) -> Unit): Job =
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { flow.collect { block(it) } }

    private fun viewModel() = AlbumDetailViewModel(
        albumId = SELF.toString(),
        repository = repository,
        scrapbookSource = source,
        clock = { 1_791_000_000_000L },
        albumLinks = store,
    )

    private fun rating(id: MediaId, score: Float) = AlbumRating(
        profileId = "p1",
        albumId = id.rawId,
        provider = id.provider,
        rating = score,
        review = null,
        neoDbReviewUuid = null,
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

        override fun observe(profileId: String, provider: String): Flow<List<AlbumLink>> =
            rows.map { list -> list.filter { it.profileId == profileId && it.provider == provider } }

        override suspend fun forAccount(profileId: String, provider: String) =
            rows.value.filter { it.profileId == profileId && it.provider == provider }

        override suspend fun allLinked() = rows.value.filter { it.state == "linked" }

        override suspend fun upsert(rows: List<AlbumLink>) {
            val keyed = this.rows.value.associateBy { listOf(it.profileId, it.provider, it.albumIdA, it.albumIdB) }
                .toMutableMap()
            rows.forEach { keyed[listOf(it.profileId, it.provider, it.albumIdA, it.albumIdB)] = it }
            this.rows.value = keyed.values.toList()
        }

        override suspend fun playedAlbums(profileId: String, provider: String) = played.toList()
        override suspend fun notedAlbums(profileId: String, provider: String) = noted.toList()
        override suspend fun ratedAlbums(profileId: String, provider: String) = rated.toList()
        override suspend fun notedSongs(profileId: String, provider: String) = notedSongs.toList()
        override suspend fun ratedSongs(profileId: String, provider: String) = ratedSongs.toList()
    }

    private companion object {
        val SELF = MediaId("subsonic", "al-1")
        val OTHER = MediaId("subsonic", "al-2")
    }
}
