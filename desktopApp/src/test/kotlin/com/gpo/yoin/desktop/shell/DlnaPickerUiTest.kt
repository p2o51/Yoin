package com.gpo.yoin.desktop.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.FakeSubsonicServer
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.SubsonicSecret
import com.gpo.yoin.desktop.dlna.DlnaCast
import com.gpo.yoin.desktop.dlna.FakeDlnaRenderer
import com.gpo.yoin.desktop.dlna.appleTrack
import com.gpo.yoin.desktop.dlna.device
import com.gpo.yoin.desktop.dlna.subsonicTrack
import com.gpo.yoin.desktop.musickit.AppleMusicTokenSource
import com.gpo.yoin.desktop.player.DesktopPlaybackState
import com.gpo.yoin.desktop.player.FakeDesktopPlayer
import com.gpo.yoin.desktop.player.RoutingDesktopPlayer
import com.gpo.yoin.desktop.spotify.SpotifyConnectPlayer
import com.gpo.yoin.desktop.theme.ThemeMode
import com.gpo.yoin.desktop.theme.YoinDesktopTheme
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/** Play on with DLNA, clicked: a speaker takes the song, this computer's row brings it back, copy as Android's. */
@OptIn(ExperimentalTestApi::class)
class DlnaPickerUiTest {
    private lateinit var subsonic: FakeSubsonicServer
    private lateinit var kitchen: FakeDlnaRenderer
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var savedLocale: Locale = Locale.getDefault()

    @Volatile
    private var searches = 0

    @BeforeTest
    fun setUp() {
        Locale.setDefault(Locale.ENGLISH)
        subsonic = FakeSubsonicServer()
        kitchen = FakeDlnaRenderer(name = "Kitchen", udn = "uuid:kitchen")
    }

    @AfterTest
    fun tearDown() {
        scope.cancel()
        kitchen.close()
        subsonic.close()
        Locale.setDefault(savedLocale)
    }

    private object NoTokens : AppleMusicTokenSource {
        override suspend fun developerToken(): String? = null
        override suspend fun userToken(): String? = null
    }

    private fun app(kind: AccountKind = AccountKind.SUBSONIC, playing: DesktopPlaybackState): Pair<YoinApp, FakeDesktopPlayer> {
        val store = LocalStore(null)
        val secrets = InMemorySecretStore().apply { put("nav", SubsonicSecret("token", "salt").encode()) }
        store.update {
            it.copy(
                accounts = listOf(
                    Account("nav", AccountKind.SUBSONIC, "Navidrome · demo", subsonic.url, "demo"),
                    Account("applemusic", AccountKind.APPLE_MUSIC, "Apple Music"),
                ),
                activeAccountId = if (kind == AccountKind.SUBSONIC) "nav" else "applemusic",
            )
        }
        val local = FakeDesktopPlayer(playing)
        val cast = DlnaCast(scope, discovery = { searches++; listOf(kitchen.device()) }, pollMs = 200)
        return YoinApp(store, secrets, NoTokens, RoutingDesktopPlayer(local, SpotifyConnectPlayer(scope), cast), scope) to local
    }

    private val navidrome = DesktopPlaybackState(
        queue = (1..3).map { subsonicTrack(it) }, index = 1, isPlaying = true, positionMs = 30_000,
        positionSampledAtMs = System.nanoTime() / 1_000_000, durationMs = 180_000,
    )

    @Test
    fun should_castAndComeBack_when_clickingRows() = runDesktopComposeUiTest(800, 900) {
        val (app, local) = app(playing = navidrome)
        setContent { YoinDesktopTheme(SEED, ThemeMode.LIGHT) { Box(Modifier.width(360.dp).background(MaterialTheme.colorScheme.surfaceContainer)) { MacDevicesCard(app) } } }
        waitUntil(timeoutMillis = 8_000) { exists(DevicesTags.renderer("uuid:kitchen")) }
        onNodeWithText("Speakers on this network").assertExists()
        onNodeWithText("DLNA UPnP").assertExists()
        onNodeWithText("macOS sound output", useUnmergedTree = true).let { if (com.gpo.yoin.desktop.DesktopOs.isMac) it.assertExists() else it.assertDoesNotExist() }

        onNodeWithTag(DevicesTags.renderer("uuid:kitchen")).performClick()
        waitUntil(timeoutMillis = 8_000) { app.onDlna && kitchen.snapshot().state == "PLAYING" }
        assertEquals(listOf(navidrome.queue[1].streamUrl), kitchen.uris)
        assertFalse(local.state.value.isPlaying, "this computer paused")
        waitUntil(timeoutMillis = 3_000) { exists("Casting") }
        val switchBack = if (com.gpo.yoin.desktop.DesktopOs.isMac) "Switch back to this Mac" else "Switch back to this PC"
        onNodeWithText(switchBack, useUnmergedTree = true).assertExists()

        onNodeWithTag(DevicesTags.THIS_MAC).performClick()
        waitUntil(timeoutMillis = 8_000) { !app.onDlna }
        assertEquals("STOPPED", kitchen.snapshot().state)
        assertTrue(local.state.value.isPlaying, "the song carries on here")
        assertEquals(navidrome.queue[1].id, local.state.value.current?.id)
    }

    @Test
    fun should_sayPlaySubsonicFirst_when_nothingCastablePlays() = runDesktopComposeUiTest(800, 900) {
        val (app, _) = app(playing = DesktopPlaybackState(queue = listOf(appleTrack(1)), index = 0, isPlaying = true))
        setContent { YoinDesktopTheme(SEED, ThemeMode.LIGHT) { Box(Modifier.width(360.dp)) { MacDevicesCard(app) } } }
        waitUntil(timeoutMillis = 8_000) { exists(DevicesTags.renderer("uuid:kitchen")) }
        onNodeWithTag(DevicesTags.renderer("uuid:kitchen")).performClick()
        waitUntil(timeoutMillis = 5_000) { exists(DevicesTags.DLNA_ERROR) }
        onNodeWithText("Play a Subsonic track before choosing a DLNA speaker.").assertExists()
        assertFalse(app.onDlna)
        assertTrue(kitchen.uris.isEmpty())
    }

    @Test
    fun should_hideSpeakers_when_accountIsAppleMusic() = runDesktopComposeUiTest(800, 900) {
        val (app, _) = app(kind = AccountKind.APPLE_MUSIC, playing = DesktopPlaybackState(queue = listOf(appleTrack(1)), index = 0, isPlaying = true))
        setContent { YoinDesktopTheme(SEED, ThemeMode.LIGHT) { Box(Modifier.width(360.dp)) { MacDevicesCard(app) } } }
        waitForIdle()
        assertTrue(exists(DevicesTags.THIS_MAC))
        assertFalse(exists(DevicesTags.DLNA_SECTION), "Apple Music can't go to a DLNA speaker (Android: no Devices for it)")
        assertFalse(exists(DevicesTags.DLNA_REFRESH))
        assertEquals(0, searches, "no search on an Apple Music account")
    }

    private fun androidx.compose.ui.test.ComposeUiTest.exists(tagOrText: String) =
        runCatching { onNodeWithTag(tagOrText, useUnmergedTree = true).fetchSemanticsNode() }.isSuccess ||
            runCatching { onNodeWithText(tagOrText, useUnmergedTree = true).fetchSemanticsNode() }.isSuccess

    private companion object {
        const val SEED = 0xFF6750A4.toInt()
    }
}
