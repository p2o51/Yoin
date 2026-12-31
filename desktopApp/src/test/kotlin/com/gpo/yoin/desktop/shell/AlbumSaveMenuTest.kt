package com.gpo.yoin.desktop.shell

import androidx.compose.ui.geometry.Offset
import com.gpo.yoin.desktop.app.AlbumLibraryRow
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.app.albumLibraryRow
import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.data.LibraryItem
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.musickit.AppleMusicTokenSource
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.FakeMacPlayerNative
import com.gpo.yoin.desktop.player.MacDesktopPlayer
import com.gpo.yoin.desktop.spotify.FakeSpotifyServer
import com.gpo.yoin.desktop.spotify.JdkSpotifyHttp
import com.gpo.yoin.desktop.spotify.SpotifyTokens
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking

/**
 * A Spotify album's menu: Save to library / Remove from library as Android's album menu has them (Apple Music's row:
 * [AppleAlbumLibraryUiTest]), its state asked of Spotify first, written to Your Library, a toast with Undo. Against a fake
 * Spotify only.
 */
class AlbumSaveMenuTest {
    private val server = FakeSpotifyServer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var savedLocale: Locale = Locale.getDefault()

    private object NoTokens : AppleMusicTokenSource {
        override suspend fun developerToken(): String? = null
        override suspend fun userToken(): String? = null
    }

    @BeforeTest
    fun setUp() {
        Locale.setDefault(Locale.ENGLISH)
    }

    @AfterTest
    fun tearDown() {
        Locale.setDefault(savedLocale)
        scope.cancel()
        server.close()
    }

    private fun app(): YoinApp {
        val store = LocalStore(null)
        val secrets = InMemorySecretStore().apply { put("sp", SpotifyTokens("at-1", "rt-1", Long.MAX_VALUE, emptyList(), "c").encode()) }
        store.update { it.copy(accounts = listOf(Account("sp", AccountKind.SPOTIFY, "Spotify · Test User")), activeAccountId = "sp") }
        return YoinApp(
            store, secrets, NoTokens, MacDesktopPlayer(FakeMacPlayerNative()), scope,
            spotifyHttp = JdkSpotifyHttp(), spotifyAuthBase = server.base, spotifyApiBase = server.base,
        )
    }

    private fun waitFor(what: String, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + 8_000
        while (!ok()) {
            if (System.currentTimeMillis() > end) throw AssertionError("timed out waiting for $what")
            Thread.sleep(20)
        }
    }

    @Test
    fun spotifyAlbumMenu_savesAndRemoves_withUndo() = runBlocking {
        val app = app()
        waitFor("the Spotify library") { app.library.value != null }
        val labels = menuLabelsNow()
        val album = LibraryItem("alb-hotfuss", ItemKind.ALBUM, DesktopSource.SPOTIFY_CONNECT, "Hot Fuss", "The Killers")
        fun actions() = itemMenu(app, labels, Offset.Zero, album, scope).groups.flatten()

        // Not known yet: the menu asks Spotify, and offers the action once it knows.
        assertTrue(actions().none { it.label == labels.saveToLibrary || it.label == labels.removeFromLibrary })
        waitFor("asked Spotify") { app.albumLibraryRow(album) == AlbumLibraryRow.SAVE }
        actions().single { it.label == labels.saveToLibrary }.onClick()
        waitFor("saved in Your Library") { "spotify:album:alb-hotfuss" in server.saved }
        assertEquals(AlbumLibraryRow.REMOVE, app.albumLibraryRow(album))
        waitFor("the toast") { app.toasts.any { it.text == "Saved to your library" && it.action == "Undo" } }

        actions().single { it.label == labels.removeFromLibrary }.onClick()
        waitFor("removed") { "spotify:album:alb-hotfuss" !in server.saved }
        assertEquals(AlbumLibraryRow.SAVE, app.albumLibraryRow(album))

        // Undo of the removal saves it again.
        waitFor("the removal's toast") { app.toasts.any { it.text == "Removed from your library" } }
        app.toasts.last { it.text == "Removed from your library" }.onAction?.invoke()
        waitFor("saved again") { "spotify:album:alb-hotfuss" in server.saved }

        // Spotify refuses: the state goes back and Android's message says so.
        server.failLibrary = true
        actions().single { it.label == labels.removeFromLibrary }.onClick()
        waitFor("the refusal") { app.toasts.any { it.text == "Couldn't remove from library" } }
        assertEquals(AlbumLibraryRow.REMOVE, app.albumLibraryRow(album))

        // Not a Spotify album (or not the account in use): no Save to library.
        val other = album.copy(source = DesktopSource.SUBSONIC)
        assertNull(app.albumLibraryRow(other))
        assertTrue(itemMenu(app, labels, Offset.Zero, other, scope).groups.flatten().none { it.label == labels.saveToLibrary })
    }
}
