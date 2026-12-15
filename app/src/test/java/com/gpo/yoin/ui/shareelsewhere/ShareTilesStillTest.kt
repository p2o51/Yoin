package com.gpo.yoin.ui.shareelsewhere

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import com.gpo.yoin.shared.openin.YoinMusicLinkService.AmazonMusic
import com.gpo.yoin.shared.openin.YoinMusicLinkService.AppleMusic
import com.gpo.yoin.shared.openin.YoinMusicLinkService.Deezer
import com.gpo.yoin.shared.openin.YoinMusicLinkService.LineMusic
import com.gpo.yoin.shared.openin.YoinMusicLinkService.NetEaseMusic
import com.gpo.yoin.shared.openin.YoinMusicLinkService.QQMusic
import com.gpo.yoin.shared.openin.YoinMusicLinkService.Qobuz
import com.gpo.yoin.shared.openin.YoinMusicLinkService.Tidal
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinTheme
import com.gpo.yoin.ui.tips.DemoTargets
import com.gpo.yoin.ui.tips.LocalDemoTargets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The tiles hold still while they fill (YOI-99): from the first frame every service has its tile, in the panel's
 * order and at its final size; answers arriving in any order (a match, nothing, a failure, song.link's page) and
 * mid-fade never move or resize a tile.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight")
class ShareTilesStillTest {
    @get:Rule
    val rule = createComposeRule()

    private val fixtures = ShareElsewhereFixtures { null }

    @Test
    fun should_keepEveryTileInPlaceAndSize_whileAnswersArrive() {
        val services = fixtures.fillingServices
        var state by mutableStateOf(fixtures.filling(emptySet(), linkReady = false))
        val targets = DemoTargets()
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = 412, heightDp = 915) {
                    CompositionLocalProvider(LocalDemoTargets provides targets, LocalStaggerEnabled provides false) {
                        Box(Modifier.fillMaxSize().onGloballyPositioned { targets.root = it }) {
                            ShareElsewhereContent(state, ShareElsewhereActions())
                        }
                    }
                }
            }
        }
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        val start = services.associateWith { tile(targets, it) }

        // Two columns, row by row, in the panel's order.
        services.chunked(2).forEach { row ->
            assertEquals(start.getValue(row.first()).first.y, start.getValue(row.last()).first.y, 0.0001f)
        }
        services.zipWithNext().forEach { (a, b) ->
            val (ta, tb) = start.getValue(a).first to start.getValue(b).first
            assertTrue("$b should follow $a", tb.y > ta.y || (tb.y == ta.y && tb.x > ta.x))
        }

        // Out of order, as a slow network answers: one at a time, checked mid-fade and once settled.
        val arrival = listOf(Tidal, LineMusic, NetEaseMusic, AppleMusic, Deezer, Qobuz, AmazonMusic, QQMusic)
        val arrived = mutableSetOf<YoinMusicLinkService>()
        arrival.forEachIndexed { i, service ->
            arrived += service
            state = fixtures.filling(arrived.toSet(), linkReady = i >= 2, notFound = Deezer)
            rule.mainClock.advanceTimeBy(YoinMotion.FILL_IN_PLACE_MS / 2L)
            rule.waitForIdle()
            assertStill(services, start, targets, "mid-fade after $service")
            rule.mainClock.advanceTimeBy(1_000)
            rule.waitForIdle()
            assertStill(services, start, targets, "after $service")
        }
        assertEquals(services.toSet(), arrived)
    }

    private fun assertStill(
        services: List<YoinMusicLinkService>,
        start: Map<YoinMusicLinkService, Pair<Offset, Offset>>,
        targets: DemoTargets,
        moment: String,
    ) {
        services.forEach { service ->
            val (topLeft, bottomRight) = tile(targets, service)
            val (wasTopLeft, wasBottomRight) = start.getValue(service)
            assertEquals("$service top, $moment", wasTopLeft.y, topLeft.y, 0.0001f)
            assertEquals("$service left, $moment", wasTopLeft.x, topLeft.x, 0.0001f)
            assertEquals("$service bottom, $moment", wasBottomRight.y, bottomRight.y, 0.0001f)
            assertEquals("$service right, $moment", wasBottomRight.x, bottomRight.x, 0.0001f)
        }
    }

    /** A tile's corners, as fractions of the window. */
    private fun tile(targets: DemoTargets, service: YoinMusicLinkService): Pair<Offset, Offset> {
        val key = "shareTile-${service.name}"
        val topLeft = targets.fraction(key, 0f, 0f, 0f, 0f)
        val bottomRight = targets.fraction(key, 1f, 1f, 0f, 0f)
        assertNotNull("$service has a tile", topLeft)
        return topLeft!! to bottomRight!!
    }
}
