package com.gpo.yoin.ui.nowplaying

import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.shared.playlist.PlaylistPicks
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Add to playlist's Find a playlist is there however far down the list is. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w412dp-h700dp")
class PlaylistPickerFindFieldTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun should_keepTheFieldInPlace_when_theListScrolls() {
        val rows = List(30) { i ->
            val id = MediaId.spotify("pl$i")
            PlaylistPickerRow(id.toString(), id, "Playlist $i", 10, null, null, i, false)
        }
        rule.setContent {
            YoinTheme {
                PlaylistPickerContent(
                    state = PlaylistPickerUiState(
                        targets = listOf(MediaId.spotify("t1")),
                        likedKind = PickerLikedKind.LikedSongs,
                        rows = rows.associateBy { it.key },
                        order = rows.map { it.key },
                        list = PlaylistPickerUiState.ListState.Ready,
                        picks = PlaylistPicks(holding = rows.associate { it.key to (it.libraryIndex < 3) }, likedInitial = true),
                    ),
                    actions = PlaylistPickerActions({}, {}, {}, {}, {}, {}, {}),
                    modifier = Modifier.fillMaxHeight(),
                )
            }
        }
        val field = rule.onNode(hasSetTextAction())
        val top = field.getUnclippedBoundsInRoot().top

        rule.onNode(hasScrollToIndexAction()).performScrollToIndex(29)

        rule.onNodeWithText("Playlist 0").assertDoesNotExist()
        field.assertIsDisplayed()
        assertEquals(top, field.getUnclippedBoundsInRoot().top)
    }
}
