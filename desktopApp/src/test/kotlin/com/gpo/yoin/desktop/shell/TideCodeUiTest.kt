package com.gpo.yoin.desktop.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import com.gpo.yoin.desktop.app.Anchors
import com.gpo.yoin.desktop.app.LyricsCardContent
import com.gpo.yoin.desktop.app.Popover
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.AlbumRatingRecord
import com.gpo.yoin.desktop.data.FakeTideCatalog
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.data.LibraryItem
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.NoAppleMusicTokens
import com.gpo.yoin.desktop.data.Note
import com.gpo.yoin.desktop.data.PictureTideCodes
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.desktop.player.FakeDesktopPlayer
import com.gpo.yoin.desktop.share.ShareCardPng
import com.gpo.yoin.desktop.share.ShareSubject
import com.gpo.yoin.desktop.theme.ThemeMode
import com.gpo.yoin.desktop.theme.YoinDesktopTheme
import com.gpo.yoin.shared.tidecode.TideCodeContent
import com.gpo.yoin.shared.tidecode.TideCodeKind
import java.io.ByteArrayOutputStream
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

/** The share popover and the lyrics card with a tide code (YOI-246), read off the screen and off the image copied. */
@OptIn(ExperimentalTestApi::class)
class TideCodeUiTest {
    private val shots = File(System.getProperty("yoin.shots") ?: "build/ui-shots", "tide").apply { mkdirs() }
    private var savedLocale: Locale = Locale.getDefault()
    private val savedCopy = LyricsCardOutput.copy
    private val catalog = FakeTideCatalog(mapOf(4242L to FakeTideCatalog.Song("Night Ferry", "Kiri Ono", "Harbor Lights")))
    private val song = TrackItem(DesktopTrack("s1", DesktopSource.SUBSONIC, "Night Ferry", "Kiri Ono", "Harbor Lights", null, 200_000L))
    private val code = TideCodeContent(TideCodeKind.Song, 4242)

    @BeforeTest
    fun setUp() = Locale.setDefault(Locale.US)

    @AfterTest
    fun tearDown() {
        Locale.setDefault(savedLocale)
        LyricsCardOutput.copy = savedCopy
    }

    private fun app(): YoinApp {
        val store = LocalStore(null)
        store.update {
            it.copy(
                accounts = listOf(Account("am", AccountKind.APPLE_MUSIC, "Apple Music")), activeAccountId = "am",
                notes = mapOf(song.key to listOf(Note(id = "n1", atMs = 61_000L, text = "The second chorus, when the strings come in.", createdAt = 1_700_000_000_000L))),
                albumRatings = listOf(AlbumRatingRecord("am", "applemusic", "1440315799", rating = 8.6f, review = "Quiet and warm.", reviewUpdatedAt = 1L, updatedAt = 1L)),
            )
        }
        return YoinApp(store, InMemorySecretStore(), NoAppleMusicTokens, FakeDesktopPlayer(), tideCatalog = catalog)
    }

    private fun run(app: YoinApp, block: DesktopComposeUiTest.() -> Unit) = runDesktopComposeUiTest((520 * SCALE).toInt(), (900 * SCALE).toInt()) {
        mainClock.autoAdvance = false
        app.anchors[Anchors.MENU_POINT] = Rect(Offset(40f * SCALE, 24f * SCALE), Size(1f, 1f))
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(SCALE)) {
                YoinDesktopTheme(0xFF4A5C92.toInt(), ThemeMode.LIGHT) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer)) { PopupLayer(app) }
                }
            }
        }
        frames(600)
        block()
    }

    private fun DesktopComposeUiTest.frames(ms: Long) {
        var t = 0L
        while (t < ms) {
            mainClock.advanceTimeBy(50)
            Thread.sleep(6)
            t += 50
        }
    }

    private fun DesktopComposeUiTest.until(what: String, ok: () -> Boolean) {
        repeat(200) {
            if (ok()) return
            frames(50)
            Thread.sleep(20)
        }
        assertTrue(ok(), what)
    }

    private fun DesktopComposeUiTest.exists(tag: String) = runCatching { onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode() }.isSuccess

    /** The code on the screen, as a screenshot of it would be read. */
    private fun DesktopComposeUiTest.onScreen(): TideCodeContent? = PictureTideCodes.read(png())

    private fun DesktopComposeUiTest.png(): ByteArray =
        ByteArrayOutputStream().also { ImageIO.write(onAllNodes(isRoot()).onFirst().captureToImage().toAwtImage(), "png", it) }.toByteArray()

    @Test
    fun theSharePopoverShowsTheImageAtOnce_andItsCodeOnceFound() {
        val gate = CompletableDeferred<Unit>()
        catalog.gate = gate
        val app = app()
        run(app) {
            app.popover = Popover.Share(ShareSubject.Song(song, null))
            until("the image") { exists(ShareTags.PREVIEW) }
            until("the code asked for") { catalog.asked.isNotEmpty() }
            frames(800)
            assertNull(onScreen(), "the mark alone while it is looked for")
            File(shots, "popover-before.png").writeBytes(png())
            gate.complete(Unit)
            until("the code") { onScreen() == code }
            File(shots, "popover-song.png").writeBytes(png())
            // Opened again: the code is there from the start.
            val asked = catalog.asked.size
            app.popover = null
            frames(800)
            app.popover = Popover.Share(ShareSubject.Song(song, null))
            until("the image again") { exists(ShareTags.PREVIEW) }
            frames(800)
            assertEquals(code, onScreen())
            assertEquals(asked, catalog.asked.size)
        }
    }

    @Test
    fun anAppleMusicAlbumsImageHasItsOwnCode_withoutAsking() {
        val app = app()
        run(app) {
            app.popover = Popover.Share(ShareSubject.Album(LibraryItem("1440315799", ItemKind.ALBUM, DesktopSource.APPLE_MUSIC, "Harbor Lights", "Kiri Ono")))
            until("the album's code") { exists(ShareTags.PREVIEW) && onScreen() == TideCodeContent(TideCodeKind.Album, 1440315799) }
            assertTrue(catalog.asked.isEmpty())
        }
    }

    @Test
    fun theLyricsCardCopiedHasTheCode_theOneOnShow() {
        val copied = mutableListOf<ShareCardPng>()
        LyricsCardOutput.copy = { copied += it; true }
        val card = LyricsCardContent(listOf("Lanterns on the water"), listOf(null), emptySet(), "Night Ferry", "Kiri Ono", null, song)
        for (found in listOf(false, true)) {
            catalog.gate = CompletableDeferred<Unit>().apply { if (found) complete(Unit) }
            val app = app()
            run(app) {
                app.popover = Popover.LyricsCard(card, Anchors.MENU_POINT)
                until("the card") { exists(LyricsCardTags.CARD) }
                frames(800)
                if (found) until("the code") { onScreen() == code }
                if (found) File(shots, "popover-lyrics.png").writeBytes(png())
                onNodeWithTag(LyricsCardTags.COPY).performClick()
                until("the image") { copied.isNotEmpty() }
                assertEquals(if (found) code else null, PictureTideCodes.read(copied.removeLast().bytes))
            }
        }
    }

    private companion object {
        const val SCALE = 2f
    }
}
