package com.gpo.yoin.desktop.app

import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.LyricsProviders
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.data.trackKey
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.shared.data.lyrics.LyricFetchException
import com.gpo.yoin.shared.data.lyrics.LyricsResult
import com.gpo.yoin.shared.data.lyrics.LyricsTranslationResult
import com.gpo.yoin.shared.data.model.LyricLine
import com.gpo.yoin.shared.data.model.Lyrics
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest

/** Lyrics that couldn't be looked up for lack of a network are looked up again the next time the song comes round. */
@OptIn(ExperimentalCoroutinesApi::class)
class DesktopLyricsOfflineTest {
    private val song = DesktopTrack("s1", DesktopSource.SUBSONIC, "Paper Lanterns", "Kiri Ono", "Harbor Lights", null, 200_000)
    private val other = DesktopTrack("s2", DesktopSource.SUBSONIC, "Second", "Kiri Ono", "Harbor Lights", null, 200_000)
    private val lines = Lyrics(true, listOf(LyricLine(1_000L, "one"), LyricLine(2_000L, "two")))

    private class Providers(private val lines: Lyrics) : LyricsProviders {
        var online = false

        /** Songs no provider has lyrics for. */
        val without = mutableSetOf<String>()
        val asked = mutableListOf<String>()

        override suspend fun autoFetch(title: String, artist: String, durationMs: Long?): LyricsResult? {
            asked += title
            if (!online) throw LyricFetchException("Network error")
            return if (title in without) null else LyricsResult("x", lines, "qq", "qq-1")
        }
        override fun servesNative(providerName: String, targetLanguage: String) = false
        override fun switchCandidates(currentProviderName: String, targetLanguage: String) = emptyList<String>()
        override suspend fun translation(providerName: String, providerSongId: String?, title: String, artist: String): LyricsTranslationResult? = null
    }

    private var playing: DesktopTrack? = null

    private fun TestScope.tools(providers: Providers, server: suspend (TrackItem) -> Lyrics? = { null }) = DesktopLyrics(
        scope = this, store = LocalStore(null), providers = { providers }, serverLyrics = server,
        playing = { playing }, keyOf = { trackKey(it) }, translationLanguage = { "zh-Hans" },
        snack = { _, _, _, _ -> }, copyText = {}, clock = { 42L },
        io = StandardTestDispatcher(testScheduler), prefetchSettleMs = 2_000L,
    )

    private fun DesktopLyrics.play(t: DesktopTrack) {
        playing = t
        onSongChanged(TrackItem(t))
    }

    @Test
    fun aSongPlayedOfflineHasItsLyricsOnceBackOnline() = runTest {
        val providers = Providers(lines)
        val tools = tools(providers)
        tools.play(song)
        advanceUntilIdle()
        assertTrue(tools.currentLines().isEmpty())
        assertEquals(listOf("Paper Lanterns"), providers.asked, "asked once while it plays, not over and over")

        providers.online = true
        tools.play(other)
        advanceUntilIdle()
        tools.play(song)
        advanceUntilIdle()
        assertEquals(listOf("one", "two"), tools.currentLines().map { it.text })
    }

    @Test
    fun aPrefetchThatFoundNoNetworkRunsAgain_andARealNoneIsKept() = runTest {
        val providers = Providers(lines).apply { without += "Second" }
        val tools = tools(providers)
        val next = listOf(TrackItem(song), TrackItem(other))
        tools.prefetch(next)
        advanceUntilIdle()
        assertEquals(listOf("Paper Lanterns", "Second"), providers.asked)

        providers.online = true
        providers.asked.clear()
        tools.prefetch(next)
        advanceUntilIdle()
        assertEquals(listOf("Paper Lanterns", "Second"), providers.asked, "both looked up again")

        // Found, and really none: neither is asked for again.
        providers.asked.clear()
        tools.prefetch(next)
        tools.play(other)
        advanceUntilIdle()
        assertEquals(emptyList(), providers.asked)
    }

    @Test
    fun aServerConnectionClosedByAnAccountSwitchStillAsksTheProviders() = runTest {
        val providers = Providers(lines).apply { online = true }
        // A closed client answers with a cancellation though nobody cancelled this lookup.
        val tools = tools(providers) { throw kotlinx.coroutines.CancellationException("client closed") }
        tools.play(song)
        advanceUntilIdle()
        assertEquals(listOf("one", "two"), tools.currentLines().map { it.text })
    }
}
