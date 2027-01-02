package com.gpo.yoin.ui.detail

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.gpo.yoin.R
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The album page's score and the key beside it (YOI-253): the score opens the rate and comment sheet in every state
 * (the pen is gone), the key does the library row's job or turns the album's heart, and one that comes late moves
 * nothing in any of the three arrangements.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w412dp-h915dp")
class AlbumKeepKeyTest {
    @get:Rule
    val rule = createComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private var content by mutableStateOf(album())
    private var rated = 0
    private var kept = 0

    private enum class Arrangement { Phone, Short, Wide }

    @Test
    fun should_offerWhatTheServiceCanDo_when_theStateIsKnown() {
        assertEquals(AlbumKeep.Save, album(row = AlbumLibraryRow.Save).keep())
        assertEquals(AlbumKeep.Saving, album(row = AlbumLibraryRow.Saving).keep())
        assertEquals(AlbumKeep.Remove, album(row = AlbumLibraryRow.Remove).keep())
        assertEquals(AlbumKeep.InLibrary, album(row = AlbumLibraryRow.InLibrary).keep())
        assertEquals(AlbumKeep.Unfavorite, album(id = "subsonic:al1").copy(albumFavorite = true).keep())
        assertNull(album().keep())
        assertTrue(album().hasKeep())
        assertFalse(album(id = "plex:al1").hasKeep())
    }

    @Test
    fun should_openTheSheetFromTheScore_when_thereIsNoCommentYet() {
        show(Arrangement.Phone)
        // No word in the mould, but the emblem still says what it is.
        rule.onNodeWithContentDescription(text(R.string.mem_cd_emblem_unrated)).performClick()
        assertEquals(1, rated)

        rule.runOnIdle { content = album().copy(averageTrackRating = 8f, ratedTrackCount = 1, ratedSongIds = setOf("spotify:t1")) }
        rule.onNodeWithContentDescription(context.getString(R.string.mem_cd_emblem_average, "8.0")).performClick()
        assertEquals(2, rated)
    }

    @Test
    fun should_openTheSheetFromTheComment_when_oneIsWritten() {
        content = album().copy(userReview = Comment)
        show(Arrangement.Phone)
        rule.onNodeWithText(Comment).performClick()
        assertEquals(1, rated)
    }

    @Test
    fun should_doTheRowsJob_when_theKeyIsTapped() {
        content = album(row = AlbumLibraryRow.Save)
        show(Arrangement.Phone)
        rule.onNodeWithContentDescription(text(R.string.detail_menu_save_to_library)).performClick()
        assertEquals(1, kept)

        rule.runOnIdle { content = album(row = AlbumLibraryRow.Remove) }
        rule.onNodeWithContentDescription(text(R.string.detail_menu_remove_from_library)).performClick()
        assertEquals(2, kept)
    }

    @Test
    fun should_onlySayIt_when_theServiceTakesNothingOut() {
        content = album(row = AlbumLibraryRow.InLibrary)
        show(Arrangement.Phone)
        rule.onNodeWithContentDescription(text(R.string.player_action_in_library)).assertHasClickAction().assertIsNotEnabled()
    }

    @Test fun should_moveNothing_when_theKeyComesLateOnAPhone() = movesNothing(Arrangement.Phone)

    @Test fun should_moveNothing_when_theKeyComesLateOnAShortScreen() = movesNothing(Arrangement.Short)

    @Test fun should_moveNothing_when_theKeyComesLateOnAWideScreen() = movesNothing(Arrangement.Wide)

    private fun movesNothing(arrangement: Arrangement) {
        content = album().copy(userReview = Comment)
        show(arrangement)
        fun places() = listOf(
            rule.onNodeWithContentDescription(text(R.string.mem_cd_emblem_unrated)).getUnclippedBoundsInRoot(),
            rule.onNodeWithText(Comment).getUnclippedBoundsInRoot(),
        )
        val before = places()
        rule.runOnIdle { content = content.copy(libraryRow = AlbumLibraryRow.Save) }
        rule.waitForIdle()
        rule.onNodeWithContentDescription(text(R.string.detail_menu_save_to_library)).assertHasClickAction()
        assertEquals(before, places())
    }

    @Test
    fun should_sitBesideTheScoreAndAfterTheComment() {
        content = album(row = AlbumLibraryRow.Save)
        show(Arrangement.Phone)
        val key = { rule.onNodeWithContentDescription(text(R.string.detail_menu_save_to_library)).getUnclippedBoundsInRoot() }
        assertEquals(84f, key().left.value, 0.6f)

        rule.mainClock.advanceTimeBy(1_000)
        rule.runOnIdle { content = content.copy(userReview = Comment) }
        rule.waitForIdle()
        assertEquals(HeroWidth.value, key().right.value, 0.6f)
        assertTrue(rule.onNodeWithText(Comment).getUnclippedBoundsInRoot().right <= key().left)
    }

    private fun show(arrangement: Arrangement) = rule.setContent {
        YoinTheme {
            Box {
                AlbumHeroMetaBlocks(
                    content = content,
                    interactive = true,
                    onEditComment = { rated++ },
                    onTapBun = { rated++ },
                    onToggleKept = { kept++ },
                    stacked = arrangement == Arrangement.Short,
                    showLastPlay = arrangement != Arrangement.Phone,
                    scoreBesideComment = arrangement == Arrangement.Phone,
                    modifier = Modifier.width(if (arrangement == Arrangement.Short) 112.dp else HeroWidth),
                )
            }
        }
    }

    private fun text(id: Int) = context.getString(id)

    private fun album(row: AlbumLibraryRow? = null, id: String = "spotify:al1") = AlbumDetailUiState.Content(
        albumId = id,
        albumName = "Blonde",
        artistName = "Frank Ocean",
        artistId = null,
        coverArtId = null,
        coverArtUrl = null,
        year = 2016,
        songCount = 2,
        totalDuration = 600,
        songs = listOf(
            AlbumSong("spotify:t1", "Nikes", "Frank Ocean", 1, 314, false),
            AlbumSong("spotify:t2", "Ivy", "Frank Ocean", 2, 249, false),
        ),
        libraryRow = row,
    )

    private companion object {
        const val Comment = "Daylight, then Nights flips it all and every August it starts again from the top."
        val HeroWidth = 300.dp
    }
}
