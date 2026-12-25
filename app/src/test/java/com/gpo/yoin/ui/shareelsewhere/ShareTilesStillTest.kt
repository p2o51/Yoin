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
 * order and at its final size, and every service Yoin can't search its full-width row under the tiles; answers
 * arriving in any order (a match, nothing, a failure, song.link's page) and mid-fade never move or resize either.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "zh-rCN-w412dp-h915dp-notnight")
class ShareTilesStillTest {
    @get:Rule
    val rule = createComposeRule()

    private val fixtures = ShareElsewhereFixtures { null }

    @Test
    fun should_keepEveryTileInPlaceAndSize_whileAnswersArrive() {
        var state by mutableStateOf(fixtures.filling(emptySet(), linkReady = false))
        val tiles = state.tiles.map { it.service }
        val rows = state.rows.map { it.service }
        val targets = DemoTargets()
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = 412, heightDp = 915) {
                    CompositionLocalProvider(LocalDemoTargets provides targets) {
                        Box(Modifier.fillMaxSize().onGloballyPositioned { targets.root = it }) {
                            ShareElsewhereContent(state, ShareElsewhereActions())
                        }
                    }
                }
            }
        }
        rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        val start = tiles.associateWith { box(targets, "shareTile", it) } + rows.associateWith { box(targets, "shareRow", it) }

        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        assertStill(start, rows, targets, "opening")

        // Two columns of tiles, row by row, in the panel's order.
        tiles.chunked(2).forEach { row ->
            assertEquals(start.getValue(row.first()).first.y, start.getValue(row.last()).first.y, 0.0001f)
        }
        tiles.zipWithNext().forEach { (a, b) ->
            val (ta, tb) = start.getValue(a).first to start.getValue(b).first
            assertTrue("$b should follow $a", tb.y > ta.y || (tb.y == ta.y && tb.x > ta.x))
        }
        // The services Yoin can't search: full-width rows under every tile, one under another (YOI-99).
        assertEquals(listOf(Tidal, AmazonMusic, Qobuz, LineMusic), rows)
        val lowestTile = tiles.maxOf { start.getValue(it).second.y }
        rows.forEach { service ->
            val (topLeft, bottomRight) = start.getValue(service)
            assertTrue("$service's row is under the tiles", topLeft.y >= lowestTile)
            assertTrue("$service's row spans the grid", bottomRight.x - topLeft.x > 0.8f)
        }
        rows.zipWithNext().forEach { (a, b) -> assertTrue("$b under $a", start.getValue(b).first.y > start.getValue(a).first.y) }

        // Out of order, as a slow network answers: one at a time, checked mid-fade and once settled.
        val arrival = listOf(NetEaseMusic, AppleMusic, Deezer, QQMusic)
        val arrived = mutableSetOf<YoinMusicLinkService>()
        arrival.forEachIndexed { i, service ->
            arrived += service
            state = fixtures.filling(arrived.toSet(), linkReady = i >= 2, notFound = Deezer)
            rule.mainClock.advanceTimeBy(YoinMotion.FILL_IN_PLACE_MS / 2L)
            rule.waitForIdle()
            assertStill(start, rows, targets, "mid-fade after $service")
            rule.mainClock.advanceTimeBy(1_000)
            rule.waitForIdle()
            assertStill(start, rows, targets, "after $service")
        }
        assertEquals(tiles.toSet(), arrived)
    }

    private fun assertStill(
        start: Map<YoinMusicLinkService, Pair<Offset, Offset>>,
        rows: List<YoinMusicLinkService>,
        targets: DemoTargets,
        moment: String,
    ) {
        start.forEach { (service, was) ->
            val (topLeft, bottomRight) = box(targets, if (service in rows) "shareRow" else "shareTile", service)
            val (wasTopLeft, wasBottomRight) = was
            assertEquals("$service top, $moment", wasTopLeft.y, topLeft.y, 0.0001f)
            assertEquals("$service left, $moment", wasTopLeft.x, topLeft.x, 0.0001f)
            assertEquals("$service bottom, $moment", wasBottomRight.y, bottomRight.y, 0.0001f)
            assertEquals("$service right, $moment", wasBottomRight.x, bottomRight.x, 0.0001f)
        }
    }

    /** A tile's or row's corners ([prefix]: "shareTile", "shareRow"), as fractions of the window. */
    private fun box(targets: DemoTargets, prefix: String, service: YoinMusicLinkService): Pair<Offset, Offset> {
        val key = "$prefix-${service.name}"
        val topLeft = targets.fraction(key, 0f, 0f, 0f, 0f)
        val bottomRight = targets.fraction(key, 1f, 1f, 0f, 0f)
        assertNotNull("$service has a $prefix", topLeft)
        return topLeft!! to bottomRight!!
    }
}
