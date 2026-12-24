package com.gpo.yoin.ui.tips

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.R
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The stepped tips (2026-12-03: the Library redo and Magic sharing; 2026-12-04: the Inbox) step through on their own: each step's
 * caption comes up in turn under the phone, and the real page on it gives the step's answer.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-w412dp-h900dp")
class TipSteppedScenesTest {

    @get:Rule
    val rule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun play(demo: @Composable () -> Unit) {
        rule.mainClock.autoAdvance = false
        rule.setContent { YoinTheme { demo() } }
        rule.mainClock.advanceTimeByFrame()
    }

    private var at = 0L

    private fun advanceTo(ms: Long) {
        rule.mainClock.advanceTimeBy(ms - at)
        at = ms
    }

    private fun caption(id: Int) = rule.onNodeWithText(context.getString(id)).assertExists()

    private fun shown(text: String): Boolean = rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun should_stepThroughFilterKindAndLayout_when_theLibraryDemoPlays() {
        play { LibraryCollectionDemo(playing = true) }
        val toList = context.getString(R.string.library_layout_show_list)
        val toGrid = context.getString(R.string.library_layout_show_grid)

        // 1. All: the playlists among the albums and artists, as a grid.
        advanceTo(1_500)
        caption(R.string.tip_library_collection_step_1)
        assertTrue(shown("Late Night Drive"))
        rule.onNodeWithContentDescription(toList).assertExists()

        // 2. Artists: a filter, the playlists gone.
        advanceTo(4_200)
        caption(R.string.tip_library_collection_step_2)
        assertTrue(!shown("Late Night Drive"))
        assertTrue(shown("The Lanterns"))

        // 3. Albums › Singles & EPs.
        advanceTo(9_500)
        caption(R.string.tip_library_collection_step_3)
        assertTrue(shown(context.getString(R.string.detail_artist_filter_singles)))

        // 4. The switch: a list now.
        advanceTo(12_800)
        caption(R.string.tip_library_collection_step_4)
        rule.onNodeWithContentDescription(toGrid).assertExists()

        // 5. ✕: All again, still a list; then the grid.
        advanceTo(15_800)
        caption(R.string.tip_library_collection_step_5)
        assertTrue(shown("Late Night Drive"))
        rule.onNodeWithContentDescription(toGrid).assertExists()
        advanceTo(18_800)
        rule.onNodeWithContentDescription(toList).assertExists()
    }

    /** Advances a frame-ish at a time until [ok] holds, at most to [limit] ms; whether it did. */
    private fun advanceUntil(limit: Long, ok: () -> Boolean): Boolean {
        while (at < limit) {
            if (ok()) return true
            advanceTo(at + 100)
        }
        return ok()
    }

    private fun captionShown(id: Int) = shown(context.getString(id))

    @Test
    fun should_stepThroughChipAddOpenAddToLibraryAndArchive_when_theInboxDemoPlays() {
        play { InboxDemo(playing = true) }
        val rowTitle = "Slow Light"

        // 1. Library, then the Inbox chip: the list.
        assertTrue(advanceUntil(1_000) { captionShown(R.string.tip_inbox_step_1) })
        assertTrue("the list", advanceUntil(5_000) { shown(rowTitle) })

        // 2. The panel: a link pasted, kept (its row, ticked).
        assertTrue(advanceUntil(8_000) { captionShown(R.string.tip_inbox_step_2) })
        assertTrue("the panel", advanceUntil(9_000) { shown(context.getString(R.string.inbox_add_text_hint)) })
        assertTrue("kept", advanceUntil(11_000) { rule.onAllNodes(hasStateDescription(context.getString(R.string.inbox_sheet_added))).fetchSemanticsNodes().isNotEmpty() })

        // 3. A row opened: its accounts.
        assertTrue(advanceUntil(14_000) { captionShown(R.string.tip_inbox_step_3) })
        assertTrue("opened", advanceUntil(16_000) { rule.onAllNodes(hasContentDescription("Spotify, ", substring = true)).fetchSemanticsNodes().isNotEmpty() })

        // 4. Pulled to the start: the row goes.
        assertTrue(advanceUntil(20_000) { captionShown(R.string.tip_inbox_step_4) })

        // 5. Pulled to the end.
        assertTrue(advanceUntil(25_000) { captionShown(R.string.tip_inbox_step_5) })
    }

    @Test
    fun should_stepThroughPanelRepickFriendsAndIncomingLink_when_theMagicSharingDemoPlays() {
        play { MagicSharingDemo(playing = true) }
        val panelLink = context.getString(R.string.share_elsewhere_aggregate_title)

        // 1. The song's sheet, Share held.
        advanceTo(3_000)
        caption(R.string.tip_magic_sharing_step_1)
        assertTrue(shown(context.getString(R.string.track_menu_share)))

        // 2. The panel: song.link's link, the tiles.
        advanceTo(6_000)
        caption(R.string.tip_magic_sharing_step_2)
        assertTrue(shown(panelLink))
        assertTrue(shown("Apple Music"))

        // 4. A tile's Search: Spotify's results to pick from.
        advanceTo(10_000)
        caption(R.string.tip_magic_sharing_step_4)
        assertTrue(shown(context.getString(R.string.share_elsewhere_repick_title, "Spotify")))

        // 5. The friends' apps picked in Settings, then first on the panel.
        advanceTo(18_500)
        caption(R.string.tip_magic_sharing_step_5)
        assertTrue(shown(context.getString(R.string.friends_apps_settings_label)))
        advanceTo(21_500)
        assertTrue(shown(panelLink))
        val qq = context.getString(R.string.open_in_service_qq_music)
        val qqTop = rule.onAllNodesWithText(qq).fetchSemanticsNodes().minOf { it.boundsInRoot.top }
        val appleTop = rule.onAllNodesWithText("Apple Music").fetchSemanticsNodes().minOf { it.boundsInRoot.top }
        assertTrue("QQ Music's tile comes before Apple Music's", qqTop < appleTop)

        // 6. A friend's link: the card, then the album in Yoin.
        advanceTo(25_500)
        caption(R.string.tip_magic_sharing_step_6)
        assertTrue(shown("Harbour Lights"))
    }
}
