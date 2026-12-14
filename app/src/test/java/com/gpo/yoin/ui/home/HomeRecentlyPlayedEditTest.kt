package com.gpo.yoin.ui.home

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import com.gpo.yoin.data.local.ActivityActionType
import com.gpo.yoin.data.local.ActivityEntityType
import com.gpo.yoin.data.local.ActivityEvent
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.home.edit.HomeEditController
import com.gpo.yoin.ui.home.edit.homeEditPlaceholderText
import com.gpo.yoin.ui.home.edit.rememberStandaloneHomeEditController
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * YOI-53 item 6: Recently Played in Home's edit mode shows the account's recent plays, as it does at rest. The
 * shelf leaves out the albums Activities pictures as album cards, counted to the bento the width seats: on a phone
 * (8 entries at most) it once dropped every album among the widest bento's 20, so a listener whose recent plays
 * were all a little further down Activities saw an empty shelf — hidden at rest, "Nothing played lately" in edit
 * mode — while the same feed on a foldable still had covers.
 */
@RunWith(RobolectricTestRunner::class)
class HomeRecentlyPlayedEditTest {

    @get:Rule
    val rule = createComposeRule()

    private lateinit var controller: HomeEditController

    // Twelve albums played (a0 newest): a phone's bento seats the first 8, the widest one all of them.
    private val activities = List(12) { i ->
        ActivityEvent(
            id = i + 1L,
            entityType = ActivityEntityType.ALBUM.name,
            actionType = ActivityActionType.PLAYED.name,
            entityId = "a$i",
            title = "Activity a$i",
            subtitle = "Artist",
            coverArtId = null,
            albumId = "a$i",
            timestamp = 1_800_000_000_000L - i * 60_000L,
        )
    }

    // The provider's recent plays: two only Activities' widest bento reaches, two it has never seen.
    private val recentlyPlayed = listOf("a10", "a11", "x1", "x2").map(::album)

    @Config(qualifiers = "w400dp-h2400dp")
    @Test
    fun should_showRecentPlays_inPhoneEditMode() {
        setHome(widthDp = 400, heightDp = 2400)
        edit()
        assertNoPlaceholder()
        // A phone's bento stops at 8 entries: a10 and a11 aren't on it, so the shelf keeps them.
        listOf("a10", "a11", "x1", "x2").forEach(::assertShown)
    }

    @Config(qualifiers = "w1280dp-h2400dp")
    @Test
    fun should_showRecentPlays_inTwoColumnEditMode() {
        setHome(widthDp = 1280, heightDp = 2400)
        edit()
        assertNoPlaceholder()
        // The widest bento can picture a10 and a11 as album cards: the shelf leaves them to Activities.
        listOf("x1", "x2").forEach(::assertShown)
        listOf("a10", "a11").forEach(::assertNotShown)
    }

    @Test
    fun should_countToTheBentoTheWidthSeats() {
        assertEquals(8, homeActivityBentoEntries(unitsRecipe = false))
        assertEquals(ActivityBentoUnitsXlEntries, homeActivityBentoEntries(unitsRecipe = true))
        val phone = recentlyPlayed.notShownIn(activities, homeActivityBentoEntries(unitsRecipe = false))
        assertEquals(listOf("a10", "a11", "x1", "x2"), phone.map { it.id.rawId })
        val wide = recentlyPlayed.notShownIn(activities, homeActivityBentoEntries(unitsRecipe = true))
        assertEquals(listOf("x1", "x2"), wide.map { it.id.rawId })
        // Every recent play pictured on a phone's bento: the shelf is empty, as before.
        assertTrue(listOf("a0", "a7").map(::album).notShownIn(activities, 8).isEmpty())
    }

    @Test
    fun should_keepTheSpotifyHistorysTail_onAPhone() {
        // Spotify builds both from one /me/player/recently-played read: Activities an album and an artist entry
        // per play (SpotifyMusicSource / PlaybackActivityRepository), Recently Played its distinct albums
        // (SpotifyLibraryFacade). Ten albums of listening are 20 entries: the widest bento's window holds every
        // one of them, which is what emptied 51's phone (0.6.5).
        val history = (0 until 10).flatMap { i ->
            listOf(event(ActivityEntityType.ALBUM, "s$i", i * 2), event(ActivityEntityType.ARTIST, "ar$i", i * 2 + 1))
        }
        val played = (0 until 10).map { album("s$it") }
        assertTrue(played.notShownIn(history, homeActivityBentoEntries(unitsRecipe = true)).isEmpty())
        // A phone's bento (8 entries: four albums, four artists) leaves the other six to the shelf.
        assertEquals(
            (4 until 10).map { "s$it" },
            played.notShownIn(history, homeActivityBentoEntries(unitsRecipe = false)).map { it.id.rawId },
        )
    }

    private fun event(type: ActivityEntityType, id: String, age: Int) = ActivityEvent(
        id = age + 100L,
        entityType = type.name,
        actionType = ActivityActionType.PLAYED.name,
        entityId = id,
        title = "Activity $id",
        subtitle = "Artist",
        coverArtId = null,
        albumId = id.takeIf { type == ActivityEntityType.ALBUM },
        timestamp = 1_800_000_000_000L - age * 60_000L,
    )

    private fun setHome(widthDp: Int, heightDp: Int) {
        rule.setContent {
            CompositionLocalProvider(LocalMotionProfile provides MotionProfile.AdaptiveReduced) {
                YoinTheme {
                    ProvidePreviewWindow(widthDp = widthDp, heightDp = heightDp) {
                        controller = rememberStandaloneHomeEditController(HomeLayout.Default)
                        HomeEditorialContent(
                            activities = activities,
                            recentlyPlayed = recentlyPlayed,
                            editController = controller,
                            onNavigateToSettings = {},
                            onNavigateToMemories = {},
                            onAlbumClick = { _, _ -> },
                            onArtistClick = {},
                            onPlaylistClick = {},
                            onSongClick = {},
                            buildCoverArtUrl = { "" },
                        )
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    private fun edit() {
        rule.runOnIdle { controller.enter(null, lifted = false) }
        rule.waitForIdle()
        assertTrue(controller.isEditing)
    }

    private fun assertNoPlaceholder() {
        val empty = rule.onAllNodesWithText(homeEditPlaceholderText(HomeSection.RecentlyPlayed), useUnmergedTree = true)
            .fetchSemanticsNodes()
        assertTrue("Recently Played shows its empty placeholder in edit mode", empty.isEmpty())
        assertTrue(
            rule.onAllNodesWithText("Recently Played", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty(),
        )
    }

    private fun assertShown(rawId: String) = assertTrue(
        "Album $rawId missing from Recently Played",
        rule.onAllNodesWithText("Album $rawId", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty(),
    )

    private fun assertNotShown(rawId: String) = assertTrue(
        "Album $rawId should be left to Activities",
        rule.onAllNodesWithText("Album $rawId", useUnmergedTree = true).fetchSemanticsNodes().isEmpty(),
    )

    private fun album(rawId: String) = Album(
        id = MediaId.subsonic(rawId),
        name = "Album $rawId",
        artist = "Artist",
        artistId = null,
        coverArt = null,
        songCount = 10,
        durationSec = null,
        year = 2024,
        genre = null,
    )
}
