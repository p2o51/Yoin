package com.gpo.yoin.ui.nowplaying

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.unit.dp
import com.gpo.yoin.data.model.AudioFormat
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.ui.detail.TrackMenuSheetBody
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The format tags beside the artist: once when the player opens, for a few seconds, never in Focus. */
@RunWith(RobolectricTestRunner::class)
class OpeningFormatTagsTest {

    @get:Rule
    val rule = createComposeRule()

    private fun opened() = OpeningFormatTags().apply { onOpen() }

    @Test
    fun theyStandFourSeconds_fromWhenTheyAreKnown() {
        val tags = opened()
        assertNull("nothing to show yet", tags.update("a", known = false, focus = false, nowMs = 0))
        assertFalse(tags.shown)
        assertEquals(4_000L, tags.update("a", known = true, focus = false, nowMs = 900))
        assertTrue(tags.shown)
        // a rotation, a page change: the time goes on
        assertEquals(1_500L, tags.update("a", known = true, focus = false, nowMs = 3_400))
        tags.end()
        assertFalse(tags.shown)
        assertNull(tags.update("a", known = true, focus = false, nowMs = 60_000))
    }

    @Test
    fun anotherSongDoesNotBringThem_theNextOpenDoes() {
        val tags = opened()
        tags.update("a", known = true, focus = false, nowMs = 0)
        assertNull(tags.update("b", known = true, focus = false, nowMs = 1_000))
        assertFalse(tags.shown)
        assertNull(tags.update("a", known = true, focus = false, nowMs = 2_000))
        // a song whose format never came does not hand its turn on
        val late = opened()
        late.update("a", known = false, focus = false, nowMs = 0)
        assertNull(late.update("b", known = true, focus = false, nowMs = 1_000))
        tags.onOpen()
        assertEquals(4_000L, tags.update("b", known = true, focus = false, nowMs = 9_000))
        assertTrue(tags.shown)
    }

    @Test
    fun focusNeverShowsThem_norDoesLeavingIt() {
        val straight = opened()
        assertNull(straight.update("a", known = true, focus = true, nowMs = 0))
        assertFalse(straight.shown)
        assertNull(straight.update("a", known = true, focus = false, nowMs = 500))
        assertFalse(straight.shown)
        val entered = opened()
        entered.update("a", known = true, focus = false, nowMs = 0)
        assertNull(entered.update("a", known = true, focus = true, nowMs = 1_000))
        assertFalse(entered.shown)
        assertNull(entered.update("a", known = true, focus = false, nowMs = 1_500))
        assertFalse(entered.shown)
    }

    @Test
    fun theCoversMenu_saysHowItPlays_otherMenusTheFile() {
        val track = Track(
            id = MediaId(MediaId.PROVIDER_SUBSONIC, "1"), title = "Song", artist = "Artist", artistId = null, album = "Album",
            albumId = null, coverArt = null, durationSec = 100, trackNumber = 1, year = null, genre = null, userRating = null,
            audioFormat = AudioFormat(codec = "flac", bitDepth = 24, sampleRateHz = 96_000),
        )
        var playing by mutableStateOf<PlayingFormat?>(PlayingFormat(listOf("Opus 192"), "FLAC", spatialized = true))
        rule.setContent {
            YoinTheme {
                TrackMenuSheetBody(track = track, coverUrl = null, groups = emptyList(), onRowClick = {}, bottomPadding = 0.dp, playing = playing)
            }
        }
        rule.onNodeWithContentDescription("Audio format Opus 192 Spatial, transcoded from FLAC").assertIsDisplayed()
        playing = null
        rule.onNodeWithContentDescription("Audio format FLAC 24/96").assertIsDisplayed()
    }
}
