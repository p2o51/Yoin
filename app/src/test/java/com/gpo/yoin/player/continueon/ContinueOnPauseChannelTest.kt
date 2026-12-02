package com.gpo.yoin.player.continueon

import java.net.ServerSocket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ContinueOnPauseChannelTest {
    private val paused = mutableListOf<String>()

    /** What this device is on when it is asked to pause. */
    @Volatile private var nowPlaying: PausedAt? = PausedAt("t1", 42_000L)

    @Volatile private var stillNeeded = false

    private val servers = mutableListOf<ContinueOnPauseServer>()

    /**
     * Runs with a dedicated virtual-time [TestScope] for [ContinueOnPauseServer]'s expiry timer
     * so loopback socket I/O on [Dispatchers.IO] never triggers spurious virtual-clock jumps.
     */
    private fun pauseChannelTest(body: suspend (timerScope: TestScope) -> Unit) = runTest {
        val timerScope = TestScope()
        try {
            body(timerScope)
        } finally {
            servers.forEach { it.close() }
            servers.clear()
            timerScope.cancel()
        }
    }

    private fun server(
        timerScope: TestScope,
        lifetimeMs: Long = ContinueOnPauseServer.LIFETIME_MS,
    ) = ContinueOnPauseServer(
        scope = timerScope,
        onPause = { trackId ->
            synchronized(paused) { paused += trackId }
            nowPlaying
        },
        io = Dispatchers.IO,
        main = Dispatchers.IO,
        lifetimeMs = lifetimeMs,
        stillNeeded = { stillNeeded },
    ).also { servers += it }

    private fun channel(
        timerScope: TestScope,
        token: String? = null,
        of: ContinueOnPauseServer = server(timerScope),
    ): ContinueOnCursor.PauseChannel {
        val (port, secret) = requireNotNull(of.open())
        return ContinueOnCursor.PauseChannel(listOf("127.0.0.1"), port, token ?: secret)
    }

    @Test
    fun should_pauseAndSayWhere_when_tokenMatches() = pauseChannelTest { timerScope ->
        val answer = ContinueOnPauseClient.requestPause(channel(timerScope), "t1")
        assertEquals(ContinueOnPauseClient.Answer.Paused(42_000L, "t1"), answer)
        assertEquals(listOf("t1"), paused)
    }

    @Test
    fun should_sayWhichSongItIsOnByNow_when_itHasMovedOnSinceTheHandOff() = pauseChannelTest { timerScope ->
        nowPlaying = PausedAt("t6", 7_000L)
        val answer = ContinueOnPauseClient.requestPause(channel(timerScope), "t2")
        assertEquals(ContinueOnPauseClient.Answer.Paused(7_000L, "t6"), answer)
        assertEquals(listOf("t2"), paused)
    }

    @Test
    fun should_pauseWithoutAPosition_when_noSongIsLoadedAnyMore() = pauseChannelTest { timerScope ->
        nowPlaying = null
        val answer = ContinueOnPauseClient.requestPause(channel(timerScope), "t1")
        assertEquals(ContinueOnPauseClient.Answer.Paused(null), answer)
    }

    @Test
    fun should_notPause_when_tokenIsWrong() = pauseChannelTest { timerScope ->
        val answer = ContinueOnPauseClient.requestPause(channel(timerScope, token = "wrong"), "t1")
        assertEquals(ContinueOnPauseClient.Answer.Unreachable, answer)
        assertEquals(emptyList<String>(), paused)
    }

    @Test
    fun should_closeAfterOnePause_when_asked() = pauseChannelTest { timerScope ->
        val first = channel(timerScope)
        ContinueOnPauseClient.requestPause(first, "t1")
        val again = ContinueOnPauseClient.requestPause(first, "t1", connectTimeoutMs = 300)
        assertEquals(ContinueOnPauseClient.Answer.Unreachable, again)
        assertEquals(1, paused.size)
    }

    @Test
    fun should_keepTheSameToken_when_openedAgainWhileOpen() = pauseChannelTest { timerScope ->
        val srv = server(timerScope)
        val first = srv.open()
        val second = srv.open()
        assertEquals(first, second)
    }

    @Test
    fun should_stayOpenPastItsTime_when_theSongIsStillHere() = pauseChannelTest { timerScope ->
        // The system hands a cursor over long after it read it (the window had gone to the background).
        stillNeeded = true
        val channel = channel(timerScope, of = server(timerScope, lifetimeMs = 100L))
        timerScope.advanceTimeBy(600L)
        timerScope.runCurrent()
        val answer = ContinueOnPauseClient.requestPause(channel, "t1")
        assertEquals(ContinueOnPauseClient.Answer.Paused(42_000L, "t1"), answer)
    }

    @Test
    fun should_closeWhenItsTimeRunsOut_when_noSongIsHereAnyMore() = pauseChannelTest { timerScope ->
        stillNeeded = false
        val channel = channel(timerScope, of = server(timerScope, lifetimeMs = 100L))
        timerScope.advanceTimeBy(600L)
        timerScope.runCurrent()
        val answer = ContinueOnPauseClient.requestPause(channel, "t1", connectTimeoutMs = 300)
        assertEquals(ContinueOnPauseClient.Answer.Unreachable, answer)
        assertEquals(emptyList<String>(), paused)
    }

    @Test
    fun should_tieTheSocketToTheLocalNetwork_when_itHasNotConnectedYet() = pauseChannelTest { timerScope ->
        val connectedWhenBound = mutableListOf<Boolean>()
        val answer = ContinueOnPauseClient.requestPause(
            channel(timerScope),
            "t1",
            bind = { socket -> connectedWhenBound += socket.isConnected },
        )
        assertEquals(ContinueOnPauseClient.Answer.Paused(42_000L, "t1"), answer)
        assertEquals(listOf(false), connectedWhenBound)
    }

    @Test
    fun should_reportUnreachable_when_nothingListens() = pauseChannelTest {
        val port = ServerSocket(0).use { it.localPort }
        val answer = ContinueOnPauseClient.requestPause(
            ContinueOnCursor.PauseChannel(listOf("127.0.0.1"), port, "tok"),
            "t1",
            connectTimeoutMs = 300,
        )
        assertEquals(ContinueOnPauseClient.Answer.Unreachable, answer)
    }

    @Test
    fun should_parseRepliesStrictly() {
        assertEquals(ContinueOnPauseClient.Answer.Paused(5L, "t6"), ContinueOnPauseClient.parseReply("OK 5 t6"))
        // No song named: the one that was asked about.
        assertEquals(ContinueOnPauseClient.Answer.Paused(5L), ContinueOnPauseClient.parseReply("OK 5"))
        assertEquals(ContinueOnPauseClient.Answer.Paused(null), ContinueOnPauseClient.parseReply("OK -1"))
        assertNull(ContinueOnPauseClient.parseReply("NO"))
        assertNull(ContinueOnPauseClient.parseReply("OK"))
        assertNull(ContinueOnPauseClient.parseReply("OK soon t6"))
        assertNull(PauseRequest.parse("PAUSE onlytoken"))
        assertEquals(PauseRequest("a", "b"), PauseRequest.parse("PAUSE a b\n"))
    }

    @Test
    fun should_neverSendASpaceOrALineBreak_when_theSongsIdHasOne() {
        assertEquals("OK 5 t6x\n", pausedLine(PausedAt("t6 \nx", 5L)))
        assertEquals("OK 0 t6\n", pausedLine(PausedAt("t6", -3L)))
        assertEquals("OK -1\n", pausedLine(null))
        assertEquals("OK -1\n", pausedLine(PausedAt(" ", 5L)))
    }
}
