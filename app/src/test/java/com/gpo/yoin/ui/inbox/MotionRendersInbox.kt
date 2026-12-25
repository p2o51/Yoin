package com.gpo.yoin.ui.inbox

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.RoborazziTaskType
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.gpo.yoin.golden.Goldens
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import com.gpo.yoin.ui.component.SheetPresence
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.shareelsewhere.FriendsAppsChips
import com.gpo.yoin.ui.shareelsewhere.RepickContent
import com.gpo.yoin.ui.shareelsewhere.ShareElsewhereActions
import com.gpo.yoin.ui.shareelsewhere.ShareElsewhereContent
import com.gpo.yoin.ui.shareelsewhere.ShareElsewhereFixtures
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
 * Review renders of the Inbox's and the share panel's motion, as frame sequences (not a check: skipped unless
 * YOIN_RENDER_OUT names a folder): every second frame until it has settled, one folder a spot, as
 * `<YOIN_RENDER_OUT>/<spot>/<spot>-<NN>.png`.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*MotionRendersInbox'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w412dp-h915dp-notnight-mdpi")
class MotionRendersInbox {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = Goldens.renderOut("MotionInbox")

    // ---- Replace song ----

    @Test fun replaceSheet() {
        var search by mutableStateOf<InboxPlaylistReplaceSearch?>(null)
        show {
            SheetPresence(search) { InboxPlaylistReplaceSheet(it, onQueryChange = {}, onPick = {}, onDismiss = {}) }
        }
        search = InboxMotionScenes.replace(loading = true, results = 0)
        settle()
        shoot("replace-found") { search = InboxMotionScenes.replace(loading = false, results = 8) }
        shoot("replace-none") { search = InboxMotionScenes.replace(loading = false, results = 0) }
        search = InboxMotionScenes.replace(loading = false, results = 8)
        settle()
        shoot("replace-picked") { search = null }
        shoot("replace-fast-answer", then = { if (it == 5) search = InboxMotionScenes.replace(loading = false, results = 0) }) {
            search = InboxMotionScenes.replace(loading = true, results = 0)
        }
    }

    // ---- The share panel's search, friends' apps ----

    @Test fun repick() {
        val fixtures = ShareElsewhereFixtures { null }
        val service = YoinMusicLinkService.AppleMusic
        var state by mutableStateOf(fixtures.filling(arrived = emptySet(), linkReady = true))
        show {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow).padding(top = 24.dp)) {
                    RepickContent(service, state, onSearch = {}, onPick = {}, onRetry = {}, bottomPadding = 0.dp)
                }
            }
        }
        settle()
        shoot("repick-found") { state = fixtures.filling(setOf(service), linkReady = true) }
        shoot("repick-again") { state = fixtures.filling(emptySet(), linkReady = true) }
        shoot("repick-none") { state = fixtures.filling(setOf(service), linkReady = true, notFound = service) }
    }

    /** The panel's top with its first tiles: in its first frame, and its song turning into the search field and back. */
    @Test fun source() {
        val state = ShareElsewhereFixtures { null }.filling(emptySet(), linkReady = false)
        var shown by mutableStateOf(false)
        show {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLow).padding(top = 24.dp)) {
                if (shown) ShareElsewhereContent(state, ShareElsewhereActions())
            }
        }
        shoot("share-open", most = 8) { shown = true }
        shoot("source-edit", most = 14) { rule.onNodeWithText(state.subject.title, useUnmergedTree = true).performTouchInput { click() } }
        shoot("source-search", most = 14) { rule.onNode(hasSetTextAction()).performImeAction() }
    }

    @Test fun friends() {
        var picked by mutableStateOf(listOf(YoinMusicLinkService.Spotify))
        show {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).padding(16.dp)) {
                FriendsAppsChips(selected = picked, onToggle = {})
            }
        }
        settle()
        shoot("friends-pick") { picked = listOf(YoinMusicLinkService.AppleMusic) }
    }

    // ----

    private fun show(content: @Composable () -> Unit) {
        assumeTrue("YOIN_RENDER_OUT not set", out != null)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme { ProvidePreviewWindow(widthDp = 412, heightDp = 915, content = content) }
        }
    }

    /** In steps: a sheet's window is only there, and its rise only starts, once the clock has been let go of. */
    private fun settle() = repeat(10) {
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(300L)
    }

    /** [change], then a picture every second frame until four in a row are the same (or [most]); [then] changes more on the way. */
    @OptIn(ExperimentalRoborazziApi::class)
    private fun shoot(spot: String, then: (Int) -> Unit = {}, most: Int = MaxShots, change: () -> Unit) {
        val dir = File(out, spot).apply {
            deleteRecursively()
            mkdirs()
        }
        val shots = mutableListOf<ByteArray>()
        for (i in 0 until most) {
            if (i == 1) change()
            then(i)
            val file = File(dir, "$spot-${i.toString().padStart(2, '0')}.png")
            captureScreenRoboImage(file.path, RoborazziOptions(taskType = RoborazziTaskType.Record))
            shots += file.readBytes()
            if (i > 5 && shots.takeLast(4).all { it.contentEquals(shots.last()) }) break
            repeat(2) {
                rule.waitForIdle()
                rule.mainClock.advanceTimeByFrame()
            }
        }
        settle()
    }

    private companion object {
        const val MaxShots = 30
    }
}
