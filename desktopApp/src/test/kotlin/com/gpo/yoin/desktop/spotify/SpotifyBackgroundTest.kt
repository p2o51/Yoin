package com.gpo.yoin.desktop.spotify

import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.desktop.player.PlayContext
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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
 * Settings › "Play through Spotify in the background (hidden)": the hide rule, the watch that keeps a Spotify Yoin
 * started hidden, and the player's start through it — launch, wait for the device, transfer, play — against
 * [FakeSpotifyServer] and a fake Spotify app ([FakeApp]). Nothing here launches, hides or reads the real Spotify app.
 */
class SpotifyBackgroundTest {
    /** The Spotify app as the Mac would show it; [onLaunch] stands for its Connect device appearing. */
    private class FakeApp : SpotifyAppHost {
        override var supported = true
        @Volatile var isInstalled = true
        @Volatile var result = SpotifyAppLaunch.STARTED
        @Volatile var state: SpotifyAppState? = null
        @Volatile var inputAgeS = Double.POSITIVE_INFINITY
        @Volatile var onLaunch: () -> Unit = {}
        val launches = AtomicInteger()
        val hides = AtomicInteger()

        override fun installed() = isInstalled
        override fun launchHidden(): SpotifyAppLaunch {
            launches.incrementAndGet()
            if (result == SpotifyAppLaunch.STARTED) state = SpotifyAppState(hidden = true, active = false, windowOnScreen = false)
            onLaunch()
            return result
        }
        override fun state() = state
        override fun hide() {
            hides.incrementAndGet()
            state = state?.copy(hidden = true, active = false, windowOnScreen = false)
        }
        override fun secondsSinceUserInput() = inputAgeS
    }

    private val server = FakeSpotifyServer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val http = JdkSpotifyHttp()
    private val api = SpotifyApi(
        SpotifyTransport(http, SpotifyAuthService(http, server.base), SpotifyTokens("at-1", "rt-1", Long.MAX_VALUE, SpotifyAuthConfig.SCOPES, "c")),
        server.base,
    )
    private val events = mutableListOf<SpotifyEvent>()
    private val fast = SpotifyPollIntervals(
        playingMs = 150, pausedMs = 150, idleMs = 150, hiddenMs = 150, errorMs = 150, settleMs = 50, startGuardMs = 2_000,
        wakeEveryMs = 50, wakeForMs = 3_000, backgroundForMs = 1_500,
    )
    private val app = FakeApp()

    @Volatile
    private var settingOn = true

    private fun background(rule: SpotifyHideRule = SpotifyHideRule(), yoinInput: () -> Double = { Double.POSITIVE_INFINITY }) =
        SpotifyBackground(scope, app, enabled = { settingOn }, rule = rule, yoinInputAgeS = yoinInput, watchEveryMs = 20, hideSettleMs = 40)

    private fun player(bg: SpotifyBackground? = background(), names: List<String> = listOf("Test Mac")): SpotifyConnectPlayer {
        val p = SpotifyConnectPlayer(scope, localNames = { names }, intervals = fast, background = bg)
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
            throw AssertionError("timed out waiting for $what; requests: ${server.requests.map { "${it.method} ${it.path} ${it.query}" }}; events: $events")
        }
    }

    private fun saw(e: SpotifyEvent) = synchronized(events) { e in events }

    /** Spotify isn't running: no device at all until Yoin starts it; its device shows up a moment later. */
    private fun spotifyNotRunning(name: String = "Test Mac", afterMs: Long = 150) {
        server.devices.clear()
        app.onLaunch = {
            scope.launch {
                delay(afterMs)
                server.devices += FakeSpotifyServer.Device("dev-mac", name)
            }
        }
    }

    // ------------------------------------------------------------------------------------------- the rule

    private val showing = SpotifyAppState(hidden = false, active = true, windowOnScreen = true)
    private val tucked = SpotifyAppState(hidden = true, active = false, windowOnScreen = false)
    private val rule = SpotifyHideRule(launchWindowMs = 20_000, userInputGraceS = 1.5, sameInputS = 0.15, maxHides = 3)

    @Test
    fun should_hideSpotify_when_itShowsItselfDuringTheLaunchWindow() {
        assertEquals(SpotifyHideRule.Step.HIDE, rule.next(showing, 3_000, inputAgeS = 60.0, yoinInputAgeS = 60.0, hides = 0))
        // A window on screen without coming forward counts too.
        assertEquals(SpotifyHideRule.Step.HIDE, rule.next(SpotifyAppState(hidden = false, active = false, windowOnScreen = true), 3_000, 60.0, 60.0, 0))
        // Hidden and in the back: keep watching.
        assertEquals(SpotifyHideRule.Step.WATCH, rule.next(tucked, 3_000, 0.1, 60.0, 0))
    }

    @Test
    fun should_neverHide_when_theLaunchWindowIsOverOrSpotifyQuit() {
        assertEquals(SpotifyHideRule.Step.STOP, rule.next(showing, 20_000, 60.0, 60.0, 0))
        assertEquals(SpotifyHideRule.Step.STOP, rule.next(null, 1_000, 60.0, 60.0, 0))
    }

    @Test
    fun should_keepWatching_when_theLaunchedAppIsNotListedYet() {
        // Real Mac (12-15 session): right after the launch Spotify isn't in the running apps yet; giving up then left
        // its window open. Not seen yet = keep looking; seen and then gone = it quit.
        assertEquals(SpotifyHideRule.Step.WATCH, rule.next(null, 300, 60.0, 60.0, 0, seenRunning = false))
        assertEquals(SpotifyHideRule.Step.STOP, rule.next(null, 3_000, 60.0, 60.0, 0, seenRunning = true))
        assertEquals(SpotifyHideRule.Step.STOP, rule.next(null, 20_000, 60.0, 60.0, 0, seenRunning = false))
    }

    @Test
    fun should_leaveSpotifyOpen_when_theUserJustSwitchedToIt() {
        // A click outside Yoin 0.3 s ago (Yoin's own last click was 4 s ago): a Dock click, ⌘-Tab. Watching stops.
        assertEquals(SpotifyHideRule.Step.STOP, rule.next(showing, 5_000, inputAgeS = 0.3, yoinInputAgeS = 4.0, hides = 0))
        // Yoin's own window unknown: any fresh input after the launch is the user's.
        assertEquals(SpotifyHideRule.Step.STOP, rule.next(showing, 5_000, 0.3, Double.POSITIVE_INFINITY, 0))
    }

    @Test
    fun should_stillHide_when_theLastInputWentToYoinOrCameBeforeTheLaunch() {
        // The click went to Yoin's own window (both clocks agree).
        assertEquals(SpotifyHideRule.Step.HIDE, rule.next(showing, 5_000, inputAgeS = 0.3, yoinInputAgeS = 0.32, hides = 0))
        // The click that played the song, 1.2 s ago, before Spotify was started 1 s ago.
        assertEquals(SpotifyHideRule.Step.HIDE, rule.next(showing, 1_000, inputAgeS = 1.2, yoinInputAgeS = 60.0, hides = 0))
    }

    @Test
    fun should_giveUp_when_spotifyKeepsComingBack() {
        assertEquals(SpotifyHideRule.Step.HIDE, rule.next(showing, 5_000, 60.0, 60.0, hides = 2))
        assertEquals(SpotifyHideRule.Step.STOP, rule.next(showing, 5_000, 60.0, 60.0, hides = 3))
    }

    // -------------------------------------------------------------------------------------- the watch

    @Test
    fun should_hideASpotifyYoinStarted_when_itsWindowAppears() = runBlocking {
        val bg = background(SpotifyHideRule(launchWindowMs = 2_000))
        assertEquals(SpotifyAppLaunch.STARTED, bg.launch())
        assertTrue(bg.watching)
        delay(100)
        assertEquals(0, app.hides.get())
        app.state = showing
        until("hidden") { app.hides.get() == 1 && app.state?.showing == false }
        // The launch window ends: Spotify is the user's from then on.
        until("watch over", timeoutMs = 3_000) { !bg.watching }
        app.state = showing
        delay(150)
        assertEquals(1, app.hides.get())
    }

    @Test
    fun should_neverHideSpotify_when_itWasAlreadyRunning() = runBlocking {
        app.result = SpotifyAppLaunch.ALREADY_RUNNING
        app.state = showing
        val bg = background()
        assertEquals(SpotifyAppLaunch.ALREADY_RUNNING, bg.launch())
        assertFalse(bg.watching)
        delay(150)
        assertEquals(0, app.hides.get())
    }

    @Test
    fun should_stopHiding_when_theUserOpensSpotifyOrSwitchesToIt() = runBlocking {
        val bg = background()
        bg.launch()
        bg.stopHiding()
        app.state = showing
        delay(150)
        assertEquals(0, app.hides.get())

        // Started again; this time the user clicks Spotify's Dock icon (input outside Yoin, just now).
        val bg2 = background()
        bg2.launch()
        delay(200)
        app.inputAgeS = 0.05
        app.state = showing
        until("watch stops") { !bg2.watching }
        assertEquals(0, app.hides.get())
    }

    @Test
    fun should_beReadyOnlyWithTheSettingOnASupportedMacAndSpotifyInstalled() {
        val bg = background()
        assertTrue(bg.ready())
        settingOn = false
        assertFalse(bg.ready())
        settingOn = true
        app.isInstalled = false
        assertFalse(bg.ready())
        app.isInstalled = true
        app.supported = false
        assertFalse(bg.ready())
        assertFalse(SpotifyBackground(scope, NoSpotifyAppHost, enabled = { true }).ready())
    }

    // ------------------------------------------------------------------------------- the player

    @Test
    fun should_startSpotifyHiddenTransferAndPlay_when_nothingIsPlayingAndTheSettingIsOn() = runBlocking {
        spotifyNotRunning()
        val p = player()
        p.play(album1, 1, 0, PlayContext.Album("alb1"))
        until("the start on this Mac") { server.calls("me/player/play", "PUT").isNotEmpty() }
        assertEquals(1, app.launches.get())
        assertTrue(saw(SpotifyEvent.STARTING_IN_BACKGROUND))
        assertFalse(saw(SpotifyEvent.NO_DEVICE))
        // Playback moved to the new device first (not playing yet), then the album started there.
        val transfer = server.calls("me/player", "PUT").single()
        assertEquals("[\"dev-mac\"]", Json.parseToJsonElement(transfer.body).jsonObject["device_ids"].toString())
        assertEquals("false", Json.parseToJsonElement(transfer.body).jsonObject["play"]!!.jsonPrimitive.content)
        val start = server.calls("me/player/play", "PUT").single()
        assertTrue(start.atMs >= transfer.atMs)
        assertEquals("dev-mac", start.query["device_id"])
        until("playing t12") { p.state.value.isPlaying && p.state.value.current?.id == "spotify:track:t12" }
    }

    @Test
    fun should_behaveAsBefore_when_theSettingIsOff() = runBlocking {
        settingOn = false
        spotifyNotRunning()
        val p = player()
        p.play(album1, 0, 0, PlayContext.Album("alb1"))
        until("no device") { saw(SpotifyEvent.NO_DEVICE) }
        delay(200)
        assertEquals(0, app.launches.get())
        assertTrue(server.calls("me/player/play", "PUT").isEmpty())
        assertFalse(saw(SpotifyEvent.STARTING_IN_BACKGROUND))
    }

    @Test
    fun should_offerToOpenSpotify_when_spotifyIsNotInstalled() = runBlocking {
        app.isInstalled = false
        spotifyNotRunning()
        val p = player()
        p.play(album1, 0, 0, PlayContext.Album("alb1"))
        until("no device") { saw(SpotifyEvent.NO_DEVICE) }
        assertEquals(0, app.launches.get())
    }

    @Test
    fun should_notStartSpotify_when_aDeviceIsAlreadyPlayingOrThisMacIsListed() = runBlocking {
        server.activeDevice = "dev-kitchen"
        val p = player()
        p.play(album1, 0, 0, PlayContext.Album("alb1"))
        until("start") { server.calls("me/player/play", "PUT").isNotEmpty() }
        assertEquals("dev-kitchen", server.calls("me/player/play", "PUT").single().query["device_id"])
        server.activeDevice = null
        // A fresh player: nothing active, but this Mac's Spotify is running (listed): it plays there, no launch.
        val q = player()
        q.play(album1, 0, 0, PlayContext.Album("alb1"))
        until("second start") { server.calls("me/player/play", "PUT").size == 2 }
        assertEquals("dev-mac", server.calls("me/player/play", "PUT")[1].query["device_id"])
        assertEquals(0, app.launches.get())
    }

    @Test
    fun should_startHiddenOnThisMac_when_otherDevicesAreListedButNoneIsActive() = runBlocking {
        spotifyNotRunning()
        server.devices += FakeSpotifyServer.Device("dev-kitchen", "Kitchen", "Speaker")
        val p = player()
        p.play(album1, 0, 0, PlayContext.Album("alb1"))
        until("start") { server.calls("me/player/play", "PUT").isNotEmpty() }
        assertEquals("dev-mac", server.calls("me/player/play", "PUT").single().query["device_id"])
        assertFalse(saw(SpotifyEvent.PICK_DEVICE))
    }

    @Test
    fun should_findTheNewComputer_when_spotifyNamesThisMacDifferently() = runBlocking {
        spotifyNotRunning(name = "Renamed MacBook")
        val p = player()
        p.play(album1, 0, 0, PlayContext.Album("alb1"))
        until("start") { server.calls("me/player/play", "PUT").isNotEmpty() }
        assertEquals("dev-mac", server.calls("me/player/play", "PUT").single().query["device_id"])
    }

    @Test
    fun should_sayItDidntStartAndKeepTheSongWaiting_when_theDeviceNeverShowsUp() = runBlocking {
        server.devices.clear()
        val p = player()
        p.play(album1, 2, 0, PlayContext.Album("alb1"))
        until("gave up", timeoutMs = 4_000) { saw(SpotifyEvent.BACKGROUND_FAILED) }
        assertTrue(server.calls("me/player/play", "PUT").isEmpty())
        assertTrue(server.calls("me/player/devices").size >= 3, "polled the device list")
        // Open Spotify (the snack's action): the waiting song plays once Spotify is there.
        p.wakeSpotify { server.devices += FakeSpotifyServer.Device("dev-mac", "Test Mac") }
        until("the waiting start") { server.calls("me/player/play", "PUT").isNotEmpty() }
        assertEquals("spotify:track:t13", Json.parseToJsonElement(server.calls("me/player/play", "PUT").single().body).jsonObject["offset"]!!.jsonObject["uri"]!!.jsonPrimitive.content)
    }

    @Test
    fun should_sayItDidntStart_when_theLaunchFails() = runBlocking {
        server.devices.clear()
        app.result = SpotifyAppLaunch.FAILED
        val p = player()
        p.play(album1, 0, 0, PlayContext.Album("alb1"))
        until("failed") { saw(SpotifyEvent.BACKGROUND_FAILED) }
        assertTrue(server.calls("me/player/devices").size <= 1)
    }

    @Test
    fun should_waitOutRetryAfter_when_theDeviceListIsRateLimited() = runBlocking {
        spotifyNotRunning(afterMs = 300)
        server.retryAfterSeconds = 1
        val p = player()
        p.play(album1, 0, 0, PlayContext.Album("alb1"))
        until("launched") { app.launches.get() == 1 }
        // A device read gets the 429. Not just the next request: that can be the player's own `GET /me/player`, with a
        // device read already past the gate and on its way, which rightly arrives a millisecond later.
        server.rateLimitPath = "me/player/devices"
        server.rateLimitNext.set(1)
        until("start", timeoutMs = 5_000) { server.calls("me/player/play", "PUT").isNotEmpty() }
        // The request that got the 429 (marked by the server, not picked by time: one already on its way can share
        // the millisecond the knob was set and go through); the next device read waited out its Retry-After.
        val limited = server.requests.first { it.limited }
        val next = server.calls("me/player/devices").first { it.atMs > limited.atMs }
        assertTrue(next.atMs - limited.atMs >= 900, "read again after ${next.atMs - limited.atMs} ms")
        assertFalse(saw(SpotifyEvent.BACKGROUND_FAILED))
    }

    @Test
    fun should_moveToThisMacInTheBackground_when_playOnThisMacIsPicked() = runBlocking {
        server.devices.clear()
        server.devices += FakeSpotifyServer.Device("dev-kitchen", "Kitchen", "Speaker")
        server.activeDevice = "dev-kitchen"
        server.playing = true
        server.trackUri = "spotify:track:t11"
        app.onLaunch = { scope.launch { delay(100); server.devices += FakeSpotifyServer.Device("dev-mac", "Test Mac") } }
        val p = player()
        until("playing on the kitchen") { p.state.value.isPlaying && p.state.value.playingOn == "Kitchen" }
        assertTrue(p.playOnThisMac())
        until("moved") { server.activeDevice == "dev-mac" }
        val transfer = server.calls("me/player", "PUT").single()
        assertEquals("true", Json.parseToJsonElement(transfer.body).jsonObject["play"]!!.jsonPrimitive.content)
        until("state follows") { p.state.value.playingOn == "Test Mac" }
        // Off: the caller opens Spotify as before.
        settingOn = false
        assertFalse(p.playOnThisMac())
    }
}
