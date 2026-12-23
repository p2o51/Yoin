package com.gpo.yoin.ui.home

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.test.swipeLeft
import com.gpo.yoin.data.highlight.LyricHighlightSelector
import com.gpo.yoin.data.local.ActivityActionType
import com.gpo.yoin.data.local.ActivityEntityType
import com.gpo.yoin.data.local.ActivityEvent
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.testutil.testTrack
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.home.edit.HomeEditController
import com.gpo.yoin.ui.home.edit.rememberStandaloneHomeEditController
import com.gpo.yoin.ui.library.LibraryEntityMenuTarget
import com.gpo.yoin.ui.memories.MemoryEntityType
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * What a long press on Home gives (YOI-163), in the real feed: a card its item's menu, a title or an empty space
 * edit mode, and in edit mode a card its drag. AdaptiveReduced, so nothing sways and the page goes idle.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w400dp-h2600dp")
class HomeCardMenuTest {

    @get:Rule
    val rule = createComposeRule()

    private lateinit var controller: HomeEditController
    private val menus = mutableListOf<HomeCardMenu>()
    private var clicks = 0

    private fun setHome(withMenus: Boolean = true) {
        val layout = HomeLayout.Default.let { base -> base.copy(sections = base.sections.map { it.copy(enabled = true) }) }
        rule.setContent {
            CompositionLocalProvider(
                LocalMotionProfile provides MotionProfile.AdaptiveReduced,
                LocalHomeCardMenu provides { menu: HomeCardMenu -> menus += menu; Unit }.takeIf { withMenus },
            ) {
                YoinTheme {
                    controller = rememberStandaloneHomeEditController(layout)
                    HomeEditorialContent(
                        activities = Activities,
                        widgetGrid = Grid,
                        recentlyAddedTracks = listOf(testTrack(id = MediaId.spotify("t9"), title = "Pharmacist")),
                        playlists = listOf(
                            Playlist(MediaId.spotify("p2"), "Night Drive", "Mira", null, songCount = 12, durationSec = null),
                        ),
                        otherProfileItems = emptyList(),
                        lyricHighlights = Lyrics,
                        lyricHighlightAvailable = true,
                        sections = layout.sections,
                        editController = controller,
                        onNavigateToSettings = {},
                        onNavigateToMemories = {},
                        onAlbumClick = { _, _ -> clicks++ },
                        onArtistClick = { clicks++ },
                        onPlaylistClick = { clicks++ },
                        onSongClick = { clicks++ },
                        onLyricHighlightPlay = { clicks++ },
                        buildCoverArtUrl = { "" },
                    )
                }
            }
        }
        rule.waitForIdle()
    }

    /** The clickable card that names [text]. */
    private fun card(text: String): SemanticsNodeInteraction = rule.onNode(
        hasClickAction() and hasAnyDescendant(hasText(text) or hasContentDescription(text)),
        useUnmergedTree = true,
    )

    private fun hold(text: String): HomeCardMenu? {
        menus.clear()
        card(text).performTouchInput { longClick(Offset(centerX, centerY)) }
        rule.waitForIdle()
        assertTrue("one menu at most", menus.size <= 1)
        return menus.singleOrNull()
    }

    @Test
    fun should_openEachCardsMenu_andNeitherTapNorEdit_when_held() {
        setHome()

        val album = hold(HeroAlbum) as HomeCardMenu.Entity
        assertEquals(MediaId.spotify("a1"), (album.target as LibraryEntityMenuTarget.AlbumTarget).album.id)
        assertEquals("Muse", (album.target as LibraryEntityMenuTarget.AlbumTarget).album.artist)
        assertNull(album.hides)
        assertNull(album.goToAlbum)

        val artist = hold(ActivityArtist) as HomeCardMenu.Entity
        assertEquals(MediaId.spotify("ar1"), (artist.target as LibraryEntityMenuTarget.ArtistTarget).artist.id)

        val jumpBackIn = hold(GridAlbum) as HomeCardMenu.Entity
        assertEquals(Grid[0], jumpBackIn.hides)
        assertNull(jumpBackIn.goToAlbum)

        val memory = hold(MemoryAlbum) as HomeCardMenu.Entity
        assertEquals(Grid[1], memory.hides)
        assertEquals(MediaId.spotify("m1"), memory.goToAlbum)

        val playlist = hold("Night Drive") as HomeCardMenu.Entity
        assertEquals(MediaId.spotify("p2"), (playlist.target as LibraryEntityMenuTarget.PlaylistTarget).playlist.id)
        assertNull(playlist.hides)

        val track = hold("Pharmacist") as HomeCardMenu.Song
        assertEquals(MediaId.spotify("t9"), track.track.id)
        assertNull(track.lyric)

        val lyric = hold(Lyrics[0].text) as HomeCardMenu.Song
        assertEquals(Lyrics[0], lyric.lyric)
        assertEquals(Lyrics[0].songId, lyric.track.id)

        assertEquals(0, clicks)
        assertFalse(controller.isEditing)
    }

    @Test
    fun should_stillOpenTheCard_when_tapped() {
        setHome()
        card(GridAlbum).performTouchInput { click() }
        card(MemoryAlbum).performTouchInput { click() }
        card(Lyrics[0].text).performTouchInput { click() }
        rule.waitForIdle()
        assertEquals(3, clicks)
        assertTrue(menus.isEmpty())
    }

    @Test
    fun should_swipeTheLyricCards_notOpenAMenu_when_draggedSideways() {
        setHome()
        val left = card(Lyrics[0].text).fetchSemanticsNode().boundsInRoot.left
        card(Lyrics[0].text).performTouchInput { swipeLeft() }
        rule.waitForIdle()
        assertTrue(card(Lyrics[0].text).fetchSemanticsNode().boundsInRoot.left < left)
        assertTrue(menus.isEmpty())
        assertEquals(0, clicks)
        assertFalse(controller.isEditing)
    }

    @Test
    fun should_editHome_when_aTitleIsHeld() {
        setHome()
        rule.onNodeWithText("Jump Back In", useUnmergedTree = true).performTouchInput { longClick() }
        rule.waitForIdle()
        assertTrue(controller.isEditing)
        assertTrue(menus.isEmpty())
    }

    @Test
    fun should_editHome_when_theSpaceBesideATitleIsHeld() {
        setHome()
        // Right of the title's words, still above the cards.
        rule.onNodeWithText("Jump Back In", useUnmergedTree = true).performTouchInput { longClick(Offset(right + 80f, centerY)) }
        rule.waitForIdle()
        assertTrue(controller.isEditing)
        assertTrue(menus.isEmpty())
    }

    @Test
    fun should_liftTheBlock_notOpenAMenu_when_aCardIsHeldInEditMode() {
        setHome()
        rule.runOnIdle { controller.enter(null, lifted = false) }
        rule.waitForIdle()
        assertNull(hold(GridAlbum))
        assertNull(hold(HeroAlbum))
        assertTrue(controller.isEditing)
        assertEquals(0, clicks)
    }

    @Test
    fun should_editHome_when_aCardIsHeldAndNothingShowsMenus() {
        setHome(withMenus = false)
        card(GridAlbum).performTouchInput { longClick() }
        rule.waitForIdle()
        assertTrue(controller.isEditing)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun should_openTheCardsMenu_when_rightClicked() {
        setHome()
        card(GridAlbum).performMouseInput { rightClick() }
        rule.waitForIdle()
        assertEquals(Grid[0], menus.single().hides)
        assertFalse(controller.isEditing)
    }

    @Test
    fun should_offerTalkBackTheMenuAndEditHome_onEveryCard() {
        setHome()
        for (text in listOf(HeroAlbum, ActivityArtist, GridAlbum, MemoryAlbum, "Night Drive", "Pharmacist", Lyrics[0].text)) {
            // On the node TalkBack focuses: the one with the click.
            val node = card(text).fetchSemanticsNode()
            assertEquals(text, "More options", node.config.getOrNull(SemanticsActions.OnLongClick)?.label)
            assertNotNull(text, node.editAction())
        }

        rule.runOnIdle { card(MemoryAlbum).fetchSemanticsNode().config[SemanticsActions.OnLongClick].action!!.invoke() }
        rule.waitForIdle()
        assertEquals(Grid[1], menus.single().hides)
        assertFalse(controller.isEditing)

        val edit = card(MemoryAlbum).fetchSemanticsNode().editAction()!!
        rule.runOnIdle { edit.action() }
        rule.waitForIdle()
        assertTrue(controller.isEditing)
        // Editing, the cards offer neither.
        rule.onNode(
            SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick) and hasAnyDescendant(hasText(MemoryAlbum)),
            useUnmergedTree = true,
        ).assertDoesNotExist()
    }

    private fun SemanticsNode.editAction() =
        config.getOrNull(SemanticsActions.CustomActions)?.singleOrNull { it.label == "Edit Home" }

    private companion object {
        const val HeroAlbum = "Black Holes and Revelations"
        const val ActivityArtist = "Mira Hale"
        const val GridAlbum = "Blue Rev"
        const val MemoryAlbum = "Melodrama"

        fun activity(id: Int, type: ActivityEntityType, entityId: String, title: String, subtitle: String) = ActivityEvent(
            id = id.toLong(),
            entityType = type.name,
            actionType = ActivityActionType.PLAYED.name,
            entityId = entityId,
            title = title,
            subtitle = subtitle,
            coverArtId = null,
            timestamp = System.currentTimeMillis() - 3_600_000L * id,
            provider = MediaId.PROVIDER_SPOTIFY,
        )

        val Activities = listOf(
            activity(1, ActivityEntityType.ALBUM, "a1", HeroAlbum, "Muse"),
            activity(2, ActivityEntityType.ARTIST, "ar1", ActivityArtist, "Artist"),
        )

        val Grid = listOf(
            HomeWidgetCard(
                stableId = "grid-album:spotify:g1",
                entityType = MemoryEntityType.ALBUM,
                title = GridAlbum,
                subtitle = "Alvvays",
                coverArtUrl = null,
                target = HomeWidgetTarget.AlbumDetail("spotify:g1"),
            ),
            HomeWidgetCard(
                stableId = "${MEMORY_CARD_PREFIX}spotify:m1",
                entityType = MemoryEntityType.ALBUM,
                title = MemoryAlbum,
                subtitle = "Lorde",
                coverArtUrl = null,
                ratingText = "8.6",
                expanded = true,
                target = HomeWidgetTarget.MemoryFocus(7L, MediaId.spotify("m1")),
            ),
        )

        val Lyrics = (1..2).map { n ->
            HomeLyricHighlight(
                songId = MediaId.spotify("l$n"),
                title = "Song $n",
                artist = "Singer $n",
                album = "",
                albumId = null,
                coverKey = null,
                durationMs = 200_000L,
                text = "Lyric line number $n",
                startMs = 30_000L,
                kind = LyricHighlightSelector.Bucket.HEAVY,
            )
        }
    }
}
