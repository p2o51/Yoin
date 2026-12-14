package com.gpo.yoin.ui.inbox.share

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.data.inbox.ShareToInboxState
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.shared.openin.YoinMusicLinkParser
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.inbox.InboxAccountState
import com.gpo.yoin.ui.inbox.InboxAccountUi
import com.gpo.yoin.ui.inbox.InboxPane
import com.gpo.yoin.ui.inbox.InboxRowUi
import com.gpo.yoin.ui.inbox.InboxUiState
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Review renders of Share to Yoin (YOI-46), not a check (skipped unless YOIN_RENDER_OUT names a folder): the
 * result sheet over another app — reading the link, saved (a playlist, a song), already in the Inbox, will match
 * later, no music link — and the Inbox with what sharing leaves there (a playlist, a link not read yet, the
 * playlist opened). Phone light / dark in Chinese and English, a tablet. Files:
 * `<YOIN_RENDER_OUT>/share-inbox-<frame>-<theme>-<screen>.png`.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*ShareToInboxRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ShareToInboxRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)

    private var screen by mutableStateOf(Screen.Reading)

    enum class Screen { Reading, Saved, SavedSong, Already, MatchLater, NoLink, Inbox }

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xxhdpi")
    @Test fun phoneLight() = render("phone", "light", 412, 915, Screen.entries)

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xxhdpi")
    @Test fun phoneDark() = render("phone", "dark", 412, 915, Screen.entries)

    @Config(qualifiers = "en-rUS-w412dp-h915dp-notnight-xxhdpi")
    @Test fun phoneEnglishLight() = render("phone-en", "light", 412, 915, Screen.entries)

    @Config(qualifiers = "en-rUS-w412dp-h915dp-night-xxhdpi")
    @Test fun phoneEnglishDark() = render("phone-en", "dark", 412, 915, listOf(Screen.Saved, Screen.MatchLater))

    @Config(qualifiers = "zh-rCN-w800dp-h1280dp-notnight-xhdpi")
    @Test fun tabletLight() = render("tablet", "light", 800, 1280, listOf(Screen.Saved, Screen.Inbox))

    private fun render(frame: String, theme: String, width: Int, height: Int, screens: List<Screen>) {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set", dir != null)
        dir!!.mkdirs()
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(context).build())
        val covers = File(context.cacheDir, "share-inbox-covers").apply { mkdirs() }
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = width, heightDp = height) {
                    key(screen) { Content(screen, covers) }
                }
            }
        }
        for (shown in screens) {
            screen = shown
            settle()
            val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
            File(dir, "share-inbox-$frame-$theme-${shown.name.lowercase()}.png").outputStream().use {
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
    }

    @Composable
    private fun Content(shown: Screen, covers: File) {
        val playlist = YoinMusicLinkParser.findFirst("https://open.spotify.com/playlist/37i9dQZF1DXdbXrPNafg9d")!!
        val song = YoinMusicLinkParser.findFirst("https://music.163.com/song?id=1901371647")!!
        val cover = coverFile(covers, "citypop", 0xE0, 0x7A)
        val songCover = coverFile(covers, "ajala", 0x2A, 0xC8)
        val state = when (shown) {
            Screen.Reading -> ShareToInboxState.Kept("e1", playlist, InboxKind.Playlist)
            Screen.Saved -> ShareToInboxState.Kept(
                "e1", playlist, InboxKind.Playlist, title = "City Pop 精选", artist = "Spotify", artworkUrl = cover, resolving = false,
            )
            Screen.SavedSong -> ShareToInboxState.Kept(
                "e2", song, InboxKind.Song, title = "Ajala", artist = "Ezra Collective", artworkUrl = songCover, resolving = false,
            )
            Screen.Already -> ShareToInboxState.Kept(
                "e1", playlist, InboxKind.Playlist, title = "City Pop 精选", artist = "Spotify", artworkUrl = cover,
                resolving = false, alreadyListed = true,
            )
            Screen.MatchLater -> ShareToInboxState.Kept("e1", playlist, InboxKind.Playlist, resolving = false)
            Screen.NoLink -> ShareToInboxState.NoLink("昨晚那支乐队太好听了")
            Screen.Inbox -> null
        }
        if (state == null) {
            Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxSize()) {
                InboxPane(
                    state = InboxUiState(inboxRows(cover, songCover), loaded = true),
                    onAddToLibrary = { _, _ -> },
                    onResearch = { _, _ -> },
                    onAddClick = {},
                    onCapacityClick = {},
                    modifier = Modifier.fillMaxSize().statusBarsPadding().padding(top = 8.dp),
                    now = NOW,
                    initiallyExpanded = "p1",
                )
            }
            return
        }
        // The app it was shared from, under the sheet's scrim; the sheet drawn in place (a dialog window can't be
        // captured with the page).
        Box(Modifier.fillMaxSize().background(Color(0xFF1B1F2A))) {
            Column(Modifier.fillMaxWidth().statusBarsPadding().padding(24.dp)) {
                Text("Spotoolfy", style = MaterialTheme.typography.headlineSmall, color = Color.White)
                Spacer(Modifier.height(16.dp))
                repeat(6) {
                    Box(Modifier.fillMaxWidth().height(56.dp).padding(vertical = 6.dp).background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(12.dp)))
                }
            }
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f)))
            Surface(
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.align(Alignment.BottomCenter).widthIn(max = 640.dp).fillMaxWidth(),
            ) {
                Column(Modifier.padding(top = 22.dp, bottom = 24.dp)) {
                    // M3's drag handle.
                    Box(
                        Modifier.align(Alignment.CenterHorizontally).padding(bottom = 14.dp)
                            .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f), RoundedCornerShape(2.dp))
                            .widthIn(min = 32.dp).height(4.dp),
                    )
                    ShareToInboxSheetContent(state = state, onOpen = {}, onDone = {})
                }
            }
        }
    }

    private fun inboxRows(cover: String, songCover: String): List<InboxRowUi> {
        fun account(id: String, name: String, provider: String, active: Boolean, state: InboxAccountState) =
            InboxAccountUi(id, name, provider, active, state)
        return listOf(
            InboxRowUi(
                id = "p1", kind = InboxKind.Playlist, title = "City Pop 精选", artist = "Spotify", album = null, coverUrl = cover,
                origin = InboxOrigin.Shared, originService = "Spotify", listedAt = NOW - 2 * MIN, accounts = emptyList(),
                linkUrl = "https://open.spotify.com/playlist/37i9dQZF1DXdbXrPNafg9d",
            ),
            InboxRowUi(
                id = "l1", kind = InboxKind.Song, title = "", artist = "", album = null, coverUrl = null,
                origin = InboxOrigin.Shared, originService = "QQ 音乐", listedAt = NOW - 30 * MIN, accounts = emptyList(),
                linkUrl = "https://y.qq.com/n/ryqq/songDetail/0039MnYb0qxYhV", pending = true,
            ),
            InboxRowUi(
                id = "s1", kind = InboxKind.Song, title = "Ajala", artist = "Ezra Collective", album = "Where I'm Meant to Be",
                coverUrl = songCover, origin = InboxOrigin.Shared, originService = "网易云音乐", listedAt = NOW - 90 * MIN,
                accounts = listOf(
                    account("sp", "Spotify", MediaId.PROVIDER_SPOTIFY, true, InboxAccountState.Found("Ajala", "Where I'm Meant to Be", null, null, false)),
                    account("nav", "Navidrome", MediaId.PROVIDER_SUBSONIC, false, InboxAccountState.NotFound),
                ),
                linkUrl = "https://music.163.com/song?id=1901371647",
            ),
        )
    }

    private fun settle() {
        repeat(8) {
            rule.mainClock.advanceTimeBy(500)
            rule.waitForIdle()
            Thread.sleep(60)
        }
        rule.mainClock.advanceTimeBy(1_500)
        rule.waitForIdle()
    }

    private companion object {
        const val NOW = 1_764_806_400_000L
        const val MIN = 60_000L

        fun coverFile(dir: File, name: String, from: Int, to: Int): String {
            val file = File(dir, "$name.png")
            if (!file.exists()) {
                val size = 256
                val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
                val paint = Paint()
                val a = android.graphics.Color.rgb(from, 0x4C, to)
                val b = android.graphics.Color.rgb(to, 0xB0, from)
                paint.shader = LinearGradient(0f, 0f, size.toFloat(), size.toFloat(), a, b, Shader.TileMode.CLAMP)
                Canvas(bitmap).drawRect(0f, 0f, size.toFloat(), size.toFloat(), paint)
                file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            return Uri.fromFile(file).toString()
        }
    }
}
