package com.gpo.yoin.desktop.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import com.gpo.yoin.desktop.app.Route
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.FakeSubsonicServer
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.data.NoAppleMusicTokens
import com.gpo.yoin.desktop.data.SubsonicSecret
import com.gpo.yoin.desktop.pages.AlbumPage
import com.gpo.yoin.desktop.pages.PageTags
import com.gpo.yoin.desktop.player.DesktopSource
import com.gpo.yoin.desktop.player.FakeDesktopPlayer
import com.gpo.yoin.desktop.theme.ThemeMode
import com.gpo.yoin.desktop.theme.YoinDesktopTheme
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking

/** The release date under an album's songs reads as a date in the app's language, as precisely as the service has it. */
@OptIn(ExperimentalTestApi::class)
class AlbumReleaseDateUiTest {
    private val savedLocale: Locale = Locale.getDefault()

    @AfterTest
    fun tearDown() = Locale.setDefault(savedLocale)

    @Test
    fun aWholeDateInEnglish() = releaseLine(Locale.ENGLISH, """{"year":2022,"month":6,"day":12}""", raw = "2022-06-12", shown = "June 12, 2022")

    @Test
    fun aWholeDateInChinese() = releaseLine(Locale.SIMPLIFIED_CHINESE, """{"year":2022,"month":6,"day":12}""", raw = "2022-06-12", shown = "2022年6月12日")

    @Test
    fun aMonthInEnglish() = releaseLine(Locale.ENGLISH, """{"year":2022,"month":6}""", raw = "2022-06", shown = "June 2022")

    @Test
    fun aMonthInChinese() = releaseLine(Locale.SIMPLIFIED_CHINESE, """{"year":2022,"month":6}""", raw = "2022-06", shown = "2022年6月")

    private fun releaseLine(locale: Locale, json: String, raw: String, shown: String) {
        Locale.setDefault(locale)
        FakeSubsonicServer().use { server ->
            server.albumCount = 1
            server.songsPerAlbum = 3
            server.looks["al-0000"] = FakeSubsonicServer.AlbumLook("Harbor Lights", "Kiri Ono", extraJson = """"year":2022,"releaseDate":$json""")
            val store = LocalStore(null)
            store.update {
                it.copy(accounts = listOf(Account("nav", AccountKind.SUBSONIC, "Navidrome · demo", server.url, "demo")), activeAccountId = "nav")
            }
            store.settings { it.copy(albumTipShown = true) }
            val secrets = InMemorySecretStore().apply { put("nav", SubsonicSecret("token", "salt").encode()) }
            val app = YoinApp(store, secrets, NoAppleMusicTokens, FakeDesktopPlayer())
            runDesktopComposeUiTest(W, H) {
                mainClock.autoAdvance = false
                setContent {
                    CompositionLocalProvider(LocalDensity provides Density(1f), LocalMainWidth provides W.toFloat()) {
                        YoinDesktopTheme(SEED, ThemeMode.LIGHT) {
                            Box(Modifier.fillMaxSize()) { AlbumPage(app, Route.Album("al-0000", DesktopSource.SUBSONIC)) }
                        }
                    }
                }
                until("the songs") { onAllNodesWithTag(PageTags.row(2), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
                until("the release line") { shows(raw) || shows(shown) }
                assertFalse(shows(raw), "the service's own digits: $raw")
                assertTrue(shows(shown), shown)
            }
        }
    }

    private fun DesktopComposeUiTest.shows(text: String) = onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun DesktopComposeUiTest.until(what: String, ok: () -> Boolean) {
        repeat(600) {
            if (ok()) return
            mainClock.advanceTimeBy(50)
            runBlocking { delay(10) }
        }
        assertTrue(ok(), what)
    }

    private companion object {
        const val W = 1280
        const val H = 1200
        const val SEED = 0xFF6750A4.toInt()
    }
}
