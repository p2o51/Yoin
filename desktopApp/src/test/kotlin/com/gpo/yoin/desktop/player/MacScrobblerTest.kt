package com.gpo.yoin.desktop.player

import com.gpo.yoin.shared.scrobble.ScrobbleSnapshot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/**
 * Play reporting on the Mac ([MacScrobbler], Mac 0.8 WP5): "now playing" (scrobble submission=false) as a song
 * starts, the play (submission=true, dated when it started) at Android's threshold, plays heard offline kept and sent
 * when the server answers again.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MacScrobblerTest {
    private class FakeTarget(override val profileId: String) : ScrobbleTarget {
        val nowPlaying = mutableListOf<String>()
        val submitted = mutableListOf<PendingScrobble>()
        var offline = false
        var rejects = emptySet<String>()
        var reports = false
        val reported = mutableListOf<String>()

        override suspend fun supportsPlaybackReport() = reports

        override suspend fun reportPlayback(songId: String, state: com.gpo.yoin.shared.scrobble.PlaybackReportState, positionMs: Long) {
            if (offline) throw java.io.IOException("offline")
            reported += "$songId:${state.wire}"
        }

        override suspend fun nowPlaying(songId: String) {
            if (offline) throw java.io.IOException("offline")
            nowPlaying += songId
        }

        override suspend fun submit(play: PendingScrobble) {
            if (offline) throw java.io.IOException("offline")
            if (play.songId in rejects) throw ScrobbleRejectedException("song not found")
            submitted += play
        }
    }

    private val wallStart = 1_765_000_000_000L
    private var pending = emptyList<PendingScrobble>()

    private fun TestScope.scrobbler(target: () -> ScrobbleTarget?) = MacScrobbler(
        backgroundScope,
        loadPending = { pending },
        savePending = { pending = it },
        target = target,
        monotonicMs = { testScheduler.currentTime },
        wallMs = { wallStart + testScheduler.currentTime },
    )

    private fun TestScope.snap(song: String, playing: Boolean = true, key: String = "1:0", account: String = "nd", dur: Long = 200_000) =
        ScrobbleSnapshot(account, song, key, playing, testScheduler.currentTime, dur)

    @Test
    fun nowPlayingAtTheStartAndThePlayAtHalfTheSong() = runTest {
        val target = FakeTarget("nd")
        val s = scrobbler { target }
        s.onState(snap("a"))
        runCurrent()
        assertEquals(listOf("a"), target.nowPlaying)
        assertTrue(target.submitted.isEmpty())
        advanceTimeBy(99_000)
        runCurrent()
        assertTrue(target.submitted.isEmpty(), "not yet half")
        advanceTimeBy(1_500) // nothing else changes: the scrobbler's own timer counts it
        runCurrent()
        assertEquals(listOf(PendingScrobble("nd", "a", wallStart)), target.submitted)
        assertTrue(pending.isEmpty())
    }

    @Test
    fun aPauseDoesNotCountAndAShortSongNever() = runTest {
        val target = FakeTarget("nd")
        val s = scrobbler { target }
        s.onState(snap("a"))
        advanceTimeBy(60_000)
        s.onState(snap("a", playing = false))
        advanceTimeBy(600_000)
        runCurrent()
        assertTrue(target.submitted.isEmpty())
        s.onState(snap("short", key = "2:0", dur = 25_000))
        advanceTimeBy(30_000)
        runCurrent()
        assertTrue(target.submitted.isEmpty(), "30 s or shorter never counts")
    }

    @Test
    fun aRepeatCountsAgain() = runTest {
        val target = FakeTarget("nd")
        val s = scrobbler { target }
        s.onState(snap("a", key = "1:0", dur = 60_000))
        advanceTimeBy(31_000)
        runCurrent()
        s.onState(snap("a", key = "1:1", dur = 60_000)) // repeat one: the same entry, a new play
        advanceTimeBy(31_000)
        runCurrent()
        assertEquals(2, target.submitted.size)
        assertEquals(listOf("a", "a"), target.nowPlaying)
    }

    @Test
    fun playsHeardOfflineAreKeptAndSentLater() = runTest {
        val target = FakeTarget("nd").apply { offline = true }
        val s = scrobbler { target }
        s.onState(snap("a", key = "1:0", dur = 60_000))
        advanceTimeBy(31_000)
        s.onState(snap("b", key = "2:0", dur = 60_000))
        advanceTimeBy(31_000)
        s.onState(null)
        runCurrent()
        assertEquals(listOf("a", "b"), pending.map { it.songId })
        assertTrue(target.nowPlaying.isEmpty(), "now playing is live or nothing")
        target.offline = false
        s.flush()
        runCurrent()
        assertEquals(listOf("a", "b"), target.submitted.map { it.songId })
        assertEquals(wallStart, target.submitted[0].timeMs, "dated when it was heard")
        assertTrue(pending.isEmpty())
    }

    @Test
    fun aPlayGoesOnlyToItsOwnAccountAndARefusedOneIsDropped() = runTest {
        var target: FakeTarget? = FakeTarget("other")
        val s = scrobbler { target }
        s.onState(snap("a", dur = 60_000))
        advanceTimeBy(31_000)
        runCurrent()
        assertTrue(target!!.submitted.isEmpty())
        assertEquals(1, pending.size, "kept for the account it was heard on")
        target = FakeTarget("nd").apply { rejects = setOf("a") }
        s.flush()
        runCurrent()
        assertTrue(pending.isEmpty(), "the server no longer has it: dropped, not retried forever")
        assertTrue(target.submitted.isEmpty())
    }

    @Test
    fun aServerWithPlaybackReportHearsEachStateAndPlaysStillCountThroughScrobble() = runTest {
        val target = FakeTarget("nd").apply { reports = true }
        val s = scrobbler { target }
        s.onState(snap("a", dur = 60_000))
        runCurrent()
        assertEquals(listOf("a:starting", "a:playing"), target.reported)
        assertTrue(target.nowPlaying.isEmpty(), "reportPlayback stands in for scrobble's now playing")
        advanceTimeBy(10_000)
        s.onState(snap("a", playing = false, dur = 60_000))
        runCurrent()
        advanceTimeBy(5_000)
        s.onState(snap("a", playing = true, dur = 60_000).copy(positionMs = 10_000))
        runCurrent()
        advanceTimeBy(25_000)
        runCurrent()
        s.onState(null)
        runCurrent()
        assertEquals(listOf("a:starting", "a:playing", "a:paused", "a:playing", "a:stopped"), target.reported)
        assertEquals(listOf("a"), target.submitted.map { it.songId }, "the play itself still goes through scrobble")
    }

    @Test
    fun aPlainSubsonicServerHearsNowPlayingOnly() = runTest {
        val target = FakeTarget("nd")
        val s = scrobbler { target }
        s.onState(snap("a"))
        runCurrent()
        s.onState(snap("a", playing = false))
        s.onState(null)
        runCurrent()
        assertEquals(listOf("a"), target.nowPlaying)
        assertTrue(target.reported.isEmpty())
    }
}
