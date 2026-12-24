package com.gpo.yoin.ui.shareelsewhere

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
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.RoborazziTaskType
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.gpo.yoin.data.shareelsewhere.AggregateState
import com.gpo.yoin.data.shareelsewhere.ServiceResult
import com.gpo.yoin.golden.Goldens
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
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
 * Review renders of the share panel's motion, as frame sequences (not a check: skipped unless YOIN_RENDER_OUT names a
 * folder): every frame until it has settled, one folder a spot, as `<YOIN_RENDER_OUT>/<spot>/<spot>-<NN>.png`.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*MotionRendersSharePanel'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w412dp-h915dp-notnight-mdpi")
class MotionRendersSharePanel {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = Goldens.renderOut("MotionSharePanel")
    private val fixtures = ShareElsewhereFixtures { null }
    private val service = YoinMusicLinkService.AppleMusic

    private fun found(rows: Int, words: String) = fixtures.filling(setOf(service), linkReady = true).let { state ->
        state.copy(
            slots = state.slots.map { slot ->
                val first = (slot.result as? ServiceResult.Found)?.candidates?.first()
                if (slot.service != service || first == null) return@map slot
                slot.copy(result = ServiceResult.Found(List(rows) { first.copy(title = "$words $it", url = "https://example.com/$words/$it") }))
            },
        )
    }

    /** Five results, searched again: more results, one, none. */
    @Test fun search() {
        val searching = fixtures.filling(emptySet(), linkReady = true)
        var state by mutableStateOf(found(5, "Paper Lanterns"))
        show {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow).padding(top = 24.dp)) {
                    RepickContent(service, state, onSearch = {}, onPick = {}, onRetry = {}, bottomPadding = 0.dp)
                }
            }
        }
        settle()
        shoot("search-again") { state = searching }
        shoot("search-five") { state = found(5, "Night Ferry") }
        state = searching
        settle()
        shoot("search-one") { state = found(1, "Slow Tide") }
        shoot("search-from-one") { state = searching }
        shoot("search-none") { state = fixtures.filling(setOf(service), linkReady = true, notFound = service) }
    }

    /** song.link has no page for the song, and a page whose song is searched with other words. */
    @Test fun link() {
        val reading = fixtures.filling(emptySet(), linkReady = false)
        var state by mutableStateOf(reading)
        show {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLow).padding(top = 24.dp)) {
                ShareElsewhereContent(state, ShareElsewhereActions())
            }
        }
        settle()
        shoot("link-none") { state = reading.copy(aggregate = AggregateState.Unavailable) }
        state = fixtures.filling(emptySet(), linkReady = true)
        settle()
        shoot("link-other-words") { state = state.copy(query = "other words") }
    }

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

    /** [change], then a picture every frame until four in a row are the same (or [most]); [then] changes more on the way. */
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
            rule.waitForIdle()
            rule.mainClock.advanceTimeByFrame()
        }
        settle()
    }

    private companion object {
        const val MaxShots = 30
    }
}
