package com.gpo.yoin.ui.library

import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import com.gpo.yoin.data.inbox.InboxAddResult
import com.gpo.yoin.data.inbox.OpenInInbox
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.SearchResults
import com.gpo.yoin.data.openin.MusicLinkLookup
import com.gpo.yoin.data.openin.MusicLinkMetadata
import com.gpo.yoin.data.openin.OpenInCoordinator
import com.gpo.yoin.data.openin.OpenInPrompt
import com.gpo.yoin.shared.openin.YoinMusicLink
import com.gpo.yoin.shared.openin.YoinMusicLinkParser
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.inbox.InboxRenders
import com.gpo.yoin.ui.openin.OpenInCard
import com.gpo.yoin.ui.openin.OpenInCardInbox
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
import org.robolectric.shadows.ShadowDialog

/**
 * Review renders of a link pasted into Library search that it can neither open nor find (YOI-233), not a check (skipped
 * unless YOIN_RENDER_OUT names a folder): the Open in Yoin card over the search surface, for a playlist, as the Inbox's
 * receipt, and for a song whose words found nothing. Files: `<YOIN_RENDER_OUT>/search-link-<frame>-<theme>-<look>.png`.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*LibrarySearchLinkRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LibrarySearchLinkRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)

    /** [words]: what is in the field, where it isn't the link itself. */
    private enum class Look(val url: String, val title: String, val kept: Boolean = false, val words: String? = null) {
        Playlist("https://open.spotify.com/playlist/0Synthetic000000000000", "Late Trains"),
        PlaylistKept("https://open.spotify.com/playlist/0Synthetic000000000000", "Late Trains", kept = true),
        SongNotFound("https://open.spotify.com/track/0Synthetic000000000000", "Paper Moon", words = "Paper Moon Mira Sol"),
    }

    private var shown by mutableStateOf<Pair<Look, OpenInPrompt>?>(null)

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xxhdpi")
    @Test fun phoneLight() = render("phone", "light", 412, 915)

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xxhdpi")
    @Test fun phoneDark() = render("phone", "dark", 412, 915)

    @Config(qualifiers = "zh-rCN-w1280dp-h800dp-notnight-xhdpi")
    @Test fun tabletLight() = render("tablet", "light", 1280, 800)

    @Config(qualifiers = "zh-rCN-w1280dp-h800dp-night-xhdpi")
    @Test fun tabletDark() = render("tablet", "dark", 1280, 800)

    @OptIn(DelicateCoilApi::class)
    private fun render(frame: String, theme: String, width: Int, height: Int) {
        assumeTrue("YOIN_RENDER_OUT not set", out != null)
        out!!.mkdirs()
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(context).build())
        val covers = File(context.cacheDir, "search-link-covers").apply { mkdirs() }
        val cover = Uri.parse(InboxRenders.coverFile(covers, "cover", 3)).toString()
        shown = Look.entries.first().let { it to promptOf(it, cover) }
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = width, heightDp = height) {
                    val (look, prompt) = shown ?: return@ProvidePreviewWindow
                    LibraryContent(
                        uiState = LibraryUiState.Content(
                            selectedTab = LibraryTab.All,
                            artists = emptyList(),
                            albums = emptyList(),
                            songs = emptyList(),
                            playlists = emptyList(),
                            favorites = null,
                            searchQuery = look.words ?: look.url,
                            searchResults = look.words?.let { SearchResults() },
                            searchResultsQuery = look.words.orEmpty(),
                            isSearching = false,
                            searchFocusRequestId = 1L,
                            searchHideKeyboardRequestId = 1L,
                        ),
                        onTabSelected = {},
                        onSearchQueryChanged = {},
                        onClearSearch = {},
                        onNavigateToSettings = {},
                        onArtistClick = {},
                        onAlbumClick = {},
                        onPlaylistClick = {},
                        onSongClick = {},
                        onRetry = {},
                        coverArtUrlBuilder = null,
                        searchLinkCard = { modifier ->
                            key(look) {
                                OpenInCard(
                                    prompt = prompt,
                                    onAccept = {},
                                    onDismiss = {},
                                    modifier = modifier,
                                    inbox = inboxOf(look, prompt),
                                )
                            }
                        },
                    )
                }
            }
        }
        for (look in Look.entries) {
            shown = look to promptOf(look, cover)
            settle()
            shot("search-link-$frame-$theme-${look.name}")
        }
    }

    /** The prompt as the coordinator makes it, on a Navidrome account. */
    private fun promptOf(look: Look, cover: String): OpenInPrompt {
        val openIn = OpenInCoordinator(
            scope = CoroutineScope(Job() + Dispatchers.Unconfined),
            lookup = object : MusicLinkLookup {
                override suspend fun resolve(link: YoinMusicLink) = link

                override suspend fun metadata(link: YoinMusicLink) =
                    MusicLinkMetadata(link.kind, title = look.title, artist = "Mira Sol", artworkUrl = cover)
            },
            profiles = { listOf(Profile("nav", MediaId.PROVIDER_SUBSONIC, "Navidrome", "{}", createdAt = 0)) },
            activeProfileId = { "nav" },
        )
        runBlocking { openIn.offerPasted(YoinMusicLinkParser.parse(look.url)!!, look.url, profileId = null) }
        return openIn.prompt.value!!.copy(serial = look.ordinal + 1L)
    }

    private fun inboxOf(look: Look, prompt: OpenInPrompt) = OpenInCardInbox(
        added = OpenInInbox.Added(
            serial = prompt.serial,
            title = look.title,
            artist = "Mira Sol",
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

    /** The search surface is a window of its own over the whole page, and a software canvas has no shader for the card. */
    private fun shot(name: String) {
        val window = ShadowDialog.getLatestDialog()!!.window!!
        val page = Bitmap.createBitmap(window.decorView.width, window.decorView.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { PixelCopy.request(window, page, {}, Handler(Looper.getMainLooper())) }
        rule.waitForIdle()
        File(out!!, "$name.png").outputStream().use { page.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
