package com.gpo.yoin.ui.home

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.gpo.yoin.data.highlight.LyricHighlightSelector
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The wide lyric card (YOI-53 item 3, option A) reads as one to TalkBack: the lyric, the song and its artist. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w841dp-h701dp")
class LyricBackdropCardTest {

    @get:Rule
    val rule = createComposeRule()

    private val card = HomeLyricHighlight(
        songId = MediaId.subsonic("s1"),
        title = "Paper Lanterns",
        artist = "Mira Hale",
        album = "",
        albumId = null,
        coverKey = "cover-1",
        durationMs = 200_000L,
        text = "Hold the night a little longer,\nthe morning can wait",
        startMs = 30_000L,
        kind = LyricHighlightSelector.Bucket.HEAVY,
    )

    @Test
    fun should_readTheLyricSongAndArtist_asOneTapTarget_atTwoUnits() = assertReadsAsOne(units = 2)

    @Test
    fun should_readTheLyricSongAndArtist_asOneTapTarget_atOneUnit() = assertReadsAsOne(units = 1)

    private fun assertReadsAsOne(units: Int) {
        var played = 0
        rule.setContent {
            CompositionLocalProvider(LocalMotionProfile provides MotionProfile.Full) {
                YoinTheme {
                    LyricBackdropCard(
                        card = card,
                        units = units,
                        // A cover that never loads still draws the backdrop and its wash.
                        coverArtUrl = "file:///missing-cover.png",
                        extractBackdropColors = false,
                        onPlay = { played++ },
                        modifier = Modifier.width(382.dp).height(314.dp),
                    )
                }
            }
        }
        val node = rule.onNode(hasClickAction())
        node.assertTextContains(card.text)
        node.assertTextContains(card.title)
        node.assertTextContains(card.artist)
        // The cover is decoration: the title isn't read a second time as its description.
        rule.onAllNodesWithContentDescription(card.title, useUnmergedTree = true).assertCountEquals(0)
        node.performClick()
        assertEquals(1, played)
    }

    @Test
    fun should_readChineseWordsAsWritten_withoutTheLineJoiners() {
        val zh = card.copy(text = "下雨的时候 我们都不说话\n只是把伞往你那边多偏一点", title = "掌聲落下", artist = "苏打绿")
        rule.setContent {
            CompositionLocalProvider(LocalMotionProfile provides MotionProfile.Full) {
                YoinTheme {
                    LyricBackdropCard(
                        card = zh,
                        units = 2,
                        coverArtUrl = null,
                        extractBackdropColors = false,
                        onPlay = {},
                        modifier = Modifier.width(382.dp).height(314.dp),
                    )
                }
            }
        }
        val node = rule.onNode(hasClickAction())
        node.assertTextContains(zh.text)
        node.assertTextContains(zh.title)
        node.assertTextContains(zh.artist)
        rule.onAllNodesWithText("\u2060", substring = true, useUnmergedTree = true).assertCountEquals(0)
    }
}
