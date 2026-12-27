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
import com.gpo.yoin.shared.nowplaying.YoinAboutLink
import com.gpo.yoin.shared.nowplaying.YoinAboutLinks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** About's 「Genius ↗ Wikipedia ↗ WhoSampled ↗」 (YOI-154, YOI-169): search links at the end of the 关于 paragraph, and nowhere else. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w400dp-h800dp")
class AboutLinksTest {

    @get:Rule
    val rule = createComposeRule()

    private val opened = mutableListOf<String>()
    private val links = YoinAboutLinks.forSong("Harbour Lights", "Night QA Band", "en")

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

    private fun setPane(state: AboutUiState, links: List<YoinAboutLink> = this.links) {
        val handler = object : UriHandler {
            override fun openUri(uri: String) {
                opened += uri
            }
        }
        rule.setContent {
            CompositionLocalProvider(LocalUriHandler provides handler) {
                AboutFullscreenPane(aboutUiState = state, onRetryCanonical = {}, links = links)
            }
        }
    }

    @Test
    fun should_openEachSitesSearch_when_itsLinkUnderAboutIsTapped() {
        setPane(AboutUiState.Ready(listOf(review, ask)))

        for (name in listOf("Genius ↗", "Wikipedia ↗", "WhoSampled ↗")) rule.onNodeWithText(name).assertIsDisplayed().performClick()

        assertEquals(
            listOf(
                "https://genius.com/search?q=Harbour%20Lights%20Night%20QA%20Band",
                "https://en.wikipedia.org/w/index.php?search=Harbour%20Lights%20Night%20QA%20Band",
                "https://www.whosampled.com/search/?q=Harbour%20Lights%20Night%20QA%20Band",
            ),
            opened,
        )
        // One row, under the 关于 paragraph only (not under the answers).
        val tops = links.map { rule.onAllNodesWithTag(aboutLinkTag(it.id)).fetchSemanticsNodes().single().boundsInRoot.top }
        assertEquals(1, tops.toSet().size)
    }

    @Test
    fun should_hideTheLink_when_aboutHasNoReviewParagraph() {
        setPane(AboutUiState.Ready(listOf(ask)))

        rule.onNodeWithText("Nobody sampled it yet.").assertIsDisplayed()
        rule.onNodeWithTag(aboutLinkTag(YoinAboutLinks.GENIUS)).assertDoesNotExist()
    }

    @Test
    fun should_hideTheLink_when_aboutIsNotWritten() {
        setPane(AboutUiState.OnRequest)

        rule.onNodeWithTag(AboutGenerateTag).assertIsDisplayed()
        rule.onNodeWithTag(aboutLinkTag(YoinAboutLinks.GENIUS)).assertDoesNotExist()
    }

    @Test
    fun should_hideTheLink_when_thereIsNoUrl() {
        setPane(AboutUiState.Ready(listOf(review)), links = emptyList())

        rule.onNodeWithText("A song for the last bus.").assertIsDisplayed()
        rule.onNodeWithTag(aboutLinkTag(YoinAboutLinks.GENIUS)).assertDoesNotExist()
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
