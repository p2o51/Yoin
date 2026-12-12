package com.gpo.yoin.ui.inbox

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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
import com.gpo.yoin.data.inbox.InboxOriginal
import com.gpo.yoin.data.inbox.ShareToInboxState
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.inbox.share.ShareToInboxSheetContent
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
 * Review renders of the Inbox's temporary source (Inbox phase 2; not a check: skipped unless YOIN_RENDER_OUT names a
 * folder): the list with a Navidrome song share, an album share, a WeChat file and the playing row; each opened
 * (the original first, then the libraries it can go to); an expired share; and the share sheet's receipts for a
 * share, a file, and the links it doesn't keep. Files: `<YOIN_RENDER_OUT>/inbox-original-<shot>-<theme>-<lang>.png`.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*InboxOriginalRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InboxOriginalRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)

    enum class Shot { List, ShareSongOpen, ShareAlbumOpen, FileOpen, ExpiredOpen, ReceiptShare, ReceiptFile, RefusedOwn, RefusedLogin, RefusedExpired }

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xxhdpi")
    @Test fun phoneLightZh() = render("light", "zh")

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xxhdpi")
    @Test fun phoneDarkZh() = render("dark", "zh")

    @Config(qualifiers = "en-rUS-w412dp-h915dp-notnight-xxhdpi")
    @Test fun phoneLightEn() = render("light", "en")

    private fun render(theme: String, lang: String) {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set", dir != null)
        dir!!.mkdirs()
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(context).build())
        val covers = File(context.cacheDir, "inbox-original-covers").apply { mkdirs() }
        val cover: (String, Int) -> String = { name, seed -> InboxRenders.coverFile(covers, name, seed) }
        var shot by mutableStateOf(Shot.List)
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = 412, heightDp = 915) {
                    key(shot) { Content(shot, cover, lang == "zh") }
                }
            }
        }
        for (s in Shot.entries) {
            shot = s
            repeat(8) {
                rule.mainClock.advanceTimeBy(500)
                rule.waitForIdle()
            }
            val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
            File(dir, "inbox-original-${s.name.lowercase()}-$theme-$lang.png").outputStream().use {
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
    }

    @Composable
    private fun Content(shot: Shot, cover: (String, Int) -> String, zh: Boolean) {
        Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxSize()) {
            when (shot) {
                Shot.ReceiptShare, Shot.ReceiptFile, Shot.RefusedOwn, Shot.RefusedLogin, Shot.RefusedExpired ->
                    Box(Modifier.fillMaxSize().padding(top = 520.dp)) {
                        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
                            ShareToInboxSheetContent(state = receipt(shot, cover, zh), onOpen = {}, onDone = {}, modifier = Modifier.padding(top = 24.dp))
                        }
                    }
                else -> InboxPane(
                    state = InboxUiState(rows(cover, zh, expired = shot == Shot.ExpiredOpen), loaded = true),
                    onAddToLibrary = { _, _ -> },
                    onResearch = { _, _ -> },
                    onAddClick = {},
                    onCapacityClick = {},
                    now = InboxRenders.NOW,
                    initiallyExpanded = when (shot) {
                        Shot.ShareSongOpen, Shot.ExpiredOpen -> "share-song"
                        Shot.ShareAlbumOpen -> "share-album"
                        Shot.FileOpen -> "file"
                        else -> null
                    },
                    modifier = Modifier.fillMaxSize().padding(top = 24.dp),
                )
            }
        }
    }

    private fun receipt(shot: Shot, cover: (String, Int) -> String, zh: Boolean): ShareToInboxState = when (shot) {
        Shot.ReceiptShare -> ShareToInboxState.Kept(
            entryId = "share-album",
            link = null,
            kind = InboxKind.Album,
            title = "叶惠美",
            artist = "周杰伦",
            artworkUrl = cover("share-album", 5),
            resolving = false,
            serviceLabel = "Navidrome",
        )
        Shot.ReceiptFile -> ShareToInboxState.Kept(
            entryId = "file",
            link = null,
            kind = InboxKind.Song,
            title = "后来 (Live)",
            artist = "刘若英",
            artworkUrl = cover("file", 9),
            resolving = false,
            serviceLabel = if (zh) "微信文件" else "WeChat file",
        )
        Shot.RefusedOwn -> ShareToInboxState.Refused("", ShareToInboxState.Refused.Reason.OwnServer)
        Shot.RefusedLogin -> ShareToInboxState.Refused("", ShareToInboxState.Refused.Reason.NeedsPublicShare)
        else -> ShareToInboxState.Refused("", ShareToInboxState.Refused.Reason.ShareExpired)
    }

    private fun rows(cover: (String, Int) -> String, zh: Boolean, expired: Boolean): List<InboxRowUi> {
        val nd = InboxAccountUi("nd", "My Navidrome", MediaId.PROVIDER_SUBSONIC, isActive = true, state = InboxAccountState.NotFound)
        val sp = InboxAccountUi("sp", "Spotify", MediaId.PROVIDER_SPOTIFY, isActive = false, state = InboxAccountState.Found("Ajala", "Where I'm Meant to Be", null, null, false))
        fun share(tracks: Int, downloadable: Boolean, expired: Boolean = false) = InboxOriginalUi(
            type = InboxOriginal.Type.NavidromeShare,
            from = "music.friend.example",
            format = null,
            trackCount = tracks,
            downloadable = downloadable,
            expired = expired,
            playable = !expired,
        )
        return listOf(
            InboxRowUi(
                id = "share-song", kind = InboxKind.Song, title = "Ajala", artist = "Ezra Collective",
                album = "Where I'm Meant to Be", coverUrl = cover("share-song", 2), origin = InboxOrigin.Shared,
                originService = "Navidrome", listedAt = InboxRenders.NOW - 12 * MINUTE, accounts = listOf(nd, sp),
                linkUrl = "https://music.friend.example/share/SoNg000001",
                original = share(1, downloadable = false, expired = expired),
                playState = if (expired) InboxPlayState.Idle else InboxPlayState.Playing,
            ),
            InboxRowUi(
                id = "share-album", kind = InboxKind.Album, title = "叶惠美", artist = "周杰伦",
                album = null, coverUrl = cover("share-album", 5), origin = InboxOrigin.Shared,
                originService = "Navidrome", listedAt = InboxRenders.NOW - 3 * 60 * MINUTE,
                accounts = listOf(
                    nd.copy(state = InboxAccountState.Searching),
                    sp.copy(state = InboxAccountState.NotFound),
                ),
                linkUrl = "https://music.friend.example/share/AbC123xyz0",
                original = share(11, downloadable = true),
            ),
            InboxRowUi(
                id = "file", kind = InboxKind.Song, title = "后来 (Live)", artist = "刘若英",
                album = null, coverUrl = cover("file", 9), origin = InboxOrigin.File,
                originService = if (zh) "微信" else "WeChat", listedAt = InboxRenders.NOW - 26 * 60 * MINUTE,
                accounts = listOf(nd.copy(state = InboxAccountState.Found("后来", "我等你", null, null, false)), sp.copy(state = InboxAccountState.NotFound)),
                original = InboxOriginalUi(
                    type = InboxOriginal.Type.File,
                    from = if (zh) "微信" else "WeChat",
                    format = "FLAC",
                    trackCount = 1,
                    downloadable = false,
                    expired = false,
                    playable = true,
                ),
                playState = InboxPlayState.Idle,
            ),
            InboxRowUi(
                id = "searched", kind = InboxKind.Song, title = "Blue Rev", artist = "Alvvays",
                album = "Blue Rev", coverUrl = cover("searched", 12), origin = InboxOrigin.Searched,
                originService = null, listedAt = InboxRenders.NOW - 3 * 24 * 60 * MINUTE,
                accounts = listOf(nd.copy(state = InboxAccountState.Found("Blue Rev", "Blue Rev", null, null, false))),
            ),
        )
    }

    private companion object {
        const val MINUTE = 60_000L
    }
}
