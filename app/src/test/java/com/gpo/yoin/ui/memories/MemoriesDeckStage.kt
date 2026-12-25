package com.gpo.yoin.ui.memories

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.experience.MemoriesSessionState
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.experience.rememberRevealState
import com.gpo.yoin.ui.memories.award.MemoriesAwardLifecycle
import com.gpo.yoin.ui.memories.showcase.MemoriesDiaryHost
import com.gpo.yoin.ui.memories.showcase.MemoriesShowcaseFixtures
import com.gpo.yoin.ui.memories.showcase.MemoryPaletteSamples
import com.gpo.yoin.ui.memories.showcase.memoriesGestures
import com.gpo.yoin.ui.memories.showcase.rememberMemoriesDiaryState
import com.gpo.yoin.ui.memories.showcase.rememberMemoriesGestureRouter
import com.gpo.yoin.ui.memories.showcase.rememberMemoryTitleEditor
import com.gpo.yoin.ui.navigation.back.rememberMemoriesDismissRules
import com.gpo.yoin.ui.nowplaying.StageBackPreview
import com.gpo.yoin.ui.theme.YoinTheme

/** The Memories deck over fixture decks, with no view model: the test turns the decks and watches the covers. */
internal class MemoriesDeckStage(private val widthDp: Int, private val heightDp: Int, rated: Boolean = false) {
    private val decks = List(3) { deck -> List(2) { card -> memory(deck, card, rated) } }

    var content by mutableStateOf(MemoriesUiState.Content(memories = decks[0], deckRevision = 1))
    private var page by mutableStateOf(1)

    /** What the deck asked for past its ends; the test answers with [turn]. */
    val asked = mutableListOf<MemoryDeckDirection>()
    val awards = MemoriesAwardLifecycle()

    /** The albums opened from the cards. */
    val opened = mutableListOf<String>()

    /** Every place a memory's cover is drawn in: its card and, with the diary open, the bar. */
    private val covers = HashMap<String, MutableSet<LayoutCoordinates>>()

    /** How often a cover's content was composed. */
    var coverCompositions = 0
        private set

    /** Deal deck [index] from [direction], as the view model does. */
    fun turn(index: Int, direction: MemoryDeckDirection) {
        page = if (direction == MemoryDeckDirection.Forward) 0 else 1
        content = MemoriesUiState.Content(
            memories = decks[index],
            deckRevision = content.deckRevision + 1,
            deckDirection = direction,
        )
    }

    /** The deck asked for doesn't come: the loading ends with the old one still there. */
    fun fail() {
        content = content.copy(isLoadingAdjacentDeck = false)
    }

    fun id(deck: Int, card: Int) = "deck$deck-card$card"

    /** The left edge of a card's cover in the window, px; null once it left the composition. */
    fun coverLeft(deck: Int, card: Int): Float? =
        placed(deck, card).maxByOrNull { it.size.width }?.positionInRoot()?.x

    /** The bar's cover in the window, px: what its clips leave of it, and all of it. Null when it isn't there. */
    fun barCover(deck: Int, card: Int): Pair<Rect, Rect>? {
        val bar = placed(deck, card).takeIf { it.size > 1 }?.minByOrNull { it.size.width } ?: return null
        val root = bar.findRootCoordinates()
        return root.localBoundingBoxOf(bar, clipBounds = true) to root.localBoundingBoxOf(bar, clipBounds = false)
    }

    private fun placed(deck: Int, card: Int) = covers[id(deck, card)].orEmpty().filter { it.isAttached }

    private val palettes = with(MemoryPaletteSamples) { listOf(M1, M2, M3, M4, M5, M2) }

    private val fixtures = MemoriesShowcaseFixtures(
        palettes = decks.flatten().mapIndexed { i, memory -> memory.stableId to palettes[i] }.toMap(),
        cover = { memory, modifier ->
            SideEffect { coverCompositions++ }
            val palette = palettes[decks.flatten().indexOfFirst { it.stableId == memory.stableId }]
            Canvas(modifier.onPlaced { covers.getOrPut(memory.stableId) { mutableSetOf() } += it }) {
                drawRect(Brush.verticalGradient(listOf(palette.base, palette.accent)))
                drawCircle(Color.White.copy(alpha = 0.7f), radius = size.minDimension * 0.26f)
            }
        },
    )

    @Composable
    fun Content(diaryOpen: Boolean = false, reduced: Boolean = false) {
        YoinTheme {
            ProvidePreviewWindow(widthDp = widthDp, heightDp = heightDp) {
                val reveal = rememberRevealState(initialFraction = 0f)
                val diary = rememberMemoriesDiaryState(if (diaryOpen) 1f else 0f, reduced)
                val router = rememberMemoriesGestureRouter(reveal, diary, rememberMemoriesDismissRules())
                val titleEditor = rememberMemoryTitleEditor()
                val backPreview = remember { StageBackPreview() }
                val host = remember { object : MemoriesDiaryHost {} }
                SideEffect { router.awards = awards }
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                        .onPlaced(router::onRootPlaced)
                        .memoriesGestures(router),
                ) {
                    MemoriesContent(
                        contentState = content,
                        sessionState = MemoriesSessionState(currentPage = page),
                        revealState = reveal,
                        diaryState = diary,
                        awards = awards,
                        router = router,
                        onHome = {},
                        onOpenAlbum = { opened += it.stableId },
                        onAdvanceDeck = { direction ->
                            asked += direction
                            content = content.copy(isLoadingAdjacentDeck = true)
                        },
                        onCurrentPageChange = {},
                        diaryHost = host,
                        reducedMotion = reduced,
                        bottomInset = 0.dp,
                        titleEditor = titleEditor,
                        diaryBackPreview = backPreview,
                        fixtures = fixtures,
                    )
                }
            }
        }
    }

    private fun memory(deck: Int, card: Int, rated: Boolean) = MemoryEntry(
        stableId = id(deck, card),
        sourceActivityId = deck * 10L + card,
        entityType = MemoryEntityType.ALBUM,
        entityId = id(deck, card),
        entityProvider = "subsonic",
        title = Albums[deck * 2 + card],
        supportingText = "Mira Kade",
        supportingYear = "202$deck",
        metaText = null,
        coverArtUrl = null,
        timestamp = 0L,
        scoreText = if (rated) "8.6" else "—",
        scoreKind = if (rated) MemoryScoreKind.ALBUM_RATING else MemoryScoreKind.NONE,
        scoreSupportingText = null,
        footerText = null,
        totalTrackCount = 10,
        ratedTrackCount = if (rated) 10 else 0,
        memoryTitle = Titles[deck * 2 + card],
        playbackSongs = emptyList(),
        tracks = emptyList(),
        lastHeardAt = 1_780_315_200_000L - (deck * 2 + card) * 86_400_000L * 9,
    )

    private companion object {
        val Albums = listOf("Pang", "Blue Hour Sessions", "Glass Orchard", "Snowline", "Tidal", "Late Thaw")
        val Titles = listOf(
            "Night walks in the rain",
            "The last light of the pier",
            "A room full of echoes",
            "All winter in one letter",
            "Waiting for the tide",
            "Morning came back slowly",
        )
    }
}
