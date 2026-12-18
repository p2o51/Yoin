package com.gpo.yoin.ui.inbox

import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import com.gpo.yoin.data.inbox.InboxEntry
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.data.inbox.InboxPlaylist
import com.gpo.yoin.data.inbox.InboxPlaylistTrack
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import com.gpo.yoin.ui.component.SeamTopPreference
import com.gpo.yoin.ui.component.SeamTopStyle
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Review renders for YOI-91 (not a check: skipped unless YOIN_RENDER_OUT names a folder): an Inbox shared
 * playlist of eight found songs and two missing, in the Dots scroll edge, light and dark, at rest and scrolled so
 * the found songs' card crosses the top edge. For comparing the card drawn whole with the card drawn row by row.
 * A short window (600dp), so ten songs can scroll the card that far.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*InboxPlaylistSeamRenders'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InboxPlaylistSeamRenders {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)

    @After
    fun resetStyle() {
        SeamTopPreference.preview(null)
    }

    @Config(qualifiers = "zh-rCN-w412dp-h600dp-notnight-xhdpi")
    @Test fun light() = shots("light")

    @Config(qualifiers = "zh-rCN-w412dp-h600dp-night-xhdpi")
    @Test fun dark() = shots("dark")

    private fun shots(theme: String) {
        val root = out
        assumeTrue("YOIN_RENDER_OUT not set", root != null)
        root!!.mkdirs()
        SeamTopPreference.preview(SeamTopStyle.Dots)
        rule.mainClock.autoAdvance = false
        var generation by mutableIntStateOf(0)
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = 412, heightDp = 600) {
                    key(generation) {
                        InboxPlaylistScreen(
                            state = sampleState(),
                            onBackClick = {},
                            onSelectAccount = {},
                            onPlayAll = {},
                            onPlayTrack = {},
                            onSavePlaylist = {},
                            onContinueMatching = {},
                            onReplaceMissing = {},
                            onRemoveMissing = {},
                        )
                    }
                }
            }
        }
        settle(1_200L)
        save(rule.onRoot().captureToImage().asAndroidBitmap(), File(root, "inbox-playlist-rest-dots-$theme.png"))

        // The third found song's row on the seam: the card crosses the top edge.
        val scroller = rule.onNode(hasScrollAction())
        val viewportTop = scroller.fetchSemanticsNode().boundsInRoot.top
        val row = rule.onNodeWithText(Titles[2], useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        scroller.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, row.top - viewportTop) }
        settle(3_000L)
        save(rule.onRoot().captureToImage().asAndroidBitmap(), File(root, "inbox-playlist-scrolled-dots-$theme.png"))
    }

    private fun settle(ms: Long) {
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(ms)
        rule.waitForIdle()
    }

    private fun sampleState(): InboxPlaylistPageState.Content {
        val entry = InboxEntry(
            id = "pl1", kind = InboxKind.Playlist, title = "周末慢慢听", artist = "", album = null,
            artworkUrl = null, coverKey = null, coverProfileId = null, isrc = null, upc = null, durationSec = null,
            origin = InboxOrigin.Searched, originService = null, originProvider = null, originId = null,
            addedAt = 0, listedAt = 0,
        )
        val tracks = (Titles + Missing).map { InboxPlaylistTrack(it, listOf("Mira Sol"), "Slow Light", 214) }
        return InboxPlaylistPageState.Content(
            entry = entry,
            playlist = InboxPlaylist(
                entryId = "pl1",
                service = YoinMusicLinkService.NetEaseMusic,
                owner = "p2o51",
                description = null,
                episode = false,
                totalTracks = tracks.size,
                tracks = tracks,
                readAt = 0,
            ),
            accounts = listOf(
                InboxPlaylistAccountTab("sp", "Spotify", MediaId.PROVIDER_SPOTIFY, isActive = true, canSavePlaylist = true),
            ),
            selectedProfileId = "sp",
            matched = Titles.mapIndexed { i, title ->
                InboxPlaylistMatchedRow(
                    position = i,
                    trackId = MediaId(MediaId.PROVIDER_SPOTIFY, "t$i"),
                    title = title,
                    artist = "Mira Sol",
                    album = "Slow Light",
                    durationSec = 214,
                    picked = false,
                )
            },
            unmatched = Missing.mapIndexed { i, title ->
                InboxPlaylistUnmatchedRow(position = Titles.size + i, title = title, artist = "Mira Sol", album = null)
            },
            checkedCount = tracks.size,
            totalTracks = tracks.size,
            remainingUnchecked = 0,
            activeProgress = null,
            saving = false,
        )
    }

    private fun save(bitmap: Bitmap, file: File) {
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private companion object {
        val Titles = listOf(
            "Slow Light", "Paper Moon", "Harbour", "Late Train", "Saltwater", "Blue Hour", "Small Rooms", "Afterglow",
        )
        val Missing = listOf("Unlisted Demo", "Live at Nowhere")
    }
}
