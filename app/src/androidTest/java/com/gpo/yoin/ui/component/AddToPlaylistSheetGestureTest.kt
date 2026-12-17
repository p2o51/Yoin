package com.gpo.yoin.ui.component

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.platform.app.InstrumentationRegistry
import com.gpo.yoin.R
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.ui.nowplaying.PlaylistPickerActions
import com.gpo.yoin.ui.nowplaying.PlaylistPickerContent
import com.gpo.yoin.ui.nowplaying.PlaylistPickerUiState
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Rule
import org.junit.Test

/** A long press on a song row opens the playlist picker (YOI-49's sheet, which replaced AddToPlaylistSheet). */
class AddToPlaylistSheetGestureTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun long_press_on_song_row_opens_add_to_playlist_sheet() {
        rule.setContent {
            var showSheet by mutableStateOf(false)
            YoinTheme {
                SongListItem(
                    title = "Gesture Song",
                    artist = "Gesture Artist",
                    album = "Gesture Album",
                    durationSeconds = 180,
                    coverArtUrl = null,
                    onClick = {},
                    onLongClick = { showSheet = true },
                )
                if (showSheet) {
                    PlaylistPickerContent(
                        state = PlaylistPickerUiState(
                            targets = listOf(MediaId.spotify("gesture-song")),
                            songTitle = "Gesture Song",
                            songArtist = "Gesture Artist",
                        ),
                        actions = PlaylistPickerActions({}, {}, {}, {}, {}, {}, {}),
                    )
                }
            }
        }

        rule.onNodeWithText("Gesture Song").performSemanticsAction(SemanticsActions.OnLongClick)
        // One song: the picker's title is "Saved in".
        val title = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.cmp_playlist_saved_in)
        rule.onNodeWithText(title).assertIsDisplayed()
    }
}
