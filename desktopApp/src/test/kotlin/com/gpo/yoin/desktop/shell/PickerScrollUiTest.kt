package com.gpo.yoin.desktop.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.KeyPress
import com.gpo.yoin.desktop.app.NoteRef
import com.gpo.yoin.desktop.app.PopKey
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.FakeSubsonicServer
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.LyricsProviders
import com.gpo.yoin.desktop.data.NoAppleMusicTokens
import com.gpo.yoin.desktop.data.Note
import com.gpo.yoin.desktop.data.PlayRecord
import com.gpo.yoin.desktop.data.SubsonicSecret
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.data.TrackSnapshot
import com.gpo.yoin.desktop.notes.LocalNoteMentions
import com.gpo.yoin.desktop.notes.MentionPickerTags
import com.gpo.yoin.desktop.notes.noteMentions
import com.gpo.yoin.desktop.player.DesktopPlaybackState
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.desktop.player.FakeDesktopPlayer
import com.gpo.yoin.desktop.theme.ThemeMode
import com.gpo.yoin.desktop.theme.YoinDesktopTheme
import com.gpo.yoin.shared.data.lyrics.LyricsResult
import com.gpo.yoin.shared.data.lyrics.LyricsTranslationResult
import com.gpo.yoin.shared.notes.MentionKind
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The Add to playlist popover's and the @ picker's lists: only the keys scroll them, and only for a row out of view; a click
 * or the pointer leaves them where they are. The @ picker also says when the server is out of reach.
 */
@OptIn(ExperimentalTestApi::class)
class PickerScrollUiTest {
    private lateinit var home: FakeSubsonicServer
    private var savedLocale: Locale = Locale.getDefault()

    @BeforeTest
    fun setUp() {
        savedLocale = Locale.getDefault()
        Locale.setDefault(Locale.ENGLISH)
        home = FakeSubsonicServer()
        (1..COUNT).forEach { i ->
            home.playlists[playlist(i)] = FakeSubsonicServer.Playlist("List $i", "demo", CopyOnWriteArrayList(listOf("x$i")), "2026-11-%02dT10:00:00Z".format(COUNT + 1 - i))
        }
    }

    @AfterTest
    fun tearDown() {
        home.close()
        Locale.setDefault(savedLocale)
    }

    private object NoLyrics : LyricsProviders {
        override suspend fun autoFetch(title: String, artist: String, durationMs: Long?): LyricsResult? = null
        override fun servesNative(providerName: String, targetLanguage: String) = false
        override fun switchCandidates(currentProviderName: String, targetLanguage: String) = emptyList<String>()
        override suspend fun translation(providerName: String, providerSongId: String?, title: String, artist: String): LyricsTranslationResult? = null
    }

    private fun playlist(i: Int) = "pl-%02d".format(i)
    private fun play(i: Int) = MentionPickerTags.row(MentionKind.Track, "t$i")

    private val harbor = DesktopTrack("t0", DesktopSource.SUBSONIC, "Harbor", "Kiri Ono", "Harbor Lights", null, 247_000)
    private val item = TrackItem(harbor, albumId = "al-0", artistId = "ar-0")
    private val key = "subsonic:t0"

    private fun app(url: String): YoinApp {
        val store = LocalStore(null)
        store.update {
            it.copy(
                accounts = listOf(Account("nav", AccountKind.SUBSONIC, "Navidrome", url, "demo")), activeAccountId = "nav",
                plays = (1..COUNT).map { i -> PlayRecord(TrackSnapshot("t$i", DesktopSource.SUBSONIC, "Song $i", "Artist $i", "Album $i", "al-$i"), "nav", 10_000L - i) },
            )
        }
        store.addNote(key, Note(id = "n1", atMs = 12_000, text = "hum", createdAt = 1_000L, accountId = "nav", title = "Harbor", artist = "Kiri Ono"))
        val secrets = InMemorySecretStore().apply { put("nav", SubsonicSecret("token", "salt").encode()) }
        val player = FakeDesktopPlayer(
            DesktopPlaybackState(queue = listOf(harbor), index = 0, isPlaying = false, positionMs = 36_000, positionSampledAtMs = System.nanoTime() / 1_000_000, durationMs = 247_000),
        )
        return YoinApp(store, secrets, NoAppleMusicTokens, player, lyricsProviders = NoLyrics).also { it.knowItems(listOf(item)) }
    }

    private fun window(app: YoinApp, page: @Composable () -> Unit, block: DesktopComposeUiTest.() -> Unit) = runDesktopComposeUiTest(1280, 800) {
        mainClock.autoAdvance = false
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f), LocalNoteMentions provides app.noteMentions) {
                YoinDesktopTheme(0xFF6750A4.toInt(), ThemeMode.LIGHT) {
                    Box(Modifier.fillMaxSize()) {
                        page()
                        PopupLayer(app)
                    }
                }
            }
        }
        until("the library") { app.library.value != null }
        frames(800)
        block()
    }

    private fun DesktopComposeUiTest.frames(ms: Long) {
        val end = mainClock.currentTime + ms
        while (mainClock.currentTime < end) mainClock.advanceTimeByFrame()
    }

    private fun DesktopComposeUiTest.until(what: String, ok: () -> Boolean) {
        waitUntil(what, 15_000) {
            mainClock.advanceTimeByFrame()
            ok()
        }
        frames(400)
    }

    private fun DesktopComposeUiTest.exists(tag: String) = onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun DesktopComposeUiTest.says(text: String) = onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun DesktopComposeUiTest.top(tag: String) = onNodeWithTag(tag, useUnmergedTree = true).getUnclippedBoundsInRoot().top.value

    /** All of the row shows, none of it cut by the list's edges. */
    private fun DesktopComposeUiTest.whole(tag: String): Boolean {
        if (!exists(tag)) return false
        val node = onNodeWithTag(tag, useUnmergedTree = true)
        val shown = node.getBoundsInRoot()
        val full = node.getUnclippedBoundsInRoot()
        return abs((shown.bottom - shown.top).value - (full.bottom - full.top).value) < 0.6f
    }

    private fun DesktopComposeUiTest.key(app: YoinApp, k: PopKey) {
        var taken = false
        runOnUiThread { taken = app.keyLayers.lastOrNull()?.onKey(KeyPress(k)) == true }
        assertTrue(taken, "$k went to the list")
        frames(400)
    }

    private fun playlists(block: DesktopComposeUiTest.(YoinApp) -> Unit) {
        val app = app(home.url)
        window(app, { Column { Box(Modifier.weight(1f)); BottomBar(app, ShellLayout.compute(1280f, false, false)) } }) {
            runOnUiThread { app.requestAddToPlaylist(item) }
            until("the playlists") { exists(PlaylistTags.row(playlist(1))) }
            block(app)
        }
    }

    private fun DesktopComposeUiTest.openPicker(app: YoinApp, typed: String) {
        runOnUiThread { app.editingNote = NoteRef(key, "n1") }
        until("the note's card") { exists(NoteEditTags.FIELD) }
        onNodeWithTag(NoteEditTags.FIELD).performTextInput(" @")
        until("the picker") { exists(MentionPickerTags.SURFACE) }
        if (typed.isNotEmpty()) onNodeWithTag(NoteEditTags.FIELD).performTextInput(typed)
    }

    @Composable
    private fun Notes(app: YoinApp) = Column(Modifier.width(380.dp).fillMaxHeight()) { NoteTab(app, item) }

    @Test
    fun clickingAPlaylistLeavesTheListWhereItIs() = playlists {
        val row = PlaylistTags.row(playlist(4))
        assertTrue(whole(row))
        val before = top(row)
        onNodeWithTag(row, useUnmergedTree = true).performMouseInput { moveTo(center); press(); release() }
        frames(600)
        assertTrue(exists(row), "scrolled away")
        assertEquals(before, top(row), 0.6f, "the list moved under the click")
    }

    @Test
    fun playlistKeysScrollOnlyForARowOutOfView() = playlists { app ->
        val first = PlaylistTags.row(playlist(1))
        val last = PlaylistTags.row(playlist(COUNT))
        val before = top(first)
        repeat(3) { key(app, PopKey.DOWN) }
        assertTrue(exists(first), "scrolled away")
        assertEquals(before, top(first), 0.6f, "the row was in view already")

        assertFalse(whole(last))
        key(app, PopKey.END)
        assertTrue(whole(last), "End shows the last playlist")
        key(app, PopKey.HOME)
        assertTrue(whole(first), "Home comes back to the top")
    }

    @Test
    fun pointingAtAMentionLeavesTheListWhereItIs() {
        val app = app(DOWN)
        window(app, { Notes(app) }) {
            openPicker(app, "")
            until("the plays") { exists(play(3)) }
            assertTrue(whole(play(3)))
            val before = top(play(3))
            onNodeWithTag(play(3), useUnmergedTree = true).performMouseInput { moveTo(center) }
            frames(600)
            assertTrue(exists(play(3)), "scrolled away")
            assertEquals(before, top(play(3)), 0.6f, "the list moved under the pointer")
        }
    }

    @Test
    fun mentionKeysScrollOnlyForARowOutOfView() {
        val app = app(DOWN)
        window(app, { Notes(app) }) {
            openPicker(app, "")
            until("the plays") { exists(play(3)) }
            val before = top(play(3))
            repeat(2) { key(app, PopKey.DOWN) }
            assertTrue(exists(play(3)), "scrolled away")
            assertEquals(before, top(play(3)), 0.6f, "the row was in view already")
            assertFalse(whole(play(7)))
            repeat(5) { key(app, PopKey.DOWN) }
            assertTrue(whole(play(7)), "the eighth row is brought in")
        }
    }

    @Test
    fun aMentionSearchSaysTheServerIsOutOfReach() {
        val app = app(DOWN)
        window(app, { Notes(app) }) {
            openPicker(app, "zzz")
            until("the reason, not \"no match\"") { says("Couldn't reach the server") }
            assertTrue(says("Try again"))
            assertFalse(says(NONE))
        }
    }

    private companion object {
        const val COUNT = 14

        /** Nobody listens there: every request is refused at once. */
        const val DOWN = "http://127.0.0.1:1"
        const val NONE = "matches “zzz”"
    }
}
