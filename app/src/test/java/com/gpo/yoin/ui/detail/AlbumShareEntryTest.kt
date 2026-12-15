package com.gpo.yoin.ui.detail

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.R
import com.gpo.yoin.data.album.AlbumScrapbookData
import com.gpo.yoin.data.remote.ai.AiProvider
import com.gpo.yoin.shared.albumabout.AlbumAboutContent
import com.gpo.yoin.shared.albumabout.AlbumAiCredits
import com.gpo.yoin.ui.nowplaying.AlbumShareTab
import com.gpo.yoin.ui.nowplaying.AlbumShareTabTagPrefix
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The album page's ways into sharing the About and the review as images (YOI-94, owner 2026-12-15: A and C): the
 * glyph on each paper opens the album share sheet on that paper's tab, a long-press opens the paper's sheet with
 * 分享图片, the About sheet's Share button opens the About tab, and a tab the album has nothing for isn't offered.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w412dp-h915dp")
class AlbumShareEntryTest {

    @get:Rule
    val rule = createComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private fun album(review: String = "Daylight, then Nights flips it all.", rating: Float? = 9f) = AlbumDetailUiState.Content(
        albumId = "subsonic:al-blonde",
        albumName = "Blonde",
        artistName = "Frank Ocean",
        artistId = null,
        coverArtId = null,
        coverArtUrl = null,
        year = 2016,
        songCount = 2,
        totalDuration = 600,
        songs = listOf(
            AlbumSong("subsonic:t1", "Nikes", "Frank Ocean", 1, 314, false),
            AlbumSong("subsonic:t2", "Ivy", "Frank Ocean", 2, 249, false),
        ),
        userRating = rating,
        userReview = review,
        userReviewAt = 1_790_740_800_000L,
    )

    private fun data(about: String?) = AlbumScrapbookData(
        albumAbout = if (about == null) {
            AlbumAboutContent.None
        } else {
            AlbumAboutContent(credits = AlbumAiCredits(producers = listOf("Frank Ocean")), blurb = about, generated = true)
        },
    )

    private fun show(content: AlbumDetailUiState.Content = album(), about: String? = AboutText) {
        val book = buildAlbumScrapbook(content, data(about), nowMillis = 1_791_000_000_000L)
        rule.setContent {
            YoinTheme {
                AlbumScrapbookPage(
                    state = AlbumScrapbookUiState.Ready(book),
                    content = content,
                    colors = rememberScrapbookColors(MaterialTheme.colorScheme),
                    currentTrackId = null,
                    pageOffset = { 0f },
                    onSongClick = {},
                    onNoteMomentClick = { _, _ -> },
                    onEditReview = {},
                )
            }
        }
        rule.waitForIdle()
    }

    private fun tab(tab: AlbumShareTab) = rule.onNodeWithTag("$AlbumShareTabTagPrefix${tab.name}")

    @Test
    fun should_openTheSheetOnTheReview_when_theReviewGlyphIsTapped() {
        show()
        rule.onNodeWithTag(AlbumReviewShareGlyphTag).performClick()
        rule.waitForIdle()

        tab(AlbumShareTab.Review).assertIsSelected()
        tab(AlbumShareTab.About).assertExists()
    }

    @Test
    fun should_openTheSheetOnAbout_when_theAboutGlyphIsTapped() {
        show()
        rule.onNodeWithTag(AlbumAboutShareGlyphTag).performClick()
        rule.waitForIdle()

        tab(AlbumShareTab.About).assertIsSelected()
    }

    @Test
    fun should_offerEditAndShare_when_theReviewIsLongPressed() {
        show()
        rule.onNodeWithTag(AlbumReviewPaperTag).performTouchInput { longClick() }
        rule.waitForIdle()

        rule.onNodeWithText(context.getString(R.string.detail_scrap_cd_edit_comment)).assertExists()
        rule.onNodeWithText(context.getString(R.string.np_share_sheet_title)).performClick()
        rule.waitForIdle()
        tab(AlbumShareTab.Review).assertIsSelected()
    }

    @Test
    fun should_offerReadAllAndShare_when_theAboutCardIsLongPressed() {
        show()
        rule.onNodeWithTag(AlbumAboutCardTag).performTouchInput { longClick() }
        rule.waitForIdle()

        rule.onNodeWithText(context.getString(R.string.detail_scrap_read_all)).assertExists()
        rule.onNodeWithText(context.getString(R.string.np_share_sheet_title)).performClick()
        rule.waitForIdle()
        tab(AlbumShareTab.About).assertIsSelected()
    }

    @Test
    fun should_openTheAboutTab_when_theAboutSheetsShareIsTapped() {
        show()
        rule.onNodeWithTag(AlbumAboutCardTag).performClick()
        rule.waitForIdle()
        rule.onNodeWithTag(AlbumAboutSheetShareTag).performClick()
        rule.waitForIdle()

        tab(AlbumShareTab.About).assertIsSelected()
    }

    @Test
    fun should_offerNoAboutTab_when_theAlbumHasNoAbout() {
        show(about = null)
        rule.onNodeWithTag(AlbumReviewShareGlyphTag).performClick()
        rule.waitForIdle()

        tab(AlbumShareTab.Review).assertIsSelected()
        tab(AlbumShareTab.About).assertDoesNotExist()
    }

    @Test
    fun should_shareTheScoreAlone_when_theAlbumIsRatedWithoutAReview() {
        val content = album(review = "", rating = 8f)
        val share = albumShareContent(
            content,
            buildAlbumScrapbook(content, data(null), nowMillis = 0L),
            context.resources,
            AiProvider.Gemini,
        )

        assertEquals(listOf(AlbumShareTab.Review), share.tabs)
        assertNull(share.review?.review)
        assertEquals(8.0, share.review?.score)
    }

    @Test
    fun should_offerNothing_when_theAlbumHasNeitherAboutNorReviewNorScore() {
        val content = album(review = "", rating = null)
        val share = albumShareContent(
            content,
            buildAlbumScrapbook(content, data(null), nowMillis = 0L),
            context.resources,
            AiProvider.Gemini,
        )

        assertEquals(emptyList<AlbumShareTab>(), share.tabs)
    }

    private companion object {
        const val AboutText = "Blonde is Frank Ocean's second studio album, released independently in August 2016."
    }
}
