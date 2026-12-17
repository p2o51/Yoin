package com.gpo.yoin.desktop.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.musickit.AppleMusicTokenSource
import com.gpo.yoin.desktop.pages.SettingsPage
import com.gpo.yoin.desktop.pages.SettingsTags
import com.gpo.yoin.desktop.player.FakeDesktopPlayer
import com.gpo.yoin.desktop.player.RoutingDesktopPlayer
import com.gpo.yoin.desktop.spotify.FakeSpotifyServer
import com.gpo.yoin.desktop.spotify.JdkSpotifyHttp
import com.gpo.yoin.desktop.spotify.NoSpotifyAppHost
import com.gpo.yoin.desktop.spotify.SpotifyApi
import com.gpo.yoin.desktop.spotify.SpotifyAppHost
import com.gpo.yoin.desktop.spotify.SpotifyAppLaunch
import com.gpo.yoin.desktop.spotify.SpotifyAppState
import com.gpo.yoin.desktop.spotify.SpotifyAuthService
import com.gpo.yoin.desktop.spotify.SpotifyBackground
import com.gpo.yoin.desktop.spotify.SpotifyConnectPlayer
import com.gpo.yoin.desktop.spotify.SpotifyPollIntervals
import com.gpo.yoin.desktop.spotify.SpotifyTokens
import com.gpo.yoin.desktop.spotify.SpotifyTransport
import com.gpo.yoin.desktop.theme.ThemeMode
import com.gpo.yoin.desktop.theme.YoinDesktopTheme
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/**
 * Settings › Play through Spotify in the background (hidden): the switch in Spotify's account area, the not-installed
 * note with Get Spotify, hidden where it can't run (Windows); and Devices › Play on this Mac starting Spotify hidden
 * instead of opening it. A fake Spotify app and [FakeSpotifyServer]: the real app is never touched. PNGs into -Dyoin.shots.
 */
@OptIn(ExperimentalTestApi::class)
class SpotifyBackgroundUiTest {
    private val shots = File(System.getProperty("yoin.shots") ?: "build/ui-shots").apply { mkdirs() }
    private var savedLocale: Locale = Locale.getDefault()
    private val server = FakeSpotifyServer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private class FakeApp(var isInstalled: Boolean = true, override val supported: Boolean = true) : SpotifyAppHost {
        var launches = 0
        var onLaunch: () -> Unit = {}
        override fun installed() = isInstalled
        override fun launchHidden(): SpotifyAppLaunch {
            launches++
            onLaunch()
            return SpotifyAppLaunch.STARTED
        }
        override fun state(): SpotifyAppState? = null
        override fun hide() = Unit
        override fun secondsSinceUserInput() = Double.POSITIVE_INFINITY
    }

    private object NoTokens : AppleMusicTokenSource {
        override suspend fun developerToken(): String? = null
        override suspend fun userToken(): String? = null
    }

    private class Rig(val app: YoinApp, val spotify: SpotifyConnectPlayer, val opened: MutableList<String>, val launches: IntArray)

    private fun rig(host: SpotifyAppHost): Rig {
        val store = LocalStore(null)
        val opened = mutableListOf<String>()
        val launches = IntArray(1)
        val background = SpotifyBackground(scope, host, enabled = { store.data.value.settings.spotifyBackground })
        val fast = SpotifyPollIntervals(playingMs = 200, pausedMs = 200, idleMs = 200, hiddenMs = 200, errorMs = 200, settleMs = 50, wakeEveryMs = 50, wakeForMs = 2_000, backgroundForMs = 2_000)
        val spotify = SpotifyConnectPlayer(scope, localNames = { listOf("Test Mac") }, intervals = fast, background = background)
        val app = YoinApp(
            store, InMemorySecretStore(), NoTokens, RoutingDesktopPlayer(FakeDesktopPlayer(), spotify), scope,
            spotifyHttp = JdkSpotifyHttp(),
            openUrl = { synchronized(opened) { opened += it } },
            launchSpotify = { launches[0]++ },
            spotifyAuthBase = server.base,
            spotifyApiBase = server.base,
        )
        store.update { it.copy(accounts = listOf(Account("sp", AccountKind.SPOTIFY, "Spotify · Test User", plan = "premium"))) }
        return Rig(app, spotify, opened, launches)
    }

    @BeforeTest
    fun setUp() {
        savedLocale = Locale.getDefault()
        Locale.setDefault(Locale.ENGLISH)
    }

    @AfterTest
    fun tearDown() {
        Locale.setDefault(savedLocale)
        scope.cancel()
        server.close()
    }

    @Composable
    private fun Harness(dark: Boolean, content: @Composable () -> Unit) {
        CompositionLocalProvider(LocalDensity provides Density(SCALE)) {
            YoinDesktopTheme(SEED, if (dark) ThemeMode.DARK else ThemeMode.LIGHT) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceDim), contentAlignment = Alignment.Center) { content() }
            }
        }
    }

    private fun DesktopComposeUiTest.frames(ms: Long = 600) {
        var t = 0L
        while (t < ms) {
            mainClock.advanceTimeBy(50)
            Thread.sleep(5)
            t += 50
        }
    }

    private fun DesktopComposeUiTest.until(what: String, timeoutMs: Long = 6_000, check: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (!check()) {
            assertTrue(System.currentTimeMillis() < end, "timed out waiting for $what")
            frames(50)
        }
    }

    private fun DesktopComposeUiTest.shoot(name: String) {
        ImageIO.write(onAllNodes(isRoot()).onFirst().captureToImage().toAwtImage(), "png", File(shots, "$name.png"))
    }

    private fun DesktopComposeUiTest.click(tag: String) {
        val node = onNodeWithTag(tag, useUnmergedTree = true)
        node.performScrollTo()
        frames(200)
        node.performMouseInput { moveTo(center); press(); release() }
        frames(400)
    }

    @Test
    fun setting_turnsOnInSpotifysAccountArea() {
        for (dark in listOf(false, true)) {
            val r = rig(FakeApp())
            runDesktopComposeUiTest((W * SCALE).toInt(), (H * SCALE).toInt()) {
                mainClock.autoAdvance = false
                setContent { Harness(dark) { SettingsPage(r.app) } }
                frames(900)
                onNodeWithText("Play through Spotify in the background (hidden)").assertExists()
                onNodeWithText("When nothing is playing, Yoin starts the Spotify app hidden and plays on this Mac. Spotify's Dock icon stays.").assertExists()
                click(SettingsTags.SPOTIFY_BACKGROUND)
                assertTrue(r.app.store.data.value.settings.spotifyBackground)
                shoot("settings-spotify-background-on-${if (dark) "dark" else "light"}")
                click(SettingsTags.SPOTIFY_BACKGROUND)
                assertEquals(false, r.app.store.data.value.settings.spotifyBackground)
            }
        }
    }

    @Test
    fun setting_explainsAndLinksToSpotify_when_notInstalled() = runDesktopComposeUiTest((W * SCALE).toInt(), (H * SCALE).toInt()) {
        val r = rig(FakeApp(isInstalled = false))
        mainClock.autoAdvance = false
        setContent { Harness(false) { SettingsPage(r.app) } }
        frames(900)
        onNodeWithText("Needs the Spotify app on this Mac, and it isn't installed.").assertExists()
        onNodeWithTag(SettingsTags.SPOTIFY_BACKGROUND, useUnmergedTree = true).assertIsNotEnabled()
        shoot("settings-spotify-background-missing-light")
        click(SettingsTags.SPOTIFY_BACKGROUND_GET)
        assertEquals(listOf(YoinApp.SPOTIFY_DOWNLOAD_URL), synchronized(r.opened) { r.opened.toList() })
    }

    @Test
    fun setting_isHidden_where_itCantRun() = runDesktopComposeUiTest((W * SCALE).toInt(), (H * SCALE).toInt()) {
        val r = rig(NoSpotifyAppHost)
        mainClock.autoAdvance = false
        setContent { Harness(false) { SettingsPage(r.app) } }
        frames(900)
        assertTrue(onAllNodes(hasTestTag(SettingsTags.SPOTIFY_BACKGROUND), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun devices_playOnThisMacStartsSpotifyHidden_when_theSettingIsOn() = runDesktopComposeUiTest((DW * SCALE).toInt(), (DH * SCALE).toInt()) {
        val host = FakeApp()
        host.onLaunch = { server.devices += FakeSpotifyServer.Device("dev-mac", "Test Mac") }
        val r = rig(host)
        r.app.store.settings { it.copy(spotifyBackground = true) }
        server.devices.clear()
        val http = JdkSpotifyHttp()
        r.spotify.attach(SpotifyApi(SpotifyTransport(http, SpotifyAuthService(http, server.base), SpotifyTokens("at-1", "rt-1", Long.MAX_VALUE, emptyList(), "c")), server.base))
        mainClock.autoAdvance = false
        setContent { Harness(false) { SpotifyDevicesCard(r.app, r.spotify) } }
        until("devices") { r.spotify.devices.value.loaded }
        frames()
        // The row is named for the host (the hidden start itself runs through the fake host on any OS).
        onNodeWithText(if (com.gpo.yoin.desktop.DesktopOs.isMac) "Play on this Mac" else "Play on this PC").assertExists()
        assertTrue(onAllNodes(hasTestTag(SpotifyTags.OPEN_SPOTIFY)).fetchSemanticsNodes().isEmpty())
        shoot("spotify-devices-play-here-light")
        onNodeWithTag(SpotifyTags.PLAY_HERE).performMouseInput { moveTo(center); press(); release() }
        until("the move to this Mac") { server.calls("me/player", "PUT").isNotEmpty() }
        assertEquals(1, host.launches)
        // Spotify was started hidden, not opened.
        assertEquals(0, r.launches[0])
        assertTrue(server.calls("me/player", "PUT").single().body.contains("\"dev-mac\""))
    }

    private companion object {
        const val SCALE = 2f
        const val W = 640
        const val H = 820
        const val DW = 420
        const val DH = 420
        const val SEED = 0xFF2F5D50.toInt()
    }
}
