@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.gpo.yoin.ui.detail

import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.lifecycle.compose.LifecycleStartEffect
import com.gpo.yoin.data.tidecode.albumTideCode
import com.gpo.yoin.ui.component.searchHighlighterInk
import com.gpo.yoin.ui.component.handPointer
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.maxLength
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.then
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.ParentDataModifierNode
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.gpo.yoin.R
import com.gpo.yoin.data.album.AlbumScrapbookAbout
import com.gpo.yoin.data.album.AlbumScrapbookAboutRef
import com.gpo.yoin.data.album.AlbumScrapbookAlbumNote
import com.gpo.yoin.data.album.AlbumScrapbookAsk
import com.gpo.yoin.data.album.AlbumScrapbookData
import com.gpo.yoin.data.album.AlbumScrapbookFact
import com.gpo.yoin.data.album.AlbumScrapbookNote
import com.gpo.yoin.data.album.AlbumScrapbookPlays
import com.gpo.yoin.data.local.SongAboutEntry
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.common.asString
import com.gpo.yoin.shared.notes.NoteMarkup
import com.gpo.yoin.ui.component.ExpressiveMediaArtwork
import com.gpo.yoin.ui.component.FoldColumn
import com.gpo.yoin.ui.component.FoldPresence
import com.gpo.yoin.ui.component.FoldSwap
import com.gpo.yoin.ui.component.SheetPresence
import com.gpo.yoin.ui.component.foldGap
import com.gpo.yoin.ui.component.foldPresence
import com.gpo.yoin.ui.component.heldOnceLeaving
import com.gpo.yoin.ui.component.rememberAboutReducedMotion
import com.gpo.yoin.ui.component.rememberFoldPresence
import com.gpo.yoin.ui.component.rememberHeldItems
import com.gpo.yoin.ui.component.MetaGroup
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import com.gpo.yoin.data.notes.BacklinkTarget
import com.gpo.yoin.data.notes.BacklinkTrack
import com.gpo.yoin.data.notes.NoteBacklink
import com.gpo.yoin.ui.experience.topBarsPadding
import com.gpo.yoin.ui.notes.rememberNoteBacklinks
import com.gpo.yoin.ui.component.NoteMarkupText
import com.gpo.yoin.ui.component.YoinModalBottomSheet
import com.gpo.yoin.ui.component.YoinSnackbarHost
import com.gpo.yoin.ui.component.dashedOutline
import com.gpo.yoin.ui.component.expressivePageSeamBackground
import com.gpo.yoin.ui.component.formatNotePosition
import com.gpo.yoin.ui.component.formatTrackDuration
import com.gpo.yoin.ui.component.markdownBoldAnnotatedString
import com.gpo.yoin.ui.component.seamDissolve
import com.gpo.yoin.ui.component.seamDissolveViewport
import com.gpo.yoin.ui.component.seamFade
import com.gpo.yoin.ui.component.seamRemainingPx
import com.gpo.yoin.ui.component.showYoinSnackbar
import com.gpo.yoin.ui.component.unroll
import com.gpo.yoin.ui.component.unrollWords
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.nowplaying.AlbumShareSheetUi
import com.gpo.yoin.ui.nowplaying.AlbumShareSheet
import com.gpo.yoin.ui.nowplaying.AlbumShareTab
import com.gpo.yoin.ui.nowplaying.LocalShareTideCode
import com.gpo.yoin.ui.component.aiString
import com.gpo.yoin.ui.component.LocalAiProvider
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import com.gpo.yoin.ui.theme.GoogleSansFlex
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import com.gpo.yoin.ui.theme.YoinContainerShapes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinSerifTitle
import com.gpo.yoin.ui.theme.YoinTheme
import com.gpo.yoin.ui.theme.withTabularFigures
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign

/*
 * Page 2 of the album page: the scrapbook (see AlbumScrapbook.kt for what goes where and why).
 *
 * Flat, no shadows; pieces are distinguished by paper colour, typeface, and corner mark:
 *  - listener review: primaryContainer, system typeface, no label or rail;
 *  - album notes: primaryContainer stickies distinguished by folded corner and tilt, no label or rail;
 *  - track notes: primaryContainer paper with the journal rail (reserved for them) and timestamps;
 *  - Ask / About: tertiary index cards in GSF with a "Q" clover;
 *  - scores: the album's groove emblem on the cover's corner, and each ticket's own number in the album ink.
 * Tilts live in graphicsLayer only (layout and hit areas stay square). While the pager drags, each piece
 * lags by its depth and leans a little more, read in the layer from [pageOffset] — no recomposition.
 *
 * Back: page 2 is an in-page pager state, not a place. Back leaves the album from here exactly as from page 1
 * (same as the pulled-up track list); no handler is added.
 */

/** Masonry layout tokens. */
private object ScrapbookLayout {
    /** Breathing room above the opening cover and title. */
    val OpeningTopGap = 10.dp
    val LaneMin = 280.dp
    val LaneGap = 28.dp
    val RowGap = 28.dp
    val RowGapWide = 32.dp
    val MaxWidth = 1040.dp
    val Gutter = 16.dp
    val GutterWide = 24.dp
    val WideFrom = 600.dp
    val CoverSide = 148.dp
    val CoverSideWide = 184.dp
    val EmblemSize = 64.dp
    val EmblemSizeWide = 72.dp

    /** The emblem hangs off the cover's bottom-right by these fractions of its own size (as on Memories cards). */
    const val EmblemOverhangX = 0.3f
    const val EmblemOverhangY = 0.24f
    val PieceOverlap = 12.dp
    val ClusterTop = 6.dp
    val TagOverlap = 6.dp
    val DotPitch = 16.dp
    val DotRadius = 1.2.dp
    const val ParallaxShare = 0.12f
    const val ParallaxLeanDegrees = 3f
    val StickyMaxWidth = 280.dp

    /** How far the album-note sticky rides over the review's foot. */
    val StickyTuck = 6.dp

    /** Air between the cover's emblem and a phone sticky below it. */
    val StickyEmblemGap = 6.dp

    /** The wide sticky's step in from the review's edge. */
    val StickyIndentWide = 24.dp
}

/** The page's colours, from the album's cover scheme (the same seeded scheme page 1 uses). */
@Immutable
internal data class ScrapbookColors(
    val ink: Color,
    val onInk: Color,
    val ticket: Color,
    val onTicket: Color,
    val ticketNow: Color,
    val onTicketNow: Color,
    val review: Color,
    val onReview: Color,
    val sticky: Color,
    val onSticky: Color,
    val stickyFold: Color,
    val note: Color,
    val onNote: Color,
    /**
     * Ink for marks on listener-authored surfaces (timestamps, rail, mention pills, "+N notes"):
     * uses `onPrimaryContainer` for reliable contrast on `primaryContainer`.
     */
    val noteMark: Color,
    val ask: Color,
    val onAsk: Color,
    /** The highlighter on the mentions a clipping holds ([searchHighlighterInk]; half strength over light paper). */
    val marker: Color,
    val askMark: Color,
    val onAskMark: Color,
    val tag: Color,
    val onTag: Color,
    val receipt: Color,
    val onReceipt: Color,
    /** The album's About card: tertiary like the Ask cards ([albumAboutRoles]). */
    val about: Color,
    val onAbout: Color,
    val aboutMark: Color,
    val outline: Color,
    val muted: Color,
    val dots: Color,
)

/** [scheme]'s roles for the page, each springing on the effects spring when the cover scheme resolves. */
@Composable
internal fun rememberScrapbookColors(scheme: androidx.compose.material3.ColorScheme): ScrapbookColors {
    val spec = YoinMotion.effectsSpring<Color>()

    @Composable
    fun animated(target: Color, label: String): Color = animateColorAsState(target, spec, label = label).value
    val dark = scheme.surface.luminance() < 0.5f
    val aboutRoles = albumAboutRoles(scheme)
    return ScrapbookColors(
        ink = animated(scheme.primary, "scrapInk"),
        onInk = animated(scheme.onPrimary, "scrapOnInk"),
        ticket = animated(scheme.surfaceContainerHigh, "scrapTicket"),
        onTicket = animated(scheme.onSurface, "scrapOnTicket"),
        ticketNow = animated(scheme.secondaryContainer, "scrapTicketNow"),
        onTicketNow = animated(scheme.onSecondaryContainer, "scrapOnTicketNow"),
        review = animated(scheme.primaryContainer, "scrapReview"),
        onReview = animated(scheme.onPrimaryContainer, "scrapOnReview"),
        // Listener-authored content shares the primary container family (review, album stickies,
        // track notes), distinguished by fold/tilt or rail/timestamps. AI/objective pieces use
        // tertiary; secondary is reserved for the active playing ticket.
        sticky = animated(listenerPaperRoles(scheme).container, "scrapSticky"),
        onSticky = animated(listenerPaperRoles(scheme).content, "scrapOnSticky"),
        // the folded corner: the sticky's paper with a third of the primary ink (D3)
        stickyFold = animated(lerp(scheme.primaryContainer, scheme.primary, StickyFoldInk), "scrapStickyFold"),
        note = animated(listenerPaperRoles(scheme).container, "scrapNote"),
        onNote = animated(listenerPaperRoles(scheme).content, "scrapOnNote"),
        noteMark = animated(listenerPaperRoles(scheme).mark, "scrapNoteMark"),
        ask = animated(aboutRoles.container, "scrapAsk"),
        onAsk = animated(aboutRoles.content, "scrapOnAsk"),
        marker = animated(
            if (dark) searchHighlighterInk(scheme) else scheme.tertiaryContainer.copy(alpha = 0.55f),
            "scrapMarker",
        ),
        askMark = animated(aboutRoles.mark, "scrapAskMark"),
        onAskMark = animated(scheme.onTertiary, "scrapOnAskMark"),
        // A track's About facts are generated: tertiary, with the Ask card they sit under.
        tag = animated(aboutRoles.container, "scrapTag"),
        onTag = animated(aboutRoles.content, "scrapOnTag"),
        receipt = animated(scheme.surfaceContainer, "scrapReceipt"),
        onReceipt = animated(scheme.onSurface, "scrapOnReceipt"),
        about = animated(aboutRoles.container, "scrapAbout"),
        onAbout = animated(aboutRoles.content, "scrapOnAbout"),
        aboutMark = animated(aboutRoles.mark, "scrapAboutMark"),
        outline = animated(scheme.outline, "scrapOutline"),
        muted = animated(scheme.onSurfaceVariant, "scrapMuted"),
        dots = animated(scheme.outlineVariant.copy(alpha = if (dark) 0.35f else 0.45f), "scrapDots"),
    )
}

/** The pager drag as the pieces read it: 0 settled on this page, 1 a page away; [widthPx] the page width. */
private class ScrapMotion(val offset: () -> Float, val widthPx: Float)

private val LocalScrapMotion = staticCompositionLocalOf { ScrapMotion({ 0f }, 0f) }

/**
 * A piece's resting tilt plus its share of the pager drag: it trails by [depth] × 12% of the page and leans
 * 3° further while away, settling to its own angle. Read in the layer only.
 */
@Composable
internal fun Modifier.scrapLayer(tilt: Float, depth: Float): Modifier = scrapLayer({ tilt }, depth)

@Composable
internal fun Modifier.scrapLayer(
    leaning: () -> Float,
    depth: Float,
    origin: (width: Float) -> TransformOrigin = { TransformOrigin.Center },
): Modifier {
    val motion = LocalScrapMotion.current
    return graphicsLayer {
        transformOrigin = origin(size.width)
        val tilt = leaning()
        val off = motion.offset()
        rotationZ = tilt + sign(tilt) * ScrapbookLayout.ParallaxLeanDegrees * off
        translationX = off * motion.widthPx * depth * ScrapbookLayout.ParallaxShare
    }
}

@Composable
internal fun AlbumScrapbookPage(
    state: AlbumScrapbookUiState,
    content: AlbumDetailUiState.Content,
    colors: ScrapbookColors,
    currentTrackId: String?,
    pageOffset: () -> Float,
    onSongClick: (songId: String) -> Unit,
    onNoteMomentClick: (songId: String, positionMs: Long?) -> Unit,
    onEditReview: () -> Unit,
    modifier: Modifier = Modifier,
    // The Memory title beside the cover: rename it (blank = back to Yoin's), or restore the AI one.
    onRenameTitle: (String) -> Unit = {},
    onRestoreTitle: () -> Unit = {},
    // The track sheet's changes: a score, or an edited / removed Ask / About text.
    onEdit: (ScrapEdit) -> Unit = {},
    // The pager has come to rest on this page; [stamped] once its emblem ceremony has played.
    settled: Boolean = true,
    stamped: Boolean = true,
    onStamped: () -> Unit = {},
    // "View in Scrapbook": scroll this song's piece into view, then [onFocused]. With [focusEdit] (Now
    // Playing's "Manage in Scrapbook"), its sheet then opens on that About row's editor.
    focusSongId: String? = null,
    focusEdit: AlbumScrapbookAboutRef? = null,
    onFocused: () -> Unit = {},
    // The track sheet's lyrics and Gemini's state and outcomes.
    feeds: ScrapSheetFeeds = ScrapSheetFeeds.None,
    // The Tips demos drive the page from outside: its stickies, its scroll, and 被提及 without a database
    // (null: the page's own, and the account's backlinks).
    stickyEditing: StickyEditing? = null,
    scrollState: ScrollState? = null,
    backlinks: List<NoteBacklink>? = null,
    // Share the About and the review as images (YOI-94); off in the Tips demos.
    shareable: Boolean = true,
) {
    when (state) {
        // Room answers within a frame or two; a quiet page beats a spinner flash.
        AlbumScrapbookUiState.Loading -> Box(modifier.fillMaxSize())
        is AlbumScrapbookUiState.Ready -> ScrapbookPaper(
            book = state.book,
            content = content,
            colors = colors,
            currentTrackId = currentTrackId,
            pageOffset = pageOffset,
            onSongClick = onSongClick,
            onNoteMomentClick = onNoteMomentClick,
            onEditReview = onEditReview,
            onRenameTitle = onRenameTitle,
            onRestoreTitle = onRestoreTitle,
            onEdit = onEdit,
            settled = settled,
            stamped = stamped,
            onStamped = onStamped,
            focusSongId = focusSongId,
            focusEdit = focusEdit,
            onFocused = onFocused,
            feeds = feeds,
            stickyEditing = stickyEditing ?: remember { StickyEditing() },
            scrollState = scrollState ?: rememberScrollState(),
            backlinks = backlinks,
            shareable = shareable,
            modifier = modifier,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScrapbookPaper(
    book: AlbumScrapbook,
    content: AlbumDetailUiState.Content,
    colors: ScrapbookColors,
    currentTrackId: String?,
    pageOffset: () -> Float,
    onSongClick: (String) -> Unit,
    onNoteMomentClick: (String, Long?) -> Unit,
    onEditReview: () -> Unit,
    onRenameTitle: (String) -> Unit,
    onRestoreTitle: () -> Unit,
    onEdit: (ScrapEdit) -> Unit,
    settled: Boolean,
    stamped: Boolean,
    onStamped: () -> Unit,
    focusSongId: String?,
    focusEdit: AlbumScrapbookAboutRef?,
    onFocused: () -> Unit,
    feeds: ScrapSheetFeeds,
    // An album sticky being written in place (the dashed sticky, a sticky tapped, or bare paper tapped).
    stickyEditing: StickyEditing,
    scrollState: ScrollState,
    backlinks: List<NoteBacklink>?,
    shareable: Boolean,
    modifier: Modifier = Modifier,
) {
    val paperScope = rememberCoroutineScope()
    // The open track sheet: which track, on which tab, and the About row it opened editing.
    var trackSheet by remember { mutableStateOf<ScrapSheetOpen?>(null) }
    // The album About sheet (the About card's tap).
    var aboutSheetOpen by remember { mutableStateOf(false) }
    // Share as image (YOI-94): the album share sheet on a tab, and a long-pressed paper's sheet.
    var shareTab by remember { mutableStateOf<AlbumShareTab?>(null) }
    var heldPaper by remember { mutableStateOf<AlbumShareTab?>(null) }
    val openShare: ((AlbumShareTab) -> Unit)? = if (shareable) ({ tab -> shareTab = tab }) else null
    // Once the pager rests here, the album's About is written if it never was (cached after that).
    val latestEnsure by rememberUpdatedState(onEdit)
    LaunchedEffect(settled) { if (settled) latestEnsure(ScrapEdit.EnsureAlbumAbout) }
    // What leaves the page (a cleared score, the About card after a failed first try) folds away where it was,
    // and what joins it opens there. Out of sight, both just happen.
    val motionKeys = remember { ScrapMotionKeys() }
    val paperCoordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val travels = remember { TicketTravels(paperScope) { paperCoordinates[0] } }
    travels.on = !rememberAboutReducedMotion() && LocalLayoutDirection.current == LayoutDirection.Ltr
    travels.spec = YoinMotion.defaultSpatialSpec(YoinMotionRole.Standard)
    // The other copy asked about and the answer given: the hint folds away as any piece does, then the answer goes.
    var linkAnswer by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    val linkUnsent = remember { arrayOfNulls<Pair<String, Boolean>>(1) }
    val answerLink: (String, Boolean) -> Unit = { id, linked ->
        linkAnswer = id to linked
        linkUnsent[0] = linkAnswer
    }
    val keyed = remember(book.pieces, linkAnswer) {
        val stay = book.pieces.filterNot { it is ScrapPiece.LinkHint && it.hint.albumId == linkAnswer?.first }
        motionKeys.of(stay).also { travels.hand(it, animate = settled) }
    }
    LaunchedEffect(keyed) { travels.fly() }
    val (pieces, dropPiece) = rememberHeldItems(keyed, itemKey = { it.first }, animate = settled)
    // Where each piece sits in the scrolling column, for "View in Scrapbook".
    val pieceTops = remember { mutableStateMapOf<String, LayoutCoordinates>() }
    var masonryTop by remember { mutableIntStateOf(0) }
    // The piece being pointed out: it swells a touch and settles back once it is in view.
    val pulse = remember { Animatable(0f) }
    var pulsedKey by remember { mutableStateOf<String?>(null) }
    val focusMarginPx = with(LocalDensity.current) { ScrapbookFocusMargin.roundToPx() }
    val focusSpatial = YoinMotion.defaultSpatialSpec<Float>()
    LaunchedEffect(focusSongId, book) {
        val songId = focusSongId ?: return@LaunchedEffect
        val key = book.pieces.firstOrNull { it.holds(songId) }?.key
        // Placed once the page has laid out; the paper may still be coming in.
        val top = key?.let { k -> snapshotFlow { pieceTops[k] }.first { it?.isAttached == true } }
            ?.positionInParent()?.y?.roundToInt()
        if (top != null) {
            scrollState.animateScrollTo((masonryTop + top - focusMarginPx).coerceAtLeast(0), focusSpatial)
            pulsedKey = key
            pulse.snapTo(0f)
            pulse.animateTo(1f, focusSpatial)
            pulse.animateTo(0f, focusSpatial)
            pulsedKey = null
        }
        if (focusEdit != null) trackSheet = ScrapSheetOpen(songId, ScrapSheetTab.About, focusEdit)
        onFocused()
    }
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val reduced = LocalMotionProfile.current == MotionProfile.AdaptiveReduced
    // Optimistic delete with Undo; page-scoped so the snackbar outlives the sheet that raised it.
    val removedSnackbar = remember { SnackbarHostState() }
    val snackbarScope = rememberCoroutineScope()
    val undoLabel = stringResource(R.string.detail_scrap_undo)
    val regeneratedLabel = stringResource(R.string.detail_scrap_regenerated)
    val stickyDeletedLabel = stringResource(R.string.notes_sticky_deleted)
    val context = LocalContext.current
    val latestOnEdit by rememberUpdatedState(onEdit)
    val onNotice: (ScrapNotice) -> Unit = { notice ->
        snackbarScope.launch {
            // One at a time: a second notice replaces the first (what the first did stays done).
            removedSnackbar.currentSnackbarData?.dismiss()
            val result = removedSnackbar.showYoinSnackbar(
                message = notice.message,
                actionLabel = notice.undo?.let { undoLabel },
                icon = notice.icon,
            )
            if (result == SnackbarResult.ActionPerformed) notice.undo?.let(latestOnEdit)
        }
    }
    val latestOnNotice by rememberUpdatedState(onNotice)
    val latestAboutSheetOpen by rememberUpdatedState(aboutSheetOpen)
    LaunchedEffect(feeds) {
        feeds.events.collect { event ->
            when (event) {
                is ScrapEvent.Regenerated ->
                    latestOnNotice(ScrapNotice(regeneratedLabel, YoinSymbols.Sparkle, event.restore))
                is ScrapEvent.Failed -> latestOnNotice(ScrapNotice(event.message.asString(context), YoinSymbols.Error))
                // The About sheet says it in place when it is open (AlbumAboutSheet); otherwise the page does.
                is ScrapEvent.AlbumAboutFailed -> if (!latestAboutSheetOpen) {
                    latestOnNotice(ScrapNotice(event.message.asString(context), YoinSymbols.Error))
                }
            }
        }
    }

    // The hero's cover in flight over this page (AlbumPageFlight.coverInFlight), in the paper's own space.
    val flight = LocalAlbumPageFlight.current
    val coverHole: (() -> Pair<Rect, Float>?)? = remember(flight) {
        flight?.let { f ->
            hole@{
                val (rect, tilt) = f.coverInFlight() ?: return@hole null
                val paper = paperCoordinates[0]?.takeIf { it.isAttached } ?: return@hole null
                val at = paper.positionInRoot() - f.origin
                rect.translate(-at.x, -at.y) to tilt
            }
        }
    }
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val gutter = if (maxWidth >= ScrapbookLayout.WideFrom) ScrapbookLayout.GutterWide else ScrapbookLayout.Gutter
        val contentWidth = minOf(maxWidth - gutter * 2, ScrapbookLayout.MaxWidth)
        val lanes = scrapLanes(contentWidth)
        val wide = lanes > 1
        val widthPx = with(LocalDensity.current) { maxWidth.toPx() }
        val motion = remember(widthPx, reduced, pageOffset) {
            ScrapMotion(offset = if (reduced) ({ 0f }) else pageOffset, widthPx = widthPx)
        }
        val latestEdit by rememberUpdatedState(onEdit)
        val checklistToggle = remember {
            { noteId: String, line: Int, album: Boolean -> latestEdit(ScrapEdit.ToggleChecklist(noteId, line, album)) }
        }
        CompositionLocalProvider(LocalScrapMotion provides motion, LocalScrapChecklistToggle provides checklistToggle) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    // Scrolls under the fixed header (tide line at the page's top
                    // edge) and on under the bar (the bottom field).
                    .seamDissolveViewport(
                        background = expressivePageSeamBackground(),
                        remainingPx = { scrollState.seamRemainingPx() },
                    ) { scrollState.value.toFloat() }
                    .verticalScroll(scrollState)
                    .heightIn(min = maxHeight)
                    // Tapping bare paper opens a new album note at the top; pieces consume taps first.
                    .pointerInput(stickyEditing) {
                        detectTapGestures {
                            if (stickyEditing.open == null) {
                                stickyEditing.startNew()
                                paperScope.launch { scrollState.animateScrollTo(0, focusSpatial) }
                            }
                        }
                    }
                    // The paper scrolls with the pieces; none of its dots on the hero's cover flying in.
                    .onPlaced { paperCoordinates[0] = it }
                    .dottedPaper(colors.dots, hole = coverHole)
                    // 4 + the dots' own cell inset ≈ the 16dp above the dots.
                    .padding(top = 4.dp, bottom = 112.dp + navBottom),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                ScrapMasonry(
                    lanes = lanes,
                    rowGap = if (wide) ScrapbookLayout.RowGapWide else ScrapbookLayout.RowGap,
                    modifier = Modifier
                        .width(contentWidth)
                        .onPlaced { masonryTop = it.positionInParent().y.roundToInt() },
                ) {
                    pieces.forEach { held -> key(held.key) {
                        val piece = held.value.second
                        val presence = rememberFoldPresence(held.leaving, held.arriving) { dropPiece(held.key) }
                        if (piece is ScrapPiece.LinkHint) {
                            // Once the hint has folded, or before that if the page goes first (closed, or left for
                            // another app that may be the end of this one).
                            LifecycleStartEffect(piece.hint.albumId) {
                                onStopOrDispose {
                                    val (albumId, linked) = linkUnsent[0] ?: return@onStopOrDispose
                                    if (albumId != piece.hint.albumId) return@onStopOrDispose
                                    linkUnsent[0] = null
                                    latestEdit(if (linked) ScrapEdit.LinkAlbum(albumId) else ScrapEdit.DismissLinkHint(albumId))
                                }
                            }
                        }
                        val travel = rememberScrapTravel()
                        travels.ahead[held.value.first] = travel::ahead
                        // A cluster whose ticket goes on without it: its papers close over that ticket, as they lay.
                        val over = held.leaving && piece is ScrapPiece.TrackCluster && travels.has(piece.track.key)
                        // Sent off with its tickets it fades as one, and so it does when asked back half-way.
                        val whole = remember { booleanArrayOf(false) }
                        if (held.leaving && !over) whole[0] = true else if (presence.open) whole[0] = false
                        // Else its tickets come from elsewhere on the page or fade in by themselves.
                        val bare = travels.on && !whole[0] &&
                            (piece is ScrapPiece.TrackCluster || piece is ScrapPiece.ContactSheet)
                        val slot = Modifier
                            .zIndex(if (over) 1f else 0f)
                            .scrapSpan(piece.fullLine, presence, travel)
                            .onPlaced { pieceTops[piece.key] = it }
                            .graphicsLayer {
                                if (pulsedKey == piece.key) {
                                    val swell = 1f + ScrapbookFocusSwell * pulse.value
                                    scaleX = swell
                                    scaleY = swell
                                }
                            }
                            .foldPresence(presence, bare)
                        when (piece) {
                            is ScrapPiece.Opening -> Opening(
                                piece = piece,
                                content = content,
                                colors = colors,
                                wide = wide,
                                onEditReview = onEditReview,
                                onShareReview = openShare?.let { open -> { open(AlbumShareTab.Review) } },
                                onHoldReview = if (shareable) ({ heldPaper = AlbumShareTab.Review }) else null,
                                onRenameTitle = onRenameTitle,
                                onRestoreTitle = onRestoreTitle,
                                settled = settled,
                                stamped = stamped,
                                onStamped = onStamped,
                                modifier = slot,
                                stickyPile = { m ->
                                    StickyPile(
                                        stickies = piece.stickies,
                                        editing = stickyEditing,
                                        colors = colors,
                                        onSave = { open, text ->
                                            stickySave(open, text)?.let { edit ->
                                                onEdit(edit)
                                                if (edit is ScrapEdit.AlbumNoteText && edit.text.isBlank()) {
                                                    onNotice(
                                                        ScrapNotice(
                                                            stickyDeletedLabel,
                                                            YoinSymbols.Delete,
                                                            ScrapEdit.RestoreAlbumNote(edit.noteId),
                                                        ),
                                                    )
                                                }
                                            }
                                            stickyEditing.saved(open, text, piece.stickies)
                                        },
                                        modifier = m,
                                    )
                                },
                            )
                            is ScrapPiece.TrackCluster -> TrackCluster(
                                piece = piece,
                                colors = colors,
                                playing = piece.track.songId == currentTrackId,
                                answerBudget = if (wide) ScrapbookRules.AnswerBudgetWide else ScrapbookRules.AnswerBudget,
                                onPlay = { onSongClick(piece.track.songId) },
                                // Opens the note in the track sheet's Note tab (edit / play-from-here).
                                onNote = { line ->
                                    trackSheet = ScrapSheetOpen(line.songId, ScrapSheetTab.Notes, note = line.noteId)
                                },
                                onMoreNotes = { trackSheet = ScrapSheetOpen(piece.track.songId, ScrapSheetTab.Notes) },
                                onManage = { trackSheet = ScrapSheetOpen(piece.track.songId) },
                                travels = travels,
                                leaving = held.leaving,
                                presence = presence,
                                bare = bare,
                                modifier = slot,
                            )
                            is ScrapPiece.ContactSheet -> ContactSheet(
                                piece = piece,
                                colors = colors,
                                currentTrackId = currentTrackId,
                                onPlay = onSongClick,
                                onManage = { songId -> trackSheet = ScrapSheetOpen(songId) },
                                travels = travels,
                                leaving = held.leaving,
                                modifier = slot,
                            )
                            is ScrapPiece.AlbumAbout -> AlbumAboutCard(
                                piece = piece,
                                albumName = content.albumName,
                                colors = colors,
                                onClick = { aboutSheetOpen = true },
                                onShare = openShare?.let { open -> { open(AlbumShareTab.About) } },
                                onLongClick = if (shareable) ({ heldPaper = AlbumShareTab.About }) else null,
                                modifier = slot,
                            )
                            is ScrapPiece.NotYet -> NotYet(colors, slot)
                            is ScrapPiece.Receipt -> Receipt(piece, colors, slot)
                            is ScrapPiece.LinkHint -> ScrapLinkHint(
                                piece = piece,
                                colors = colors,
                                onLink = { id -> answerLink(id, true) },
                                onDismiss = { id -> answerLink(id, false) },
                                modifier = slot,
                            )
                            is ScrapPiece.Linked -> ScrapLinkedLine(piece, colors, slot)
                        }
                    } }
                }
                // 被提及: the writings elsewhere that mention this album or its songs (the page's last block).
                val backlinkTarget = remember(content.albumId, content.albumName, content.artistName, content.songs) {
                    MediaId.parseOrNull(content.albumId)?.let { id ->
                        BacklinkTarget.Album(
                            id = id,
                            title = content.albumName,
                            artist = content.artistName,
                            tracks = content.songs.mapNotNull { song ->
                                MediaId.parseOrNull(song.id)?.let { BacklinkTrack(it, song.title, song.artist) }
                            },
                        )
                    }
                }
                val accountBacklinks = rememberNoteBacklinks(backlinkTarget.takeIf { backlinks == null })
                BacklinksSection(
                    backlinks = backlinks ?: accountBacklinks,
                    albumSeed = content.albumId,
                    colors = colors,
                    modifier = Modifier.width(contentWidth).padding(top = 28.dp),
                )
            }
        }
        // The track sheet carries this host while it is open; after it closes the notice sits here,
        // above the window's bar.
        if (trackSheet == null && !aboutSheetOpen) {
            YoinSnackbarHost(
                hostState = removedSnackbar,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = navBottom + ScrapSnackbarAboveBar),
            )
        }
    }

    trackSheet?.let { open ->
        val fresh = remember(book, open.songId) { book.trackSheetFor(open.songId) }
        // A cleared score or a removed question can take the ticket off the page: the sheet keeps
        // what it last showed until it is closed, but for the score: a scored track always has a ticket, and the
        // score Undo brings back has to be news to the sheet.
        val last = remember(open.songId) { mutableStateOf(fresh) }
        SideEffect { if (fresh != null) last.value = fresh }
        val shown = fresh ?: last.value?.let { it.copy(track = it.track.copy(score = null)) }
        if (shown == null) {
            SideEffect { trackSheet = null }
        } else {
            // A new request (another tab, a row to edit) is a fresh sheet.
            key(open) {
                ScrapTrackSheet(
                    target = shown,
                    colors = colors,
                    onEdit = onEdit,
                    onDismiss = { trackSheet = null },
                    feeds = feeds,
                    onPlayFrom = onNoteMomentClick,
                    onNotice = onNotice,
                    snackbar = removedSnackbar,
                    initialTab = open.tab,
                    initialEditing = open.editing,
                    initialNote = open.note,
                )
            }
        }
    }

    // The paragraph can go while the sheet is up (or on its way down): it keeps the last one.
    val aboutPiece = remember(book) { book.pieces.firstNotNullOfOrNull { it as? ScrapPiece.AlbumAbout } }
    if (aboutSheetOpen && aboutPiece == null) SideEffect { aboutSheetOpen = false }
    SheetPresence(target = aboutPiece?.takeIf { aboutSheetOpen }) { about ->
        val credits = remember(book) { book.pieces.firstNotNullOfOrNull { it as? ScrapPiece.Opening }?.credits.orEmpty() }
        AlbumAboutSheet(
            albumName = content.albumName,
            about = about,
            credits = credits,
            colors = colors,
            onEdit = onEdit,
            onDismiss = { aboutSheetOpen = false },
            feeds = feeds,
            snackbar = removedSnackbar,
            onShare = openShare?.let { open ->
                {
                    // The share sheet takes the About sheet's place: one goes down as the other comes up.
                    aboutSheetOpen = false
                    open(AlbumShareTab.About)
                }
            },
        )
    }

    heldPaper?.let { held ->
        val about = remember(book) { book.pieces.firstNotNullOfOrNull { it as? ScrapPiece.AlbumAbout } }
        val actions = buildList {
            when (held) {
                AlbumShareTab.Review -> add(
                    AlbumPaperAction(stringResource(R.string.detail_scrap_cd_edit_comment), YoinSymbols.Edit, onEditReview),
                )
                AlbumShareTab.About -> {
                    add(AlbumPaperAction(stringResource(R.string.detail_scrap_read_all), YoinSymbols.Article) { aboutSheetOpen = true })
                    if (about?.fromService == false) {
                        add(
                            AlbumPaperAction(aiString(R.string.ai_regenerate_with), YoinSymbols.Sparkle) {
                                onEdit(ScrapEdit.RegenerateAlbumAbout)
                            },
                        )
                    }
                }
            }
            add(AlbumPaperAction(stringResource(R.string.np_share_sheet_title), YoinSymbols.Share) { shareTab = held })
        }
        AlbumPaperSheet(
            title = content.albumName,
            excerpt = when (held) {
                AlbumShareTab.About -> about?.text.orEmpty()
                AlbumShareTab.Review -> content.userReview
            },
            actions = actions,
            onDismissRequest = { heldPaper = null },
        )
    }

    SheetPresence(target = shareTab) { tab ->
        val resources = LocalResources.current
        val aiProvider = LocalAiProvider.current
        // Read when the sheet opens: what it shares stays put while it is open.
        val shareContent = remember(tab) { albumShareContent(content, book, resources, aiProvider) }
        val sheetUi = remember { AlbumShareSheetUi() }
        CompositionLocalProvider(LocalShareTideCode provides albumTideCode(content.albumId)) {
            AlbumShareSheet(
                content = shareContent,
                initialTab = tab,
                onDismiss = { shareTab = null },
                onMessage = { message -> onNotice(ScrapNotice(message, YoinSymbols.Error)) },
                ui = sheetUi,
            )
        }
    }
}

/** Lanes for a content width: as many 280dp lanes (28dp apart) as fit, 1…3. */
internal fun scrapLanes(contentWidth: Dp): Int =
    ((contentWidth + ScrapbookLayout.LaneGap) / (ScrapbookLayout.LaneMin + ScrapbookLayout.LaneGap))
        .toInt()
        .coerceIn(1, 3)

/** A masonry piece: whether it spans every lane, how much of it is there, and how it gets to another lane. */
private data class ScrapPiecePlace(val fullLine: Boolean, val presence: FoldPresence, val travel: ScrapTravel)

private data class ScrapSlot(val cross: Boolean, val overlap: () -> Dp, val presence: FoldPresence? = null)

private class ScrapParentDataNode(var data: Any) : Modifier.Node(), ParentDataModifierNode {
    override fun Density.modifyParentData(parentData: Any?): Any = data
}

private data class ScrapParentDataElement(val data: Any) : ModifierNodeElement<ScrapParentDataNode>() {
    override fun create() = ScrapParentDataNode(data)

    override fun update(node: ScrapParentDataNode) {
        node.data = data
    }
}

/** Masonry span: full-line items cross every lane. */
private fun Modifier.scrapSpan(fullLine: Boolean, presence: FoldPresence, travel: ScrapTravel): Modifier =
    this then ScrapParentDataElement(ScrapPiecePlace(fullLine, presence, travel))

/**
 * A piece's side in a [ScrapStack] (the cluster's main side, or the other) and how far it rides up the one above;
 * with [presence] both that and its height fold.
 */
private fun Modifier.scrapSlot(
    cross: Boolean,
    overlap: Dp = ScrapbookLayout.PieceOverlap,
    presence: FoldPresence? = null,
): Modifier = this then ScrapParentDataElement(ScrapSlot(cross, { overlap }, presence))

/** [overlap] is read while laying out: one on its way recomposes nothing. */
private fun Modifier.scrapSlot(cross: Boolean, presence: FoldPresence, overlap: () -> Dp): Modifier =
    this then ScrapParentDataElement(ScrapSlot(cross, overlap, presence))

/**
 * Carries a piece over when the masonry gives it another lane: it is placed from where it stood and let go to the
 * new place on the spatial spring. A move inside its lane needs none of it (it follows the heights above, which
 * have their own), and neither does a new layout (the window resized, more or fewer lanes): pieces are then there.
 */
private class ScrapTravel(private val scope: CoroutineScope, private val spec: () -> FiniteAnimationSpec<Float>?) {
    private var last: IntOffset? = null
    private var lanes = 0
    private var width = 0
    private var offset by mutableStateOf(Offset.Zero)
    private var speed = Offset.Zero
    private var slide: Job? = null
    private var toFold = 0f

    /** How far the piece still goes: its own way to another lane, and what folds above it. */
    fun ahead(): Offset = Snapshot.withoutReadObservation { Offset(0f, toFold) - offset }

    /** Where to draw a piece laid out at [x], [y], [toFold] px from where it ends up. Called while placing. */
    fun place(x: Int, y: Int, toFold: Float, lanes: Int, width: Int): IntOffset {
        this.toFold = toFold
        val before = last
        val sameLayout = this.lanes == lanes && this.width == width
        last = IntOffset(x, y)
        this.lanes = lanes
        this.width = width
        val spec = spec()
        if (!sameLayout || spec == null) {
            slide?.cancel()
            if (offset != Offset.Zero) offset = Offset.Zero
        } else if (before != null && before.x != x) {
            slide?.cancel()
            val from = offset + Offset((before.x - x).toFloat(), (before.y - y).toFloat())
            offset = from
            slide = scope.launch {
                animate(WholeWay, 0f, carriedVelocity(speed, from), spec) { left, velocity ->
                    offset = from * (left / WholeWay)
                    speed = from * (velocity / WholeWay)
                }
                speed = Offset.Zero
            }
        }
        return IntOffset(x + offset.x.roundToInt(), y + offset.y.roundToInt())
    }
}

/** Null spec: reduced motion, the piece is just in its new lane. */
@Composable
private fun rememberScrapTravel(): ScrapTravel {
    val scope = rememberCoroutineScope()
    val reduced = rememberAboutReducedMotion()
    val spring = YoinMotion.defaultSpatialSpec<Float>(YoinMotionRole.Standard)
    val spec by rememberUpdatedState(spring.takeUnless { reduced })
    return remember { ScrapTravel(scope) { spec } }
}

/** Full-line pieces span all lanes at the lowest lane's bottom; the rest go to the shortest lane (ties: leftmost). */
@Composable
private fun ScrapMasonry(
    lanes: Int,
    rowGap: Dp,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Layout(content = content, modifier = modifier) { measurables, constraints ->
        val width = constraints.maxWidth
        val laneGap = ScrapbookLayout.LaneGap.roundToPx()
        val row = rowGap.roundToPx()
        val laneWidth = ((width - laneGap * (lanes - 1)) / lanes).coerceAtLeast(0)
        // Each lane twice: as tall as it is on this frame (where things go), and as tall as it will be once what
        // is folding has folded (which lane things go to, so a piece changes lane once and not mid-fold).
        val bottoms = FloatArray(lanes)
        val settled = FloatArray(lanes)
        val above = FloatArray(lanes)
        val settledAbove = FloatArray(lanes)
        val placed = measurables.map { measurable ->
            val place = measurable.parentData as ScrapPiecePlace
            val spans = lanes == 1 || place.fullLine
            var lane = 0
            if (!spans) for (i in 1 until lanes) if (settled[i] < settled[lane]) lane = i
            val w = if (spans) width else laneWidth
            val placeable = measurable.measure(Constraints(minWidth = w, maxWidth = w))
            val fraction = place.presence.fraction
            val full = if (place.presence.leaving) 0f else 1f
            val on = if (spans) 0 until lanes else lane..lane
            val y = on.maxOf { bottoms[it] + foldGap(above[it], fraction) * row }
            val settledY = on.maxOf { settled[it] + foldGap(settledAbove[it], full) * row }
            val count = on.maxOf { above[it] }
            val settledCount = on.maxOf { settledAbove[it] }
            for (i in on) {
                bottoms[i] = y + placeable.height
                above[i] = count + fraction
                settled[i] = settledY + place.presence.fullHeight * full
                settledAbove[i] = settledCount + full
            }
            ScrapPlaced(placeable, place.travel, IntOffset(lane * (laneWidth + laneGap), y.roundToInt()), settledY - y)
        }
        val height = bottoms.max().roundToInt()
        layout(width, height) {
            placed.forEach { it.placeable.place(it.travel.place(it.at.x, it.at.y, it.toFold, lanes, width)) }
        }
    }
}

private class ScrapPlaced(val placeable: Placeable, val travel: ScrapTravel, val at: IntOffset, val toFold: Float)

/**
 * A cluster: pieces top to bottom, each riding up the one above by its slot's overlap (later pieces draw
 * on top), on the cluster's main side or — for [scrapSlot] cross — the other one.
 */
@Composable
private fun ScrapStack(
    mirror: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    // A piece above joining or leaving hands every cluster after it the other side: its papers cross over.
    val side = remember { Animatable(if (mirror) SideWhole else 0f) }
    val spatial = YoinMotion.defaultSpatialSpec<Float>(YoinMotionRole.Standard)
    val reduced = rememberAboutReducedMotion()
    // Kept here on every frame: an Animatable stopped half-way forgets its own.
    val speed = remember { floatArrayOf(0f) }
    LaunchedEffect(mirror, reduced) {
        val target = if (mirror) SideWhole else 0f
        if (reduced) side.snapTo(target) else side.animateTo(target, spatial, speed[0]) { speed[0] = velocity }
        speed[0] = 0f
    }
    Layout(content = content, modifier = modifier) { measurables, constraints ->
        val width = constraints.maxWidth
        val loose = Constraints(maxWidth = width)
        val placeables = measurables.map { it.measure(loose) }
        val slots = measurables.map { it.parentData as? ScrapSlot ?: ScrapSlot(cross = false, overlap = { 0.dp }) }
        var y = 0
        val ys = IntArray(placeables.size)
        placeables.forEachIndexed { i, placeable ->
            if (i > 0) y -= (slots[i].overlap().toPx() * (slots[i].presence?.fraction ?: 1f)).roundToInt()
            ys[i] = max(0, y)
            y = ys[i] + placeable.height
        }
        layout(width, max(0, y)) {
            placeables.forEachIndexed { i, placeable ->
                val across = (side.value / SideWhole).coerceIn(0f, 1f)
                val end = if (slots[i].cross) 1f - across else across
                placeable.place(((width - placeable.width) * end).roundToInt(), ys[i])
            }
        }
    }
}

/** The far side, in tenths of the way (a spring stops a hundredth of its unit short: too far on a wide lane). */
private const val SideWhole = WholeWay

/**
 * The album's Memory title beside the cover. Tap to rename in place — the serif line becomes the
 * field, Done or focus loss saves, blank reverts to the default title; once renamed, the sparkle
 * restores the AI title. No outlined field or labels.
 */
@Composable
private fun OpeningTitle(
    title: ScrapTitle,
    wide: Boolean,
    onRename: (String) -> Unit,
    onRestore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = MaterialTheme.typography.headlineSmall.copy(
        // Yoin's own motif reads in the app face; a title someone wrote, in the serif. The narrow 22sp
        // size is below the display optical size's 24sp floor, so it keeps the text cut.
        fontFamily = when {
            title.serif -> YoinSerifTitle
            wide -> null
            else -> GoogleSansFlex
        },
        fontWeight = FontWeight.SemiBold,
        fontSize = if (wide) 28.sp else 22.sp,
        lineHeight = 1.25.em,
        letterSpacing = 0.sp,
        color = MaterialTheme.colorScheme.onSurface,
    )
    var editing by rememberSaveable { mutableStateOf(false) }
    if (!editing) {
        Text(
            text = title.text,
            style = style,
            modifier = modifier
                .seamFade()
                .clip(YoinContainerShapes.ListRow)
                .handPointer()
                .clickable(role = Role.Button, onClickLabel = stringResource(R.string.detail_scrap_cd_rename)) {
                    editing = true
                },
        )
        return
    }
    val field = rememberTextFieldState(title.draftSeed)
    val focus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    val commit = {
        if (editing) {
            editing = false
            val text = field.text.toString().replace('\n', ' ').trim()
            if (text != title.text) onRename(text)
        }
    }
    LaunchedEffect(Unit) {
        focus.requestFocus()
        field.edit { selection = TextRange(0, length) }
    }
    Row(modifier = modifier, verticalAlignment = Alignment.Top) {
        BasicTextField(
            state = field,
            textStyle = style,
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            // One line of meaning: pasted line breaks become spaces (the field still wraps).
            inputTransformation = InputTransformation.maxLength(ScrapTitleMaxLength).then {
                val text = asCharSequence()
                for (i in text.indices.reversed()) if (text[i] == '\n') replace(i, i + 1, " ")
            },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            onKeyboardAction = { commit() },
            modifier = Modifier
                .weight(1f)
                .focusRequester(focus)
                // A hardware Enter saves too, rather than breaking the line.
                .onPreviewKeyEvent { event ->
                    if (event.key == Key.Enter && event.type == KeyEventType.KeyDown) {
                        commit()
                        true
                    } else {
                        false
                    }
                }
                .onFocusChanged { state ->
                    if (focused && !state.isFocused) commit()
                    focused = state.isFocused
                },
        )
        if (title.canRestore) {
            IconButton(
                onClick = {
                    editing = false
                    onRestore()
                },
                modifier = Modifier.handPointer(),
            ) {
                Icon(
                    imageVector = YoinSymbols.Sparkle,
                    contentDescription = title.restoreLabel,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

/** Matches AlbumMemoryTitleStore's cap. */
private const val ScrapTitleMaxLength = 80

@Composable
private fun Opening(
    piece: ScrapPiece.Opening,
    content: AlbumDetailUiState.Content,
    colors: ScrapbookColors,
    wide: Boolean,
    onEditReview: () -> Unit,
    onRenameTitle: (String) -> Unit,
    onRestoreTitle: () -> Unit,
    settled: Boolean,
    stamped: Boolean,
    onStamped: () -> Unit,
    modifier: Modifier = Modifier,
    onShareReview: (() -> Unit)? = null,
    onHoldReview: (() -> Unit)? = null,
    // The album's stickies and the dashed one to write the next (AlbumScrapbookNotes.kt).
    stickyPile: (@Composable (Modifier) -> Unit)? = null,
) {
    val coverSide = if (wide) ScrapbookLayout.CoverSideWide else ScrapbookLayout.CoverSide
    val emblemSize = if (wide) ScrapbookLayout.EmblemSizeWide else ScrapbookLayout.EmblemSize
    val title = piece.title
    // A long review gets the full width under the cover instead of a narrow column beside it; on a
    // phone the column beside the cover belongs to the title when there is one.
    // Measured on the words as read (mention links and Markdown marks don't take room).
    val reviewWords = piece.review?.let(NoteMarkup::plainText)
    val reviewBeside = (wide || reviewWords == null || weightedLength(reviewWords) <= OpeningBesideBudget) &&
        (wide || title == null)
    // Written or deleted, the clipping and the blank's pen trade places in one spot.
    val review: @Composable (Modifier) -> Unit = { m -> FoldSwap(piece.review, m, contentKey = { it != null }) { words ->
        if (words != null) {
            ReviewClipping(
                words,
                piece.reviewTilt,
                colors,
                onEditReview,
                // On a row of its own it is as wide as the row; beside the cover, as wide as its words.
                if (reviewBeside) Modifier else Modifier.fillMaxWidth(),
                writtenAt = heldOnceLeaving(leaving = piece.review == null, content.userReviewAt)?.let { at ->
                    albumLastPlayLabels(at, LocalContext.current.resources).first
                },
                onShare = onShareReview,
                onLongClick = onHoldReview,
            )
        } else {
            BlankReview(piece.reviewTilt, colors, onEditReview)
        }
    } }
    val albumNote: (@Composable (Modifier) -> Unit)? = stickyPile ?: piece.albumNote?.let { text ->
        { m -> AlbumNoteSticky(text, piece.albumNoteTilt, colors, m) }
    }
    ScrapStack(mirror = false, modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .scrapSlot(cross = false, overlap = 0.dp)
                .fillMaxWidth()
                .padding(top = ScrapbookLayout.OpeningTopGap),
        ) {
            CoverWithEmblem(
                content = content,
                coverSide = coverSide,
                emblemSize = emblemSize,
                tilt = piece.coverTilt,
                onEmblemClick = onEditReview,
                settled = settled,
                stamped = stamped,
                onStamped = onStamped,
            )
            val credits = piece.credits
            if (title != null) {
                // the emblem's sideways overhang plus a little air
                Spacer(Modifier.width(emblemSize * ScrapbookLayout.EmblemOverhangX + 8.dp))
                Column(modifier = Modifier.weight(1f).padding(top = 4.dp)) {
                    OpeningTitle(title, wide, onRenameTitle, onRestoreTitle)
                    // Credits line; Last Play remains on page 1 and on the receipt.
                    AlbumCreditsLine(credits, colors, Modifier.padding(top = 12.dp))
                    if (reviewBeside) {
                        // Wide: the review (and the sticky tucked under it) follows the title in its column.
                        Spacer(Modifier.height(16.dp))
                        ScrapStack(mirror = false, modifier = Modifier.fillMaxWidth()) {
                            review(Modifier.scrapSlot(cross = false, overlap = 0.dp).widthIn(max = 420.dp))
                            albumNote?.invoke(
                                Modifier
                                    .scrapSlot(cross = false, overlap = ScrapbookLayout.StickyTuck)
                                    .padding(start = ScrapbookLayout.StickyIndentWide)
                                    .stickyWidth(),
                            )
                        }
                    }
                }
            } else if (credits.isNotEmpty()) {
                // No title yet: the credits line still sits beside the cover, the review (when it fits there)
                // under it.
                Spacer(Modifier.width(emblemSize * ScrapbookLayout.EmblemOverhangX + 8.dp))
                Column(modifier = Modifier.weight(1f).padding(top = 4.dp)) {
                    AlbumCreditsLine(credits, colors)
                    if (reviewBeside) {
                        Spacer(Modifier.height(12.dp))
                        if (wide && albumNote != null) {
                            ScrapStack(mirror = false, modifier = Modifier.fillMaxWidth()) {
                                review(Modifier.scrapSlot(cross = false, overlap = 0.dp).widthIn(max = 420.dp))
                                albumNote(
                                    Modifier
                                        .scrapSlot(cross = false, overlap = ScrapbookLayout.StickyTuck)
                                        .padding(start = ScrapbookLayout.StickyIndentWide)
                                        .stickyWidth(),
                                )
                            }
                        } else {
                            review(Modifier.widthIn(max = 420.dp))
                        }
                    }
                }
            } else if (reviewBeside) {
                // the emblem's sideways overhang plus a little air
                Spacer(Modifier.width(emblemSize * ScrapbookLayout.EmblemOverhangX + 8.dp))
                if (wide && albumNote != null) {
                    // Wide: the sticky stays in the review's column, tucked under it and clear of the emblem.
                    ScrapStack(mirror = false, modifier = Modifier.weight(1f).padding(top = 8.dp)) {
                        review(Modifier.scrapSlot(cross = false, overlap = 0.dp).widthIn(max = 420.dp))
                        albumNote(
                            Modifier
                                .scrapSlot(cross = false, overlap = ScrapbookLayout.StickyTuck)
                                .padding(start = ScrapbookLayout.StickyIndentWide)
                                .stickyWidth(),
                        )
                    }
                } else {
                    review(
                        Modifier
                            // fill = false: the clipping is as wide as its words, at most 420dp
                            .weight(1f, fill = false)
                            .padding(top = 8.dp)
                            .widthIn(max = 420.dp),
                    )
                }
            }
        }
        if (!reviewBeside) {
            review(Modifier.scrapSlot(cross = false, overlap = (-4).dp).fillMaxWidth())
        }
        if (albumNote != null && !wide) {
            // Phone: a row of its own on the far side. Under the cover it keeps a little air below the emblem
            // (which swells as it stamps); under a full-width review it tucks over the review's foot.
            albumNote(
                Modifier
                    .scrapSlot(
                        cross = true,
                        overlap = if (reviewBeside) -ScrapbookLayout.StickyEmblemGap else ScrapbookLayout.StickyTuck,
                    )
                    .stickyWidth(),
            )
        }
    }
}

/**
 * Album note sticky: primaryContainer paper with a folded bottom-right corner, no label or rail
 * (the rail is reserved for track notes), rendered from stored Markdown via [NoteMarkupText].
 */
@Composable
private fun AlbumNoteSticky(
    text: String,
    tilt: Float,
    colors: ScrapbookColors,
    modifier: Modifier = Modifier,
) {
    val description = stringResource(R.string.detail_scrap_cd_album_note, NoteMarkup.plainText(text))
    NoteMarkupText(
        text = text,
        style = userTextStyle().copy(fontSize = 14.5.sp),
        color = colors.onSticky,
        mentionColor = colors.onSticky,
        modifier = modifier
            .scrapLayer(tilt, depth = 0.45f)
            .seamFade()
            .clearAndSetSemantics { contentDescription = description }
            .clip(StickyShape)
            .background(colors.sticky)
            .drawBehind { drawPath(stickyFoldPath(size, StickyFold.toPx(), 4.dp.toPx()), colors.stickyFold) }
            .padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 18.dp),
    )
}

/** D3's sticky width: 72% of the space it is given, at most 280dp (a fixed sheet, not as wide as its words). */
internal fun Modifier.stickyWidth(): Modifier = layout { measurable, constraints ->
    val width = min((constraints.maxWidth * 0.72f).roundToInt(), ScrapbookLayout.StickyMaxWidth.roundToPx())
        .coerceIn(constraints.minWidth, constraints.maxWidth)
    val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
}

/** Weighted length (CJK 2) up to which the review sits beside the phone cover. */
private const val OpeningBesideBudget = 160

@Composable
private fun CoverWithEmblem(
    content: AlbumDetailUiState.Content,
    coverSide: Dp,
    emblemSize: Dp,
    tilt: Float,
    onEmblemClick: () -> Unit,
    settled: Boolean,
    stamped: Boolean,
    onStamped: () -> Unit,
) {
    val spec = content.emblemSpec()
    // The stamp (D3 §8): once per album page, the emblem's own award ceremony plays when the pager comes to
    // rest here; until then it waits uncut. Later score changes rebuild it at rest (no replay).
    val award = rememberAlbumScoreAward(spec, emblemSize, onCover = true)
    val flight = LocalAlbumPageFlight.current
    LaunchedEffect(award, settled, stamped) {
        if (stamped) return@LaunchedEffect
        if (settled) {
            award.play()
            onStamped()
        } else {
            award.setPending(true)
        }
    }
    // The box reserves the emblem's downward overhang; the sideways one rides into the gap.
    Box(modifier = Modifier.size(width = coverSide, height = coverSide + emblemSize * ScrapbookLayout.EmblemOverhangY)) {
        ExpressiveMediaArtwork(
            model = content.coverArtUrl,
            contentDescription = content.albumName,
            modifier = Modifier
                .size(coverSide)
                .then(
                    if (flight == null) {
                        Modifier
                    } else {
                        // Where the hero's cover lands; hidden until it has (AlbumPageFlight).
                        Modifier
                            .onGloballyPositioned {
                                flight.coverTarget = flight.restRect(it, page = 1)
                                flight.coverTargetTilt = tilt
                            }
                            .graphicsLayer { alpha = if (flight.coverFlying() && flight.t() < 0.999f) 0f else 1f }
                    },
                )
                .scrapLayer(tilt, depth = 0.25f)
                .seamDissolve(),
            shape = YoinArtworkShapes.Hero,
            fallbackIcon = YoinSymbols.Album,
            border = null,
            shadowElevation = 0.dp,
            tonalElevation = 3.dp,
            requestSizePx = 640,
        )
        AlbumScoreMark(
            spec = spec,
            coverArtUrl = content.coverArtUrl,
            size = emblemSize,
            onCover = true,
            award = award,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .offset(x = emblemSize * ScrapbookLayout.EmblemOverhangX)
                .scrapLayer(tilt = 0f, depth = 0.6f)
                .seamDissolve()
                .clip(CircleShape)
                .handPointer()
                .clickable(
                    role = Role.Button,
                    onClickLabel = stringResource(R.string.detail_scrap_cd_rate),
                    onClick = onEmblemClick,
                ),
        )
    }
}

/**
 * The listener's review: told apart by its paper colour alone (no label, no rail — the rail is the notes'). Share
 * as image (YOI-94): [onShare] lays the share glyph over the foot's end (the foot keeps room for it, so the paper
 * stays as wide as its words); [onLongClick] opens the paper's sheet.
 */
@Composable
private fun ReviewClipping(
    review: String,
    tilt: Float,
    colors: ScrapbookColors,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    writtenAt: String? = null,
    onShare: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
) {
    val haptics = rememberYoinHaptics()
    val shareLabel = stringResource(R.string.album_share_review)
    Box(
        modifier = modifier
            .scrapLayer(tilt, depth = 0.35f)
            .seamFade()
            .clip(YoinContainerShapes.Card)
            .background(colors.review)
            .handPointer()
            .combinedClickable(
                onClickLabel = stringResource(R.string.detail_scrap_cd_edit_comment),
                onLongClickLabel = shareLabel.takeIf { onLongClick != null },
                onLongClick = onLongClick?.let { hold ->
                    {
                        haptics.performLongPress()
                        hold()
                    }
                },
                onClick = onClick,
            )
            .testTag(AlbumReviewPaperTag)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            NoteMarkupText(
                text = review,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontFamily = GoogleSansFlex,
                    fontSize = 15.sp,
                    lineHeight = 1.55.em,
                    letterSpacing = 0.sp,
                ),
                color = colors.onReview,
                mentionColor = colors.onReview,
            )
            if (onShare != null) {
                // The foot as tall as the glyph and with room for it after the date.
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.heightIn(min = ReviewShareFootHeight),
                ) {
                    if (writtenAt != null) {
                        Text(
                            text = writtenAt,
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.onReview.copy(alpha = 0.6f),
                        )
                    }
                    Spacer(Modifier.width(ReviewShareFootRoom))
                }
            } else if (writtenAt != null) {
                // Timestamp quietly at the foot.
                Text(
                    text = writtenAt,
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onReview.copy(alpha = 0.6f),
                )
            }
        }
        if (onShare != null) {
            AlbumShareGlyph(
                label = shareLabel,
                tint = colors.onReview,
                onClick = onShare,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = 8.dp, y = 4.dp)
                    .testTag(AlbumReviewShareGlyphTag),
            )
        }
    }
}

/** The review's foot with the share glyph: its height, and the room it keeps after the date. */
private val ReviewShareFootHeight = 32.dp
private val ReviewShareFootRoom = 40.dp

/**
 * Empty-review prompt: a pen inside a dashed circle opening the rate & comment
 * sheet, with no extra placeholder copy.
 */
@Composable
private fun BlankReview(
    tilt: Float,
    colors: ScrapbookColors,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // The slot may be a full row (under the cover on a phone); the pen stays a 48dp circle at its start.
    val writeComment = stringResource(R.string.detail_scrap_cd_write_comment)
    Box(modifier = modifier, contentAlignment = Alignment.CenterStart) {
        Box(
            modifier = Modifier
                .scrapLayer(tilt, depth = 0.35f)
                .seamFade()
                .size(48.dp)
                .clip(CircleShape)
                .dashedOutline(CircleShape, color = { colors.outline }, width = 1.5.dp, gap = 5.dp)
                .handPointer()
                .clickable(
                    role = Role.Button,
                    onClickLabel = stringResource(R.string.detail_scrap_action_write_comment),
                    onClick = onClick,
                )
                .semantics { contentDescription = writeComment },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = YoinSymbols.Edit,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun TrackCluster(
    piece: ScrapPiece.TrackCluster,
    colors: ScrapbookColors,
    playing: Boolean,
    answerBudget: Int,
    onPlay: () -> Unit,
    onNote: (ScrapNoteLine) -> Unit,
    onMoreNotes: () -> Unit,
    onManage: () -> Unit,
    travels: TicketTravels,
    leaving: Boolean,
    // How much of the cluster is there. [bare]: its ticket has its own way ([ticketTravel]) and its papers unroll
    // over it, down to the cluster's foot.
    presence: FoldPresence,
    bare: Boolean,
    modifier: Modifier = Modifier,
) {
    val cluster = presence
    ScrapStack(mirror = piece.mirror, modifier = modifier.padding(top = ScrapbookLayout.ClusterTop)) {
        // The album's top-rated track stands out via its ink-filled large-score ticket alone.
        val flight = travels.flight(piece.track.key, current = !leaving)
        Ticket(
            track = piece.track,
            colors = colors,
            flight = flight,
            best = piece.best,
            playing = playing,
            mini = false,
            tilt = piece.ticketTilt,
            onClick = onPlay,
            onLongClick = onManage,
            modifier = Modifier
                .scrapSlot(cross = false, overlap = 0.dp)
                .fillMaxWidth(0.66f)
                .widthIn(min = 200.dp, max = 280.dp)
                .ticketTravel(travels, piece.track.key, flight),
        )
        // The first note, the last one gone, an answer coming in: each paper folds in or out under the ticket.
        val (papers, dropPaper) = rememberHeldItems(remember(piece) { piece.papers() }, itemKey = { it.key })
        papers.forEach { held -> key(held.key) {
            val presence = rememberFoldPresence(held.leaving, held.arriving) { dropPaper(held.key) }
            val opening = Modifier.paperUnroll(presence, cluster.takeIf { bare }, opaque = travels.on)
            when (val paper = held.value) {
                is ClusterPaper.Notes -> NotesClipping(
                    lines = paper.lines,
                    hidden = paper.hidden,
                    tilt = paper.tilt,
                    colors = colors,
                    onNote = onNote,
                    onMore = onMoreNotes,
                    modifier = Modifier
                        .scrapSlot(cross = true, presence = presence)
                        .then(opening)
                        .fillMaxWidth(0.78f)
                        .widthIn(max = 330.dp),
                )
                is ClusterPaper.Ask -> AskCard(
                    ask = paper.ask,
                    moreAsks = paper.more,
                    budget = answerBudget,
                    tilt = paper.tilt,
                    colors = colors,
                    trackTitle = piece.track.title,
                    onClick = onManage,
                    modifier = Modifier
                        .scrapSlot(cross = false, presence = presence)
                        .then(opening)
                        .fillMaxWidth(0.92f)
                        .widthIn(max = 380.dp),
                )
                is ClusterPaper.About -> AboutCard(
                    line = paper.line,
                    tilt = paper.tilt,
                    colors = colors,
                    trackTitle = piece.track.title,
                    onClick = onManage,
                    modifier = Modifier
                        .scrapSlot(cross = false, presence = presence)
                        .then(opening)
                        .fillMaxWidth(0.92f)
                        .widthIn(max = 380.dp),
                )
                is ClusterPaper.Tag -> {
                    // The first tag tucks under the paper above; the next one takes its place when it goes.
                    val overlap = animateDpAsState(
                        targetValue = if (paper.first) ScrapbookLayout.TagOverlap else (-6).dp,
                        animationSpec = YoinMotion.defaultSpatialSpec(YoinMotionRole.Standard),
                        label = "scrapTagOverlap",
                    )
                    FactTag(
                        tag = paper.tag,
                        colors = colors,
                        extra = paper.extra,
                        onClick = onManage,
                        modifier = Modifier
                            .scrapSlot(cross = true, presence = presence, overlap = { overlap.value })
                            .then(opening)
                            .padding(horizontal = 12.dp)
                            .widthIn(max = 340.dp),
                    )
                }
            }
        } }
    }
}

/**
 * A paper under a cluster's ticket comes out from under what is above it and goes back there, down to the foot of the
 * [cluster] while that opens or closes too. Not [opaque] (reduced motion): it fades.
 */
@Composable
private fun Modifier.paperUnroll(presence: FoldPresence, cluster: FoldPresence?, opaque: Boolean): Modifier {
    val top = remember { floatArrayOf(0f) }
    if (!opaque) return this.foldPresence(presence)
    return this
        .foldPresence(presence, bare = true)
        .onPlaced { top[0] = it.positionInParent().y }
        .unroll(PaperCorner) { height ->
            val own = height * presence.fraction
            if (cluster == null || cluster.fraction >= 1f) {
                own
            } else {
                // The stack starts under the cluster's own top padding.
                minOf(own, cluster.fullHeight * cluster.fraction - ScrapbookLayout.ClusterTop.toPx() - top[0])
            }
        }
}

/** The foot of a paper on its way out from under a ticket. */
private val PaperCorner = 16.dp

/**
 * The key each piece moves by: its own, but a sheet of score-only tickets goes by who is on it. A score cleared (or
 * a first note) shifts every ticket after it one along, and a sheet that keeps one of its tickets is the same sheet.
 */
private class ScrapMotionKeys {
    private var sheetOf = emptyMap<String, String>()
    private var made = 0

    fun of(pieces: List<ScrapPiece>): List<Pair<String, ScrapPiece>> {
        val taken = HashSet<String>()
        val next = HashMap<String, String>()
        val keyed = pieces.map { piece ->
            if (piece !is ScrapPiece.ContactSheet) return@map piece.key to piece
            val key = piece.tracks.firstNotNullOfOrNull { track -> sheetOf[track.key]?.takeIf { it !in taken } }
                ?: "sheet:${made++}"
            taken += key
            piece.tracks.forEach { next[it.key] = key }
            key to piece
        }
        sheetOf = next
        return keyed
    }
}

/** What lies under a cluster's ticket, top to bottom. */
private sealed interface ClusterPaper {
    val key: String

    data class Notes(val lines: List<ScrapNoteLine>, val hidden: Int, val tilt: Float) : ClusterPaper {
        override val key: String get() = "notes"
    }

    data class Ask(val ask: AlbumScrapbookAsk, val more: Int, val tilt: Float) : ClusterPaper {
        override val key: String get() = "ask"
    }

    data class About(val line: String, val tilt: Float) : ClusterPaper {
        override val key: String get() = "about"
    }

    data class Tag(val tag: ScrapTag, val extra: Int, val first: Boolean, override val key: String) : ClusterPaper
}

private fun ScrapPiece.TrackCluster.papers(): List<ClusterPaper> = buildList {
    if (notes.isNotEmpty()) add(ClusterPaper.Notes(notes.take(ScrapbookRules.NotesShown), hiddenNotes, notesTilt))
    if (ask != null) {
        add(ClusterPaper.Ask(ask, moreAsks, cardTilt))
    } else if (aboutLine != null) {
        add(ClusterPaper.About(aboutLine, cardTilt))
    }
    tags.forEachIndexed { i, tag ->
        // A track can hold two facts under one label.
        val nth = tags.take(i).count { it.label == tag.label }
        add(
            ClusterPaper.Tag(
                tag = tag,
                extra = if (i == tags.lastIndex) hiddenTags else 0,
                first = i == 0,
                key = "tag:${tag.label}#$nth",
            ),
        )
    }
}

/**
 * One or two score-only tickets. The tracks on a sheet change as the scores around them do: the tickets then go to
 * their new places ([ticketTravel]), and one that is off the page fades where it was.
 */
@Composable
private fun ContactSheet(
    piece: ScrapPiece.ContactSheet,
    colors: ScrapbookColors,
    currentTrackId: String?,
    onPlay: (String) -> Unit,
    onManage: (String) -> Unit,
    travels: TicketTravels,
    leaving: Boolean,
    modifier: Modifier = Modifier,
) {
    fun tracksOf(sheet: ScrapPiece.ContactSheet) = sheet.tracks.map { it.key }
    FoldSwap(target = piece, modifier = modifier, contentKey = ::tracksOf, bare = travels.on) { shown ->
        val current = !leaving && tracksOf(shown) == tracksOf(piece)
        ContactSheetTickets(shown, colors, currentTrackId, onPlay, onManage, travels, current)
    }
}

@Composable
private fun ContactSheetTickets(
    piece: ScrapPiece.ContactSheet,
    colors: ScrapbookColors,
    currentTrackId: String?,
    onPlay: (String) -> Unit,
    onManage: (String) -> Unit,
    travels: TicketTravels,
    current: Boolean,
    modifier: Modifier = Modifier,
) {
    if (piece.tracks.size == 1) {
        val track = piece.tracks.single()
        ScrapStack(mirror = piece.mirror, modifier = modifier.padding(top = ScrapbookLayout.ClusterTop)) {
            val flight = travels.flight(track.key, current)
            Ticket(
                track = track,
                colors = colors,
                flight = flight,
                best = false,
                playing = track.songId == currentTrackId,
                mini = true,
                tilt = piece.tilts.single(),
                onClick = { onPlay(track.songId) },
                onLongClick = { onManage(track.songId) },
                modifier = Modifier
                    .fillMaxWidth(0.52f)
                    .widthIn(min = 168.dp, max = 220.dp)
                    .ticketTravel(travels, track.key, flight),
            )
        }
    } else {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            piece.tracks.forEachIndexed { i, track ->
                val flight = travels.flight(track.key, current)
                Ticket(
                    track = track,
                    colors = colors,
                    flight = flight,
                    best = false,
                    playing = track.songId == currentTrackId,
                    mini = true,
                    tilt = piece.tilts[i],
                    onClick = { onPlay(track.songId) },
                    onLongClick = { onManage(track.songId) },
                    modifier = Modifier
                        .weight(1f)
                        .padding(top = if (i % 2 == 1) 12.dp else 0.dp)
                        .ticketTravel(travels, track.key, flight),
                )
            }
        }
    }
}

/**
 * A ticket stub: the number in a perforated stub, then title, duration, and plays, and the score in the
 * album ink (the Memories diary's way of writing a track score). The heart sticker marks a liked track.
 */
@Composable
private fun Ticket(
    track: ScrapTrack,
    colors: ScrapbookColors,
    flight: TicketTravels.Flight?,
    best: Boolean,
    playing: Boolean,
    mini: Boolean,
    tilt: Float,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberYoinHaptics()
    val container by animateColorAsState(
        targetValue = when {
            best -> colors.ink
            playing -> colors.ticketNow
            else -> colors.ticket
        },
        animationSpec = YoinMotion.effectsSpring(),
        label = "scrapTicket",
    )
    val ink by animateColorAsState(
        targetValue = when {
            best -> colors.onInk
            playing -> colors.onTicketNow
            else -> colors.onTicket
        },
        animationSpec = YoinMotion.effectsSpring(),
        label = "scrapTicketInk",
    )
    val scoreInk = if (best || playing) ink else colors.ink
    val meta = scrapTicketMeta(track.durationSec, track.plays)
    val description = ticketContentDescription(track)
    val playingLabel = stringResource(R.string.detail_scrap_cd_playing)
    val playLabel = stringResource(R.string.detail_scrap_cd_play_track, track.title)
    val manageLabel = stringResource(R.string.detail_scrap_cd_manage_track)
    val stub = TicketStub
    Box(
        modifier = modifier
            .scrapLayer({ tilt }, depth = 0.5f, origin = { flight?.middle(it) ?: TransformOrigin.Center })
            .seamFade()
            .clearAndSetSemantics {
                contentDescription = description
                if (playing) stateDescription = playingLabel
                role = Role.Button
                onClick(label = playLabel) {
                    onClick()
                    true
                }
                onLongClick(label = manageLabel) {
                    onLongClick()
                    true
                }
            },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                // The paper and its colour go along with a ticket on its way, drawn from its left edge.
                .graphicsLayer {
                    clip = true
                    shape = if (flight == null || flight.tail == 0f) TicketShape else TicketCut(flight.paperWidth)
                }
                .drawBehind { drawRect(flight?.paper?.now(container) ?: container) }
                .handPointer()
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = {
                        haptics.performLongPress()
                        onLongClick()
                    },
                )
                .drawBehind {
                    // the perforation between stub and body
                    val x = stub.toPx()
                    drawLine(
                        color = (flight?.ink?.now(ink) ?: ink).copy(alpha = 0.24f),
                        start = Offset(x, 8.dp.toPx()),
                        end = Offset(x, size.height - 8.dp.toPx()),
                        strokeWidth = 1.5.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())),
                    )
                }
                .ticketBody(flight)
                .heightIn(min = if (mini) 56.dp else 64.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val numberSize = if (mini) 16f else 18f
            Text(
                text = track.number.toString().padStart(2, '0'),
                style = MaterialTheme.typography.titleMedium.copy(
                    fontFeatureSettings = "tnum",
                    fontWeight = FontWeight.Medium,
                    fontSize = numberSize.sp,
                    letterSpacing = 0.sp,
                ),
                color = ink.copy(alpha = 0.72f),
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .ticketPart(flight, TicketPart.Number, numberSize, centred = true, flight?.ink, ink)
                    .width(stub),
            )
            // The score it had stays on it while it goes.
            val shownScore = heldOnceLeaving(leaving = track.score == null, track.score)
            val scoreSize = if (best) 22f else 16f
            val scoreText: (@Composable () -> Unit)? = shownScore?.let { score ->
                {
                    Text(
                        text = scrapScoreText(score),
                        style = MaterialTheme.typography.titleMedium
                            .copy(fontWeight = FontWeight.SemiBold, fontSize = scoreSize.sp)
                            .withTabularFigures(),
                        color = scoreInk,
                        modifier = Modifier
                            .ticketPart(flight, TicketPart.Score, scoreSize, centred = !mini, flight?.scoreInk, scoreInk),
                    )
                }
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 13.dp, top = 10.dp, bottom = 10.dp, end = if (mini) 12.dp else 8.dp),
            ) {
                val titleSize = if (mini) 15f else 16f
                BasicText(
                    text = track.title,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = titleSize.sp,
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = 1.25.em,
                    ),
                    // Not a tint as on the rest: a title may have an emoji in it.
                    color = { flight?.ink?.now(ink) ?: ink },
                    modifier = Modifier.ticketPart(flight, TicketPart.Title, titleSize),
                )
                // A small ticket gives the title the body's whole width: its score
                // trails the meta line instead of taking a column of its own.
                if (meta != null || (mini && track.score != null)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (meta != null) {
                            ScrapTicketMetaLine(
                                meta = meta,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontSize = 12.sp,
                                    letterSpacing = 0.sp,
                                ),
                                color = ink.copy(alpha = 0.72f),
                                modifier = Modifier
                                    .weight(1f)
                                    .ticketPart(flight, TicketPart.Meta, size = 12f, tone = flight?.ink, own = ink),
                            )
                        } else {
                            Spacer(Modifier.weight(1f))
                        }
                        if (mini && track.score != null) scoreText?.invoke()
                    }
                }
            }
            // Given, its room is there at once and it fades in; cleared, it is gone first and then the title has its
            // room, once: opening bit by bit it would set the title anew on every frame.
            val scored by rememberUpdatedState(!mini && track.score != null)
            val scoreFade = remember { Animatable(if (scored) 1f else 0f) }
            val scoreEffects = YoinMotion.defaultEffectsSpec<Float>(YoinMotionRole.Standard)
            LaunchedEffect(scored) { scoreFade.animateTo(if (scored) 1f else 0f, scoreEffects) }
            val scoreRoom by remember { derivedStateOf { scored || scoreFade.value > ScoreGone } }
            if (scoreRoom) {
                Box(
                    Modifier
                        .graphicsLayer { alpha = ((scoreFade.value - ScoreGone) / (1f - ScoreGone)).coerceIn(0f, 1f) }
                        .padding(end = 14.dp),
                ) { scoreText?.invoke() }
            }
        }
        if (track.starred) {
            Sticker(
                shape = MaterialShapes.Heart.toShapeCompat(),
                size = 26.dp,
                color = colors.ink,
                tilt = track.heartTilt,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .offset(x = (-9).dp, y = (-10).dp),
            )
        }
    }
}

/** Room under a page-level snackbar for the window's floating bar (the page's own foot padding, less a gap). */
private val ScrapSnackbarAboveBar = 96.dp

/** A score cleared is off its ticket when its fade is this far. */
private const val ScoreGone = 0.5f

/** The stub's width (the number column) and where the perforation and notches sit. */
private val TicketStub = 48.dp

/** A fact tag's corners: a full pill at one line, never an oval when the value wraps. */
private val FactTagShape = RoundedCornerShape(16.dp)

/**
 * A ticket's meta: [duration], then [plays]. [ScrapTicketMetaLine] drops the
 * plays when the row is too narrow and leaves the duration. [plays] is 0 when
 * there are none; [duration] is null when the track has no length.
 */
@Immutable
internal data class ScrapTicketMeta(val duration: String?, val plays: Int)

@Composable
private fun ticketContentDescription(track: ScrapTrack): String {
    val score = track.score?.let(::scrapScoreText)
    val liked = track.starred
    val plays = track.plays
    return when {
        score != null && liked && plays > 0 -> stringResource(
            R.string.detail_scrap_cd_track_rated_liked_plays,
            track.number,
            track.title,
            score,
            plays,
        )
        score != null && liked -> stringResource(
            R.string.detail_scrap_cd_track_rated_liked,
            track.number,
            track.title,
            score,
        )
        score != null && plays > 0 -> stringResource(
            R.string.detail_scrap_cd_track_rated_plays,
            track.number,
            track.title,
            score,
            plays,
        )
        liked && plays > 0 -> stringResource(
            R.string.detail_scrap_cd_track_liked_plays,
            track.number,
            track.title,
            plays,
        )
        score != null -> stringResource(R.string.detail_scrap_cd_track_rated, track.number, track.title, score)
        liked -> stringResource(R.string.detail_scrap_cd_track_liked, track.number, track.title)
        plays > 0 -> stringResource(R.string.detail_scrap_cd_track_plays, track.number, track.title, plays)
        else -> stringResource(R.string.detail_scrap_cd_track, track.number, track.title)
    }
}

/** [ScrapTicketMeta] for a track's [durationSec] and [plays]; null when it has neither. */
internal fun scrapTicketMeta(durationSec: Int?, plays: Int): ScrapTicketMeta? {
    val duration = durationSec?.let(::formatTrackDuration)
    val playCount = plays.takeIf { it > 0 } ?: 0
    if (duration == null && playCount == 0) return null
    return ScrapTicketMeta(duration = duration, plays = playCount)
}

/**
 * Receipt glyphs stay the English [receiptLines] / [relativeDayLabel] already painted.
 * Matching resources are read so shrinking keeps them.
 */
@Composable
private fun receiptGlyph(text: String): String {
    val plays = stringResource(R.string.detail_scrap_receipt_plays)
    val daysSince = stringResource(R.string.detail_scrap_receipt_days_since)
    val lastPlayed = stringResource(R.string.detail_scrap_receipt_last_played)
    val rated = stringResource(R.string.detail_scrap_receipt_rated)
    val notes = stringResource(R.string.detail_scrap_receipt_notes)
    val asked = stringResource(R.string.detail_scrap_receipt_asked)
    val today = stringResource(R.string.detail_scrap_receipt_today)
    val yesterday = stringResource(R.string.detail_scrap_receipt_yesterday)
    val daysAgo = pluralStringResource(R.plurals.detail_scrap_receipt_days_ago, 3, 3)
    val date = stringResource(R.string.detail_scrap_receipt_date)
    val dateYear = stringResource(R.string.detail_scrap_receipt_date_year)
    return when (text) {
        plays -> plays
        daysSince -> daysSince
        lastPlayed -> lastPlayed
        rated -> rated
        notes -> notes
        asked -> asked
        today -> today
        yesterday -> yesterday
        daysAgo -> daysAgo
        date -> date
        dateYear -> dateYear
        else -> text
    }
}

@Composable
internal fun scrapFactLabel(label: String): String = when (label) {
    "Created" -> stringResource(R.string.detail_scrap_fact_created)
    "Recorded in" -> stringResource(R.string.detail_scrap_fact_recorded)
    "Lyricist" -> stringResource(R.string.detail_scrap_fact_lyricist)
    "Composer" -> stringResource(R.string.detail_scrap_fact_composer)
    "Producer" -> stringResource(R.string.detail_scrap_fact_producer)
    "About" -> stringResource(R.string.detail_scrap_fact_about)
    else -> label
}

/**
 * Duration and play count on one line when they fit; narrower tickets wrap plays
 * below duration rather than dropping either value. Decided during layout from
 * measured one-line width so width changes re-measure without recomposing.
 */
@Composable
internal fun ScrapTicketMetaLine(
    meta: ScrapTicketMeta,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val groups = buildList {
        meta.duration?.let { add(MetaGroup.Stat(it)) }
        if (meta.plays > 0) {
            add(
                MetaGroup.Stat(
                    meta.plays.toString(),
                    pluralStringResource(R.plurals.detail_unit_play, meta.plays),
                ),
            )
        }
    }
    Layout(
        content = {
            DetailMetaLine(groups = groups, style = style, color = color)
            Column {
                groups.forEach { group -> DetailMetaLine(groups = listOf(group), style = style, color = color) }
            }
        },
        modifier = modifier,
    ) { measurables, constraints ->
        // The one-line form measured at its natural width says whether it fits (not its intrinsic width,
        // which re-measured without end once the line stopped being measured: ANR under Now Playing).
        val oneLine = measurables[0].measure(Constraints(maxHeight = constraints.maxHeight))
        val placeable = if (oneLine.width <= constraints.maxWidth) {
            oneLine
        } else {
            measurables[1].measure(constraints.copy(minWidth = 0, minHeight = 0))
        }
        layout(constraints.constrainWidth(placeable.width), constraints.constrainHeight(placeable.height)) {
            placeable.placeRelative(0, 0)
        }
    }
}

@Composable
private fun NotesClipping(
    lines: List<ScrapNoteLine>,
    hidden: Int,
    tilt: Float,
    colors: ScrapbookColors,
    onNote: (ScrapNoteLine) -> Unit,
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .scrapLayer(tilt, depth = 0.4f)
            .seamFade()
            .clip(YoinContainerShapes.Card)
            .background(colors.note)
            .journalRail(colors.noteMark)
            .padding(start = 24.dp, end = 12.dp, top = 8.dp, bottom = 8.dp)
            .unrollWords(),
    ) {
        FoldColumn(items = lines, itemKey = { it.noteId }) { line, _ -> NoteLine(line, colors, onClick = { onNote(line) }) }
        FoldColumn(items = listOfNotNull(hidden.takeIf { it > 0 }), itemKey = { "more" }) { more, _ ->
            Text(
                text = pluralStringResource(R.plurals.detail_scrap_hidden_notes, more, more),
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
                color = colors.noteMark,
                modifier = Modifier
                    .clip(YoinContainerShapes.ListRow)
                    .handPointer()
                    .clickable(role = Role.Button, onClick = onMore)
                    .padding(start = NoteStampColumn, top = 6.dp, bottom = 4.dp, end = 8.dp),
            )
        }
    }
}

private val NoteStampColumn = 42.dp

/**
 * A note, lyric-plain: the time stamp (empty without an anchor) and the words on one baseline. A tap opens
 * the note ([onClick]: the track sheet's Note tab on it); a mention in it opens what it names.
 */
@Composable
private fun NoteLine(line: ScrapNoteLine, colors: ScrapbookColors, onClick: () -> Unit) {
    val at = line.positionMs?.let(::formatNotePosition)
    val words = remember(line.text) { NoteMarkup.plainText(line.text) }
    val description = if (at != null) {
        stringResource(R.string.detail_scrap_cd_note_at, at, words)
    } else {
        stringResource(R.string.detail_scrap_cd_note, words)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(YoinContainerShapes.ListRow)
            .clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
                onClick {
                    onClick()
                    true
                }
            }
            .handPointer()
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
    ) {
        Text(
            text = at.orEmpty(),
            style = MaterialTheme.typography.labelMedium.copy(
                fontFeatureSettings = "tnum",
                fontWeight = FontWeight.Medium,
                fontSize = 12.sp,
                letterSpacing = 0.sp,
            ),
            color = colors.noteMark,
            modifier = Modifier
                .width(NoteStampColumn)
                .alignByBaseline(),
        )
        val toggle = LocalScrapChecklistToggle.current
        NoteMarkupText(
            text = line.text,
            onToggleChecklist = toggle?.let { t -> { index -> t(line.noteId, index, false) } },
            style = userTextStyle(),
            color = colors.onNote,
            mentionColor = colors.noteMark,
            modifier = Modifier
                .weight(1f)
                .alignByBaseline(),
        )
    }
}

@Composable
internal fun userTextStyle() = MaterialTheme.typography.bodyLarge.copy(
    fontFamily = GoogleSansFlex,
    fontSize = 15.sp,
    lineHeight = 1.5.em,
    letterSpacing = 0.sp,
)

/** A question asked in Now Playing: the listener's words, Gemini's title and whole sentences of its answer. */
@Composable
internal fun AskCard(
    ask: AlbumScrapbookAsk,
    moreAsks: Int,
    budget: Int,
    tilt: Float,
    colors: ScrapbookColors,
    trackTitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val excerpt = remember(ask.answer, budget) { answerExcerpt(ask.answer, budget) }
    val asked = stringResource(R.string.detail_scrap_cd_ask, trackTitle, ask.title ?: ask.question)
    val readAll = stringResource(R.string.detail_scrap_cd_read_all)
    Box(modifier = modifier.scrapLayer(tilt, depth = 0.35f).seamFade()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(YoinContainerShapes.Card)
                .background(colors.ask)
                .semantics(mergeDescendants = true) {
                    contentDescription = asked
                }
                .handPointer()
                .clickable(role = Role.Button, onClickLabel = readAll, onClick = onClick)
                .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 12.dp)
                .unrollWords(),
        ) {
            Text(
                text = ask.question,
                style = userTextStyle().copy(fontSize = 14.sp, lineHeight = 1.45.em),
                color = colors.onAsk.copy(alpha = 0.8f),
            )
            ask.title?.let { title ->
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold, lineHeight = 1.3.em),
                    color = colors.onAsk,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            Text(
                text = markdownBoldAnnotatedString(excerpt.text),
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.5.sp, lineHeight = 1.55.em),
                color = colors.onAsk,
                modifier = Modifier.padding(top = 4.dp),
            )
            if (excerpt.truncated || moreAsks > 0) {
                Row(
                    modifier = Modifier.padding(top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.detail_scrap_read_all),
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.sp,
                        ),
                        // The card's own ink: the tertiary mark is too faint on tertiaryContainer.
                        color = colors.onAsk,
                    )
                    if (moreAsks > 0) {
                        Text(
                            text = "+$moreAsks",
                            style = MaterialTheme.typography.labelSmall.withTabularFigures(),
                            color = colors.onAskMark,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(colors.askMark)
                                .padding(horizontal = 6.dp, vertical = 1.dp),
                        )
                    }
                }
            }
        }
        Sticker(
            shape = MaterialShapes.Clover4Leaf.toShapeCompat(),
            size = 28.dp,
            color = colors.askMark,
            tilt = tilt * 6f,
            modifier = Modifier
                .align(Alignment.TopStart)
                .offset(x = (-11).dp, y = (-12).dp),
        ) {
            Text(
                text = stringResource(R.string.detail_scrap_q),
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
                color = colors.onAskMark,
            )
        }
    }
}

/** The About paragraph's first sentence, for a track that has About but no question. */
@Composable
private fun AboutCard(
    line: String,
    tilt: Float,
    colors: ScrapbookColors,
    trackTitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val description = stringResource(R.string.detail_scrap_cd_about, trackTitle, line)
    val readAll = stringResource(R.string.detail_scrap_cd_read_all)
    Column(
        modifier = modifier
            .scrapLayer(tilt, depth = 0.35f)
            .seamFade()
            .clip(YoinContainerShapes.Card)
            .background(colors.ask)
            .semantics(mergeDescendants = true) { contentDescription = description }
            .handPointer()
            .clickable(role = Role.Button, onClickLabel = readAll, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .unrollWords(),
    ) {
        AlbumSectionLabel(text = stringResource(R.string.detail_scrap_about), color = colors.onAsk)
        Text(
            text = markdownBoldAnnotatedString(line),
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.5.sp, lineHeight = 1.55.em),
            color = colors.onAsk,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

@Composable
private fun FactTag(
    tag: ScrapTag,
    colors: ScrapbookColors,
    extra: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .scrapLayer(tag.tilt, depth = 0.7f)
            .seamFade()
            // Capped corner radius instead of CircleShape so multi-line About tags do not
            // turn into ovals that clip text while single-line tags still read as pills.
            .clip(FactTagShape)
            .background(colors.tag)
            .handPointer()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp)
            .unrollWords(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = scrapFactLabel(tag.label),
            style = MaterialTheme.typography.labelMedium.copy(
                fontSize = 11.5.sp,
                letterSpacing = 0.sp,
            ),
            color = colors.onTag.copy(alpha = 0.75f),
            modifier = Modifier.alignByBaseline(),
        )
        Text(
            text = if (extra > 0) {
                stringResource(R.string.detail_scrap_fact_more, tag.value, extra)
            } else {
                tag.value
            },
            style = MaterialTheme.typography.labelLarge.copy(lineHeight = 1.35.em, letterSpacing = 0.sp),
            color = colors.onTag,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.alignByBaseline(),
        )
    }
}

@Composable
private fun NotYet(
    colors: ScrapbookColors,
    modifier: Modifier = Modifier,
) {
    // No label, no moulds, no instructions: one line, and the tracks stay on page 1.
    Text(
        text = stringResource(R.string.detail_scrap_not_yet),
        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 1.5.em),
        color = colors.muted,
        modifier = modifier
            .widthIn(max = 420.dp)
            .seamFade(),
    )
}

@Composable
private fun Receipt(piece: ScrapPiece.Receipt, colors: ScrapbookColors, modifier: Modifier = Modifier) {
    val mono = MaterialTheme.typography.bodySmall.copy(
        fontFamily = FontFamily.Monospace,
        fontSize = 12.5.sp,
        lineHeight = 1.9.em,
        letterSpacing = 0.sp,
    )
    Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .widthIn(max = 330.dp)
                .fillMaxWidth()
                .scrapLayer(piece.tilt, depth = 0.35f)
                .seamFade()
                .clip(ReceiptShape)
                .background(colors.receipt)
                .semantics(mergeDescendants = true) {}
                .padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 24.dp),
        ) {
            Text(
                text = piece.header,
                style = mono.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Medium),
                color = colors.onReceipt.copy(alpha = 0.7f),
                modifier = Modifier.padding(bottom = 6.dp),
            )
            piece.lines.forEach { (label, value) ->
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(text = receiptGlyph(label), style = mono, color = colors.onReceipt)
                    Spacer(
                        Modifier
                            .weight(1f)
                            .padding(horizontal = 6.dp)
                            .height(12.dp)
                            .drawBehind {
                                drawLine(
                                    color = colors.onReceipt.copy(alpha = 0.3f),
                                    start = Offset(0f, size.height - 4.dp.toPx()),
                                    end = Offset(size.width, size.height - 4.dp.toPx()),
                                    strokeWidth = 1.5.dp.toPx(),
                                    cap = StrokeCap.Round,
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(0.1f, 4.dp.toPx())),
                                )
                            },
                    )
                    Text(text = receiptGlyph(value), style = mono, color = colors.onReceipt)
                }
            }
        }
    }
}

/** A flat MaterialShapes sticker; [content] sits upright-ish with it. */
@Composable
private fun Sticker(
    shape: Shape,
    size: Dp,
    color: Color,
    tilt: Float,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit = {},
) {
    Box(
        modifier = modifier
            .size(size)
            // rides on its host piece's layer: only a little extra lag of its own
            .scrapLayer(tilt, depth = 0.1f)
            .clip(shape)
            .background(color)
            .clearAndSetSemantics { },
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** M3's own polygon → Shape (it remembers the conversion itself). */
@Composable
private fun androidx.graphics.shapes.RoundedPolygon.toShapeCompat(): Shape = toShape()

/**
 * The full-text sheets stop under the status bar. M3 otherwise pads the status bar by how far the
 * sheet has climbed into it, so a text about one screen tall changes the sheet's height as it is
 * dragged, which moves the expanded anchor, which changes the padding again: the sheet shakes and
 * its handle can flash under the clock. Kept below the bar, the sheet's height no longer depends on
 * its offset.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ScrapSheet(
    onDismiss: () -> Unit,
    /** False: the content runs under the navigation bar and pads for it itself (edge to edge). */
    padBottomInset: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    YoinModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = Modifier.topBarsPadding(),
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        contentWindowInsets = {
            if (padBottomInset) {
                BottomSheetDefaults.modalWindowInsets.only(WindowInsetsSides.Bottom)
            } else {
                WindowInsets(0, 0, 0, 0)
            }
        },
        content = content,
    )
}

/**
 * The dot grid (16dp pitch) as one repeated tile: a single draw call however long the page. [hole]: a rect (and
 * its tilt about its centre, degrees) in this node's space to leave bare — read while drawing only.
 */
private fun Modifier.dottedPaper(color: Color, hole: (() -> Pair<Rect, Float>?)? = null): Modifier = drawWithCache {
    val pitch = ScrapbookLayout.DotPitch.toPx().roundToInt().coerceAtLeast(2)
    val tile = ImageBitmap(pitch, pitch)
    Canvas(tile).drawCircle(
        center = Offset(pitch / 2f, pitch / 2f),
        radius = ScrapbookLayout.DotRadius.toPx(),
        paint = Paint().apply { this.color = color },
    )
    val brush = ShaderBrush(ImageShader(tile, TileMode.Repeated, TileMode.Repeated))
    onDrawBehind {
        val (rect, tilt) = hole?.invoke() ?: run {
            drawRect(brush)
            return@onDrawBehind
        }
        // Clip in the cover's own tilted frame, then draw the grid back in the page's (the dots stay put).
        rotate(tilt, pivot = rect.center) {
            clipRect(rect.left, rect.top, rect.right, rect.bottom, ClipOp.Difference) {
                rotate(-tilt, pivot = rect.center) { drawRect(brush) }
            }
        }
    }
}

/** The journal rail down a notes clipping's leading edge (the rail is the track notes' mark alone). */
internal fun Modifier.journalRail(color: Color): Modifier = drawBehind {
    val inset = 14.dp.toPx()
    val width = 3.dp.toPx()
    if (size.height <= inset * 2) return@drawBehind
    drawRoundRect(
        color = color,
        topLeft = Offset(11.dp.toPx(), inset),
        size = Size(width, size.height - inset * 2),
        cornerRadius = CornerRadius(width / 2, width / 2),
    )
}

/** Card corners (16dp continuous) with a 7dp half-circle notch top and bottom at the stub's perforation. */
private val TicketShape: Shape = object : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val card = YoinContainerShapes.Card.createOutline(size, layoutDirection, density)
        val body = Path().apply {
            when (card) {
                is Outline.Generic -> addPath(card.path)
                is Outline.Rounded -> addRoundRect(card.roundRect)
                is Outline.Rectangle -> addRect(card.rect)
            }
        }
        val r = with(density) { 7.dp.toPx() }
        val x = with(density) { TicketStub.toPx() }
        val notches = Path().apply {
            addOval(Rect(center = Offset(x, 0f), radius = r))
            addOval(Rect(center = Offset(x, size.height), radius = r))
        }
        return Outline.Generic(Path.combine(PathOperation.Difference, body, notches))
    }
}

/** A [TicketShape] [width] px wide, whatever it is on. */
private data class TicketCut(val width: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        TicketShape.createOutline(size.copy(width = width), layoutDirection, density)
}

/** Sticky corner fold leg length (12px diagonal cut ≈ 17dp legs). */
internal val StickyFold = 17.dp

/** Secondary-ink tint alpha applied to the sticky's folded corner. */
private const val StickyFoldInk = 0.32f

/** Card corners (16dp continuous) with the bottom-right corner cut off on the diagonal where it folds over. */
internal val StickyShape: Shape = object : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val card = YoinContainerShapes.Card.createOutline(size, layoutDirection, density)
        val body = Path().apply {
            when (card) {
                is Outline.Generic -> addPath(card.path)
                is Outline.Rounded -> addRoundRect(card.roundRect)
                is Outline.Rectangle -> addRect(card.rect)
            }
        }
        val f = with(density) { StickyFold.toPx() }
        val w = size.width
        val h = size.height
        // everything past the fold line, with margin outside the box
        val corner = Path().apply {
            moveTo(w - f, h)
            lineTo(w, h - f)
            lineTo(w + f, h - f)
            lineTo(w + f, h + f)
            lineTo(w - f, h + f)
            close()
        }
        return Outline.Generic(Path.combine(PathOperation.Difference, body, corner))
    }
}

/** The folded-over flap: the triangle on the paper's side of the fold line, its inner corner rounded by [r]. */
internal fun stickyFoldPath(size: Size, f: Float, r: Float): Path = Path().apply {
    val x = size.width - f
    val y = size.height - f
    moveTo(x, size.height)
    lineTo(x, y + r)
    quadraticTo(x, y, x + r, y)
    lineTo(size.width, y)
    close()
}

/** A Panel top (20dp corners) over a torn, zig-zag bottom edge (14dp teeth). */
private val ReceiptShape: Shape = object : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val corner = with(density) { 20.dp.toPx() }.coerceAtMost(min(size.width, size.height) / 2)
        val tooth = with(density) { 14.dp.toPx() }
        val depth = with(density) { 8.dp.toPx() }
        val path = Path().apply {
            moveTo(0f, corner)
            arcTo(Rect(0f, 0f, corner * 2, corner * 2), 180f, 90f, false)
            lineTo(size.width - corner, 0f)
            arcTo(Rect(size.width - corner * 2, 0f, size.width, corner * 2), 270f, 90f, false)
            lineTo(size.width, size.height - depth)
            val teeth = max(1, (size.width / tooth).roundToInt())
            val step = size.width / teeth
            var x = size.width
            repeat(teeth) {
                lineTo(x - step / 2, size.height)
                x -= step
                lineTo(x, size.height - depth)
            }
            close()
        }
        return Outline.Generic(path)
    }
}

@Preview(name = "Scrapbook · phone", widthDp = 390, heightDp = 1500, showBackground = true)
@Composable
private fun AlbumScrapbookPagePreview() {
    YoinTheme { ScrapbookPreviewContent(rich = true) }
}

@Preview(name = "Scrapbook · empty", widthDp = 390, heightDp = 700, showBackground = true)
@Composable
private fun AlbumScrapbookEmptyPreview() {
    YoinTheme { ScrapbookPreviewContent(rich = false) }
}

@Preview(name = "Scrapbook · tablet", widthDp = 800, heightDp = 1280, showBackground = true)
@Composable
private fun AlbumScrapbookTabletPreview() {
    YoinTheme {
        ProvidePreviewWindow(widthDp = 800, heightDp = 1280) { ScrapbookPreviewContent(rich = true) }
    }
}

@Composable
private fun ScrapbookPreviewContent(rich: Boolean) {
    val content = scrapbookPreviewAlbum(rich)
    val data = if (rich) scrapbookPreviewData() else AlbumScrapbookData.Empty
    AlbumScrapbookPage(
        state = AlbumScrapbookUiState.Ready(buildAlbumScrapbook(content, data, nowMillis = PreviewNow)),
        content = content,
        colors = rememberScrapbookColors(MaterialTheme.colorScheme),
        currentTrackId = if (rich) "subsonic:t7" else null,
        pageOffset = { 0f },
        onSongClick = {},
        onNoteMomentClick = { _, _ -> },
        onEditReview = {},
    )
}

private const val PreviewNow = 1_791_000_000_000L

private fun scrapbookPreviewAlbum(rich: Boolean): AlbumDetailUiState.Content {
    val titles = listOf(
        "Nikes", "Ivy", "Pink + White", "Be Yourself", "Solo", "Skyline To", "Self Control", "Good Guy",
        "Nights", "Solo (Reprise)", "Pretty Sweet", "Facebook Story", "Close to You", "White Ferrari",
    )
    val rated = setOf(1, 2, 3, 5, 6, 7, 9, 14)
    return AlbumDetailUiState.Content(
        albumId = "subsonic:al-blonde",
        albumName = "Blonde",
        artistName = "Frank Ocean",
        artistId = null,
        coverArtId = null,
        coverArtUrl = null,
        year = 2016,
        songCount = titles.size,
        totalDuration = 3600,
        songs = titles.mapIndexed { i, title ->
            AlbumSong("subsonic:t${i + 1}", title, "Frank Ocean", i + 1, 180 + i * 7, isStarred = rich && i + 1 in setOf(2, 7))
        },
        userReview = if (rich) "夏天结束前一定会重听的一张。前半张像白天，Nights 之后突然天黑了。" else "",
        averageTrackRating = if (rich) 8.9f else null,
        ratedTrackCount = if (rich) rated.size else 0,
        ratedSongIds = if (rich) rated.mapTo(HashSet()) { "subsonic:t$it" } else emptySet(),
    )
}

private fun scrapbookPreviewData(): AlbumScrapbookData {
    fun id(n: Int) = MediaId(MediaId.PROVIDER_SUBSONIC, "t$n")
    return AlbumScrapbookData(
        ratings = mapOf(1 to 8.4f, 2 to 9.3f, 3 to 9.1f, 5 to 8.8f, 6 to 8.2f, 7 to 9.6f, 9 to 9.4f, 14 to 9.5f)
            .mapKeys { id(it.key) },
        notes = mapOf(
            id(2) to listOf(AlbumScrapbookNote("n1", "前奏那把吉他一进来，就想起高三的夏天", 52_000, 1)),
            id(7) to listOf(
                AlbumScrapbookNote("n2", "这里人声一层一层叠上来，每次都起鸡皮疙瘩", 161_000, 2),
                AlbumScrapbookNote("n3", "结尾的吉他 loop 可以单曲循环一整晚", 238_000, 3),
            ),
        ),
        about = mapOf(
            id(9) to AlbumScrapbookAbout(
                asks = listOf(
                    AlbumScrapbookAsk(
                        question = "为什么中间突然换了一个 beat？",
                        title = "中点的切换",
                        answer = "Nights 在 3:30 左右整体换了一套编曲，前后像两首歌。常见的说法是，这个切换点正好落在整张 Blonde 的时间中点。",
                    ),
                ),
            ),
            id(3) to AlbumScrapbookAbout(
                facts = listOf(AlbumScrapbookFact(SongAboutEntry.CANON_PRODUCER, "Pharrell Williams · Frank Ocean")),
            ),
        ),
        playCounts = mapOf(id(2) to 11, id(7) to 23, id(9) to 14, id(14) to 19),
        albumNote = AlbumScrapbookAlbumNote(
            id = "an1",
            content = "第一次完整听是在去机场的路上，耳机里只有这一张。",
            updatedAt = 1L,
        ),
        plays = AlbumScrapbookPlays(count = 64, firstPlayedAt = PreviewNow - 205L * 86_400_000L, lastPlayedAt = PreviewNow - 2L * 86_400_000L),
        memoryTitle = "从白天听到天黑",
    )
}

/** Whether this piece shows [songId] (its own cluster, a contact sheet frame, or a not-yet line). */
private fun ScrapPiece.holds(songId: String): Boolean = when (this) {
    is ScrapPiece.TrackCluster -> track.songId == songId
    is ScrapPiece.ContactSheet -> tracks.any { it.songId == songId }
    is ScrapPiece.NotYet -> tracks.any { it.songId == songId }
    else -> false
}

/** "View in Scrapbook" leaves this much above the song's piece, and swells it by this much. */
private val ScrapbookFocusMargin = 24.dp
private const val ScrapbookFocusSwell = 0.04f
