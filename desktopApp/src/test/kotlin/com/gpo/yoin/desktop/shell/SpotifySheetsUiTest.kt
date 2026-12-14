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
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import com.gpo.yoin.desktop.app.Overlay
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.musickit.AppleMusicTokenSource
import com.gpo.yoin.desktop.player.FakeDesktopPlayer
import com.gpo.yoin.desktop.player.RoutingDesktopPlayer
import com.gpo.yoin.desktop.spotify.FakeSpotifyServer
import com.gpo.yoin.desktop.spotify.JdkSpotifyHttp
import com.gpo.yoin.desktop.spotify.SpotifyApi
import com.gpo.yoin.desktop.spotify.SpotifyAuthConfig
import com.gpo.yoin.desktop.spotify.SpotifyAuthService
import com.gpo.yoin.desktop.spotify.SpotifyConnectPlayer
import com.gpo.yoin.desktop.spotify.SpotifyPollIntervals
import com.gpo.yoin.desktop.spotify.SpotifyTokens
import com.gpo.yoin.desktop.spotify.SpotifyTransport
import com.gpo.yoin.desktop.theme.ThemeMode
import com.gpo.yoin.desktop.theme.YoinDesktopTheme
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/**
 * The add-Spotify sheet (Client ID → Continue with Spotify → the browser → `yoin://` back → account in the Keychain)
 * and the Spotify Connect device picker (devices, transfer, Open Spotify only on click), against [FakeSpotifyServer],
 * with PNGs into -Dyoin.shots.
 */
@OptIn(ExperimentalTestApi::class)
class SpotifySheetsUiTest {
    private val shots = File(System.getProperty("yoin.shots") ?: "build/ui-shots").apply { mkdirs() }
    private var savedLocale: Locale = Locale.getDefault()
    private val server = FakeSpotifyServer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val opened = mutableListOf<String>()
    private var launches = 0
    private val secrets = InMemorySecretStore()
    private val fast = SpotifyPollIntervals(playingMs = 200, pausedMs = 200, idleMs = 200, hiddenMs = 200, errorMs = 200, settleMs = 50, wakeEveryMs = 50, wakeForMs = 2_000)
    private val spotify = SpotifyConnectPlayer(scope, localNames = { listOf("Test Mac") }, intervals = fast)
    private val app = YoinApp(
        LocalStore(null), secrets, NoTokens, RoutingDesktopPlayer(FakeDesktopPlayer(), spotify), scope,
        spotifyHttp = JdkSpotifyHttp(),
        openUrl = { synchronized(opened) { opened += it } },
        launchSpotify = { launches++ },
        spotifyAuthBase = server.base,
        spotifyApiBase = server.base,
    )

    private object NoTokens : AppleMusicTokenSource {
        override suspend fun developerToken(): String? = null
        override suspend fun userToken(): String? = null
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
            if (System.currentTimeMillis() > end) throw AssertionError("timed out waiting for $what")
            frames(100)
        }
    }

    private fun DesktopComposeUiTest.shoot(name: String) {
        ImageIO.write(onAllNodes(isRoot()).onFirst().captureToImage().toAwtImage(), "png", File(shots, "$name.png"))
    }

    /** What the browser does: Spotify's authorize page answers with the redirect to yoin://. */
    private fun browserRedirect(url: String): String {
        val c = URI(url).toURL().openConnection() as HttpURLConnection
        c.instanceFollowRedirects = false
        return c.getHeaderField("Location").also { c.disconnect() }
    }

    @Test
    fun addSpotifySheet_signsInThroughTheBrowserAndTheCallback() = runDesktopComposeUiTest((W * SCALE).toInt(), (H * SCALE).toInt()) {
        mainClock.autoAdvance = false
        app.overlay = Overlay.AddSpotify()
        setContent { Harness(dark = false) { AddSpotifySheet(app) } }
        frames()
        onNodeWithText("Continue with Spotify").assertExists()
        onNodeWithText(SpotifyAuthConfig.redirectUri).assertExists()
        onNodeWithTag(SpotifyTags.CONTINUE).assertIsNotEnabled()
        onNodeWithTag(SpotifyTags.NEED_CLIENT).assertExists()
        shoot("spotify-add-empty-light")
        onNodeWithTag(SpotifyTags.CLIENT_ID).performTextInput("client-123")
        frames()
        onNodeWithTag(SpotifyTags.CONTINUE).assertIsEnabled()
        onNodeWithTag(SpotifyTags.CONTINUE).performClick()
        until("the browser opens") { synchronized(opened) { opened.isNotEmpty() } }
        frames()
        onNodeWithTag(SpotifyTags.WAITING).assertExists()
        shoot("spotify-add-waiting-light")
        val url = synchronized(opened) { opened.single() }
        assertTrue(url.startsWith(server.base + "/authorize?"))
        assertTrue("client_id=client-123" in url)
        // macOS hands the app yoin://auth/spotify/callback?code=…&state=… (Main's URL-scheme handler); on Windows the
        // browser goes to the loopback listener (http://127.0.0.1:…/callback).
        val redirect = browserRedirect(url)
        if (com.gpo.yoin.desktop.auth.LoopbackRedirect.isLoopback(redirect)) {
            assertEquals(200, com.gpo.yoin.desktop.auth.LoopbackRedirect.deliver(redirect))
        } else {
            assertTrue(app.handleOpenUri(redirect))
        }
        until("the account") { app.store.data.value.accounts.any { it.kind == AccountKind.SPOTIFY } }
        until("the sheet closes") { app.overlay == null }
        val account = app.store.data.value.accounts.single()
        assertEquals("Spotify · Test User", account.label)
        assertEquals("premium", account.plan)
        assertEquals(account.id, app.store.data.value.activeAccountId)
        assertEquals("client-123", app.store.data.value.settings.spotifyClientId)
        // The tokens are in the secret store (the Keychain in the app), not in store.json.
        assertEquals("rt-1", SpotifyTokens.decode(secrets.get(account.id))?.refreshToken)
        assertNotNull(app.library.value)
        assertTrue(spotify.attached)
    }

    @Test
    fun addSpotifySheet_dark() = runDesktopComposeUiTest((W * SCALE).toInt(), (H * SCALE).toInt()) {
        mainClock.autoAdvance = false
        app.store.settings { it.copy(spotifyClientId = "client-123") }
        setContent { Harness(dark = true) { AddSpotifySheet(app) } }
        frames()
        onNodeWithTag(SpotifyTags.CONTINUE).assertIsEnabled()
        shoot("spotify-add-filled-dark")
    }

    private fun attach() {
        val http = JdkSpotifyHttp()
        spotify.attach(SpotifyApi(SpotifyTransport(http, SpotifyAuthService(http, server.base), SpotifyTokens("at-1", "rt-1", Long.MAX_VALUE, emptyList(), "c")), server.base))
    }

    @Test
    fun devicesCard_listsSpotifyConnectDevicesAndTransfers() {
        attach()
        server.activeDevice = "dev-mac"
        for (dark in listOf(false, true)) {
            runDesktopComposeUiTest((DW * SCALE).toInt(), (DH * SCALE).toInt()) {
                mainClock.autoAdvance = false
                setContent { Harness(dark) { SpotifyDevicesCard(app, spotify) } }
                until("devices") { spotify.devices.value.loaded }
                frames()
                onNodeWithTag(SpotifyTags.device("dev-mac")).assertExists()
                onNodeWithText(if (com.gpo.yoin.desktop.DesktopOs.isMac) "This Mac · Current device" else "This PC · Current device").assertExists()
                onNodeWithText("Kitchen").assertExists()
                // The Spotify app on this Mac is there: no Open Spotify.
                assertTrue(onAllNodes(androidx.compose.ui.test.hasTestTag(SpotifyTags.OPEN_SPOTIFY)).fetchSemanticsNodes().isEmpty())
                shoot("spotify-devices-${if (dark) "dark" else "light"}")
            }
        }
        runDesktopComposeUiTest((DW * SCALE).toInt(), (DH * SCALE).toInt()) {
            mainClock.autoAdvance = false
            setContent { Harness(false) { SpotifyDevicesCard(app, spotify) } }
            until("devices") { spotify.devices.value.loaded && spotify.devices.value.devices.isNotEmpty() }
            frames()
            onNodeWithTag(SpotifyTags.device("dev-kitchen")).performClick()
            until("the transfer") { server.calls("me/player", "PUT").isNotEmpty() }
            assertTrue(server.calls("me/player", "PUT").single().body.contains("\"dev-kitchen\""))
            until("kitchen is current") { spotify.devices.value.devices.single { it.id == "dev-kitchen" }.isActive }
            frames()
            shoot("spotify-devices-picked-light")
        }
        assertEquals(0, launches)
    }

    @Test
    fun devicesCard_offersOpenSpotifyOnlyOnClick() = runDesktopComposeUiTest((DW * SCALE).toInt(), (DH * SCALE).toInt()) {
        attach()
        server.devices.clear()
        mainClock.autoAdvance = false
        setContent { Harness(false) { SpotifyDevicesCard(app, spotify) } }
        until("devices") { spotify.devices.value.loaded }
        frames()
        onNodeWithTag(SpotifyTags.DEVICES_EMPTY).assertExists()
        onNodeWithText("No Spotify devices found.").assertExists()
        assertEquals(0, launches)
        shoot("spotify-devices-empty-light")
        onNodeWithTag(SpotifyTags.OPEN_SPOTIFY).performClick()
        frames()
        assertEquals(1, launches)
        assertNull(spotify.chosenDeviceId)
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
