package com.gpo.yoin.desktop.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.runDesktopComposeUiTest
import com.gpo.yoin.desktop.app.LatencyProbe
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.data.LibraryCache
import com.gpo.yoin.desktop.data.LibraryContents
import com.gpo.yoin.desktop.data.LibraryItem
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.MusicLibrary
import com.gpo.yoin.desktop.data.SearchHits
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.musickit.AppleMusicTokenSource
import com.gpo.yoin.desktop.pages.SearchPage
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.desktop.player.FakeDesktopPlayer
import com.gpo.yoin.desktop.theme.ThemeMode
import com.gpo.yoin.desktop.theme.YoinDesktopTheme
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred

/**
 * YOI-61 phase 4 UI regression tests:
 * 1. BottomBar recomposes 0 times during 1.5 s of active playback (5 Hz tick isolated inside TransportProgressRow)
 *    and 0 times on unrelated store writes (`libraryOpens`).
 * 2. SearchPage paints local library hits on frame 0 (before SEARCH_DEBOUNCE_MS and while remote search hangs).
 */
@OptIn(ExperimentalTestApi::class)
class DesktopFeel4UiTest {
    private object NoTokens : AppleMusicTokenSource {
        override suspend fun developerToken(): String? = null
        override suspend fun userToken(): String? = null
    }

    private fun DesktopComposeUiTest.frames(ms: Long) {
        var t = 0L
        while (t < ms) {
            mainClock.advanceTimeBy(16)
            t += 16
        }
    }

    @Test
    fun bottomBarDoesNotRecomposeOnPlaybackTicksOrLibraryOpens() {
        val player = FakeDesktopPlayer()
        val app = YoinApp(LocalStore(null), InMemorySecretStore(), NoTokens, player)
        val track = DesktopTrack("t1", DesktopSource.SUBSONIC, "Harbor Lights", "Kiri Ono", "Harbor Lights", durationMs = 240_000)
        player.play(listOf(track), 0, 10_000)
        runDesktopComposeUiTest(1280, 120) {
            mainClock.autoAdvance = false
            setContent {
                YoinDesktopTheme(SEED, ThemeMode.LIGHT) {
                    Box(Modifier.fillMaxSize()) {
                        BottomBar(app, ShellLayout.compute(1280f, false, false))
                    }
                }
            }
            frames(300)
            val before = LatencyProbe.countOf("bar")
            // 1.5 s of active playback WITH real 4 Hz player.state positionMs emissions (would previously recompose BottomBar 6-8 times).
            repeat(6) {
                player.advanceBy(250)
                frames(250)
            }
            val duringPlay = LatencyProbe.countOf("bar") - before
            assertTrue(duringPlay == 0, "BottomBar recomposed $duringPlay times during 1.5 s of 4 Hz playback ticks")

            // Unrelated store writes (clicking albums updates libraryOpens) must also recompose BottomBar 0 times.
            val beforeClick = LatencyProbe.countOf("bar")
            repeat(5) { i ->
                app.store.update { d -> d.copy(libraryOpens = d.libraryOpens + ("subsonic:album:al-$i" to (1000L + i))) }
                frames(32)
            }
            val duringClicks = LatencyProbe.countOf("bar") - beforeClick
            assertTrue(duringClicks == 0, "BottomBar recomposed $duringClicks times on libraryOpens updates")
        }
    }

    @Test
    fun searchPageShowsLocalHitsImmediatelyBeforeDebounceOrRemoteResponse() {
        val neverRemote = CompletableDeferred<SearchHits>()
        val cache = LibraryCache(null)
        val album = LibraryItem("al-harbor", ItemKind.ALBUM, DesktopSource.SUBSONIC, "Harbor Lights", "Kiri Ono")
        val song = TrackItem(DesktopTrack("s1", DesktopSource.SUBSONIC, "Harbor Walk", "Kiri Ono", "Harbor Lights"))
        cache.write(
            "acc-1", DesktopSource.SUBSONIC,
            LibraryContents(emptyList(), listOf(album), emptyList(), emptyList(), listOf(song), SearchHits()),
            persist = false,
        )
        val fakeLib = object : MusicLibrary {
            override val source = DesktopSource.SUBSONIC
            override val label = "Demo"
            override suspend fun recentlyAdded(count: Int) = emptyList<LibraryItem>()
            override suspend fun recentlyPlayed(count: Int) = emptyList<LibraryItem>()
            override suspend fun frequent(count: Int) = emptyList<LibraryItem>()
            override suspend fun albums(offset: Int, count: Int) = listOf(album)
            override suspend fun artists() = emptyList<LibraryItem>()
            override suspend fun playlists() = emptyList<LibraryItem>()
            override suspend fun songs(count: Int) = listOf(song)
            override suspend fun favorites() = SearchHits()
            override suspend fun album(id: String) = throw UnsupportedOperationException()
            override suspend fun playlist(id: String) = throw UnsupportedOperationException()
            override suspend fun artist(id: String) = throw UnsupportedOperationException()
            override suspend fun search(query: String): SearchHits = neverRemote.await()
            override suspend fun lyrics(track: TrackItem) = null
            override fun coverUrl(coverRef: String?, sizePx: Int): String? = null
            override fun close() = Unit
        }
        val app = YoinApp(LocalStore(null), InMemorySecretStore(), NoTokens, FakeDesktopPlayer(), libraryCache = cache)
        app.libraryFeed.attach("acc-1", fakeLib)
        app.searchQuery = "Harbor"
        runDesktopComposeUiTest(1280, 720) {
            mainClock.autoAdvance = false
            setContent {
                YoinDesktopTheme(SEED, ThemeMode.LIGHT) {
                    SearchPage(app, ShellLayout.compute(1280f, false, false))
                }
            }
            // Only 32 ms (< 120 ms debounce, and remote never completes): local hits are already on screen!
            frames(32)
            onAllNodesWithText("Harbor Lights").onFirst().assertExists()
            onAllNodesWithText("Harbor Walk").onFirst().assertExists()
        }
    }

    companion object {
        const val SEED = 0xFF6750A4.toInt()
    }
}
