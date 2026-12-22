package com.gpo.yoin.ui.nowplaying

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.gpo.yoin.data.local.SongAboutEntry
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.source.spotify.EXTRA_SPOTIFY_URI_TYPE
import com.gpo.yoin.data.source.spotify.isSpotifyNonSong
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** About's 「Genius ↗」 (YOI-154): a search link at the end of the 关于 paragraph, and nowhere else. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w400dp-h800dp")
class AboutGeniusLinkTest {

    @get:Rule
    val rule = createComposeRule()

    private val opened = mutableListOf<String>()
    private val url = "https://genius.com/search?q=Harbour%20Lights%20Night%20QA%20Band"

    private fun entry(kind: String, key: String, title: String?, answer: String) = SongAboutEntry(
        titleKey = "harbour lights",
        artistKey = "night qa band",
        albumKey = "tide",
        titleDisplay = "Harbour Lights",
        artistDisplay = "Night QA Band",
        albumDisplay = "Tide",
        kind = kind,
        entryKey = key,
        promptText = if (kind == SongAboutEntry.KIND_CANONICAL) null else title,
        titleText = title,
        answerText = answer,
        createdAt = 1L,
        updatedAt = 1L,
    )

    private val review = entry(SongAboutEntry.KIND_CANONICAL, SongAboutEntry.CANON_REVIEW, null, "A song for the last bus.")
    private val ask = entry(SongAboutEntry.KIND_ASK, "who sampled it", "Samples", "Nobody sampled it yet.")

    private fun setPane(state: AboutUiState, geniusUrl: String? = url) {
        val handler = object : UriHandler {
            override fun openUri(uri: String) {
                opened += uri
            }
        }
        rule.setContent {
            CompositionLocalProvider(LocalUriHandler provides handler) {
                AboutFullscreenPane(aboutUiState = state, onRetryCanonical = {}, geniusUrl = geniusUrl)
            }
        }
    }

    @Test
    fun should_openGeniusSearch_when_theLinkUnderAboutIsTapped() {
        setPane(AboutUiState.Ready(listOf(review, ask)))

        rule.onNodeWithText("Genius ↗").assertIsDisplayed().performClick()

        assertEquals(listOf(url), opened)
        // One link, under the 关于 paragraph only (not under the answers).
        assertEquals(1, rule.onAllNodesWithTag(AboutGeniusTag).fetchSemanticsNodes().size)
    }

    @Test
    fun should_hideTheLink_when_aboutHasNoReviewParagraph() {
        setPane(AboutUiState.Ready(listOf(ask)))

        rule.onNodeWithText("Nobody sampled it yet.").assertIsDisplayed()
        rule.onNodeWithTag(AboutGeniusTag).assertDoesNotExist()
    }

    @Test
    fun should_hideTheLink_when_aboutIsNotWritten() {
        setPane(AboutUiState.OnRequest)

        rule.onNodeWithTag(AboutGenerateTag).assertIsDisplayed()
        rule.onNodeWithTag(AboutGeniusTag).assertDoesNotExist()
    }

    @Test
    fun should_hideTheLink_when_thereIsNoUrl() {
        setPane(AboutUiState.Ready(listOf(review)), geniusUrl = null)

        rule.onNodeWithText("A song for the last bus.").assertIsDisplayed()
        rule.onNodeWithTag(AboutGeniusTag).assertDoesNotExist()
    }

    @Test
    fun should_searchTitleAndFirstArtist_when_buildingTheUrl() {
        assertEquals(
            "https://genius.com/search?q=Harbour%20Lights%20Night%20QA%20Band",
            geniusSearchUrl("Harbour Lights", "Night QA Band"),
        )
        assertEquals(
            "https://genius.com/search?q=Karma%20Police%20Radiohead",
            geniusSearchUrl("Karma Police (Remastered)", "Radiohead feat. Someone"),
        )
        assertEquals("https://genius.com/search?q=%E6%99%B4%E5%A4%A9%20%E5%91%A8%E6%9D%B0%E4%BC%A6", geniusSearchUrl("晴天", "周杰伦"))
        assertEquals("https://genius.com/search?q=A%26B%2BC", geniusSearchUrl("A&B+C", null))
        assertEquals("https://genius.com/search?q=%28Intro%29", geniusSearchUrl("(Intro)", " "))
        assertNull(geniusSearchUrl("  ", "Radiohead"))
    }

    @Test
    fun should_tellEpisodesFromSongs_when_spotifyReportsTheKind() {
        fun track(type: String?) = Track(
            id = MediaId.spotify("abc"),
            title = "t", artist = "a", artistId = null, album = null, albumId = null, coverArt = null,
            durationSec = null, trackNumber = null, year = null, genre = null, userRating = null,
            extras = type?.let { mapOf(EXTRA_SPOTIFY_URI_TYPE to it) }.orEmpty(),
        )
        assertFalse(isSpotifyNonSong(track(null)))
        assertFalse(isSpotifyNonSong(track("track")))
        assertFalse(isSpotifyNonSong(track("local")))
        assertTrue(isSpotifyNonSong(track("episode")))
    }
}
