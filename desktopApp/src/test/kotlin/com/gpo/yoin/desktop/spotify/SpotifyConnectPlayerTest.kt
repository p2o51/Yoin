package com.gpo.yoin.desktop.spotify

import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.desktop.player.PlayContext
import com.gpo.yoin.desktop.player.PlayMode
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Yoin as a Spotify Connect remote, against [FakeSpotifyServer]: starts (context, offset, device, fallback), the
 * transport commands, play-mode mapping, volume, queue additions, following Spotify by polling, 429 backoff,
 * device transfer, and the Premium / no-device failures.
 */
class SpotifyConnectPlayerTest {
    private val server = FakeSpotifyServer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val http = JdkSpotifyHttp()
    private val api = SpotifyApi(
        SpotifyTransport(http, SpotifyAuthService(http, server.base), SpotifyTokens("at-1", "rt-1", Long.MAX_VALUE, SpotifyAuthConfig.SCOPES, "c")),
        server.base,
    )
    private val events = mutableListOf<SpotifyEvent>()
    private val fast = SpotifyPollIntervals(playingMs = 150, pausedMs = 150, idleMs = 150, hiddenMs = 150, errorMs = 150, settleMs = 50, startGuardMs = 2_000, wakeEveryMs = 50, wakeForMs = 3_000)

    private fun player(intervals: SpotifyPollIntervals = fast): SpotifyConnectPlayer {
        val p = SpotifyConnectPlayer(scope, localNames = { listOf("Test Mac") }, intervals = intervals)
        scope.launch { p.events.collect { synchronized(events) { events += it } } }
        p.attach(api)
        return p
    }

    @AfterTest
    fun tearDown() {
        scope.cancel()
        server.close()
    }

    private fun track(id: String) = DesktopTrack("spotify:track:$id", DesktopSource.SPOTIFY_CONNECT, "Song $id", "Artist One", "Album", durationMs = 200_000)
    private val album1 = (1..4).map { track("t1$it") }

    private suspend fun until(what: String, timeoutMs: Long = 4_000, check: () -> Boolean) {
        try {
            withTimeout(timeoutMs) { while (!check()) delay(20) }
        } catch (e: Exception) {
            throw AssertionError("timed out waiting for $what; requests: ${server.requests.map { "${it.method} ${it.path} ${it.query}" }}")
        }
    }

    private fun json(body: String) = Json.parseToJsonElement(body).jsonObject

    @Test
    fun should_startTheAlbumContextAtTheSongOnThisMac_when_playingFromAnAlbum() = runBlocking {
        val p = player()
        p.setPlayMode(PlayMode.SHUFFLE)
        p.play(album1, 2, 0, PlayContext.Album("alb1"))
        until("the start") { server.calls("me/player/play", "PUT").isNotEmpty() }
        val start = server.calls("me/player/play", "PUT").single()
        // No device was active: the Spotify app on this Mac (its name is the Mac's).
        assertEquals("dev-mac", start.query["device_id"])
        val body = json(start.body)
        assertEquals("spotify:album:alb1", body["context_uri"]!!.jsonPrimitive.content)
        assertEquals("spotify:track:t13", body["offset"]!!.jsonObject["uri"]!!.jsonPrimitive.content)
        // Yoin's mode follows the start (Android applyPlayMode): shuffle on, repeat context.
        until("the mode") { server.calls("me/player/repeat").isNotEmpty() }
        assertEquals("true", server.calls("me/player/shuffle").single().query["state"])
        assertEquals("context", server.calls("me/player/repeat").single().query["state"])
        until("playing") { p.state.value.isPlaying && p.state.value.playingOn == "Test Mac" }
        assertEquals("spotify:track:t13", p.state.value.current?.id)
        assertFalse(p.state.value.queueEditable)
    }

    @Test
    fun should_fallBackToThePlainList_when_theContextIsRefused() = runBlocking {
        server.failContext = true
        val p = player()
        p.play(album1, 1, 0, PlayContext.Album("alb1"))
        until("two starts") { server.calls("me/player/play", "PUT").size >= 2 }
        val second = json(server.calls("me/player/play", "PUT")[1].body)
        assertEquals(4, second["uris"].toString().split(',').size)
        assertEquals("1", second["offset"]!!.jsonObject["position"]!!.jsonPrimitive.content)
        until("playing t12") { p.state.value.isPlaying && p.state.value.current?.id == "spotify:track:t12" }
    }

    @Test
    fun should_sendEachTransportCommand_when_theBarIsUsed() = runBlocking {
        val p = player()
        p.play(album1, 0, 0, PlayContext.Album("alb1"))
        until("playing") { p.state.value.isPlaying && server.playing }
        p.pause()
        until("paused") { !server.playing }
        assertFalse(p.state.value.isPlaying)
        p.resume()
        until("resumed") { server.playing }
        p.next()
        until("next") { server.trackUri == "spotify:track:t12" }
        until("state follows") { p.state.value.current?.id == "spotify:track:t12" }
        p.seekTo(42_000)
        until("seek") { server.calls("me/player/seek").isNotEmpty() }
        assertEquals("42000", server.calls("me/player/seek").single().query["position_ms"])
        // Past 3 s, Previous goes back to the song's start (as the Mac's own player)…
        until("at 42 s") { p.state.value.positionMs >= 42_000 }
        p.previous()
        until("restart") { server.calls("me/player/seek").any { it.query["position_ms"] == "0" } }
        assertTrue(server.calls("me/player/previous").isEmpty())
        // …and near the start, to the song before.
        until("near the start") { p.state.value.positionMs < 3_000 }
        p.previous()
        until("previous") { server.calls("me/player/previous", "POST").isNotEmpty() }
        assertEquals(listOf("dev-mac"), server.calls("me/player/pause").map { it.query["device_id"] })
    }

    @Test
    fun should_mapYoinsModesToShuffleAndRepeat_when_theModeChanges() = runBlocking {
        val p = player()
        p.play(album1, 0, 0, PlayContext.Album("alb1"))
        until("mode applied") { server.calls("me/player/repeat").isNotEmpty() }
        val before = server.requests.size
        p.setPlayMode(PlayMode.REPEAT_ONE)
        until("repeat track") { server.repeat == "track" }
        // Shuffle was already off: only the setting that differs goes out.
        assertTrue(server.requests.drop(before).none { it.path.endsWith("/shuffle") })
        p.setPlayMode(PlayMode.SHUFFLE_REPEAT_ONE)
        until("shuffle on") { server.shuffle }
        until("state shows it") { p.state.value.playMode == PlayMode.SHUFFLE_REPEAT_ONE }
        assertEquals(PlayMode.SHUFFLE, playModeOf(true, "context"))
        assertEquals(PlayMode.REPEAT_OFF, playModeOf(false, "off"))
        assertEquals("off", PlayMode.REPEAT_OFF.spotifyRepeat())
    }

    @Test
    fun should_setTheDevicesVolume_when_theSliderSettles() = runBlocking {
        val p = player()
        p.play(album1, 0, 0, PlayContext.Album("alb1"))
        until("playing") { server.playing }
        p.setVolume(0.1f)
        p.setVolume(0.25f)
        p.setVolume(0.4f)
        until("volume") { server.calls("me/player/volume").isNotEmpty() }
        delay(300)
        // Debounced: one call, with the last value.
        assertEquals(listOf("40"), server.calls("me/player/volume").map { it.query["volume_percent"] })
        assertEquals(40, server.devices.first { it.id == "dev-mac" }.volume)
    }

    @Test
    fun should_appendToSpotifysQueue_when_playNextOrAddToQueue() = runBlocking {
        val p = player()
        p.play(album1, 0, 0, PlayContext.Album("alb1"))
        until("playing") { server.playing }
        p.playNext(listOf(track("t21")))
        p.addToQueue(listOf(track("t22")))
        until("queued") { server.calls("me/player/queue", "POST").size == 2 }
        assertEquals(listOf("spotify:track:t21", "spotify:track:t22"), server.calls("me/player/queue", "POST").map { it.query["uri"] })
        val s = p.state.value
        // Both after the current song, in the order added (Spotify only appends), marked as the user's.
        assertEquals(listOf("t11", "t21", "t22", "t12"), s.queue.take(4).map { it.id.substringAfterLast(':') })
        assertTrue(s.isQueued(1) && s.isQueued(2) && !s.isQueued(3))
        // Read only: removing does nothing.
        p.removeAt(1)
        assertEquals(s.queue, p.state.value.queue)
        // And Spotify plays them next.
        p.next()
        until("queued song plays") { p.state.value.current?.id == "spotify:track:t21" }
    }

    @Test
    fun should_followSpotify_when_itPlaysSomethingElse() = runBlocking {
        val p = player()
        // Started in the Spotify app: Yoin adopts Spotify's own queue.
        server.activeDevice = "dev-kitchen"
        server.context = listOf("spotify:track:t21", "spotify:track:t22", "spotify:track:t23")
        server.trackUri = "spotify:track:t22"
        server.progressMs = 30_000
        server.playing = true
        until("adopted") { p.state.value.current?.id == "spotify:track:t22" }
        val s = p.state.value
        assertEquals("Kitchen", s.playingOn)
        assertTrue(s.isPlaying)
        assertEquals(listOf("t22", "t23"), s.queue.map { it.id.substringAfterLast(':') })
        assertEquals(30_000, s.positionMs)
        server.trackUri = "spotify:track:t23"
        until("moved on") { p.state.value.current?.id == "spotify:track:t23" }
        server.activeDevice = null
        until("stopped") { !p.state.value.isPlaying && p.state.value.playingOn == null }
    }

    @Test
    fun should_waitForRetryAfter_when_pollingIsRateLimited() = runBlocking {
        server.activeDevice = "dev-mac"
        server.retryAfterSeconds = 1
        server.rateLimitNext.set(1)
        player()
        until("the 429") { server.calls("me/player", "GET").isNotEmpty() }
        val limitedAt = server.calls("me/player", "GET").first().atMs
        until("next read", timeoutMs = 3_000) { server.calls("me/player", "GET").size >= 2 }
        val nextAt = server.calls("me/player", "GET")[1].atMs
        assertTrue(nextAt - limitedAt >= 950, "read again after ${nextAt - limitedAt} ms")
    }

    @Test
    fun should_moveThePlayback_when_aDeviceIsPicked() = runBlocking {
        val p = player()
        p.play(album1, 0, 0, PlayContext.Album("alb1"))
        until("playing") { server.playing && p.state.value.isPlaying }
        p.refreshDevices()
        until("devices") { p.devices.value.loaded }
        assertEquals("dev-mac", p.devices.value.thisMacId)
        p.chooseDevice("dev-kitchen")
        until("transfer") { server.calls("me/player", "PUT").isNotEmpty() }
        val body = json(server.calls("me/player", "PUT").single().body)
        assertEquals("[\"dev-kitchen\"]", body["device_ids"].toString())
        assertEquals("true", body["play"]!!.jsonPrimitive.content)
        until("state follows") { p.state.value.playingOn == "Kitchen" }
    }

    @Test
    fun should_sayPremiumIsRequired_when_aFreeAccountPlays() = runBlocking {
        server.premium = false
        val p = player()
        p.play(album1, 0, 0, PlayContext.Album("alb1"))
        until("the event") { synchronized(events) { SpotifyEvent.PREMIUM_REQUIRED in events } }
        // Premium won't change with the plain list: one start only.
        assertEquals(1, server.calls("me/player/play", "PUT").size)
        assertFalse(p.state.value.isPlaying)
        assertEquals(SpotifyEvent.PREMIUM_REQUIRED, SpotifyConnectPlayer.eventFor(SpotifyApiException(403, "PREMIUM_REQUIRED", "x")))
    }

    @Test
    fun should_offerToOpenSpotifyAndPlayOnceItIsThere_when_noDeviceIsAvailable() = runBlocking {
        server.devices.clear()
        val p = player()
        p.play(album1, 1, 0, PlayContext.Album("alb1"))
        until("no device") { synchronized(events) { SpotifyEvent.NO_DEVICE in events } }
        assertTrue(server.calls("me/player/play", "PUT").isEmpty())
        var launched = 0
        // The user clicked Open Spotify: the app starts and its device shows up.
        p.wakeSpotify { launched++; server.devices += FakeSpotifyServer.Device("dev-mac", "Test Mac") }
        assertEquals(1, launched)
        until("the waiting start runs") { server.calls("me/player/play", "PUT").isNotEmpty() }
        assertEquals("dev-mac", server.calls("me/player/play", "PUT").single().query["device_id"])
        until("playing t12") { p.state.value.isPlaying && p.state.value.current?.id == "spotify:track:t12" }
    }

    @Test
    fun should_askToPickADevice_when_devicesExistButNoneIsThisMacOrActive() = runBlocking {
        server.devices.removeIf { it.id == "dev-mac" }
        val p = player()
        p.play(album1, 0, 0, PlayContext.Album("alb1"))
        until("pick") { synchronized(events) { SpotifyEvent.PICK_DEVICE in events } }
        p.chooseDevice("dev-kitchen")
        until("start on the pick") { server.calls("me/player/play", "PUT").isNotEmpty() }
        assertEquals("dev-kitchen", server.calls("me/player/play", "PUT").single().query["device_id"])
    }

    @Test
    fun should_restartTheContextAtTheRow_when_aQueueRowIsClicked() = runBlocking {
        val p = player()
        p.play(album1, 0, 0, PlayContext.Album("alb1"))
        until("playing") { p.state.value.isPlaying }
        p.skipToIndex(3)
        until("restart") { server.calls("me/player/play", "PUT").size == 2 }
        val body = json(server.calls("me/player/play", "PUT")[1].body)
        assertEquals("spotify:album:alb1", body["context_uri"]!!.jsonPrimitive.content)
        assertEquals("spotify:track:t14", body["offset"]!!.jsonObject["uri"]!!.jsonPrimitive.content)
    }

    @Test
    fun should_windowLongListsAsAndroid_when_startingAPlainList() {
        assertEquals(0 until 100, startWindow(250, 10))
        assertEquals(30 until 130, startWindow(250, 50))
        assertEquals(150 until 250, startWindow(250, 240))
        assertTrue(startWindow(3, 5).isEmpty())
        val attempts = spotifyStartAttempts(PlayContext.Playlist("pl"), album1, 2) { _, i -> i + 10 }
        assertEquals(SpotifyStartAttempt.Context("spotify:playlist:pl", offsetUri = null, offsetPosition = 12), attempts.first())
        assertEquals(SpotifyStartAttempt.Context(SPOTIFY_LIKED_SONGS_CONTEXT_URI, offsetUri = "spotify:track:t11"), spotifyStartAttempts(PlayContext.LikedSongs, album1, 0).first())
        assertNull(spotifyStartAttempts(null, album1, 0).firstOrNull { it is SpotifyStartAttempt.Context })
    }
}
