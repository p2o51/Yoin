package com.gpo.yoin.ui.library

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.ui.addpanel.AddPanelHost
import com.gpo.yoin.ui.theme.YoinTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** YOI-162: Library's one 新建 makes a playlist or a Blend; without Labs' Blend it is New playlist, as before. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w412dp-h915dp")
class LibraryNewSheetTest {

    @get:Rule
    val rule = createComposeRule()

    private var tab by mutableStateOf(LibraryTab.Playlists)
    private val madePlaylists = mutableListOf<String>()
    private val madeBlends = mutableListOf<String>()

    @Test
    fun should_offerNoChoice_when_labsIsOff() {
        show(blends = false)
        button("New").assertDoesNotExist()
        button("New playlist").performClick()
        settle()

        assertEquals(0, choicesOffered())
        rule.onNode(hasSetTextAction() and inPanel).performTextInput("Night")
        create()

        assertEquals(listOf("Night"), madePlaylists)
    }

    @Test
    fun should_keepTheName_when_theKindChanges() {
        show(blends = true)
        button("New playlist").assertDoesNotExist()
        button("New").performClick()
        settle()
        choice("Playlist").assertIsOn()
        rule.onNode(hasSetTextAction() and inPanel).performTextInput("Night")

        choice("Blend").performClick()
        settle()

        choice("Blend").assertIsOn()
        choice("Playlist").assertIsOff()
        rule.onNode(hasSetTextAction() and inPanel).assertTextContains("Night")
        create()
        assertEquals(listOf("Night"), madeBlends)
        assertEquals(emptyList<String>(), madePlaylists)
    }

    @Test
    fun should_startOnBlend_when_openedFromTheBlendsView() {
        tab = LibraryTab.Blends
        show(blends = true)
        button("New").performClick()
        settle()

        choice("Blend").assertIsOn()
    }

    @Test
    fun should_makeOnlyBlends_when_theServiceTakesNoPlaylists() {
        show(blends = true, canCreatePlaylists = false)
        button("New").performClick()
        settle()

        assertEquals(0, choicesOffered())
        rule.onNode(hasSetTextAction() and inPanel).performTextInput("Mix")
        create()
        assertEquals(listOf("Mix"), madeBlends)
    }

    private val inPanel = hasAnyAncestor(SemanticsMatcher.keyIsDefined(SemanticsProperties.PaneTitle))

    private fun choicesOffered(): Int = rule.onAllNodes(isToggleable() and inPanel).fetchSemanticsNodes().size

    private fun button(name: String) = rule.onNode(hasContentDescription(name) and hasClickAction())

    private fun choice(label: String) = rule.onNode(hasText(label) and isToggleable() and inPanel)

    private fun create() {
        rule.onNode(hasContentDescription("Create") and hasClickAction() and inPanel).performClick()
        settle()
    }

    private fun settle() {
        rule.mainClock.advanceTimeBy(2_000)
        rule.waitForIdle()
    }

    private fun show(blends: Boolean, canCreatePlaylists: Boolean = true) {
        val playlists = listOf(Playlist(MediaId.subsonic("p"), "One", "me", null, null, null))
        rule.setContent {
            YoinTheme {
                AddPanelHost {
                    LibraryContent(
                        uiState = LibraryUiState.Content(
                            selectedTab = tab,
                            artists = emptyList(),
                            albums = emptyList(),
                            songs = emptyList(),
                            playlists = playlists,
                            favorites = null,
                            searchQuery = "",
                            searchResults = null,
                            isSearching = false,
                            blends = if (blends) emptyList() else null,
                            canCreatePlaylists = canCreatePlaylists,
                        ),
                        onTabSelected = { tab = it },
                        onSearchQueryChanged = {},
                        onClearSearch = {},
                        onNavigateToSettings = {},
                        onArtistClick = {},
                        onAlbumClick = {},
                        onPlaylistClick = {},
                        onSongClick = {},
                        onRetry = {},
                        coverArtUrlBuilder = null,
                        onCreatePlaylist = { madePlaylists += it },
                        blend = if (blends) {
                            LibraryBlendSlot(
                                chip = LibraryBlendChip(tab == LibraryTab.Blends) { tab = if (it) LibraryTab.Blends else LibraryTab.All },
                                onCreate = { madeBlends += it },
                            )
                        } else {
                            null
                        },
                    )
                }
            }
        }
        settle()
    }
}
