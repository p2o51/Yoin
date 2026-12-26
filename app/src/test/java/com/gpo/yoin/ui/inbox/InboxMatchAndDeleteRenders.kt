package com.gpo.yoin.ui.inbox

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.RoborazziTaskType
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.gpo.yoin.data.inbox.InboxEntry
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.data.inbox.InboxPlaylist
import com.gpo.yoin.data.inbox.InboxPlaylistTrack
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Review renders for YOI-170 (not a check: skipped unless YOIN_RENDER_OUT names a folder): the match page with its "…"
 * open, its search for another song, and the wall with a held piece's menu; light and dark. The whole screen, as menus
 * and sheets are windows of their own.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*InboxMatchAndDeleteRenders'`
 */
@OptIn(ExperimentalCoroutinesApi::class, ExperimentalRoborazziApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InboxMatchAndDeleteRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)

    @Before
    fun setUp() {
        assumeTrue("YOIN_RENDER_OUT not set", out != null)
        out!!.mkdirs()
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        // One decode at a time: Robolectric's native ImageDecoder can crash the JVM decoding several at once.
        SingletonImageLoader.setUnsafe(
            ImageLoader.Builder(context).decoderCoroutineContext(Dispatchers.IO.limitedParallelism(1)).build(),
        )
        InboxInspection.still = true
    }

    @After
    fun moveAgain() {
        InboxInspection.still = false
    }

    private val covers: File
        get() = File(ApplicationProvider.getApplicationContext<android.content.Context>().cacheDir, "yoi170-covers").apply { mkdirs() }

    private fun cover(name: String, seed: Int) = InboxRenders.coverFile(covers, name, seed)

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xhdpi")
    @Test fun matchMenuLight() = matchMenu("light")

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xhdpi")
    @Test fun matchMenuDark() = matchMenu("dark")

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xhdpi")
    @Test fun matchSearchLight() = matchSearch("light")

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xhdpi")
    @Test fun matchSearchDark() = matchSearch("dark")

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight-xhdpi")
    @Test fun wallMenuLight() = wallMenu("light")

    @Config(qualifiers = "zh-rCN-w412dp-h915dp-night-xhdpi")
    @Test fun wallMenuDark() = wallMenu("dark")

    @Config(qualifiers = "en-w1280dp-h800dp-notnight-hdpi")
    @Test fun wallMenuWide() = wallMenu("picture-wide-light-en", 1280, 800, held = "Weibo screenshot")

    private fun matchMenu(theme: String) {
        show { Page() }
        rule.onNodeWithContentDescription("更多").performClick()
        shoot("match-menu-$theme")
    }

    private fun matchSearch(theme: String) {
        val tracks = listOf("Afterglow" to "Slow Light", "Afterglow (Live)" to "Live at the Harbour", "Afterglow (Demo)" to "Early Rooms")
            .mapIndexed { i, (title, album) ->
                Track(MediaId.spotify("r$i"), title, "Mira Sol", null, album, null, null, 214 + i * 9, null, null, null, null)
            }
        val search = InboxPlaylistReplaceSearch(
            position = 8, originalTitle = Missing[0], originalArtist = "Mira Sol", query = "Afterglow Mira Sol", results = tracks,
            covers = tracks.mapIndexed { i, it -> it.id.toString() to cover("r$i", 3 + i * 4) }.toMap(),
        )
        show {
            Page()
            InboxPlaylistReplaceSheet(search, onQueryChange = {}, onPick = {}, onDismiss = {})
        }
        shoot("match-search-$theme")
    }

    private fun wallMenu(theme: String, width: Int = 412, height: Int = 915, held: String = "Blue Rev, Alvvays") {
        val picture = InboxRowUi(
            id = "print", kind = InboxKind.Image, title = "", artist = "", album = null, coverUrl = null, origin = InboxOrigin.Shared,
            originService = "Weibo", listedAt = InboxRenders.NOW - InboxRenders.MIN, accounts = emptyList(), page = InboxPage.Picture,
            image = InboxImageUi(cover("print", 9).removePrefix("file://"), 300, 300, screenshot = true, appName = "Weibo", reading = InboxImageReading.Done),
        )
        show(width, height) {
            val stage = rememberInboxStage()
            CompositionLocalProvider(LocalInboxStage provides stage) {
                Box(Modifier.fillMaxSize()) {
                    InboxPane(
                        state = InboxUiState(listOf(picture) + InboxRenders.fullRows(::cover), loaded = true),
                        onAddToLibrary = { _, _ -> },
                        onResearch = { _, _ -> },
                        onAddClick = {},
                        onCapacityClick = {},
                        onDelete = {},
                        now = InboxRenders.NOW,
                    )
                    InboxStageLayer(stage)
                }
            }
        }
        rule.onAllNodesWithContentDescription(held).onFirst().performTouchInput { longClick() }
        shoot("wall-menu-$theme")
    }

    @Composable
    private fun Page() = InboxPlaylistScreen(
        state = page(),
        onBackClick = {},
        onSelectAccount = {},
        onPlayAll = {},
        onPlayTrack = {},
        onSavePlaylist = {},
        onContinueMatching = {},
        onReplaceMissing = {},
        onRemoveMissing = {},
    )

    private fun page(): InboxPlaylistPageState.Content {
        val tracks = (Titles + Missing).map { InboxPlaylistTrack(it, listOf("Mira Sol"), "Slow Light", 214) }
        return InboxPlaylistPageState.Content(
            entry = InboxEntry(
                id = "pl1", kind = InboxKind.Playlist, title = "周末慢慢听", artist = "", album = null,
                artworkUrl = cover("list", 6), coverKey = null, coverProfileId = null, isrc = null, upc = null, durationSec = null,
                origin = InboxOrigin.Shared, originService = null, originProvider = null, originId = null, addedAt = 0, listedAt = 0,
            ),
            playlist = InboxPlaylist("pl1", null, null, null, false, tracks.size, tracks, 0),
            accounts = listOf(InboxPlaylistAccountTab("nav", "Navidrome", MediaId.PROVIDER_SUBSONIC, isActive = true, canSavePlaylist = true)),
            selectedProfileId = "nav",
            matched = Titles.mapIndexed { i, title ->
                InboxPlaylistMatchedRow(i, MediaId.subsonic("t$i"), title, "Mira Sol", "Slow Light", 214, picked = false, coverUrl = cover("t$i", i * 3))
            },
            unmatched = Missing.mapIndexed { i, title -> InboxPlaylistUnmatchedRow(Titles.size + i, title, "Mira Sol", null) },
            checkedCount = tracks.size,
            totalTracks = tracks.size,
            remainingUnchecked = 0,
            activeProgress = null,
            saving = false,
        )
    }

    private fun show(width: Int = 412, height: Int = 915, content: @Composable () -> Unit) {
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = width, heightDp = height) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) { content() }
                }
            }
        }
        settle()
    }

    /** Covers come off the image loader's own threads, and a sheet's window starts its rise once the clock runs. */
    private fun settle() = repeat(10) {
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(300)
        Thread.sleep(40)
    }

    private fun shoot(name: String) {
        settle()
        captureScreenRoboImage(File(out, "$name.png").path, RoborazziOptions(taskType = RoborazziTaskType.Record))
    }

    private companion object {
        val Titles = listOf("Slow Light", "Paper Moon", "Harbour", "Late Train", "Saltwater", "Blue Hour", "Small Rooms", "Northbound")
        val Missing = listOf("Afterglow", "Live at Nowhere")
    }
}
