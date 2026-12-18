package com.gpo.yoin.desktop.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.KeyPress
import com.gpo.yoin.desktop.app.NoteRef
import com.gpo.yoin.desktop.app.PopKey
import com.gpo.yoin.desktop.app.Route
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.NoAppleMusicTokens
import com.gpo.yoin.desktop.data.Note
import com.gpo.yoin.desktop.data.PlayRecord
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.data.TrackSnapshot
import com.gpo.yoin.desktop.notes.BacklinkTags
import com.gpo.yoin.desktop.notes.LocalNoteMentions
import com.gpo.yoin.desktop.notes.MentionPickerTags
import com.gpo.yoin.desktop.notes.NoteFieldTags
import com.gpo.yoin.desktop.notes.NoteMarkupTags
import com.gpo.yoin.desktop.notes.mentionAccountKey
import com.gpo.yoin.desktop.notes.noteMentions
import com.gpo.yoin.desktop.player.DesktopPlaybackState
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.desktop.player.FakeDesktopPlayer
import com.gpo.yoin.desktop.ported.theme.YoinShapeTokens
import com.gpo.yoin.desktop.theme.ThemeMode
import com.gpo.yoin.desktop.theme.YoinDesktopTheme
import com.gpo.yoin.shared.notes.MentionKind
import com.gpo.yoin.shared.notes.NoteMarkup
import com.gpo.yoin.shared.notes.NoteMention
import com.gpo.yoin.shared.notes.NoteTool
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Mentions in the Note panel, with the mouse and keys: `@` in a note opens the picker under it, ↓ ↩ mention the row
 * (the link keeps Android's id and the account's key); a mention reads as a pill that opens its album's scrapbook; a
 * to-do's box ticks; 被提及 lists the notes elsewhere that name this song and opens where they were written; the
 * formatting bar. Writes PNGs (light and dark) to -Pyoin.shots.
 */
@OptIn(ExperimentalTestApi::class)
class NoteMentionsUiTest {
    private val shots = File(System.getProperty("yoin.shots") ?: "build/ui-shots").apply { mkdirs() }
    private var savedLocale: Locale = Locale.getDefault()

    @BeforeTest
    fun setUp() {
        savedLocale = Locale.getDefault()
        Locale.setDefault(Locale.ENGLISH)
    }

    @AfterTest
    fun tearDown() = Locale.setDefault(savedLocale)

    private val nav = Account("nav", AccountKind.SUBSONIC, "Navidrome · demo", "http://127.0.0.1:1", "demo")
    private val harbor = DesktopTrack("t1", DesktopSource.SUBSONIC, "Harbor", "Kiri Ono", "Harbor Lights", null, 247_000)
    private val item = TrackItem(harbor, albumId = "al-1", artistId = "ar-1")
    private val key = "subsonic:t1"
    private val album = NoteMention(MentionKind.Album, "subsonic", "al-1", "Harbor Lights", "Kiri Ono")
    private val song = NoteMention(MentionKind.Track, "subsonic", "t1", "Harbor", "Kiri Ono")

    private fun app(): YoinApp {
        val store = LocalStore(null)
        store.update {
            it.copy(
                accounts = listOf(nav), activeAccountId = "nav",
                plays = listOf(
                    PlayRecord(TrackSnapshot("t2", DesktopSource.SUBSONIC, "Night Drive", "Kiri Ono", "Harbor Lights", "al-1", "ar-1", null), "nav", 2_000L),
                    PlayRecord(TrackSnapshot("t9", DesktopSource.SUBSONIC, "Low Tide", "Mika", "Tidepools", "al-9", null, null), "nav", 1_000L),
                ),
            )
        }
        store.addNote(key, Note(id = "n1", atMs = 12_000, text = "Sounds like " + NoteMarkup.serializeMention(album), createdAt = 1_000L, accountId = "nav", title = "Harbor", artist = "Kiri Ono"))
        store.addNote(key, Note(id = "n2", atMs = 92_000, text = "- [ ] find the vinyl", createdAt = 2_000L, accountId = "nav", title = "Harbor", artist = "Kiri Ono"))
        // A note on another song that names this one: 被提及.
        store.addNote("subsonic:t9", Note(id = "n9", atMs = 30_000, text = "the same hum as " + NoteMarkup.serializeMention(song), createdAt = System.currentTimeMillis() - 3 * 86_400_000L, accountId = "nav", title = "Low Tide", artist = "Mika"))
        val player = FakeDesktopPlayer(
            DesktopPlaybackState(queue = listOf(harbor), index = 0, isPlaying = false, positionMs = 36_000, positionSampledAtMs = System.nanoTime() / 1_000_000, durationMs = 247_000),
        )
        return YoinApp(store, InMemorySecretStore(), NoAppleMusicTokens, player).also { it.knowItems(listOf(item)) }
    }

    private fun YoinApp.note(k: String, id: String) = store.data.value.notes[k]?.firstOrNull { it.id == id }

    private fun run(app: YoinApp, dark: Boolean = false, block: DesktopComposeUiTest.() -> Unit) =
        runDesktopComposeUiTest((W * SCALE).toInt(), (H * SCALE).toInt()) {
            mainClock.autoAdvance = false
            setContent {
                CompositionLocalProvider(LocalDensity provides Density(SCALE), LocalNoteMentions provides app.noteMentions) {
                    YoinDesktopTheme(SEED, if (dark) ThemeMode.DARK else ThemeMode.LIGHT) {
                        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer)) {
                            Row(Modifier.fillMaxSize()) {
                                Box(Modifier.weight(1f))
                                Column(
                                    Modifier.width(380.dp).fillMaxHeight().padding(8.dp).clip(YoinShapeTokens.ExtraLarge)
                                        .background(MaterialTheme.colorScheme.surfaceContainerLowest),
                                ) { NoteTab(app, item) }
                            }
                            PopupLayer(app)
                        }
                    }
                }
            }
            frames(800)
            block()
        }

    private fun DesktopComposeUiTest.frames(ms: Long = 400) {
        var t = 0L
        while (t < ms) {
            mainClock.advanceTimeBy(50)
            Thread.sleep(6)
            t += 50
        }
    }

    private fun DesktopComposeUiTest.eventually(what: String, ok: () -> Boolean) {
        repeat(120) {
            if (ok()) return
            frames(50)
        }
        assertTrue(ok(), what)
    }

    private fun DesktopComposeUiTest.shoot(name: String) {
        ImageIO.write(onAllNodes(isRoot()).onFirst().captureToImage().toAwtImage(), "png", File(shots, "$name.png"))
    }

    private fun DesktopComposeUiTest.exists(tag: String) = onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun DesktopComposeUiTest.click(tag: String) {
        onNodeWithTag(tag, useUnmergedTree = true).performMouseInput { click(center) }
        frames(400)
    }

    /** A key as the window's AWT dispatch hands it to the topmost surface (the picker). */
    private fun DesktopComposeUiTest.key(app: YoinApp, k: PopKey) {
        var taken = false
        runOnUiThread { taken = app.keyLayers.lastOrNull()?.onKey(KeyPress(k)) == true }
        assertTrue(taken, "$k went to the picker")
        frames(200)
    }

    @Test
    fun atOpensThePicker_keysMentionTheTopRow() {
        for (dark in listOf(false, true)) {
            val app = app()
            run(app, dark) {
                runOnUiThread { app.editingNote = NoteRef(key, "n2") }
                frames(400)
                eventually("the note card") { exists(NoteEditTags.FIELD) }
                onNodeWithTag(NoteEditTags.FIELD).performTextInput(" @")
                frames(400)
                eventually("the picker") { exists(MentionPickerTags.SURFACE) }
                // Nothing typed yet: the song playing first, then this Mac's plays.
                assertTrue(exists(MentionPickerTags.row(MentionKind.Track, "t1")))
                assertTrue(exists(MentionPickerTags.row(MentionKind.Track, "t2")))
                shoot(if (dark) "notes-picker-recent-dark" else "notes-picker-recent")
                onNodeWithTag(NoteEditTags.FIELD).performTextInput("n")
                frames(400)
                eventually("Night Drive for “n”") { exists(MentionPickerTags.row(MentionKind.Track, "t2")) }
                shoot(if (dark) "notes-picker-dark" else "notes-picker")
                key(app, PopKey.DOWN)
                key(app, PopKey.UP)
                key(app, PopKey.ENTER)
                eventually("the picker goes") { !exists(MentionPickerTags.SURFACE) }
                click(NoteEditTags.DONE)
                eventually("saved") { app.editingNote == null }
                val text = app.note(key, "n2")!!.text
                val m = NoteMarkup.mentions(text).single()
                assertEquals(MentionKind.Track, m.kind)
                assertEquals("t2", m.id)
                assertEquals("Night Drive", m.title)
                assertEquals(mentionAccountKey(nav), m.account, "the link names the account it came from")
            }
        }
    }

    @Test
    fun escClosesThePicker_andLeavesTheAtAsTyped() {
        val app = app()
        run(app) {
            runOnUiThread { app.editingNote = NoteRef(key, "n2") }
            frames(400)
            onNodeWithTag(NoteEditTags.FIELD).performTextInput(" @nig")
            frames(400)
            eventually("the picker") { exists(MentionPickerTags.SURFACE) }
            key(app, PopKey.ESCAPE)
            eventually("closed") { !exists(MentionPickerTags.SURFACE) }
            assertTrue(app.editingNote != null, "Esc closed the picker, not the note")
            click(NoteEditTags.DONE)
            assertEquals("- [ ] find the vinyl @nig", app.note(key, "n2")!!.text)
        }
    }

    @Test
    fun aMentionIsAPillThatOpensItsAlbumsScrapbook_andPeeksOnHover() {
        for (dark in listOf(false, true)) {
            val app = app()
            run(app, dark) {
                eventually("the pill") { exists(NoteMarkupTags.pill(0)) }
                eventually("被提及") { exists(BacklinkTags.SECTION) }
                onNodeWithText("Mentioned in").assertExists()
                shoot(if (dark) "notes-pills-backlinks-dark" else "notes-pills-backlinks")
                onNodeWithTag(NoteMarkupTags.pill(0), useUnmergedTree = true).performMouseInput { moveTo(center) }
                frames(800)
                eventually("the peek") { exists(NoteMarkupTags.PEEK) }
                shoot(if (dark) "notes-pill-peek-dark" else "notes-pill-peek")
                val before = app.player.state.value.positionMs
                click(NoteMarkupTags.pill(0))
                eventually("the album's scrapbook") { app.nav.current == Route.Album("al-1", DesktopSource.SUBSONIC, scrapbook = true) }
                assertEquals(before, app.player.state.value.positionMs, "the press opened the mention, the row didn't also seek")
            }
        }
    }

    @Test
    fun aBacklinkOpensWhereItWasWritten() {
        val app = app()
        run(app) {
            eventually("被提及") { exists(BacklinkTags.row(0)) }
            click(BacklinkTags.row(0))
            eventually("Low Tide's album, at that song") {
                app.nav.current == Route.Album("al-9", DesktopSource.SUBSONIC, focusTrackId = "t9", scrapbook = true)
            }
        }
    }

    @Test
    fun aTodosBoxTicks() {
        val app = app()
        run(app) {
            eventually("the to-do") { exists(NoteEditTags.row("n2")) }
            onNodeWithText("find the vinyl", substring = true, useUnmergedTree = true).performMouseInput { click(Offset(6f * SCALE, centerY)) }
            frames(400)
            eventually("ticked") { app.note(key, "n2")!!.text == "- [x] find the vinyl" }
            assertTrue(app.note(key, "n2")!!.updatedAt != null, "stamped, so it syncs")
        }
    }

    @Test
    fun theFormattingBarWorksOnTheSelection() {
        val app = app()
        run(app) {
            runOnUiThread { app.editingNote = NoteRef(key, "n1") }
            frames(400)
            eventually("the bar") { exists(NoteFieldTags.BAR) }
            click(NoteFieldTags.tool(NoteTool.Heading))
            click(NoteEditTags.DONE)
            assertTrue(app.note(key, "n1")!!.text.startsWith("# Sounds like"), app.note(key, "n1")!!.text)
        }
    }

    /** The scrapbook's 被提及: the song note that names one of the album's songs, in the scrapbook's paper and ink. */
    @Test
    fun theScrapbookListsWhereTheAlbumIsMentioned() {
        for (dark in listOf(false, true)) {
            val app = app()
            app.store.addAlbumNote(
                "subsonic:album:al-9",
                Note(id = "s9", text = "Reminds me of " + NoteMarkup.serializeMention(album), createdAt = System.currentTimeMillis() - 86_400_000L, accountId = "nav"),
            )
            val head = com.gpo.yoin.desktop.data.LibraryItem("al-1", com.gpo.yoin.desktop.data.ItemKind.ALBUM, DesktopSource.SUBSONIC, "Harbor Lights", "Kiri Ono")
            val collection = com.gpo.yoin.desktop.data.TrackCollection(head, listOf(item))
            runDesktopComposeUiTest((W * SCALE).toInt(), (H * SCALE).toInt()) {
                mainClock.autoAdvance = false
                setContent {
                    CompositionLocalProvider(LocalDensity provides Density(SCALE), LocalNoteMentions provides app.noteMentions) {
                        YoinDesktopTheme(SEED, if (dark) ThemeMode.DARK else ThemeMode.LIGHT) {
                            val colors = com.gpo.yoin.desktop.ported.component.scrapbookColors()
                            Box(Modifier.fillMaxSize().background(colors.paper).padding(24.dp)) {
                                com.gpo.yoin.desktop.notes.AlbumBacklinks(app, collection, colors.ink, colors.clipping, colors.onClipping, Modifier.width(460.dp))
                            }
                        }
                    }
                }
                frames(800)
                eventually("two places") { exists(BacklinkTags.row(1)) }
                onNodeWithText("2 places").assertExists()
                shoot(if (dark) "scrapbook-backlinks-dark" else "scrapbook-backlinks")
            }
        }
    }

    private companion object {
        const val SCALE = 2f
        const val W = 780
        const val H = 600
        const val SEED = 0xFF6750A4.toInt()
    }
}
