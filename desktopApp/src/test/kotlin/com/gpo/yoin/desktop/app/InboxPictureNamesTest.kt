package com.gpo.yoin.desktop.app

import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.LibraryException
import com.gpo.yoin.desktop.data.MusicLibrary
import com.gpo.yoin.desktop.data.NoLibrary
import com.gpo.yoin.desktop.data.SearchHits
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.desktop.spotify.SpotifyRateLimitException
import com.gpo.yoin.shared.inbox.image.AccountAsking
import com.gpo.yoin.shared.inbox.image.ImageVerdict
import com.gpo.yoin.shared.inbox.image.OcrLine
import com.gpo.yoin.shared.inbox.image.OcrText
import com.gpo.yoin.shared.inbox.image.RuleSongExtractor
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/** The songs of a picture's chart looked for (YOI-226): all of them, though the account asks to be left alone in between. */
class InboxPictureNamesTest {

    private val titles = (0 until 20).map { "Sketch No. ${'A' + it}" }
    private val text = OcrText(titles.mapIndexed { i, title -> OcrLine("${i + 1} $title | Kohaku", 40, 100 + i * 60, 600, 140 + i * 60) })
    private val account = Account("spotify", AccountKind.SPOTIFY, "Spotify")

    /** Has every song; the [failing]th search fails with [error]. */
    private class Library(private val failing: Int, private val error: Exception) : MusicLibrary by NoLibrary {
        val searches = AtomicInteger()

        override suspend fun search(query: String): SearchHits {
            if (searches.incrementAndGet() == failing) throw error
            return SearchHits(songs = listOf(TrackItem(DesktopTrack(query, DesktopSource.SPOTIFY_CONNECT, query.removeSuffix(" Kohaku"), "Kohaku", ""))))
        }
    }

    private fun lookUp(library: Library) = runBlocking {
        val names = RuleSongExtractor.extract(text)
        names to lookUpNames(names, text.text, listOf(account), AccountAsking(restOf = ::restMsOf)) { _, search -> search(library) }
    }

    private fun busy(retryAfterMs: Long) =
        LibraryException(LibraryException.Reason.OTHER, "Spotify is busy", SpotifyRateLimitException(retryAfterMs, "GET /search"), status = 429)

    @Test
    fun aShortRestIsWaitedOut() {
        val (names, looked) = lookUp(Library(failing = 6, error = busy(200)))
        assertEquals(titles, names.map { it.title })
        assertEquals(titles.map { ImageVerdict.Found }, names.map { looked.settled[it]?.verdict })
        assertNull(looked.restMs)
    }

    @Test
    fun aLongRestLeavesTheOthersForLater() {
        val library = Library(failing = 6, error = busy(3_600_000))
        val (names, looked) = lookUp(library)
        assertTrue(looked.settled.isNotEmpty() && looked.settled.size < names.size)
        assertTrue(looked.settled.values.all { it?.verdict == ImageVerdict.Found }, "what wasn't looked for is no song not found")
        assertTrue(looked.restMs!! > 3_500_000)
        assertTrue(library.searches.get() <= 6 + AccountAsking.AT_ONCE)
    }

    @Test
    fun oneFailedSearchLeavesOneName() {
        val (names, looked) = lookUp(Library(failing = 6, error = LibraryException(LibraryException.Reason.OTHER, "no", status = 500)))
        assertEquals(names.size - 1, looked.settled.size)
        assertNull(looked.restMs)
    }
}
