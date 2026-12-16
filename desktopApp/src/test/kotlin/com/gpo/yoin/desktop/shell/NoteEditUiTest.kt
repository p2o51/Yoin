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
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.MouseButton
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.NoteRef
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.NoAppleMusicTokens
import com.gpo.yoin.desktop.data.Note
import com.gpo.yoin.desktop.data.TrackItem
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
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Note edit and delete in the Note panel (Mac 0.8 WP3), with the mouse and keys: a note's menu (right-click, or its ⋯
 * key) → Edit → the note card → Done saves (trimmed, `updatedAt` stamped, a mention link kept byte for byte); ⌘↩ and
 * Esc; Align to now; Delete → the toast's Undo brings it back; Backspace at a mention chip takes the whole mention.
 * Writes PNGs (light and dark) to -Pyoin.shots.
 */
@OptIn(ExperimentalTestApi::class)
class NoteEditUiTest {
    private val shots = File(System.getProperty("yoin.shots") ?: "build/ui-shots").apply { mkdirs() }
    private var savedLocale: Locale = Locale.getDefault()

    @BeforeTest
    fun setUp() {
        savedLocale = Locale.getDefault()
        Locale.setDefault(Locale.ENGLISH)
    }

    @AfterTest
    fun tearDown() = Locale.setDefault(savedLocale)

    private val mention = NoteMarkup.serializeMention(NoteMention(MentionKind.Album, "subsonic", "al-harbor", "Harbor Lights", "Kiri Ono"))
    private val track = DesktopTrack(SONG, DesktopSource.SUBSONIC, "灯塔", "林间", "夜航", null, 247_000)
    private val item = TrackItem(track)
    private val key = "subsonic:$SONG"

    private fun app(): YoinApp {
        val store = LocalStore(null)
        store.update { it.copy(accounts = listOf(Account("nav", AccountKind.SUBSONIC, "Navidrome · demo", "http://127.0.0.1:1", "demo")), activeAccountId = "nav") }
        store.addNote(key, Note(id = "n1", atMs = 12_000, text = "Sounds like $mention", createdAt = 1_000L, accountId = "nav", title = "灯塔", artist = "林间"))
        store.addNote(key, Note(id = "n2", atMs = 92_000, text = "the hum under the second verse", createdAt = 2_000L, accountId = "nav", title = "灯塔", artist = "林间"))
        val player = FakeDesktopPlayer(
            DesktopPlaybackState(queue = listOf(track), index = 0, isPlaying = false, positionMs = 36_000, positionSampledAtMs = System.nanoTime() / 1_000_000, durationMs = 247_000),
        )
        return YoinApp(store, InMemorySecretStore(), NoAppleMusicTokens, player).also { it.knowItems(listOf(item)) }
    }

    private fun YoinApp.note(id: String) = store.data.value.notes[key]?.firstOrNull { it.id == id }

    private fun run(app: YoinApp, dark: Boolean = false, block: DesktopComposeUiTest.() -> Unit) =
        runDesktopComposeUiTest((W * SCALE).toInt(), (H * SCALE).toInt()) {
            mainClock.autoAdvance = false
            setContent {
                CompositionLocalProvider(LocalDensity provides Density(SCALE)) {
                    YoinDesktopTheme(SEED, if (dark) ThemeMode.DARK else ThemeMode.LIGHT) {
                        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer)) {
                            Row(Modifier.fillMaxSize()) {
                                Box(Modifier.weight(1f))
                                Column(
                                    Modifier.width(360.dp).fillMaxHeight().padding(8.dp).clip(YoinShapeTokens.ExtraLarge)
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
        repeat(100) {
            if (ok()) return
            frames(50)
        }
        assertTrue(ok(), what)
    }

    private fun DesktopComposeUiTest.shoot(name: String) {
        ImageIO.write(onAllNodes(isRoot()).onFirst().captureToImage().toAwtImage(), "png", File(shots, "$name.png"))
    }

    private fun DesktopComposeUiTest.exists(tag: String) = runCatching { onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode() }.isSuccess

    private fun DesktopComposeUiTest.rightClick(tag: String) {
        onNodeWithTag(tag, useUnmergedTree = true).performMouseInput { click(center, MouseButton.Secondary) }
        frames(400)
    }

    private fun DesktopComposeUiTest.click(tag: String) {
        onNodeWithTag(tag, useUnmergedTree = true).performMouseInput { click(center) }
        frames(400)
    }

    private fun DesktopComposeUiTest.rowText(id: String): String =
        onNodeWithTag(NoteEditTags.row(id), useUnmergedTree = true).fetchSemanticsNode().let { n ->
            val texts = mutableListOf<String>()
            fun walk(node: androidx.compose.ui.semantics.SemanticsNode) {
                node.config.getOrElse(SemanticsProperties.Text) { emptyList() }.forEach { texts += it.text }
                node.children.forEach(::walk)
            }
            walk(n)
            texts.joinToString(" ")
        }

    @Test
    fun aMentionReadsAsItsTitle_neverTheLink() {
        val app = app()
        run(app) {
            val shown = rowText("n1").replace("\u2060", "").replace('\u00A0', ' ')
            assertFalse("yoin:" in shown, shown)
            // A mention reads as its pill: the name alone (no "@"), as Android's NoteMarkupText.
            assertTrue("Sounds like Harbor Lights" in shown, shown)
            assertFalse("@Harbor" in shown, shown)
            shoot("notes-panel-mention")
        }
    }

    @Test
    fun menuEditDone_savesTrimmedWithTheMentionKept() {
        val app = app()
        for (dark in listOf(false, true)) {
            app.store.editNote(key, "n1", "Sounds like $mention", now = 1_000L) // reset between passes
            run(app, dark) {
                rightClick(NoteEditTags.row("n1"))
                assertTrue(exists(MenuTags.row("Edit")))
                assertTrue(exists(MenuTags.row("Align to 0:36")), "Align to now names the playhead's second")
                assertTrue(exists(MenuTags.row("Delete")))
                shoot(if (dark) "notes-menu-dark" else "notes-menu")
                click(MenuTags.row("Edit"))
                eventually("the note card") { exists(NoteEditTags.FIELD) }
                assertEquals(NoteRef(key, "n1"), app.editingNote)
                onNodeWithTag(NoteEditTags.FIELD).performTextInput(", softer  ")
                frames(300)
                shoot(if (dark) "notes-edit-dark" else "notes-edit")
                click(NoteEditTags.DONE)
                eventually("saved and closed") { app.editingNote == null }
                val n = app.note("n1")!!
                assertEquals("Sounds like $mention, softer", n.text)
                assertNotNull(n.updatedAt)
                assertEquals(12_000L, n.atMs)
            }
        }
    }

    @Test
    fun doubleClickOpensTheCard_escPutsItAwayUnchanged_cmdReturnSaves() {
        val app = app()
        run(app) {
            onNodeWithTag(NoteEditTags.row("n2"), useUnmergedTree = true).performMouseInput { doubleClick(center) }
            frames(400)
            eventually("the note card") { exists(NoteEditTags.FIELD) }
            onNodeWithTag(NoteEditTags.FIELD).performTextInput(" typed")
            onNodeWithTag(NoteEditTags.FIELD).performKeyInput { pressKey(Key.Escape) }
            frames(300)
            assertNull(app.editingNote)
            assertEquals("the hum under the second verse", app.note("n2")!!.text)
            assertNull(app.note("n2")!!.updatedAt, "nothing written")

            runOnUiThread { app.editingNote = NoteRef(key, "n2") }
            frames(400)
            onNodeWithTag(NoteEditTags.FIELD).performTextInput(" (bridge)")
            onNodeWithTag(NoteEditTags.FIELD).performKeyInput { withKeyDown(if (com.gpo.yoin.desktop.DesktopOs.isMac) Key.MetaLeft else Key.CtrlLeft) { pressKey(Key.Enter) } }
            frames(300)
            assertNull(app.editingNote)
            assertEquals("the hum under the second verse (bridge)", app.note("n2")!!.text)
        }
    }

    @Test
    fun alignToNowRefilesTheNoteAtThePlayhead() {
        val app = app()
        run(app) {
            runOnUiThread { app.editingNote = NoteRef(key, "n2") }
            frames(400)
            click(NoteEditTags.ALIGN)
            assertNull(app.editingNote)
            assertEquals(36_000L, app.note("n2")!!.atMs)
            assertEquals("the hum under the second verse", app.note("n2")!!.text)
        }
    }

    @Test
    fun deleteThenUndoBringsTheNoteBack() {
        val app = app()
        run(app) {
            rightClick(NoteEditTags.row("n2"))
            click(MenuTags.row("Delete"))
            assertNull(app.note("n2"))
            eventually("the toast") { exists(ToastTags.NEWEST_ACTION) }
            frames(400)
            shoot("notes-deleted-undo")
            click(ToastTags.NEWEST_ACTION)
            eventually("restored") { app.note("n2") != null }
            val back = app.note("n2")!!
            assertEquals("the hum under the second verse", back.text)
            assertEquals(92_000L, back.atMs)
            assertTrue(back.updatedAt!! > back.createdAt, "stamped newer than the delete (Android restoreNote)")
        }
    }

    @Test
    fun emptyingANoteAndSavingDeletesItWithUndo() {
        val app = app()
        run(app) {
            runOnUiThread { app.editingNote = NoteRef(key, "n2") }
            frames(400)
            onNodeWithTag(NoteEditTags.FIELD).performTextReplacement("   ")
            frames(200)
            click(NoteEditTags.DONE)
            assertNull(app.note("n2"))
            eventually("the toast") { app.snack?.action != null }
        }
    }

    @Test
    fun backspaceAtAMentionTakesTheWholeMention() {
        val app = app()
        run(app) {
            runOnUiThread { app.editingNote = NoteRef(key, "n1") }
            frames(400)
            val stored = "Sounds like $mention"
            onNodeWithTag(NoteEditTags.FIELD).performTextInputSelection(TextRange(stored.length))
            onNodeWithTag(NoteEditTags.FIELD).performKeyInput { pressKey(Key.Backspace) }
            frames(200)
            click(NoteEditTags.DONE)
            assertEquals("Sounds like", app.note("n1")!!.text, "the link went whole, never half a link")
        }
    }

    private companion object {
        const val SCALE = 2f
        const val W = 760
        const val H = 560
        const val SEED = 0xFF6750A4.toInt()
        const val SONG = "al-yehang-t1"
    }
}
