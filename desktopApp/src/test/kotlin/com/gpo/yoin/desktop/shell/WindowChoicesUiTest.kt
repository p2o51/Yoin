package com.gpo.yoin.desktop.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import com.gpo.yoin.desktop.DesktopOs
import com.gpo.yoin.desktop.app.MacMenus
import com.gpo.yoin.desktop.app.Route
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.FakeSubsonicServer
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.LyricsProviders
import com.gpo.yoin.desktop.data.NoAppleMusicTokens
import com.gpo.yoin.desktop.data.SubsonicSecret
import com.gpo.yoin.desktop.data.TranslationLanguages
import com.gpo.yoin.desktop.player.DesktopPlaybackState
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.DesktopTrack
import com.gpo.yoin.desktop.player.FakeDesktopPlayer
import com.gpo.yoin.desktop.theme.ThemeMode
import com.gpo.yoin.desktop.theme.YoinDesktopTheme
import com.gpo.yoin.shared.data.lyrics.LyricsResult
import com.gpo.yoin.shared.data.lyrics.LyricsTranslationResult
import com.gpo.yoin.shared.data.model.LyricLine
import com.gpo.yoin.shared.data.model.Lyrics
import java.awt.event.KeyEvent
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * Six small choices of 51's (2026-12-26) in the whole window, in Chinese, with PNGs to -Pyoin.shots (`six-…`): Windows'
 * ? sheet on Ctrl+W, the ✕ of the search fields, Search's best match over the songs on a narrow page, no Translate for a
 * language the desktop can't translate into, Sign in again on an account's row, and the cover of the song a note was
 * started on.
 */
@OptIn(ExperimentalTestApi::class)
class WindowChoicesUiTest {
    private val shots = File(System.getProperty("yoin.shots") ?: "build/ui-shots").apply { mkdirs() }
    private var savedLocale: Locale = Locale.getDefault()
    private lateinit var server: FakeSubsonicServer
    private val secrets = InMemorySecretStore()
    private val oldSecret = SubsonicSecret("token", "salt").encode()

    @BeforeTest
    fun setUp() {
        savedLocale = Locale.getDefault()
        Locale.setDefault(Locale.SIMPLIFIED_CHINESE)
        server = FakeSubsonicServer().apply {
            covers = true
            albumCount = 6
            songsPerAlbum = 6
            artistName = "Kiri Ono"
            listOf("Harbor Lights", "Low Tide", "Night Ferry", "雾港来信", "Glass Orchard", "Winter Harbor").forEachIndexed { i, name ->
                looks["al-%04d".format(i)] = FakeSubsonicServer.AlbumLook(
                    name, "Kiri Ono",
                    if (i == 0) listOf(LONG_TITLE, "Harbor", "Paper Lanterns", "Slow Tide at the Harbor", "Postcards", "Low Sun") else emptyList(),
                    """"year":${2018 + i}""",
                )
            }
        }
    }

    @AfterTest
    fun tearDown() {
        server.close()
        Locale.setDefault(savedLocale)
    }

    private val lines = listOf(
        LyricLine(1_000, "Paper lanterns on the water"), LyricLine(6_000, "Every light a little slower"),
        LyricLine(11_000, "I keep the harbor in my pocket"), LyricLine(16_000, "Fold it when the ferry's gone"),
        LyricLine(21_000, "Morning static, morning static"), LyricLine(26_000, "Sing it back the way you found it"),
    )

    private inner class Providers : LyricsProviders {
        private val lyrics = Lyrics(true, lines)
        override suspend fun autoFetch(title: String, artist: String, durationMs: Long?) = LyricsResult("x", lyrics, "qq", "qq-7")
        override fun servesNative(providerName: String, targetLanguage: String) = TranslationLanguages.isChinese(targetLanguage)
        override fun switchCandidates(currentProviderName: String, targetLanguage: String) = emptyList<String>()
        override suspend fun translation(providerName: String, providerSongId: String?, title: String, artist: String) =
            LyricsTranslationResult("x", lyrics, "y", mapOf(0 to "水面上的纸灯笼", 1 to "每一盏灯都慢一点", 2 to "我把港口放进口袋"), "qq", "qq-7")
    }

    private fun track(id: String, title: String, album: Int) =
        DesktopTrack(id, DesktopSource.SUBSONIC, title, "Kiri Ono", "Harbor Lights", "${server.url}/rest/getCoverArt.view?id=al-%04d".format(album), 247_000)

    private fun account(id: String, user: String = "demo", createdAt: Long = 1) =
        Account(id, AccountKind.SUBSONIC, "Navidrome · $user", server.url, user, createdAt = createdAt)

    /** The first of two songs, paused at 0:36. */
    private fun app(library: Boolean = false, panel: String? = null, accounts: List<Account> = listOf(account("nav"))): YoinApp {
        val store = LocalStore(null)
        accounts.forEach { secrets.put(it.id, oldSecret) }
        store.update { it.copy(accounts = accounts, activeAccountId = "nav") }
        store.settings {
            it.copy(
                volume = 0f, albumTipShown = true, libraryTipShown = true, backupTipShown = true, railExpanded = library,
                panelOpen = panel != null, panelTab = panel ?: "lyrics", translationLanguage = TranslationLanguages.SIMPLIFIED_CHINESE,
            )
        }
        val player = FakeDesktopPlayer(
            DesktopPlaybackState(
                queue = listOf(track("t1", "Harbor", 0), track("t2", "Night Ferry", 2)), index = 0, isPlaying = false,
                positionMs = 36_000, positionSampledAtMs = 0, durationMs = 247_000,
            ),
        )
        return YoinApp(store, secrets, NoAppleMusicTokens, player, lyricsProviders = Providers())
    }

    // ------------------------------------------------------------------ 1: Ctrl+W on Windows

    @Test
    fun theShortcutsSheetSaysWhatClosingTheWindowDoes_onEachOs() {
        for (mac in listOf(false, true)) {
            window(app(), content = { app -> Box(Modifier.fillMaxSize(), Alignment.Center) { ShortcutsSheet(app, mac) } }) {
                shot("six-1-shortcuts-${if (mac) "mac" else "windows"}")
                assertEquals(!mac, shows("退出 Yoin"))
                assertEquals(mac, shows("关闭窗口（音乐继续播放）"))
                assertEquals(!mac, shows("Ctrl"))
            }
        }
    }

    // ------------------------------------------------------------------ 2: the ✕

    @Test
    fun theTopRowsFieldHasAClearKeyOnlyWithWords() = clears(app(), "top-row")

    @Test
    fun theNarrowWindowsFieldHasAClearKeyOnlyWithWords() = clears(app().also { it.startSearch() }, "narrow", width = 1000)

    @Test
    fun theFullScreenLibrarysFieldHasAClearKeyOnlyWithWords() =
        clears(app().also { it.nav.setLibraryFullScreen(true) }, "library-full", within = ShellTags.LIBRARY)

    @Test
    fun theLibraryPanelsFieldHasAClearKeyOnlyWithWords() =
        clears(app(library = true), "library-panel", within = ShellTags.LIBRARY) { tap(hasTestTag(LibraryPanelTags.SEARCH)) }

    /** Types into the one field (in [within]), then clears it by its ✕: empty, and still the field that types. */
    private fun clears(app: YoinApp, name: String, width: Int = 1280, within: String? = null, open: DesktopComposeUiTest.() -> Unit = {}) =
        window(app, width) {
            open()
            fun here(m: SemanticsMatcher) = if (within == null) m else m and hasAnyAncestor(hasTestTag(within))
            val field = here(hasSetTextAction())
            val clear = here(hasContentDescription("清除"))
            until("the field") { exists(field) }
            assertFalse(exists(clear), "nothing to clear")
            onNode(field, useUnmergedTree = true).performTextInput("harbor")
            until("the results") { shows("Harbor Lights") }
            frames(900)
            shot("six-2-clear-$name")
            assertTrue(exists(clear), "a ✕ with words in the field")
            tap(clear)
            assertEquals("", words(field))
            assertTrue(focused(field) && app.typing, "the field keeps the keyboard")
            assertFalse(exists(clear))
            onNode(field, useUnmergedTree = true).performTextInput("tide")
            frames()
            assertEquals("tide", words(field))
            // The keyboard elsewhere: the ✕ brings it back to the field.
            runOnUiThread { focusOwner?.clearFocus() }
            frames()
            assertFalse(focused(field))
            tap(clear)
            assertTrue(focused(field) && words(field) == "")
        }

    // ------------------------------------------------------------------ 3: Search on a narrow page

    @Test
    fun theBestMatchGoesOverTheSongs_whenTheyWouldBeTooNarrow() {
        // 1280 with both side panes: 568 for the page. 1440, the first window: 728, the least with the two side by side.
        for ((width, beside) in listOf(1280 to false, 1440 to true, 1720 to true)) {
            window(app(library = true, panel = "lyrics").also { it.search("harbor") }, width) {
                until("the results") { shows("最佳匹配") && shows(LONG_TITLE) }
                frames(900)
                shot("six-3-search-$width")
                val best = bounds(hasText("最佳匹配"))
                val songs = bounds(hasText("歌曲") and !hasAnyAncestor(hasTestTag(SEARCH_CHIPS)))
                val title = bounds(hasText(LONG_TITLE))
                if (beside) {
                    assertEquals(best.top, songs.top)
                    assertTrue(songs.left > best.right)
                } else {
                    assertTrue(songs.top > best.bottom + CARD, "the songs under the card: $best, $songs")
                    assertEquals(best.left, songs.left)
                }
                println("six-3: window $width, the long title gets ${title.width} dp")
                assertTrue(title.width >= READABLE, "${title.width} dp of the title at $width")
            }
        }
    }

    // ------------------------------------------------------------------ 4: Translate

    @Test
    fun translateIsThereOnlyForChinese() {
        val app = app(panel = "lyrics")
        window(app) {
            val key = hasTestTag(LyricsKeyTags.TRANSLATE)
            fun menuItem() = MacMenus.commands(MacMenus.build(app)).single { it.id == "view.translate" }
            fun lineMenu() = lyricLineMenu(app, LINE_LABELS, app.lyricTools.current()!!.second, 0, androidx.compose.ui.geometry.Offset.Zero)
                .groups.flatten().filterIsInstance<MenuAction>().map { it.label }
            until("the lyrics and their Translate key") { exists(key) }
            assertTrue(menuItem().enabled && "translate" in lineMenu())
            tap(key)
            until("the translation") { app.showTranslation }
            frames(1_600)
            shot("six-4-lyrics-chinese")

            runOnUiThread { app.setTranslationLanguage("English") }
            frames(1_600)
            shot("six-4-lyrics-english")
            assertFalse(exists(key), "no key for a language it can't translate into")
            assertTrue(exists(hasTestTag(LyricsToolTags.FIND)), "the other tools stay")
            assertFalse(app.showTranslation, "nor a translation nobody could hide")
            assertFalse(menuItem().enabled)
            assertFalse("translate" in lineMenu())
            assertFalse(pressT(app), "⌘T is no shortcut then")
            runOnUiThread { app.focusMode = true }
            frames(1_200)
            assertTrue(exists(hasTestTag(LyricsToolTags.FIND)))
            assertFalse(exists(key), "nor in Focus")
            assertEquals("English", app.store.data.value.settings.translationLanguage, "the choice is only read")

            runOnUiThread { app.focusMode = false; app.setTranslationLanguage(TranslationLanguages.TRADITIONAL_CHINESE) }
            until("the key again") { exists(key) }
            assertTrue(menuItem().enabled)
        }
    }

    private fun pressT(app: YoinApp): Boolean =
        handleShortcut(app, KeyEvent(java.awt.Canvas(), KeyEvent.KEY_PRESSED, 0L, DesktopOs.shortcutMask, KeyEvent.VK_T, KeyEvent.CHAR_UNDEFINED))

    // ------------------------------------------------------------------ 5: Sign in again

    @Test
    fun signInAgainOnAnAccountsRowComesBackToThatAccount() {
        val apple = Account("applemusic", AccountKind.APPLE_MUSIC, "Apple Music")
        val app = app(accounts = listOf(account("nav"), account("guest", "guest", 2), apple))
        app.nav.go(Route.Settings)
        window(app) {
            until("the accounts") { shows("Navidrome · guest") }
            frames(600)
            shot("six-5-settings")
            assertEquals(2, count(hasText("重新登录")), "the two servers' accounts, not Apple Music's")
            tap(hasTestTag("settings.signin.guest"))
            shot("six-5-sign-in-again")
            assertEquals(listOf(server.url, "guest", ""), form())
            signIn("new password")
            until("signed in") { app.nav.current == Route.Home }
            val data = app.store.data.value
            assertEquals(listOf("nav", "guest", "applemusic"), data.accounts.map { it.id }, "no new account")
            assertEquals("guest", data.activeAccount?.id)
            assertNotEquals(oldSecret, secrets.get("guest"))
            assertEquals(oldSecret, secrets.get("nav"))
        }
    }

    /** One user added twice (before #768): each row signs in its own account, not the one in use. */
    @Test
    fun signInAgainTakesTheRowsAccount_ofTwoForOneUser() {
        val app = app(accounts = listOf(account("nav"), account("nav-2", createdAt = 2)))
        app.nav.go(Route.Settings)
        window(app) {
            tap(hasTestTag("settings.signin.nav-2"))
            signIn("new password")
            until("signed in") { app.nav.current == Route.Home }
            assertEquals("nav-2", app.store.data.value.activeAccount?.id)
            assertEquals(oldSecret, secrets.get("nav"))
        }
    }

    /** Another user typed over the one filled in is another account; the row's keeps its name and its scores. */
    @Test
    fun anotherUserTypedInTheFormIsAnotherAccount() {
        val app = app()
        app.nav.go(Route.Settings)
        window(app) {
            tap(hasTestTag("settings.signin.nav"))
            onAllNodes(hasSetTextAction() and inPage)[1].performTextInput("other-")
            signIn("new password")
            until("signed in") { app.nav.current == Route.Home }
            val accounts = app.store.data.value.accounts
            assertEquals(listOf("nav" to "demo"), accounts.take(1).map { it.id to it.username })
            assertEquals(2, accounts.size)
            assertEquals(oldSecret, secrets.get("nav"))
        }
    }

    private val inPage = hasAnyAncestor(hasTestTag(ShellTags.PAGE))

    private fun DesktopComposeUiTest.form(): List<String?> = onAllNodes(hasSetTextAction() and inPage).fetchSemanticsNodes().map(::words)

    private fun DesktopComposeUiTest.signIn(password: String) {
        val field = onAllNodes(hasSetTextAction() and inPage)[2]
        field.performTextInput(password)
        frames()
        field.performImeAction()
    }

    // ------------------------------------------------------------------ 6: a note started on the last song

    @Test
    fun aNoteStartedOnTheLastSongShowsThatSongsCover() {
        val app = app(panel = "note")
        window(app) {
            val cover = hasContentDescription("Harbor") and hasAnyAncestor(hasTestTag(COMPOSER_STAMP))
            onNode(hasTestTag(NoteComposerTags.FIELD)).performTextInput("the bells")
            frames()
            val own = bounds(hasTestTag(COMPOSER_STAMP))
            assertFalse(exists(cover), "the playing song's own note has none")
            runOnUiThread { app.player.next() }
            frames(1_200)
            shot("six-6-note-other-song")
            val at = bounds(cover)
            val stamp = bounds(hasTestTag(COMPOSER_STAMP))
            assertEquals(24f to 24f, at.width to at.height)
            assertTrue(at.right < bounds(hasText("0:36") and hasAnyAncestor(hasTestTag(COMPOSER_STAMP))).left, "before the second")
            assertEquals(own.height, stamp.height, "the composer doesn't jump")
            // Back on the song it belongs to: no cover.
            runOnUiThread { app.player.previous() }
            frames()
            assertFalse(exists(cover))
            // Emptied on the other song: the next note is that one's.
            runOnUiThread { app.player.next() }
            frames()
            assertTrue(exists(cover))
            runOnUiThread { app.noteDraft.clear() }
            frames()
            assertFalse(exists(cover))
        }
    }

    // ------------------------------------------------------------------ harness

    private var focusOwner: androidx.compose.ui.focus.FocusManager? = null

    private fun window(
        app: YoinApp,
        width: Int = 1280,
        content: @Composable (YoinApp) -> Unit = { YoinShell(it) },
        block: DesktopComposeUiTest.() -> Unit,
    ) = runDesktopComposeUiTest((width * SCALE).toInt(), (H * SCALE).toInt()) {
        mainClock.autoAdvance = false
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(SCALE)) {
                YoinDesktopTheme(SEED, ThemeMode.LIGHT) {
                    focusOwner = androidx.compose.ui.platform.LocalFocusManager.current
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer)) { content(app) }
                }
            }
        }
        frames(800)
        block()
    }

    private fun DesktopComposeUiTest.frames(ms: Long = 400) {
        repeat((ms / 50).toInt()) {
            mainClock.advanceTimeBy(50)
            Thread.sleep(6)
        }
        waitForIdle()
    }

    private fun DesktopComposeUiTest.until(what: String, ok: () -> Boolean) {
        repeat(200) {
            if (ok()) return
            frames(50)
            Thread.sleep(10)
        }
        assertTrue(ok(), what)
    }

    private fun DesktopComposeUiTest.count(m: SemanticsMatcher) = onAllNodes(m, useUnmergedTree = true).fetchSemanticsNodes().size

    private fun DesktopComposeUiTest.exists(m: SemanticsMatcher) = count(m) > 0

    private fun DesktopComposeUiTest.shows(text: String) = exists(hasText(text))

    /** In dp. */
    private fun DesktopComposeUiTest.bounds(m: SemanticsMatcher): Rect =
        onAllNodes(m, useUnmergedTree = true).onFirst().fetchSemanticsNode().boundsInRoot.let { Rect(it.left / SCALE, it.top / SCALE, it.right / SCALE, it.bottom / SCALE) }

    private fun words(n: SemanticsNode): String? = n.config.getOrNull(SemanticsProperties.EditableText)?.text

    private fun DesktopComposeUiTest.words(m: SemanticsMatcher): String? = words(onNode(m, useUnmergedTree = true).fetchSemanticsNode())

    private fun DesktopComposeUiTest.focused(m: SemanticsMatcher) = onNode(m, useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Focused) == true

    private fun DesktopComposeUiTest.tap(m: SemanticsMatcher) {
        onNode(m, useUnmergedTree = true).performMouseInput { click(center) }
        frames()
    }

    private fun DesktopComposeUiTest.shot(name: String) {
        ImageIO.write(onAllNodes(isRoot()).onFirst().captureToImage().toAwtImage(), "png", File(shots, "$name.png"))
    }

    private companion object {
        const val SCALE = 2f
        const val H = 820
        const val SEED = 0xFF6750A4.toInt()
        const val LONG_TITLE = "Every Light Along the Harbor Goes Out One by One"
        const val SEARCH_CHIPS = com.gpo.yoin.desktop.pages.SearchTags.CHIPS
        const val COMPOSER_STAMP = NoteComposerTags.STAMP

        /** The best match's card. */
        const val CARD = 150f

        /** What a song's title keeps in Search: some 12 Chinese characters. */
        const val READABLE = 170f
        val LINE_LABELS = LyricLineLabels("play", "copy", "copyPicked", "select", "share", "find", "edit", "translate")
    }
}
