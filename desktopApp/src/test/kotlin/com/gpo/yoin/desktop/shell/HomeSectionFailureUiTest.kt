package com.gpo.yoin.desktop.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.Account
import com.gpo.yoin.desktop.data.AccountKind
import com.gpo.yoin.desktop.data.HomeFeed
import com.gpo.yoin.desktop.data.InMemorySecretStore
import com.gpo.yoin.desktop.data.LocalStore
import com.gpo.yoin.desktop.musickit.AppleMusicTokenSource
import com.gpo.yoin.desktop.pages.HomePage
import com.gpo.yoin.desktop.pages.HomeTags
import com.gpo.yoin.desktop.player.FakeMacPlayerNative
import com.gpo.yoin.desktop.player.MacDesktopPlayer
import com.gpo.yoin.desktop.spotify.FakeSpotifyServer
import com.gpo.yoin.desktop.spotify.JdkSpotifyHttp
import com.gpo.yoin.desktop.spotify.SpotifyTokens
import com.gpo.yoin.desktop.theme.ThemeMode
import com.gpo.yoin.desktop.theme.YoinDesktopTheme
import com.gpo.yoin.shared.home.HomeSection
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/**
 * YOI-95: a Spotify account's Home when one library endpoint fails (a development-mode app refused, or rate limited, on
 * `GET /me/albums` while search and the rest answer — the owner's Mac showed "Couldn't load this page"): the other
 * sections show, the failed one says so in one line with Try again. Against [FakeSpotifyServer] only.
 */
@OptIn(ExperimentalTestApi::class)
class HomeSectionFailureUiTest {
    private val shots = File(System.getProperty("yoin.shots") ?: "build/ui-shots").apply { mkdirs() }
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
        store.settings { it.copy(volume = 0f, albumTipShown = true) }
        return YoinApp(
            store, secrets, NoTokens, MacDesktopPlayer(FakeMacPlayerNative()), scope,
            spotifyHttp = JdkSpotifyHttp(), spotifyAuthBase = server.base, spotifyApiBase = server.base,
        )
    }

    private fun DesktopComposeUiTest.frames(ms: Long = 600) {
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

    private fun DesktopComposeUiTest.has(tag: String) = runCatching { onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode() }.isSuccess

    private fun DesktopComposeUiTest.hasText(text: String) =
        runCatching { onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)

    @Test
    fun homeShowsTheOtherSections_whenOneEndpointIsRefusedOrRateLimited() {
        for ((status, dark) in listOf(403 to false, 429 to true)) {
            server.failPaths.clear()
            server.failPaths["me/albums"] = status
            server.retryAfterSeconds = 1
            val app = app()
            val mode = if (dark) "dark" else "light"
            runDesktopComposeUiTest(W * SCALE.toInt(), H * SCALE.toInt()) {
                mainClock.autoAdvance = false
                setContent {
                    CompositionLocalProvider(LocalDensity provides Density(SCALE)) {
                        YoinDesktopTheme(SEED, if (dark) ThemeMode.DARK else ThemeMode.LIGHT) {
                            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLowest)) {
                                CompositionLocalProvider(LocalMainWidth provides W.toFloat()) { HomePage(app) }
                            }
                        }
                    }
                }
                val note = HomeTags.failed(HomeSection.RecentlyAdded.id)
                until("Home with Recently Added's note ($status)") { has(note) }
                frames(600)
                ImageIO.write(onAllNodes(isRoot()).onFirst().captureToImage().toAwtImage(), "png", File(shots, "home-spotify-$status-$mode.png"))
                assertTrue(!hasText("Couldn't load this page"), "Home itself loads ($status)")
                // Recently played (its own endpoint) fills Jump Back In and Activities.
                assertTrue(hasText("Album alb1"), "the recently played albums show ($status)")
                if (status == 403) {
                    // Playlists answered: Your Playlists shows them.
                    assertTrue(hasText("Mine"), "Your Playlists shows")
                    // Try again reads Home again: with the endpoint back, the section fills.
                    server.failPaths.clear()
                    app.library.value?.let { (it as com.gpo.yoin.desktop.spotify.SpotifyLibrary).reload() }
                    onNodeWithText("Try again", useUnmergedTree = true).performMouseInput { moveTo(center); press(); release() }
                    until("Recently Added fills after Try again") { !has(note) && hasText("Recently Added") }
                }
            }
        }
    }

    @Test
    fun failedReadsMapToTheirSections() {
        assertEquals(setOf(HomeSection.RecentlyAdded), HomeFeed.failedSections(setOf(HomeFeed.Part.NEWEST, HomeFeed.Part.FREQUENT)))
        assertEquals(
            setOf(HomeSection.RecentlyPlayed, HomeSection.JumpBackIn, HomeSection.YourPlaylists),
            HomeFeed.failedSections(setOf(HomeFeed.Part.RECENT, HomeFeed.Part.FREQUENT, HomeFeed.Part.PLAYLISTS)),
        )
        assertEquals(setOf(HomeSection.RecentlyPlayed), HomeFeed.failedSections(setOf(HomeFeed.Part.RECENT)))
        assertEquals(emptySet(), HomeFeed.failedSections(emptySet()))
    }

    private companion object {
        const val SCALE = 2f
        const val W = 1200
        const val H = 1000
        const val SEED = 0xFF4A5C9A.toInt()
    }
}
