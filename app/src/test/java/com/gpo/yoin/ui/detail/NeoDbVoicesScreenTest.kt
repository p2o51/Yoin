package com.gpo.yoin.ui.detail

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import com.gpo.yoin.data.integration.neodb.ElsewhereLinks
import com.gpo.yoin.data.integration.neodb.ElsewhereSite
import com.gpo.yoin.data.integration.neodb.NeoDbAlbumVoices
import com.gpo.yoin.data.integration.neodb.NeoDbVoice
import com.gpo.yoin.ui.component.YoinPageWidths
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The "别人怎么说" page as it is laid out and tapped: the spread's labels, the page's column on a tablet, the cards,
 * and the split button at the bottom with its menu of sites.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w412dp-h900dp")
class NeoDbVoicesScreenTest {

    @get:Rule
    val rule = createComposeRule()

    private val opened = mutableListOf<String>()
    private var retries = 0

    /** What the page shows; a test moves it on to follow a load. */
    private var shown by mutableStateOf<NeoDbVoicesUiState>(NeoDbVoicesUiState.Loading)

    /** The pages found elsewhere; a test moves it on to follow the lookup. */
    private var elsewhere by mutableStateOf(ElsewhereLinks.None)

    /** The split button's lead, moved on by a pick from its menu as the ViewModel does. */
    private var lead by mutableStateOf(ElsewhereSite.Default)
    private val chosen = mutableListOf<ElsewhereSite>()

    private fun show(state: NeoDbVoicesUiState) {
        shown = state
        rule.setContent {
            YoinTheme {
                NeoDbVoicesScreen(
                    uiState = shown,
                    albumName = "OK Computer",
                    artistName = "Radiohead",
                    onBackClick = {},
                    onRetry = { retries++ },
                    onLoadMore = {},
                    onOpenUrl = { opened += it },
                    modifier = Modifier.fillMaxSize(),
                    elsewhere = elsewhere,
                    leadSite = lead,
                    onChooseSite = { site ->
                        chosen += site
                        lead = site
                    },
                )
            }
        }
        rule.waitForIdle()
    }

    @Test
    fun should_keepEveryColumnsLabelsOnOneLine_when_oneBarIsTheTallest() {
        show(content())

        val labels = listOf("3%", "5%", "12%", "30%", "50%").map { percent ->
            rule.onNodeWithText(percent, useUnmergedTree = true).getUnclippedBoundsInRoot()
        }

        // The tallest bar (50%) doesn't push its own labels down or squeeze them.
        assertEquals(1, labels.map { it.top }.distinct().size)
        assertEquals(1, labels.map { it.bottom }.distinct().size)
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp")
    fun should_keepThePageColumn_when_theWindowIsATabletsWidth() {
        show(content(voices = listOf(voice(id = "long", text = LONG_WORDS))))

        assertTrue(rule.onRoot().getUnclippedBoundsInRoot().width > YoinPageWidths.Feed)
        val card = rule.onNodeWithText(LONG_WORDS).getUnclippedBoundsInRoot()
        val neoDb = rule.onNodeWithText("View on NeoDB").getUnclippedBoundsInRoot()
        val more = rule.onNodeWithContentDescription("More sites").getUnclippedBoundsInRoot()
        // The card sits in the page's column, inside its 16dp gutters, not across the window; the ways out are
        // centred under it.
        val column = (YoinPageWidths.Feed - 32.dp).value
        assertEquals(column, card.width.value, 0.5f)
        val cardMiddle = (card.left.value + card.right.value) / 2
        assertEquals(cardMiddle, (neoDb.left.value + more.right.value) / 2, 1f)
    }

    @Test
    fun should_openNeoDbAndRym_when_thePageEndsInItsTwoWaysOut() {
        show(NeoDbVoicesUiState.Loading)
        // Before the item: no NeoDB button yet, the split button already there, leading with RYM.
        rule.onNodeWithText("View on NeoDB").assertDoesNotExist()
        val splitBefore = rule.onNodeWithText("RYM").assertIsDisplayed().getUnclippedBoundsInRoot()

        shown = content()
        rule.waitForIdle()

        rule.onNodeWithText("View on NeoDB").assertIsDisplayed().performClick()
        rule.onNodeWithText("RYM").performClick()
        rule.waitForIdle()
        assertEquals(listOf("https://neodb.social/album/main", RYM_SEARCH), opened)
        // The split button stays at the bottom; NeoDB's button opens above it.
        assertEquals(splitBefore.bottom.value, rule.onNodeWithText("RYM").getUnclippedBoundsInRoot().bottom.value, 0.5f)
        // Douban and the old line of text links are gone.
        rule.onNodeWithText("Douban").assertDoesNotExist()
        rule.onNodeWithText("Look elsewhere", substring = true).assertDoesNotExist()
    }

    @Test
    fun should_sitSideBySideInTheMiddle_when_bothWaysOutAreThere() {
        show(content())

        val root = rule.onRoot().getUnclippedBoundsInRoot()
        val neoDb = rule.onNodeWithText("View on NeoDB").getUnclippedBoundsInRoot()
        val main = rule.onNodeWithText("RYM").getUnclippedBoundsInRoot()
        val more = rule.onNodeWithContentDescription("More sites").getUnclippedBoundsInRoot()
        // One row: NeoDB, then the split button's two parts, on one line.
        val middle = { top: Float, bottom: Float -> (top + bottom) / 2 }
        assertEquals(middle(neoDb.top.value, neoDb.bottom.value), middle(more.top.value, more.bottom.value), 1f)
        assertTrue(neoDb.right < main.left && main.right < more.left)
        // 51's sketch: the NeoDB pill, the site's pill and the round ^ are one height, the ^ a circle.
        val height = (neoDb.bottom - neoDb.top).value
        assertEquals(height, (more.bottom - more.top).value, 0.5f)
        assertEquals(height, (more.right - more.left).value, 0.5f)
        // Each as wide as its words: together well short of the window, and centred in it.
        val row = more.right - neoDb.left
        assertTrue("row $row should be narrower than ${root.width}", row < root.width * 0.8f)
        assertEquals(root.width.value / 2, (neoDb.left.value + more.right.value) / 2, 1f)
    }

    @Test
    fun should_centreTheSplitButtonAlone_when_neoDbHasNoItem() {
        show(NeoDbVoicesUiState.NotFound(searchUrl = SEARCH_URL))

        val root = rule.onRoot().getUnclippedBoundsInRoot()
        val main = rule.onNodeWithText("RYM").getUnclippedBoundsInRoot()
        val more = rule.onNodeWithContentDescription("More sites").getUnclippedBoundsInRoot()
        assertEquals(root.width.value / 2, (main.left.value + more.right.value) / 2, 1f)
    }

    @Test
    fun should_unfoldThenOpen_when_aFoldedVoiceIsTappedTwice() {
        show(
            content(
                voices = listOf(
                    voice(id = "folded", text = "The last track", folded = true, foldNote = "Spoilers", url = POST_URL),
                ),
            ),
        )
        rule.onNodeWithText("Spoilers").assertIsDisplayed()
        rule.onNodeWithText("The last track").assertDoesNotExist()

        rule.onNodeWithText("Spoilers").performClick()
        rule.waitForIdle()

        rule.onNodeWithText("The last track").assertIsDisplayed()
        assertTrue(opened.isEmpty())

        rule.onNodeWithText("The last track").performClick()
        rule.waitForIdle()

        assertEquals(listOf(POST_URL), opened)
    }

    @Test
    fun should_retry_when_neoDbCouldNotBeReached() {
        show(NeoDbVoicesUiState.Failed)

        rule.onNodeWithText("Couldn't reach NeoDB.").assertIsDisplayed()
        rule.onNodeWithText("Retry").performClick()
        rule.waitForIdle()

        assertEquals(1, retries)
    }

    @Test
    fun should_offerTheSearch_when_neoDbHasNoSuchAlbum() {
        show(NeoDbVoicesUiState.NotFound(searchUrl = SEARCH_URL))

        rule.onNodeWithText("NeoDB doesn't have this album.").assertIsDisplayed()
        // No item: nothing to "see all" of, only the search and the other catalogues.
        rule.onNodeWithText("View on NeoDB").assertDoesNotExist()
        rule.onNodeWithText("Search NeoDB").performClick()
        rule.waitForIdle()

        assertEquals(listOf(SEARCH_URL), opened)
    }

    @Test
    fun should_listEverySite_when_theMenuOpens() {
        show(NeoDbVoicesUiState.NotFound(searchUrl = SEARCH_URL))

        rule.onNodeWithContentDescription("More sites").performClick()
        rule.waitForIdle()

        listOf("AOTY", "Discogs", "AllMusic", "Wikipedia").forEach { site ->
            rule.onNodeWithText(site).assertIsDisplayed()
        }
        // RYM twice: the main part and its row in the menu, ticked.
        assertEquals(2, rule.onAllNodesWithText("RYM").fetchSemanticsNodes().size)
        rule.onAllNodes(isSelected()).assertCountEquals(1)
        rule.onAllNodes(isSelected())[0].assert(hasText("RYM"))
    }

    @Test
    fun should_openAndLeadWithTheSite_when_itIsPickedFromTheMenu() {
        show(NeoDbVoicesUiState.NotFound(searchUrl = SEARCH_URL))

        pick("Discogs")
        // The pick is opened (a search: nothing found yet) and kept.
        assertEquals(listOf(ElsewhereSite.Discogs), chosen)
        assertEquals(listOf(DISCOGS_SEARCH), opened)

        // From now on the main part reads Discogs and opens it.
        rule.onNodeWithText("RYM").assertDoesNotExist()
        rule.onNodeWithText("Discogs").performClick()
        rule.waitForIdle()
        assertEquals(listOf(DISCOGS_SEARCH, DISCOGS_SEARCH), opened)

        pick("AllMusic")
        pick("Wikipedia")
        pick("AOTY")
        pick("RYM")
        assertEquals(
            listOf(
                DISCOGS_SEARCH,
                DISCOGS_SEARCH,
                "https://www.allmusic.com/search/albums/OK%20Computer%20Radiohead",
                "https://en.wikipedia.org/w/index.php?search=OK+Computer+Radiohead",
                "https://www.albumoftheyear.org/search/albums/?q=OK+Computer+Radiohead",
                RYM_SEARCH,
            ),
            opened,
        )
    }

    @Test
    fun should_openTheAlbumsPagesInPlace_when_theyAreFoundAfterThePage() {
        show(content(voices = listOf(voice(id = "a", text = "Still sounds new"))))
        val before = rule.onNodeWithText("RYM").getUnclippedBoundsInRoot()

        elsewhere = ElsewhereLinks(
            rym = RYM_PAGE,
            discogs = "https://www.discogs.com/master/21491",
            wikipedia = mapOf("en" to "https://en.wikipedia.org/wiki/OK_Computer"),
        )
        rule.waitForIdle()

        // The same words in the same place; only where they lead has changed.
        assertEquals(before, rule.onNodeWithText("RYM").getUnclippedBoundsInRoot())
        rule.onNodeWithText("RYM").performClick()
        rule.waitForIdle()
        pick("Discogs")
        pick("AllMusic")
        pick("Wikipedia")
        assertEquals(
            listOf(
                RYM_PAGE,
                "https://www.discogs.com/master/21491",
                "https://www.allmusic.com/search/albums/OK%20Computer%20Radiohead",
                "https://en.wikipedia.org/wiki/OK_Computer",
            ),
            opened,
        )
    }

    /** Opens the ▾ menu and picks [site] there. */
    private fun pick(site: String) {
        rule.onNodeWithContentDescription("More sites").performClick()
        rule.waitForIdle()
        // The menu's row: the last node with the name (the main part may read the same).
        rule.onAllNodesWithText(site).run { get(fetchSemanticsNodes().size - 1) }.performClick()
        rule.waitForIdle()
    }

    @Test
    fun should_growTheBarsOnce_when_theSpreadScrollsAwayAndBack() {
        rule.mainClock.autoAdvance = false
        show(content(voices = List(12) { voice(id = "$it", text = LONG_WORDS) }))
        fun tallest() = rule.onNodeWithTag("${SpreadBarTag}5", useUnmergedTree = true)
            .getUnclippedBoundsInRoot().height.value
        rule.mainClock.advanceTimeBy(5_000)
        val full = tallest()
        assertEquals(92f, full, 0.5f)

        val list = rule.onNode(hasScrollToIndexAction())
        list.performScrollToIndex(12)
        rule.mainClock.advanceTimeBy(1_000)
        rule.onNodeWithTag("${SpreadBarTag}5", useUnmergedTree = true).assertDoesNotExist()
        list.performScrollToIndex(0)
        rule.mainClock.advanceTimeByFrame()

        assertEquals(full, tallest(), 0.5f)
    }

    private fun content(voices: List<NeoDbVoice> = emptyList()) = NeoDbVoicesUiState.Content(
        album = NeoDbAlbumVoices(
            itemUuid = "main",
            itemUrl = "https://neodb.social/album/main",
            title = "OK Computer",
            rating = 9.1,
            ratingCount = 510,
            distribution = listOf(3, 5, 12, 30, 50),
            doubanUrl = null,
            discogsUrl = null,
            musicBrainzUrl = null,
        ),
        voices = voices,
        count = voices.size,
        references = emptyList(),
        endReached = true,
    )

    private fun voice(
        id: String,
        text: String,
        folded: Boolean = false,
        foldNote: String? = null,
        url: String? = null,
    ) = NeoDbVoice(
        id = id,
        author = "Listener",
        handle = "listener",
        avatarUrl = null,
        rating = 9,
        text = text,
        reviewTitle = null,
        folded = folded,
        foldNote = foldNote,
        url = url,
        createdAtMillis = null,
    )

    private companion object {
        const val POST_URL = "https://neodb.social/@listener/posts/1/"
        const val SEARCH_URL = "https://neodb.social/search?c=music&q=OK+Computer+Radiohead"
        const val RYM_SEARCH = "https://rateyourmusic.com/search?searchtype=l&searchterm=OK+Computer+Radiohead"
        const val RYM_PAGE = "https://rateyourmusic.com/release/album/radiohead/ok-computer/"
        const val DISCOGS_SEARCH = "https://www.discogs.com/search/?q=OK+Computer+Radiohead&type=master"
        const val LONG_WORDS = "Twenty-five years on and it still sounds like the future arriving a little too early."
    }
}
