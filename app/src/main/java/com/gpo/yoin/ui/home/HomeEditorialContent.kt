package com.gpo.yoin.ui.home

import androidx.compose.foundation.layout.IntrinsicSize
import com.gpo.yoin.ui.component.albumDisplayName
import com.gpo.yoin.shared.home.HomeFeedRow
import com.gpo.yoin.shared.home.homeGridPack
import com.gpo.yoin.shared.home.homeGridTrackColumns
import com.gpo.yoin.shared.home.homeGridTrackRowDp
import com.gpo.yoin.shared.home.homeGridTrackRows
import com.gpo.yoin.shared.home.homeRowUnitRange
import com.gpo.yoin.shared.home.sections
import com.gpo.yoin.ui.detail.ScrapbookFocusRequest
import com.gpo.yoin.ui.component.handPointer
import android.content.res.Resources
import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.FrameRateCategory
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import com.gpo.yoin.ui.desktop.LocalDesktopShell
import com.gpo.yoin.ui.home.edit.HomeEditHeaderTitle
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.preferredFrameRate
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.gpo.yoin.R
import com.gpo.yoin.data.source.spotify.MadeForYouPlaylist
import com.gpo.yoin.data.source.spotify.SpotifyElsewhere
import com.gpo.yoin.data.local.ActivityEntityType
import com.gpo.yoin.data.local.ActivityEvent
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist as LibraryPlaylist
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.AlbumVersionTitle
import com.gpo.yoin.ui.component.ExplicitTitle
import com.gpo.yoin.ui.component.ExpressiveMediaArtwork
import com.gpo.yoin.ui.component.ExpressiveSectionPanel
import com.gpo.yoin.ui.component.LocalSeamBarField
import com.gpo.yoin.ui.component.MarqueeText
import com.gpo.yoin.ui.component.MetaGroup
import com.gpo.yoin.ui.component.MetaLine
import com.gpo.yoin.ui.component.SeamBackground
import com.gpo.yoin.ui.component.SeamDissolveTokens
import com.gpo.yoin.ui.component.SeamFlow
import com.gpo.yoin.ui.component.SeamTop
import com.gpo.yoin.ui.component.elasticPress
import com.gpo.yoin.ui.echoes.HomeEchoes
import com.gpo.yoin.ui.component.expressivePageSeamBackground
import com.gpo.yoin.ui.component.ignoreParentHorizontalPadding
import com.gpo.yoin.ui.component.noRippleClickable
import com.gpo.yoin.ui.component.rememberExpressiveBackdropColors
import com.gpo.yoin.ui.component.StagedRevealLatch
import com.gpo.yoin.ui.component.rememberStagedReveal
import com.gpo.yoin.ui.component.seamDissolve
import com.gpo.yoin.ui.component.seamDissolveViewport
import com.gpo.yoin.ui.component.seamFade
import com.gpo.yoin.ui.component.seamRemainingPx
import com.gpo.yoin.ui.component.seamScrolledPx
import com.gpo.yoin.ui.component.seamTide
import com.gpo.yoin.ui.component.stagedBeat
import com.gpo.yoin.ui.experience.LayoutMode
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.LocalPaneWidthInMotion
import com.gpo.yoin.ui.experience.LocalYoinWindowInfo
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.experience.RevealState
import com.gpo.yoin.ui.experience.feedFrameClass
import com.gpo.yoin.ui.experience.rememberRevealState
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.experience.topBars
import com.gpo.yoin.ui.experience.topBarsPadding
import com.gpo.yoin.ui.memories.ledger.MemoryLedgerState
import com.gpo.yoin.ui.home.edit.HomeSpanTokens
import com.gpo.yoin.ui.home.edit.HomeSpanCommit
import com.gpo.yoin.ui.home.edit.HomeSpanDrag
import com.gpo.yoin.ui.home.edit.AllHiddenKey
import com.gpo.yoin.ui.home.edit.FooterEntryKey
import com.gpo.yoin.ui.home.edit.GatedPlacementSpec
import com.gpo.yoin.ui.home.edit.HomeDragEngine
import com.gpo.yoin.ui.home.edit.HomeEditBlock
import com.gpo.yoin.ui.home.edit.HomeEditChange
import com.gpo.yoin.ui.home.edit.HomeEditClock
import com.gpo.yoin.ui.home.edit.HomeEditFlingWatch
import com.gpo.yoin.ui.home.edit.HomeEditController
import com.gpo.yoin.ui.home.edit.HomeEditDeps
import com.gpo.yoin.ui.home.edit.HomeEditExitReason
import com.gpo.yoin.ui.home.edit.HomeEditHeaderHint
import com.gpo.yoin.ui.home.edit.HomeEditHitTest
import com.gpo.yoin.ui.home.edit.HomeEditHitTester
import com.gpo.yoin.ui.home.edit.HomeEditList
import com.gpo.yoin.ui.home.edit.HomeEditLayer
import com.gpo.yoin.ui.home.edit.HomeEditMotion
import com.gpo.yoin.ui.home.edit.HomeEditPressState
import com.gpo.yoin.ui.home.edit.HomeEditSafeArea
import com.gpo.yoin.ui.home.edit.HomeEditTargets
import com.gpo.yoin.ui.home.edit.HomeEditTokens
import com.gpo.yoin.ui.home.edit.HomePlateLook
import com.gpo.yoin.ui.home.edit.HomePlateSpacing
import com.gpo.yoin.ui.home.edit.HomePlateSpacingAnchor
import com.gpo.yoin.ui.home.edit.HomePlateVariant
import com.gpo.yoin.ui.home.edit.HomeRowsAutoScroll
import com.gpo.yoin.ui.home.edit.HomeRowsBody
import com.gpo.yoin.ui.home.edit.HomeRowsEngine
import com.gpo.yoin.ui.home.edit.HomeRowsTokens
import com.gpo.yoin.ui.home.edit.LocalHomeEditCardScope
import com.gpo.yoin.ui.home.edit.LocalHomePlateVariant
import com.gpo.yoin.ui.home.edit.LocalHomeWiggleStyle
import com.gpo.yoin.ui.home.edit.StripCover
import com.gpo.yoin.ui.home.edit.TrayFooterKey
import com.gpo.yoin.ui.home.edit.TrayTitleKey
import com.gpo.yoin.ui.home.edit.asHomeEditFeedback
import com.gpo.yoin.ui.home.edit.dragZIndex
import com.gpo.yoin.ui.home.edit.HomeRowKeys
import com.gpo.yoin.ui.home.edit.homeSectionItemKey
import com.gpo.yoin.ui.home.edit.rememberHomeRowKeys
import com.gpo.yoin.ui.home.edit.homeAllHiddenItem
import com.gpo.yoin.ui.home.edit.homeEditCard
import com.gpo.yoin.ui.home.edit.homeEditCardFace
import com.gpo.yoin.ui.home.edit.homeEditExclusion
import com.gpo.yoin.ui.home.edit.homeEditFooterEntry
import com.gpo.yoin.ui.home.edit.homeEditGestures
import com.gpo.yoin.ui.home.edit.homeEditHeaderIcon
import com.gpo.yoin.ui.home.edit.homeEditOnlyHeaderIcon
import com.gpo.yoin.ui.home.edit.rememberHomeEditOnlyIconsEnabled
import com.gpo.yoin.ui.home.edit.rememberHomeEditOnlyIconsShown
import com.gpo.yoin.ui.home.edit.HomeEditViewToggle
import com.gpo.yoin.ui.settings.AccountMark
import com.gpo.yoin.ui.settings.ProfileCard
import com.gpo.yoin.ui.settings.serviceIdentity
import com.gpo.yoin.ui.home.edit.homeEditInteractive
import com.gpo.yoin.ui.home.edit.homeEditShelfClip
import com.gpo.yoin.ui.home.edit.homeEditTrayItems
import com.gpo.yoin.ui.home.edit.homeEditTrayRowKey
import com.gpo.yoin.ui.home.edit.homeRowsCard
import com.gpo.yoin.ui.home.edit.homeRowsEdgeRamp
import com.gpo.yoin.ui.home.edit.plateOutsetVDp
import com.gpo.yoin.ui.home.edit.rememberHomeEditIconsEnabled
import com.gpo.yoin.ui.home.edit.rememberHomeEditReducedMotion
import com.gpo.yoin.ui.home.edit.rememberHomeEditSpecs
import com.gpo.yoin.ui.home.edit.rememberLazyListDragHost
import com.gpo.yoin.ui.home.edit.rememberStandaloneHomeEditController
import com.gpo.yoin.ui.home.edit.stripCover
import com.gpo.yoin.ui.home.edit.withDrag
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import com.gpo.yoin.ui.theme.YoinContainerShapes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinShapeTokens
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import com.gpo.yoin.ui.component.nameWithoutKindSuffix
import com.gpo.yoin.data.model.albumNameWithoutVersion
import com.gpo.yoin.ui.component.coverKindTag

internal sealed interface HomeEntryTarget {
    data class Album(val albumId: String, val sharedTransitionKey: String?) : HomeEntryTarget
    data class Artist(val artistId: String) : HomeEntryTarget
    data class Playlist(val playlistId: String) : HomeEntryTarget
    data class SongTarget(val song: Track) : HomeEntryTarget
}

private data class HomeMomentEntry(
    val stableId: String,
    val entityType: String,
    val title: String,
    val subtitle: String,
    // Split so the small bento card stacks them ("Playlist" / "1d ago"); hero/wide join them with a dot.
    val typeLabel: String,
    val timeAgo: String,
    val coverArtUrl: String?,
    val target: HomeEntryTarget,
    /** Its long press's menu. */
    val menu: HomeCardMenu? = null,
)

/**
 * The entry's entity identity (not its activity row): replaying the same album
 * keeps the same key, so the bento's stagger doesn't reshuffle on a replay.
 */
private val HomeMomentEntry.layoutKey: String
    get() = entityType + ":" + when (val t = target) {
        is HomeEntryTarget.Album -> t.albumId
        is HomeEntryTarget.Artist -> t.artistId
        is HomeEntryTarget.Playlist -> t.playlistId
        is HomeEntryTarget.SongTarget -> t.song.id.toString()
    }

private const val HomeBackdropPaletteWarmupDelayMillis = 350L

/**
 * Home's feed: the header, the user's sections in their order, then the
 * "Edit Home" footer, or the Hidden tray while editing. Home edit mode
 * runs in place: every section is a [HomeEditBlock], driven by a single
 * Initial-pass detector over the page (blocks drag in place, and a pinch
 * folds the feed into [HomeEditList]). [editController] is the shell's (null: a standalone one, for
 * previews and the debug harness); while it edits, its draft overrides
 * [sections]. [footerNewBadge] badges the footer while a new section waits
 * in the tray.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun HomeEditorialContent(
    activities: List<ActivityEvent>,
    widgetGrid: List<HomeWidgetCard> = emptyList(),
    activityHeroFootnote: String? = null,
    activityHeroYear: Int? = null,
    activityHeroSongCount: Int? = null,
    activityHeroMinutes: Int? = null,
    activityHeroVersion: String? = null,
    activityHeroExplicit: Boolean = false,
    // The first reveal plays once per app start, not on each return from Library (null: once per composition).
    revealLatch: StagedRevealLatch? = null,
    recentlyAddedTracks: List<Track> = emptyList(),
    recentlyAddedAlbums: List<Album> = emptyList(),
    rediscover: List<HomeRediscoverItem> = emptyList(),
    // Raw album id → the memory mark its plain cover wears (HomeAlbumMemoryMark.kt).
    albumMemoryMarks: Map<String, HomeAlbumMemoryMark> = emptyMap(),
    playlists: List<LibraryPlaylist> = emptyList(),
    recentlyPlayed: List<Album> = emptyList(),
    // What the other accounts play most (HomeOtherProfiles.kt); a tap switches and plays.
    otherProfileItems: List<OtherProfileItem> = emptyList(),
    onOtherProfileItemClick: (OtherProfileItem) -> Unit = {},
    // Spotify's Made For You playlists (HomeMadeForYou.kt); a tap opens the playlist.
    madeForYou: List<MadeForYouPlaylist> = emptyList(),
    // 回响 / Echoes (HomeEchoes.kt), in Rediscover's slot: today's echoes; null while the section is off or not
    // read yet ([rediscover] is its fallback on a day with none).
    echoes: HomeEchoes? = null,
    // 「歌词一句」 (HomeLyricHighlight.kt): the line on show, whether this device has Gemini Nano at all
    // (without it the section is left out of the feed, edit mode and the tray), playing it, drawing another.
    lyricHighlights: List<HomeLyricHighlight> = emptyList(),
    lyricHighlightAvailable: Boolean = false,
    // The Gemini Nano test copy's step log (BuildConfig.NANO_TEST), shown under the card; empty otherwise.
    nanoTestLog: List<String> = emptyList(),
    onLyricHighlightPlay: (HomeLyricHighlight) -> Unit = {},
    lyricIntro: LyricHighlightIntro? = null,
    onLyricIntroOptIn: () -> Unit = {},
    onLyricIntroDismiss: () -> Unit = {},
    // The Memories grid (HomeMemoryLedger.kt; null = not loaded) and opening All Memories.
    memoryLedger: MemoryLedgerState? = null,
    onOpenMemoryLedger: () -> Unit = {},
    // The header's Memories pill; null keeps today's bare chevron.
    memoryPill: HomeMemoryPill? = null,
    // Another Spotify account's playback (HomeSpotifyElsewherePill), whether it
    // is up (the Memories bubble keeps quiet meanwhile), and a tap on it.
    spotifyElsewhere: SpotifyElsewhere? = null,
    spotifyElsewhereUp: Boolean = false,
    onSpotifyElsewhereClick: (SpotifyElsewhere) -> Unit = {},
    // Something above Home owns the screen (Now Playing, the detail column):
    // the Memories bubble keeps quiet.
    homeCovered: Boolean = false,
    sections: List<HomeSectionState> = HomeLayout.Default.sections,
    homeLayout: HomeLayout? = null,
    onNavigateToSettings: () -> Unit,
    // The account in use (null = none yet) and opening the account switcher.
    activeAccount: ProfileCard? = null,
    onOpenAccounts: () -> Unit = onNavigateToSettings,
    accountButtonHidden: Boolean = false,
    onAccountAnchor: (Rect) -> Unit = {},
    // The account in use needs its owner: its avatar wears a dot.
    accountNeedsReconnect: Boolean = false,
    accountQuickSwitch: HomeAccountQuickSwitch? = null,
    onNavigateToMemories: () -> Unit,
    editController: HomeEditController? = null,
    footerNewBadge: Boolean = false,
    // Memory-flavoured grid cards open the deck stopped on a specific album
    // (by candidate sessionId). The chevron + pull-to-reveal stay generic via
    // onNavigateToMemories.
    onOpenMemoryFocus: (sessionId: Long) -> Unit = {},
    memoriesRevealState: RevealState = rememberRevealState(),
    onCommitMemoriesReveal: () -> Unit = {},
    onAlbumClick: (albumId: String, sharedTransitionKey: String?) -> Unit,
    onArtistClick: (artistId: String) -> Unit,
    onPlaylistClick: (playlistId: String) -> Unit,
    onSongClick: (Track) -> Unit,
    buildCoverArtUrl: (String) -> String,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    modifier: Modifier = Modifier,
    // Artists (MediaId strings) currently displayed in Activities and whether the feed is at rest
    // (visible, unobstructed, idle scroll), gating on-demand Spotify portrait fetches.
    onActivityArtistsShown: (List<String>) -> Unit = {},
    onFeedAtRestChanged: (Boolean) -> Unit = {},
    // Edit mode's "not now" on a Jump Back In card; null = no bubble.
    onHideJbiCard: ((HomeWidgetCard, JbiHideSpan) -> Unit)? = null,
) {
    val desktopShell = LocalDesktopShell.current
    // The desktop header's hand of memory covers (HomeMemoryDeck).
    val memoryDeck = remember(desktopShell, memoryPill, widgetGrid) {
        if (desktopShell) memoryDeckCards(memoryPill, widgetGrid) else emptyList()
    }
    val listState = rememberLazyListState()
    val haptics = rememberYoinHaptics()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    // Edit mode: shell controller plus page-local Expressive motion specs, press, carry, and hit targets.
    // Rebuilt when reduced-motion changes.
    val resolvedLayout = remember(homeLayout, sections) { resolveHomeLayout(homeLayout, sections) }
    val controller = editController ?: rememberStandaloneHomeEditController(resolvedLayout)
    val editReduced = rememberHomeEditReducedMotion()
    val currentEditReduced by rememberUpdatedState(editReduced)
    val specs = rememberHomeEditSpecs(editReduced)
    val editFeedback = remember(haptics) { haptics.asHomeEditFeedback() }
    val wiggleStyle = LocalHomeWiggleStyle.current
    val motion = remember(controller, specs, wiggleStyle, editFeedback) {
        HomeEditMotion(
            scope = scope,
            specs = specs,
            style = wiggleStyle,
            reduced = { currentEditReduced },
            progress = controller.progressReader,
            editing = { controller.isEditing },
            feedback = editFeedback,
            entering = { controller.isEditing && controller.progress.isAnimating },
        )
    }
    val press = remember { HomeEditPressState() }
    val engine = remember(controller, motion, density) {
        HomeDragEngine(
            scope = scope,
            specs = specs,
            motion = motion,
            feedback = editFeedback,
            density = density,
            commitOrder = controller::commitOrder,
            finishDeferredExit = controller::finishDeferredExit,
            commitArrangement = controller::commitArrangement,
        )
    }
    // The row resize (D1 ②): one driver per Activities / Jump Back In block,
    // written through the controller (persisted, one Undo step per change).
    val rowsEngine = remember(controller, specs, editFeedback, density, engine) {
        HomeRowsEngine(
            scope = scope,
            specs = specs,
            feedback = editFeedback,
            density = density,
            editing = { controller.isEditing },
            carrying = { engine.isCarrying || engine.liftSection != null },
            currentPreset = { section -> controller.draft?.rowsOf(section) ?: HomeRowPreset.Default },
            commit = controller::setRows,
        )
    }
    val targets = remember { HomeEditTargets() }
    val feedRefs = remember { HomeFeedRefs() }
    val editing = controller.isEditing
    val currentController by rememberUpdatedState(controller)

    var containerHeightPx by remember { mutableFloatStateOf(0f) }
    var isCommittedToMemories by remember { mutableStateOf(false) }
    // Visual hint = how far open the reveal is, capped at 1 so rubber-band
    // overshoot doesn't inflate the chevron.
    // Read in the hint's draw phase only: a pull frame must not recompose Home.
    val memoriesHintProgress: () -> Float = { (1f - memoriesRevealState.fraction).coerceIn(0f, 1f) }
    var allowBackdropPalette by remember { mutableStateOf(false) }
    val pullToMemoriesConnection = remember(listState, memoriesRevealState) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                // Editing: a pull at the top only scrolls; Memories stays shut.
                if (currentController.isEditing) return Offset.Zero
                if (source != NestedScrollSource.UserInput) {
                    return Offset.Zero
                }
                if (isCommittedToMemories) {
                    // Settle in flight — own the rest of this touch sequence
                    // so the next event doesn't fight the open animation.
                    return Offset(0f, available.y)
                }
                val pullingDownAtTop = available.y > 0f && listState.isAtTop()
                val pullingUpWhileEngaged = available.y < 0f && memoriesRevealState.fraction < 1f
                if (pullingDownAtTop || pullingUpWhileEngaged) {
                    memoriesRevealState.dragBy(available.y, containerHeightPx)
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (memoriesRevealState.fraction >= 1f) return Velocity.Zero
                isCommittedToMemories = true
                try {
                    // Commit when the release DECIDES to open, not when the
                    // spring lands: the next pull's touch cancels this
                    // coroutine, and a commit waiting for the landing was lost
                    // while the drag carried the reveal open anyway — Memories
                    // showed with the surface still Feed, so back left the app.
                    memoriesRevealState.settle(
                        velocityPxPerSec = available.y,
                        containerPx = containerHeightPx,
                        onOpen = {
                            haptics.performConfirm()
                            onCommitMemoriesReveal()
                        },
                    )
                } finally {
                    // Only the input lock; an interrupted settle never undoes
                    // the commit (the shell reconciles a reveal that rests
                    // closed again).
                    isCommittedToMemories = false
                }
                return available
            }
        }
    }
    val currentOnActivityArtistsShown by rememberUpdatedState(onActivityArtistsShown)
    LaunchedEffect(listState, allowBackdropPalette) {
        if (allowBackdropPalette) return@LaunchedEffect
        snapshotFlow { listState.isScrollInProgress }
            .collectLatest { isScrollInProgress ->
                if (!isScrollInProgress) {
                    delay(HomeBackdropPaletteWarmupDelayMillis)
                    allowBackdropPalette = true
                }
            }
    }
    val resources = LocalContext.current.resources
    val activityEntries = remember(activities, buildCoverArtUrl, resources.configuration) {
        buildActivityEntries(
            activities = activities,
            buildCoverArtUrl = buildCoverArtUrl,
            resources = resources,
        )
    }
    // Keep a single stable dispatcher for entry clicks. Nav lambdas are held
    // via rememberUpdatedState so each call reaches the latest referenced
    // lambda without invalidating `remember`-cached entry lists.
    val onAlbumClickState = rememberUpdatedState(onAlbumClick)
    val onArtistClickState = rememberUpdatedState(onArtistClick)
    val onPlaylistClickState = rememberUpdatedState(onPlaylistClick)
    val onSongClickState = rememberUpdatedState(onSongClick)
    val onOpenMemoryFocusState = rememberUpdatedState(onOpenMemoryFocus)
    val onEntryClick = remember {
        { target: HomeEntryTarget ->
            when (target) {
                is HomeEntryTarget.Album -> onAlbumClickState.value(
                    target.albumId,
                    target.sharedTransitionKey,
                )
                is HomeEntryTarget.Artist -> onArtistClickState.value(target.artistId)
                is HomeEntryTarget.Playlist -> onPlaylistClickState.value(target.playlistId)
                is HomeEntryTarget.SongTarget -> onSongClickState.value(target.song)
            }
        }
    }
    val onWidgetCardClick = remember {
        { target: HomeWidgetTarget ->
            when (target) {
                is HomeWidgetTarget.AlbumDetail -> onAlbumClickState.value(target.albumId, null)
                is HomeWidgetTarget.PlaylistDetail -> onPlaylistClickState.value(target.playlistId)
                is HomeWidgetTarget.PlaySong -> onSongClickState.value(target.song)
                is HomeWidgetTarget.MemoryFocus -> {
                    val album = target.albumId
                    if (album != null) {
                        ScrapbookFocusRequest.requestAlbum(album.toString())
                        onAlbumClickState.value(album.toString(), null)
                    } else {
                        onOpenMemoryFocusState.value(target.sessionId)
                    }
                }
            }
        }
    }

    val shouldExtractBackdropColors = allowBackdropPalette && !listState.isScrollInProgress

    // Cold-start "启幕": one staged reveal for the above-the-fold sections
    // (hero bento → widget grid → recently added). Once per app start:
    // rememberSaveable survives the covered-shell pause (a detail page), the
    // latch survives Library, where Home leaves the composition.
    // Gated on content arrival: the feed loads async, and a reveal fired
    // against the loading spinner is a reveal nobody sees.
    val firstReveal = rememberStagedReveal(
        key = "home-feed",
        ready = homeFeedHasSomethingToReveal(
            hasActivityEntries = activityEntries.isNotEmpty(),
            widgetGrid = widgetGrid,
            recentlyAddedTracks = recentlyAddedTracks,
            recentlyAddedAlbums = recentlyAddedAlbums,
            rediscover = rediscover,
            recentlyPlayed = recentlyPlayed,
            playlists = playlists,
            memoryPill = memoryPill
        ),
        latch = revealLatch,
    )
    // Rediscover's "Not played in Yoin for …" is read against the moment its
    // list arrived; day-scale copy doesn't need a ticking clock.
    val rediscoverNowMillis = remember(rediscover) { System.currentTimeMillis() }
    // Jump Back In's height follows the pane width on Medium / Wide: while
    // that width moves, sections place 1:1 instead of chasing it on a spring.
    val paneWidthInMotion = LocalPaneWidthInMotion.current

    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    // Check height before width: compact-height landscape phones stay in the dedicated
    // landscape frame even when wide enough for Wide. Wide canvases fill the viewport with
    // 32dp side gutters; Compact/Medium/Tabletop cap content at 688dp with 16dp margins
    // (24dp on landscape phones), using contentPadding so shelves bleed cleanly to the edge.
    val windowInfo = LocalYoinWindowInfo.current
    val isLandscapePhone = windowInfo.isCompactHeight
    // Recently Played leaves out the albums Activities pictures as album cards, counted to the bento this width
    // seats (YOI-53 item 6): a phone's shows 8 at most, and dropping every album among the widest bento's 20 emptied
    // the shelf on a phone (hidden outside edit mode, "Nothing played lately" in it) while the foldable still had it.
    val activityBentoEntries = homeActivityBentoEntries(unitsRecipe = !isLandscapePhone && windowInfo.feedUnits >= 3)
    @Suppress("NAME_SHADOWING")
    val recentlyPlayed = remember(recentlyPlayed, activities, activityBentoEntries) {
        recentlyPlayed.notShownIn(activities, activityBentoEntries)
    }
    // Margins follow the live width in the layout pass (HomeFeedFrame).
    val feedFrame = rememberHomeFeedFrame(feedFrameClass(windowInfo))
    val itemSpacing = if (isLandscapePhone) 10.dp else 18.dp
    // The edit-mode plate (HomePlateVariant.kt): production never provides the
    // local, so this is the shipped V1; only the debug harness switches it.
    val plateVariant = LocalHomePlateVariant.current
    val spacingAnchor = remember { HomePlateSpacingAnchor() }
    // Two columns: plates keep to their half (8dp outset), so two halves' plates stay apart in the 20dp gap.
    val plateTwoColumn by rememberUpdatedState(homeTwoColumn(windowInfo))
    val plateLook = remember(plateVariant, controller, feedFrame, spacingAnchor) {
        if (plateVariant == HomePlateVariant.V0) {
            HomePlateLook.Legacy
        } else {
            HomePlateLook(
                variant = plateVariant,
                progress = { spacingAnchor.progress(controller.progress.value) },
                pageMargin = { if (plateTwoColumn) TwoColumnPlateMargin else minOf(feedFrame.start, feedFrame.end) },
            )
        }
    }
    // Two columns: the handle's horizontal axis (HomeSpanResize.kt), written through the controller.
    val spanSpec = YoinMotion.spatialSpring<Float>()
    val currentSpanSpec by rememberUpdatedState(spanSpec)
    val spanDrag = remember(controller, editFeedback) {
        HomeSpanDrag(
            scope = scope,
            spec = { currentSpanSpec },
            commit = { section, write ->
                when (write) {
                    HomeSpanCommit.ToHalf -> controller.setHalf(section)
                    HomeSpanCommit.ToFull -> controller.setFull(section)
                    HomeSpanCommit.None -> false
                }
            },
            tick = editFeedback::segmentTick,
        )
    }
    // A cell changing rows outside a carry (the handle's release, Undo) moves and widens into place.
    val flipOffsetSpec = YoinMotion.spatialSpring<Offset>()
    val currentFlipOffsetSpec by rememberUpdatedState(flipOffsetSpec)
    val cellFlips = remember { HomeCellFlips(scope, { currentSpanSpec }, { currentFlipOffsetSpec }) }
    cellFlips.enabled = { controller.isEditing }
    cellFlips.spanDragging = { spanDrag.section != null }
    cellFlips.pinned = { engine.dragging }
    // Two columns: the handle's vertical axis sets the row's grid unit count (HomeGridUnits.kt).
    val unitDrag = remember(controller, editFeedback, density) {
        HomeUnitDrag(
            scope = scope,
            density = density,
            spec = { currentSpanSpec },
            commit = controller::setUnits,
            tick = editFeedback::segmentTick,
        )
    }
    val editDeps = remember(controller, motion, press, engine, targets, specs, plateLook, rowsEngine, spanDrag, unitDrag) {
        HomeEditDeps(controller, motion, press, engine, targets, specs, plateLook, rowsEngine, spanDrag, unitDrag)
    }
    // V1 grows the feed's spacing with P: a block the entering long-press lifted
    // stays under the finger while it does (HomePlateSpacingAnchor), from the
    // lift until the finger lifts, a carry starts or P comes to rest.
    if (plateLook.variant == HomePlateVariant.V1) {
        LaunchedEffect(spacingAnchor, plateLook, controller, motion, engine, listState, density, itemSpacing) {
            snapshotFlow {
                motion.heldSection?.takeIf { !motion.placeholdersAboveOpen && !engine.isCarrying && controller.progress.isAnimating }
            }.collectLatest { held ->
                if (held == null) return@collectLatest
                spacingAnchor.hold(
                    live = controller.progressReader,
                    spacingPx = { p -> with(density) { plateLook.spacingAt(itemSpacing, p).roundToPx() } },
                    gapsAbove = { listState.gapsAboveSection(held, feedRefs.rowKeys) },
                    scrollBy = { px -> listState.dispatchRawDelta(px) },
                )
            }
        }
    }
    // Seams (dissolve-final §1.3, §3): the status bar gets the tide line —
    // content sinks under two waves of page colour, text fades out just below
    // it — and the bottom bar gets the halftone field. Both read one set of
    // scroll followers.
    val seamFlow = remember { SeamFlow() }
    // The page runs the same gradient as Library (ExpressivePageBackground in
    // HomeScreen), so both seams ease toward those stops, not a flat colour.
    val seamBackground = expressivePageSeamBackground()
    // The tide line washes with the gradient's TOP stop, where it lives.
    val pageColor = MaterialTheme.colorScheme.surfaceContainer
    val statusBarTop = WindowInsets.topBars.asPaddingValues().calculateTopPadding()
    val statusBarPx = with(LocalDensity.current) { statusBarTop.toPx() }
    // Memories entry: safe-area arrow with speech bubble (HomeMemoryBubble.kt), or header pill / chevron.
    val memoryEntry = LocalHomeHintVariant.current.entry
    val bubbleController = if (memoryEntry == MemoryEntryStyle.Bubble) remember { MemoryBubbleController() } else null

    // ── Edit geometry, all in the page Box's px (the list sits at its origin).
    // The safe area runs from below the status tide to above the bar (port
    // sheet §3.4); one plate outset serves the hit tester, the carry and the blocks.
    val barField = LocalSeamBarField.current
    val safeGapPx = with(density) { HomeEditTokens.SafeGap.toPx() }
    val safeTopPx = with(density) { statusBarTop.toPx() + SeamDissolveTokens.TideRest.toPx() } + safeGapPx
    val safeBottomInsetPx = with(density) { navBarBottom.toPx() }
    val safeArea: () -> HomeEditSafeArea = remember(feedRefs, barField, safeTopPx, safeBottomInsetPx, safeGapPx) {
        {
            val box = feedRefs.box?.takeIf { it.isAttached }
            val barTop = barField?.takeIf { it.attached }?.bounds?.top
            val bottom = if (box != null && barTop != null) {
                barTop - box.positionInRoot().y
            } else {
                (box?.size?.height?.toFloat() ?: 0f) - safeBottomInsetPx
            }
            HomeEditSafeArea(top = safeTopPx, bottom = bottom - safeGapPx)
        }
    }
    val plateOutsetPx: () -> Size = remember(density, itemSpacing, plateLook) {
        if (plateLook.variant == HomePlateVariant.V0) {
            val outset = with(density) {
                Size(HomeEditTokens.PlateOutsetH.toPx(), plateOutsetVDp(itemSpacing.value).dp.toPx())
            }
            ({ outset })
        } else {
            // V1's (and the QA variants') outsets move with P and the page margin: read at each use.
            ({ with(density) { Size(plateLook.plateOutsetH().toPx(), plateLook.outsetV(itemSpacing).toPx()) } })
        }
    }
    val sectionTop: (HomeSection) -> Float? = remember(listState) {
        { section -> listState.sectionItemTop(section, feedRefs.rowKeys) }
    }
    val hitTester = remember(listState, targets, controller, motion, feedFrame, density, plateOutsetPx) {
        HomeEditHitTester(
            listState = listState,
            targets = targets,
            contentBounds = {
                val start = with(density) { feedFrame.start.toPx() }
                start..(start + with(density) { feedFrame.contentWidth.toPx() })
            },
            plateOutsetPx = plateOutsetPx,
            editing = { controller.isEditing },
            isHiding = { it in motion.hiding },
            pairs = { feedRefs.pairs },
            columnGapPx = with(density) { HomeSpanTokens.ColumnGap.toPx() },
            rowKeys = { feedRefs.rowKeys },
            hasCardMenu = { section, local -> motion.cardMenuAt(section, local) != null },
        )
    }
    val columnGapPx = with(density) { HomeSpanTokens.ColumnGap.toPx() }
    val contentLeftPx: () -> Float = { with(density) { feedFrame.start.toPx() } }
    val contentWidthPx: () -> Float = { with(density) { feedFrame.contentWidth.toPx() } }
    // The draft's order, never what happens to be laid out (critique 1), without what this device can't show.
    val dragOrder: () -> List<HomeSection> = {
        controller.draft?.enabledSections.orEmpty().filterNot { it in controller.feedUnseen }
    }
    val feedDragHost = rememberLazyListDragHost(
        listState = listState,
        order = dragOrder,
        // Two columns: a drag keeps the feed's pairs, and can pair blocks.
        pairs = { if (controller.twoColumn) feedRefs.pairs else null },
        contentLeft = contentLeftPx,
        contentWidth = contentWidthPx,
        columnGapPx = columnGapPx,
        scrollArea = safeArea,
        rowKeys = { feedRefs.rowKeys },
    )
    // The pinched list (HomeEditList.kt): its own rows, handles and buttons, driven by the same detector.
    val editListState = rememberLazyListState()
    val editListTargets = remember { HomeEditTargets() }
    val editListHitTester = remember(editListState, editListTargets, controller, feedFrame, density) {
        HomeEditHitTester(
            listState = editListState,
            targets = editListTargets,
            contentBounds = {
                val start = with(density) { feedFrame.start.toPx() }
                start..(start + with(density) { feedFrame.contentWidth.toPx() })
            },
            plateOutsetPx = { Size.Zero },
            editing = { controller.isEditing },
            pairs = { feedRefs.listPairs },
            columnGapPx = with(density) { HomeSpanTokens.ColumnGap.toPx() },
            rowKeys = { feedRefs.listRowKeys },
        )
    }
    val listDragHost = rememberLazyListDragHost(
        listState = editListState,
        order = dragOrder,
        pairs = { if (controller.twoColumn) feedRefs.listPairs else null },
        contentLeft = contentLeftPx,
        contentWidth = contentWidthPx,
        columnGapPx = columnGapPx,
        scrollArea = safeArea,
        isList = true,
        rowKeys = { feedRefs.listRowKeys },
    )
    // At pointer-down: the list's rows while it is on, the feed's otherwise.
    val pageHitTest = remember(hitTester, editListHitTester, engine) {
        HomeEditHitTest { position ->
            if (engine.list.on) editListHitTester.hitTest(position) else hitTester.hitTest(position)
        }
    }
    // A fling of the feed or the pinched list, or one stopped less than FlingStopMs ago: a press
    // then is the scroll's and never lifts a block.
    val flingWatch = remember(listState, editListState) {
        HomeEditFlingWatch(inProgress = { listState.isScrollInProgress || editListState.isScrollInProgress })
    }
    LaunchedEffect(flingWatch) {
        snapshotFlow { listState.isScrollInProgress || editListState.isScrollInProgress }
            .collect(flingWatch::onScrolling)
    }
    val isFlingInProgress: () -> Boolean = remember(flingWatch) { flingWatch::flinging }
    // P on the move, a drag, the list coming or going, a charge, or a scroll while editing (the
    // feed's or the pinched list's): vote the panel's high rate for exactly as long. Read only in
    // HomeFrameRateVote's scope: a flip (a charge, a drag starting or ending, P settling) must not
    // recompose the feed and every section in it.
    val editAnimating: () -> Boolean = remember(controller, engine, press, rowsEngine, listState, editListState) {
        val animating = derivedStateOf {
            val p = controller.progress.value
            (p > EditAnimatingFloor && p < 1f - EditAnimatingFloor) || engine.dragging != null ||
                engine.settling != null || engine.list.progress.isRunning || press.charge.isRunning ||
                rowsEngine.resizing ||
                (controller.isEditing && (listState.isScrollInProgress || editListState.isScrollInProgress))
        }
        ({ animating.value })
    }
    // While editing the feed places through one stable spec that reads this gate when the
    // list starts a move (no composition read): blocks make way for a dragged one on it, and
    // place 1:1 under the pinched list that covers them, or while a block resizes its rows
    // (d1-rows.md §3.2).
    val editPlacement = remember(engine, specs, plateLook, rowsEngine) {
        GatedPlacementSpec(specs.placement) {
            engine.feedHidden || plateLook.spacingMoving() || rowsEngine.resizing
        }
    }
    // The V1 plate springs the feed's spacing with P: sections follow it 1:1
    // on the way out too, instead of chasing each frame on a spring.
    // A block still settling its rows after Done keeps the feed 1:1 under it too.
    val restPlacement = remember(specs, plateLook, rowsEngine) {
        GatedPlacementSpec(specs.placement) {
            (plateLook.variant == HomePlateVariant.V1 && plateLook.spacingMoving()) || rowsEngine.resizing
        }
    }
    val sectionPlacement: () -> FiniteAnimationSpec<IntOffset>? =
        remember(controller, feedFrame, paneWidthInMotion, specs, editPlacement, restPlacement) {
            {
                when {
                    paneWidthInMotion.value || feedFrame.isBlending -> null
                    controller.isEditing -> editPlacement
                    else -> restPlacement
                }
            }
        }

    // Rendered feed items in controller order (including edit placeholders), followed by the
    // tray or footer. Wide feeds (content >= 776dp) arrange sections in one full or two half columns.
    val twoColumn = homeTwoColumn(windowInfo)
    val feedUnseen = if (lyricHighlightAvailable) emptySet() else setOf(HomeSection.LyricHighlight)
    // What the feed lays out (the draft's arrangement, or a drag's live one) is read in the feed's
    // own scope below: a drag step recomposes the feed, not this page (every lambda in it, the
    // sections' content first, would otherwise hand each cell a new instance).
    val feedLayout = remember { mutableStateOf(resolvedLayout) }

    // The Home layer the controller drives (plan C4); a layer that arrives
    // while editing (an Activity recreation, a new motion) starts its session.
    val currentSafeArea by rememberUpdatedState(safeArea)
    DisposableEffect(controller, motion, engine, press, rowsEngine, spanDrag, unitDrag) {
        val layer = object : HomeEditLayer {
            override val isCarrying: Boolean get() = engine.isCarrying

            override fun onEnter(origin: HomeSection?, lifted: Boolean) = motion.onEnter(origin, lifted)

            override fun onExit(reason: HomeEditExitReason) {
                spanDrag.snap()
                unitDrag.snap()
                rowsEngine.onExit()
                engine.onExit(press)
            }

            override fun onSnapExit() {
                spanDrag.snap()
                unitDrag.snap()
                rowsEngine.snapAll()
                engine.onSnapExit(press)
            }

            override fun onTouch() = motion.touch()

            override fun onLayoutChange(change: HomeEditChange) {
                motion.onLayoutChange(change) { section -> listState.sectionInSafeArea(section, currentSafeArea(), feedRefs.rowKeys) }
                // A changed preset (drop, step, Undo, Reset) springs its block to the new stop.
                rowsEngine.onLayoutChange(change.previous, change.next)
            }

            override fun deferExit(reason: HomeEditExitReason) = engine.deferExit(reason)

            override fun abortCarry() = engine.abortNow()

            override fun scrollToTray() {
                feedRefs.trayScroll?.cancel()
                feedRefs.trayScroll = scope.launch {
                    // The pinched list: its tray follows its strips.
                    if (engine.list.on) {
                        // After the header item and the strips.
                        editListState.animateScrollToItem(feedRefs.listRowCount + 1)
                        return@launch
                    }
                    val index = feedRefs.keys.indexOf(TrayTitleKey)
                    if (index < 0) return@launch
                    val offsetPx = with(density) { HomeEditTokens.ScrollToTrayOffset.toPx() }
                    val info = listState.layoutInfo
                    val tray = info.visibleItemsInfo.firstOrNull { it.key == TrayTitleKey }
                    if (tray != null) {
                        listState.animateScrollBy(tray.offset - info.viewportStartOffset - offsetPx, specs.settlePx)
                    } else {
                        listState.animateScrollToItem(index, -offsetPx.roundToInt())
                    }
                }
            }
        }
        controller.layer = layer
        if (controller.isEditing) layer.onEnter(null, lifted = false)
        onDispose { controller.detachLayer(layer) }
    }
    DisposableEffect(engine, feedDragHost, listDragHost) {
        engine.host = feedDragHost
        engine.listHost = listDragHost
        onDispose {
            if (engine.host === feedDragHost) engine.host = null
            if (engine.listHost === listDragHost) engine.listHost = null
        }
    }
    LaunchedEffect(motion) { motion.runEntryEffects() }
    HomeEditClock(motion)
    // The wiggle clock runs only while Home is on screen: resumed and not under Now Playing or the detail column.
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentHomeCovered by rememberUpdatedState(homeCovered)
    LaunchedEffect(motion, lifecycleOwner) {
        lifecycleOwner.lifecycle.currentStateFlow
            .combine(snapshotFlow { currentHomeCovered }) { state, covered ->
                state.isAtLeast(Lifecycle.State.RESUMED) && !covered
            }
            .collect { motion.visible = it }
    }
    // Feed is at rest when Home is resumed, unobstructed (no Now Playing, detail column,
    // or Memories overlay), and not scrolling — gating on-demand Spotify portrait fetches.
    val currentOnFeedAtRestChanged by rememberUpdatedState(onFeedAtRestChanged)
    LaunchedEffect(listState, memoriesRevealState, lifecycleOwner) {
        lifecycleOwner.lifecycle.currentStateFlow
            .combine(
                snapshotFlow {
                    !currentHomeCovered && !memoriesRevealState.isVisible && !listState.isScrollInProgress
                }
            ) { state, clear -> clear && state.isAtLeast(Lifecycle.State.RESUMED) }
            .distinctUntilChanged()
            .collect { atRest -> currentOnFeedAtRestChanged(atRest) }
    }
    DisposableEffect(listState) { onDispose { currentOnFeedAtRestChanged(false) } }
    // The seam followers ignore the scroll that keeps a held block under the finger (HomePlateSpacingAnchor).
    LaunchedEffect(engine, seamFlow, spacingAnchor) {
        snapshotFlow { spacingAnchor.holding }.collect { seamFlow.held = it }
    }
    // A lift or a drag: any row resize lands at rest first.
    LaunchedEffect(engine, rowsEngine, spanDrag, unitDrag) {
        snapshotFlow { engine.dragging != null || engine.liftSection != null }.collect { carrying ->
            if (carrying) {
                rowsEngine.snapAll()
                spanDrag.snap()
                unitDrag.snap()
            }
        }
    }
    // A held resize handle near the bar (or the status tide) scrolls the feed under it.
    DisposableEffect(rowsEngine, listState, feedRefs, density) {
        val edge = with(density) { HomeRowsTokens.AutoScrollEdge.toPx() }
        val max = with(density) { HomeRowsTokens.AutoScrollMax.toPx() }
        rowsEngine.autoScroll = object : HomeRowsAutoScroll {
            override fun speed(fingerRootY: Float): Float {
                val box = feedRefs.box?.takeIf { it.isAttached } ?: return 0f
                val y = fingerRootY - box.positionInRoot().y
                val safe = currentSafeArea()
                return when {
                    y > safe.bottom - edge -> max * homeRowsEdgeRamp((y - (safe.bottom - edge)) / edge)
                    y < safe.top + edge -> -max * homeRowsEdgeRamp(((safe.top + edge) - y) / edge)
                    else -> 0f
                }
            }

            override fun scrollBy(px: Float): Float = listState.dispatchRawDelta(px)
        }
        onDispose { rowsEngine.autoScroll = null }
    }
    // A rotation, a new width class, one column ⇄ two or a resize mid-drag invalidates the drag's
    // geometry: it rolls back to before the lift (rule 5), nothing written.
    LaunchedEffect(engine, feedFrame, controller) {
        snapshotFlow { Triple(feedFrame.to, feedFrame.containerWidth, controller.twoColumn) }
            .drop(1)
            .collect { engine.cancel() }
    }
    // A span, units or rows handle in use: no block lifts or drags under it (rule 5).
    SideEffect {
        engine.resizeActive = { rowsEngine.dragging || spanDrag.dragging || unitDrag.dragging }
    }
    val stripShapes = rememberHomeStripShapes()
    val stripCovers: (HomeSection) -> List<StripCover> = remember(
        activityEntries,
        widgetGrid,
        recentlyAddedAlbums,
        recentlyAddedTracks,
        rediscover,
        playlists,
        recentlyPlayed,
        otherProfileItems,
        madeForYou,
        echoes,
        lyricHighlights,
        memoryLedger,
        buildCoverArtUrl,
        stripShapes,
    ) {
        { section ->
            homeStripCovers(
                section = section,
                activityEntries = activityEntries,
                widgetGrid = widgetGrid,
                albums = recentlyAddedAlbums,
                tracks = recentlyAddedTracks,
                rediscover = rediscover,
                playlists = playlists,
                recentlyPlayed = recentlyPlayed,
                otherProfileItems = otherProfileItems,
                madeForYou = madeForYou,
                echoes = echoes,
                lyricHighlights = lyricHighlights,
                memoryLedger = memoryLedger,
                buildCoverArtUrl = buildCoverArtUrl,
                shapes = stripShapes,
            )
        }
    }

    // A section's preset, read where its content reads it: a reorder step (a new layout, the same
    // presets) leaves every section's content alone (sectionBody must not capture the layout).
    val sectionPresets = remember { HomeSectionPresets { feedLayout.value } }
    // One section's content, for a full row or half of a pair alike (large-screen Home).
    val sectionBody: @Composable (HomeSection) -> Unit = { section ->
            // The column this section sits in: a half reads its own width class (feedUnits).
            val columnInfo = LocalYoinWindowInfo.current
            when (section) {
                HomeSection.Activities -> if (activityEntries.isNotEmpty()) {
                    // Bento recipe and item count follow container feed units (HomeFeedDensity.kt),
                    // not LayoutMode.
                    val unitsRecipe = !isLandscapePhone && columnInfo.feedUnits >= 3
                    // Deep enough for the XL preset; the hero is still
                    // found where it always was (the first 6 / 16), so
                    // every other preset seats exactly what it did.
                    val bentoResources = LocalContext.current.resources
                    val bentoEntries = remember(activities, buildCoverArtUrl, unitsRecipe, bentoResources.configuration) {
                        buildActivityEntries(
                            activities = activities,
                            buildCoverArtUrl = buildCoverArtUrl,
                            resources = bentoResources,
                            limit = if (unitsRecipe) {
                                ActivityBentoUnitsXlEntries
                            } else {
                                ActivityBentoPhoneXlEntries
                            },
                        )
                    }
                    val heroWindow =
                        if (unitsRecipe) ActivityBentoUnitsMaxEntries else ActivityBentoPhoneEntries
                    // Hero slot = first album/playlist; artists fill the
                    // smaller cards in recency order.
                    val heroEntry = remember(bentoEntries, heroWindow) {
                        bentoEntries.take(heroWindow).firstOrNull { entry -> entry.isHeroCandidate }
                    }
                    // The stagger is seeded by the hero's identity: the
                    // same feed lays out the same way every time.
                    // Remembered, like every argument below: the feed
                    // recomposes on edit-mode flags, and fresh lists, specs
                    // or modifiers would recompose the whole bento with it.
                    val bentoSpec = remember(columnInfo.feedUnits, isLandscapePhone, heroEntry, desktopShell) {
                        activityBentoSpec(
                            feedUnits = columnInfo.feedUnits,
                            isCompactHeight = isLandscapePhone,
                            seed = activityLayoutSeed(heroEntry?.layoutKey),
                            hasHero = heroEntry != null,
                        ).let { spec -> if (desktopShell) spec.forDesktopShell() else spec }
                    }
                    val candidates = remember(bentoEntries, heroEntry) {
                        bentoEntries.filterNot { it === heroEntry }
                    }
                    // The artists this preset seats in a card with a
                    // picture (the hero is never one, a strip is text
                    // only): the portraits worth asking for.
                    val activityPreset = sectionPresets.of(HomeSection.Activities)
                    val picturedArtistIds = remember(candidates, bentoSpec, heroEntry, activityPreset) {
                        activityPresetPicturedEntries(
                            spec = bentoSpec,
                            hasHero = heroEntry != null,
                            preset = activityPreset
                        ).mapNotNull { index ->
                            val target = candidates.getOrNull(index)?.target
                            (target as? HomeEntryTarget.Artist)?.artistId
                        }
                    }
                    LaunchedEffect(picturedArtistIds) {
                        currentOnActivityArtistsShown(picturedArtistIds)
                    }
                    val bentoModifier = remember(firstReveal) {
                        Modifier
                            .fillMaxWidth()
                            .stagedBeat(
                                progress = { firstReveal.hero },
                                rise = 18.dp,
                                scaleFrom = 0.97f,
                            )
                    }
                    ActivityBento(
                        hero = heroEntry,
                        candidates = candidates,
                        spec = bentoSpec,
                        preset = activityPreset,
                        heroFootnoteExtra = homeHeroFootnote(
                            year = activityHeroYear,
                            songCount = activityHeroSongCount,
                            minutes = activityHeroMinutes,
                            fallback = activityHeroFootnote,
                        ),
                        heroVersion = activityHeroVersion,
                        heroExplicit = activityHeroExplicit,
                        extractBackdropColors = shouldExtractBackdropColors,
                        onEntryClick = onEntryClick,
                        modifier = bentoModifier,
                    )
                } else {
                    HomeEmptyCard(
                        title = stringResource(R.string.home_activities_empty_title),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                // The merged Jump Back In × memories widget grid.
                // Empty, it only shows (as a placeholder) while editing.
                HomeSection.JumpBackIn -> HomeWidgetGridSection(
                    title = stringResource(HomeSection.JumpBackIn.titleRes),
                    cards = widgetGrid,
                    rows = sectionPresets.of(HomeSection.JumpBackIn),
                    memoryMarks = albumMemoryMarks,
                    extractBackdropColors = shouldExtractBackdropColors,
                    onCardClick = onWidgetCardClick,
                    onHideCard = onHideJbiCard,
                    modifier = remember(firstReveal) {
                        Modifier
                            .fillMaxWidth()
                            .stagedBeat(
                                progress = { firstReveal.meta },
                                rise = 16.dp,
                            )
                    },
                )

                // Only with something added lately — an empty
                // "recently added" shelf is noise, not information.
                HomeSection.RecentlyAdded -> RecentlyAddedSection(
                    tracks = recentlyAddedTracks,
                    albums = recentlyAddedAlbums,
                    memoryMarks = albumMemoryMarks,
                    extractBackdropColors = shouldExtractBackdropColors,
                    onTrackClick = { track -> onEntryClick(HomeEntryTarget.SongTarget(track)) },
                    onAlbumClick = { album ->
                        onEntryClick(HomeEntryTarget.Album(album.id.toString(), null))
                    },
                    buildCoverArtUrl = buildCoverArtUrl,
                    frame = feedFrame,
                    singleRowShelf = isLandscapePhone,
                    shelfScrollEnabled = !editing,
                    modifier = remember(firstReveal) {
                        Modifier
                            .fillMaxWidth()
                            .stagedBeat(
                                progress = { firstReveal.payload },
                                rise = 16.dp,
                            )
                    },
                )

                // Echoes holds Rediscover's slot: on this day in years past, falling back to
                // Rediscover's picks when empty (omitted when neither has content).
                // A writing opens its album on the scrapbook page (a song's note brought into view); an
                // anniversary or a listened day opens the album; another account's writing opens All
                // Memories (which switches with a confirmation).
                HomeSection.Rediscover -> EchoesSection(
                    echoes = echoes,
                    fallback = rediscover,
                    nowMillis = rediscoverNowMillis,
                    extractBackdropColors = shouldExtractBackdropColors,
                    onCardClick = { card ->
                        val album = echoes?.let { card.openable(it.activeProfileId) }
                        when {
                            album != null -> {
                                if (card.written) {
                                    val song = card.songId
                                    if (song != null) {
                                        ScrapbookFocusRequest.request(song.toString())
                                    } else {
                                        ScrapbookFocusRequest.requestAlbum(album.toString())
                                    }
                                }
                                onEntryClick(HomeEntryTarget.Album(album.toString(), null))
                            }
                            card.written -> onOpenMemoryLedger()
                        }
                    },
                    onFallbackClick = { item ->
                        val song = item.song
                        if (song != null) {
                            onEntryClick(HomeEntryTarget.SongTarget(song))
                        } else {
                            onEntryClick(HomeEntryTarget.Album(item.albumId.toString(), null))
                        }
                    },
                    frame = feedFrame,
                    scrollEnabled = !editing,
                    modifier = remember(firstReveal) {
                        Modifier
                            .fillMaxWidth()
                            .stagedBeat(
                                progress = { firstReveal.payload },
                                rise = 16.dp,
                            )
                    },
                )

                // What the account played lately, from the provider's own history.
                HomeSection.RecentlyPlayed -> AlbumShelfSection(
                    title = stringResource(HomeSection.RecentlyPlayed.titleRes),
                    albums = recentlyPlayed,
                    memoryMarks = albumMemoryMarks,
                    extractBackdropColors = shouldExtractBackdropColors,
                    onAlbumClick = { album ->
                        onEntryClick(HomeEntryTarget.Album(album.id.toString(), null))
                    },
                    buildCoverArtUrl = buildCoverArtUrl,
                    frame = feedFrame,
                    shelfScrollEnabled = !editing,
                    modifier = remember(firstReveal) {
                        Modifier
                            .fillMaxWidth()
                            .stagedBeat(
                                progress = { firstReveal.payload },
                                rise = 16.dp,
                            )
                    },
                )

                // The library's playlists, like Spotify's "Your playlists".
                HomeSection.YourPlaylists -> YourPlaylistsSection(
                    playlists = playlists,
                    extractBackdropColors = shouldExtractBackdropColors,
                    onPlaylistClick = { playlist ->
                        onEntryClick(HomeEntryTarget.Playlist(playlist.id.toString()))
                    },
                    buildCoverArtUrl = buildCoverArtUrl,
                    frame = feedFrame,
                    shelfScrollEnabled = !editing,
                    modifier = remember(firstReveal) {
                        Modifier
                            .fillMaxWidth()
                            .stagedBeat(
                                progress = { firstReveal.payload },
                                rise = 16.dp,
                            )
                    },
                )

                // Lyric lines Gemini Nano (or the user) picked, one to four cards; a tap plays from one.
                HomeSection.LyricHighlight -> if (lyricIntro != null) {
                    LyricHighlightIntroCard(
                        intro = lyricIntro,
                        onOptIn = onLyricIntroOptIn,
                        onDismiss = onLyricIntroDismiss,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else if (lyricHighlights.isEmpty()) {
                    NanoTestLog(lines = nanoTestLog, withTitle = true, modifier = Modifier.fillMaxWidth())
                } else {
                    LyricHighlightSection(
                        cards = lyricHighlights,
                        count = sectionPresets.of(HomeSection.LyricHighlight).lyricCards,
                        frame = feedFrame,
                        shelfScrollEnabled = !editing,
                        testLog = nanoTestLog,
                        buildCoverArtUrl = buildCoverArtUrl,
                        extractBackdropColors = shouldExtractBackdropColors,
                        onPlay = onLyricHighlightPlay,
                        modifier = remember(firstReveal) {
                            Modifier
                                .fillMaxWidth()
                                .stagedBeat(
                                    progress = { firstReveal.payload },
                                    rise = 16.dp,
                                )
                        },
                    )
                }

                // What the other accounts play most; a tap switches and plays.
                HomeSection.OtherProfiles -> OtherProfilesSection(
                    items = otherProfileItems,
                    extractBackdropColors = shouldExtractBackdropColors,
                    onItemClick = onOtherProfileItemClick,
                    frame = feedFrame,
                    shelfScrollEnabled = !editing,
                    modifier = remember(firstReveal) {
                        Modifier
                            .fillMaxWidth()
                            .stagedBeat(
                                progress = { firstReveal.payload },
                                rise = 16.dp,
                            )
                    },
                )

                // Spotify's Made For You playlists; a tap opens the playlist's page.
                HomeSection.MadeForYou -> MadeForYouSection(
                    playlists = madeForYou,
                    extractBackdropColors = shouldExtractBackdropColors,
                    onPlaylistClick = { playlist ->
                        onEntryClick(HomeEntryTarget.Playlist(playlist.mediaId.toString()))
                    },
                    frame = feedFrame,
                    shelfScrollEnabled = !editing,
                    modifier = remember(firstReveal) {
                        Modifier
                            .fillMaxWidth()
                            .stagedBeat(
                                progress = { firstReveal.payload },
                                rise = 16.dp,
                            )
                    },
                )

                // Every memory on a grid; a tap opens All Memories.
                HomeSection.MemoryGrid -> memoryLedger?.let { ledger ->
                    MemoryLedgerSection(
                        state = ledger,
                        extractBackdropColors = shouldExtractBackdropColors,
                        onOpen = onOpenMemoryLedger,
                        onAlbumClick = { album -> onAlbumClick(album.albumId, null) },
                        modifier = remember(firstReveal) {
                            Modifier
                                .fillMaxWidth()
                                .stagedBeat(
                                    progress = { firstReveal.payload },
                                    rise = 16.dp,
                                )
                        },
                    )
                }
            }
    }

    // Each section's cell moves with it between rows (HomeFeedCells); what every row reads besides
    // its own sections stays one instance, so a row a reorder step leaves alone skips.
    val feedCells = remember { HomeFeedCells<HomeFeedCellData> { section, place -> HomeFeedBlockCell(section, place) } }
    val feedRowEnv = remember(editDeps, cellFlips, spanDrag, unitDrag, density, itemSpacing, sectionPlacement, sectionTop, safeArea, feedCells, sectionBody) {
        HomeFeedRowEnv(
            deps = editDeps,
            flips = cellFlips,
            span = spanDrag,
            units = unitDrag,
            density = density,
            itemSpacing = itemSpacing,
            placement = sectionPlacement,
            sectionTop = sectionTop,
            safeArea = safeArea,
            cells = feedCells,
            body = sectionBody,
        )
    }
    val activitiesEmpty = activityEntries.isEmpty()

    Box(
        modifier = modifier
            .fillMaxSize()
            .onPlaced { coordinates ->
                targets.attachBox(coordinates)
                editListTargets.attachBox(coordinates)
                feedRefs.box = coordinates
            }
            // Any press stops the bar's scroll to the tray.
            .pointerInput(feedRefs) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    feedRefs.trayScroll?.cancel()
                }
            }
            .watchMemoryBubbleTouches(bubbleController)
            .homeEditGestures(
                controller = controller,
                motion = motion,
                press = press,
                engine = engine,
                hitTester = pageHitTest,
                feedback = editFeedback,
                isFlingInProgress = isFlingInProgress,
                specs = specs,
            )
            .seamTide(
                flow = seamFlow,
                color = pageColor,
                statusBarPx = statusBarPx,
            ) { if (engine.list.on) editListState.seamScrolledPx() else listState.seamScrolledPx() },
    ) {
        // The vote's flag is read in its own scope (see editAnimating).
        HomeFrameRateVote(active = editAnimating, modifier = Modifier.fillMaxSize()) {
            // A drag renders its live arrangement in place of the draft's: the order and pairs it will write.
            val drafted = controller.layoutToRender(resolvedLayout, twoColumn)
            val dragArrangement = engine.arrangement
            val liveLayout = remember(drafted, dragArrangement, twoColumn, feedUnseen) {
                dragArrangement?.let { drafted.withDrag(it, twoColumn, feedUnseen) } ?: drafted
            }
            // A drag in the pinched list leaves the feed under it alone: the feed lays the new
            // order out once, on the drop, not again on every step behind the list.
            val layout = if (engine.list.on) drafted else liveLayout
            val enabledOrder = layout.enabledSections
            // Derived, by value: a motion flag that leaves the blocks as they are (the
            // placeholders above a lifted block opening with none held back) recomposes nothing.
            // Keyed on every list hasContent reads: Home's tiers splice a block in on
            // its own, and one missing here would stay out (or stay in, empty).
            val blocks by remember(
                layout,
                editing,
                motion,
                widgetGrid,
                recentlyAddedTracks,
                recentlyAddedAlbums,
                rediscover,
                recentlyPlayed,
                playlists,
                otherProfileItems,
                madeForYou,
                echoes,
                lyricHighlights,
                lyricHighlightAvailable,
                nanoTestLog.isNotEmpty(),
                lyricIntro != null,
                memoryLedger,
            ) {
                derivedStateOf(structuralEqualityPolicy()) {
                    homeFeedBlocks(
                        layout = layout,
                        hiding = motion.hiding,
                        editing = editing,
                        held = motion.heldSection,
                        placeholdersAboveOpen = motion.placeholdersAboveOpen,
                        hasContent = { section ->
                            when (section) {
                                // Always there: its empty card says so.
                                HomeSection.Activities -> true
                                HomeSection.JumpBackIn -> widgetGrid.isNotEmpty()
                                HomeSection.RecentlyAdded -> recentlyAddedTracks.isNotEmpty() || recentlyAddedAlbums.isNotEmpty()
                                HomeSection.Rediscover -> homeEchoesHasContent(echoes, rediscover.size)
                                HomeSection.RecentlyPlayed -> recentlyPlayed.isNotEmpty()
                                HomeSection.YourPlaylists -> playlists.isNotEmpty()
                                HomeSection.OtherProfiles -> otherProfileItems.isNotEmpty()
                                HomeSection.LyricHighlight ->
                                    lyricIntro != null || lyricHighlights.isNotEmpty() || nanoTestLog.isNotEmpty()
                                HomeSection.MemoryGrid -> memoryLedger?.isEmpty == false
                                HomeSection.MadeForYou -> madeForYou.isNotEmpty()
                            }
                        },
                        available = { section -> section != HomeSection.LyricHighlight || lyricHighlightAvailable },
                    )
                }
            }
            val blockBySection = remember(blocks) { blocks.associateBy { it.section } }
            val feedRows = remember(blocks, layout, twoColumn) {
                homeFeedRows(blocks.map { it.section }, layout.pairs, twoColumn)
            }
            // A pair swapping sides keeps its item (and both cells' content): HomeRowKeys.
            val feedRowKeys = rememberHomeRowKeys(feedRows)
            val trayMounted = motion.trayMounted
            // A section this device can't fill (「歌词一句」 without Gemini Nano) isn't offered in the tray either.
            val hiddenSections = layout.hiddenSections.filter { it != HomeSection.LyricHighlight || lyricHighlightAvailable }
            val allHidden = enabledOrder.none { it != HomeSection.LyricHighlight || lyricHighlightAvailable }
            val feedKeys = homeFeedKeys(blocks, trayMounted, hiddenSections, allHidden)
            // The pinched list's rows: every section the feed can show, as the feed pairs them.
            val listRows = remember(liveLayout, twoColumn, feedUnseen) {
                homeFeedRows(liveLayout.enabledSections.filterNot { it in feedUnseen }, liveLayout.pairs, twoColumn)
            }
            // A pair trading sides in the list keeps its item, as in the feed (HomeRowKeys).
            val listRowKeys = rememberHomeRowKeys(listRows)
            SideEffect {
                controller.twoColumn = twoColumn
                controller.feedUnseen = feedUnseen
                feedRefs.listPairs = listRows.filterIsInstance<HomeFeedRow.Halves>().associate { it.left to it.right }
                feedRefs.listRowCount = listRows.size
                feedRefs.listRowKeys = listRowKeys
                val displayed = blocks.map { it.section }
                if (motion.displayed != displayed) motion.displayed = displayed
                feedRefs.keys = feedKeys
                feedRefs.pairs = feedRows.filterIsInstance<HomeFeedRow.Halves>().associate { it.left to it.right }
                feedRefs.rowKeys = feedRowKeys
                cellFlips.box = { feedRefs.box }
                val rowOf = feedRows.flatMap { row -> row.sections().map { it to row.first } }.toMap()
                if (cellFlips.rowOf != rowOf) cellFlips.rowOf = rowOf
                cellFlips.retain(displayed)
                unitDrag.info = if (!twoColumn) {
                    { null }
                } else {
                    val rowsNow = feedRows
                    val layoutNow = layout
                    ({ section ->
                        rowsNow.firstOrNull { section in it.sections() }?.let { row ->
                            HomeUnitInfo(
                                row = row.sections().toSet(),
                                units = layoutNow.unitsOf(row),
                                range = homeRowUnitRange(row.first, (row as? HomeFeedRow.Halves)?.right),
                            )
                        }
                    })
                }
                spanDrag.info = if (!twoColumn) {
                    { null }
                } else {
                    val rowsNow = feedRows
                    val orderNow = enabledOrder
                    val gapPx = with(density) { HomeSpanTokens.ColumnGap.toPx() }
                    ({ section ->
                        homeSpanInfoOf(section, rowsNow, orderNow, with(density) { feedFrame.contentWidth.toPx() }, gapPx)
                    })
                }
            }
            // The presets the sections' content reads (HomeSectionPresets), as this layout has them.
            feedLayout.value = layout

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .feedFrameWidth(feedFrame)
                    .onSizeChanged { containerHeightPx = it.height.toFloat().coerceAtLeast(1f) }
                    .seamDissolveViewport(
                        top = SeamTop.FadeText,
                        topInset = statusBarTop + SeamDissolveTokens.TideRest,
                        flow = seamFlow,
                        background = seamBackground,
                        remainingPx = { listState.seamRemainingPx() },
                    ) { listState.seamScrolledPx() }
                    .nestedScroll(pullToMemoriesConnection),
                // The landscape Button Group lives in the left cutout band, not at
                // the bottom: only the nav bar needs clearing there. No top
                // padding: the header carries it.
                contentPadding = remember(feedFrame, isLandscapePhone, navBarBottom) {
                    FeedFramePadding(
                        frame = feedFrame,
                        top = 0.dp,
                        bottom = (if (isLandscapePhone) 16.dp else 108.dp) + navBarBottom,
                    )
                },
                verticalArrangement = remember(plateLook, itemSpacing) {
                    if (plateLook.variant == HomePlateVariant.V1) {
                        HomePlateSpacing(plateLook, itemSpacing)
                    } else {
                        Arrangement.spacedBy(itemSpacing)
                    }
                },
            ) {
                // The page header (title + nav icons) is pinned above the reorderable
                // sections — it's chrome, not a section.
                item(key = HomeHeaderKey) {
                    HomeContentHeader(
                        compact = isLandscapePhone,
                        bubbleController = bubbleController,
                        onNavigateToSettings = onNavigateToSettings,
                        activeAccount = activeAccount,
                        onOpenAccounts = onOpenAccounts,
                        accountButtonHidden = accountButtonHidden,
                        onAccountAnchor = onAccountAnchor,
                        accountNeedsReconnect = accountNeedsReconnect,
                        accountQuickSwitch = accountQuickSwitch,
                        onNavigateToMemories = onNavigateToMemories,
                        memoriesHintProgress = memoriesHintProgress,
                        memoryPill = memoryPill,
                        memoryDeck = memoryDeck,
                        spotifyElsewhere = spotifyElsewhere,
                        spotifyElsewhereUp = spotifyElsewhereUp,
                        onSpotifyElsewhereClick = onSpotifyElsewhereClick,
                        // The pill surfaces on the feed's last launch beat.
                        memoryPillReveal = { firstReveal.payload },
                        extractBackdropColors = shouldExtractBackdropColors,
                        onOpenMemoryFocus = { sessionId -> onOpenMemoryFocusState.value(sessionId) },
                        editProgress = controller.progressReader,
                        editTargets = targets,
                        editHint = controller.sessionHints.showHeaderHint,
                        onEnterEdit = { controller.enter(null, lifted = false) },
                        editEngine = engine,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                // Data-driven feed: each section the user keeps on, in their order,
                // each one an edit block. In two columns a pair shares one row
                // (one item, keyed by its left half; a pair that swaps sides keeps its key).
                for (row in feedRows) {
                    item(key = feedRowKeys.itemKey(row.first), contentType = feedRowKeys.contentType(row.first)) {
                        // Everything per row as plain values: a row a step leaves where it was skips.
                        val cellOf = { section: HomeSection ->
                            homeFeedCellInfo(section, blockBySection, enabledOrder, activitiesEmpty)
                        }
                        HomeFeedRowItem(
                            row = row,
                            units = layout.unitsOf(row),
                            twoColumn = twoColumn,
                            left = cellOf(row.first),
                            right = (row as? HomeFeedRow.Halves)?.let { cellOf(it.right) },
                            env = feedRowEnv,
                        )
                    }
                }

                // Editing: the Hidden tray, Show and Reset. Otherwise the way in,
                // after the all-hidden card when nothing is left on.
                if (trayMounted) {
                    homeEditTrayItems(
                        hidden = hiddenSections,
                        newBadges = controller.sessionHints.newBadges,
                        canReset = controller.canReset,
                        deps = editDeps,
                        placementSpec = sectionPlacement,
                        itemSpacing = itemSpacing,
                    )
                } else {
                    if (allHidden) {
                        homeAllHiddenItem(
                            placementSpec = sectionPlacement,
                            alpha = { motion.footerAlpha.value },
                        )
                    }
                    // The desktop shell has Edit Home in Home's header (and the account card).
                    if (!desktopShell) homeEditFooterEntry(
                        newBadge = footerNewBadge,
                        deps = editDeps,
                        onEnter = { controller.enter(motion.displayed.lastOrNull(), lifted = false) },
                        placementSpec = sectionPlacement,
                    )
                }
            }
            // The pinched list over the feed, inside the tide.
            HomeEditList(
                deps = editDeps,
                listState = editListState,
                rows = listRows,
                rowKeys = listRowKeys,
                hidden = hiddenSections,
                newBadges = controller.sessionHints.newBadges,
                canReset = controller.canReset,
                covers = stripCovers,
                targets = editListTargets,
                background = seamBackground.colors,
                contentPadding = remember(feedFrame, isLandscapePhone, navBarBottom, safeTopPx, density) {
                    FeedFramePadding(
                        frame = feedFrame,
                        top = with(density) { safeTopPx.toDp() },
                        bottom = (if (isLandscapePhone) 16.dp else 108.dp) + navBarBottom,
                    )
                },
                listModifier = Modifier.feedFrameWidth(feedFrame),
            )
            if (bubbleController != null) {
                MemoryBubbleOverlay(
                    pill = memoryPill,
                    controller = bubbleController,
                    hintProgress = memoriesHintProgress,
                    // It speaks once the feed's launch reveal has landed.
                    revealProgress = { firstReveal.payload },
                    scrolledPx = { listState.seamScrolledPx() },
                    // Spotify's pill has the header for its 5 s: the bubble keeps quiet.
                    covered = homeCovered || spotifyElsewhereUp,
                    extractBackdropColors = shouldExtractBackdropColors,
                    onOpenMemoryFocus = { sessionId -> onOpenMemoryFocusState.value(sessionId) },
                    onNavigateToMemories = onNavigateToMemories,
                    modifier = Modifier.matchParentSize(),
                    editProgress = controller.progressReader,
                    editing = editing,
                )
            }
        }
    }
}

/** One section the feed renders; [placeholder] = empty, shown while editing. */
@Immutable
internal data class HomeFeedBlock(val section: HomeSection, val placeholder: Boolean)

/**
 * The sections the feed renders, in [layout] order: the enabled ones, plus
 * those still fading out after Hide ([hiding]). Outside edit mode a section
 * with nothing to show is skipped ([hasContent]; Activities always has its
 * empty card). While [editing] it becomes a placeholder — except one above
 * the block lifted at entry ([held]) until [placeholdersAboveOpen], so the
 * lifted block isn't pushed from under the finger (spec §2.1.4-7).
 */
internal fun homeFeedBlocks(
    layout: HomeLayout,
    hiding: Set<HomeSection>,
    editing: Boolean,
    held: HomeSection?,
    placeholdersAboveOpen: Boolean,
    hasContent: (HomeSection) -> Boolean,
    // False for a section this device can never fill: no block, not even a placeholder while editing.
    available: (HomeSection) -> Boolean = { true },
): List<HomeFeedBlock> {
    val heldIndex = layout.sections.indexOfFirst { it.section == held }
    return layout.sections.mapIndexedNotNull { index, state ->
        val section = state.section
        when {
            !available(section) -> null
            !state.enabled && section !in hiding -> null
            hasContent(section) -> HomeFeedBlock(section, placeholder = false)
            !editing -> null
            !placeholdersAboveOpen && index < heldIndex -> null
            else -> HomeFeedBlock(section, placeholder = true)
        }
    }
}

/**
 * The feed's item keys, in the order the list emits them: the header, the
 * [blocks], then the tray while [trayMounted], else the all-hidden card (for
 * [allHidden]) and the footer entry.
 */
internal fun homeFeedKeys(
    blocks: List<HomeFeedBlock>,
    trayMounted: Boolean,
    hidden: List<HomeSection>,
    allHidden: Boolean,
): List<Any> = buildList {
    add(HomeHeaderKey)
    blocks.forEach { add(sectionItemKey(it.section)) }
    if (trayMounted) {
        add(TrayTitleKey)
        hidden.forEach { add(homeEditTrayRowKey(it)) }
        add(TrayFooterKey)
    } else {
        if (allHidden) add(AllHiddenKey)
        add(FooterEntryKey)
    }
}

/** One cell of a feed row: its section, where it stands in the order, and how its block looks. */
@Immutable
internal data class HomeFeedCellInfo(
    val section: HomeSection,
    val displayIndex: Int,
    val displayCount: Int,
    val placeholder: Boolean,
    /** No cards to sway: the block turns as one. */
    val wholeBlockWiggle: Boolean,
)

/**
 * [section]'s cell in the feed: its index in [enabledOrder] (0 when absent) and its size,
 * its block's look; null when no block renders it. [activitiesEmpty]:
 * Activities shows its empty card. Pure.
 */
internal fun homeFeedCellInfo(
    section: HomeSection,
    blocks: Map<HomeSection, HomeFeedBlock>,
    enabledOrder: List<HomeSection>,
    activitiesEmpty: Boolean,
): HomeFeedCellInfo? {
    val block = blocks[section] ?: return null
    return HomeFeedCellInfo(
        section = section,
        displayIndex = enabledOrder.indexOf(section).coerceAtLeast(0),
        displayCount = enabledOrder.size,
        placeholder = block.placeholder,
        wholeBlockWiggle = block.placeholder || (section == HomeSection.Activities && activitiesEmpty),
    )
}

/** [section]'s cell among a row's [left] and [right] ones; null when neither is it. Pure. */
internal fun homeFeedRowCell(section: HomeSection, left: HomeFeedCellInfo?, right: HomeFeedCellInfo?): HomeFeedCellInfo? =
    left?.takeIf { it.section == section } ?: right?.takeIf { it.section == section }

/** Each section's row preset as derived state: a read recomposes only when that section's preset changes. */
@Stable
private class HomeSectionPresets(private val layout: () -> HomeLayout) {
    private val presets = HashMap<HomeSection, State<HomeRowPreset>>()

    fun of(section: HomeSection): HomeRowPreset =
        presets.getOrPut(section) { derivedStateOf { layout().rowsOf(section) } }.value
}

/** What every feed row reads that no reorder changes: one instance, so a row a step leaves alone skips. */
@Stable
private class HomeFeedRowEnv(
    val deps: HomeEditDeps,
    val flips: HomeCellFlips,
    val span: HomeSpanDrag,
    val units: HomeUnitDrag,
    val density: Density,
    val itemSpacing: Dp,
    val placement: () -> FiniteAnimationSpec<IntOffset>?,
    val sectionTop: (HomeSection) -> Float?,
    val safeArea: () -> HomeEditSafeArea,
    val cells: HomeFeedCells<HomeFeedCellData>,
    val body: @Composable (HomeSection) -> Unit,
)

/** What a feed cell shows: its block, and what every cell reads. Plain values: equal for a cell a step leaves alone. */
@Immutable
private data class HomeFeedCellData(val cell: HomeFeedCellInfo, val env: HomeFeedRowEnv)

/**
 * One feed row's item: its sections' cells ([HomeFeedCells]), each an edit
 * block ([HomeEditBlock]) around its content. Every argument is a plain
 * value, equal for a row a drag step leaves as it was, so only the rows that
 * change recompose.
 */
@Composable
private fun LazyItemScope.HomeFeedRowItem(
    row: HomeFeedRow,
    units: Int,
    twoColumn: Boolean,
    left: HomeFeedCellInfo?,
    right: HomeFeedCellInfo?,
    env: HomeFeedRowEnv,
) {
    val deps = env.deps
    val engine = deps.engine
    val motion = deps.motion
    val specs = deps.specs
    // Two columns: the row is exactly its unit count tall, or the drag's live height. Keyed by the
    // row's sections, not their sides: a pair swapping sides hands its cells the same grid (a new
    // one would recompose everything in both that reads it).
    val sections = remember(row) { row.sections().toSet() }
    // The row holds the dragged block: only its row recomposes as a drag starts or ends.
    val carried by remember(row, engine) { derivedStateOf { engine.carries(row) } }
    val grid = if (twoColumn) {
        remember(sections, units, env.units, env.density) {
            HomeGridHeight(units) {
                env.units.liveHeightPx(sections) ?: env.density.homeGridHeightPx(units).roundToInt()
            }
        }
    } else {
        null
    }
    HomeFeedRowLayout(
        row = row,
        span = env.span,
        gap = HomeSpanTokens.ColumnGap,
        flips = if (twoColumn) env.flips else null,
        grid = grid,
        onTop = { engine.onTopSection },
        cells = env.cells,
        data = { section -> homeFeedRowCell(section, left, right)?.let { HomeFeedCellData(it, env) } },
        modifier = Modifier
            .animateItem(
                // A section edit mode shows fades in by its own alpha (critique 10);
                // one moving here from another row moves instead (HomeCellFlips).
                fadeInSpec = if (row.first in motion.showing || env.flips.moved(row.first, row.first)) {
                    null
                } else {
                    specs.effectsIn
                },
                // The dragged block's row places at once (the block follows the finger);
                // every other row makes way on the spring. No spec at all for it, not a snap:
                // a snap lands a frame late, and the block drew at the row's old place for a
                // frame (its layer already offset from the new one) on every step.
                placementSpec = if (carried) {
                    null
                } else {
                    env.placement()?.let { base ->
                        remember(base, row) { GatedPlacementSpec(base) { engine.carries(row) } }
                    }
                },
                // Two columns while editing: a row that goes (a pair forming) hands its cell to
                // another row (HomeFeedCells); one kept fading out would still hold it, and the
                // new row would compose the cell afresh beside the fading one.
                fadeOutSpec = if (twoColumn && deps.controller.isEditing) null else specs.effectsOut,
            )
            // The carried block draws over the rows it crosses, the ones the edge scroll brings under
            // it included, from its lift until it has landed.
            .dragZIndex { if (engine.drawsOnTop(row)) 1f else 0f },
    )
}

/** A feed cell's edit block around its section's content, all of it read from [place]. */
@Composable
private fun HomeFeedBlockCell(section: HomeSection, place: HomeFeedCellPlace<HomeFeedCellData>) {
    val cell = place.data.cell
    val env = place.data.env
    val rowKey = place.rowKey
    // One instance per section and body: a new lambda each time this cell recomposes (its index
    // changing in a step) would recompose the section's whole content with it.
    val body = env.body
    val content: @Composable () -> Unit = remember(body, section) { { body(section) } }
    HomeEditBlock(
        section = section,
        displayIndex = cell.displayIndex,
        displayCount = cell.displayCount,
        deps = env.deps,
        placeholder = cell.placeholder,
        wholeBlockWiggle = cell.wholeBlockWiggle,
        itemSpacing = env.itemSpacing,
        blockTopInBox = { env.sectionTop(rowKey) },
        safeArea = env.safeArea,
        content = content,
    )
}

/** A section's item key: edit mode reads the section back from it (`HomeSection.fromId`). */
private fun sectionItemKey(section: HomeSection): String = homeSectionItemKey(section)

private const val HomeHeaderKey = "home-header"

// A page margin of 12dp gives V1 its least outset (8dp): what two halves 20dp apart leave room for.
private val TwoColumnPlateMargin = 12.dp

// P this close to rest counts as still (port sheet §2.5).
private const val EditAnimatingFloor = .001f

/**
 * The page's content under a high frame-rate vote while [active]. The flag
 * is read here, in this scope only, so a flip never recomposes [content].
 * The vote stays in the chain and only its category changes: adding or
 * dropping it adds or drops a layer over the whole feed, which repaints it
 * and resends its semantics (a long content-capture pass) right as a carry
 * starts or ends.
 */
@Composable
private fun HomeFrameRateVote(
    active: () -> Boolean,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val category = if (active()) FrameRateCategory.High else FrameRateCategory.Default
    Box(modifier.preferredFrameRate(category), content = content)
}

/** Plain references the edit layer reads at events and in draw; never state, never composed. */
private class HomeFeedRefs {
    /** The page Box, the space every edit geometry lives in. */
    var box: LayoutCoordinates? = null

    /** The item keys the list emits, in order (published after each composition). */
    var keys: List<Any> = emptyList()

    /** The pinched list's pairs (two columns), left → right, and its row count (published after each composition). */
    var listPairs: Map<HomeSection, HomeSection> = emptyMap()
    var listRowCount: Int = 0

    /** The pinched list's row item keys (published after each composition). */
    var listRowKeys: HomeRowKeys = HomeRowKeys.Initial

    /** The bar's Add scrolling to the tray; any press stops it. */
    var trayScroll: Job? = null

    /** Two columns: the pairs laid out side by side, left → right (published after each composition). */
    var pairs: Map<HomeSection, HomeSection> = emptyMap()

    /** The feed rows' item keys (published after each composition). */
    var rowKeys: HomeRowKeys = HomeRowKeys.Initial
}

/** The item top of the row [section] heads, in the page Box; null when not laid out (the list sits at the Box origin). */
private fun LazyListState.sectionItemTop(section: HomeSection, rowKeys: HomeRowKeys): Float? {
    val info = layoutInfo
    return info.visibleItemsInfo.firstOrNull { rowKeys.firstOf(it.key) == section }
        ?.let { (it.offset - info.viewportStartOffset).toFloat() }
}

/**
 * The item gaps between the feed's first visible item (the one the list holds
 * in place) and [section]'s block; 0 when the block isn't laid out.
 */
private fun LazyListState.gapsAboveSection(section: HomeSection, rowKeys: HomeRowKeys): Int {
    val item = layoutInfo.visibleItemsInfo.firstOrNull { rowKeys.firstOf(it.key) == section } ?: return 0
    return (item.index - firstVisibleItemIndex).coerceAtLeast(0)
}

/** [section]'s block shows between the status tide and the bar (proto inViewport). */
private fun LazyListState.sectionInSafeArea(section: HomeSection, safe: HomeEditSafeArea, rowKeys: HomeRowKeys): Boolean {
    val info = layoutInfo
    val item = info.visibleItemsInfo.firstOrNull { rowKeys.firstOf(it.key) == section } ?: return false
    val top = (item.offset - info.viewportStartOffset).toFloat()
    return top + item.size > safe.top && top < safe.bottom
}

private val HomeMomentEntry.isHeroCandidate: Boolean
    get() = entityType == ActivityEntityType.ALBUM.name || entityType == ActivityEntityType.PLAYLIST.name

/** The entity backdrop shapes a strip's covers sit in (the cards' own: Bun, Circle, Ghostish). */
@Immutable
private class HomeStripShapes(val album: Shape, val song: Shape, val playlist: Shape) {
    fun of(kind: WidgetShapeKind): Shape = when (kind) {
        WidgetShapeKind.Album -> album
        WidgetShapeKind.Song -> song
        WidgetShapeKind.Playlist -> playlist
        WidgetShapeKind.Artist -> CircleShape
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun rememberHomeStripShapes(): HomeStripShapes {
    val album = MaterialShapes.Bun.toShape()
    val song = MaterialShapes.Circle.toShape()
    val playlist = MaterialShapes.Ghostish.toShape()
    return remember(album, song, playlist) { HomeStripShapes(album, song, playlist) }
}

/**
 * A section's strip covers (port sheet §4.4): the first three it shows.
 * Activities: the hero, then the next two entries; Jump Back In: the memory
 * card, then the next two; Recently Added: its first albums, else its
 * tracks (Thumb); Rediscover: its first three.
 */
private fun homeStripCovers(
    section: HomeSection,
    activityEntries: List<HomeMomentEntry>,
    widgetGrid: List<HomeWidgetCard>,
    albums: List<Album>,
    tracks: List<Track>,
    rediscover: List<HomeRediscoverItem>,
    playlists: List<LibraryPlaylist>,
    recentlyPlayed: List<Album>,
    otherProfileItems: List<OtherProfileItem>,
    madeForYou: List<MadeForYouPlaylist>,
    echoes: HomeEchoes?,
    lyricHighlights: List<HomeLyricHighlight>,
    memoryLedger: MemoryLedgerState?,
    buildCoverArtUrl: (String) -> String,
    shapes: HomeStripShapes,
): List<StripCover> {
    val count = HomeEditTokens.StripCoverCount
    return when (section) {
        HomeSection.Activities -> {
            val hero = activityEntries.firstOrNull { it.isHeroCandidate }
            (listOfNotNull(hero) + activityEntries.filterNot { it === hero }).take(count).map { entry ->
                stripCover(entry.coverArtUrl, shapes.of(widgetShapeKindForActivity(entry.entityType)))
            }
        }
        HomeSection.JumpBackIn -> {
            val memory = widgetGrid.firstOrNull { it.target is HomeWidgetTarget.MemoryFocus }
            (listOfNotNull(memory) + widgetGrid.filterNot { it === memory }).take(count).map { card ->
                stripCover(card.coverArtUrl, shapes.of(card.entityType.toWidgetShapeKind()))
            }
        }
        HomeSection.RecentlyAdded -> if (albums.isNotEmpty()) {
            albums.take(count).map { stripCover(resolveHomeCoverArtUrl(it.coverArt, buildCoverArtUrl), shapes.album) }
        } else {
            tracks.take(count).map { track ->
                stripCover(recentlyAddedTrackCoverUrl(track, buildCoverArtUrl), YoinArtworkShapes.Thumb)
            }
        }
        // 回响 holds this slot: today's echoes, or Rediscover's picks on a day with none.
        HomeSection.Rediscover -> {
            val cards = echoes?.copy?.all.orEmpty()
            if (cards.isNotEmpty()) {
                cards.take(count).map { card ->
                    stripCover(echoes?.coverUrls?.get(card.key), if (card.song) shapes.song else shapes.album)
                }
            } else {
                rediscover.take(count).map { item ->
                    stripCover(item.coverArtUrl, if (item.song != null) shapes.song else shapes.album)
                }
            }
        }
        HomeSection.RecentlyPlayed -> recentlyPlayed.take(count).map { album ->
            stripCover(resolveHomeCoverArtUrl(album.coverArt, buildCoverArtUrl), shapes.album)
        }
        HomeSection.YourPlaylists -> playlists.take(count).map { playlist ->
            stripCover(resolveHomeCoverArtUrl(playlist.coverArt, buildCoverArtUrl), shapes.playlist)
        }
        HomeSection.OtherProfiles -> otherProfileItems.take(count).map { item ->
            stripCover(
                item.coverUrl,
                if (item.kind == OtherProfileItem.Kind.Playlist) shapes.playlist else shapes.album,
            )
        }
        HomeSection.LyricHighlight -> lyricHighlights.take(count).map { card ->
            stripCover(resolveHomeCoverArtUrl(CoverRef.fromStorageKey(card.coverKey), buildCoverArtUrl), shapes.song)
        }
        // The albums the latest memories are about, newest first.
        HomeSection.MemoryGrid -> memoryLedger?.entries.orEmpty()
            .mapNotNull { entry -> entry.album?.let { memoryLedger?.coverUrls?.get(it.key) } }
            .distinct()
            .take(count)
            .map { url -> stripCover(url, shapes.album) }
        HomeSection.MadeForYou -> madeForYou.take(count).map { stripCover(it.imageUrl, shapes.playlist) }
    }
}

@Composable
private fun HomeContentHeader(
    onNavigateToSettings: () -> Unit,
    activeAccount: ProfileCard?,
    onOpenAccounts: () -> Unit,
    accountButtonHidden: Boolean,
    onAccountAnchor: (Rect) -> Unit,
    accountNeedsReconnect: Boolean,
    accountQuickSwitch: HomeAccountQuickSwitch?,
    onNavigateToMemories: () -> Unit,
    memoriesHintProgress: () -> Float,
    // Edit mode's P (read in draw and layout only), its hit targets, and the
    // TalkBack way in from the title.
    editProgress: () -> Float,
    editTargets: HomeEditTargets,
    onEnterEdit: () -> Unit,
    modifier: Modifier = Modifier,
    // Edit mode's list ⇄ full layout switch over Settings (null: none, e.g. previews).
    editEngine: HomeDragEngine? = null,
    // Unused. The reorder hint no longer draws.
    editHint: Boolean = false,
    // Non-null = the Memories entry is the safe-area bubble overlay: the
    // header only reports the span it leaves between the title and Settings.
    bubbleController: MemoryBubbleController? = null,
    memoryPill: HomeMemoryPill? = null,
    memoryDeck: List<MemoryDeckCard> = emptyList(),
    memoryPillReveal: () -> Float = { 1f },
    spotifyElsewhere: SpotifyElsewhere? = null,
    spotifyElsewhereUp: Boolean = false,
    onSpotifyElsewhereClick: (SpotifyElsewhere) -> Unit = {},
    extractBackdropColors: Boolean = false,
    onOpenMemoryFocus: (sessionId: Long) -> Unit = {},
    // Landscape handset: a 28sp title (LandscapeHome).
    compact: Boolean = false,
) {
    val haptics = rememberYoinHaptics()
    // Edit mode fades the icons out over the first half of P; they stay
    // composed (the row keeps its 48dp) and stop taking input and focus.
    val iconsEnabled = rememberHomeEditIconsEnabled(editProgress)
    val iconSemantics = if (iconsEnabled) Modifier else Modifier.clearAndSetSemantics {}
    if (LocalDesktopShell.current) {
        HomeDesktopHeader(
            editProgress = editProgress,
            editTargets = editTargets,
            onEnterEdit = onEnterEdit,
            iconsEnabled = iconsEnabled,
            editEngine = editEngine,
            memoryPill = memoryPill,
            memoryDeck = memoryDeck,
            memoriesHintProgress = memoriesHintProgress,
            memoryPillReveal = memoryPillReveal,
            extractBackdropColors = extractBackdropColors,
            onOpenMemoryFocus = onOpenMemoryFocus,
            onNavigateToMemories = onNavigateToMemories,
            modifier = modifier,
        )
        return
    }
    Row(
        modifier = modifier
            // The page the Memories arrow centres on.
            .memoryBubblePage(bubbleController)
            .topBarsPadding()
            .padding(top = 12.dp)
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val titleStyle = MaterialTheme.typography.let { if (compact) it.headlineSmall else it.headlineMedium }
        // Single header row: "Home" on the left (morphing to "Edit Home" through P) and
        // the greeting right-aligned beside the account button.
        val greeting = rememberHomeGreeting()
        // Spotify's pill stands over the greeting for its 5 s: the greeting steps aside on the effects spring.
        val spotifyAway by animateFloatAsState(
            targetValue = if (spotifyElsewhereUp) 1f else 0f,
            animationSpec = YoinMotion.effectsSpring(),
            label = "greetingAway",
        )
        HomeGreetingTitle(
            greeting = greeting,
            editProgress = editProgress,
            onEnterEdit = onEnterEdit,
            compact = compact,
            // The Memories bubble takes the title's place when it speaks.
            modifier = Modifier
                .memoryBubbleTitle(bubbleController)
                .padding(end = HomeHeaderTitleBreathing),
        )
        if (bubbleController != null) {
            // The bubble overlay hangs inside this span, over the greeting, which gives way as it unrolls.
            Box(
                modifier = Modifier
                    .weight(1f)
                    .memoryBubbleFreeSpan(bubbleController),
                contentAlignment = Alignment.CenterEnd,
            ) {
                // Said once: it slides off to the right as the bubble's mark first comes out, and stays away.
                HomeGreetingLine(
                    greeting = greeting,
                    editProgress = editProgress,
                    away = { spotifyAway },
                    slide = rememberHomeGreetingSlide(bubbleController, greeting),
                    modifier = Modifier.padding(end = HomeGreetingEndGap),
                )
                HomeEditHeaderHint(progress = editProgress, visible = editHint, titleStyle = titleStyle)
                HomeSpotifyElsewherePill(
                    elsewhere = spotifyElsewhere,
                    visible = spotifyElsewhereUp,
                    onClick = onSpotifyElsewhereClick,
                    modifier = Modifier.then(iconSemantics),
                )
            }
        } else {
            // The Memories entry takes what the title, the greeting and Settings leave, and
            // picks the pill form that fits it (HomeMemoryPill's fit rule).
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    HomeGreetingLine(
                        greeting = greeting,
                        editProgress = editProgress,
                        away = { spotifyAway },
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .padding(end = HomeGreetingEndGap),
                    )
                    HomeMemoryEntry(
                        pill = memoryPill,
                        hintProgress = memoriesHintProgress,
                        revealProgress = memoryPillReveal,
                        extractBackdropColors = extractBackdropColors,
                        onOpenMemoryFocus = onOpenMemoryFocus,
                        onNavigateToMemories = onNavigateToMemories,
                        modifier = Modifier
                            .homeEditExclusion(editTargets, MemoriesEntryTarget) { iconsEnabled }
                            .homeEditHeaderIcon(editProgress)
                            .then(iconSemantics),
                    )
                }
                HomeEditHeaderHint(progress = editProgress, visible = editHint, titleStyle = titleStyle)
                // Spotify's pill stands over the Memories entry for its 5 s.
                HomeSpotifyElsewherePill(
                    elsewhere = spotifyElsewhere,
                    visible = spotifyElsewhereUp,
                    onClick = onSpotifyElsewhereClick,
                    modifier = Modifier.then(iconSemantics),
                )
            }
        }
        Spacer(modifier = Modifier.width(2.dp))
        val headerControl = Modifier
            .homeEditExclusion(editTargets, SettingsTarget) { iconsEnabled }
            .homeEditHeaderIcon(editProgress)
            .seamFade()
            .then(iconSemantics)
        // Edit mode puts the list ⇄ full layout switch where Settings fades out.
        val editIconsShown = rememberHomeEditOnlyIconsShown(editProgress)
        val editIconsEnabled = rememberHomeEditOnlyIconsEnabled(editProgress)
        Box(contentAlignment = Alignment.Center) {
            if (activeAccount != null) {
                // The account in use; its switcher has Settings in it.
                HomeAccountButton(
                    card = activeAccount,
                    onClick = onOpenAccounts,
                    enabled = iconsEnabled,
                    hidden = accountButtonHidden,
                    onAvatarPositioned = onAccountAnchor,
                    needsReconnect = accountNeedsReconnect,
                    quickSwitch = accountQuickSwitch,
                    modifier = headerControl,
                )
            } else {
                IconButton(
                    onClick = {
                        haptics.performContextClick()
                        onNavigateToSettings()
                    },
                    enabled = iconsEnabled,
                    modifier = headerControl.handPointer(enabled = iconsEnabled),
                ) {
                    Icon(
                        imageVector = YoinSymbols.Settings,
                        contentDescription = stringResource(R.string.home_cd_settings),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (editEngine != null && editIconsShown) {
                HomeEditViewToggle(
                    engine = editEngine,
                    targets = editTargets,
                    enabled = editIconsEnabled,
                    modifier = Modifier
                        .homeEditOnlyHeaderIcon(editProgress)
                        .seamFade(),
                )
            }
        }
    }
}

/** Between the greeting's last letter and the account button. */
private val HomeGreetingEndGap = 8.dp

/**
 * Home's header in the desktop shell (owner 2026-12-03): no "Home" title and
 * no greeting (the title row has a small one beside the account), just the
 * Memories entry — its latest covers as a fanned hand of cards
 * ([HomeMemoryDeck]) beside the pill — and a compact Edit Home key. In edit mode the "Edit Home"
 * title and the list ⇄ full switch come in where they do on a phone.
 */
@Composable
private fun HomeDesktopHeader(
    editProgress: () -> Float,
    editTargets: HomeEditTargets,
    onEnterEdit: () -> Unit,
    iconsEnabled: Boolean,
    editEngine: HomeDragEngine?,
    memoryPill: HomeMemoryPill?,
    memoryDeck: List<MemoryDeckCard>,
    memoriesHintProgress: () -> Float,
    memoryPillReveal: () -> Float,
    extractBackdropColors: Boolean,
    onOpenMemoryFocus: (sessionId: Long) -> Unit,
    onNavigateToMemories: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberYoinHaptics()
    val iconSemantics = if (iconsEnabled) Modifier else Modifier.clearAndSetSemantics {}
    Row(
        modifier = modifier
            .padding(top = 12.dp)
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            Row(verticalAlignment = Alignment.CenterVertically) {
            HomeMemoryDeck(
                cards = memoryDeck,
                onOpenMemoryFocus = onOpenMemoryFocus,
                onNavigateToMemories = onNavigateToMemories,
                modifier = Modifier
                    .homeEditExclusion(editTargets, MemoriesEntryTarget) { iconsEnabled }
                    .homeEditHeaderIcon(editProgress)
                    .padding(end = 12.dp)
                    .then(iconSemantics),
            )
            HomeMemoryEntry(
                pill = memoryPill,
                hintProgress = memoriesHintProgress,
                revealProgress = memoryPillReveal,
                extractBackdropColors = extractBackdropColors,
                onOpenMemoryFocus = onOpenMemoryFocus,
                onNavigateToMemories = onNavigateToMemories,
                modifier = Modifier
                    .homeEditExclusion(editTargets, MemoriesEntryTarget) { iconsEnabled }
                    .homeEditHeaderIcon(editProgress)
                    .then(iconSemantics),
            )
            }
            // "Edit Home" only while editing.
            HomeEditHeaderTitle(
                progress = editProgress,
                style = MaterialTheme.typography.headlineSmall,
                onEnterEdit = onEnterEdit,
                modifier = Modifier.graphicsLayer { alpha = editProgress().coerceIn(0f, 1f) },
            )
        }
        val editIconsShown = rememberHomeEditOnlyIconsShown(editProgress)
        val editIconsEnabled = rememberHomeEditOnlyIconsEnabled(editProgress)
        Box(contentAlignment = Alignment.Center) {
            TextButton(
                onClick = {
                    haptics.performContextClick()
                    onEnterEdit()
                },
                enabled = iconsEnabled,
                modifier = Modifier
                    .homeEditExclusion(editTargets, SettingsTarget) { iconsEnabled }
                    .homeEditHeaderIcon(editProgress)
                    .handPointer(enabled = iconsEnabled)
                    .then(iconSemantics),
            ) {
                Icon(imageVector = YoinSymbols.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.home_edit_action_header))
            }
            if (editEngine != null && editIconsShown) {
                HomeEditViewToggle(
                    engine = editEngine,
                    targets = editTargets,
                    enabled = editIconsEnabled,
                    modifier = Modifier.homeEditOnlyHeaderIcon(editProgress),
                )
            }
        }
    }
}

// The header's controls, as edit-mode exclusions: presses on them stay theirs.
private const val SettingsTarget = "gear"
private const val MemoriesEntryTarget = "memories"

// Activities bento: four recent activities of decreasing prominence (full-width hero,
// small square + wide card row, and a single-line strip). Each card's
// container is tonally derived from its own cover art, echoing the mockup's
// per-card colour washes.

/** One bento composition with the entries it seats — the outgoing layer keeps its own while it fades. */
private data class BentoContent(
    val spec: ActivityBentoSpec,
    val hero: HomeMomentEntry?,
    val candidates: List<HomeMomentEntry>,
    // The row preset (D1). Not part of the crossfade's key: a preset change
    // updates in place (edit mode's resize interpolates it card by card).
    val preset: HomeRowPreset,
    // The composition it shows in (HomeContentGenerations): the crossfade's key.
    val generation: Int = 0,
)

/** Enough recent entries to fill the widest bento (13 slots) and still find an album / playlist hero. */
private const val ActivityBentoUnitsMaxEntries = 16

/** The widest XL bento (a fourth row of up to four more) — the hero is still found in the first [ActivityBentoUnitsMaxEntries]. */
internal const val ActivityBentoUnitsXlEntries = 20

/** The phone pipeline's cap (hero + 3 supporting from the top 6), and XL's (hero + 5 from the top 8). */
private const val ActivityBentoPhoneEntries = 6
private const val ActivityBentoPhoneXlEntries = 8

/** The most entries the Activities bento seats from: the units recipe's XL (feed units ≥ 3), else the phone's XL. Pure. */
internal fun homeActivityBentoEntries(unitsRecipe: Boolean): Int =
    if (unitsRecipe) ActivityBentoUnitsXlEntries else ActivityBentoPhoneXlEntries

/**
 * Maps two-column Activities [units] to a row preset: S, M, then XL at three
 * units so the extra card row fills the third unit cleanly.
 */
internal fun activityGridPreset(units: Int): HomeRowPreset = when {
    units <= 1 -> HomeRowPreset.S
    units == 2 -> HomeRowPreset.M
    else -> HomeRowPreset.XL
}

@Composable
private fun ActivityBento(
    // The hero slot only carries an album / playlist (or nothing); the
    // supporting cards take the rest in recency order. [candidates] is every
    // supporting entry on offer — each composition takes the share its own
    // [spec] and [preset] seat, so an outgoing composition keeps its cards
    // while it fades. Phone: [0] small square, [1] wide, [2] strip at L.
    // Wide units (feed units >= 3): count follows width with staggered rows (HomeFeedDensity.kt).
    hero: HomeMomentEntry?,
    candidates: List<HomeMomentEntry>,
    spec: ActivityBentoSpec,
    preset: HomeRowPreset,
    heroFootnoteExtra: List<MetaGroup>,
    // The hero album's version ("全景声"), a tag after its title; null when none.
    heroVersion: String? = null,
    heroExplicit: Boolean = false,
    extractBackdropColors: Boolean,
    onEntryClick: (HomeEntryTarget) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Two columns (HomeGridUnits.kt): adapts the bento preset to the cell's units.
    val grid = LocalHomeGridHeight.current
    val rowsPreset = grid?.let { activityGridPreset(it.units.coerceIn(HomeSection.Activities.unitRange)) } ?: preset
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        HomeSectionTitle(
            text = stringResource(HomeSection.Activities.titleRes),
            modifier = Modifier.padding(bottom = 6.dp),
        )
        // Fixed row heights, scaled with the user's font size: IntrinsicSize
        // would crash here — MarqueeTitle's BoxWithConstraints is a
        // SubcomposeLayout, which cannot answer intrinsic measurements.
        val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val reduced = LocalMotionProfile.current == MotionProfile.AdaptiveReduced
        val heightSpec = YoinMotion.spatialSpring<Float>()
        val cardScope = LocalHomeEditCardScope.current
        // A stagger seed changing at the same width changes the composition:
        // the old one fades out — with its OWN entries — while the new fades
        // in, and the section's height springs between them — never a hard
        // cut. Width-class changes (column/panel resize, rotation, half <-> full)
        // re-seat the bento in place within a single composition so outgoing cards
        // never ghost or sit beside the new layout; data and preset changes update in place.
        val generations = remember { HomeContentGenerations<ActivityBentoSpec>() }
        val generation = generations.of(spec) { old, new -> old.recipe == new.recipe && old.units == new.units }
        val swap = remember { HomeInstantSwap() }
        AnimatedContent(
            targetState = BentoContent(spec, hero, candidates, rowsPreset, generation),
            contentKey = { it.generation },
            transitionSpec = {
                // Only a change at the same width gets here as a new composition. Should a width
                // change ever arrive with it, it still swaps at once.
                val widthChanged = initialState.spec.recipe != targetState.spec.recipe ||
                    initialState.spec.units != targetState.spec.units
                swap.instant = reduced || widthChanged
                if (reduced || widthChanged) {
                    ContentTransform(EnterTransition.None, ExitTransition.None, sizeTransform = null)
                } else {
                    // No SizeTransform: its animated WIDTH lags a container
                    // that is shrinking under a column spring, and the parent
                    // centres the overflow. springHeight eases the height.
                    YoinMotion.fadeIn(role = YoinMotionRole.Standard) togetherWith
                        YoinMotion.fadeOut(role = YoinMotionRole.Standard) using null
                }
            },
            label = "activityBento",
            modifier = Modifier.springHeight(spec = heightSpec, key = spec, enabled = !reduced),
        ) { state ->
            val s = state.spec
            val hero = state.hero
            val ladder = remember(s, hero != null, state.candidates.size) {
                activityRowLadder(s, hasHero = hero != null, supportingCount = state.candidates.size)
            }
            Box(
                Modifier
                    .heightOfIncomingOnly { transition.targetState == EnterExitState.PostExit }
                    .drawIncomingOnly(swap) { transition.targetState == EnterExitState.PostExit },
            ) {
                HomeRowsBody(
                    track = cardScope?.rows,
                    engine = cardScope?.rowsEngine,
                    ladder = ladder,
                    preset = state.preset,
                    reduced = reduced,
                    owner = transition.targetState != EnterExitState.PostExit,
                ) { stop ->
                    val composition = stop.payload
                    // Without a hero, row 1's lead slot is a supporting entry too.
                    val supporting = state.candidates.take(composition.seated)
                    if (s.recipe == BentoRecipe.Units) {
                        ActivityUnitGrid(
                            spec = s,
                            slots = composition.slots,
                            hero = hero,
                            supporting = supporting,
                            heroFootnoteExtra = heroFootnoteExtra,
                            heroVersion = heroVersion,
                            heroExplicit = heroExplicit,
                            extractBackdropColors = extractBackdropColors,
                            onEntryClick = onEntryClick,
                            fontScale = fontScale,
                        )
                    } else {
                        ActivityBentoRows(
                            rows = composition.rows,
                            hero = hero,
                            supporting = supporting,
                            heroFootnoteExtra = heroFootnoteExtra,
                            heroVersion = heroVersion,
                            heroExplicit = heroExplicit,
                            extractBackdropColors = extractBackdropColors,
                            onEntryClick = onEntryClick,
                            fontScale = fontScale,
                        )
                    }
                }
            }
        }
    }
}

/**
 * The code-built bento (feed units ≤ 2 and the landscape phone) from its
 * [rows] (activityCodeRows): Phone — a full-width hero, a small square + wide
 * row, one strip; PhoneNarrow (feed units 1 — a ~330dp column beside the Now
 * Playing panel on a foldable) splits the card row into two equal smalls so
 * the small never shrinks to ~96dp; Landscape — one row, so the first screen
 * keeps Recently Added in view. At the default preset each is today's
 * composition. Slots past the supply give their weight to the row's last
 * card (W8). Edit-mode
 * card order: the hero 0, then each supporting entry at its index + 1.
 */
@Composable
private fun ActivityBentoRows(
    rows: List<ActivityCodeRow>,
    hero: HomeMomentEntry?,
    supporting: List<HomeMomentEntry>,
    heroFootnoteExtra: List<MetaGroup>,
    // The hero album's version ("全景声"), a tag after its title; null when none.
    heroVersion: String? = null,
    heroExplicit: Boolean = false,
    extractBackdropColors: Boolean,
    onEntryClick: (HomeEntryTarget) -> Unit,
    fontScale: Float,
) {
    @Composable
    fun Card(entry: HomeMomentEntry, kind: SlotKind, editIndex: Int, modifier: Modifier) {
        val cardModifier = Modifier
            .homeRowsCard(entry.stableId, kind)
            .homeEditCard(editIndex, entry.menu)
            .then(modifier)
        val onClick = { onEntryClick(entry.target) }
        when (kind) {
            SlotKind.Hero -> ActivityHeroCard(
                entry = entry,
                footnoteExtra = heroFootnoteExtra,
                version = heroVersion,
                explicit = heroExplicit,
                extractBackdropColors = extractBackdropColors,
                onClick = onClick,
                modifier = cardModifier,
            )
            SlotKind.Wide -> ActivityWideCard(
                entry = entry,
                extractBackdropColors = extractBackdropColors,
                onClick = onClick,
                modifier = cardModifier,
            )
            SlotKind.Small -> ActivitySmallCard(
                entry = entry,
                extractBackdropColors = extractBackdropColors,
                onClick = onClick,
                modifier = cardModifier,
            )
            SlotKind.Strip -> ActivityStripCard(
                entry = entry,
                extractBackdropColors = extractBackdropColors,
                onClick = onClick,
                modifier = cardModifier,
            )
        }
    }

    fun entryOf(slot: ActivityCodeSlot): HomeMomentEntry? =
        if (slot.entryIndex < 0) hero else supporting.getOrNull(slot.entryIndex)

    Column(verticalArrangement = Arrangement.spacedBy(ActivityBentoGap)) {
        rows.forEach { row ->
            when (row.shape) {
                ActivityRowShape.Hero, ActivityRowShape.Strip -> {
                    val slot = row.slots.first()
                    entryOf(slot)?.let { entry ->
                        Card(entry, slot.kind, slot.entryIndex + 1, Modifier.fillMaxWidth())
                    }
                }
                ActivityRowShape.Cards -> Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(row.height * fontScale),
                    horizontalArrangement = Arrangement.spacedBy(row.gap),
                ) {
                    // When supply runs short at a row's tail, the last card expands into the
                    // remaining width so there is no trailing hole (a small card widens to wide).
                    val shown = row.slots.mapNotNull { slot -> entryOf(slot)?.let { slot to it } }
                    val spare = row.slots.sumOf { it.weight.toDouble() }.toFloat() -
                        shown.sumOf { (slot, _) -> slot.weight.toDouble() }.toFloat()
                    shown.forEachIndexed { index, (slot, entry) ->
                        val stretched = index == shown.lastIndex && spare > 0f
                        val kind = if (stretched && slot.kind == SlotKind.Small) SlotKind.Wide else slot.kind
                        val weight = if (stretched) slot.weight + spare else slot.weight
                        Card(entry, kind, slot.entryIndex + 1, Modifier.weight(weight).fillMaxHeight())
                    }
                }
            }
        }
    }
}

/**
 * The bento on true feed units (feed units ≥ 3): each card sits on the unit
 * grid ([slots], activityUnitSlots at the row preset) — a small on one unit,
 * a wide (or the hero) on two or three — at fixed row heights (row 1
 * [ActivityBentoSpec.row1Height], the others 118dp, × fontScale), strips
 * sharing the last row equally. One layout node per card; widths come from the
 * live width in the measure pass only, so a column or side-panel spring never
 * recomposes the bento.
 */
@Composable
private fun ActivityUnitGrid(
    spec: ActivityBentoSpec,
    slots: List<ActivitySlot>,
    hero: HomeMomentEntry?,
    supporting: List<HomeMomentEntry>,
    heroFootnoteExtra: List<MetaGroup>,
    // The hero album's version ("全景声"), a tag after its title; null when none.
    heroVersion: String? = null,
    heroExplicit: Boolean = false,
    extractBackdropColors: Boolean,
    onEntryClick: (HomeEntryTarget) -> Unit,
    fontScale: Float,
) {
    val placed = slots.mapNotNull { slot ->
        val entry = if (slot.kind == SlotKind.Hero) hero else supporting.getOrNull(slot.entryIndex)
        entry?.let { slot to it }
    }
    // The desktop shell's row 1: what the second card needs to show its title whole (ActivityWideCard:
    // 12dp padding either side, the 80dp cover and a 12dp gap before the widest of its lines).
    val textMeasurer = rememberTextMeasurer()
    val wideTitleStyle = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
    val wideSubtitleStyle = MaterialTheme.typography.bodySmall
    val secondNaturalPx = if (spec.desktopFirstRow) {
        placed.filter { it.first.row == 0 }.getOrNull(1)?.second?.let { entry ->
            val lines = maxOf(
                textMeasurer.measure(entry.title, wideTitleStyle, maxLines = 1, softWrap = false).size.width,
                textMeasurer.measure(entry.subtitle, wideSubtitleStyle, maxLines = 1, softWrap = false).size.width,
            )
            lines + with(LocalDensity.current) { ActivityWideCardChrome.roundToPx() }
        } ?: 0
    } else {
        0
    }
    Layout(
        content = {
            placed.forEachIndexed { index, (slot, entry) ->
                key(entry.stableId) {
                    val onClick = { onEntryClick(entry.target) }
                    // Edit-mode card order = placement order.
                    val editCard = Modifier
                        .homeRowsCard(entry.stableId, slot.kind)
                        .homeEditCard(index, entry.menu)
                    when (slot.kind) {
                        SlotKind.Hero -> ActivityHeroCard(
                            entry = entry,
                            footnoteExtra = heroFootnoteExtra,
                            version = heroVersion,
                            explicit = heroExplicit,
                            extractBackdropColors = extractBackdropColors,
                            onClick = onClick,
                            modifier = editCard,
                        )
                        SlotKind.Wide -> ActivityWideCard(
                            entry = entry,
                            extractBackdropColors = extractBackdropColors,
                            onClick = onClick,
                            modifier = editCard,
                        )
                        SlotKind.Small -> ActivitySmallCard(
                            entry = entry,
                            extractBackdropColors = extractBackdropColors,
                            onClick = onClick,
                            modifier = editCard,
                        )
                        SlotKind.Strip -> ActivityStripCard(
                            entry = entry,
                            extractBackdropColors = extractBackdropColors,
                            onClick = onClick,
                            modifier = editCard,
                        )
                    }
                }
            }
        },
    ) { measurables, constraints ->
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else constraints.minWidth
        val gapPx = ActivityBentoGap.toPx()
        val gap = ActivityBentoGap.roundToPx()
        val pitch = jbiColumnPitch(width.toFloat(), spec.units, gapPx)
        val row1Height = (spec.row1Height * fontScale).roundToPx()
        val unitRowHeight = (ActivityPhoneRowHeight * fontScale).roundToPx()
        // Strips share the last row on the same snapped lines as the units,
        // so the row ends exactly on the unit rows' edge.
        val strips = spec.strips.coerceAtLeast(1)
        val stripPitch = jbiColumnPitch(width.toFloat(), strips, gapPx)
        val placeables = arrayOfNulls<Placeable>(measurables.size)
        val xs = IntArray(measurables.size)
        val ys = IntArray(measurables.size)
        var y = 0
        var index = 0
        val lastRow = placed.maxOfOrNull { it.first.row } ?: -1
        for (row in 0..lastRow) {
            val inRow = placed.indices.filter { placed[it].first.row == row }
            if (inRow.isEmpty()) continue
            if (index > 0) y += gap
            var rowHeight = 0
            // The desktop shell's row 1: the newest card wide, 3 : 2, off the unit lines.
            val desktopWidths = if (row == 0 && spec.desktopFirstRow) {
                if (inRow.size == 1) {
                    listOf(width)
                } else {
                    val avail = width - gap
                    val second = activitiesSecondWidth(avail, secondNaturalPx)
                    listOf(avail - second, second)
                }
            } else {
                null
            }
            inRow.forEachIndexed { k, i ->
                val slot = placed[i].first
                val desktopWidth = desktopWidths?.getOrNull(k)
                val placeable = if (desktopWidth != null) {
                    xs[i] = if (k == 0) 0 else width - desktopWidth
                    measurables[i].measure(Constraints.fixed(desktopWidth, row1Height))
                } else if (slot.kind != SlotKind.Strip) {
                    val cell = JbiCellPlacement(startColumn = slot.startUnit, span = slot.span)
                    xs[i] = cell.cellLeft(pitch)
                    val w = cell.cellWidth(pitch, gapPx).coerceAtLeast(0)
                    measurables[i].measure(Constraints.fixed(w, if (row == 0) row1Height else unitRowHeight))
                } else {
                    // A last strip may span the shares left in its row (W8).
                    val cell = JbiCellPlacement(startColumn = slot.startUnit, span = slot.span)
                    xs[i] = cell.cellLeft(stripPitch)
                    val w = cell.cellWidth(stripPitch, gapPx).coerceAtLeast(0)
                    measurables[i].measure(Constraints(minWidth = w, maxWidth = w))
                }
                placeables[i] = placeable
                ys[i] = y
                rowHeight = maxOf(rowHeight, placeable.height)
            }
            y += rowHeight
            index += inRow.size
        }
        layout(width, constraints.constrainHeight(y)) {
            placeables.forEachIndexed { i, placeable -> placeable?.placeRelative(xs[i], ys[i]) }
        }
    }
}

private val ActivityBentoGap = 10.dp

/** ActivityWideCard around its lines: 12dp padding either side, the 80dp cover, a 12dp gap, 2dp slack. */
private val ActivityWideCardChrome = 12.dp + 80.dp + 12.dp + 12.dp + 2.dp

internal data class ActivityCardColors(
    val container: Color,
    val content: Color,
    val contentMuted: Color,
    // The cover's own tone for an accent line (the JBI score rule): the
    // palette base sinks on a dark surface, so dark mode takes the accent.
    val ink: Color,
)

/**
 * Container wash lerped straight from this card's own cover palette — NOT an
 * `ExpressiveColorSchemeFactory.fromSeed` scheme, whose M3-Expressive hue
 * rotation turns a green cover into a peach card. The direct lerp keeps each
 * card hue-faithful to its artwork and skips building a ColorScheme per
 * palette-animation frame. Text stays on the theme's on-surface roles, which
 * hold contrast on the soft wash in both modes.
 */
@Composable
internal fun rememberActivityCardColors(
    coverArtUrl: String?,
    extractBackdropColors: Boolean,
): ActivityCardColors {
    val backdrop = rememberExpressiveBackdropColors(
        model = coverArtUrl,
        fallbackBaseColor = MaterialTheme.colorScheme.secondaryContainer,
        fallbackAccentColor = MaterialTheme.colorScheme.tertiaryContainer,
        enabled = extractBackdropColors,
        // A card's cover can change in place (a Spotify artist's portrait
        // replacing the play's album cover, Q16): its wash springs from the
        // old cover's colour to the new one's, not through the theme's.
        holdUntilResolved = true
    )
    return ActivityCardColors(
        container = activityCardTint(MaterialTheme.colorScheme.surfaceContainerLow, backdrop.baseColor),
        content = MaterialTheme.colorScheme.onSurface,
        contentMuted = MaterialTheme.colorScheme.onSurfaceVariant,
        ink = if (isSystemInDarkTheme()) backdrop.accentColor else backdrop.baseColor,
    )
}

/** A cover-tinted card's container: the theme's low surface lerped 30% toward the cover's [base] tone. Pure. */
internal fun activityCardTint(surface: Color, base: Color): Color = lerp(surface, base, 0.30f)

// Every Activities card uses a cover-tinted container wash while the inner entity shape carries identity.
@Composable
private fun ActivityHeroCard(
    entry: HomeMomentEntry,
    footnoteExtra: List<MetaGroup>,
    version: String? = null,
    explicit: Boolean = false,
    extractBackdropColors: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val colors = rememberActivityCardColors(entry.coverArtUrl, extractBackdropColors)
    Surface(
        // The tinted card and its cover break up as one print; the text on it
        // is lifted out and passes under the bar whole.
        modifier = modifier
            .elasticPress(interactionSource)
            .seamDissolve(),
        shape = YoinContainerShapes.Card,
        color = colors.container,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .homeEditCardFace()
                .noRippleClickable(
                    interactionSource = interactionSource,
                    enabled = homeEditInteractive(),
                    onClick = onClick,
                )
                .padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WidgetBackdropArtwork(
                model = entry.coverArtUrl,
                kind = widgetShapeKindForActivity(entry.entityType),
                songId = (entry.target as? HomeEntryTarget.SongTarget)?.song?.id?.toString(),
                contentDescription = entry.title,
                extractBackdropColors = extractBackdropColors,
                interactionSource = interactionSource,
                modifier = Modifier.size(96.dp),
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .seamFade(),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                // No kind label: the backdrop shape already says album / artist
                // / playlist, and the card's height has no room for a fifth line.
                Text(
                    text = entry.timeAgo,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.contentMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val heroTitleStyle = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold)
                AlbumVersionTitle(
                    name = entry.title,
                    version = version,
                    explicit = explicit,
                    titleStyle = heroTitleStyle,
                    modifier = Modifier.fillMaxWidth(),
                    tagStyle = MaterialTheme.typography.labelMedium,
                    nameEllipsizes = false,
                ) { text, titleModifier ->
                    MarqueeText(
                        text = text,
                        style = heroTitleStyle,
                        color = colors.content,
                        modifier = titleModifier,
                    )
                }
                Text(
                    text = entry.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.contentMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                // The footnote can land after the card (Home's local tier goes up
                // first; on a cold detail cache it is a network read): it eases
                // in rather than shoving the lines above it up. A change of hero
                // takes it out the same way, showing the last one as it goes.
                val lastFootnote = remember { mutableStateOf(footnoteExtra) }
                SideEffect { if (footnoteExtra.isNotEmpty()) lastFootnote.value = footnoteExtra }
                AnimatedVisibility(
                    visible = footnoteExtra.isNotEmpty(),
                    enter = expandVertically(
                        animationSpec = YoinMotion.spatialSpring(),
                        expandFrom = Alignment.Top
                    ) + YoinMotion.fadeIn(role = YoinMotionRole.Standard),
                    exit = shrinkVertically(
                        animationSpec = YoinMotion.spatialSpring(),
                        shrinkTowards = Alignment.Top
                    ) + YoinMotion.fadeOut(role = YoinMotionRole.Standard)
                ) {
                    MetaLine(
                        groups = footnoteExtra.ifEmpty { lastFootnote.value },
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.contentMuted,
                    )
                }
            }
        }
    }
}

@Composable
private fun ActivitySmallCard(
    entry: HomeMomentEntry,
    extractBackdropColors: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    // Grid one-unit card: full-bleed artwork with title underneath.
    poster: Boolean = false,
) {
    if (poster) {
        ActivityPosterCard(entry, extractBackdropColors, onClick, modifier)
        return
    }
    val interactionSource = remember { MutableInteractionSource() }
    val colors = rememberActivityCardColors(entry.coverArtUrl, extractBackdropColors)
    Surface(
        // The tinted card and its cover break up as one print; the text on it
        // is lifted out and passes under the bar whole.
        modifier = modifier
            .elasticPress(interactionSource)
            .seamDissolve(),
        shape = YoinContainerShapes.Card,
        color = colors.container,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .homeEditCardFace()
                .noRippleClickable(
                    interactionSource = interactionSource,
                    enabled = homeEditInteractive(),
                    onClick = onClick,
                )
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            // The entity shape+cover anchors the slot (same language as every
            // other card), with the type + time stacked to its right — two
            // plain lines, no separator dot.
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WidgetBackdropArtwork(
                    model = entry.coverArtUrl,
                    kind = widgetShapeKindForActivity(entry.entityType),
                    songId = (entry.target as? HomeEntryTarget.SongTarget)?.song?.id?.toString(),
                    contentDescription = entry.title,
                    extractBackdropColors = extractBackdropColors,
                    interactionSource = interactionSource,
                    modifier = Modifier.size(48.dp),
                )
                Column(modifier = Modifier.seamFade()) {
                    Text(
                        text = entry.typeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.contentMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = entry.timeAgo,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.contentMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = entry.title,
                // titleSmall's stock 20sp leading reads as two separate rows
                // when this wraps; tightened so a 2-line title is one block.
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = FontWeight.SemiBold,
                    lineHeight = 17.sp,
                ),
                color = colors.content,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.seamFade(),
            )
        }
    }
}

/**
 * The two-column grid's one-unit Activities card: the artwork (an artist's
 * circle, an album's bun) as large as the card allows, the title under it and
 * the type and time on two muted lines. Same wash and print as the small card.
 */
@Composable
private fun ActivityPosterCard(
    entry: HomeMomentEntry,
    extractBackdropColors: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val colors = rememberActivityCardColors(entry.coverArtUrl, extractBackdropColors)
    Surface(
        modifier = modifier
            .elasticPress(interactionSource)
            .seamDissolve(),
        shape = YoinContainerShapes.Card,
        color = colors.container,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .homeEditCardFace()
                .noRippleClickable(
                    interactionSource = interactionSource,
                    enabled = homeEditInteractive(),
                    onClick = onClick,
                )
                .padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // The largest centred square the space allows, whichever way the cell runs.
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                WidgetBackdropArtwork(
                    model = entry.coverArtUrl,
                    kind = widgetShapeKindForActivity(entry.entityType),
                    songId = (entry.target as? HomeEntryTarget.SongTarget)?.song?.id?.toString(),
                    contentDescription = entry.title,
                    extractBackdropColors = extractBackdropColors,
                    interactionSource = interactionSource,
                    modifier = Modifier.size(minOf(maxWidth, maxHeight)),
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            // Centred when it fits; a long one scrolls rather than ending in "…" (YOI-71).
            MarqueeText(
                text = entry.title,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = FontWeight.SemiBold,
                    lineHeight = 17.sp,
                ),
                color = colors.content,
                running = homeEditInteractive() && LocalMotionProfile.current != MotionProfile.AdaptiveReduced,
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .width(IntrinsicSize.Max)
                    .seamFade(),
            )
            // Type and time as two plain lines, no separator dot (as on the small card).
            listOf(entry.typeLabel, entry.timeAgo).forEach { line ->
                Text(
                    text = line,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.contentMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .seamFade(),
                )
            }
        }
    }
}

@Composable
private fun ActivityWideCard(
    entry: HomeMomentEntry,
    extractBackdropColors: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val colors = rememberActivityCardColors(entry.coverArtUrl, extractBackdropColors)
    Surface(
        // The tinted card and its cover break up as one print; the text on it
        // is lifted out and passes under the bar whole.
        modifier = modifier
            .elasticPress(interactionSource)
            .seamDissolve(),
        shape = YoinContainerShapes.Card,
        color = colors.container,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier
                .homeEditCardFace()
                .noRippleClickable(
                    interactionSource = interactionSource,
                    enabled = homeEditInteractive(),
                    onClick = onClick,
                )
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WidgetBackdropArtwork(
                model = entry.coverArtUrl,
                kind = widgetShapeKindForActivity(entry.entityType),
                songId = (entry.target as? HomeEntryTarget.SongTarget)?.song?.id?.toString(),
                contentDescription = entry.title,
                extractBackdropColors = extractBackdropColors,
                interactionSource = interactionSource,
                modifier = Modifier.size(80.dp),
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .seamFade(),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = entry.timeAgo,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.contentMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                MarqueeText(
                    text = entry.title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.content,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = entry.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.contentMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ActivityStripCard(
    entry: HomeMomentEntry,
    extractBackdropColors: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    // Text-only. Title and artist are separate, 12dp apart, no joining glyph.
    val colors = rememberActivityCardColors(entry.coverArtUrl, extractBackdropColors)
    Surface(
        modifier = modifier
            .elasticPress(interactionSource)
            .seamDissolve(),
        shape = YoinShapeTokens.Full,
        color = colors.container,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .homeEditCardFace()
                .noRippleClickable(
                    interactionSource = interactionSource,
                    enabled = homeEditInteractive(),
                    onClick = onClick,
                )
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .seamFade(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Scrolls rather than ending in "…" (YOI-71), hugging its text so the subtitle follows it.
                MarqueeText(
                    text = entry.title,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.content,
                    running = homeEditInteractive() && LocalMotionProfile.current != MotionProfile.AdaptiveReduced,
                    modifier = Modifier.weight(1f, fill = false).width(IntrinsicSize.Max),
                )
                if (entry.subtitle.isNotBlank()) {
                    Text(
                        text = entry.subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.content.copy(alpha = 0.6f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
            }
            Text(
                text = entry.timeAgo,
                style = MaterialTheme.typography.labelSmall,
                color = colors.contentMuted,
                maxLines = 1,
                modifier = Modifier.seamFade(),
            )
        }
    }
}

private fun widgetShapeKindForActivity(entityType: String): WidgetShapeKind = when (entityType) {
    ActivityEntityType.SONG.name -> WidgetShapeKind.Song
    ActivityEntityType.PLAYLIST.name -> WidgetShapeKind.Playlist
    ActivityEntityType.ARTIST.name -> WidgetShapeKind.Artist
    else -> WidgetShapeKind.Album
}

// Recently Added: split shelf with a compact 2×2 grid of recent tracks on the left
// and a horizontally scrolling album shelf on the right.
// scrolling row of recently-added albums, each nested on its Bun backdrop
// shape. Either half collapses when its list is empty, and the lone survivor
// takes the full width. Wider feeds seat more of both (HomeFeedDensity:
// recentlyAddedTrackColumns / recentlyAddedTrackRows) — up to 4 columns × 4
// rows of the very same tile beside album cards stacked two high, and a
// deeper album shelf; the phone's 2×2 is untouched.

// Track cover sized so a tight 2×2 (two rows + one 14dp gap) lands near the
// album card's height (album cover + its two label lines) without a hollow
// middle. Kept modest so the title/artist column beside it stays wide (the
// covers and the album shrink together to hold the height match). Still clearly
// smaller than the album cover, matching the mock ratio.
private val RecentlyAddedTrackCover = 52.dp

// Between two stacked album cards: the track grid's row gap, so a stack of
// two lands exactly on a four-row grid's height.
private val RecentlyAddedAlbumStackGap = 14.dp

@Composable
internal fun RecentlyAddedSection(
    tracks: List<Track>,
    albums: List<Album>,
    extractBackdropColors: Boolean,
    onTrackClick: (Track) -> Unit,
    onAlbumClick: (Album) -> Unit,
    buildCoverArtUrl: (String) -> String,
    // The feed's frame supplies the live margins: the shelf bleeds past them
    // to the container's edge and pads its content by the same amounts, so
    // resting items stay on the page margin (no-midpage-truncation).
    frame: HomeFeedFrame,
    // Landscape handset: the track grid gives up width so the album covers
    // read as one row across the page (LandscapeHome).
    singleRowShelf: Boolean = false,
    // Off while Home is being edited: a drag on the shelf is edit mode's.
    shelfScrollEnabled: Boolean = true,
    // Raw album id → the album card's memory mark (HomeAlbumMemoryMark.kt).
    memoryMarks: Map<String, HomeAlbumMemoryMark> = emptyMap(),
    modifier: Modifier = Modifier,
) {
    // How many of each this container seats: columns from the resting width
    // (a column spring re-lays, never re-counts); two rows on a phone, four
    // (and albums stacked two high) on a foldable / tablet feed.
    val windowInfo = LocalYoinWindowInfo.current
    // Two columns (HomeGridUnits.kt): three track rows a unit, filling the box exactly; two columns of
    // tracks in a half (homeGridHalfTrackColumns), three or four in a full row; the albums one unit tall,
    // stacked one a unit.
    val grid = LocalHomeGridHeight.current
    val gridUnits = grid?.units?.coerceIn(HomeSection.RecentlyAdded.unitRange)
    val half = LocalHomeColumn.current.half
    // No albums to follow the tracks (off the two-column grid): the grid is the whole row, so it takes
    // the full content width with columns to match (HomeFeedDensity: recentlyAddedLoneGrid).
    val loneGrid = if (gridUnits == null && albums.isEmpty()) {
        recentlyAddedLoneGrid(
            coverColumns = windowInfo.feedCoverColumns,
            trackCount = tracks.size,
            maxRows = recentlyAddedTrackRows(windowInfo.feedUnits, singleRowShelf),
        )
    } else {
        null
    }
    val maxColumns = when {
        gridUnits != null && half -> homeGridHalfTrackColumns((frame.contentWidth.value - HomeSpanTokens.ColumnGap.value) / 2f)
        gridUnits != null -> homeGridTrackColumns(frame.contentWidth.value)
        loneGrid != null -> loneGrid.columns
        else -> recentlyAddedTrackColumns(windowInfo.feedUnits, windowInfo.feedCoverColumns, singleRowShelf)
    }
    val rows = when {
        gridUnits != null -> homeGridTrackRows(gridUnits)
        loneGrid != null -> loneGrid.rows
        else -> recentlyAddedTrackRows(windowInfo.feedUnits, singleRowShelf)
    }
    val rowHeight = gridUnits?.let { homeGridTrackRowDp(it).dp }
    val shownTracks = remember(tracks, maxColumns, rows) { tracks.take(maxColumns * rows) }
    val gridColumns = if (gridUnits != null || loneGrid != null) {
        maxColumns
    } else {
        recentlyAddedGridColumns(shownTracks.size, maxColumns, rows)
    }
    val albumStack = gridUnits ?: recentlyAddedAlbumStack(rows)
    val shownAlbums = remember(albums, maxColumns, albumStack) {
        albums.take(recentlyAddedAlbumLimit(maxColumns)).chunked(albumStack)
    }
    val editCardScope = LocalHomeEditCardScope.current
    // ONE shelf: the 2×2 track grid is the shelf's first card and the
    // albums follow it, all panning together (user call — the albums
    // scrolling alone under a pinned grid read as two disjoint widgets).
    // Full-bleed to the container edge with page-margin content padding and clean edge
    // clipping (no edge-fade scrim). In half a two-column row, the track grid is page 1 (HomeShelf).
    HomeShelf(
        title = stringResource(HomeSection.RecentlyAdded.titleRes),
        frame = frame,
        scrollEnabled = shelfScrollEnabled,
        cardWidth = homeShelfCoverSize(),
        cardCount = shownAlbums.size,
        leadPage = shownTracks.isNotEmpty(),
        modifier = modifier,
    ) { pageWidth ->
        if (shownTracks.isNotEmpty()) {
            item(key = "recently-added-tracks") {
                RecentlyAddedTrackGrid(
                    tracks = shownTracks,
                    columns = gridColumns,
                    rows = rows,
                    onTrackClick = onTrackClick,
                    buildCoverArtUrl = buildCoverArtUrl,
                    rowHeight = rowHeight,
                    // The grid's width follows the feed's content width,
                    // capped (HomeFeedDensity: recentlyAddedGridWidth) —
                    // read in the layout pass only, so a column spring
                    // never re-subcomposes the shelf. A page wide when paged.
                    modifier = Modifier.layout { measurable, constraints ->
                        // On the grid a full row's tracks take the whole content width (no cap), and so
                        // do tracks with no albums after them.
                        val width = pageWidth?.roundToPx() ?: if (grid != null || loneGrid != null) {
                            (frame.contentWidth - (editCardScope?.contentInset() ?: 0.dp) * 2).roundToPx()
                        } else recentlyAddedGridWidth(
                            // Less the plate's content inset (V2; else 0).
                            contentWidth = frame.contentWidth - (editCardScope?.contentInset() ?: 0.dp) * 2,
                            isCompactHeight = singleRowShelf,
                            columns = gridColumns,
                        ).roundToPx()
                        val placeable = measurable.measure(
                            constraints.copy(minWidth = width, maxWidth = width),
                        )
                        layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
                    },
                )
            }
        }
        // Edit-mode card order: the grid's track slots, then the albums.
        // One shelf item per stack (two albums on a tablet, newest on top).
        itemsIndexed(
            items = shownAlbums,
            key = { _, stack -> "recently-added-album:${stack.first().id}" },
        ) { stackIndex, stack ->
            Column(
                verticalArrangement = Arrangement.spacedBy(if (grid != null) HomeGridTokens.Gap else RecentlyAddedAlbumStackGap),
            ) {
                stack.forEachIndexed { inStack, album ->
                    Box(if (grid != null) Modifier.height(HomeGridTokens.Unit) else Modifier) {
                    RecentlyAddedAlbumCard(
                        album = album,
                        extractBackdropColors = extractBackdropColors,
                        onClick = { onAlbumClick(album) },
                        buildCoverArtUrl = buildCoverArtUrl,
                        memoryMark = album.albumMemoryMark(memoryMarks),
                        modifier = Modifier.homeEditCard(
                            maxColumns * rows + stackIndex * albumStack + inStack,
                            albumCardMenu(album, resolveHomeCoverArtUrl(album.coverArt, buildCoverArtUrl)),
                        ),
                    )
                    }
                }
            }
        }
    }
}

/** The shelf's lead card: the tracks packed [columns] to a row, [rows] rows (2×2 on a phone). */
@Composable
private fun RecentlyAddedTrackGrid(
    tracks: List<Track>,
    columns: Int,
    rows: Int,
    onTrackClick: (Track) -> Unit,
    buildCoverArtUrl: (String) -> String,
    modifier: Modifier = Modifier,
    // Two columns: every row exactly this tall (its cover too), [HomeGridTokens.TrackRowGap] apart.
    rowHeight: Dp? = null,
) {
    if (rowHeight != null) {
        // Two columns: the tracks on the grid's cells, so a unit count changing slides them to their places.
        val shown = tracks.take(columns * rows)
        val cells = remember(shown.size, columns, rows) { homeGridPack(List(shown.size) { 1 }, columns, rows) }
        HomeGridCells(
            cells = cells,
            columns = columns,
            gap = RecentlyAddedTileGap,
            rowHeight = rowHeight,
            rowGap = HomeGridTokens.TrackRowGap,
            key = { shown[it.index].id },
            modifier = modifier,
        ) { cell ->
            val track = shown[cell.index]
            RecentlyAddedTrackTile(
                track = track,
                onClick = { onTrackClick(track) },
                buildCoverArtUrl = buildCoverArtUrl,
                cover = rowHeight,
                modifier = Modifier.homeEditCard(cell.index, HomeCardMenu.Song(track)),
            )
        }
        return
    }
    Column(
        modifier = modifier,
        // Tight, even gap between the two rows — the covers (not the gap) carry
        // the height, so the pair reads as one block instead of two stranded
        // rows with a hollow middle.
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        tracks.take(columns * rows).chunked(columns).forEachIndexed { row, rowTracks ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(RecentlyAddedTileGap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                rowTracks.forEachIndexed { column, track ->
                    RecentlyAddedTrackTile(
                        track = track,
                        onClick = { onTrackClick(track) },
                        buildCoverArtUrl = buildCoverArtUrl,
                        cover = RecentlyAddedTrackCover,
                        modifier = Modifier
                            .homeEditCard(row * columns + column, HomeCardMenu.Song(track))
                            .weight(1f),
                    )
                }
                // Pad a short final row so its tiles keep their column width
                // instead of stretching across the whole grid.
                if (rowTracks.size < columns) {
                    Spacer(modifier = Modifier.weight((columns - rowTracks.size).toFloat()))
                }
            }
        }
    }
}

@Composable
private fun RecentlyAddedTrackTile(
    track: Track,
    onClick: () -> Unit,
    buildCoverArtUrl: (String) -> String,
    modifier: Modifier = Modifier,
    cover: Dp = RecentlyAddedTrackCover,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val coverArtUrl = recentlyAddedTrackCoverUrl(track, buildCoverArtUrl)
    Row(
        modifier = modifier
            .noRippleClickable(
                interactionSource = interactionSource,
                enabled = homeEditInteractive(),
                onClick = onClick,
            )
            .elasticPress(interactionSource),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExpressiveMediaArtwork(
            model = coverArtUrl,
            contentDescription = track.title.orEmpty(),
            modifier = Modifier
                .size(cover)
                .seamDissolve(),
            shape = YoinArtworkShapes.Thumb,
            fallbackIcon = YoinSymbols.Album,
            interactionSource = interactionSource,
            tonalElevation = 1.dp,
            shadowElevation = 0.dp,
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .seamFade(),
        ) {
            // 13sp (vs bodyMedium's 14) so short titles like "Describe" fit
            // the narrow two-column cell instead of truncating.
            val titleStyle = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
            )
            ExplicitTitle(text = track.title.orEmpty(), explicit = track.isExplicit, style = titleStyle) { titleModifier ->
                Text(
                    text = track.title.orEmpty(),
                    style = titleStyle,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = titleModifier,
                )
            }
            track.artist?.takeIf { it.isNotBlank() }?.let { artist ->
                Text(
                    text = artist,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun RecentlyAddedAlbumCard(
    album: Album,
    extractBackdropColors: Boolean,
    onClick: () -> Unit,
    buildCoverArtUrl: (String) -> String,
    modifier: Modifier = Modifier,
    // The cover's memory mark (HomeAlbumMemoryMark.kt); null = a bare cover.
    memoryMark: HomeAlbumMemoryMark? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val coverArtUrl = resolveHomeCoverArtUrl(album.coverArt, buildCoverArtUrl)
    Column(
        modifier = modifier
            .width(homeShelfCoverSize())
            .noRippleClickable(
                interactionSource = interactionSource,
                enabled = homeEditInteractive(),
                onClick = onClick,
            )
            .elasticPress(interactionSource),
    ) {
        WidgetBackdropArtwork(
            model = coverArtUrl,
            kind = WidgetShapeKind.Album,
            contentDescription = album.name,
            extractBackdropColors = extractBackdropColors,
            interactionSource = interactionSource,
            modifier = Modifier.size(homeShelfCoverSize()),
            memoryMark = memoryMark,
            version = album.version,
            explicit = album.isExplicit,
            kindTag = coverKindTag(album.releaseType),
        )
        Spacer(modifier = Modifier.height(6.dp))
        val nameStyle = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium)
        val marqueeRunning = homeEditInteractive() && LocalMotionProfile.current != MotionProfile.AdaptiveReduced
        // The version tag and the "E" sit on the cover's backdrop band; the name is clean.
        AlbumVersionTitle(
            name = nameWithoutKindSuffix(
                albumNameWithoutVersion(album.name, album.version),
                album.releaseType,
            ),
            version = null,
            titleStyle = nameStyle,
            modifier = Modifier.seamFade(),
        ) { text, titleModifier ->
            MarqueeText(
                text = text,
                style = nameStyle,
                color = MaterialTheme.colorScheme.onSurface,
                running = marqueeRunning,
                modifier = titleModifier,
            )
        }
        album.artist?.takeIf { it.isNotBlank() }?.let { artist ->
            Text(
                text = artist,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.seamFade(),
            )
        }
    }
}

/**
 * Your Playlists: full-bleed shelf of the library's playlists using the
 * Recently Added album card dimensions on the playlist backdrop shape, with
 * song count under the name. Bleeds to the container edge with page-margin padding, like every
 * Home shelf (no mid-page truncation).
 */
@Composable
private fun YourPlaylistsSection(
    playlists: List<LibraryPlaylist>,
    extractBackdropColors: Boolean,
    onPlaylistClick: (LibraryPlaylist) -> Unit,
    buildCoverArtUrl: (String) -> String,
    frame: HomeFeedFrame,
    shelfScrollEnabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val shelfRows = homeShelfRows()
    val shelfCell = homeShelfCellHeight()
    HomeShelf(
        title = stringResource(HomeSection.YourPlaylists.titleRes),
        frame = frame,
        scrollEnabled = shelfScrollEnabled,
        cardWidth = homeShelfCoverSize(),
        cardCount = homeShelfColumnCount(playlists.size),
        modifier = modifier,
    ) {
        // On the grid: a unit's row of covers, two rows at 2 units (HomeGridUnits.kt).
        homeShelfCards(playlists, shelfRows, shelfCell, { "your-playlist:${it.id}" }) { index, playlist ->
            YourPlaylistCard(
                playlist = playlist,
                extractBackdropColors = extractBackdropColors,
                onClick = { onPlaylistClick(playlist) },
                buildCoverArtUrl = buildCoverArtUrl,
                modifier = Modifier.homeEditCard(
                    index,
                    playlistCardMenu(playlist, resolveHomeCoverArtUrl(playlist.coverArt, buildCoverArtUrl)),
                ),
            )
        }
    }
}

/**
 * Made For You: personalized playlists for the active account using the
 * Recently Added card size on the playlist backdrop shape, with subtitle under
 * the name and no badges over artwork (per Spotify branding guidelines).
 */
@Composable
private fun MadeForYouSection(
    playlists: List<MadeForYouPlaylist>,
    extractBackdropColors: Boolean,
    onPlaylistClick: (MadeForYouPlaylist) -> Unit,
    frame: HomeFeedFrame,
    shelfScrollEnabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val shelfRows = homeShelfRows()
    val shelfCell = homeShelfCellHeight()
    HomeShelf(
        title = stringResource(HomeSection.MadeForYou.titleRes),
        frame = frame,
        scrollEnabled = shelfScrollEnabled,
        cardWidth = homeShelfCoverSize(),
        cardCount = homeShelfColumnCount(playlists.size),
        modifier = modifier,
    ) {
        homeShelfCards(playlists, shelfRows, shelfCell, { "made-for-you:${it.rawId}" }) { index, playlist ->
            MadeForYouCard(
                playlist = playlist,
                extractBackdropColors = extractBackdropColors,
                onClick = { onPlaylistClick(playlist) },
                modifier = Modifier.homeEditCard(index, playlist.cardMenu()),
            )
        }
    }
}

@Composable
private fun MadeForYouCard(
    playlist: MadeForYouPlaylist,
    extractBackdropColors: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    Column(
        modifier = modifier
            .width(homeShelfCoverSize())
            .noRippleClickable(
                interactionSource = interactionSource,
                enabled = homeEditInteractive(),
                onClick = onClick,
            )
            .elasticPress(interactionSource),
    ) {
        WidgetBackdropArtwork(
            model = playlist.imageUrl,
            kind = WidgetShapeKind.Playlist,
            contentDescription = playlist.title,
            extractBackdropColors = extractBackdropColors,
            interactionSource = interactionSource,
            modifier = Modifier.size(homeShelfCoverSize()),
        )
        Spacer(modifier = Modifier.height(6.dp))
        val marqueeRunning = homeEditInteractive() && LocalMotionProfile.current != MotionProfile.AdaptiveReduced
        MarqueeText(
            text = playlist.title,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurface,
            running = marqueeRunning,
            modifier = Modifier.seamFade(),
        )
        Text(
            text = playlist.cardSubtitle(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.seamFade(),
        )
    }
}

/**
 * On Your Other Accounts: most-played items from inactive accounts using the
 * Recently Added card size with the account name below the title and no badge
 * overlaid on the cover (per Spotify branding guidelines).
 */
@Composable
private fun OtherProfilesSection(
    items: List<OtherProfileItem>,
    extractBackdropColors: Boolean,
    onItemClick: (OtherProfileItem) -> Unit,
    frame: HomeFeedFrame,
    shelfScrollEnabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val shelfRows = homeShelfRows()
    val shelfCell = homeShelfCellHeight()
    HomeShelf(
        title = stringResource(HomeSection.OtherProfiles.titleRes),
        frame = frame,
        scrollEnabled = shelfScrollEnabled,
        cardWidth = homeShelfCoverSize(),
        cardCount = homeShelfColumnCount(items.size),
        modifier = modifier,
    ) {
        homeShelfCards(items, shelfRows, shelfCell, { it.stableId }) { index, item ->
            OtherProfileCard(
                item = item,
                extractBackdropColors = extractBackdropColors,
                onClick = { onItemClick(item) },
                // No menu: its rows act in the account in use, and this is another's (Library's rule too).
                modifier = Modifier.homeEditCard(index),
            )
        }
    }
}

@Composable
private fun OtherProfileCard(
    item: OtherProfileItem,
    extractBackdropColors: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    Column(
        modifier = modifier
            .width(homeShelfCoverSize())
            .noRippleClickable(
                interactionSource = interactionSource,
                enabled = homeEditInteractive(),
                onClick = onClick,
            )
            .elasticPress(interactionSource),
    ) {
        WidgetBackdropArtwork(
            model = item.coverUrl,
            kind = if (item.kind == OtherProfileItem.Kind.Playlist) WidgetShapeKind.Playlist else WidgetShapeKind.Album,
            contentDescription = item.title,
            extractBackdropColors = extractBackdropColors,
            interactionSource = interactionSource,
            modifier = Modifier.size(homeShelfCoverSize()),
        )
        Spacer(modifier = Modifier.height(6.dp))
        val marqueeRunning = homeEditInteractive() && LocalMotionProfile.current != MotionProfile.AdaptiveReduced
        MarqueeText(
            text = item.title,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurface,
            running = marqueeRunning,
            modifier = Modifier.seamFade(),
        )
        // The account's mark (its avatar shape + service) before its name, so
        // the line reads as "another account", not as an artist.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            AccountMark(
                shapeIndex = item.profileShape,
                identity = item.profileProvider.serviceIdentity,
                size = 14.dp,
            )
            Text(
                text = item.profileName,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false).seamFade(),
            )
        }
    }
}

/**
 * A titled, full-bleed shelf of album cards (the Recently Added album card),
 * page-margin padded like every Home shelf. Recently Played uses it.
 */
@Composable
private fun AlbumShelfSection(
    title: String,
    albums: List<Album>,
    extractBackdropColors: Boolean,
    onAlbumClick: (Album) -> Unit,
    buildCoverArtUrl: (String) -> String,
    frame: HomeFeedFrame,
    shelfScrollEnabled: Boolean = true,
    // Raw album id → the album card's memory mark (HomeAlbumMemoryMark.kt).
    memoryMarks: Map<String, HomeAlbumMemoryMark> = emptyMap(),
    modifier: Modifier = Modifier,
) {
    val shelfRows = homeShelfRows()
    val shelfCell = homeShelfCellHeight()
    HomeShelf(
        title = title,
        frame = frame,
        scrollEnabled = shelfScrollEnabled,
        cardWidth = homeShelfCoverSize(),
        cardCount = homeShelfColumnCount(albums.size),
        modifier = modifier,
    ) {
        homeShelfCards(albums, shelfRows, shelfCell, { "album-shelf:$title:${it.id}" }) { index, album ->
            RecentlyAddedAlbumCard(
                album = album,
                extractBackdropColors = extractBackdropColors,
                onClick = { onAlbumClick(album) },
                buildCoverArtUrl = buildCoverArtUrl,
                memoryMark = album.albumMemoryMark(memoryMarks),
                modifier = Modifier.homeEditCard(
                    index,
                    albumCardMenu(album, resolveHomeCoverArtUrl(album.coverArt, buildCoverArtUrl)),
                ),
            )
        }
    }
}

@Composable
private fun YourPlaylistCard(
    playlist: LibraryPlaylist,
    extractBackdropColors: Boolean,
    onClick: () -> Unit,
    buildCoverArtUrl: (String) -> String,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val coverArtUrl = resolveHomeCoverArtUrl(playlist.coverArt, buildCoverArtUrl)
    Column(
        modifier = modifier
            .width(homeShelfCoverSize())
            .noRippleClickable(
                interactionSource = interactionSource,
                enabled = homeEditInteractive(),
                onClick = onClick,
            )
            .elasticPress(interactionSource),
    ) {
        WidgetBackdropArtwork(
            model = coverArtUrl,
            kind = WidgetShapeKind.Playlist,
            contentDescription = playlist.name,
            extractBackdropColors = extractBackdropColors,
            interactionSource = interactionSource,
            modifier = Modifier.size(homeShelfCoverSize()),
        )
        Spacer(modifier = Modifier.height(6.dp))
        val marqueeRunning = homeEditInteractive() && LocalMotionProfile.current != MotionProfile.AdaptiveReduced
        MarqueeText(
            text = playlist.name,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurface,
            running = marqueeRunning,
            modifier = Modifier.seamFade(),
        )
        playlist.songCount?.takeIf { it > 0 }?.let { count ->
            Text(
                text = pluralStringResource(R.plurals.home_playlist_songs, count, count),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.seamFade(),
            )
        }
    }
}

@Composable
internal fun HomeEmptyCard(
    title: String,
    supporting: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    ExpressiveSectionPanel(
        modifier = modifier.seamDissolve(),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 1.dp,
        shadowElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .padding(18.dp)
                .seamFade(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (!supporting.isNullOrBlank()) {
                Text(
                    text = supporting,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (actionLabel != null && onAction != null) {
                TextButton(onClick = onAction, modifier = Modifier.handPointer()) {
                    Text(text = actionLabel)
                }
            }
        }
    }
}

/**
 * Whether the feed has anything for its cold-start reveal ("home-feed") to
 * show: the reveal holds every block's beat at 0 until it does. Every block
 * that rides a beat counts — a feed with only Recently Played or Your
 * Playlists in (a profile with nothing else yet, or those landing first)
 * would otherwise keep them drawn at alpha 0 until something else came. A
 * resolved Memories pill counts too: on a profile with nothing in the feed
 * yet, it is the one thing to reveal.
 */
internal fun homeFeedHasSomethingToReveal(
    hasActivityEntries: Boolean,
    widgetGrid: List<HomeWidgetCard>,
    recentlyAddedTracks: List<Track>,
    recentlyAddedAlbums: List<Album>,
    rediscover: List<HomeRediscoverItem>,
    recentlyPlayed: List<Album>,
    playlists: List<LibraryPlaylist>,
    memoryPill: HomeMemoryPill?
): Boolean = hasActivityEntries || widgetGrid.isNotEmpty() ||
    recentlyAddedTracks.isNotEmpty() || recentlyAddedAlbums.isNotEmpty() ||
    rediscover.isNotEmpty() || recentlyPlayed.isNotEmpty() || playlists.isNotEmpty() ||
    memoryPill != null

/**
 * Keep the full [HomeLayout] (including `widePairs` and `isDefault`) when passed;
 * callers that pass only [sections] still recover [HomeLayout.Default] instead of
 * losing its two-column pair memory (which caused normal mode to render 1-column
 * order and jump to [HomeLayout.WideDefault] on entering edit mode).
 */
internal fun resolveHomeLayout(homeLayout: HomeLayout?, sections: List<HomeSectionState>): HomeLayout =
    homeLayout ?: if (sections == HomeLayout.Default.sections) HomeLayout.Default else HomeLayout(sections)

internal fun dedupeActivitiesForHome(
    activities: List<ActivityEvent>,
): List<ActivityEvent> = activities.distinctBy(::homeActivityDedupKey)

/**
 * What the Activities bento actually shows: deduped, and tracks dropped —
 * the bento opens album / playlist / artist pages only, single plays don't
 * earn a card.
 */
internal fun selectHomeActivities(
    activities: List<ActivityEvent>,
): List<ActivityEvent> = dedupeActivitiesForHome(activities)
    .filterNot { it.entityType == ActivityEntityType.SONG.name }

/**
 * The albums the Activities bento can show as an album card — its hero or a
 * supporting card — by raw id: the album entries among the [bentoEntries] it
 * seats from at this width ([homeActivityBentoEntries]; the widest bento's
 * [ActivityBentoUnitsXlEntries] when unknown). Recently Played leaves these
 * out, in the feed, where the width is known (YOI-53: counted to the widest
 * bento in the ViewModel, a phone dropped albums its bento never showed). A
 * song's play never earns a card, and a playlist's or an artist's card shows
 * that playlist or artist, not the album its play came from.
 */
internal fun homeActivityAlbumCards(
    activities: List<ActivityEvent>,
    bentoEntries: Int = ActivityBentoUnitsXlEntries,
): Set<String> = selectHomeActivities(activities)
    .take(bentoEntries)
    .filter { it.entityType == ActivityEntityType.ALBUM.name }
    .mapTo(HashSet()) { activity -> activityEntityRawId(activity, activity.entityId) }

/**
 * The hero (topmost, biggest) bento slot only ever shows an album or a
 * playlist — artists keep to the smaller cards. Shared with the ViewModel so
 * the hero footnote is resolved for the same entry the UI crowns.
 */
internal fun selectHomeHeroActivity(
    activities: List<ActivityEvent>,
): ActivityEvent? = selectHomeActivities(activities).firstOrNull {
    it.entityType == ActivityEntityType.ALBUM.name ||
        it.entityType == ActivityEntityType.PLAYLIST.name
}

/**
 * `ActivityEvent.entityId` / `songId` 历史上存过两种形态：
 *   • 裸 rawId — 当前所有写入路径（`YoinRepository.recordAlbumVisit` /
 *     `recordArtistVisit` 等）统一写入这个形态
 *   • 带 provider 前缀的 MediaId 字符串（形如 `"spotify:xxxxxx"`）— 来自
 *     老版本或某些 Subsonic 路径的遗留
 *
 * Home 聚合（去重 + MediaId 构造）必须先 normalize 到纯 rawId，否则:
 *   1. 两种格式的同一实体会被 `distinctBy` 当成不同 key，导致同一张专辑
 *      在 Activities 列表里出现两次
 *   2. 拼 `"${activity.provider}:$entityId"` 时如果 entityId 已经含前缀，
 *      就会得到 `"spotify:spotify:xxx"` 被 Spotify API 当成 rawId 塞进
 *      `/v1/albums/...` 返回 400
 * 只剥本 provider 的前缀：Apple Music 资料库 rawId 自带冒号（`library:l.xxx`）。
 */
internal fun activityEntityRawId(activity: ActivityEvent, raw: String): String =
    MediaId.storedRawId(activity.provider, raw)

private fun homeActivityDedupKey(activity: ActivityEvent): String {
    val canonicalEntityId = when (activity.entityType) {
        ActivityEntityType.SONG.name ->
            activityEntityRawId(activity, activity.songId ?: activity.entityId)
        else -> activityEntityRawId(activity, activity.entityId)
    }
    return "${activity.entityType}:$canonicalEntityId"
}

@Composable
private fun homeHeroFootnote(year: Int?, songCount: Int?, minutes: Int?, fallback: String?): List<MetaGroup> {
    if (year == null && songCount == null && minutes == null) {
        return fallback?.let { listOf(MetaGroup.Plain(it)) } ?: emptyList()
    }
    return buildList {
        if (year != null) add(MetaGroup.Plain(year.toString()))
        if (songCount != null && songCount > 0) {
            add(MetaGroup.Stat(songCount.toString(), pluralStringResource(R.plurals.home_unit_songs, songCount)))
        }
        if (minutes != null && minutes > 0) {
            add(MetaGroup.Stat(minutes.toString(), pluralStringResource(R.plurals.home_unit_minutes, minutes)))
        }
    }
}

private fun buildActivityEntries(
    activities: List<ActivityEvent>,
    buildCoverArtUrl: (String) -> String,
    resources: Resources,
    // 6 = the phone bento's historical cap (hero + 3 supporting from the top
    // 6); the unit bento (feed units ≥ 3) asks for [ActivityBentoUnitsMaxEntries].
    // The default keeps the phone pipeline byte-identical.
    limit: Int = 6,
): List<HomeMomentEntry> = selectHomeActivities(activities).take(limit).map { activity ->
    val stableId = "activity:${activity.id}:${activity.entityType}:${activity.entityId}:${activity.actionType}"
    val rawEntityId = activityEntityRawId(activity, activity.entityId)
    val entityMediaId = "${activity.provider}:$rawEntityId"
    val target: HomeEntryTarget = when (activity.entityType) {
        ActivityEntityType.ALBUM.name -> HomeEntryTarget.Album(entityMediaId, stableId)
        ActivityEntityType.ARTIST.name -> HomeEntryTarget.Artist(entityMediaId)
        ActivityEntityType.PLAYLIST.name -> HomeEntryTarget.Playlist(entityMediaId)
        else -> HomeEntryTarget.SongTarget(activity.asSong())
    }
    // An album's name without Apple Music's " - Single" / " - EP" (the row keeps no kind).
    val title = if (activity.entityType == ActivityEntityType.ALBUM.name) {
        albumDisplayName(activity.title, activity.provider)
    } else {
        activity.title
    }
    val coverArtUrl = buildActivityCoverArtUrl(activity, buildCoverArtUrl)
    HomeMomentEntry(
        stableId = stableId,
        entityType = activity.entityType,
        title = title,
        subtitle = activity.subtitle.ifBlank {
            when (activity.entityType) {
                ActivityEntityType.ARTIST.name -> resources.getString(R.string.home_activity_fallback_artist)
                else -> resources.getString(R.string.home_activity_fallback_recent)
            }
        },
        typeLabel = activityTypeLabel(activity.entityType, resources),
        timeAgo = formatTimeAgo(activity.timestamp, resources),
        coverArtUrl = coverArtUrl,
        target = target,
        menu = activityCardMenu(activity, target, title, coverArtUrl),
    )
}

/** An activity card's menu: what it opens, named as the card names it. */
private fun activityCardMenu(
    activity: ActivityEvent,
    target: HomeEntryTarget,
    title: String,
    coverUrl: String?,
): HomeCardMenu? {
    val cover = CoverRef.fromStorageKey(activityCoverKey(activity))
    return when (target) {
        is HomeEntryTarget.Album -> MediaId.parseOrNull(target.albumId)
            ?.let { albumCardMenu(cardAlbum(it, title, activity.subtitle, cover), coverUrl) }
        is HomeEntryTarget.Artist -> MediaId.parseOrNull(target.artistId)
            ?.let { artistCardMenu(it, title, cover, coverUrl) }
        // The row's stand-in owner ("Playlist") is not a name.
        is HomeEntryTarget.Playlist -> MediaId.parseOrNull(target.playlistId)
            ?.let { playlistCardMenu(cardPlaylist(it, title, playlistSubtitle(activity.subtitle).first, cover), coverUrl) }
        is HomeEntryTarget.SongTarget -> HomeCardMenu.Song(target.song)
    }
}

private fun ActivityEvent.asSong(): Track = Track(
    id = MediaId(provider, songId ?: entityId),
    title = title,
    artist = subtitle,
    artistId = artistId?.takeIf { !it.isNullOrBlank() }?.let { MediaId(provider, it) },
    album = null,
    albumId = albumId.takeIf { !it.isNullOrBlank() }?.let { MediaId(provider, it) },
    // Reconstitute the stored key into the right CoverRef variant. URLs round-
    // trip as Url (Spotify), everything else as SourceRelative (Subsonic).
    coverArt = CoverRef.fromStorageKey(coverArtId),
    durationSec = null,
    trackNumber = null,
    year = null,
    genre = null,
    userRating = null,
)

/**
 * Stored `coverArtId` is a storage-key string: either a direct URL
 * (Spotify) or a Subsonic raw id. Direct URLs bypass the Subsonic resolver.
 * The fallback cascade (coverArtId → album entityId → albumId) only makes
 * sense on Subsonic; Spotify provider rows without a storage key have no
 * useful id to hand to `buildCoverArtUrl`.
 */
internal fun buildActivityCoverArtUrl(
    activity: ActivityEvent,
    buildCoverArtUrl: (String) -> String,
): String? {
    val key = activityCoverKey(activity) ?: return null
    return when (val ref = CoverRef.fromStorageKey(key)) {
        is CoverRef.Url -> ref.url
        is CoverRef.SourceRelative -> buildCoverArtUrl(ref.coverArtId).takeIf { it.isNotBlank() }
        null -> null
    }
}

private fun activityCoverKey(activity: ActivityEvent): String? = activity.coverArtId
    ?: activity.entityId.takeIf {
        activity.entityType == ActivityEntityType.ALBUM.name &&
            activity.provider == MediaId.PROVIDER_SUBSONIC
    }
    ?: activity.albumId?.takeIf {
        it.isNotBlank() && activity.provider == MediaId.PROVIDER_SUBSONIC
    }

private fun resolveHomeCoverArtUrl(
    ref: CoverRef?,
    buildCoverArtUrl: (String) -> String,
): String? = when (ref) {
    null -> null
    is CoverRef.Url -> ref.url
    is CoverRef.SourceRelative -> buildCoverArtUrl(ref.coverArtId)
}

/** A recently added track's cover: its own, else its album's. */
private fun recentlyAddedTrackCoverUrl(track: Track, buildCoverArtUrl: (String) -> String): String? =
    resolveHomeCoverArtUrl(track.coverArt, buildCoverArtUrl) ?: track.albumId?.let { buildCoverArtUrl(it.rawId) }

private fun activityTypeLabel(entityType: String, resources: Resources): String = when (entityType) {
    ActivityEntityType.ALBUM.name -> resources.getString(R.string.home_activity_type_album)
    ActivityEntityType.ARTIST.name -> resources.getString(R.string.home_activity_type_artist)
    ActivityEntityType.PLAYLIST.name -> resources.getString(R.string.home_activity_type_playlist)
    else -> resources.getString(R.string.home_activity_type_track)
}

private fun LazyListState.isAtTop(): Boolean =
    firstVisibleItemIndex == 0 && firstVisibleItemScrollOffset == 0

internal fun formatTimeAgo(timestampMillis: Long, resources: Resources): String {
    val diff = System.currentTimeMillis() - timestampMillis
    val minutes = diff / 60_000L
    val hours = minutes / 60L
    val days = hours / 24L
    return when {
        minutes < 1L -> resources.getString(R.string.home_time_just_now)
        minutes < 60L -> resources.quantity(R.plurals.home_time_minutes_ago, minutes)
        hours < 24L -> resources.quantity(R.plurals.home_time_hours_ago, hours)
        days < 7L -> resources.quantity(R.plurals.home_time_days_ago, days)
        else -> resources.quantity(R.plurals.home_time_weeks_ago, days / 7)
    }
}

private fun Resources.quantity(id: Int, count: Long): String {
    val n = count.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
    return getQuantityString(id, n, n)
}
