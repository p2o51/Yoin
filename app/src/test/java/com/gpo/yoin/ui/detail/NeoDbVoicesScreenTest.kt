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
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performFirstLinkClick
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import com.gpo.yoin.data.integration.neodb.ElsewhereLinks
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

/** The "别人怎么说" page as it is laid out and tapped: the spread's labels, the page's column on a tablet, the cards. */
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
        val wayOut = rule.onNodeWithText("See all on NeoDB").getUnclippedBoundsInRoot()
        // Both sit in the page's column, inside its 16dp gutters, not across the window.
        val column = (YoinPageWidths.Feed - 32.dp).value
        assertEquals(column, card.width.value, 0.5f)
        assertEquals(column, wayOut.width.value, 0.5f)
        assertEquals(card.left.value, wayOut.left.value, 0.5f)
    }

    @Test
    fun should_giveWayOnASpring_when_theItemsLinksArriveAfterThePage() {
        show(NeoDbVoicesUiState.Loading)
        fun width(label: String) = rule.onNodeWithText(label).getUnclippedBoundsInRoot().width.value
        val half = width("RYM")
        assertEquals(half, width("AOTY"), 0.5f)
        rule.onNodeWithText("See all on NeoDB").assertDoesNotExist()
        rule.onNodeWithText("Douban").assertDoesNotExist()

        rule.mainClock.autoAdvance = false
        shown = content().run { copy(album = album.copy(doubanUrl = "https://music.douban.com/subject/1/")) }
        // The state lands on one frame and the springs start on a later one: step until Douban's button is in,
        // then a little further.
        var frames = 0
        while (rule.onAllNodesWithText("Douban").fetchSemanticsNodes().isEmpty()) {
            rule.mainClock.advanceTimeByFrame()
            check(++frames < 30) { "Douban's button never came in" }
        }
        rule.mainClock.advanceTimeBy(32)

        // Under way: Douban's button is opening, and RYM is between its half of the row and its third.
        val third = (half * 2 + 8f - 16f) / 3
        val opening = width("Douban")
        val moving = width("RYM")
        assertTrue("Douban $opening should still be opening towards $third", opening > 0f && opening < third - 1f)
        assertTrue("RYM $moving should be between $third and $half", moving > third + 1f && moving < half - 1f)

        rule.mainClock.autoAdvance = true
        rule.waitForIdle()

        // Settled: NeoDB's button is in, and the three catalogues share the row in thirds (to the pixel a
        // row's weights round to).
        rule.onNodeWithText("See all on NeoDB").assertIsDisplayed()
        listOf("Douban", "RYM", "AOTY").forEach { label -> assertEquals(third, width(label), 1f) }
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
        rule.onNodeWithText("See all on NeoDB").assertDoesNotExist()
        rule.onNodeWithText("Search NeoDB").performClick()
        rule.waitForIdle()

        assertEquals(listOf(SEARCH_URL), opened)
    }

    @Test
    fun should_lookElsewhere_when_neoDbHasNoSuchAlbum() {
        show(NeoDbVoicesUiState.NotFound(searchUrl = SEARCH_URL))

        // Searches until the album's pages are found.
        rule.onNodeWithText("Look elsewhere", substring = true).assertIsDisplayed().clickLink("Discogs")
        rule.onNodeWithText("Look elsewhere", substring = true).clickLink("AllMusic")
        rule.onNodeWithText("Look elsewhere", substring = true).clickLink("Wikipedia")

        assertEquals(
            listOf(
                "https://www.discogs.com/search/?q=OK+Computer+Radiohead&type=master",
                "https://www.allmusic.com/search/albums/OK%20Computer%20Radiohead",
                "https://en.wikipedia.org/w/index.php?search=OK+Computer+Radiohead",
            ),
            opened,
        )
    }

    @Test
    fun should_openTheAlbumsPagesInPlace_when_theyAreFoundAfterThePage() {
        show(content(voices = listOf(voice(id = "a", text = "Still sounds new"))))
        val line = rule.onNodeWithText("Look elsewhere", substring = true)
        line.assertIsDisplayed()
        val before = line.getUnclippedBoundsInRoot()

        elsewhere = ElsewhereLinks(
            discogs = "https://www.discogs.com/master/21491",
            wikipedia = mapOf("en" to "https://en.wikipedia.org/wiki/OK_Computer"),
        )
        rule.waitForIdle()

        // The same words in the same place; only where two of them lead has changed.
        assertEquals(before, line.getUnclippedBoundsInRoot())
        line.clickLink("Discogs")
        line.clickLink("AllMusic")
        line.clickLink("Wikipedia")
        assertEquals(
            listOf(
                "https://www.discogs.com/master/21491",
                "https://www.allmusic.com/search/albums/OK%20Computer%20Radiohead",
                "https://en.wikipedia.org/wiki/OK_Computer",
            ),
            opened,
        )
    }

    private fun SemanticsNodeInteraction.clickLink(name: String) {
        performFirstLinkClick { (it.item as? LinkAnnotation.Clickable)?.tag == name }
        rule.waitForIdle()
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
        const val LONG_WORDS = "Twenty-five years on and it still sounds like the future arriving a little too early."
    }
}
