package com.gpo.yoin.ui.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.gpo.yoin.AppContainer
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.ui.detail.TrackMenuHost
import com.gpo.yoin.ui.library.LibraryPinStore
import com.gpo.yoin.ui.memories.MemoryEntityType
import com.gpo.yoin.ui.theme.YoinTheme
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The menu a Home card opens, in its sheet: Home's own rows do what the card did before (YOI-163). */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w412dp-h915dp")
class HomeCardMenuHostTest {

    @get:Rule
    val rule = createComposeRule()

    private val container: AppContainer = mockk(relaxed = true) {
        every { blendLabsStore.enabled } returns MutableStateFlow(false)
        coEvery { repository.webUrl(any(), any()) } returns null
        every { libraryPinStore } returns LibraryPinStore.InMemory()
        every { profileManager.activeProfileId } returns MutableStateFlow("p1")
    }
    private val hidden = mutableListOf<Pair<HomeWidgetCard, JbiHideSpan>>()
    private val albums = mutableListOf<String>()
    private lateinit var open: (HomeCardMenu) -> Unit

    private fun setHost() {
        val host = TrackMenuHost(
            container = container,
            trackFor = { null },
            onMessage = {},
            onAddToPlaylist = null,
            onGoToAlbum = { albums += it },
        )
        rule.setContent {
            YoinTheme {
                HomeCardMenuHost(
                    host = host,
                    onHide = { card, span -> hidden += card to span },
                    onAnotherLyric = null,
                    lyricCoverUrl = { null },
                ) {
                    open = requireNotNull(LocalHomeCardMenu.current)
                    Box(Modifier.fillMaxSize())
                }
            }
        }
        rule.waitForIdle()
    }

    private fun card(target: HomeWidgetTarget) = HomeWidgetCard(
        stableId = "grid",
        entityType = MemoryEntityType.ALBUM,
        title = "Blue Rev",
        subtitle = "Alvvays",
        coverArtUrl = null,
        target = target,
    )

    @Test
    fun should_hideTheCardOnce_when_theSheetHasGoneDown() {
        setHost()
        val card = card(HomeWidgetTarget.AlbumDetail("spotify:g1"))
        rule.runOnIdle { open(card.cardMenu()!!) }
        rule.onNodeWithText("Blue Rev").assertExists()
        // Not a memory: the card's own tap opens the album.
        rule.onNodeWithText("Go to album").assertDoesNotExist()

        rule.mainClock.autoAdvance = false
        rule.onNodeWithText("Hide for a week").performClick()
        rule.mainClock.advanceTimeByFrame()
        // The sheet is still up: the card waits, so it is in sight as it leaves.
        assertTrue(hidden.isEmpty())
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()

        rule.onNodeWithText("Hide for a week").assertDoesNotExist()
        assertEquals(listOf(card to JbiHideSpan.OneWeek), hidden)
    }

    @Test
    fun should_openTheAlbum_when_aMemorysFirstRowIsTapped() {
        setHost()
        rule.runOnIdle { open(card(HomeWidgetTarget.MemoryFocus(1L, MediaId.spotify("m1"))).cardMenu()!!) }
        rule.onNodeWithText("Hide for 3 days").assertExists()
        rule.onNodeWithText("Go to album").performClick()
        rule.waitForIdle()
        assertEquals(listOf("spotify:m1"), albums)
        assertTrue(hidden.isEmpty())
    }
}
