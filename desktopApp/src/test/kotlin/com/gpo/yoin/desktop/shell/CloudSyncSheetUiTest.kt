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
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.Overlay
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.LocalRating
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.musickit.AppleMusicTokenSource
import com.gpo.yoin.desktop.player.FakeDesktopPlayer
import com.gpo.yoin.desktop.sync.FakeGoogleServer
import com.gpo.yoin.desktop.sync.GoogleOAuthClient
import com.gpo.yoin.desktop.sync.MacCloudSync
import com.gpo.yoin.desktop.theme.ThemeMode
import com.gpo.yoin.desktop.theme.YoinDesktopTheme
import com.gpo.yoin.shared.sync.CloudSyncPhase
import java.io.File
import java.nio.file.Files
import java.nio.file.Paths
import java.util.Locale
import javax.imageio.ImageIO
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
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Settings › Cloud sync on the Mac against a fake Google: off (what you get, storage and privacy, Turn on with Google),
 * waiting for the browser, then on with Android's files in the Drive (status, last synced, the Google account, the
 * accounts — the Subsonic one bound by fingerprint, Apple Music waiting for Start syncing —, the devices, what syncs),
 * Sync now, Start syncing, Sign out. PNGs into -Dyoin.shots.
 */
@OptIn(ExperimentalTestApi::class)
class CloudSyncSheetUiTest {
    private val shots = File(System.getProperty("yoin.shots") ?: "build/ui-shots").apply { mkdirs() }
    private var savedLocale: Locale = Locale.getDefault()
    private val google = FakeGoogleServer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val tmp = Files.createTempDirectory("yoin-sync-ui")
    private val opened = mutableListOf<String>()
    private val store = LocalStore(null).also { s ->
        s.update {
            it.copy(
                accounts = listOf(
                    Account("subsonic-mac", AccountKind.SUBSONIC, "Navidrome · demo", "http://127.0.0.1:4977", "demo", createdAt = 1L),
                    Account("applemusic", AccountKind.APPLE_MUSIC, "Apple Music", createdAt = 2L),
                ),
                activeAccountId = "subsonic-mac",
            )
        }
    }
    private val sync = MacCloudSync(
        store = store, secrets = InMemorySecretStore(), scope = scope,
        openUrl = { synchronized(opened) { opened += it } },
        syncDir = tmp.resolve("sync"), backupDir = tmp.resolve("backups"),
        oauth = GoogleOAuthClient(tokenUrl = "${google.base}/token", authorizeBase = "${google.base}/authorize"),
        driveBase = "${google.base}/",
        // The Mac's URL-scheme redirect on every OS: the test hands it to the app as macOS would.
        loopback = false,
    )
    private val app = YoinApp(store, InMemorySecretStore(), NoTokens, FakeDesktopPlayer(), scope, cloudSync = sync)

    private object NoTokens : AppleMusicTokenSource {
        override suspend fun developerToken(): String? = null
        override suspend fun userToken(): String? = null
    }

    @BeforeTest
    fun setUp() {
        savedLocale = Locale.getDefault()
        Locale.setDefault(Locale.ENGLISH)
        // What a Pixel Tablet's Yoin left in the Drive (Android's own files, iosApp/YoinTests/Fixtures/sync-golden.json).
        val golden = Json.parseToJsonElement(Files.readString(Paths.get("../iosApp/YoinTests/Fixtures/sync-golden.json"))).jsonObject
        golden["files"]!!.jsonArray.map { it.jsonObject }.forEach { f ->
            google.seed(f["name"]!!.jsonPrimitive.content, f["fileKind"]!!.jsonPrimitive.content, golden["deviceId"]!!.jsonPrimitive.content, f["shard"]!!.jsonPrimitive.content.toInt(), f["json"]!!.jsonPrimitive.content)
        }
    }

    @AfterTest
    fun tearDown() {
        Locale.setDefault(savedLocale)
        scope.cancel()
        google.close()
        tmp.toFile().deleteRecursively()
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

    private fun DesktopComposeUiTest.until(what: String, timeoutMs: Long = 8_000, check: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (!check()) {
            if (System.currentTimeMillis() > end) throw AssertionError("timed out waiting for $what")
            frames(100)
        }
    }

    private fun DesktopComposeUiTest.shoot(name: String) {
        ImageIO.write(onAllNodes(isRoot()).onFirst().captureToImage().toAwtImage(), "png", File(shots, "$name.png"))
    }

    @Test
    fun cloudSyncSheet_turnsOnThroughTheBrowser_syncs_andSignsOut() = runDesktopComposeUiTest((W * SCALE).toInt(), (H * SCALE).toInt()) {
        mainClock.autoAdvance = false
        app.overlay = Overlay.CloudSync
        setContent { Harness(dark = false) { CloudSyncSheet(app, sync) } }
        frames()
        onNodeWithText("Cloud sync").assertExists()
        onNodeWithText("What you get").assertExists()
        onNodeWithText("Storage and privacy").assertExists()
        onNodeWithTag(CloudSyncTags.TURN_ON).assertExists()
        // YOI-81: What syncs says what the Mac's adapters sync (MacSyncKinds): album scores, reviews, Home layout and
        // Memory titles both ways; album About and the Memories' AI lines shown from the phone; the rest kept in Drive.
        onNodeWithText("Song and album ratings, album reviews").assertExists()
        onNodeWithText("Home layout").assertExists()
        onNodeWithText("Titles you give your Memories").assertExists()
        onNodeWithText("From your phone, shown here").assertExists()
        onNodeWithText("Lyric translations", substring = true).assertExists()
        assertTrue(onAllNodes(hasText("Album ratings and reviews", substring = true)).fetchSemanticsNodes().isEmpty(), "the old line said they don't sync")
        shoot("sync-off-light")

        onNodeWithTag(CloudSyncTags.TURN_ON).performClick()
        until("the browser opens") { synchronized(opened) { opened.isNotEmpty() } }
        frames()
        onNodeWithTag(CloudSyncTags.WAITING).assertExists()
        shoot("sync-waiting-light")
        val url = synchronized(opened) { opened.single() }
        assertTrue(url.startsWith("${google.base}/authorize?"))
        assertTrue("scope=https%3A%2F%2Fwww.googleapis.com%2Fauth%2Fdrive.appdata" in url)
        // macOS hands the app the Google client's redirect (Main's URL-scheme handler).
        assertTrue(app.handleOpenUri(FakeGoogleServer.follow(url)))
        until("sync on") { sync.state.value.phase == CloudSyncPhase.UpToDate && !sync.working.value }
        frames()
        onNodeWithTag(CloudSyncTags.STATUS).assertTextEquals("Up to date")
        onNodeWithTag(CloudSyncTags.EMAIL).assertTextEquals("listener@example.com")
        onNodeWithTag(CloudSyncTags.LAST_SYNCED).assertTextEquals("Last synced just now")
        onNodeWithTag(CloudSyncTags.accountStatus("subsonic-mac")).assertTextEquals("Syncing")
        onNodeWithTag(CloudSyncTags.accountStatus("applemusic")).assertTextEquals("Not synced")
        onNodeWithText("Pixel Tablet").assertExists()
        assertEquals(9.3f, store.data.value.localRatings.single { it.songId == "s-harbor-02" }.rating, "Android's scores are on the Mac")
        shoot("sync-on-light")

        // A score given on the Mac, then Sync now: the Mac's file in the Drive has it.
        store.putRating(LocalRating("subsonic-mac", "subsonic", "s-mac-1", 8.2f, 4, needsSync = true, updatedAt = System.currentTimeMillis()))
        onNodeWithTag(CloudSyncTags.SYNC_NOW).performClick()
        until("uploaded") { google.writes.any { it.startsWith("CREATE yoin-state-") } && !sync.working.value }
        val macId = sync.state.value.devices.first { it.isThisDevice }.deviceId
        assertTrue(google.stateOf(macId).toString().contains("s-mac-1"))

        // Apple Music syncs only once asked (Android's rule).
        onNodeWithTag(CloudSyncTags.startSyncing("applemusic")).performClick()
        until("apple music syncing") { sync.state.value.accounts.single { it.localProfileId == "applemusic" }.status == com.gpo.yoin.shared.sync.SyncAccountStatus.Syncing && !sync.working.value }
        frames()
        onNodeWithTag(CloudSyncTags.accountStatus("applemusic")).assertTextEquals("Syncing")

        // Sign out: off again, the Google sign-in forgotten; the Drive and this Mac's data stay.
        onNodeWithTag(CloudSyncTags.SIGN_OUT).performClick()
        until("off") { !sync.state.value.enabled && !sync.working.value }
        frames()
        onNodeWithTag(CloudSyncTags.TURN_ON).assertExists()
        assertFalse(sync.tokens.signedIn)
        assertTrue(google.files.isNotEmpty())
        assertEquals(9.3f, store.data.value.localRatings.single { it.songId == "s-harbor-02" }.rating)
        assertTrue(onAllNodes(hasTestTag(CloudSyncTags.MESSAGE)).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun cloudSyncSheet_dark_fullLength() = runDesktopComposeUiTest((W * SCALE).toInt(), (TALL * SCALE).toInt()) {
        mainClock.autoAdvance = false
        // The whole sheet without scrolling (the app caps it at 720 and scrolls the body).
        setContent { Harness(dark = true) { CloudSyncSheet(app, sync, maxHeight = TALL.dp) } }
        frames()
        shoot("sync-off-dark")
        onNodeWithTag(CloudSyncTags.TURN_ON).performClick()
        until("the browser opens") { synchronized(opened) { opened.isNotEmpty() } }
        app.handleOpenUri(FakeGoogleServer.follow(synchronized(opened) { opened.single() }))
        until("sync on") { sync.state.value.phase == CloudSyncPhase.UpToDate && !sync.working.value }
        frames()
        shoot("sync-on-dark")
    }

    @Test
    fun cloudSyncSheet_asksToSignInAgain_when_googleRevokedIt() = runDesktopComposeUiTest((W * SCALE).toInt(), (H * SCALE).toInt()) {
        mainClock.autoAdvance = false
        setContent { Harness(dark = false) { CloudSyncSheet(app, sync) } }
        frames()
        onNodeWithTag(CloudSyncTags.TURN_ON).performClick()
        until("the browser opens") { synchronized(opened) { opened.isNotEmpty() } }
        app.handleOpenUri(FakeGoogleServer.follow(synchronized(opened) { opened.removeAt(0) }))
        until("sync on") { sync.state.value.phase == CloudSyncPhase.UpToDate && !sync.working.value }
        google.expireAccess()
        google.revoked = true
        onNodeWithTag(CloudSyncTags.SYNC_NOW).performClick()
        until("needs reauth") { sync.state.value.phase == CloudSyncPhase.NeedsReauth && !sync.working.value }
        frames()
        onNodeWithTag(CloudSyncTags.STATUS).assertTextEquals("Paused")
        onNodeWithText("Signed out of Google").assertExists()
        shoot("sync-reauth-light")
        onNodeWithTag(CloudSyncTags.SIGN_IN_AGAIN).performClick()
        until("the browser opens again") { synchronized(opened) { opened.isNotEmpty() } }
        app.handleOpenUri(FakeGoogleServer.follow(synchronized(opened) { opened.single() }))
        until("back on") { sync.state.value.phase == CloudSyncPhase.UpToDate && !sync.working.value }
        frames()
        onNodeWithTag(CloudSyncTags.STATUS).assertTextEquals("Up to date")
    }

    @Test
    fun cloudSyncSheet_removesADevice_anAccount_andDeletesTheCloud_eachAfterAConfirm() = runDesktopComposeUiTest((W * SCALE).toInt(), (TALL * SCALE).toInt()) {
        mainClock.autoAdvance = false
        setContent {
            Harness(dark = false) {
                CloudSyncSheet(app, sync, maxHeight = TALL.dp)
                ConfirmDialogHost(app)
            }
        }
        frames()
        onNodeWithTag(CloudSyncTags.TURN_ON).performClick()
        until("the browser opens") { synchronized(opened) { opened.isNotEmpty() } }
        app.handleOpenUri(FakeGoogleServer.follow(synchronized(opened) { opened.single() }))
        until("sync on") { sync.state.value.phase == CloudSyncPhase.UpToDate && !sync.working.value }
        frames()
        onNodeWithText("The language lyrics are translated into").assertExists()
        val tablet = sync.state.value.devices.first { !it.isThisDevice }
        val mac = sync.state.value.devices.first { it.isThisDevice }
        assertTrue(onAllNodes(hasTestTag(CloudSyncTags.removeDevice(mac.deviceId))).fetchSemanticsNodes().isEmpty(), "this device can't be removed")
        shoot("sync-manage-light")

        // Remove from sync…: the tablet's copy leaves the Drive once confirmed.
        onNodeWithTag(CloudSyncTags.removeDevice(tablet.deviceId)).performClick()
        until("the confirm") { app.dialog != null }
        frames()
        onNodeWithText("Remove Pixel Tablet?").assertExists()
        shoot("sync-remove-device-confirm-light")
        confirm()
        until("the tablet's copy deleted") { google.writes.any { it.startsWith("DELETE") && tablet.deviceId in it } && !sync.working.value }

        // Remove from cloud…: the Subsonic account's data leaves the Drive on every device; it stops syncing here.
        onNodeWithTag(CloudSyncTags.removeAccount("subsonic-mac")).performClick()
        until("the account's confirm") { app.dialog != null }
        frames()
        onNodeWithText("Remove Navidrome · demo from the cloud?", substring = true).assertExists()
        confirm()
        until("removed from the cloud") {
            sync.state.value.accounts.single { it.localProfileId == "subsonic-mac" }.status == com.gpo.yoin.shared.sync.SyncAccountStatus.RemovedFromCloud && !sync.working.value
        }
        assertTrue(app.toasts.any { it.text.startsWith("Removed ") })

        // Delete cloud data…: everything goes (a copy kept on this computer first); sync turns off.
        onNodeWithTag(CloudSyncTags.DELETE_CLOUD).performClick()
        until("the delete confirm") { app.dialog != null }
        frames()
        onNodeWithText("Delete cloud data?").assertExists()
        shoot("sync-delete-confirm-light")
        confirm()
        until("deleted") { !sync.state.value.enabled && !sync.working.value }
        assertTrue(google.files.values.none { it.name.startsWith("yoin-state-") }, "the Drive's state files are gone")
        assertTrue(Files.list(tmp.resolve("backups")).use { it.count() } > 0, "backed up first")
        assertEquals(9.3f, store.data.value.localRatings.single { it.songId == "s-harbor-02" }.rating, "this computer's data stays")
    }

    private fun DesktopComposeUiTest.confirm() {
        onNodeWithTag(DialogTags.CONFIRM, useUnmergedTree = true).performMouseInput { moveTo(center); press(); release() }
        frames(300)
    }

    private companion object {
        const val SCALE = 2f
        const val W = 640
        const val H = 820
        const val TALL = 1500
        const val SEED = 0xFF2F5D50.toInt()
    }
}
