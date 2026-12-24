package com.gpo.yoin.ui.tips

import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gpo.yoin.data.memory.buildMemoryGrid
import com.gpo.yoin.data.memory.memoryLedgerStats
import com.gpo.yoin.data.profile.ProviderKind
import com.gpo.yoin.shared.memory.MemoryLedgerAlbum
import com.gpo.yoin.shared.memory.MemoryLedgerEntry
import com.gpo.yoin.shared.memory.MemoryLedgerKind
import com.gpo.yoin.ui.home.HomeAccountButton
import com.gpo.yoin.ui.home.HomeSection
import com.gpo.yoin.ui.home.HomeWidgetGridSection
import com.gpo.yoin.ui.home.MemoryLedgerSection
import com.gpo.yoin.ui.home.titleRes
import com.gpo.yoin.ui.memories.decks.MemoryDecksHands
import com.gpo.yoin.ui.memories.decks.MemoryDecksScreen
import com.gpo.yoin.ui.memories.ledger.LedgerProfile
import com.gpo.yoin.ui.memories.ledger.MemoryLedgerState
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.WeekFields
import java.util.Locale
import kotlinx.coroutines.delay

/**
 * All Memories (YOI-96): Home's Memories grid opens the month decks; a tap opens this month's, a swipe up brings
 * the next card, and a pull past the last one, let go, folds the deck back into the list. The real Home card and
 * the real page ([MemoryDecksHands] plays its gestures), over made-up memories.
 */
@Composable
internal fun MemoryLedgerDemo(playing: Boolean) {
    val covers = demoCoverUrls()
    val state = remember(covers) { demoLedgerState(covers) }
    val widgets = demoWidgetCards()
    var open by remember { mutableStateOf(false) }
    val hands = remember { MemoryDecksHands() }
    var screenHeight by remember { mutableIntStateOf(1) }
    val deckFromBack = with(LocalDensity.current) { Offset(DeckFromBackX.toPx(), DeckFromBackY.toPx()) }

    /** Down, up the screen by [travel] of it over [ms] and off at speed; the page gets every px of it. */
    suspend fun DemoFinger.swipeUp(travel: Float, ms: Int) {
        press.animateTo(1f, tween(80))
        hands.startDrag()
        var last = y.value
        // A finger still speeding up as it lets go: a flick, not a drag that stops.
        y.animateTo(last - travel, tween(ms, easing = FastOutLinearInEasing)) {
            hands.dragBy((value - last) * screenHeight)
            last = value
        }
        hands.endDrag(-travel * screenHeight * 1_000f / ms * FlickEndSpeed)
        press.animateTo(0f, tween(160))
    }

    // A 20:9 screen: the next card shows under the one in focus, and the hint under the last.
    DemoPhone(playing = playing, tall = true, script = {
        open = false
        delay(400)
        moveTo("ledgerHome", 0.5f, 0.6f)
        delay(200)
        tap { open = true }
        delay(900)
        moveTo("ledgerBack", dx = deckFromBack.x, dy = deckFromBack.y)
        delay(200)
        hands.press(0)
        delay(90)
        tap {
            hands.press(null)
            hands.tapDeck(0)
        }
        moveTo(SwipeFx, SwipeFromFy)
        delay(1_300)
        repeat(DemoDeckCards - 1) {
            swipeUp(FlickTravel, FlickMs)
            delay(750)
            moveTo(SwipeFx, SwipeFromFy)
            delay(200)
        }
        // Past the last card: the hint arms, held a beat, and letting go folds the deck.
        press.animateTo(1f, tween(80))
        hands.startDrag()
        var last = y.value
        y.animateTo(last - PullTravel, tween(PullMs)) {
            hands.dragBy((value - last) * screenHeight)
            last = value
        }
        delay(350)
        hands.endDrag(0f)
        press.animateTo(0f, tween(160))
        delay(1_300)
        moveTo("ledgerBack")
        delay(200)
        tap { open = false }
        lift()
        delay(300)
    }) {
        Box(Modifier.fillMaxSize().onSizeChanged { screenHeight = it.height })
        DemoDetailHost {
            DemoPagePush(
                opened = open,
                page = {
                    MemoryDecksScreen(
                        state = state,
                        onBack = { open = false },
                        onOpenCard = {},
                        hands = hands,
                    )
                },
                under = {
                    Box(Modifier.fillMaxSize()) {
                        DemoHomePage(
                            editProgress = { 0f },
                            editing = false,
                            onEnterEdit = {},
                            onDone = {},
                            cardScope = null,
                            headerAction = { HomeAccountButton(card = DemoLibraryAccount, onClick = {}) },
                            body = {
                                // Sections can be put in any order in Home's edit mode; this one is first here, so it is in view.
                                MemoryLedgerSection(
                                    state = state,
                                    extractBackdropColors = true,
                                    onOpen = { open = true },
                                    modifier = Modifier.fillMaxWidth().demoTarget("ledgerHome"),
                                )
                                HomeWidgetGridSection(
                                    title = stringResource(HomeSection.JumpBackIn.titleRes),
                                    cards = widgets,
                                    extractBackdropColors = true,
                                    onCardClick = {},
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            },
                        )
                    }
                },
            )
        }
    }
}

/** Cards in the newest deck, the one the demo opens. */
internal const val DemoDeckCards = 3

/** From the middle of the page's back button to the middle of the newest deck, under it. */
private val DeckFromBackX = 72.dp
private val DeckFromBackY = 200.dp

/** Where a swipe up starts, on the card (fractions of the screen). */
private const val SwipeFx = 0.62f
private const val SwipeFromFy = 0.7f

private const val FlickTravel = 0.34f
private const val FlickMs = 260

/** The speed a [FastOutLinearInEasing] flick lets go at, over its average. */
private const val FlickEndSpeed = 1.25f

private const val PullTravel = 0.36f
private const val PullMs = 900

/**
 * A listener who writes now and then: three albums this month, three the month before, and quieter ones before
 * that. [today] is a parameter for the tests: the newest deck is the same whatever the day.
 */
internal fun demoLedgerState(covers: List<String>, today: LocalDate = LocalDate.now()): MemoryLedgerState {
    val zone = ZoneId.systemDefault()

    /** Day [day] of the month [back] months ago, never after today. */
    fun at(back: Long, day: Int, hour: Int): Long {
        val month = today.minusMonths(back)
        val date = minOf(month.withDayOfMonth(day.coerceAtMost(month.lengthOfMonth())), today)
        return date.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()
    }
    val coverUrls = HashMap<String, String>()
    val tracks = HashMap<String, List<String>>()
    val entries = ArrayList<MemoryLedgerEntry>()
    DemoMemories.forEachIndexed { i, memory ->
        val demo = DemoAlbums[memory.album]
        val album = MemoryLedgerAlbum("demo", "subsonic", "demo-$i", demo.name, demo.artist, coverKey = null)
        coverUrls[album.key] = covers[memory.album]
        val songs = List(DemoAlbumTracks) { "demo-$i-song-$it" }
        tracks[album.key] = songs
        val time = at(memory.monthsBack, memory.day, hour = 21 - i % 3)
        entries += MemoryLedgerEntry(
            id = "demo-review-$i",
            kind = MemoryLedgerKind.Review,
            at = time,
            profileId = "demo",
            album = album,
            text = memory.review,
        )
        entries += MemoryLedgerEntry(
            id = "demo-score-$i",
            kind = MemoryLedgerKind.AlbumRating,
            at = time - 60_000,
            profileId = "demo",
            album = album,
            score = memory.score,
        )
        memory.songs.forEachIndexed { s, score ->
            entries += MemoryLedgerEntry(
                id = "demo-song-$i-$s",
                kind = MemoryLedgerKind.TrackRating,
                at = time - 120_000,
                profileId = "demo",
                album = album,
                trackTitle = DemoTrackTitles[(i + s * 3) % DemoTrackTitles.size],
                songId = songs[s],
                score = score,
            )
        }
    }
    entries.sortByDescending { it.at }
    return MemoryLedgerState(
        entries = entries,
        stats = memoryLedgerStats(entries),
        grid = buildMemoryGrid(entries, today, zone, WeekFields.of(Locale.getDefault()).firstDayOfWeek),
        coverUrls = coverUrls,
        profiles = listOf(LedgerProfile("demo", "Yoin", 0, ProviderKind.SUBSONIC, isActive = true)),
        activeProfileId = "demo",
        today = today,
        zone = zone,
        albumTracks = tracks,
    )
}

private const val DemoAlbumTracks = 9

/** One made-up memory: its album (an index of [DemoAlbums]), when, the listener's words and scores. */
private class DemoMemory(
    val album: Int,
    val monthsBack: Long,
    val day: Int,
    val score: Float,
    val review: String,
    val songs: List<Float>,
)

private val DemoMemories = listOf(
    DemoMemory(0, 0, 20, 9.1f, "The whole record sounds like walking home slowly.", listOf(9.4f, 8.8f, 8.5f)), // i18n-allow: demo review words
    DemoMemory(3, 0, 12, 8.4f, "Better after midnight, with the window open.", listOf(8.9f, 8.1f)), // i18n-allow: demo review words
    DemoMemory(4, 0, 4, 8.8f, "Every song gets the last light of the day.", listOf(9.2f, 8.6f, 8.0f)), // i18n-allow: demo review words
    DemoMemory(2, 1, 26, 7.9f, "Quiet until the third listen.", listOf(8.4f, 7.5f)), // i18n-allow: demo review words
    DemoMemory(1, 1, 17, 8.6f, "Lanterns over water, every chorus.", listOf(9f, 8.2f)), // i18n-allow: demo review words
    DemoMemory(5, 1, 6, 7.4f, "The drums make this one.", listOf(8f)), // i18n-allow: demo review words
    DemoMemory(4, 2, 22, 8.2f, "Still here a month later.", listOf(8.7f, 7.8f)), // i18n-allow: demo review words
    DemoMemory(0, 2, 9, 8.9f, "Played it twice on the train.", listOf(9.1f)), // i18n-allow: demo review words
    DemoMemory(2, 3, 18, 7.2f, "For grey mornings.", listOf(7.6f)), // i18n-allow: demo review words
    DemoMemory(3, 3, 3, 8f, "The last track is the reason.", listOf(8.8f, 7.9f)), // i18n-allow: demo review words
)
