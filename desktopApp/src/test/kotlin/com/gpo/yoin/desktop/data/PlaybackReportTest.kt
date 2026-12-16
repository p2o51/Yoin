package com.gpo.yoin.desktop.data

import com.gpo.yoin.shared.data.subsonic.SubsonicClient
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/**
 * OpenSubsonic `reportPlayback` from the Mac (Android `SubsonicMusicSource.reportPlaybackState`), against a fake server
 * over HTTP: the extension asked for once and kept when the server has it, asked again after ten minutes when it hasn't,
 * and the report's parameters as Android sends them (a report never counts a play).
 */
class PlaybackReportTest {
    private val server = FakeSubsonicServer()
    private val library = SubsonicLibrary(SubsonicClient(server.url, "demo", "token", "salt"), "test")

    @AfterTest
    fun tearDown() {
        library.close()
        server.close()
    }

    @Test
    fun aServerWithTheExtensionIsAskedOnceAndHearsTheReport() = runBlocking<Unit> {
        server.extensions += "playbackReport"
        assertTrue(library.supportsPlaybackReport(nowMs = 0))
        assertTrue(library.supportsPlaybackReport(nowMs = 60 * 60_000))
        assertEquals(1, server.extensionCalls)
        library.reportPlayback("s1", "paused", 42_000)
        assertEquals<List<List<String?>>>(listOf(listOf("s1", "paused", "42000", "true")), server.playbackReports.toList())
    }

    @Test
    fun aPlainServerIsAskedAgainOnlyAfterTenMinutes() = runBlocking<Unit> {
        assertFalse(library.supportsPlaybackReport(nowMs = 0))
        assertFalse(library.supportsPlaybackReport(nowMs = 9 * 60_000))
        assertEquals(1, server.extensionCalls)
        server.extensions += "playbackReport"
        assertTrue(library.supportsPlaybackReport(nowMs = 11 * 60_000))
        assertEquals(2, server.extensionCalls)
    }
}
