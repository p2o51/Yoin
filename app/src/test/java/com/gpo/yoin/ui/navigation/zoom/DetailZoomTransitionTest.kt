package com.gpo.yoin.ui.navigation.zoom

import android.graphics.Bitmap
import android.os.Looper
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.ui.NavDisplay
import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.NavigationEvent
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import com.gpo.yoin.ui.detail.AlbumDetailScreen
import com.gpo.yoin.ui.detail.AlbumDetailUiState
import com.gpo.yoin.ui.detail.DETAIL_ZOOM_SEED_COVER_TAG
import com.gpo.yoin.ui.detail.DetailHostMode
import com.gpo.yoin.ui.detail.DetailPageKind
import com.gpo.yoin.ui.detail.LocalDetailHostMode
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.home.WidgetBackdropArtwork
import com.gpo.yoin.ui.home.WidgetShapeKind
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The zoom on a real Navigation 3 NavDisplay, with the real card artwork (WidgetBackdropArtwork) and
 * DetailZoomPage: which card flies, what happens when it is gone, and the predictive back gesture
 * (progress tracks the finger, cancel restores, commit lands in the card).
 *
 * Frames (0 / 25 / 50 / 75 / 100 % of the open and of a predictive back) are written when
 * YOIN_RENDER_OUT names a folder:
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*DetailZoomTransitionTest'`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w800dp-h1280dp-notnight-xhdpi")
class DetailZoomTransitionTest {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)

    private sealed interface Route
    private data object Shell : Route
    private data class Album(val id: String, val zoomKey: String?) : Route

    /** The real album page, still loading (a cold detail cache): the first open of an album. */
    private data class ColdAlbum(val id: String, val zoomKey: String?) : Route

    private val controller = DetailZoomController()
    private val backStack = mutableStateListOf<Route>(Shell)
    private val owner = object : NavigationEventDispatcherOwner {
        override val navigationEventDispatcher = NavigationEventDispatcher()
    }
    private val backInput = DirectNavigationEventInput().also { owner.navigationEventDispatcher.addInput(it) }

    private var showJumpBackIn by mutableStateOf(true)
    private var reduced by mutableStateOf(false)

    private var openCold = false

    private fun open(key: DetailZoomKey) {
        val zoomKey = controller.claim(key.kind, key.id)
        backStack.add(if (openCold) ColdAlbum(key.id, zoomKey) else Album(key.id, zoomKey))
    }

    private fun setContent() {
        rule.setContent {
            YoinTheme(darkTheme = false) {
                CompositionLocalProvider(
                    LocalDetailZoom provides controller,
                    LocalNavigationEventDispatcherOwner provides owner,
                    LocalMotionProfile provides if (reduced) MotionProfile.AdaptiveReduced else MotionProfile.Full,
                ) {
                    NavDisplay(
                        backStack = backStack,
                        onBack = { backStack.removeAt(backStack.lastIndex) },
                        transitionSpec = { with(DetailZoomTransitions) { push(controller, true) { fade() } } },
                        popTransitionSpec = {
                            with(DetailZoomTransitions) { pop(controller, true, predictive = false) { fade() } }
                        },
                        predictivePopTransitionSpec = {
                            with(DetailZoomTransitions) { pop(controller, true, predictive = true) { fade() } }
                        },
                        entryProvider = entryProvider {
                            entry<Shell> { FakeHome(onOpen = ::open) }
                            entry<Album>(metadata = { DetailZoomTransitions.metadata(it.zoomKey) }) { route ->
                                DetailZoomPage(zoomKey = route.zoomKey) { FakeAlbumPage() }
                            }
                            entry<ColdAlbum>(metadata = { DetailZoomTransitions.metadata(it.zoomKey) }) { route ->
                                DetailZoomPage(zoomKey = route.zoomKey) {
                                    CompositionLocalProvider(LocalDetailHostMode provides DetailHostMode.Nav3) {
                                        AlbumDetailScreen(
                                            uiState = AlbumDetailUiState.Loading,
                                            onBackClick = {},
                                            onSongClick = {},
                                            onToggleStar = {},
                                            onRetry = {},
                                        )
                                    }
                                }
                            }
                        },
                    )
                }
            }
        }
        rule.waitForIdle()
    }

    /** One frame, with the main looper drained (snapshot apply notifications, effects' launches). */
    private fun frame() {
        Snapshot.sendApplyNotifications()
        shadowOf(Looper.getMainLooper()).idle()
        rule.mainClock.advanceTimeByFrame()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun fade(): ContentTransform = EnterTransition.None togetherWith ExitTransition.None

    @Composable
    private fun FakeHome(onOpen: (DetailZoomKey) -> Unit) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Text("Home", style = MaterialTheme.typography.displaySmall)
            Text("Activities", style = MaterialTheme.typography.titleLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                ZoomCard(DetailZoomSurface.HomeActivities, "al-1", "activities-al-1", onOpen)
                ZoomCard(DetailZoomSurface.HomeActivities, "al-2", "activities-al-2", onOpen)
            }
            Text("Jump back in", style = MaterialTheme.typography.titleLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                ZoomCard(DetailZoomSurface.HomeJumpBackIn, "al-3", "jbi-al-3", onOpen)
                // The same album as in Activities: only the card tapped may fly.
                if (showJumpBackIn) ZoomCard(DetailZoomSurface.HomeJumpBackIn, "al-1", "jbi-al-1", onOpen)
            }
        }
    }

    @Composable
    private fun ZoomCard(surface: String, id: String, tag: String, onOpen: (DetailZoomKey) -> Unit) {
        val zoom = LocalDetailZoom.current
        val key = DetailZoomKey(surface, DetailPageKind.Album, id)
        val title = SeedTitles[id]
        WidgetBackdropArtwork(
            model = null,
            kind = WidgetShapeKind.Album,
            contentDescription = tag,
            extractBackdropColors = false,
            zoomKey = key,
            modifier = Modifier
                .size(160.dp)
                .testTag(tag)
                .clickable { zoom.tapThen(key, null, title, SeedArtist) { onOpen(key) } },
        )
    }

    @Composable
    private fun FakeAlbumPage() {
        val hero = LocalDetailZoomHero.current
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF2E2545))
                .padding(top = 64.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .size(360.dp)
                    .then(hero?.anchor ?: Modifier)
                    .clip(RoundedCornerShape(28.dp))
                    .background(Color(0xFFFFB86B)),
            )
            Spacer(Modifier.height(24.dp))
            Text("Album title", color = Color.White, style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(24.dp))
            repeat(10) { index ->
                Box(
                    modifier = Modifier
                        .padding(horizontal = 32.dp, vertical = 6.dp)
                        .fillMaxWidth()
                        .height(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.White.copy(alpha = if (index % 2 == 0) 0.14f else 0.08f)),
                )
            }
        }
    }

    // ── Keys ────────────────────────────────────────────────────────────────

    @Test
    fun should_flyFromTheTappedSectionOnly_when_oneAlbumIsOnTwoSections() {
        setContent()
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag("jbi-al-1").performClick()
        repeat(4) { frame() }

        val pushed = backStack.last() as Album
        val jbiKey = DetailZoomKey(DetailZoomSurface.HomeJumpBackIn, DetailPageKind.Album, "al-1").value
        val activitiesKey = DetailZoomKey(DetailZoomSurface.HomeActivities, DetailPageKind.Album, "al-1").value
        assertEquals(jbiKey, pushed.zoomKey)
        assertNotNull("the tapped card measures itself for the zoom", controller.source(jbiKey)?.rects())
        assertNull("the other card of the same album stays out of it", controller.source(activitiesKey))
        assertTrue("the page flies from the card", controller.lastDrawnFromCard)

        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertEquals(1f, controller.lastDrawnProgress, 0f)
    }

    @Test
    fun should_findTheCardAgain_when_theShellComesBackFromScratch() {
        setContent()
        rule.onNodeWithTag("activities-al-2").performClick()
        rule.waitForIdle()
        val key = (backStack.last() as Album).zoomKey!!
        // The shell left composition under the page: its card is not registered now.
        assertNull(controller.source(key))

        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { backStack.removeAt(backStack.lastIndex) }
        frame()
        frame()
        frame()

        assertNotNull("the recomposed card registers by key", controller.source(key)?.rects())
        assertTrue(controller.lastDrawnProgress < 1f)
        assertTrue("the page lands in its card", controller.lastDrawnFromCard)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertFalse("the key goes quiet once the page is gone", controller.isActive(key))
    }

    @Test
    fun should_fadeOutInPlace_when_theCardIsGoneOnReturn() {
        setContent()
        rule.onNodeWithTag("jbi-al-1").performClick()
        rule.waitForIdle()
        // Home refreshed under the page: Jump Back In no longer shows that album.
        showJumpBackIn = false
        rule.waitForIdle()

        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { backStack.removeAt(backStack.lastIndex) }
        var sawFrame = false
        repeat(40) {
            frame()
            if (controller.lastDrawnProgress < 1f) {
                sawFrame = true
                assertFalse("no card: never flies to a wrong place", controller.lastDrawnFromCard)
            }
        }
        assertTrue(sawFrame)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertEquals(listOf<Route>(Shell), backStack.toList())
    }

    // ── A page that is still loading ────────────────────────────────────────

    @Test
    fun should_carryTheCardsCoverAndTitle_when_thePageIsStillLoading() {
        openCold = true
        setContent()
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag("jbi-al-3").performClick()
        repeat(4) { frame() }

        // The zoom's first frames: the real album page in Loading shows the card's cover where its
        // hero goes and the card's title in its header, and the zoom flies onto that cover.
        assertTrue(controller.lastDrawnProgress < 0.5f)
        assertTrue("flies from the card", controller.lastDrawnFromCard)
        assertTrue("onto the seeded cover, not an empty page", controller.lastDrawnOnHero)
        rule.onNodeWithTag(DETAIL_ZOOM_SEED_COVER_TAG, useUnmergedTree = true).assertExists()
        rule.onNodeWithText(SeedTitles.getValue("al-3"), useUnmergedTree = true).assertExists()
        rule.onNodeWithText(SeedArtist, useUnmergedTree = true).assertExists()
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
    }

    // ── Predictive back ─────────────────────────────────────────────────────

    @Test
    fun should_trackTheFingerAndRestore_when_theBackGestureIsCancelled() {
        setContent()
        rule.onNodeWithTag("activities-al-1").performClick()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false

        rule.runOnUiThread {
            backInput.backStarted(NavigationEvent(swipeEdge = NavigationEvent.EDGE_LEFT, progress = 0f))
            backInput.backProgressed(NavigationEvent(swipeEdge = NavigationEvent.EDGE_LEFT, progress = 0.5f))
        }
        repeat(3) { frame() }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        // Linear while the finger is down: half the gesture, half the way into the card.
        assertEquals(0.5f, controller.lastDrawnProgress, 0.06f)
        assertTrue(controller.lastDrawnFromCard)

        rule.runOnUiThread { backInput.backCancelled() }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertEquals(1f, controller.lastDrawnProgress, 0f)
        assertTrue("cancel keeps the page", backStack.last() is Album)
    }

    @Test
    fun should_landInTheCard_when_theBackGestureCommits() {
        setContent()
        rule.onNodeWithTag("activities-al-1").performClick()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false

        rule.runOnUiThread {
            backInput.backStarted(NavigationEvent(swipeEdge = NavigationEvent.EDGE_LEFT, progress = 0f))
            backInput.backProgressed(NavigationEvent(swipeEdge = NavigationEvent.EDGE_LEFT, progress = 0.3f))
        }
        repeat(3) { frame() }
        rule.runOnUiThread { backInput.backCompleted() }
        var last = 1f
        repeat(60) {
            frame()
            if (controller.lastDrawnProgress < 1f) {
                assertTrue("the release only shrinks on", controller.lastDrawnProgress <= last + 1e-3f)
                last = controller.lastDrawnProgress
            }
        }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertEquals(listOf<Route>(Shell), backStack.toList())
    }

    @Test
    fun should_onlyCrossfade_when_motionIsReduced() {
        reduced = true
        setContent()
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag("activities-al-1").performClick()
        repeat(3) { frame() }
        assertFalse(controller.lastDrawnFromCard)
        val key = (backStack.last() as Album).zoomKey!!
        assertFalse("a crossfade leaves the card where it is", controller.isPresented(key))
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
    }

    // ── Frames ──────────────────────────────────────────────────────────────

    @Test
    fun renderOpenAndPredictiveBackFrames() {
        val root = out ?: return
        val dir = File(root, "frames").apply { mkdirs() }
        setContent()
        shot(dir, "00-home")
        rule.mainClock.autoAdvance = false

        // Open: the spring, captured as it passes 0 / 25 / 50 / 75 / 100 %.
        rule.onNodeWithTag("activities-al-1").performClick()
        val marks = ArrayDeque(listOf(0f, 0.25f, 0.5f, 0.75f))
        repeat(120) {
            frame()
            val t = controller.lastDrawnProgress
            val next = marks.firstOrNull()
            if (next != null && t >= next && t < 1f) {
                marks.removeFirst()
                shot(dir, "open-${pct(next)}-t${fmt(t)}")
            }
        }
        shot(dir, "open-100-t${fmt(controller.lastDrawnProgress)}")

        // Predictive back: the finger at 25 / 50 / 75 %, then the release lands it in the card.
        rule.runOnUiThread {
            backInput.backStarted(NavigationEvent(swipeEdge = NavigationEvent.EDGE_LEFT, progress = 0f))
        }
        repeat(2) { frame() }
        shot(dir, "back-00-t${fmt(controller.lastDrawnProgress)}")
        listOf(0.25f, 0.5f, 0.75f).forEach { p ->
            rule.runOnUiThread {
                backInput.backProgressed(NavigationEvent(swipeEdge = NavigationEvent.EDGE_LEFT, progress = p))
            }
            repeat(2) { frame() }
            shot(dir, "back-${pct(p)}-t${fmt(controller.lastDrawnProgress)}")
        }
        rule.runOnUiThread { backInput.backCompleted() }
        repeat(60) { frame() }
        shot(dir, "back-100-landed")
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
    }

    @Test
    fun renderColdOpenFrames() {
        val root = out ?: return
        val dir = File(root, "frames-cold").apply { mkdirs() }
        openCold = true
        setContent()
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag("jbi-al-3").performClick()
        val marks = ArrayDeque(listOf(0f, 0.25f, 0.5f, 0.75f))
        repeat(120) {
            frame()
            val t = controller.lastDrawnProgress
            val next = marks.firstOrNull()
            if (next != null && t >= next && t < 1f) {
                marks.removeFirst()
                shot(dir, "cold-open-${pct(next)}-t${fmt(t)}")
            }
        }
        shot(dir, "cold-open-100")
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
    }

    private fun shot(dir: File, label: String) {
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$label.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun pct(p: Float) = (p * 100).toInt().toString().padStart(3, '0')

    private fun fmt(t: Float) = String.format(Locale.ROOT, "%.2f", t)

    private companion object {
        val SeedTitles = mapOf("al-1" to "LOVE ALL SERVE ALL", "al-2" to "Charm", "al-3" to "Short n' Sweet")
        const val SeedArtist = "Sabrina Carpenter"
    }
}
