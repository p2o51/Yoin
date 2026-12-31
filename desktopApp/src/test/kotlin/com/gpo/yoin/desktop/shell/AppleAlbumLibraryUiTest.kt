package com.gpo.yoin.desktop.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import com.gpo.yoin.desktop.app.AlbumLibraryRow
import com.gpo.yoin.desktop.app.Route
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.app.albumLibraryRow
import com.gpo.yoin.desktop.app.inboxAddToLibrary
import com.gpo.yoin.desktop.app.refreshAlbumSaved
import com.gpo.yoin.desktop.app.setAlbumSaved
import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.AppleMusicLibrary
import com.gpo.yoin.desktop.data.FakeAppleMusicApi
import com.gpo.yoin.desktop.data.FakeAppleTokens
import com.gpo.yoin.desktop.data.Heart
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.InboxEntries
import com.gpo.yoin.desktop.data.InboxEntryRecord
import com.gpo.yoin.desktop.data.InboxMatchRecord
import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.data.LibraryItem
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.TrackCollection
import com.gpo.yoin.desktop.pages.AlbumPage
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.FakeDesktopPlayer
import com.gpo.yoin.desktop.theme.ThemeMode
import com.gpo.yoin.desktop.theme.YoinDesktopTheme
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking

/**
 * An Apple Music album's library row (YOI-242, Android's YOI-237): one request for the whole album, "Saving to library…"
 * until the library has it, then only "In library" and Open in Apple Music. The API is a fake in memory; made-up music.
 */
@OptIn(ExperimentalTestApi::class)
class AppleAlbumLibraryUiTest {
    private val shots = File(System.getProperty("yoin.shots") ?: "build/ui-shots").apply { mkdirs() }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var savedLocale: Locale = Locale.getDefault()
    private var now = 1_000_000L
    private val album = LibraryItem(FakeAppleMusicApi.ALBUM, ItemKind.ALBUM, DesktopSource.APPLE_MUSIC, "Night Ferry", "Glass Orchard", year = 2024)

    @BeforeTest
    fun setUp() = Locale.setDefault(Locale.ENGLISH)

    @AfterTest
    fun tearDown() {
        Locale.setDefault(savedLocale)
        scope.cancel()
    }

    /** One account per API: "am0", "am1"…, the first in use. */
    private fun app(vararg apis: FakeAppleMusicApi): YoinApp {
        val store = LocalStore(null)
        val accounts = apis.indices.map { Account("am$it", AccountKind.APPLE_MUSIC, "Apple Music $it") }
        store.update { it.copy(accounts = accounts, activeAccountId = "am0") }
        return YoinApp(
            store, InMemorySecretStore(), FakeAppleTokens, FakeDesktopPlayer(), scope, clock = { now },
            appleLibrary = { tokens, label ->
                val api = apis[accounts.indexOfFirst { it.label == label }]
                AppleMusicLibrary(tokens, label, transport = api, albumConfirmDelaysMs = listOf(0, 20, 20), retryDelaysMs = emptyList())
            },
        ).also { app -> waitFor("the library") { app.library.value != null } }
    }

    private fun waitFor(what: String, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + 8_000
        while (!ok()) {
            if (System.currentTimeMillis() > end) throw AssertionError("timed out waiting for $what")
            Thread.sleep(10)
        }
    }

    private fun YoinApp.ask(item: LibraryItem = album) {
        now += 2_000
        refreshAlbumSaved(item)
    }

    private fun YoinApp.awaitRow(row: AlbumLibraryRow, item: LibraryItem = album) = waitFor("$row") { albumLibraryRow(item) == row }

    private fun YoinApp.said(text: String) = toasts.any { it.text == text }

    @Test
    fun theRowSaysSavingUntilTheLibraryHasTheAlbum_andTwoClicksSendOneRequest() = runBlocking<Unit> {
        val gate = CompletableDeferred<Unit>()
        val api = FakeAppleMusicApi().apply { this.gate = gate }
        val app = app(api)
        app.loadDetail<TrackCollection>(ItemKind.ALBUM, album.id).await()
        app.libraryFeed.open()
        waitFor("Library's lists") { app.libraryFeed.state.value.let { it.contents != null && !it.refreshing } }
        assertNull(app.albumLibraryRow(album), "no row until it is known")
        app.ask()
        app.awaitRow(AlbumLibraryRow.SAVE)

        app.setAlbumSaved(album, true)
        app.setAlbumSaved(album, true)
        assertEquals(AlbumLibraryRow.SAVING, app.albumLibraryRow(album))
        waitFor("the request") { api.posts.isNotEmpty() }
        val tracks = app.loadDetail<TrackCollection>(ItemKind.ALBUM, album.id).await().tracks
        assertTrue(tracks.all { (app.marks.heartOf(it) as Heart.Library).working }, "its songs show it meanwhile")
        assertTrue(app.toasts.isEmpty(), "accepted is not saved")

        gate.complete(Unit)
        app.awaitRow(AlbumLibraryRow.IN_LIBRARY)
        waitFor("the message") { app.said("Saved to your library") }
        assertNull(app.toasts.first { it.text == "Saved to your library" }.action, "Apple Music takes nothing out: no Undo")
        assertEquals(listOf(FakeAppleMusicApi.POST), api.posts)
        waitFor("the songs' marks") { tracks.all { app.marks.heartOf(it).on && !(app.marks.heartOf(it) as Heart.Library).working } }
        waitFor("Library's albums, read again") { app.libraryFeed.state.value.contents?.albums?.map { it.id } == listOf(FakeAppleMusicApi.LIBRARY_ALBUM) }

        // In the library: the row says so and does nothing; Open in Apple Music is the way to take it out.
        val actions = itemMenu(app, menuLabelsNow(), Offset.Zero, album, scope).groups.flatten()
        assertEquals(false, actions.single { it.label == "In library" }.enabled)
        assertTrue(actions.none { it.label == "Remove from library" || it.label == "Save to library" })
        assertTrue(actions.any { it.label == "Open in Apple Music" && it.enabled })
        app.setAlbumSaved(album, false)
        assertEquals(1, api.posts.size)
    }

    @Test
    fun acceptedAndNeverThere_orRefused_saysItCouldNotBeSaved() = runBlocking<Unit> {
        for (api in listOf(FakeAppleMusicApi(landsAfterChecks = Int.MAX_VALUE), FakeAppleMusicApi().apply { addStatus = 500 })) {
            val app = app(api)
            app.ask()
            app.awaitRow(AlbumLibraryRow.SAVE)
            app.setAlbumSaved(album, true)
            waitFor("the message") { app.said("Couldn't save to library") }
            app.awaitRow(AlbumLibraryRow.SAVE)
            assertTrue(!app.said("Saved to your library"))
        }
    }

    @Test
    fun comingBackAsksAgain_bothWays() {
        val api = FakeAppleMusicApi(inLibrary = setOf("11"))
        val app = app(api)
        app.ask()
        app.awaitRow(AlbumLibraryRow.SAVE)
        api.inLibrary += api.songs
        app.ask()
        app.awaitRow(AlbumLibraryRow.IN_LIBRARY)
        api.inLibrary.clear()
        app.ask()
        app.awaitRow(AlbumLibraryRow.SAVE)
        // Asked while Apple can't answer: what was known stays.
        api.offline = true
        val asked = api.calls.size
        app.ask()
        waitFor("the question") { api.calls.size > asked }
        assertEquals(AlbumLibraryRow.SAVE, app.albumLibraryRow(album))
        assertTrue(api.posts.isEmpty())
    }

    @Test
    fun switchingAccountsMidway_leavesTheOtherAccountsAlbumAsItWas() {
        val gate = CompletableDeferred<Unit>()
        val api = FakeAppleMusicApi().apply { this.gate = gate }
        val other = FakeAppleMusicApi()
        val app = app(api, other)
        app.ask()
        app.awaitRow(AlbumLibraryRow.SAVE)
        app.setAlbumSaved(album, true)
        waitFor("the request") { api.posts.isNotEmpty() }
        app.switchAccount("am1")
        app.ask()
        app.awaitRow(AlbumLibraryRow.SAVE)
        gate.complete(Unit)
        waitFor("the album there") { api.inLibrary.size == 3 }
        Thread.sleep(150)
        assertEquals(AlbumLibraryRow.SAVE, app.albumLibraryRow(album))
        assertTrue(app.toasts.none { it.text == "Saved to your library" })
        assertTrue(other.posts.isEmpty())
        app.switchAccount("am0")
        app.ask()
        app.awaitRow(AlbumLibraryRow.IN_LIBRARY)
    }

    @Test
    fun theInboxAddsTheAlbumWhole() {
        val api = FakeAppleMusicApi()
        val app = app(api)
        val entry = InboxEntryRecord(
            id = "e1", kind = InboxEntries.KIND_ALBUM, title = "Night Ferry", artist = "Glass Orchard", addedAt = now,
            matches = mapOf("am0" to InboxMatchRecord(DesktopSource.APPLE_MUSIC, album.id)),
        )
        app.store.update { it.copy(inbox = listOf(entry)) }
        app.inboxAddToLibrary(entry)
        waitFor("In Library in the Inbox") { app.store.data.value.inbox.single().state == InboxEntries.STATE_LIBRARY }
        assertEquals(listOf(FakeAppleMusicApi.POST), api.posts)
        assertEquals(AlbumLibraryRow.IN_LIBRARY, app.albumLibraryRow(album))
    }

    @Test
    fun theOpenMenuFollowsTheState() {
        for ((language, dark) in listOf("en" to false, "zh" to true)) {
            Locale.setDefault(if (language == "zh") Locale.SIMPLIFIED_CHINESE else Locale.ENGLISH)
            val gate = CompletableDeferred<Unit>()
            val api = FakeAppleMusicApi().apply { this.gate = gate }
            val app = app(api)
            val labels = runBlocking { menuLabelsNow() }
            runDesktopComposeUiTest(width = 1000, height = 700) {
                setContent {
                    CompositionLocalProvider(LocalDensity provides Density(1f)) {
                        YoinDesktopTheme(0xFF6750A4.toInt(), if (dark) ThemeMode.DARK else ThemeMode.LIGHT) {
                            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLowest)) {
                                AlbumPage(app, Route.Album(album.id, album.source))
                                MenuHost(app)
                            }
                        }
                    }
                }
                fun shot(name: String) {
                    waitForIdle()
                    ImageIO.write(onAllNodes(isRoot()).onFirst().captureToImage().toAwtImage(), "png", File(shots, "apple-album-$language-$name.png"))
                }
                fun row(label: String) = MenuTags.row(label)
                fun awaitRow(label: String) = waitUntil(timeoutMillis = 8_000) { onAllNodesWithTag(row(label)).fetchSemanticsNodes().isNotEmpty() }

                waitUntil(timeoutMillis = 8_000) { app.albumLibraryRow(album) == AlbumLibraryRow.SAVE }
                now += 2_000
                onNodeWithTag(com.gpo.yoin.desktop.pages.PageTags.MORE).performClick()
                awaitRow(labels.saveToLibrary)
                mainClock.advanceTimeBy(1_000)
                shot("1-save")
                onNodeWithTag(row(labels.saveToLibrary)).performClick()
                waitUntil(timeoutMillis = 8_000) { app.menu == null && api.posts.isNotEmpty() }
                mainClock.advanceTimeBy(1_000)
                onNodeWithTag(com.gpo.yoin.desktop.pages.PageTags.MORE).performClick()
                awaitRow(labels.savingToLibrary)
                onNodeWithTag(row(labels.savingToLibrary)).assertIsNotEnabled()
                mainClock.advanceTimeBy(1_000)
                shot("2-saving")
                // The menu stays open while Apple Music puts it in.
                gate.complete(Unit)
                awaitRow(labels.inLibrary)
                onNodeWithTag(row(labels.inLibrary)).assertIsNotEnabled()
                onNodeWithTag(row(labels.openAppleMusic)).assertExists()
                waitUntil(timeoutMillis = 8_000) { app.toasts.isNotEmpty() }
                shot("3-in-library")
            }
        }
    }
}
