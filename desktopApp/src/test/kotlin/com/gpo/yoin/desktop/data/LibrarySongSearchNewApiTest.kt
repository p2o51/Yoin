package com.gpo.yoin.desktop.data

import com.gpo.yoin.desktop.app.LibraryFeed
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/** The Songs view's filter where the service searches: its pages, and that a search left behind never lands. */
class LibrarySongSearchNewApiTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @AfterTest
    fun tearDown() = scope.cancel()

    private fun song(id: String) = TrackItem(DesktopTrack(id, DesktopSource.SUBSONIC, "Song $id", "X"))

    private suspend fun until(ok: () -> Boolean) = withTimeout(5_000) { while (!ok()) delay(5) }

    @Test
    fun aSearchIsReadByOffsetToItsEnd(): Unit = runBlocking {
        val all = List(450) { song("$it") }
        val asked = mutableListOf<Int>()
        val pager = SongSearchPager(pageSize = 200) { offset, count ->
            asked += offset
            all.drop(offset).take(count)
        }
        val found = mutableListOf<TrackItem>()
        while (!pager.reachedEnd) found += pager.next()
        assertEquals(all, found)
        assertEquals(listOf(0, 200, 400), asked)
    }

    @Test
    fun aServerThatIgnoresTheOffsetEndsTheSearch(): Unit = runBlocking {
        val all = List(200) { song("$it") }
        val pager = SongSearchPager(pageSize = 200) { _, _ -> all }
        assertEquals(200, pager.next().size)
        assertTrue(pager.next().isEmpty())
        assertTrue(pager.reachedEnd)
    }

    /** Answers a search when the test says so. */
    private class Searchable : MusicLibrary by NoLibrary {
        val answers = mapOf("har" to CompletableDeferred<List<TrackItem>>(), "harb" to CompletableDeferred<List<TrackItem>>())
        override val findsSongs = true
        override fun songSearch(query: String) = SongSearchPager { _, _ -> answers.getValue(query).await() }
    }

    @Test
    fun onlyTheLastSearchLands_andNoneAfterAnAccountChange(): Unit = runBlocking {
        val library = Searchable()
        val feed = LibraryFeed(scope, LibraryCache(null))
        feed.attach("a", library)
        feed.findSongs("har")
        feed.findSongs("harb")
        library.answers.getValue("har").complete(listOf(song("old")))
        library.answers.getValue("harb").complete(listOf(song("new")))
        until { feed.state.value.found?.end == true }
        assertEquals(listOf("new"), assertNotNull(feed.state.value.found).songs.map { it.track.id })

        feed.attach("b", NoLibrary)
        assertNull(feed.state.value.found)
        feed.findSongs("harb")
        assertNull(feed.state.value.found, "this library has no search of its own")
    }

    @Test
    fun aFailedSearchWaitsForTryAgain(): Unit = runBlocking {
        var reads = 0
        val library = object : MusicLibrary by NoLibrary {
            override val findsSongs = true
            override fun songSearch(query: String) = SongSearchPager { _, _ -> if (++reads == 1) error("offline") else listOf(song("a")) }
        }
        val feed = LibraryFeed(scope, LibraryCache(null))
        feed.attach("a", library)
        feed.findSongs("a")
        until { feed.state.value.found?.error != null }
        assertEquals(1, reads)
        feed.retrySongs()
        until { feed.state.value.found?.songs?.isNotEmpty() == true }
        assertNull(feed.state.value.found?.error)
        assertEquals(2, reads)
    }

    @Test
    fun readingTheLibraryAgainSearchesAgain_andKeepsTheOldRowsMeanwhile(): Unit = runBlocking {
        val second = CompletableDeferred<List<TrackItem>>()
        var searches = 0
        val library = object : MusicLibrary by NoLibrary {
            override val findsSongs = true
            override fun songSearch(query: String): SongPager {
                val first = ++searches == 1
                return SongSearchPager { _, _ -> if (first) listOf(song("old")) else second.await() }
            }
            override suspend fun allAlbums(onPage: (List<LibraryItem>) -> Unit) = emptyList<LibraryItem>()
        }
        val feed = LibraryFeed(scope, LibraryCache(null))
        feed.attach("a", library)
        feed.findSongs("har")
        until { feed.state.value.found?.end == true }
        feed.reload()
        until { searches == 2 }
        assertEquals(listOf("old"), assertNotNull(feed.state.value.found).songs.map { it.track.id })
        second.complete(listOf(song("new")))
        until { feed.state.value.found?.loading == false }
        assertEquals(listOf("new"), assertNotNull(feed.state.value.found).songs.map { it.track.id })
    }
}
