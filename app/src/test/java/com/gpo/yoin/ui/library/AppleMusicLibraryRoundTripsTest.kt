package com.gpo.yoin.ui.library

import androidx.lifecycle.viewModelScope
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.profile.ProfileCredentials
import com.gpo.yoin.data.remote.applemusic.AppleMusicApiClient
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.data.source.ServiceFeatureCatalog
import com.gpo.yoin.data.source.applemusic.AppleMusicNameRegion
import com.gpo.yoin.data.source.applemusic.AppleMusicSource
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * How many times in a row the listener waits for Apple before Library lists anything, and before it lists everything:
 * a fake Apple Music that answers slowly, and counts the requests that had to wait for another one's answer. With the
 * 750 artists here the first list took 8 round trips when Library waited for all of them, one page after the other, and
 * 18 with names from another storefront (YOI-234).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AppleMusicLibraryRoundTripsTest {

    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val apple = SlowApple(artists = 750, albums = 240, playlists = 60)
    private val server = MockWebServer().apply { dispatcher = apple }
    private var library: LibraryViewModel? = null

    @Before
    fun setUp() {
        server.start()
        Dispatchers.setMain(main)
    }

    @After
    fun tearDown() {
        // Every read still out has ended before Main goes: one that came back later would end in the next test.
        runBlocking { library?.viewModelScope?.coroutineContext?.job?.cancelAndJoin() }
        Dispatchers.resetMain()
        main.close()
        server.shutdown()
    }

    @Test
    fun should_listSomethingAfterOneRoundTrip_when_theLibraryHasManyArtists() {
        val waits = openLibrary(AppleMusicNameRegion.Off)
        assertEquals("before the first list", 1, waits.first)
        // The first page says how many there are; the other seven are asked for four at a time, which is three round
        // trips, or four on a machine too slow to send four together. One after the other they are eight.
        assertTrue("before the artists: ${waits.artists}", waits.artists <= 4)
        assertEquals(750, waits.artistCount)
    }

    @Test
    fun should_notHoldTheFirstListBackForNames_when_namesComeFromAnotherStorefront() {
        val waits = openLibrary(AppleMusicNameRegion.Japan)
        assertEquals("before the first list", 1, waits.first)
        assertEquals(750, waits.artistCount)
    }

    private class Waits(val first: Int, val artists: Int, val artistCount: Int)

    private fun openLibrary(names: AppleMusicNameRegion): Waits = runBlocking(main) {
        val source = AppleMusicSource(
            ProfileCredentials.AppleMusic("https://token.test", "user"),
            api = AppleMusicApiClient({ "developer" }, { "user" }, baseUrl = server.url("/")),
            nameRegion = { names },
        )
        val library = LibraryViewModel(
            repository = repository(source),
            nameOrder = { String.CASE_INSENSITIVE_ORDER },
            scrollIndex = { JvmLibraryScrollIndex },
        )
        this@AppleMusicLibraryRoundTripsTest.library = library
        library.ensureSelectedTabLoaded()
        withTimeout(60_000) {
            val first = library.uiState.map { roundOfFirstList(it) }.filterNotNull().first()
            val listed = library.uiState.first { !(it as? LibraryUiState.Content)?.artists.isNullOrEmpty() }
            val artists = apple.last(ARTISTS, ARTIST_NAMES)
            Waits(first, artists, (listed as LibraryUiState.Content).artists.orEmpty().size)
        }
    }

    /** The round trip that brought the first list [state] shows; null while it shows none. */
    private fun roundOfFirstList(state: LibraryUiState): Int? = (state as? LibraryUiState.Content)?.run {
        listOfNotNull(
            // Albums are listed from their first page on.
            if (albums.isNullOrEmpty()) null else apple.first(ALBUMS),
            if (playlists.isNullOrEmpty()) null else apple.last(PLAYLISTS),
            if (artists.isNullOrEmpty()) null else apple.last(ARTISTS, ARTIST_NAMES),
        ).minOrNull()
    }

    private fun repository(source: AppleMusicSource): YoinRepository = mockk<YoinRepository>(relaxed = true).also {
        val capabilities = ServiceFeatureCatalog.appleMusic.capabilities
        every { it.currentProfileId() } returns "p1"
        every { it.currentProfileIdFlow } returns flowOf("p1")
        every { it.currentProviderId() } returns MediaId.PROVIDER_APPLE_MUSIC
        every { it.activeProviderId } returns flowOf(MediaId.PROVIDER_APPLE_MUSIC)
        every { it.currentCapabilities() } returns capabilities
        every { it.capabilities } returns flowOf(capabilities)
        every { it.favoriteOverrides } returns MutableStateFlow(emptyMap())
        every { it.libraryRevision } returns MutableStateFlow(0L)
        every { it.libraryAlbumsRevision } returns MutableStateFlow(0L)
        every { it.spotifyLibrarySynced } returns MutableStateFlow(0L)
        coEvery { it.getArtists() } coAnswers { source.getArtists() }
        coEvery { it.getPlaylists() } coAnswers { source.getPlaylists() }
        coEvery { it.getAlbumList(any(), any(), any()) } coAnswers { source.getAlbumList(firstArg(), secondArg(), thirdArg()) }
        coEvery { it.readKeptLibrarySongs(any(), any()) } returns null
    }

    /**
     * Answers all it has been asked at once, when nothing more has been asked for [QUIET_MS]: requests sent together
     * are one round trip however slow the machine is, and one sent after an answer is the next.
     */
    private class SlowApple(private val artists: Int, private val albums: Int, private val playlists: Int) : Dispatcher() {
        private class Round(val number: Int) {
            var requests = 0
            var answered = false
        }

        private val lock = ReentrantLock()
        private val changed = lock.newCondition()
        private var open: Round? = null
        private var answered = 0
        private val rounds = sortedMapOf<String, MutableList<Int>>()

        /** The round trip that answered the first request for [path]. */
        fun first(path: String): Int = lock.withLock { rounds.getValue(path).min() }

        /** The round trip that answered the last request for any of [paths]. */
        fun last(vararg paths: String): Int = lock.withLock { paths.flatMap { rounds[it].orEmpty() }.max() }

        private fun awaitRound(path: String) = lock.withLock {
            val round = open ?: Round(answered + 1).also { open = it }
            round.requests++
            rounds.getOrPut(path) { mutableListOf() } += round.number
            while (!round.answered) {
                val before = round.requests
                changed.await(QUIET_MS, TimeUnit.MILLISECONDS)
                if (!round.answered && round.requests == before) {
                    round.answered = true
                    answered = round.number
                    open = null
                    changed.signalAll()
                }
            }
        }

        override fun dispatch(request: RecordedRequest): MockResponse {
            val url = request.requestUrl!!
            awaitRound(url.encodedPath)
            val offset = url.queryParameter("offset")?.toInt() ?: 0
            val limit = url.queryParameter("limit")?.toInt() ?: 25
            return when (url.encodedPath) {
                ARTISTS -> page(url.encodedPath, "library-artists", artists, offset, limit) { row ->
                    """,
                    "relationships":{"catalog":{"data":[{"id":"${1000 + row}","type":"artists",
                    "attributes":{"name":"Row $row"}}]}}"""
                }
                ALBUMS -> page(url.encodedPath, "library-albums", albums, offset, limit)
                PLAYLISTS -> page(url.encodedPath, "library-playlists", playlists, offset, limit)
                "/v1/me/storefront" -> answer("""{"data":[{"id":"us","type":"storefronts"}]}""")
                else -> answer("""{"data":[]}""")
            }
        }

        private fun page(
            path: String,
            type: String,
            total: Int,
            offset: Int,
            limit: Int,
            extra: (Int) -> String = { "" },
        ): MockResponse {
            val end = minOf(offset + limit, total)
            val rows = (offset until end).joinToString(",") { row ->
                """{"id":"$type.$row","type":"$type","attributes":{"name":"Row $row"}${extra(row)}}"""
            }
            val next = if (end < total) ""","next":"$path?offset=$end"""" else ""
            return answer("""{"data":[$rows]$next,"meta":{"total":$total}}""")
        }

        private fun answer(body: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(body)
    }

    private companion object {
        const val QUIET_MS = 400L
        const val ARTISTS = "/v1/me/library/artists"
        const val ARTIST_NAMES = "/v1/catalog/jp/artists"
        const val ALBUMS = "/v1/me/library/albums"
        const val PLAYLISTS = "/v1/me/library/playlists"
    }
}
