package com.gpo.yoin.ui.inbox

import android.graphics.Bitmap
import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.ui.theme.YoinTheme
import kotlin.math.abs
import kotlin.math.max
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A piece of the wall always comes home: pulled and let go in any way, it and the pieces it pushed lie at their places
 * again; the pill beside it never shows as a line; and an opened piece goes back in the shape it has on the wall.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w412dp-h915dp-notnight-mdpi")
class InboxSwipeHomeTest {
    @get:Rule
    val rule = createComposeRule()

    private var rows by mutableStateOf(emptyList<InboxRowUi>())
    private var shown by mutableStateOf(true)
    private val scroll = ScrollState(0)
    private val left = mutableListOf<Pair<String, Int>>()
    private val opened = mutableListOf<String>()
    private lateinit var stage: InboxStage
    private lateinit var springs: InboxSprings
    private lateinit var back: OnBackPressedDispatcher
    private var archivePill = Color.Unspecified
    private var addPill = Color.Unspecified

    @Before
    fun still() {
        InboxInspection.still = true
    }

    private fun row(id: String, at: Long, state: InboxPlayState = InboxPlayState.Idle) = InboxRowUi(
        id = id, kind = InboxKind.Song, title = "Song $id", artist = "Someone", album = null, coverUrl = null,
        origin = InboxOrigin.Searched, originService = null, listedAt = at, playState = state,
        accounts = listOf(
            InboxAccountUi("sp", "Spotify", MediaId.PROVIDER_SPOTIFY, isActive = true, state = InboxAccountState.Found("Song $id", "Album", null, null, false)),
        ),
    )

    /** [today] pieces of today, then one a day. */
    private fun wall(today: Int, older: Int = 0) =
        List(today) { row("t$it", Now - it * 1_000L) } + List(older) { row("o$it", Now - (it + 1) * Day) }

    private fun show(list: List<InboxRowUi>) {
        rows = list
        rule.setContent {
            back = LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
            YoinTheme {
                archivePill = MaterialTheme.colorScheme.tertiaryContainer
                addPill = MaterialTheme.colorScheme.secondaryContainer
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    stage = rememberInboxStage()
                    springs = rememberInboxSprings()
                    CompositionLocalProvider(LocalInboxStage provides stage) {
                        if (shown) {
                            InboxPane(
                                state = InboxUiState(rows, loaded = true),
                                onAddToLibrary = { id, _ -> left += id to -1 },
                                onArchive = { left += it to 1 },
                                onOpenPage = { id, _ -> opened += id },
                                onResearch = { _, _ -> },
                                onAddClick = {},
                                onCapacityClick = {},
                                now = Now,
                                scrollState = scroll,
                            )
                        }
                    }
                    InboxStageLayer(stage)
                }
            }
        }
        rule.waitForIdle()
    }

    private fun node(id: String) = stage.wall[id]!!

    private fun middle(id: String): Offset = node(id).let { Offset(it.slot.x + it.slot.k / 2, it.slot.y + it.slot.k / 2 - scroll.value) }

    /** Just short of the line, to the start ([way] -1) or the end. */
    private fun nearly(id: String, way: Int) = Offset(node(id).slot.k * 0.36f * way, 0f)

    private fun hold(id: String, by: Offset) {
        rule.onRoot().performTouchInput { down(middle(id)) }
        repeat(6) {
            rule.onRoot().performTouchInput { moveBy(by / 6f) }
            rule.mainClock.advanceTimeByFrame()
        }
    }

    private fun assertHome(why: String) {
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        rule.runOnIdle {
            val away = stage.wall.all.filter { abs(it.push.value) > .5f || abs(it.drag) > .5f || abs(it.x.value - it.slot.x) > .5f || abs(it.lift.value) > .01f }
            assertEquals(why, emptyList<String>(), away.map { "${it.id}: push ${it.push.value}, drag ${it.drag}, lift ${it.lift.value}" })
        }
    }

    // ── every way a swipe can end ──

    // ── a playlist ──

    private fun playlist(id: String, add: InboxPlaylistAdd) =
        row(id, Now).copy(kind = InboxKind.Playlist, accounts = emptyList(), page = InboxPage.Songs, playlistAdd = add)

    private fun pullPastTheLine(id: String) {
        rule.mainClock.autoAdvance = false
        hold(id, Offset(-node(id).slot.k * 0.7f, 0f))
        rule.onRoot().performTouchInput {
            advanceEventTime(200)
            up()
        }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
    }

    @Test
    fun should_addThePlaylist_when_pulledToTheStart_andAllItsSongsWereFound() {
        show(listOf(playlist("p", InboxPlaylistAdd.Whole)) + wall(1))
        pullPastTheLine("p")
        assertEquals(listOf("p" to -1), left)
        assertEquals(emptyList<String>(), opened)
    }

    @Test
    fun should_saveThePlaylist_when_pulledToTheStart_onItsOwnService() {
        show(listOf(playlist("p", InboxPlaylistAdd.Original)) + wall(1))
        pullPastTheLine("p")
        assertEquals(listOf("p" to -1), left)
        assertEquals(emptyList<String>(), opened)
    }

    @Test
    fun should_openItsSongs_andComeHome_when_aPlaylistNotAllFoundIsPulledToTheStart() {
        show(listOf(playlist("p", InboxPlaylistAdd.Review)) + wall(1))
        pullPastTheLine("p")
        assertEquals(emptyList<Pair<String, Int>>(), left)
        assertEquals(listOf("p"), opened)
        assertHome("a playlist whose songs opened")
    }

    /** Its songs are kept on its own page, one by one (YOI-226): from the wall nothing goes into the Library unseen. */
    @Test
    fun should_openThePicture_andComeHome_when_itIsPulledToTheStart() {
        val picture = InboxImageUi("/nowhere.png", 900, 1200, screenshot = true, appName = null, reading = InboxImageReading.Done)
        show(listOf(row("p", Now).copy(kind = InboxKind.Image, accounts = emptyList(), page = InboxPage.Picture, image = picture)) + wall(1))
        pullPastTheLine("p")
        assertEquals(emptyList<Pair<String, Int>>(), left)
        assertEquals(listOf("p"), opened)
        assertHome("a picture that opened")
    }

    /** A short pull, all of it between two frames: what a phone sends when it is busy. */
    @Test
    fun should_comeHome_when_theFingerMovesAndLiftsWithinOneFrame() {
        show(wall(2))
        rule.mainClock.autoAdvance = false
        for ((id, way) in listOf("t0" to 1, "t1" to -1)) {
            val by = nearly(id, way)
            rule.onRoot().performTouchInput {
                down(middle(id))
                // Slow by the events' own times, so it is no fling.
                repeat(6) {
                    advanceEventTime(60)
                    moveBy(by / 6f)
                }
                advanceEventTime(200)
                up()
            }
            assertHome("$id pulled and let go at once")
            rule.mainClock.autoAdvance = false
        }
        assertEquals(emptyList<Pair<String, Int>>(), left)
    }

    @Test
    fun should_comeHome_when_scrolledAwayWhileSpringingBack() {
        show(wall(2, older = 12))
        rule.mainClock.autoAdvance = false
        hold("t0", nearly("t0", 1))
        rule.onRoot().performTouchInput {
            advanceEventTime(200)
            up()
        }
        rule.mainClock.advanceTimeBy(32)
        rule.runOnUiThread { scroll.dispatchRawDelta(2_500f) }
        rule.mainClock.advanceTimeBy(100)
        assertHome("scrolled out of sight mid-spring")
    }

    @Test
    fun should_comeHome_when_thePageGoesWithThePieceInTheHand() {
        show(wall(2))
        rule.mainClock.autoAdvance = false
        hold("t1", nearly("t1", -1))
        rule.runOnUiThread { shown = false }
        rule.mainClock.advanceTimeBy(100)
        rule.onRoot().performTouchInput { cancel() }
        rule.runOnUiThread { shown = true }
        assertHome("the page left mid-pull")
    }

    @Test
    fun should_comeHome_when_theListMovesThePieceMidSwipe() {
        show(wall(2, older = 2))
        rule.mainClock.autoAdvance = false
        hold("t1", nearly("t1", -1))
        // Another device lists it anew: it is of another day now, its neighbour stays.
        rule.runOnUiThread { rows = listOf(rows[0], rows[2], rows[1].copy(listedAt = Now - Day - 1_000), rows[3]) }
        rule.mainClock.advanceTimeBy(200)
        rule.onRoot().performTouchInput {
            advanceEventTime(200)
            up()
        }
        assertHome("the list moved it to another day")
    }

    @Test
    fun should_letItsNeighbourHome_when_thePulledPieceIsGoneFromTheList() {
        show(wall(2))
        rule.mainClock.autoAdvance = false
        hold("t1", nearly("t1", -1))
        rule.runOnUiThread { rows = rows.take(1) }
        rule.mainClock.advanceTimeBy(200)
        rule.onRoot().performTouchInput { up() }
        assertHome("the pulled piece left the list")
    }

    @Test
    fun should_comeHome_when_twoFingersPullTwoPieces() {
        show(wall(2))
        rule.mainClock.autoAdvance = false
        rule.onRoot().performTouchInput {
            down(0, middle("t0"))
            down(1, middle("t1"))
        }
        repeat(6) {
            rule.onRoot().performTouchInput {
                updatePointerBy(0, nearly("t0", 1) / 6f)
                updatePointerBy(1, nearly("t1", -1) / 6f)
                move()
            }
            rule.mainClock.advanceTimeByFrame()
        }
        rule.onRoot().performTouchInput {
            advanceEventTime(200)
            up(0)
        }
        rule.mainClock.advanceTimeBy(48)
        rule.onRoot().performTouchInput {
            advanceEventTime(200)
            up(1)
        }
        assertHome("two fingers")
    }

    @Test
    fun should_comeHome_when_theGestureIsTakenAway() {
        show(wall(2))
        rule.mainClock.autoAdvance = false
        hold("t0", nearly("t0", 1))
        rule.onRoot().performTouchInput { cancel() }
        assertHome("cancelled")
    }

    @Test
    fun should_comeHome_when_pulledAgainWhileSpringingBack() {
        show(wall(2))
        rule.mainClock.autoAdvance = false
        repeat(3) { i ->
            val id = "t${i % 2}"
            hold(id, nearly(id, if (i % 2 == 0) 1 else -1))
            rule.onRoot().performTouchInput {
                advanceEventTime(200)
                up()
            }
            rule.mainClock.advanceTimeBy(48)
        }
        assertHome("one swipe after another")
    }

    // ── the pill ──

    /** Where in [picture] there is anything in [colour], looking [within] only. */
    private fun seen(colour: Color, picture: Bitmap, within: Rect? = null): Rect? {
        val argb = colour.toArgb()
        val line = IntArray(picture.width)
        var at: Rect? = null
        for (y in (within?.top?.toInt() ?: 0) until (within?.bottom?.toInt() ?: picture.height)) {
            picture.getPixels(line, 0, picture.width, 0, y, picture.width, 1)
            for (x in (within?.left?.toInt() ?: 0) until (within?.right?.toInt() ?: picture.width)) {
                if (line[x] != argb) continue
                val here = Rect(x.toFloat(), y.toFloat(), x + 1f, y + 1f)
                at = at?.let { Rect(minOf(it.left, here.left), minOf(it.top, here.top), max(it.right, here.right), max(it.bottom, here.bottom)) } ?: here
            }
        }
        return at
    }

    private fun picture() = rule.onRoot().captureToImage().asAndroidBitmap()

    /**
     * Pulls the first piece to just before the line and lets go, looking at every frame till it is home: its own pill
     * never stands there as a line, and the other side's isn't seen at all ([within]: where the wall doesn't show
     * that colour itself).
     */
    private fun assertNoLine(way: Int, own: () -> Color, other: () -> Color, within: (InboxSlot) -> Rect? = { null }) {
        show(wall(2))
        val there = within(node("t0").slot)
        assertNull("the still wall shows the colour looked for", seen(other(), picture(), there))
        rule.mainClock.autoAdvance = false
        hold("t0", nearly("t0", way))
        rule.onRoot().performTouchInput { up() }
        repeat(60) { frame ->
            rule.mainClock.advanceTimeByFrame()
            val now = picture()
            if (there != null) {
                // Until it swings past its place the piece itself reaches in there.
                if (node("t0").swipe.offset.value * way < -.5f) assertNull("frame $frame: the other side's pill", seen(other(), now, there))
                return@repeat
            }
            assertNull("frame $frame: the other side's pill", seen(other(), now))
            seen(own(), now)?.let { assertTrue("frame $frame: a line ${it.width} by ${it.height}", it.height <= 4 * it.width + 12f) }
        }
        rule.mainClock.autoAdvance = true
    }

    @Test
    fun should_showNoLineBesideThePiece_when_aPullToTheStartSpringsBack() =
        assertNoLine(-1, own = { addPill }, other = { archivePill })

    @Test
    fun should_showNoLineBesideThePiece_when_aPullToTheEndSpringsBack() =
        // The covers stand on the add pill's colour here: only the square's top corner at the end is free of it.
        assertNoLine(1, own = { archivePill }, other = { addPill }) { Rect(it.x + it.k * 0.92f, it.y + it.k * 0.04f, it.x + it.k, it.y + it.k * 0.2f) }

    @Test
    fun should_openAsADropNotALine_when_aPullStarts() {
        show(wall(2))
        rule.mainClock.autoAdvance = false
        rule.onRoot().performTouchInput { down(middle("t0")) }
        repeat(20) { frame ->
            rule.onRoot().performTouchInput { moveBy(Offset(node("t0").slot.k * 0.015f, 0f)) }
            rule.mainClock.advanceTimeByFrame()
            seen(archivePill, picture())?.let { assertTrue("frame $frame: a line ${it.width} by ${it.height}", it.height <= 4 * it.width + 12f) }
        }
        rule.onRoot().performTouchInput { cancel() }
        rule.mainClock.autoAdvance = true
    }

    // ── an opened piece ──

    private fun assertLandsAsItIs(close: () -> Unit) {
        show(listOf(row("t0", Now), row("t1", Now - 1_000, InboxPlayState.Playing)))
        rule.runOnIdle { stage.open(InboxCard(node("t1").row, node("t1")), springs) }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        close()
        var before = picture()
        var after = before
        var frames = 0
        while (stage.cards.isNotEmpty()) {
            before = after
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
            after = picture()
            assertTrue("it lands", frames++ < 400)
        }
        rule.mainClock.advanceTimeByFrame()
        after = picture()
        val slot = node("t1").slot
        var different = 0
        for (y in slot.y.toInt() until (slot.y + slot.k).toInt()) {
            for (x in slot.x.toInt() until (slot.x + slot.k).toInt()) {
                val a = before.getPixel(x, y)
                val b = after.getPixel(x, y)
                val apart = maxOf(
                    abs(android.graphics.Color.red(a) - android.graphics.Color.red(b)),
                    abs(android.graphics.Color.green(a) - android.graphics.Color.green(b)),
                    abs(android.graphics.Color.blue(a) - android.graphics.Color.blue(b)),
                )
                if (apart > 24) different++
            }
        }
        val share = different / (slot.k * slot.k)
        assertTrue("$share of the piece changes as the card lands", share < 0.01f)
    }

    @Test
    fun should_landInThePlayingShape_when_closedByTheBackButton() = assertLandsAsItIs { rule.runOnUiThread { back.onBackPressed() } }

    @Test
    fun should_landInThePlayingShape_when_closedByTheBackGesture() = assertLandsAsItIs {
        rule.runOnUiThread { back.dispatchOnBackStarted(BackEventCompat(0f, 400f, 0f, BackEventCompat.EDGE_LEFT)) }
        repeat(6) {
            rule.mainClock.advanceTimeByFrame()
            rule.runOnUiThread { back.dispatchOnBackProgressed(BackEventCompat(it * 20f, 400f, it / 8f, BackEventCompat.EDGE_LEFT)) }
        }
        rule.mainClock.advanceTimeByFrame()
        rule.runOnUiThread { back.onBackPressed() }
    }

    private companion object {
        const val Now = 1_764_806_400_000L
        const val Day = 86_400_000L
    }
}
