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
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.ui.NavDisplay
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.NavigationEvent
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import com.gpo.yoin.ui.detail.AlbumDetailScreen
import com.gpo.yoin.ui.detail.AlbumDetailUiState
import com.gpo.yoin.ui.detail.AlbumSong
import com.gpo.yoin.ui.navigation.ReportPageSettled
import com.gpo.yoin.ui.navigation.ShellUnderPages
import com.gpo.yoin.ui.navigation.PageStackHost
import com.gpo.yoin.ui.navigation.PageStackSceneStrategy
import com.gpo.yoin.ui.navigation.mirroredShellChrome
import androidx.compose.runtime.remember
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import com.gpo.yoin.ui.navigation.back.BackMotionTokens
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.detail.seededFor
import androidx.compose.ui.geometry.Rect
import com.gpo.yoin.ui.detail.DetailHostMode
import com.gpo.yoin.ui.detail.DetailPageKind
import com.gpo.yoin.ui.detail.LocalDetailHostMode
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.LocalWindowCovered
import com.gpo.yoin.ui.component.LocalSeamBarField
import com.gpo.yoin.ui.component.ProvideSeamBarField
import com.gpo.yoin.ui.component.SeamBarField
import com.gpo.yoin.ui.component.seamBarSource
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
@OptIn(ExperimentalSharedTransitionApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w800dp-h1280dp-notnight-xhdpi")
class DetailZoomTransitionTest {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = System.getenv("YOIN_RENDER_OUT")?.let(::File)

    private sealed interface Route
    private data object Shell : Route
    private data class Album(val id: String, val zoomKey: String?, val n: Int = 0) : Route

    /** The real album page, still loading (a cold detail cache): the first open of an album. */
    private data class ColdAlbum(val id: String, val zoomKey: String?, val n: Int = 0) : Route

    /** An artist page: its releases are cards an album page zooms out of (detail to detail). */
    private data class Artist(val id: String, val zoomKey: String?, val n: Int = 0) : Route

    private var nextInstance = 1
    private val pageCompositions = mutableMapOf<String, Int>()
    private val pageDisposals = mutableMapOf<String, Int>()
    private var pendingBack = false
    private var homeDraws = 0
    private var homeSawCovered = false
    private var widthFraction by mutableStateOf(1f)
    private var rootSeamField: SeamBarField? = null

    private val controller = DetailZoomController()
    private val backStack = mutableStateListOf<Route>(Shell)
    private val owner = object : NavigationEventDispatcherOwner {
        override val navigationEventDispatcher = NavigationEventDispatcher()
    }
    private val backInput = DirectNavigationEventInput().also { owner.navigationEventDispatcher.addInput(it) }

    private var showJumpBackIn by mutableStateOf(true)
    private var reduced by mutableStateOf(false)

    private var openCold = false
    private var coldLoaded by mutableStateOf(false)
    private var captionInset by mutableStateOf(0.dp)
    private var lateCaption = false
    private var coldHero: DetailZoomHero? = null
    private var pageHero: DetailZoomHero? = null
    private var coldChrome: (() -> Float)? = null
    private var pageSettled by mutableStateOf(false)
    private var homeCompositions = 0
    private var homeInset by mutableStateOf(0.dp)

    /** The fake album page's hero where it shows (the zoom's transform included). */
    private fun pageHeroOnScreen(): Rect {
        val hero = requireNotNull(pageHero) { "no zoom hero" }
        val coordinates = requireNotNull(hero.coordinates) { "no hero laid out" }
        val rect = requireNotNull(hero.localRect) { "no hero rect" }
        return Rect(coordinates.localToWindow(rect.topLeft), coordinates.localToWindow(rect.bottomRight))
    }

    private val activitiesAl1 = DetailZoomKey(DetailZoomSurface.HomeActivities, DetailPageKind.Album, "al-1").value
    private val jbiAl1 = DetailZoomKey(DetailZoomSurface.HomeJumpBackIn, DetailPageKind.Album, "al-1").value

    private fun startGesture(progress: Float) {
        rule.runOnUiThread {
            backInput.backStarted(NavigationEvent(swipeEdge = NavigationEvent.EDGE_LEFT, progress = 0f))
            backInput.backProgressed(NavigationEvent(swipeEdge = NavigationEvent.EDGE_LEFT, progress = progress))
        }
        repeat(3) { frame() }
    }

    private fun moveGesture(progress: Float) {
        rule.runOnUiThread {
            backInput.backProgressed(NavigationEvent(swipeEdge = NavigationEvent.EDGE_LEFT, progress = progress))
        }
        repeat(2) { frame() }
    }

    private fun coldContent(id: String) = AlbumDetailUiState.Content(
        albumId = id,
        albumName = SeedTitles.getValue(id),
        artistName = SeedArtist,
        artistId = null,
        coverArtId = null,
        coverArtUrl = null,
        year = 2024,
        songCount = 2,
        totalDuration = 6 * 60,
        songs = listOf(
            AlbumSong("1", "Taste", SeedArtist, 1, 157, false),
            AlbumSong("2", "Please Please Please", SeedArtist, 2, 186, false),
        ),
    )

    /** The page's hero where it shows in the window (the zoom's transform included). */
    private fun heroOnScreen(): Rect {
        val hero = requireNotNull(coldHero) { "no zoom hero" }
        val coordinates = requireNotNull(hero.coordinates) { "no hero laid out" }
        val rect = requireNotNull(hero.localRect) { "no hero rect" }
        return Rect(coordinates.localToWindow(rect.topLeft), coordinates.localToWindow(rect.bottomRight))
    }

    private fun zoomKeyOf(route: Route): String? = when (route) {
        is Album -> route.zoomKey
        is ColdAlbum -> route.zoomKey
        is Artist -> route.zoomKey
        Shell -> null
    }

    init {
        controller.onLanded = { key ->
            if (backStack.size > 1 && zoomKeyOf(backStack.last()) == key) {
                pageSettled = false
                backStack.removeAt(backStack.lastIndex)
            }
            if (pendingBack) {
                pendingBack = false
                popPage()
            }
        }
    }

    /** As YoinNavHost's popPage: a gesture's commit is taken over; a back during a flight waits for it. */
    private fun popPage() {
        if (backStack.size <= 1) return
        if (controller.flying != null) {
            pendingBack = true
        } else if (!controller.takeOverPop(zoomKeyOf(backStack.last()))) {
            pageSettled = false
            backStack.removeAt(backStack.lastIndex)
        }
    }

    private fun open(key: DetailZoomKey) {
        // As YoinNavHost: a page flying home lands at once when another opens.
        if (controller.finishFlightNow()) pendingBack = false
        pageSettled = false
        val zoomKey = controller.claim(key.kind, key.id)
        val n = nextInstance++
        backStack.add(
            when {
                key.kind == DetailPageKind.Artist -> Artist(key.id, zoomKey, n)
                openCold -> ColdAlbum(key.id, zoomKey, n)
                else -> Album(key.id, zoomKey, n)
            },
        )
    }

    /** A push with no card (a link on a page): slides. */
    private fun pushPlain(route: (Int) -> Route) {
        if (controller.finishFlightNow()) pendingBack = false
        pageSettled = false
        backStack.add(route(nextInstance++))
    }

    @Composable
    private fun CountPage(name: String) {
        remember { pageCompositions[name] = (pageCompositions[name] ?: 0) + 1; 0 }
        DisposableEffect(Unit) { onDispose { pageDisposals[name] = (pageDisposals[name] ?: 0) + 1 } }
    }

    private fun setContent() {
        rule.setContent {
            YoinTheme(darkTheme = false) {
                // As YoinActivityRoot: one seam field for the window (Home's bar feeds it).
                ProvideSeamBarField {
                rootSeamField = LocalSeamBarField.current
                CompositionLocalProvider(
                    LocalDetailZoom provides controller,
                    LocalNavigationEventDispatcherOwner provides owner,
                    LocalMotionProfile provides if (reduced) MotionProfile.AdaptiveReduced else MotionProfile.Full,
                ) {
                    // As YoinNavHost: inside a SharedTransitionLayout, the shell composed once under the
                    // pages, the pages one stack (PageStackScene), each under the one above.
                    SharedTransitionLayout(Modifier.fillMaxHeight().fillMaxWidth(widthFraction)) {
                    ShellUnderPages(
                        covered = backStack.size > 1,
                        pageSettled = { backStack.size > 2 || (pageSettled && controller.flying == null) },
                        chromeOverPages = { if (backStack.size == 2) controller.shellChromeOverPages() else 0f },
                        slideOver = { controller.slideOverShell() },
                        takesInput = backStack.size == 1 || (backStack.size == 2 && controller.flying != null),
                        shell = { FakeHome(onOpen = ::open) },
                    ) {
                    val stack = remember {
                        PageStackSceneStrategy<Route>(
                            PageStackHost(
                                topSettled = { pageSettled && controller.flying == null },
                                chromeOverPages = { controller.shellChromeOverPages() },
                                slideOver = { controller.slideOverProgress() },
                                topFlying = { controller.flying != null },
                            ),
                        )
                    }
                    NavDisplay(
                        backStack = backStack,
                        // As YoinNavHost: no sharedTransitionScope (see there), the page stack, and the
                        // per-entry state decorators.
                        sceneStrategies = listOf(stack),
                        entryDecorators = listOf(
                            rememberSaveableStateHolderNavEntryDecorator(),
                            rememberViewModelStoreNavEntryDecorator(),
                        ),
                        onBack = { popPage() },
                        transitionSpec = { with(DetailZoomTransitions) { push(controller, true) { fade() } } },
                        popTransitionSpec = {
                            with(DetailZoomTransitions) { pop(controller, true, predictive = false) { fade() } }
                        },
                        predictivePopTransitionSpec = {
                            with(DetailZoomTransitions) { pop(controller, true, predictive = true) { fade() } }
                        },
                        entryProvider = entryProvider {
                            entry<Shell> { Box(Modifier.fillMaxSize()) }
                            entry<Album>(metadata = { DetailZoomTransitions.metadata(it.zoomKey, it.toString()) }) { route ->
                                ReportPageSettled(isTop = backStack.lastOrNull() == route) { pageSettled = it }
                                DetailZoomPage(zoomKey = route.zoomKey, pageKey = route.toString()) {
                                    CountPage(route.toString())
                                    if (backStack.lastOrNull() == route) pageHero = LocalDetailZoomHero.current
                                    FakeAlbumPage(onOpenArtist = { pushPlain { n -> Artist("ar-1", null, n) } })
                                }
                            }
                            entry<Artist>(metadata = { DetailZoomTransitions.metadata(it.zoomKey, it.toString()) }) { route ->
                                ReportPageSettled(isTop = backStack.lastOrNull() == route) { pageSettled = it }
                                DetailZoomPage(zoomKey = route.zoomKey, pageKey = route.toString()) {
                                    CountPage(route.toString())
                                    FakeArtistPage(onOpen = ::open)
                                }
                            }
                            entry<ColdAlbum>(metadata = { DetailZoomTransitions.metadata(it.zoomKey, it.toString()) }) { route ->
                                ReportPageSettled(isTop = backStack.lastOrNull() == route) { pageSettled = it }
                                DetailZoomPage(zoomKey = route.zoomKey, pageKey = route.toString()) {
                                    coldHero = LocalDetailZoomHero.current
                                    coldChrome = LocalDetailZoomChromeAlpha.current
                                    CompositionLocalProvider(LocalDetailHostMode provides DetailHostMode.Nav3) {
                                        AlbumDetailScreen(
                                            // A desktop window's caption bar, whose inset may land late.
                                            modifier = Modifier.padding(top = captionInset),
                                            // As Nav3AlbumDetailEntry: Loading under a zoom draws the card's seed.
                                            uiState = (if (coldLoaded) coldContent(route.id) else AlbumDetailUiState.Loading)
                                                .seededFor(route.id),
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
        // Counts how many times Home is composed from scratch (it must be once per session).
        remember { homeCompositions++ }
        val covered = LocalWindowCovered.current.value
        SideEffect { homeSawCovered = covered }
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind { homeDraws++ },
        ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                // A desktop window's caption bar (or any inset) that lands while a gesture is down.
                .padding(top = homeInset)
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
        // Home's floating bar, as the shell draws it: above the gesture-nav inset, mirrored over a
        // page going back.
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = BarBottom)
                .mirroredShellChrome()
                .size(width = 360.dp, height = BarHeight)
                .seamBarSource(RoundedCornerShape(32.dp), BarColor)
                .clip(RoundedCornerShape(32.dp))
                .background(BarColor),
        )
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
    private fun FakeArtistPage(onOpen: (DetailZoomKey) -> Unit) {
        val page = LocalDetailZoomPageScope.current
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF1B3A2F))
                .padding(top = 64.dp, start = 24.dp),
        ) {
            Text("Artist", color = Color.White, style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(240.dp))
            // A release, as the artist page's discography row's cover (ArtistReleaseRow).
            val zoom = LocalDetailZoom.current
            val key = page?.let { DetailZoomKey(DetailZoomSurface.artistReleases(it), DetailPageKind.Album, "al-9") }
            val source = rememberDetailZoomSource(key)
            Box(
                modifier = Modifier
                    .size(96.dp)
                    .testTag("artist-al-9")
                    .then(source.container)
                    .then(source.cover)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF8BC34A))
                    .clickable { zoom.tapThen(key, null, "Release", null) { key?.let(onOpen) } },
            )
        }
    }

    @Composable
    private fun FakeAlbumPage(onOpenArtist: () -> Unit = {}) {
        Box(Modifier.fillMaxSize()) {
            FakeAlbumBody(onOpenArtist)
            // The page's own bar (DetailBottomBar): it reports to the page's seam field, never Home's.
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 16.dp)
                    .size(width = 300.dp, height = 56.dp)
                    .seamBarSource(RoundedCornerShape(28.dp), Color.DarkGray)
                    .background(Color.DarkGray),
            )
        }
    }

    @Composable
    private fun FakeAlbumBody(onOpenArtist: () -> Unit) {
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
            Text(
                "Album title",
                color = Color.White,
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.testTag("album-artist-link").clickable(onClick = onOpenArtist),
            )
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

    /**
     * Device QA 2026-12-05 (owner: 「底下有网格的元素很多」): going back recomposed Home under the gesture,
     * so its covers came back through their dot entrance. Home is composed once and stays: the card is
     * still registered under the page, and nothing of Home is composed again by push, pop or the gesture.
     */
    @Test
    fun should_keepHomeComposed_when_aPageIsPushedPoppedAndPredictivelyBacked() {
        setContent()
        assertEquals(1, homeCompositions)
        rule.onNodeWithTag("activities-al-2").performClick()
        rule.waitForIdle()
        val key = (backStack.last() as Album).zoomKey!!
        assertNotNull("Home's card stays registered under the page", controller.source(key)?.rects())
        // Device QA 2026-12-05: the open's end must be reported (Home stops drawing, its bar resets under it).
        assertTrue("the arrived page reports settled", pageSettled)

        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { backStack.removeAt(backStack.lastIndex) }
        repeat(3) { frame() }
        assertTrue(controller.lastDrawnProgress < 1f)
        assertTrue("the page lands in its card", controller.lastDrawnFromCard)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertFalse("the key goes quiet once the page is gone", controller.isActive(key))

        // Again, through the predictive gesture (shrink, then the flight home).
        rule.onNodeWithTag("activities-al-1").performClick()
        rule.waitForIdle()
        assertTrue(pageSettled)
        rule.mainClock.autoAdvance = false
        startGesture(0.5f)
        assertFalse("from the gesture's start Home draws again", pageSettled)
        rule.runOnUiThread { backInput.backCompleted() }
        repeat(60) { frame() }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertEquals("Home was never composed again", 1, homeCompositions)
    }

    /**
     * Owner: 「底下会闪」— under the gesture the shrinking page's own bar and the shell's bar showed at
     * once. The page's bar bows out with the gesture (the shell's, beneath, is the one bar), stays out
     * for the flight, and comes back on cancel.
     */
    @Test
    fun should_showOneBottomBar_when_thePageIsBackedPredictively() {
        openCold = true
        setContent()
        rule.onNodeWithTag("jbi-al-3").performClick()
        rule.waitForIdle()
        val chrome = requireNotNull(coldChrome)
        assertEquals("at rest the page's own bar shows", 1f, chrome(), 0f)
        rule.mainClock.autoAdvance = false

        startGesture(0.5f)
        assertEquals("under the gesture only the shell's bar", 0f, chrome(), 0f)
        rule.runOnUiThread { backInput.backCancelled() }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertEquals("cancelled: the page's bar is back", 1f, chrome(), 0f)

        rule.mainClock.autoAdvance = false
        startGesture(0.3f)
        rule.runOnUiThread { backInput.backCompleted() }
        var sawFlight = false
        repeat(60) {
            frame()
            if (controller.lastDrawnPhase == "Flight") {
                sawFlight = true
                assertEquals("no page bar during the flight", 0f, chrome(), 0f)
            }
        }
        assertTrue(sawFlight)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
    }

    /** Whether Home's bar shows at its top stretch — where the page shrunk to 0.9 still lies over it. */
    private fun barShows(): Boolean {
        val pixels = rule.onRoot().captureToImage().toPixelMap()
        val density = rule.density.density
        val x = pixels.width / 2
        val y = pixels.height - ((BarBottom + BarHeight).value - 8f) * density
        val color = pixels[x, y.toInt()]
        return kotlin.math.abs(color.red - BarColor.red) < 0.08f &&
            kotlin.math.abs(color.green - BarColor.green) < 0.08f &&
            kotlin.math.abs(color.blue - BarColor.blue) < 0.08f
    }

    /**
     * Device QA 2026-12-05: under the gesture Home's bar never showed — the page shrunk to 0.9 still
     * lay over all of it but the inset strip beneath — and it appeared only once the page flew off.
     * From the gesture's first stretch through the flight it shows, over the page; cancelled, it
     * yields to the page's own bar again.
     */
    @Test
    fun should_showHomesBarOverThePage_from_theGestureThroughTheFlight() {
        setContent()
        rule.onNodeWithTag("activities-al-1").performClick()
        rule.waitForIdle()
        assertFalse("at rest the page covers Home's bar", barShows())
        rule.mainClock.autoAdvance = false

        startGesture(0.5f)
        assertTrue("under the gesture Home's bar shows", barShows())
        rule.runOnUiThread { backInput.backCancelled() }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertFalse("cancelled: the page is back over the bar", barShows())

        rule.mainClock.autoAdvance = false
        startGesture(0.3f)
        assertTrue("from the gesture's first stretch", barShows())
        rule.runOnUiThread { backInput.backCompleted() }
        var flightFrames = 0
        repeat(60) {
            frame()
            if (controller.lastDrawnPhase == "Flight") {
                flightFrames++
                assertTrue("Home's bar through the flight", barShows())
            }
        }
        assertTrue(flightFrames > 0)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertEquals(listOf<Route>(Shell), backStack.toList())
        assertTrue("landed: Home's own bar, where it was", barShows())
        assertEquals("nothing over the pages once landed", 0f, controller.shellChromeOverPages(), 0f)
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

        // The zoom's first frames: the real album page, still loading, is drawn from the card's seed
        // (its title in the header, its cover as the hero), and the zoom flies onto that hero.
        assertTrue(controller.lastDrawnProgress < 0.5f)
        assertTrue("flies from the card", controller.lastDrawnFromCard)
        assertTrue("onto the page's own hero, not an empty page", controller.lastDrawnOnHero)
        assertTrue(requireNotNull(coldHero).coordinates?.isAttached == true)
        rule.onNodeWithText(SeedTitles.getValue("al-3"), useUnmergedTree = true).assertExists()
        rule.onNodeWithText(SeedArtist, useUnmergedTree = true).assertExists()
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
    }

    /**
     * Device QA 2026-12-05 (owner: 「那个专辑莫名其妙会高一截」): the page landed and then slid into place.
     * The data arrives mid-zoom; the hero where the zoom ends must be where it still is 300 ms later.
     */
    private fun assertLandsOnce() {
        openCold = true
        setContent()
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag("jbi-al-3").performClick()
        var landed: Rect? = null
        var zooming = false
        // (progress, the hero where it shows, the card's cover) for every zoom frame after the data came.
        val path = mutableListOf<Triple<Float, Rect, Rect>>()
        val key = DetailZoomKey(DetailZoomSurface.HomeJumpBackIn, DetailPageKind.Album, "al-3").value
        repeat(120) {
            frame()
            val t = controller.lastDrawnProgress
            if (t < 1f) zooming = true
            if (lateCaption && zooming && captionInset == 0.dp && t > 0.25f) captionInset = CaptionBar
            if (zooming && !coldLoaded && t > 0.4f) {
                coldLoaded = true
                return@repeat
            }
            if (coldLoaded && t < 1f && landed == null) {
                controller.source(key)?.rects()?.let { path += Triple(t, heroOnScreen(), it.cover) }
            }
            if (landed == null && coldLoaded && t >= 1f) landed = heroOnScreen()
        }
        val atRest = requireNotNull(landed) { "the zoom never finished" }
        // Through the end of the zoom the hero rides the straight line from the card's cover to where it
        // rests — it is never drawn somewhere else and then slid into place.
        assertTrue("frames after the data arrived", path.isNotEmpty())
        path.forEach { (t, shown, cover) ->
            val expected = DetailZoomGeometry.lerpRect(cover, atRest, t)
            assertEquals("left at t=$t", expected.left, shown.left, 2f)
            assertEquals("top at t=$t", expected.top, shown.top, 2f)
            assertEquals("width at t=$t", expected.width, shown.width, 2f)
        }
        repeat((300 / 16) + 1) { frame() }
        val later = heroOnScreen()
        assertEquals(atRest.left, later.left, 1f)
        assertEquals(atRest.top, later.top, 1f)
        assertEquals(atRest.width, later.width, 1f)
        assertEquals(atRest.height, later.height, 1f)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
    }

    @Test
    fun should_landOnceWithNoSettle_when_theAlbumArrivesMidZoomOnATablet() = assertLandsOnce()

    @Config(qualifiers = "w393dp-h852dp-notnight-xhdpi")
    @Test
    fun should_landOnceWithNoSettle_when_theAlbumArrivesMidZoomOnAPhone() = assertLandsOnce()

    /** A freeform desktop window: its caption bar's inset arrives after the zoom has started. */
    @Config(qualifiers = "w576dp-h900dp-notnight-xhdpi")
    @Test
    fun should_landOnceWithNoSettle_when_aCaptionBarInsetArrivesMidZoom() {
        lateCaption = true
        assertLandsOnce()
    }

    // ── Predictive back ─────────────────────────────────────────────────────

    /**
     * Owner, 2026-12-05: while the finger is down the page only shrinks in place (Material predictive
     * back) — it never travels toward the card; the card is not consulted at all.
     */
    @Test
    fun should_onlyShrinkInPlace_while_theBackGestureIsDown() {
        setContent()
        rule.onNodeWithTag("activities-al-1").performClick()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        val atRest = pageHeroOnScreen()

        startGesture(0.25f)
        listOf(0.25f, 0.5f, 0.9f).forEach { p ->
            moveGesture(p)
            assertEquals("Gesture", controller.lastDrawnPhase)
            assertFalse("no card while the finger is down (p=$p)", controller.lastDrawnFromCard)
            val expected = 1f - (1f - BackMotionTokens.PopPageScaleTarget) * YoinMotion.backGestureEasing.transform(p)
            assertEquals("scale at p=$p", expected, controller.lastDrawnScale, 0.01f)
            // In place: the hero keeps its place on the page, only scaled (and nudged toward the edge).
            val shown = pageHeroOnScreen()
            assertEquals("hero size at p=$p", atRest.width * expected, shown.width, 1.5f)
            assertTrue("never toward the card (p=$p)", kotlin.math.abs(shown.center.y - atRest.center.y) < atRest.height * 0.15f)
        }
        // The card stays in view under the shrinking page.
        assertFalse(controller.isPresented(activitiesAl1))

        rule.runOnUiThread { backInput.backCancelled() }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertEquals("cancel springs back to full size", 1f, controller.lastDrawnScale, 0f)
        assertTrue("cancel keeps the page", backStack.last() is Album)
        val restored = pageHeroOnScreen()
        assertEquals(atRest.left, restored.left, 1f)
        assertEquals(atRest.top, restored.top, 1f)
    }

    /**
     * Released: the flight into the card starts from exactly the shrunk pose (no jump frame), runs on
     * its own clock, and lands on the card's cover.
     */
    @Test
    fun should_flyFromTheShrunkPoseIntoTheCard_when_theBackGestureCommits() {
        setContent()
        rule.onNodeWithTag("activities-al-1").performClick()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false

        startGesture(0.4f)
        val released = pageHeroOnScreen()
        rule.runOnUiThread { backInput.backCompleted() }
        val path = mutableListOf(released)
        var cover: Rect? = null
        repeat(60) {
            frame()
            if (controller.lastDrawnPhase == "Flight") {
                path += pageHeroOnScreen()
                cover = controller.source(activitiesAl1)?.rects()?.cover
                assertTrue("flies to the card", controller.lastDrawnFromCard)
            }
        }
        val card = requireNotNull(cover) { "never flew" }
        val travel = kotlin.math.hypot(card.center.x - released.center.x, card.center.y - released.center.y)
        // No jump: every frame moves only a slice of the way, the first one barely.
        path.zipWithNext().forEachIndexed { index, (a, b) ->
            val step = kotlin.math.hypot(b.center.x - a.center.x, b.center.y - a.center.y)
            val limit = if (index == 0) 0.08f else 0.2f
            assertTrue("frame $index jumps ${step}px of ${travel}px", step <= travel * limit + 1f)
        }
        // Lands on the card.
        val landed = path.last()
        assertEquals(card.left, landed.left, 3f)
        assertEquals(card.top, landed.top, 3f)
        assertEquals(card.width, landed.width, 3f)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertEquals(listOf<Route>(Shell), backStack.toList())
        assertFalse("the card shows itself once landed", controller.isPresented(activitiesAl1))
    }

    /**
     * Device QA 2026-12-05: a late release flew for ~100 ms as a ghosted crossfade. From any release
     * point the page stays opaque through the flight (only its last 15 % fades) and closes on the card
     * steadily, on the open's spring.
     */
    private fun assertOpaqueFlightFrom(release: Float) {
        setContent()
        rule.onNodeWithTag("activities-al-1").performClick()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        startGesture(minOf(release, 0.25f))
        moveGesture(release)
        rule.runOnUiThread { backInput.backCompleted() }
        val frames = mutableListOf<Triple<Float, Float, Rect>>() // (flight progress, page alpha, hero on screen)
        var card: Rect? = null
        repeat(90) {
            frame()
            if (controller.lastDrawnPhase == "Flight") {
                frames += Triple(1f - controller.lastDrawnProgress, controller.lastDrawnAlpha, pageHeroOnScreen())
                card = controller.source(activitiesAl1)?.rects()?.cover
            }
        }
        val target = requireNotNull(card) { "never flew (release $release)" }
        assertTrue("a real flight, not a cut (release $release): ${frames.size} frames", frames.size >= 12)
        frames.forEach { (u, alpha, _) ->
            if (u < 0.8f) assertTrue("alpha $alpha at u=$u (release $release)", alpha >= 0.85f)
        }
        // The hero closes on the card's cover steadily.
        var last = Float.MAX_VALUE
        frames.forEach { (u, _, hero) ->
            val gap = kotlin.math.hypot(hero.center.x - target.center.x, hero.center.y - target.center.y) +
                kotlin.math.abs(hero.width - target.width)
            assertTrue("moves away from the card at u=$u (release $release)", gap <= last + 1f)
            last = gap
        }
        assertTrue("lands on the card (release $release)", last < 4f)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertEquals(listOf<Route>(Shell), backStack.toList())
    }

    @Test
    fun should_flyOpaqueIntoTheCard_when_releasedAt30Percent() = assertOpaqueFlightFrom(0.3f)

    @Test
    fun should_flyOpaqueIntoTheCard_when_releasedAt60Percent() = assertOpaqueFlightFrom(0.6f)

    @Test
    fun should_flyOpaqueIntoTheCard_when_releasedAt95Percent() = assertOpaqueFlightFrom(0.95f)

    // ── The page stack: detail to detail, deep stacks, the hard cases ──────

    private fun popAndWatch(frames: Int = 50): Boolean {
        controller.lastDrawnFromCard = false
        var fromCard = false
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { popPage() }
        repeat(frames) {
            frame()
            if (controller.lastDrawnFromCard) fromCard = true
        }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        return fromCard
    }

    /** Whether the screen at (fx, fy) (fractions of the window) shows a dark page, not Home's light ground. */
    private fun darkAt(fx: Float, fy: Float): Boolean {
        val pixels = rule.onRoot().captureToImage().toPixelMap()
        val c = pixels[(pixels.width * fx).toInt().coerceIn(0, pixels.width - 1), (pixels.height * fy).toInt().coerceIn(0, pixels.height - 1)]
        return c.red < 0.4f && c.green < 0.4f
    }

    /** Home → album (card) → artist (link) → album (the artist's release): three pages deep. */
    private fun openDeepStack(): Triple<Album, Artist, Album> {
        rule.onNodeWithTag("activities-al-1").performClick()
        rule.waitForIdle()
        val album = backStack.last() as Album
        rule.onNodeWithTag("album-artist-link").performClick()
        rule.waitForIdle()
        val artist = backStack.last() as Artist
        rule.onNodeWithTag("artist-al-9").performClick()
        rule.waitForIdle()
        return Triple(album, artist, backStack.last() as Album)
    }

    /**
     * Owner 2026-12-05 ("其他也看看"): an artist page's release zooms into its album page and back into
     * that release, the artist page alive under it as Home is; back × 3 lands each page on its card.
     */
    @Test
    fun should_keepEveryPageAliveAndLandOnEachCard_when_aDeepStackGoesBack() {
        setContent()
        val (album, artist, release) = openDeepStack()
        assertNotNull("Home's card zooms", album.zoomKey)
        assertNull("a link has no card: it slides", artist.zoomKey)
        assertTrue("the release zooms out of the artist page", release.zoomKey!!.startsWith("artist.releases@"))
        listOf(album, artist, release).forEach { assertEquals("$it composed once", 1, pageCompositions[it.toString()]) }
        assertTrue("nothing let go on the way in", pageDisposals.isEmpty())

        assertTrue("back 1 flies into the artist's release", popAndWatch())
        assertEquals(listOf(Shell, album, artist), backStack.toList())
        assertEquals("the artist page was never composed again", 1, pageCompositions[artist.toString()])
        assertEquals(1, pageDisposals[release.toString()])

        rule.runOnUiThread { popPage() }
        rule.waitForIdle()
        assertEquals("back 2: the artist page slides off", listOf(Shell, album), backStack.toList())
        assertEquals("the album page was never composed again", 1, pageCompositions[album.toString()])

        assertTrue("back 3 flies into Home's card", popAndWatch())
        assertEquals(listOf<Route>(Shell), backStack.toList())
        assertEquals(1, homeCompositions)
        listOf(album, artist, release).forEach { assertEquals("$it let go once popped", 1, pageDisposals[it.toString()]) }
    }

    /** The release's page, backed by the gesture: shrinks in place, then flies into the release on the artist page. */
    @Test
    fun should_flyIntoTheArtistsRelease_when_theGestureCommitsOnAPageOverAPage() {
        setContent()
        val (_, artist, release) = openDeepStack()
        rule.mainClock.autoAdvance = false
        startGesture(0.5f)
        assertEquals("Gesture", controller.lastDrawnPhase)
        rule.runOnUiThread { backInput.backCompleted() }
        assertTrue("the artist page shows beneath the shrunk page, in place", darkAt(0.97f, 0.98f))
        var flew = false
        repeat(60) {
            frame()
            if (controller.lastDrawnPhase == "Flight" && controller.lastDrawnFromCard) {
                flew = true
                assertTrue("the artist page shows beneath the flight", darkAt(0.97f, 0.98f))
            }
        }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertTrue("flew into the release", flew)
        assertTrue("the artist page at rest", darkAt(0.97f, 0.98f))
        assertEquals(artist, backStack.last())
        assertEquals(1, pageDisposals[release.toString()])
        assertEquals(1, pageCompositions[artist.toString()])
    }

    /** Back pressed again while a page flies home: the flight runs out, then the page beneath goes back too. */
    @Test
    fun should_goBackTwice_when_backIsPressedAgainDuringTheFlight() {
        setContent()
        val (album, _, _) = openDeepStack()
        rule.mainClock.autoAdvance = false
        startGesture(0.4f)
        rule.runOnUiThread { backInput.backCompleted() }
        repeat(4) { frame() }
        assertEquals("Flight", controller.lastDrawnPhase)
        rule.runOnUiThread { popPage() }
        var flightFrames = 0
        repeat(80) {
            frame()
            if (controller.lastDrawnPhase == "Flight") flightFrames++
        }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertTrue("the flight was not cut ($flightFrames frames)", flightFrames >= 8)
        assertEquals("then the artist page went back too", listOf(Shell, album), backStack.toList())
    }

    /** A back gesture begun while the page is still zooming open goes on from that pose — no jump to full size. */
    @Test
    fun should_goOnFromTheOpeningPose_when_theGestureStartsBeforeTheOpenEnds() {
        setContent()
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag("activities-al-1").performClick()
        repeat(6) { frame() }
        assertTrue("still opening", controller.lastDrawnProgress < 0.95f)
        val before = pageHeroOnScreen()
        val full = 360f * rule.density.density
        rule.runOnUiThread {
            backInput.backStarted(NavigationEvent(swipeEdge = NavigationEvent.EDGE_LEFT, progress = 0f))
        }
        frame()
        val after = pageHeroOnScreen()
        assertTrue(
            "no jump: ${before.width} → ${after.width} (full $full)",
            kotlin.math.abs(after.width - before.width) < (full - before.width) * 0.35f,
        )
        rule.runOnUiThread { backInput.backCompleted() }
        repeat(80) { frame() }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertEquals(listOf<Route>(Shell), backStack.toList())
    }

    /** Cancelled, then swiped again while it springs back: the second gesture takes over and lands. */
    @Test
    fun should_landOnce_when_aGestureIsCancelledAndSwipedAgainDuringTheSettle() {
        setContent()
        rule.onNodeWithTag("activities-al-1").performClick()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        startGesture(0.6f)
        rule.runOnUiThread { backInput.backCancelled() }
        repeat(3) { frame() }
        assertEquals("Settle", controller.lastDrawnPhase)
        startGesture(0.4f)
        assertEquals("Gesture", controller.lastDrawnPhase)
        rule.runOnUiThread { backInput.backCompleted() }
        var flew = false
        repeat(60) {
            frame()
            if (controller.lastDrawnPhase == "Flight" && controller.lastDrawnFromCard) flew = true
        }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertTrue(flew)
        assertEquals(listOf<Route>(Shell), backStack.toList())
    }

    /**
     * Process death on a page: the back stack (and the route's zoom key) is restored, the controller is
     * new (no tap). The card is found again by its key — or, gone, the page fades where it is.
     */
    @Test
    fun should_flyHomeOrFade_when_thePageWasRestoredWithoutItsTap() {
        backStack.add(Album("al-1", activitiesAl1, 90))
        backStack.add(Album("al-2", DetailZoomKey(DetailZoomSurface.HomeEchoes, DetailPageKind.Album, "al-2").value, 91))
        setContent()
        assertFalse("restored without a seen card: no card to fly to (fades)", popAndWatch())
        assertEquals(2, backStack.size)
        assertTrue("restored with its card on Home: flies into it", popAndWatch())
        assertEquals(listOf<Route>(Shell), backStack.toList())
    }

    /** A window resized under the finger (desktop windowing, a fold): the flight goes to where the card is now. */
    @Test
    fun should_flyToTheCardsNewPlace_when_theWindowIsResizedDuringTheGesture() {
        setContent()
        rule.onNodeWithTag("activities-al-2").performClick()
        rule.waitForIdle()
        val key = (backStack.last() as Album).zoomKey!!
        rule.mainClock.autoAdvance = false
        startGesture(0.5f)
        widthFraction = 0.7f
        repeat(4) { frame() }
        rule.runOnUiThread { backInput.backCompleted() }
        var card: Rect? = null
        var last: Rect? = null
        repeat(60) {
            frame()
            if (controller.lastDrawnPhase == "Flight") {
                card = controller.source(key)?.rects()?.cover
                last = pageHeroOnScreen()
            }
        }
        val target = requireNotNull(card)
        val landed = requireNotNull(last)
        assertEquals(target.left, landed.left, 3f)
        assertEquals(target.top, landed.top, 3f)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertEquals(listOf<Route>(Shell), backStack.toList())
    }

    /**
     * Performance: under an arrived page, Home neither draws nor runs its per-frame work (it reads
     * LocalWindowCovered, as under a covering window); from the gesture's start it draws again.
     */
    @Test
    fun should_holdHomeStill_while_aPageCoversIt() {
        setContent()
        assertFalse(homeSawCovered)
        rule.onNodeWithTag("activities-al-1").performClick()
        rule.waitForIdle()
        assertTrue(pageSettled)
        rule.onRoot().captureToImage()
        assertTrue("held under the arrived page", homeSawCovered)
        val draws = homeDraws
        // Home changes under the page (a card leaves): it re-lays out but draws nothing.
        showJumpBackIn = false
        rule.waitForIdle()
        rule.onRoot().captureToImage()
        assertEquals("Home did not draw under the page", draws, homeDraws)
        rule.mainClock.autoAdvance = false
        startGesture(0.3f)
        rule.onRoot().captureToImage()
        assertTrue("from the gesture's start Home draws again", homeDraws > draws)
        assertFalse("and is not held", homeSawCovered)
        rule.runOnUiThread { backInput.backCancelled() }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        showJumpBackIn = true
        rule.waitForIdle()
    }

    /** A page with no card slides in over the stack; only it moves, the page beneath shifts with it (parallax). */
    @Test
    fun should_slideOnlyThePagePushed_when_ItHasNoCard() {
        setContent()
        rule.onNodeWithTag("activities-al-1").performClick()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag("album-artist-link").performClick()
        repeat(4) { frame() }
        val over = controller.slideOverProgress()
        assertTrue("the artist page is sliding in ($over)", over > 0f && over < 1f)
        assertTrue("the album page holds still beneath (no entrance replayed)", darkAt(0.02f, 0.9f))
        assertTrue(darkAt(0.02f, 0.1f))
        assertEquals("the shell, two pages down, holds still", 0f, controller.slideOverShell(), 0f)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        // Straight over the shell: the shell shifts with it.
        rule.runOnUiThread { backStack.removeRange(1, backStack.size) }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { pushPlain { n -> Artist("ar-2", null, n) } }
        repeat(4) { frame() }
        assertTrue("Home shifts under a page sliding over it", controller.slideOverShell() in 0.01f..0.99f)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
    }

    // ── Taps around a back: Home answers at once, nothing glitches ─────────

    /** Device QA 2026-12-05: the bottom row of Home's dots vanished and came back around a back. */
    @Test
    fun should_keepHomesSeamFieldOnHomesBar_through_anOpenAndABack() {
        setContent()
        val field = requireNotNull(rootSeamField)
        val homeBar = field.bounds
        assertTrue("Home's bar feeds the window's field", field.attached && !homeBar.isEmpty)
        rule.onNodeWithTag("activities-al-1").performClick()
        rule.waitForIdle()
        assertEquals("the page's bar never takes Home's field", homeBar, field.bounds)
        rule.mainClock.autoAdvance = false
        startGesture(0.5f)
        rule.runOnUiThread { backInput.backCompleted() }
        repeat(60) {
            frame()
            assertTrue("attached all along", field.attached)
            assertEquals(homeBar, field.bounds)
        }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertTrue(field.attached)
        assertEquals(homeBar, field.bounds)
        assertEquals("no fade out and back in", 1f, field.reveal, 0.001f)
    }

    /** Owner 2026-12-05 ("禁用手势的时间有一点久"): a card tapped while a page flies home opens at once. */
    @Test
    fun should_openTheSecondCardAtOnce_when_itIsTappedDuringTheFlight() {
        setContent()
        rule.onNodeWithTag("activities-al-1").performClick()
        rule.waitForIdle()
        val first = backStack.last() as Album
        rule.mainClock.autoAdvance = false
        startGesture(0.4f)
        rule.runOnUiThread { backInput.backCompleted() }
        repeat(4) { frame() }
        assertEquals("Flight", controller.lastDrawnPhase)
        rule.onNodeWithTag("activities-al-2").performClick()
        frame()
        val second = backStack.last() as Album
        assertEquals("one page on top: the new one", listOf(Shell, second), backStack.toList())
        assertEquals("al-2", second.id)
        val key = requireNotNull(second.zoomKey) { "the tapped card zooms" }
        // The new page grows out of the card tapped, from its real bounds.
        repeat(2) { frame() }
        val card = requireNotNull(controller.source(key)?.rects()?.cover)
        val hero = pageHeroOnScreen()
        assertTrue("opens from card B (${hero.center} vs ${card.center})", (hero.center - card.center).getDistance() < card.width)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertEquals(1, pageDisposals[first.toString()])
        assertEquals(listOf(Shell, second), backStack.toList())
        // And back from it lands on its own card.
        assertTrue(popAndWatch())
        assertEquals(listOf<Route>(Shell), backStack.toList())
    }

    /** The arrow tapped while the page is still zooming open: it turns around into its card. */
    @Test
    fun should_turnAroundIntoTheCard_when_backIsPressedDuringTheOpen() {
        setContent()
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag("activities-al-1").performClick()
        repeat(5) { frame() }
        val page = backStack.last() as Album
        assertTrue(controller.lastDrawnProgress < 0.95f)
        controller.lastDrawnFromCard = false
        rule.runOnUiThread { popPage() }
        var fromCard = false
        repeat(50) {
            frame()
            if (controller.lastDrawnFromCard) fromCard = true
            assertTrue("never two pages", backStack.size <= 2)
        }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertTrue(fromCard)
        assertEquals(listOf<Route>(Shell), backStack.toList())
        assertEquals(1, pageDisposals[page.toString()])
    }

    /** A open → back → B open → back within a second (arrow and gesture): one page at a time, each lands home. */
    @Test
    fun should_stayCoherent_when_openAndBackAlternateRapidly() {
        setContent()
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag("activities-al-1").performClick()
        repeat(10) { frame() }
        val a = backStack.last() as Album
        rule.runOnUiThread { popPage() }
        repeat(5) { frame() }
        rule.onNodeWithTag("activities-al-2").performClick()
        repeat(2) { frame() }
        val b = backStack.last() as Album
        assertEquals(listOf(Shell, b), backStack.toList())
        repeat(10) { frame() }
        // B backed by the gesture, and C tapped during B's flight.
        startGesture(0.3f)
        rule.runOnUiThread { backInput.backCompleted() }
        repeat(3) { frame() }
        rule.onNodeWithTag("jbi-al-3").performClick()
        repeat(2) { frame() }
        val c = backStack.last() as Album
        assertEquals(listOf(Shell, c), backStack.toList())
        repeat(10) { frame() }
        rule.runOnUiThread { popPage() }
        repeat(60) {
            frame()
            assertTrue("never two pages", backStack.size <= 2)
        }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertEquals(listOf<Route>(Shell), backStack.toList())
        listOf(a, b, c).forEach {
            assertEquals("$it composed once", 1, pageCompositions[it.toString()])
            assertEquals("$it let go", 1, pageDisposals[it.toString()])
        }
        assertNull("nothing left flying", controller.flying)
        assertFalse("every card shows itself", controller.isPresented(c.zoomKey!!))
        assertFalse(controller.isPresented(b.zoomKey!!))
    }

    /** iOS「老是乱飞」: a card that left the screen while the finger was down is never flown to. */
    @Test
    fun should_goDownInPlace_when_theCardLeftWhileTheFingerWasDown() {
        setContent()
        rule.onNodeWithTag("jbi-al-1").performClick()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false

        startGesture(0.4f)
        // Home refreshed under the gesture: that card is gone.
        showJumpBackIn = false
        repeat(3) { frame() }
        rule.runOnUiThread { backInput.backCompleted() }
        var flew = false
        var sawFlight = false
        repeat(60) {
            frame()
            if (controller.lastDrawnPhase == "Flight") {
                sawFlight = true
                flew = flew || controller.lastDrawnFromCard
            }
        }
        assertTrue(sawFlight)
        assertFalse("no card: never flies anywhere", flew)
        assertNull(controller.source(jbiAl1))
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertEquals(listOf<Route>(Shell), backStack.toList())
    }

    /** The card measured at release, where it is NOW: an inset (a caption bar) moved it under the gesture. */
    @Test
    fun should_flyToWhereTheCardIsNow_when_anInsetMovedItUnderTheGesture() {
        setContent()
        rule.onNodeWithTag("activities-al-1").performClick()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false

        startGesture(0.3f)
        val before = requireNotNull(controller.source(activitiesAl1)?.rects()).cover
        homeInset = 48.dp
        repeat(3) { frame() }
        val now = requireNotNull(controller.source(activitiesAl1)?.rects()).cover
        assertTrue("the card moved", now.top - before.top > 40f)
        rule.runOnUiThread { backInput.backCompleted() }
        var landed: Rect? = null
        repeat(60) {
            frame()
            if (controller.lastDrawnPhase == "Flight") landed = pageHeroOnScreen()
        }
        val end = requireNotNull(landed)
        assertEquals(now.top, end.top, 3f)
        assertEquals(now.left, end.left, 3f)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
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

        // Predictive back: the finger at 25 / 50 / 90 % only shrinks the page in place; released,
        // it flies from there into the card (captured at 0 / 25 / 50 / 75 % of the flight).
        rule.runOnUiThread {
            backInput.backStarted(NavigationEvent(swipeEdge = NavigationEvent.EDGE_LEFT, progress = 0f))
        }
        repeat(2) { frame() }
        shot(dir, "back-gesture-000")
        listOf(0.25f, 0.5f, 0.9f).forEach { p ->
            moveGesture(p)
            shot(dir, "back-gesture-${pct(p)}-scale${fmt(controller.lastDrawnScale)}")
        }
        moveGesture(0.4f)
        shot(dir, "back-gesture-040-released")
        rule.runOnUiThread { backInput.backCompleted() }
        val flightMarks = ArrayDeque(listOf(0f, 0.25f, 0.5f, 0.75f))
        repeat(60) {
            frame()
            if (controller.lastDrawnPhase == "Flight") {
                val u = 1f - controller.lastDrawnProgress
                val next = flightMarks.firstOrNull()
                if (next != null && u >= next) {
                    flightMarks.removeFirst()
                    shot(dir, "back-flight-${pct(next)}-u${fmt(u)}")
                }
            }
        }
        shot(dir, "back-flight-100-landed")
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
            // The album's data arrives mid-zoom: the same page fills in where it is.
            if (!coldLoaded && t in 0.4f..0.99f) coldLoaded = true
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

    @Test
    fun renderPageStackFrames() {
        val dir = out?.let { File(it, "frames-stack").apply { mkdirs() } } ?: return
        setContent()
        rule.onNodeWithTag("activities-al-1").performClick()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag("album-artist-link").performClick()
        repeat(5) { i ->
            frame()
            shot(dir, "slide-artist-in-$i")
        }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        rule.onNodeWithTag("artist-al-9").performClick()
        rule.waitForIdle()
        shot(dir, "release-open")
        rule.mainClock.autoAdvance = false
        startGesture(0.5f)
        shot(dir, "release-gesture-050")
        rule.runOnUiThread { backInput.backCompleted() }
        repeat(30) { i ->
            frame()
            if (i % 4 == 0) shot(dir, "release-flight-%02d".format(i))
        }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        shot(dir, "release-landed")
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
        val CaptionBar = 32.dp
        val BarBottom = 40.dp
        val BarHeight = 64.dp
        val BarColor = Color(0xFF00C853)
    }
}
