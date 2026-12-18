@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.inbox

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.itemsIndexed
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.material3.TextButton
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.unit.toSize
import com.gpo.yoin.R
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.data.inbox.InboxOriginal
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.profile.ProviderKind
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.YoinExtendedFloatingActionButton
import com.gpo.yoin.ui.component.YoinFilledTonalButton
import com.gpo.yoin.ui.component.YoinLoadingIndicator
import com.gpo.yoin.ui.component.doodle.doodleSize
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.experience.LayoutMode
import com.gpo.yoin.ui.experience.LocalYoinWindowInfo
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.home.WidgetBackdropArtwork
import com.gpo.yoin.ui.home.WidgetShapeKind
import com.gpo.yoin.ui.library.LibraryHeadTool
import com.gpo.yoin.ui.library.floatingBottomGroupContentPadding
import com.gpo.yoin.ui.settings.serviceIdentity
import com.gpo.yoin.ui.theme.YoinContainerShapes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinShapeTokens
import com.gpo.yoin.ui.theme.YoinTheme
import com.gpo.yoin.ui.tips.demoTarget
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * What a row does with an entry's own audio and the versions its accounts found (Inbox phase 2): the cover's ▶,
 * 播原件, a destination's row, 改名, 下载到手机文件 and 打开原链接. No-ops by default (previews, renders).
 */
@Stable
internal class InboxOriginalActions(
    val play: (rowId: String) -> Unit = {},
    val playOriginal: (rowId: String) -> Unit = {},
    val playOn: (rowId: String, profileId: String) -> Unit = { _, _ -> },
    val rename: (rowId: String, title: String, artist: String) -> Unit = { _, _, _ -> },
    val download: (rowId: String) -> Unit = {},
    val openLink: (rowId: String) -> Unit = {},
)

/** How far a row is pulled (of its width) before letting go adds it; the haptic tick sits on the line. */
private const val SwipeCommitFraction = 0.38f

/** A fling this fast to the start adds it whatever the distance (px/s). */
private const val SwipeCommitVelocity = 1_400f

/** How far across the slide is when the fold may begin, and the beat the filled pill holds first. */
private const val FoldStartFraction = 0.97f
private const val FoldHoldMs = 120L

private val RowCover = 64.dp

/** An opened row's panel spans the row, inset as the row's cover is (YOI-97). */
private val PanelInset = 16.dp

/** Wider windows lay the scrapbook's pieces out in lanes at least this wide. */
private val ScrapLaneMin = 210.dp

/**
 * A row's swipe: [offset] (px; < 0: pulled toward the start, 加入资料库; > 0: pulled toward the end, 归档) and
 * [collapse] (0 → 1: the row's height folding away once done). One model for the drag, the release and the
 * buttons, so all of them look the same; renders drive it directly.
 */
@Stable
internal class InboxSwipeState {
    val offset = Animatable(0f)
    val collapse = Animatable(0f)
    var widthPx by mutableFloatStateOf(1f)

    /** Whether the pull to the start (加入资料库) is open: the account in use has the entry. */
    var allowAdd by mutableStateOf(true)

    /** -1 once added (slid to the start), +1 once archived (slid to the end), 0 before. */
    var committed by mutableIntStateOf(0)
        private set

    private val line: Float get() = widthPx * SwipeCommitFraction

    /** The pull is past the line toward the start (加入资料库). */
    val armedAdd: Boolean get() = committed < 0 || (committed == 0 && -offset.value >= line)

    /** The pull is past the line toward the end (归档). */
    val armedArchive: Boolean get() = committed > 0 || (committed == 0 && offset.value >= line)

    val armed: Boolean get() = armedAdd || armedArchive

    /** 0 at rest, 1 at the commit line, either way. */
    val pull: Float get() = (kotlin.math.abs(offset.value) / line).coerceIn(0f, 1.6f)

    suspend fun dragBy(delta: Float) {
        if (committed != 0) return
        offset.snapTo((offset.value + delta).coerceIn(if (allowAdd) -widthPx else 0f, widthPx))
    }

    /** Where a release at [velocity] goes: -1 adds, +1 archives, 0 springs back (a fling the row can't take). */
    fun releaseDirection(velocity: Float): Int = when {
        committed != 0 -> 0
        allowAdd && (armedAdd || velocity < -SwipeCommitVelocity && offset.value < 0f) -> -1
        armedArchive || velocity > SwipeCommitVelocity && offset.value > 0f -> 1
        else -> 0
    }

    suspend fun settle(
        velocity: Float,
        slide: FiniteAnimationSpec<Float>,
        fold: FiniteAnimationSpec<Float>,
        onAdded: () -> Unit,
        onArchived: () -> Unit,
    ) {
        when (releaseDirection(velocity)) {
            -1 -> commit(-1, slide, fold, onAdded)
            1 -> commit(1, slide, fold, onArchived)
            else -> if (committed == 0) offset.animateTo(0f, slide)
        }
    }

    /**
     * The row slides off toward [direction] (-1 the start, +1 the end), its pill filling the row and saying so;
     * the fold starts as the slide lands (not when its spring has fully settled), so the confirmation reads for a
     * beat and no longer.
     */
    suspend fun commit(direction: Int, slide: FiniteAnimationSpec<Float>, fold: FiniteAnimationSpec<Float>, onDone: () -> Unit) {
        // Once is enough: a second tap on the opened row's Add or Archive mid-slide does nothing.
        if (committed != 0) return
        committed = direction
        coroutineScope {
            launch { offset.animateTo(direction * widthPx, slide) }
            snapshotFlow { kotlin.math.abs(offset.value) >= widthPx * FoldStartFraction }.first { it }
            delay(FoldHoldMs)
            collapse.animateTo(1f, fold)
        }
        onDone()
    }
}

/**
 * Swipe states by entry id (so a row keeps its own while the list moves). A row that leaves the list drops its
 * state, so one that comes back (a library write that failed) starts at rest.
 */
@Stable
internal class InboxSwipeStates {
    private val map = mutableStateMapOf<String, InboxSwipeState>()

    operator fun get(id: String): InboxSwipeState = map.getOrPut(id) { InboxSwipeState() }

    fun retain(ids: Set<String>) {
        map.keys.retainAll(ids)
    }
}

@Composable
internal fun rememberInboxSwipeStates(): InboxSwipeStates = remember { InboxSwipeStates() }

/** Now, a minute at a time: the rows' "12 分钟前". */
@Composable
internal fun rememberInboxNow(): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(MINUTE_MS)
            now = System.currentTimeMillis()
        }
    }
    return now
}

private const val MINUTE_MS = 60_000L

/**
 * The Inbox chip's view in Library: the rows (newest first) or the empty doodle, and the "+" as Library's
 * extended FAB (the one New playlist uses). No count up top (owner 12-04: counting pushes); a full Inbox shows
 * only by its oldest row dissolving (and the red mark by the chip, drawn by Library's chip row). The one count is
 * the small footnote at the list's end.
 */
@Composable
internal fun InboxPane(
    state: InboxUiState,
    onAddToLibrary: (rowId: String, profileId: String?) -> Unit,
    onResearch: (rowId: String, profileId: String) -> Unit,
    onAddClick: () -> Unit,
    onCapacityClick: () -> Unit,
    modifier: Modifier = Modifier,
    onArchive: (rowId: String) -> Unit = {},
    onUnarchive: (rowId: String) -> Unit = {},
    onArchiveNoteDismiss: () -> Unit = {},
    onOpen: (rowId: String) -> Unit = {},
    onPlayPlaylist: (rowId: String, profileId: String) -> Unit = { _, _ -> },
    onSavePlaylist: (rowId: String, profileId: String) -> Unit = { _, _ -> },
    actions: InboxOriginalActions = InboxOriginalActions(),
    now: Long = rememberInboxNow(),
    gridState: LazyStaggeredGridState = rememberLazyStaggeredGridState(),
    swipeStates: InboxSwipeStates = rememberInboxSwipeStates(),
    initiallyExpanded: String? = null,
    initiallyArchiveOpen: Boolean = false,
    // The opened entry held outside (the tip page's demo opens one on cue); null = the pane keeps its own.
    expandedOverride: (() -> String?)? = null,
    // Debug builds: the capacity page (its debug switch) stays one link away even when the Inbox has no cap.
    debugCapacityLink: Boolean = false,
    // A recognized song flying in from the "+" sheet (听歌识曲's 加入收件箱): its row hides its cover until it lands.
    landing: InboxLanding? = null,
    landingTarget: InboxLandingTarget? = null,
    onLandingShown: () -> Unit = {},
    // The kind the Inbox chip's split pill picked (YOI-92); null = every kind.
    kindFilter: InboxKind? = null,
    // The drop area's ways in (YOI-97): 粘贴, 选图片, 听歌识曲 (null: no recognizer in this build). 更多方式 is
    // [onAddClick], the whole sheet.
    onPaste: () -> Unit = onAddClick,
    onPickImages: () -> Unit = {},
    onListen: (() -> Unit)? = null,
    // A picture opened: its own page (its songs, 选词搜索, Google Lens).
    onOpenImage: (rowId: String) -> Unit = {},
    // The Inbox's search (YOI-97): what is typed narrows the list, pictures found by their words too.
    onSearch: (String) -> Unit = {},
    initiallySearching: Boolean = false,
) {
    var ownExpanded by rememberSaveable { mutableStateOf(initiallyExpanded) }
    val expandedId = expandedOverride?.invoke() ?: ownExpanded
    var archiveOpen by rememberSaveable { mutableStateOf(initiallyArchiveOpen) }
    var searching by rememberSaveable { mutableStateOf(initiallySearching || state.search != null) }
    val bottom = floatingBottomGroupContentPadding()
    val ids = remember(state.rows) { state.rows.mapTo(HashSet()) { it.id } }
    LaunchedEffect(ids) { swipeStates.retain(ids) }
    Box(modifier) {
        AnimatedContent(
            targetState = state.loaded && state.isEmpty,
            transitionSpec = {
                YoinMotion.fadeIn(role = YoinMotionRole.Standard) togetherWith
                    YoinMotion.fadeOut(role = YoinMotionRole.Standard)
            },
            label = "inboxEmpty",
            modifier = Modifier.fillMaxSize(),
        ) { empty ->
            if (empty) {
                // Nothing left (the last entry archived, added to a library, or none yet): the doodle, under the
                // free Inbox's one-time note when a last archive brought it up.
                Column(Modifier.fillMaxSize()) {
                    AnimatedVisibility(
                        visible = state.archiveNote,
                        enter = YoinMotion.expandVertically(role = YoinMotionRole.Standard) +
                            YoinMotion.fadeIn(role = YoinMotionRole.Standard),
                        exit = YoinMotion.shrinkVertically(role = YoinMotionRole.Standard) +
                            YoinMotion.fadeOut(role = YoinMotionRole.Standard),
                    ) {
                        InboxArchiveNote(onDismiss = onArchiveNoteDismiss, modifier = Modifier.padding(top = 8.dp))
                    }
                    InboxDropArea(
                        onPaste = onPaste,
                        onPick = onPickImages,
                        onListen = onListen,
                        onMore = onAddClick,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    InboxEmpty(Modifier.fillMaxWidth().weight(1f).padding(bottom = bottom))
                }
            } else {
                InboxList(
                    state = state,
                    now = now,
                    expandedId = expandedId,
                    gridState = gridState,
                    bottomPadding = bottom + 16.dp,
                    swipeStates = swipeStates,
                    onToggle = { id -> ownExpanded = if (ownExpanded == id) null else id },
                    onAddToLibrary = onAddToLibrary,
                    onResearch = onResearch,
                    onCapacityClick = onCapacityClick,
                    debugCapacityLink = debugCapacityLink,
                    onArchive = onArchive,
                    onUnarchive = onUnarchive,
                    onArchiveNoteDismiss = onArchiveNoteDismiss,
                    onOpen = onOpen,
                    onPlayPlaylist = onPlayPlaylist,
                    onSavePlaylist = onSavePlaylist,
                    actions = actions,
                    archiveOpen = archiveOpen,
                    onArchiveOpenChange = { archiveOpen = it },
                    kindFilter = kindFilter,
                    landing = landing,
                    landingTarget = landingTarget,
                    onLandingShown = onLandingShown,
                    drop = {
                        InboxDropArea(onPaste = onPaste, onPick = onPickImages, onListen = onListen, onMore = onAddClick, modifier = it)
                    },
                    onOpenImage = onOpenImage,
                    searching = searching,
                    onSearchingChange = { open ->
                        searching = open
                        if (!open) onSearch("")
                    },
                    onSearch = onSearch,
                )
            }
        }
    }
}

/** The empty doodle over one line, the state pages' voice (bodyLarge, onSurfaceVariant, centred). */
@Composable
internal fun InboxEmpty(modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val size = doodleSize(maxWidth - 48.dp, maxHeight, reserve = 120.dp)
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(bottom = 24.dp)) {
            if (size != null) {
                InboxDoodle(Modifier.size(size))
                Spacer(Modifier.height(16.dp))
            }
            Text(
                text = stringResource(R.string.inbox_empty),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 32.dp),
            )
        }
    }
}

@Composable
private fun InboxList(
    state: InboxUiState,
    now: Long,
    expandedId: String?,
    gridState: LazyStaggeredGridState,
    bottomPadding: androidx.compose.ui.unit.Dp,
    swipeStates: InboxSwipeStates,
    onToggle: (String) -> Unit,
    onAddToLibrary: (String, String?) -> Unit,
    onResearch: (String, String) -> Unit,
    onCapacityClick: () -> Unit,
    debugCapacityLink: Boolean,
    onArchive: (String) -> Unit,
    onUnarchive: (String) -> Unit,
    onArchiveNoteDismiss: () -> Unit,
    onOpen: (String) -> Unit,
    onPlayPlaylist: (String, String) -> Unit,
    onSavePlaylist: (String, String) -> Unit,
    actions: InboxOriginalActions,
    archiveOpen: Boolean,
    onArchiveOpenChange: (Boolean) -> Unit,
    landing: InboxLanding?,
    landingTarget: InboxLandingTarget?,
    onLandingShown: () -> Unit,
    kindFilter: InboxKind?,
    drop: @Composable (Modifier) -> Unit,
    onOpenImage: (String) -> Unit,
    searching: Boolean,
    onSearchingChange: (Boolean) -> Unit,
    onSearch: (String) -> Unit,
) {
    // The kind picked in the chip's pill (YOI-92): the rows and the archive narrowed to it. The cap and the
    // footnote still count every row, and the oldest row still dissolves only when it is the Inbox's oldest.
    // The search (YOI-97) narrows them again to what it found; the archive opens on what it found there.
    val search = state.search?.takeIf { searching }
    val rows = remember(state.rows, kindFilter, search) {
        state.rows.filter { (kindFilter == null || it.kind == kindFilter) && (search == null || it.id in search.ids) }
    }
    val archived = remember(state.archived, kindFilter, search) {
        state.archived.filter { (kindFilter == null || it.kind == kindFilter) && (search == null || it.id in search.ids) }
    }
    val archiveShown = archiveOpen || (search != null && archived.isNotEmpty())
    val scope = rememberCoroutineScope()
    // While a recognized song lands, the rows make room on the recognition's own spring.
    val placement = if (landing != null) {
        YoinMotion.recognitionRowSpring(IntOffset.VisibilityThreshold)
    } else {
        YoinMotion.itemPlacementSpring(IntOffset.VisibilityThreshold)
    }
    val wide = LocalYoinWindowInfo.current.layoutMode != LayoutMode.Compact &&
        !LocalYoinWindowInfo.current.isCompactHeight
    val phase = rememberInboxDissolvePhase()
    val limit = state.limit
    // A new entry lands on top: the list keeps its place by key, so bring the top into view when the list was
    // already near it (not when the listener is reading further down).
    val top = state.rows.firstOrNull()?.id
    LaunchedEffect(top) {
        if (top != null && gridState.firstVisibleItemIndex <= 1) gridState.animateScrollToItem(0)
    }
    // The scrapbook (YOI-97): each day's pieces in lanes, two on a phone, more as the window grows. An opened entry
    // spans the day as the full row (its accounts); staggered, so pieces of different heights leave no holes.
    val days = remember(rows) { inboxDays(rows) }
    // An opened entry spans the day below both lanes, which can drop it under the fold: bring it up when its top
    // would sit in the last third of the view, or out of it.
    LaunchedEffect(expandedId) {
        val id = expandedId ?: return@LaunchedEffect
        var index = 1 + (if (search == null) 1 else 0) + (if (search != null && rows.isEmpty() && archived.isEmpty()) 1 else 0) +
            (if (state.archiveNote) 1 else 0)
        var found = false
        for (day in days) {
            index += 1
            val at = day.rows.indexOfFirst { it.id == id }
            if (at >= 0) {
                index += at
                found = true
                break
            }
            index += day.rows.size
        }
        if (!found) return@LaunchedEffect
        withFrameNanos { }
        val info = gridState.layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.key == id }
        val fold = info.viewportEndOffset - (info.viewportEndOffset - info.viewportStartOffset) / 3
        if (item == null || item.offset.y < info.viewportStartOffset || item.offset.y > fold) {
            gridState.animateScrollToItem(index)
        }
    }
    LazyVerticalStaggeredGrid(
        columns = if (wide) StaggeredGridCells.Adaptive(ScrapLaneMin) else StaggeredGridCells.Fixed(2),
        state = gridState,
        contentPadding = PaddingValues(top = 8.dp, bottom = bottomPadding),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalItemSpacing = 0.dp,
        modifier = Modifier.fillMaxSize(),
    ) {
        // The tools line every view of Library has under its chips (YOI-92): the Inbox's search (YOI-97), and its
        // archive where it keeps one. Searching, the line is the search's field.
        item(key = "tools", span = StaggeredGridItemSpan.FullLine) {
            if (searching) {
                InboxSearchField(
                    query = state.search?.query.orEmpty(),
                    onQuery = onSearch,
                    onClose = { onSearchingChange(false) },
                    modifier = Modifier.animateItem(),
                )
            } else {
                InboxToolsRow(
                    onSearch = { onSearchingChange(true) },
                    onArchive = if (state.archived.isEmpty()) {
                        null
                    } else {
                        {
                            onArchiveOpenChange(true)
                            // The archive's header: after this line, the drop area, the note, the days and their
                            // pieces, and the footnote.
                            val footnote = (limit != null || debugCapacityLink) && rows.isNotEmpty()
                            val header = 2 + (if (state.archiveNote) 1 else 0) + days.size + rows.size + (if (footnote) 1 else 0)
                            scope.launch { gridState.animateScrollToItem(header) }
                        }
                    },
                    modifier = Modifier.animateItem(),
                )
            }
        }
        // While searching, what it found comes up to the field: the ways in step aside.
        if (search == null) {
            item(key = "drop", span = StaggeredGridItemSpan.FullLine) {
                drop(Modifier.padding(bottom = 4.dp).animateItem())
            }
        } else if (rows.isEmpty() && archived.isEmpty()) {
            item(key = "search-none", span = StaggeredGridItemSpan.FullLine) {
                Text(
                    stringResource(R.string.inbox_search_none, search.query.trim()),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp).animateItem(),
                )
            }
        }
        if (state.archiveNote) {
            item(key = "archive-note", span = StaggeredGridItemSpan.FullLine) {
                InboxArchiveNote(onDismiss = onArchiveNoteDismiss, modifier = Modifier.animateItem())
            }
        }
        days.forEach { day ->
            item(key = "day-${day.key}", span = StaggeredGridItemSpan.FullLine) {
                InboxDayHeader(dayLabel(day.key, now), day.rows.size, Modifier.animateItem())
            }
            itemsIndexed(
                day.rows,
                key = { _, row -> row.id },
                span = { _, row -> if (row.id == expandedId && row.image == null) StaggeredGridItemSpan.FullLine else StaggeredGridItemSpan.SingleLane },
            ) { index, row ->
                // The landing row itself doesn't slide or fade in: the flight brings its cover to wherever the grid
                // puts it, so its reported place is always its real one.
                val itemModifier = Modifier
                    .then(
                        if (landing?.entryId == row.id && !landing.landed) {
                            Modifier.animateItem(fadeInSpec = null, placementSpec = null, fadeOutSpec = null)
                        } else {
                            Modifier.animateItem(placementSpec = placement)
                        },
                    )
                    .demoTarget("inboxRow-${row.id}")
                InboxPiece(
                    row = row,
                    // Pieces tuck under the one above, never the first two of a day (they sit under the header).
                    lean = scrapLean(row.id, first = index < 2),
                    now = now,
                    expanded = row.id == expandedId,
                    rollsOffNext = state.full && row.id == state.rows.last().id,
                    dissolvePhase = phase,
                    swipe = swipeStates[row.id],
                    onToggle = { onToggle(row.id) },
                    onAddToLibrary = { profileId -> onAddToLibrary(row.id, profileId) },
                    onResearch = { profileId -> onResearch(row.id, profileId) },
                    onArchive = { onArchive(row.id) },
                    onOpen = { onOpen(row.id) },
                    onOpenImage = { onOpenImage(row.id) },
                    snippet = search?.snippets?.get(row.id),
                    onPlayPlaylist = { profileId -> onPlayPlaylist(row.id, profileId) },
                    onSavePlaylist = { profileId -> onSavePlaylist(row.id, profileId) },
                    actions = actions,
                    modifier = itemModifier,
                    landing = landing?.takeIf { it.entryId == row.id },
                    landingTarget = landingTarget,
                    onLandingShown = onLandingShown,
                )
            }
        }
        if ((limit != null || debugCapacityLink) && rows.isNotEmpty() && search == null) {
            item(key = "capacity", span = StaggeredGridItemSpan.FullLine) {
                InboxCapacityFootnote(
                    count = state.load,
                    limit = limit,
                    onLearnMore = onCapacityClick,
                    modifier = Modifier.animateItem(),
                )
            }
        }
        // The unlimited Inbox's archive, folded, at the very end.
        if (archived.isNotEmpty()) {
            item(key = "archived-header", span = StaggeredGridItemSpan.FullLine) {
                InboxArchivedHeader(
                    count = archived.size,
                    open = archiveShown,
                    onOpenChange = onArchiveOpenChange,
                    modifier = Modifier.animateItem(),
                )
            }
            if (archiveShown) {
                items(archived, key = { "archived-${it.id}" }) { row ->
                    InboxArchivedRow(row, onUnarchive = { onUnarchive(row.id) }, modifier = Modifier.animateItem())
                }
            }
        }
    }
}

/** The free Inbox's one-time note after a first archive: calm, on the list's top, gone once read. */
@Composable
private fun InboxArchiveNote(onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        shape = YoinContainerShapes.Card,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        Row(Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                YoinSymbols.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(12.dp))
            Text(
                stringResource(R.string.inbox_archive_note),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onDismiss, modifier = Modifier.handPointer()) {
                Text(stringResource(R.string.inbox_archive_note_ok))
            }
        }
    }
}

/**
 * The Inbox's tools line, as every view of Library has one under its chips (the order and grid / list elsewhere):
 * 搜索 at its start (YOI-97), which turns the line into the search's field, and 已归档 at its end (where there is an
 * archive), which opens the archive at the list's end and goes to it.
 */
@Composable
private fun InboxToolsRow(onSearch: () -> Unit, onArchive: (() -> Unit)?, modifier: Modifier = Modifier) {
    val haptics = rememberYoinHaptics()
    Row(modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        LibraryHeadTool(
            label = stringResource(R.string.inbox_search),
            icon = YoinSymbols.Search,
            onClick = {
                haptics.performTick()
                onSearch()
            },
        )
        Spacer(Modifier.weight(1f))
        if (onArchive != null) {
            LibraryHeadTool(
                label = stringResource(R.string.inbox_archived),
                icon = YoinSymbols.Folder,
                onClick = {
                    haptics.performTick()
                    onArchive()
                },
                endAligned = true,
            )
        }
    }
}

/**
 * The Inbox's search field (YOI-97), in the tools line's place: what is typed narrows the list to the entries that
 * hold it, and the pictures with it among the words read off them. ✕ ends the search (back to the whole list).
 */
@Composable
private fun InboxSearchField(query: String, onQuery: (String) -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val haptics = rememberYoinHaptics()
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    var text by rememberSaveable { mutableStateOf(query) }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .background(scheme.surfaceContainerHigh)
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(YoinSymbols.Search, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (text.isEmpty()) {
                Text(
                    stringResource(R.string.inbox_search_hint),
                    style = MaterialTheme.typography.bodyLarge,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            androidx.compose.foundation.text.BasicTextField(
                value = text,
                onValueChange = {
                    text = it
                    onQuery(it)
                },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = scheme.onSurface),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(scheme.primary),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        }
        IconButton(
            onClick = {
                haptics.performTick()
                text = ""
                onClose()
            },
            modifier = Modifier.handPointer(),
        ) {
            Icon(YoinSymbols.Close, contentDescription = stringResource(R.string.inbox_search_close), tint = scheme.onSurfaceVariant)
        }
    }
}

/** 已归档 · N, folded until tapped (the unlimited Inbox). */
@Composable
private fun InboxArchivedHeader(count: Int, open: Boolean, onOpenChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val haptics = rememberYoinHaptics()
    val turn by animateFloatAsState(
        targetValue = if (open) 180f else 0f,
        animationSpec = YoinMotion.defaultSpatialSpec(role = YoinMotionRole.Standard),
        label = "inboxArchivedChevron",
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 16.dp)
            .clickable(role = Role.Button) {
                haptics.performTick()
                onOpenChange(!open)
            }
            .handPointer()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(YoinSymbols.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Text(
            stringResource(R.string.inbox_archived),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(8.dp))
        Text(
            count.toString(),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
            modifier = Modifier.weight(1f),
        )
        Icon(
            YoinSymbols.ChevronDown,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp).graphicsLayer { rotationZ = turn },
        )
    }
}

/** An archived entry: quieter, with the way back to the top of the list. */
@Composable
private fun InboxArchivedRow(row: InboxRowUi, onUnarchive: () -> Unit, modifier: Modifier = Modifier) {
    val haptics = rememberYoinHaptics()
    Row(
        modifier = modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(48.dp).graphicsLayer { alpha = 0.72f }) {
            WidgetBackdropArtwork(
                model = row.coverUrl,
                kind = row.kind.shapeKind(),
                contentDescription = rowTitle(row),
                extractBackdropColors = true,
                requestSizePx = 200,
                pressMorph = false,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                rowTitle(row),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(bylineOf(row), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(
            onClick = {
                haptics.performClick()
                onUnarchive()
            },
            modifier = Modifier.handPointer(),
        ) {
            Icon(
                YoinSymbols.Undo,
                contentDescription = stringResource(R.string.inbox_unarchive),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * The list's last word, small and out of the way (owner 12-04): "7/10", and under it, smaller, an underlined
 * link to the capacity page (the same page the red mark opens). Nothing up top counts; only this footnote does.
 */
@Composable
internal fun InboxCapacityFootnote(count: Int, limit: Int?, onLearnMore: () -> Unit, modifier: Modifier = Modifier) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        modifier = modifier.fillMaxWidth().padding(top = 20.dp, bottom = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // No cap (the unlimited Inbox, reached here only in a debug build): no count, the link alone.
        if (limit != null) {
            val countDescription = stringResource(R.string.inbox_footnote_count_cd, count, limit)
            Text(
                text = stringResource(R.string.inbox_footnote_count, count, limit),
                style = MaterialTheme.typography.labelSmall,
                color = muted.copy(alpha = 0.8f),
                modifier = Modifier.semantics { contentDescription = countDescription },
            )
        }
        Text(
            text = stringResource(R.string.inbox_footnote_learn),
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, textDecoration = TextDecoration.Underline),
            color = muted,
            modifier = Modifier
                .clip(YoinShapeTokens.Full)
                .clickable(role = Role.Button, onClick = onLearnMore)
                .handPointer()
                .padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}

/**
 * One entry: its cover on its shape (a song's circle, an album's bun, as in Library), title, "artist · album",
 * and the tiny line — where it came from, when, and which accounts have it. A tap opens the per-account rows;
 * the button at the end, or a pull to the start, adds it to the library of the account in use (and out of the
 * Inbox). [rollsOffNext] (the oldest, in a full Inbox) breaks its cover up into dots from the start edge, no words.
 */
@Composable
internal fun InboxRow(
    row: InboxRowUi,
    now: Long,
    expanded: Boolean,
    rollsOffNext: Boolean,
    dissolvePhase: () -> Float,
    swipe: InboxSwipeState,
    onToggle: () -> Unit,
    onAddToLibrary: (profileId: String?) -> Unit,
    onResearch: (profileId: String) -> Unit,
    modifier: Modifier = Modifier,
    onArchive: () -> Unit = {},
    onOpen: () -> Unit = {},
    onPlayPlaylist: (profileId: String) -> Unit = {},
    onSavePlaylist: (profileId: String) -> Unit = {},
    actions: InboxOriginalActions = InboxOriginalActions(),
    landing: InboxLanding? = null,
    landingTarget: InboxLandingTarget? = null,
    onLandingShown: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    // A recognized song landing here: its cover springs into place, then its words spring in cleanly.
    val words = remember(row.id) { Animatable(if (landing != null && !landing.landed) 0f else 1f) }
    val landed = landing?.landed
    val wordsSpec = YoinMotion.recognitionRowSpring<Float>()
    LaunchedEffect(landed) {
        if (landed == true) {
            words.animateTo(1f, wordsSpec)
            onLandingShown()
        }
    }
    val haptics = rememberYoinHaptics()
    val canAdd = row.canAddHere
    val dissolve by animateFloatAsState(
        targetValue = if (rollsOffNext) 1f else 0f,
        animationSpec = YoinMotion.slowEffectsSpec(role = YoinMotionRole.Standard),
        label = "inboxRollsOff",
    )
    val playLabel = stringResource(R.string.inbox_play)
    InboxSwipeFrame(
        swipe = swipe,
        canAdd = canAdd,
        onAdded = { onAddToLibrary(null) },
        onArchived = onArchive,
        modifier = modifier,
    ) { commit, archive ->
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggle)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val title = rowTitle(row)
                // The cover's press is its own squeeze (elasticPress), never a ripple: a ripple fills the cover's
                // square box and read as a square shadow under the shaped cover (YOI-97).
                val coverPress = remember { MutableInteractionSource() }
                Box(
                    Modifier
                        .size(RowCover)
                        .then(
                            if (landing != null) {
                                Modifier
                                    .onGloballyPositioned { landingTarget?.bounds = Rect(it.positionOnScreen(), it.size.toSize()) }
                                    .graphicsLayer { alpha = if (landing.landed) 1f else 0f }
                            } else {
                                Modifier
                            },
                        )
                        .inboxEdgeDissolve(amount = { dissolve }, phase = dissolvePhase)
                        // The cover plays (Inbox phase 2): its own audio, else the version the account in use has.
                        .then(
                            if (row.canPlay) {
                                Modifier
                                    .clickable(
                                        interactionSource = coverPress,
                                        indication = null,
                                        role = Role.Button,
                                        onClickLabel = playLabel,
                                    ) {
                                        haptics.performClick()
                                        actions.play(row.id)
                                    }
                                    .handPointer()
                            } else {
                                Modifier
                            },
                        ),
                ) {
                    WidgetBackdropArtwork(
                        model = row.coverUrl,
                        kind = row.kind.shapeKind(),
                        contentDescription = title,
                        extractBackdropColors = true,
                        requestSizePx = 256,
                        interactionSource = coverPress.takeIf { row.canPlay },
                        pressMorph = false,
                        modifier = Modifier.fillMaxSize(),
                    )
                    InboxCoverPlayMark(row.playState, Modifier.matchParentSize())
                }
                Spacer(Modifier.width(14.dp))
                Column(
                    Modifier
                        .weight(1f)
                        .graphicsLayer {
                            alpha = words.value.coerceIn(0f, 1f)
                            translationX = (1f - words.value) * 10.dp.toPx()
                        },
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = bylineOf(row),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    InboxMarkLine(row, now)
                }
                Spacer(Modifier.width(8.dp))
                InboxRowAction(row = row, canAdd = canAdd, onAdd = commit, onOpen = onOpen, onPlay = { actions.play(row.id) }, onToggle = onToggle)
            }
            AnimatedVisibility(
                visible = expanded,
                enter = YoinMotion.expandVertically(role = YoinMotionRole.Standard) +
                    YoinMotion.fadeIn(role = YoinMotionRole.Standard),
                exit = YoinMotion.shrinkVertically(role = YoinMotionRole.Standard) +
                    YoinMotion.fadeOut(role = YoinMotionRole.Standard),
            ) {
                val original = row.original
                if (original != null) {
                    InboxOriginalPanel(
                        row = row,
                        original = original,
                        // The row's full width, not under its words only (YOI-97: it read as a sliver).
                        startInset = PanelInset,
                        onPlayOriginal = { actions.playOriginal(row.id) },
                        onRename = { title, artist -> actions.rename(row.id, title, artist) },
                        onDownload = { actions.download(row.id) },
                        onPlayOn = { profileId -> actions.playOn(row.id, profileId) },
                        onAdd = { account -> if (account.isActive) commit() else onAddToLibrary(account.profileId) },
                        onPlayPlaylist = onPlayPlaylist,
                        onArchive = archive,
                        onOpenLink = { actions.openLink(row.id) }.takeIf { original.type == InboxOriginal.Type.NavidromeShare },
                        onOpenTracks = onOpen.takeIf { row.opensTrackList },
                    )
                    return@AnimatedVisibility
                }
                InboxMatchPanel(
                    accounts = row.accounts,
                    playlistAccounts = row.playlistAccounts,
                    onAdd = { account -> if (account.isActive) commit() else onAddToLibrary(account.profileId) },
                    onResearch = { account -> onResearch(account.profileId) },
                    onPlayPlaylist = onPlayPlaylist,
                    onSavePlaylist = onSavePlaylist,
                    onArchive = archive,
                    // (a list split from text has no link: it opens as its songs' page)
                    onOpen = onOpen.takeIf { row.linkUrl != null || row.artistId != null || row.playlistAccounts.isNotEmpty() },
                )
            }
        }
    }
}

/**
 * A row's (or a scrapbook piece's) one button: the playlist's progress, 加入资料库, ▶ for audio of its own, open
 * in Yoin, or look again.
 */
@Composable
internal fun InboxRowAction(
    row: InboxRowUi,
    canAdd: Boolean,
    onAdd: () -> Unit,
    onOpen: () -> Unit,
    onPlay: () -> Unit,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val playlistProgress = row.playlistProgress
    if (playlistProgress != null) {
        InboxPlaylistWavyProgress(
            progress = playlistProgress,
            onClick = onOpen,
            modifier = modifier,
        )
    } else if (canAdd) {
        FilledTonalIconButton(onClick = onAdd, modifier = modifier.handPointer()) {
            Icon(YoinSymbols.LibraryAdd, contentDescription = stringResource(R.string.inbox_add_to_library))
        }
    } else if (row.original?.playable == true) {
        // Nowhere to add it yet, but it plays (Inbox phase 2): ▶, or its songs for an album or playlist.
        FilledTonalIconButton(
            onClick = { if (row.opensTrackList) onOpen() else onPlay() },
            modifier = modifier.handPointer(),
        ) {
            Icon(
                YoinSymbols.PlayFilled,
                contentDescription = stringResource(if (row.opensTrackList) R.string.inbox_open_tracks else R.string.inbox_play),
            )
        }
    } else if (row.opensInYoin) {
        // A playlist, an artist, a link not read yet: no library to add it to here, it opens in Yoin.
        FilledTonalIconButton(onClick = onOpen, modifier = modifier.handPointer()) {
            Icon(YoinSymbols.Launch, contentDescription = stringResource(R.string.inbox_open_in_yoin))
        }
    } else {
        IconButton(onClick = onToggle, modifier = modifier.handPointer()) {
            Icon(
                YoinSymbols.Refresh,
                contentDescription = stringResource(R.string.inbox_match_not_found),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * A row's (or a scrapbook piece's) swipe: the pills behind it, the pull, the fold once done, and the pulls as
 * TalkBack actions. [content] gets the add and the archive to run from its own buttons, so they look the same as
 * the pulls. [canAdd]: the pull to the start (加入资料库) is open.
 */
@Composable
internal fun InboxSwipeFrame(
    swipe: InboxSwipeState,
    canAdd: Boolean,
    onAdded: () -> Unit,
    onArchived: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (commitAdd: () -> Unit, commitArchive: () -> Unit) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val haptics = rememberYoinHaptics()
    val slide = YoinMotion.defaultSpatialSpec<Float>(role = YoinMotionRole.Expressive)
    val fold = YoinMotion.defaultSpatialSpec<Float>(role = YoinMotionRole.Standard)
    SideEffect { swipe.allowAdd = canAdd }
    LaunchedEffect(swipe) {
        // A tick as the pull crosses the line, either way, in either direction.
        var was = swipe.armed
        snapshotFlow { swipe.armed }.collect { now ->
            if (now != was && swipe.committed == 0) haptics.performTick()
            was = now
        }
    }
    val commit: () -> Unit = {
        haptics.performConfirm()
        scope.launch { swipe.commit(-1, slide, fold, onAdded) }
    }
    val archive: () -> Unit = {
        haptics.performConfirm()
        scope.launch { swipe.commit(1, slide, fold, onArchived) }
    }
    val addLabel = stringResource(R.string.inbox_add_to_library)
    val archiveLabel = stringResource(R.string.inbox_archive)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .onSizeChanged { swipe.widthPx = it.width.toFloat().coerceAtLeast(1f) }
            .clipToBounds()
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                val height = (placeable.height * (1f - swipe.collapse.value)).roundToInt()
                layout(placeable.width, height) { placeable.place(0, 0) }
            },
    ) {
        InboxSwipePill(swipe, toStart = true, modifier = Modifier.matchParentSize())
        InboxSwipePill(swipe, toStart = false, modifier = Modifier.matchParentSize())
        Box(
            modifier = Modifier
                .offset { IntOffset(swipe.offset.value.roundToInt(), 0) }
                // The pulls, as actions for TalkBack and switch access.
                .semantics {
                    customActions = listOfNotNull(
                        CustomAccessibilityAction(addLabel) {
                            commit()
                            true
                        }.takeIf { canAdd },
                        CustomAccessibilityAction(archiveLabel) {
                            archive()
                            true
                        },
                    )
                }
                .draggable(
                    orientation = Orientation.Horizontal,
                    state = rememberDraggableState { delta -> scope.launch { swipe.dragBy(delta) } },
                    onDragStopped = { velocity ->
                        scope.launch {
                            // The confirm only for a release that goes through (a fling to add on a row that can't
                            // be added springs back, silent).
                            if (swipe.releaseDirection(velocity) != 0) haptics.performConfirm()
                            swipe.settle(velocity, slide, fold, onAdded = onAdded, onArchived = onArchived)
                        }
                    },
                ),
        ) {
            content(commit, archive)
        }
    }
}

/** The row's title; a link not read yet is named by its service ("Spotify link"). */
@Composable
internal fun rowTitle(row: InboxRowUi): String = when {
    row.pending -> stringResource(R.string.inbox_source_link, row.originService.orEmpty()).trim()
    // A picture has no title of its own: "微博截图", "照片" (YOI-97).
    row.kind == InboxKind.Image && row.title.isBlank() ->
        row.image?.let { imageName(it) } ?: stringResource(R.string.inbox_kind_image)
    else -> row.title
}

/** The cover's shape for a kind: a song's circle, an album's bun, a playlist's and an artist's own, as in Library. */
internal fun InboxKind.shapeKind(): WidgetShapeKind = when (this) {
    InboxKind.Song -> WidgetShapeKind.Song
    InboxKind.Album -> WidgetShapeKind.Album
    InboxKind.Playlist -> WidgetShapeKind.Playlist
    InboxKind.Artist -> WidgetShapeKind.Artist
    InboxKind.Image -> WidgetShapeKind.Album
}

/** The kind's word ("Album", "Playlist"); null for a song, whose line starts with its artist. */
@Composable
internal fun kindLabel(kind: InboxKind): String? = when (kind) {
    InboxKind.Song -> null
    InboxKind.Album -> stringResource(R.string.inbox_kind_album)
    InboxKind.Playlist -> stringResource(R.string.inbox_kind_playlist)
    InboxKind.Artist -> stringResource(R.string.inbox_kind_artist)
    InboxKind.Image -> stringResource(R.string.inbox_kind_image)
}

@Composable
internal fun bylineOf(row: InboxRowUi) = buildAnnotatedString {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val quieter = muted.copy(alpha = 0.72f)
    if (row.pending) {
        withStyle(SpanStyle(color = muted)) { append(stringResource(R.string.share_inbox_match_later)) }
        return@buildAnnotatedString
    }
    val kindWord = kindLabel(row.kind)
    withStyle(SpanStyle(color = muted)) {
        append(kindWord ?: row.artist)
    }
    // Album · artist, Playlist · curator, Artist; a song's artist · album.
    val second = if (kindWord != null) row.artist else row.album
    if (!second.isNullOrBlank()) {
        withStyle(SpanStyle(color = quieter)) {
            append("   ")
            append(second)
        }
    }
}

/** The tiny line: the way in, its age, and a glyph per account (dim where it isn't found). */
@Composable
internal fun InboxMarkLine(row: InboxRowUi, now: Long) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val original = row.original
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
        Icon(original?.let(::originalIcon) ?: originIcon(row.origin), contentDescription = null, tint = muted, modifier = Modifier.size(13.dp))
        Spacer(Modifier.width(4.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f, fill = false),
        ) {
            // Audio of its own (Inbox phase 2): where it is from, then whether it plays ("Navidrome 分享  可直接播").
            if (original != null) {
                Text(
                    text = originalSourceLabel(original),
                    style = MaterialTheme.typography.labelSmall,
                    color = muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = originalStateLabel(original),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (original.expired) MaterialTheme.colorScheme.error.copy(alpha = 0.8f) else MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = ageLabel(((now - row.listedAt) / MINUTE_MS).toInt()),
                    style = MaterialTheme.typography.labelSmall,
                    color = muted.copy(alpha = 0.72f),
                    maxLines = 1,
                )
                return@Row
            }
            Text(
                text = originLabel(row.origin, row.originService),
                style = MaterialTheme.typography.labelSmall,
                color = muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = ageLabel(((now - row.listedAt) / MINUTE_MS).toInt()),
                style = MaterialTheme.typography.labelSmall,
                color = muted.copy(alpha = 0.72f),
                maxLines = 1,
            )
        }
        Spacer(Modifier.width(8.dp))
        if (row.playlistAccounts.isNotEmpty()) {
            row.playlistAccounts.forEach { account ->
                val found = account.foundCount > 0
                Icon(
                    imageVector = providerGlyph(account.provider),
                    contentDescription = null,
                    tint = if (found) muted else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                    modifier = Modifier.padding(start = 3.dp).size(12.dp),
                )
            }
        } else {
            row.accounts.forEach { account ->
                val found = account.state is InboxAccountState.Found
                Icon(
                    imageVector = providerGlyph(account.provider),
                    contentDescription = null,
                    tint = if (found) muted else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                    modifier = Modifier.padding(start = 3.dp).size(12.dp),
                )
            }
        }
    }
}

/** M3E wavy circular progress ring + tabular "32/64" counter while a shared playlist auto-matches. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun InboxPlaylistWavyProgress(
    progress: InboxPlaylistProgressUi,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val fraction by animateFloatAsState(
        targetValue = if (progress.total > 0) (progress.done.toFloat() / progress.total).coerceIn(0f, 1f) else 0f,
        animationSpec = YoinMotion.defaultEffectsSpec(role = YoinMotionRole.Standard),
        label = "inboxPlaylistProgress",
    )
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .clip(YoinShapeTokens.Medium)
            .clickable(role = Role.Button, onClick = onClick)
            .handPointer()
            .padding(horizontal = 6.dp, vertical = 4.dp),
    ) {
        if (progress.done <= 0 || progress.total <= 0) {
            CircularWavyProgressIndicator(
                modifier = Modifier.size(28.dp),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            )
        } else {
            CircularWavyProgressIndicator(
                progress = { fraction },
                modifier = Modifier.size(28.dp),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            )
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = stringResource(R.string.inbox_playlist_progress, progress.done, progress.total),
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
        )
    }
}

/**
 * Where it is, account by account: found (as that account has it, with its own Add), already in that
 * library, not found (tap: search again), or searching. For shared NetEase/QQ playlists, shows each
 * account's matched track count with direct Play and Save playlist actions.
 */
@Composable
private fun InboxMatchPanel(
    accounts: List<InboxAccountUi>,
    playlistAccounts: List<InboxPlaylistAccountUi> = emptyList(),
    onAdd: (InboxAccountUi) -> Unit,
    onResearch: (InboxAccountUi) -> Unit,
    onPlayPlaylist: (profileId: String) -> Unit = {},
    onSavePlaylist: (profileId: String) -> Unit = {},
    onArchive: () -> Unit,
    onOpen: (() -> Unit)? = null,
) {
    Surface(
        shape = YoinContainerShapes.Card,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth().padding(start = PanelInset, end = PanelInset, bottom = 8.dp),
    ) {
        Column(Modifier.padding(vertical = 6.dp)) {
            if (accounts.isNotEmpty() || playlistAccounts.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.inbox_matches_header),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 14.dp, top = 6.dp, bottom = 2.dp),
                )
            }
            accounts.forEach { account ->
                InboxMatchRow(account, onAdd = { onAdd(account) }, onResearch = { onResearch(account) })
            }
            playlistAccounts.forEach { account ->
                InboxPlaylistAccountRow(
                    account = account,
                    onPlay = { onPlayPlaylist(account.profileId) },
                    onSave = { onSavePlaylist(account.profileId) },
                )
            }
            Row(Modifier.padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                // A shared entry opens from its link (InboxViewModel.open): a song or album on its service's account, else
                // searched in the one in use; a playlist or artist on its service's account, else its songs' page (a
                // NetEase / QQ Music playlist) or the link outside Yoin, never searched by its name.
                if (onOpen != null) {
                    TextButton(onClick = onOpen, modifier = Modifier.handPointer()) {
                        Icon(
                            if (playlistAccounts.isNotEmpty()) YoinSymbols.Playlist else YoinSymbols.Launch,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            stringResource(
                                if (playlistAccounts.isNotEmpty()) R.string.inbox_playlist_view else R.string.inbox_open_in_yoin,
                            ),
                        )
                    }
                }
                // 归档 as a button too, for those who don't pull.
                TextButton(onClick = onArchive, modifier = Modifier.handPointer()) {
                    Icon(YoinSymbols.Folder, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.inbox_archive))
                }
            }
        }
    }
}

@Composable
private fun InboxPlaylistAccountRow(
    account: InboxPlaylistAccountUi,
    onPlay: () -> Unit,
    onSave: () -> Unit,
) {
    val haptics = rememberYoinHaptics()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(start = 14.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = providerGlyph(account.provider),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = account.name,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val subtext = when {
                account.isMatching -> stringResource(
                    R.string.inbox_playlist_matching_count,
                    account.checkedCount,
                    account.totalCount,
                )
                account.isQueued -> stringResource(R.string.inbox_playlist_queued)
                account.foundCount > 0 -> stringResource(
                    R.string.inbox_playlist_found_count,
                    account.foundCount,
                    account.totalCount,
                )
                account.checkedCount > 0 -> stringResource(R.string.inbox_playlist_none_found)
                else -> stringResource(R.string.inbox_playlist_queued)
            }
            Text(
                text = subtext,
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (account.foundCount > 0) {
            YoinFilledTonalButton(
                onClick = {
                    haptics.performConfirm()
                    onPlay()
                },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                modifier = Modifier.height(34.dp).handPointer(),
            ) {
                Icon(YoinSymbols.PlayFilled, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.inbox_playlist_play), style = MaterialTheme.typography.labelMedium)
            }
            if (account.canSavePlaylist) {
                Spacer(Modifier.width(4.dp))
                TextButton(
                    onClick = {
                        haptics.performConfirm()
                        onSave()
                    },
                    enabled = !account.savingPlaylist,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    modifier = Modifier.height(34.dp).handPointer(),
                ) {
                    Text(stringResource(R.string.inbox_playlist_save), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun InboxMatchRow(account: InboxAccountUi, onAdd: () -> Unit, onResearch: () -> Unit) {
    val haptics = rememberYoinHaptics()
    val state = account.state
    val research = {
        haptics.performTick()
        onResearch()
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .then(if (state is InboxAccountState.NotFound) Modifier.clickable(onClick = research) else Modifier)
            .padding(start = 14.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = providerGlyph(account.provider),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = account.name,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            AnimatedContent(
                targetState = state,
                transitionSpec = {
                    YoinMotion.fadeIn(role = YoinMotionRole.Standard) togetherWith YoinMotion.fadeOut(role = YoinMotionRole.Standard)
                },
                contentKey = { it::class },
                label = "inboxMatchLine",
            ) { shown ->
                Text(
                    text = when (shown) {
                        is InboxAccountState.Found -> foundLine(shown)
                        InboxAccountState.NotFound -> stringResource(R.string.inbox_match_not_found)
                        InboxAccountState.Searching -> stringResource(R.string.inbox_match_searching)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (shown is InboxAccountState.NotFound) {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        when (state) {
            is InboxAccountState.Found -> if (state.inLibrary) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 10.dp)) {
                    Icon(
                        YoinSymbols.LibraryAdded,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        stringResource(R.string.inbox_match_in_library),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            } else {
                Surface(
                    onClick = onAdd,
                    shape = YoinShapeTokens.Full,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(end = 4.dp).handPointer(),
                ) {
                    Row(
                        Modifier.padding(start = 10.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(YoinSymbols.LibraryAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.inbox_match_add), style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            InboxAccountState.NotFound -> IconButton(onClick = research, modifier = Modifier.handPointer()) {
                Icon(
                    YoinSymbols.Refresh,
                    contentDescription = stringResource(R.string.inbox_match_not_found),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            InboxAccountState.Searching -> Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                YoinLoadingIndicator(size = 24.dp)
            }
        }
    }
}

/** "Title · album" for a song; "Title · year · 14 songs" for an album. */
@Composable
private fun foundLine(found: InboxAccountState.Found): String {
    val count = found.trackCount?.let { pluralStringResource(R.plurals.inbox_match_tracks, it, it) }
    val parts = if (count != null || found.year != null && found.detail.isNullOrBlank()) {
        listOfNotNull(found.title, found.year?.toString(), count)
    } else {
        listOfNotNull(found.title, found.detail)
    }
    return parts.filter(String::isNotBlank).joinToString(" · ")
}

/**
 * The pill a row's pull opens behind it: as wide as the pull, tonal until the line, then the accent with the
 * done mark (an effects spring for the colour, the icon popping on the expressive spring). Committed, it fills
 * the row and says so, and fades as the row folds. [toStart]: the pull toward the start (加入资料库, the pill at
 * the end, primary); otherwise the pull toward the end (归档, the pill at the start, tertiary).
 */
@Composable
private fun InboxSwipePill(swipe: InboxSwipeState, toStart: Boolean, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val armed = if (toStart) swipe.armedAdd else swipe.armedArchive
    val scheme = MaterialTheme.colorScheme
    val container by animateColorAsState(
        targetValue = when {
            toStart && armed -> scheme.primary
            toStart -> scheme.secondaryContainer
            armed -> scheme.tertiary
            else -> scheme.tertiaryContainer
        },
        animationSpec = YoinMotion.effectsSpring(),
        label = "inboxPill",
    )
    val content by animateColorAsState(
        targetValue = when {
            toStart && armed -> scheme.onPrimary
            toStart -> scheme.onSecondaryContainer
            armed -> scheme.onTertiary
            else -> scheme.onTertiaryContainer
        },
        animationSpec = YoinMotion.effectsSpring(),
        label = "inboxPillContent",
    )
    Box(modifier, contentAlignment = if (toStart) Alignment.CenterEnd else Alignment.CenterStart) {
        val pulled = if (toStart) -swipe.offset.value else swipe.offset.value
        if (pulled <= 0.5f) return@Box
        val gap = with(density) { 8.dp.toPx() }
        val widthDp = with(density) { (pulled - gap).coerceAtLeast(0f).toDp() }
        Box(
            modifier = Modifier
                .padding(vertical = 6.dp)
                .padding(start = if (toStart) 0.dp else 8.dp, end = if (toStart) 8.dp else 0.dp)
                .width(widthDp)
                .fillMaxHeight()
                .graphicsLayer {
                    val c = swipe.collapse.value
                    alpha = 1f - c
                    scaleY = 1f - c * 0.3f
                }
                .background(container, YoinShapeTokens.Full),
            contentAlignment = Alignment.Center,
        ) {
            val iconScale = (0.6f + 0.4f * swipe.pull).coerceAtMost(1.15f)
            val committed = if (toStart) swipe.committed < 0 else swipe.committed > 0
            Row(verticalAlignment = Alignment.CenterVertically) {
                AnimatedContent(
                    targetState = armed,
                    transitionSpec = {
                        YoinMotion.scaleIn(role = YoinMotionRole.Expressive, initialScale = 0.4f) +
                            YoinMotion.fadeIn(role = YoinMotionRole.Expressive) togetherWith
                            YoinMotion.fadeOut(role = YoinMotionRole.Standard)
                    },
                    label = "inboxPillIcon",
                ) { on ->
                    Icon(
                        imageVector = when {
                            !toStart && on -> YoinSymbols.Check
                            !toStart -> YoinSymbols.Folder
                            on -> YoinSymbols.LibraryAdded
                            else -> YoinSymbols.LibraryAdd
                        },
                        contentDescription = null,
                        tint = content,
                        modifier = Modifier.size(24.dp).graphicsLayer {
                            scaleX = iconScale
                            scaleY = iconScale
                        },
                    )
                }
                val labelAlpha = if (armed) ((widthDp - 150.dp) / 60.dp).coerceIn(0f, 1f) else 0f
                if (labelAlpha > 0f) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(
                            when {
                                toStart && committed -> R.string.inbox_added_to_library
                                toStart -> R.string.inbox_add_to_library
                                committed -> R.string.inbox_archived
                                else -> R.string.inbox_archive
                            },
                        ),
                        style = MaterialTheme.typography.labelLarge,
                        color = content.copy(alpha = content.alpha * labelAlpha),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
internal fun originLabel(origin: InboxOrigin, service: String?): String = when (origin) {
    InboxOrigin.Recognized -> stringResource(R.string.inbox_source_recognized)
    InboxOrigin.Scanned -> stringResource(R.string.inbox_source_scanned)
    InboxOrigin.Searched -> stringResource(R.string.inbox_source_searched)
    InboxOrigin.Shared -> stringResource(R.string.inbox_source_shared, service.orEmpty())
    InboxOrigin.Link -> stringResource(R.string.inbox_source_link, service.orEmpty())
    InboxOrigin.Added -> stringResource(R.string.inbox_source_added)
    InboxOrigin.Text -> stringResource(R.string.inbox_source_text)
    InboxOrigin.File -> service?.let { stringResource(R.string.inbox_original_file_from, it) }
        ?: stringResource(R.string.inbox_original_file)
    InboxOrigin.Picked -> stringResource(R.string.inbox_source_picked)
    InboxOrigin.Pasted -> stringResource(R.string.inbox_source_pasted)
}

internal fun originIcon(origin: InboxOrigin): ImageVector = when (origin) {
    InboxOrigin.Recognized -> YoinSymbols.Waves
    InboxOrigin.Scanned -> YoinSymbols.Qr
    InboxOrigin.Searched -> YoinSymbols.Search
    InboxOrigin.Shared -> YoinSymbols.Share
    InboxOrigin.Link -> YoinSymbols.Link
    InboxOrigin.Added -> YoinSymbols.Add
    InboxOrigin.Text -> YoinSymbols.Article
    InboxOrigin.File -> YoinSymbols.MusicNote
    InboxOrigin.Picked -> YoinSymbols.Image
    InboxOrigin.Pasted -> YoinSymbols.Copy
}

/** How long ago something was listed: "Just now" under a minute (never "1 min ago" for something just in). */
@Composable
internal fun ageLabel(minutes: Int): String = when {
    minutes < 1 -> stringResource(R.string.inbox_time_now)
    minutes < 60 -> stringResource(R.string.inbox_time_minutes, minutes)
    minutes < 60 * 24 -> stringResource(R.string.inbox_time_hours, minutes / 60)
    minutes < 60 * 48 -> stringResource(R.string.inbox_time_yesterday)
    minutes < 60 * 24 * 7 -> stringResource(R.string.inbox_time_days, minutes / (60 * 24))
    else -> stringResource(R.string.inbox_time_weeks, minutes / (60 * 24 * 7))
}

internal fun providerGlyph(provider: String): ImageVector = when (provider) {
    MediaId.PROVIDER_SPOTIFY -> ProviderKind.SPOTIFY.serviceIdentity.glyph
    MediaId.PROVIDER_APPLE_MUSIC -> ProviderKind.APPLE_MUSIC.serviceIdentity.glyph
    else -> ProviderKind.SUBSONIC.serviceIdentity.glyph
}

@Preview(showBackground = true, widthDp = 412, heightDp = 600)
@Composable
private fun InboxPanePreview() {
    YoinTheme {
        InboxPane(
            state = InboxUiState(
                rows = listOf(
                    InboxRowUi(
                        id = "e1", kind = InboxKind.Song, title = "Ajala", artist = "Ezra Collective",
                        album = "Where I'm Meant to Be", coverUrl = null, origin = InboxOrigin.Searched,
                        originService = null, listedAt = 0L,
                        accounts = listOf(
                            InboxAccountUi(
                                "sp", "Spotify", MediaId.PROVIDER_SPOTIFY, isActive = true,
                                state = InboxAccountState.Found("Ajala", "Where I'm Meant to Be", null, null, false),
                            ),
                        ),
                    ),
                ),
                loaded = true,
            ),
            onAddToLibrary = { _, _ -> },
            onResearch = { _, _ -> },
            onAddClick = {},
            onCapacityClick = {},
            now = 12 * MINUTE_MS,
        )
    }
}
