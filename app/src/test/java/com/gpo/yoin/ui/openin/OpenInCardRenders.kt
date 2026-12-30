package com.gpo.yoin.ui.openin

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import com.gpo.yoin.data.inbox.InboxAddResult
import com.gpo.yoin.data.inbox.OpenInInbox
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.openin.MusicLinkLookup
import com.gpo.yoin.data.openin.MusicLinkMetadata
import com.gpo.yoin.data.openin.OpenInCoordinator
import com.gpo.yoin.data.openin.OpenInPrompt
import com.gpo.yoin.shared.openin.YoinMusicLink
import com.gpo.yoin.shared.openin.YoinMusicLinkParser
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Review renders of the Open in Yoin card (YOI-233), not a check (skipped unless YOIN_RENDER_OUT names a folder): what
 * it says for a playlist, before and after 加入收件箱, where the tap leaves Yoin, and for a song. Files:
 * `<YOIN_RENDER_OUT>/open-in-card-<frame>-<theme>-<look>.png`.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*OpenInCardRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OpenInCardRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)

    /** The links the card is drawn for: which account is in use, and whether the title is read or the link kept. */
    private enum class Look(val url: String, val onSpotify: Boolean = false, val read: Boolean = true, val kept: Boolean = false) {
        QqPlaylistOnSubsonic(QQ_PLAYLIST),
        QqPlaylistOnSpotify(QQ_PLAYLIST, onSpotify = true),
        QqPlaylistNotReadYet(QQ_PLAYLIST, read = false),
        QqPlaylistKept(QQ_PLAYLIST, kept = true),
        QqPlaylistKeptNotReadYet(QQ_PLAYLIST, read = false, kept = true),
        SpotifyPlaylistOnSubsonic("https://open.spotify.com/playlist/0Synthetic000000000000"),
        AppleMusicArtistOnSubsonic("https://music.apple.com/us/artist/synthetic/1000000001"),
        DeezerPlaylistOnSubsonic("https://www.deezer.com/playlist/1111111111"),
        SongOnSubsonic("https://open.spotify.com/track/0Synthetic000000000000"),
    }

    private var shown by mutableStateOf<Pair<Look, OpenInPrompt>?>(null)

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xxhdpi")
    @Test fun phoneLight() = render("phone", "light", 412)

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xxhdpi")
    @Test fun phoneDark() = render("phone", "dark", 412)

    /** The longest words in the narrowest phone. */
    @Config(qualifiers = "en-rUS-w360dp-h800dp-notnight-xxhdpi")
    @Test fun smallEnglishLight() = render("small-en", "light", 360)

    private fun render(frame: String, theme: String, width: Int) {
        val dir = out
        assumeTrue("YOIN_RENDER_OUT not set", dir != null)
        dir!!.mkdirs()
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(context).build())
        val cover = coverFile(File(context.cacheDir, "open-in-card").apply { mkdirs() })
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = width, heightDp = 240) {
                    shown?.let { (look, prompt) ->
                        key(look) {
                            Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.testTag("still")) {
                                Box(Modifier.fillMaxWidth().height(200.dp)) {
                                    OpenInCard(prompt = prompt, onAccept = {}, onDismiss = {}, inbox = inboxOf(look, prompt))
                                }
                            }
                        }
                    }
                }
            }
        }
        for (look in Look.entries) {
            shown = look to promptOf(look, cover)
            settle()
            val bitmap = rule.onNodeWithTag("still").captureToImage().asAndroidBitmap()
            File(dir, "open-in-card-$frame-$theme-${look.name}.png").outputStream().use {
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
    }

    /** The prompt as the coordinator makes it. */
    private fun promptOf(look: Look, cover: String): OpenInPrompt {
        val accounts = listOf(
            Profile("nav", MediaId.PROVIDER_SUBSONIC, "Navidrome", "{}", createdAt = 0),
            Profile("sp", MediaId.PROVIDER_SPOTIFY, "Okto", "{}", createdAt = 0),
        ).filter { look.onSpotify == (it.id == "sp") }
        val openIn = OpenInCoordinator(
            scope = CoroutineScope(Job() + Dispatchers.Unconfined),
            lookup = object : MusicLinkLookup {
                override suspend fun resolve(link: YoinMusicLink) = link

                override suspend fun metadata(link: YoinMusicLink) = if (look.read) {
                    MusicLinkMetadata(link.kind, title = "Late Trains", artist = "Mira Sol", artworkUrl = cover)
                } else {
                    null
                }
            },
            profiles = { accounts },
            activeProfileId = { accounts.first().id },
        )
        runBlocking { openIn.offerClipboard(YoinMusicLinkParser.findFirst(look.url)!!) }
        return openIn.prompt.value!!.copy(serial = look.ordinal + 1L)
    }

    private fun inboxOf(look: Look, prompt: OpenInPrompt) = OpenInCardInbox(
        added = OpenInInbox.Added(
            serial = prompt.serial,
            title = prompt.metadata?.title.orEmpty(),
            artist = prompt.metadata?.artist.orEmpty(),
            result = InboxAddResult("e1", created = true, previous = null, evicted = emptyList()),
        ).takeIf { look.kept },
        canAdd = { true },
        onAdd = { _, _ -> },
        onUndo = {},
    )

    private fun settle() {
        repeat(6) {
            rule.mainClock.advanceTimeBy(500)
            rule.waitForIdle()
            Thread.sleep(60)
        }
    }

    private companion object {
        const val QQ_PLAYLIST = "https://i2.y.qq.com/n3/other/pages/share/personalized_playlist_v2/index.html?" +
            "platform=11&appshare=android_qq&hosteuin=oSynthetic0000**&id=7326220501&ADTAG=h5_share_personalized_playlist"

        fun coverFile(dir: File): String {
            val file = File(dir, "cover.png")
            val size = 256f
            val bitmap = Bitmap.createBitmap(size.toInt(), size.toInt(), Bitmap.Config.ARGB_8888)
            val paint = Paint()
            paint.shader = LinearGradient(0f, 0f, size, size, 0xFF2A4CC8.toInt(), 0xFFE0B07A.toInt(), Shader.TileMode.CLAMP)
            Canvas(bitmap).drawRect(0f, 0f, size, size, paint)
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            return Uri.fromFile(file).toString()
        }
    }
}
