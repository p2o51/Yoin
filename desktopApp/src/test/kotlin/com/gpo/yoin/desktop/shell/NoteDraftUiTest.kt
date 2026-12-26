package com.gpo.yoin.desktop.shell

import com.gpo.yoin.desktop.notes.toggleTodo
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import com.gpo.yoin.desktop.app.NotePlace
import com.gpo.yoin.desktop.app.NoteRef
import com.gpo.yoin.desktop.app.PanelTab
import com.gpo.yoin.desktop.app.Route
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.FakeSubsonicServer
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.LyricsProviders
import com.gpo.yoin.desktop.data.NoAppleMusicTokens
import com.gpo.yoin.desktop.data.Note
import com.gpo.yoin.desktop.data.SubsonicSecret
import com.gpo.yoin.desktop.pages.AlbumPage
import com.gpo.yoin.desktop.player.DesktopPlaybackState
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.desktop.player.FakeDesktopPlayer
import com.gpo.yoin.desktop.theme.ThemeMode
import com.gpo.yoin.desktop.theme.YoinDesktopTheme
import com.gpo.yoin.shared.data.lyrics.LyricsResult
import com.gpo.yoin.shared.data.lyrics.LyricsTranslationResult
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Words not saved yet are never lost: a new note stays in the Note panel over a song change, a tab change, the panel
 * closing and playback stopping, and is filed on the song and second it was started on; an edited note's card comes
 * back with its words. The same in the album's scrapbook.
 */
@OptIn(ExperimentalTestApi::class)
class NoteDraftUiTest {
    private var savedLocale: Locale = Locale.getDefault()

    @BeforeTest
    fun setUp() {
        savedLocale = Locale.getDefault()
        Locale.setDefault(Locale.ENGLISH)
    }

    @AfterTest
    fun tearDown() = Locale.setDefault(savedLocale)

    private object NoLyrics : LyricsProviders {
        override suspend fun autoFetch(title: String, artist: String, durationMs: Long?): LyricsResult? = null
        override fun servesNative(providerName: String, targetLanguage: String) = false
        override fun switchCandidates(currentProviderName: String, targetLanguage: String) = emptyList<String>()
        override suspend fun translation(providerName: String, providerSongId: String?, title: String, artist: String): LyricsTranslationResult? = null
    }

    private val first = DesktopTrack("t1", DesktopSource.SUBSONIC, "Harbor", "Kiri Ono", "Harbor Lights", null, 247_000)
    private val second = DesktopTrack("t2", DesktopSource.SUBSONIC, "Night Ferry", "Kiri Ono", "Harbor Lights", null, 200_000)

    /** The first of two songs, paused at 0:36, with the Note panel open; two notes on it. */
    private fun app(): YoinApp {
        val store = LocalStore(null)
        store.update {
            it.copy(
                accounts = listOf(
                    Account("nav", AccountKind.SUBSONIC, "Navidrome · demo", "http://127.0.0.1:1", "demo"),
                    Account("nav2", AccountKind.SUBSONIC, "Navidrome · other", "http://127.0.0.1:1", "other"),
                ),
                activeAccountId = "nav",
            )
        }
        store.settings { it.copy(panelOpen = true, panelTab = "note", albumTipShown = true) }
        store.addNote(FIRST, Note(id = "n1", atMs = 12_000, text = "low hum", createdAt = 1_000L, accountId = "nav"))
        store.addNote(FIRST, Note(id = "n2", atMs = 92_000, text = "second verse", createdAt = 2_000L, accountId = "nav"))
        val player = FakeDesktopPlayer(
            DesktopPlaybackState(queue = listOf(first, second), index = 0, isPlaying = false, positionMs = 36_000, positionSampledAtMs = 0, durationMs = 247_000),
        )
        return YoinApp(store, InMemorySecretStore(), NoAppleMusicTokens, player, lyricsProviders = NoLyrics)
    }

    private fun YoinApp.notes(key: String) = store.data.value.notes[key].orEmpty()

    /** The note written in the test, on either song. */
    private fun YoinApp.written(key: String) = notes(key).filterNot { it.id == "n1" || it.id == "n2" }

    private fun run(app: YoinApp, block: DesktopComposeUiTest.() -> Unit) =
        runDesktopComposeUiTest(480, 700) {
            mainClock.autoAdvance = false
            setContent {
                CompositionLocalProvider(LocalDensity provides Density(1f)) {
                    YoinDesktopTheme(SEED, ThemeMode.LIGHT) {
                        Box(Modifier.fillMaxSize()) { if (app.panelOpen) RightPanel(app, 400f) }
                    }
                }
            }
            frames()
            block()
        }

    private fun DesktopComposeUiTest.frames(ms: Long = 800) {
        repeat((ms / 50).toInt()) { mainClock.advanceTimeBy(50) }
        waitForIdle()
    }

    private fun DesktopComposeUiTest.act(block: () -> Unit) {
        runOnUiThread { block() }
        frames()
    }

    private fun DesktopComposeUiTest.exists(tag: String) = onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun DesktopComposeUiTest.words(tag: String): String? =
        onNodeWithTag(tag).fetchSemanticsNode().config.getOrNull(SemanticsProperties.EditableText)?.text

    private fun DesktopComposeUiTest.type(tag: String, text: String) {
        onNodeWithTag(tag).performTextInput(text)
        frames()
    }

    private fun DesktopComposeUiTest.press(tag: String, key: Key) {
        onNodeWithTag(tag).performKeyInput { pressKey(key) }
        frames()
    }

    private fun DesktopComposeUiTest.click(tag: String) {
        onNodeWithTag(tag, useUnmergedTree = true).performMouseInput { click(center) }
        frames()
    }

    private fun DesktopComposeUiTest.shows(text: String) = onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun aSongChangeKeepsTheWords_andTheyAreFiledOnTheSongTheyWereStartedOn() {
        val app = app()
        run(app) {
            type(NoteComposerTags.FIELD, "the bells")
            act { app.player.next() }
            assertEquals("t2", app.playback.value.current?.id)
            assertEquals("the bells", words(NoteComposerTags.FIELD))
            assertTrue(shows("0:36"), "the note keeps its own second")
            type(NoteComposerTags.FIELD, " again")
            press(NoteComposerTags.FIELD, Key.Enter)
            val note = app.written(FIRST).single()
            assertEquals("the bells again", note.text)
            assertEquals(36_000L, note.atMs)
            assertEquals("Harbor", note.title)
            assertEquals(emptyList(), app.notes(SECOND))
            // Sent: the next note is the playing song's.
            assertEquals("", words(NoteComposerTags.FIELD))
            type(NoteComposerTags.FIELD, "the oars")
            press(NoteComposerTags.FIELD, Key.Enter)
            assertEquals("the oars", app.written(SECOND).single().text)
            assertEquals(0L, app.written(SECOND).single().atMs)
        }
    }

    @Test
    fun anotherTabAndBack_andThePanelClosedAndReopened_keepTheWords() {
        val app = app()
        run(app) {
            type(NoteComposerTags.FIELD, "the bells")
            act { app.selectTab(PanelTab.ABOUT) }
            assertFalse(exists(NoteComposerTags.FIELD))
            assertFalse(app.typing, "Space and the arrows control playback again")
            act { app.selectTab(PanelTab.NOTE) }
            assertEquals("the bells", words(NoteComposerTags.FIELD))
            act { app.togglePanel() }
            assertFalse(exists(NoteComposerTags.FIELD))
            act { app.player.seekTo(50_000) }
            act { app.togglePanel() }
            assertEquals("the bells", words(NoteComposerTags.FIELD))
            type(NoteComposerTags.FIELD, "!")
            press(NoteComposerTags.FIELD, Key.Enter)
            assertEquals("the bells!" to 36_000L, app.written(FIRST).single().let { it.text to it.atMs })
        }
    }

    @Test
    fun playbackStoppingAndStartingAnotherSong_keepsTheWordsOnTheFirst() {
        val app = app()
        run(app) {
            type(NoteComposerTags.FIELD, "the bells")
            act { app.player.play(emptyList()) }
            assertFalse(exists(NoteComposerTags.FIELD), "nothing playing")
            act { app.player.play(listOf(second)) }
            assertEquals("the bells", words(NoteComposerTags.FIELD))
            type(NoteComposerTags.FIELD, "!")
            press(NoteComposerTags.FIELD, Key.Enter)
            assertEquals("the bells!" to 36_000L, app.written(FIRST).single().let { it.text to it.atMs })
            assertEquals(emptyList(), app.notes(SECOND))
        }
    }

    @Test
    fun writeANoteOnTheNextSong_leavesTheWordsWhereTheyWereStarted() {
        val app = app()
        run(app) {
            type(NoteComposerTags.FIELD, "the bells")
            act { app.player.next() }
            act { app.player.seekTo(70_000) }
            act { app.writeNoteNow() }
            assertEquals("the bells", words(NoteComposerTags.FIELD))
            assertTrue(app.typing, "the field is ready to write in")
            press(NoteComposerTags.FIELD, Key.Enter)
            assertEquals("the bells" to 36_000L, app.written(FIRST).single().let { it.text to it.atMs })
            assertEquals(emptyList(), app.notes(SECOND))
        }
    }

    @Test
    fun anAccountSwitchKeepsTheNoteWithTheAccountItWasStartedUnder() {
        val app = app()
        run(app) {
            type(NoteComposerTags.FIELD, "the bells")
            act { app.switchAccount("nav2") }
            assertEquals("the bells", words(NoteComposerTags.FIELD))
            type(NoteComposerTags.FIELD, "!")
            press(NoteComposerTags.FIELD, Key.Enter)
            assertEquals("the bells!" to "nav", app.written(FIRST).single().let { it.text to it.accountId })
        }
    }

    @Test
    fun anEditedNotesCardComesBackWithItsWordsAfterASongChange() {
        val app = app()
        run(app) {
            act { app.startEditing(NoteRef(FIRST, "n1"), NotePlace.PANEL) }
            type(NoteEditTags.FIELD, ", softer")
            act { app.player.next() }
            assertFalse(exists(NoteEditTags.CARD), "another song's notes")
            assertFalse(app.typing, "Space and the arrows control playback again")
            act { app.player.previous() }
            assertEquals("low hum, softer", words(NoteEditTags.FIELD))
            click(NoteEditTags.DONE)
            assertEquals("low hum, softer", app.notes(FIRST).first { it.id == "n1" }.text)
            assertEquals("second verse", app.notes(FIRST).first { it.id == "n2" }.text)
            assertFalse(exists(NoteEditTags.CARD))
        }
    }

    @Test
    fun openingAnotherNoteKeepsTheFirstOnesWords_andEscDropsThem() {
        val app = app()
        run(app) {
            act { app.startEditing(NoteRef(FIRST, "n1"), NotePlace.PANEL) }
            type(NoteEditTags.FIELD, ", softer")
            act { app.startEditing(NoteRef(FIRST, "n2"), NotePlace.PANEL) }
            assertEquals("second verse", words(NoteEditTags.FIELD))
            act { app.startEditing(NoteRef(FIRST, "n1"), NotePlace.PANEL) }
            assertEquals("low hum, softer", words(NoteEditTags.FIELD))
            press(NoteEditTags.FIELD, Key.Escape)
            assertFalse(exists(NoteEditTags.CARD))
            act { app.startEditing(NoteRef(FIRST, "n1"), NotePlace.PANEL) }
            assertEquals("low hum", words(NoteEditTags.FIELD))
        }
    }

    /** The album page on a fake server, its scrapbook open; two notes on its first song. [block] gets a switch for the page. */
    private fun scrapbook(block: DesktopComposeUiTest.(app: YoinApp, show: (Boolean) -> Unit) -> Unit) {
        FakeSubsonicServer().use { server ->
            server.albumCount = 1
            val store = LocalStore(null)
            store.update { it.copy(accounts = listOf(Account("nav", AccountKind.SUBSONIC, "Navidrome · demo", server.url, "demo")), activeAccountId = "nav") }
            store.settings { it.copy(albumTipShown = true) }
            store.addNote(ALBUM_SONG, Note(id = "s1", atMs = 12_000, text = "low hum", createdAt = 1_000L, accountId = "nav"))
            store.addNote(ALBUM_SONG, Note(id = "s2", atMs = 92_000, text = "second verse", createdAt = 2_000L, accountId = "nav"))
            val secrets = InMemorySecretStore().apply { put("nav", SubsonicSecret("token", "salt").encode()) }
            val app = YoinApp(store, secrets, NoAppleMusicTokens, FakeDesktopPlayer(), lyricsProviders = NoLyrics)
            var shown by mutableStateOf(true)
            runDesktopComposeUiTest(1440, 1000) {
                mainClock.autoAdvance = false
                setContent {
                    CompositionLocalProvider(LocalDensity provides Density(1f), LocalMainWidth provides 1440f) {
                        YoinDesktopTheme(SEED, ThemeMode.LIGHT) {
                            Box(Modifier.fillMaxSize()) {
                                if (shown) AlbumPage(app, Route.Album("al-0000", DesktopSource.SUBSONIC, scrapbook = true))
                            }
                        }
                    }
                }
                until { onAllNodes(hasTestTag(NoteEditTags.row("s1")), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
                frames()
                block(app) { shown = it }
            }
        }
    }

    /** The album is read on other threads: frames go by until [ok]. */
    private fun DesktopComposeUiTest.until(ok: () -> Boolean) = waitUntil(timeoutMillis = 10_000) {
        mainClock.advanceTimeBy(50)
        ok()
    }

    @Test
    fun theScrapbookOpensEachNoteWithItsOwnWords_andKeepsUnsavedOnes() = scrapbook { app, show ->
        act { app.startEditing(NoteRef(ALBUM_SONG, "s1"), NotePlace.SCRAPBOOK) }
        type(NoteEditTags.FIELD, ", softer")
        act { app.startEditing(NoteRef(ALBUM_SONG, "s2"), NotePlace.SCRAPBOOK) }
        assertEquals("second verse", words(NoteEditTags.FIELD))
        act { app.startEditing(NoteRef(ALBUM_SONG, "s1"), NotePlace.SCRAPBOOK) }
        act { show(false) }
        act { show(true) }
        until { exists(NoteEditTags.FIELD) }
        assertEquals("low hum, softer", words(NoteEditTags.FIELD))
        click(NoteEditTags.DONE)
        assertEquals(listOf("low hum, softer", "second verse"), app.notes(ALBUM_SONG).sortedBy { it.id }.map { it.text })
    }

    @Test
    fun aNewAlbumNotesWordsSurviveLeavingThePage() = scrapbook { _, show ->
        onAllNodesWithContentDescription("Write an album note", useUnmergedTree = true).onFirst().performMouseInput { click(center) }
        frames()
        onAllNodes(hasSetTextAction()).onFirst().performTextInput("rainy day record")
        frames()
        act { show(false) }
        act { show(true) }
        until { onAllNodes(hasTestTag(NoteEditTags.row("s1")), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        frames()
        assertTrue(shows("rainy day record"), "the note as written so far")
    }

    private companion object {
        const val SEED = 0xFF6750A4.toInt()
        const val FIRST = "subsonic:t1"
        const val SECOND = "subsonic:t2"
        const val ALBUM_SONG = "subsonic:al-0000-1"
    }

    @Test
    fun aNoteChangedOnThePhoneWhileItsCardWasLeft_keepsBothTexts() {
        val app = app()
        run(app) {
            act { app.startEditing(NoteRef(FIRST, "n1"), NotePlace.PANEL) }
            type(NoteEditTags.FIELD, ", softer")
            act { app.player.next() }
            act { app.store.editNote(FIRST, "n1", "low hum, from the phone") }
            act { app.player.previous() }
            assertEquals("low hum, softer", words(NoteEditTags.FIELD))
            click(NoteEditTags.DONE)
            assertEquals("low hum, from the phone", app.notes(FIRST).first { it.id == "n1" }.text)
            val mine = app.written(FIRST).single()
            assertEquals("low hum, softer", mine.text)
            assertEquals(12_000L to "nav", mine.atMs to mine.accountId)
        }
    }

    @Test
    fun aToDoTickedWhileItsCardIsPutAway_isTickedInTheUnsavedWordsToo() {
        val app = app()
        app.store.editNote(FIRST, "n1", "- [ ] ask Kiri\nlow hum")
        run(app) {
            val ref = NoteRef(FIRST, "n1")
            act { app.startEditing(ref, NotePlace.PANEL) }
            type(NoteEditTags.FIELD, ", softer")
            act { app.startEditing(NoteRef(FIRST, "n2"), NotePlace.PANEL) }
            act { app.toggleTodo(ref, "- [ ] ask Kiri\nlow hum", 0) }
            act { app.startEditing(ref, NotePlace.PANEL) }
            click(NoteEditTags.DONE)
            assertEquals("- [x] ask Kiri\nlow hum, softer", app.notes(FIRST).first { it.id == "n1" }.text)
            assertEquals(emptyList(), app.written(FIRST), "one note, not two")
        }
    }

    @Test
    fun theNoteButtonBringsPutAwayWordsBackAtTheirOwnSecond() {
        val app = app()
        run(app) {
            type(NoteComposerTags.FIELD, "the bells")
            act { app.togglePanel() }
            act { app.player.seekTo(120_000) }
            act { app.writeNoteNow() }
            assertEquals("the bells", words(NoteComposerTags.FIELD))
            press(NoteComposerTags.FIELD, Key.Enter)
            assertEquals("the bells" to 36_000L, app.written(FIRST).single().let { it.text to it.atMs })
        }
    }

    @Test
    fun aNoteDeletedOnThePhoneWhileItsCardIsOpen_leavesItsUnsavedWords() {
        val app = app()
        run(app) {
            act { app.startEditing(NoteRef(FIRST, "n1"), NotePlace.PANEL) }
            type(NoteEditTags.FIELD, ", softer")
            act { app.store.deleteNote(FIRST, "n1") } // as a synced tombstone does
            until { app.written(FIRST).isNotEmpty() }
            val mine = app.written(FIRST).single()
            assertEquals("low hum, softer", mine.text)
            assertEquals(12_000L to "nav", mine.atMs to mine.accountId)
            until { exists(NoteEditTags.FIELD) }
            assertEquals("low hum, softer", words(NoteEditTags.FIELD), "still open where it was being written")
            // Deleted here, it goes with its words.
            type(NoteEditTags.FIELD, "!")
            act { app.deleteNote(NoteRef(FIRST, mine.id)) }
            frames(1_000)
            assertEquals(listOf("n2"), app.notes(FIRST).map { it.id })
        }
    }

    @Test
    fun aNoteDeletedOnThePhoneStaysDeleted_whenItsCardHoldsNoNewWords() {
        val app = app()
        run(app) {
            act { app.startEditing(NoteRef(FIRST, "n1"), NotePlace.PANEL) }
            type(NoteEditTags.FIELD, " ")
            act { app.store.deleteNote(FIRST, "n1") }
            until { app.editingNote == null }
            assertEquals(listOf("n2"), app.notes(FIRST).map { it.id })
        }
    }

    @Test
    fun aNewAlbumNotesWordsSurviveSigningOutAndInAgain() = scrapbook { app, show ->
        onAllNodesWithContentDescription("Write an album note", useUnmergedTree = true).onFirst().performMouseInput { click(center) }
        frames()
        onAllNodes(hasSetTextAction()).onFirst().performTextInput("rainy day record")
        frames()
        act { show(false) }
        val url = app.store.data.value.accounts.single().serverUrl.orEmpty()
        act { app.signOut("nav") }
        kotlinx.coroutines.runBlocking { app.signInSubsonic(url, "demo", "secret") }
        act { show(true) }
        until { shows("rainy day record") }
    }

    @Test
    fun aNoteStartedUnderAnAccountSignedOutSince_isFiledUnderTheOneInUse() {
        val app = app()
        run(app) {
            type(NoteComposerTags.FIELD, "the bells")
            act { app.signOut("nav") }
            type(NoteComposerTags.FIELD, "!")
            press(NoteComposerTags.FIELD, Key.Enter)
            assertEquals("the bells!" to "nav2", app.written(FIRST).single().let { it.text to it.accountId })
        }
    }
}
