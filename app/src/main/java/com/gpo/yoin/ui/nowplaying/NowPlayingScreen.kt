package com.gpo.yoin.ui.nowplaying
import coil3.SingletonImageLoader
import androidx.compose.ui.platform.LocalConfiguration
import com.gpo.yoin.shared.nowplaying.YoinAboutLinks
import com.gpo.yoin.ui.component.YoinFilledTonalButton
import com.gpo.yoin.ui.component.artworkRequestSize
import com.gpo.yoin.ui.component.leaving
import com.gpo.yoin.ui.image.artworkRequest
import com.gpo.yoin.ui.nowplaying.focusink.FocusInkStage
import com.gpo.yoin.ui.nowplaying.focusink.FocusSoloAboutHeight
import com.gpo.yoin.ui.nowplaying.focusink.FocusSpineMinWindow
import com.gpo.yoin.ui.nowplaying.focusink.FocusInkHost
import com.gpo.yoin.ui.nowplaying.focusink.FocusKeyInk
import com.gpo.yoin.ui.nowplaying.focusink.FocusKeyInks
import com.gpo.yoin.ui.nowplaying.focusink.toArgb
import androidx.compose.ui.layout.positionInRoot
import com.gpo.yoin.ui.nowplaying.focusink.focusDismissFade
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.runtime.staticCompositionLocalOf
import com.gpo.yoin.ui.component.shownAlbumName
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.gpo.yoin.ui.component.pointerPressPreview
import com.gpo.yoin.ui.component.handPointer
import android.os.SystemClock
import com.gpo.yoin.ui.component.AudioFormatTagRow
import com.gpo.yoin.ui.component.ExplicitBadge
import com.gpo.yoin.ui.component.ExplicitTitle
import com.gpo.yoin.ui.component.explicitBadgeFits
import com.gpo.yoin.ui.component.explicitBadgeGapPx
import com.gpo.yoin.ui.component.explicitBadgeSidePx
import com.gpo.yoin.ui.component.explicitTitleSemantics
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.SearchBarState
import androidx.compose.material3.rememberContainedSearchBarState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import com.gpo.yoin.ui.nowplaying.focusink.FocusTransportTap
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.gpo.yoin.R
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.ui.notes.rememberNoteBacklinks
import com.gpo.yoin.data.notes.BacklinkTarget
import com.gpo.yoin.data.local.SongNote
import com.gpo.yoin.data.remote.AskContext
import com.gpo.yoin.ui.common.asString
import com.gpo.yoin.data.model.YoinDevice
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.player.PlayMode
import com.gpo.yoin.shared.nowplaying.NowPlayingStage
import com.gpo.yoin.shared.tokens.YoinTokens
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.YoinLoadingIndicator
import com.gpo.yoin.ui.component.doodle.doodleSize
import com.gpo.yoin.ui.component.DevicesSheet
import com.gpo.yoin.ui.component.ExpressiveMediaArtwork
import com.gpo.yoin.ui.component.FavoriteGlyphIcon
import com.gpo.yoin.ui.component.RatingClearTarget
import com.gpo.yoin.ui.component.LyricsDisplay
import com.gpo.yoin.ui.component.MarqueeText
import com.gpo.yoin.ui.component.NoteDraftState
import com.gpo.yoin.ui.component.NoteSaveRequest
import com.gpo.yoin.ui.component.NoteSortMode
import com.gpo.yoin.ui.component.NoteWriteBar
import com.gpo.yoin.ui.component.NoteWriteBarDefaults
import com.gpo.yoin.ui.component.QueueEditActions
import com.gpo.yoin.ui.component.QueueRow
import com.gpo.yoin.ui.component.QueueSheet
import com.gpo.yoin.ui.component.RatingLabelMinHorizontal
import com.gpo.yoin.ui.component.SheetAfter
import com.gpo.yoin.ui.component.SheetPresence
import com.gpo.yoin.ui.component.SongInfoDisplay
import com.gpo.yoin.ui.component.rememberTogglePop
import com.gpo.yoin.ui.component.WaveProgressBar
import com.gpo.yoin.ui.component.edgeFade
import com.gpo.yoin.ui.component.heldWhile
import com.gpo.yoin.ui.component.horizontalFadeMask
import com.gpo.yoin.ui.component.ignoreParentHorizontalPadding
import com.gpo.yoin.ui.component.imeAboveNavigationBarInsets
import com.gpo.yoin.ui.component.minimumTouchTarget
import com.gpo.yoin.ui.component.noRippleClickable
import com.gpo.yoin.ui.component.rememberAnimationsRemoved
import com.gpo.yoin.ui.component.rememberNoteDraftState
import com.gpo.yoin.ui.component.rememberNoteWriteBarState
import com.gpo.yoin.ui.experience.LayoutMode
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.LocalYoinWindowInfo
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.experience.ReportMotionPressure
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.experience.voteHighFrameRate
import com.gpo.yoin.ui.navigation.NowPlayingHeroTextResize
import com.gpo.yoin.ui.navigation.PillTextHandOver
import com.gpo.yoin.ui.navigation.nowPlayingCoverSharedKey
import com.gpo.yoin.ui.navigation.rememberActiveOnlySharedContentConfig
import com.gpo.yoin.ui.navigation.rememberPillBoundsTransform
import com.gpo.yoin.ui.navigation.rememberPillFlight
import com.gpo.yoin.ui.nowplaying.compact.NoteCompactPane
import com.gpo.yoin.ui.theme.ContinuousRoundedCornerShape
import com.gpo.yoin.ui.theme.GoogleSansFlexRounded
import com.gpo.yoin.ui.theme.ProvideYoinMotionRole
import com.gpo.yoin.ui.theme.ScreenCorners
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinMotionSpeed
import com.gpo.yoin.ui.theme.YoinTheme
import com.gpo.yoin.ui.theme.withPacedFrames
import com.gpo.yoin.ui.theme.withTabularFigures
import com.gpo.yoin.ui.tips.LocalDemoTargets
import com.gpo.yoin.ui.tips.demoTarget
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Whether saving a note should light up Now Playing's aurora background. When the track advanced while the
 * listener was still writing and the note lands on the previous song, skip the current song's lyric glow.
 */
internal fun shouldGlowNoteSave(targetSongId: String?, currentSongId: String?): Boolean =
    targetSongId == null || targetSongId == currentSongId

/**
 * Full-screen Now Playing overlay.
 *
 * All state is hoisted — this composable is purely presentational.
 * Accepts optional shared-transition scopes for the cover-art / title / artist morph.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun NowPlayingScreen(
    uiState: NowPlayingUiState,
    // 4Hz playhead readers. Lambdas (not values) on purpose: the tick is read
    // only inside the leaves that render position (wave progress bar, time
    // labels, lyrics highlight), so a position tick never recomposes this
    // screen or the layout bodies below it.
    positionMs: () -> Long,
    bufferedMs: () -> Long,
    // True while the audio session is producing FFT frames. Replaces the raw
    // VisualizerData param — the frames themselves updated 10–30Hz and their
    // ONLY consumer here was this presence check.
    hasAudioSpectrum: Boolean,
    // Predictive-back collapse preview: the stage CONTENT recedes to this scale
    // over the aurora (full-screen on the outer Box), so the peek never reveals
    // the shell behind. 1f = inert.
    // Back-preview scale, read in the draw phase only (a gesture frame must
    // not recompose the player).
    backPreview: StageBackPreview = StageBackPreview.Rest,
    // Focus's: the ink and all that is drawn over it, as one card with the screen's corners
    focusBackPreview: StageBackPreview = StageBackPreview.Rest,
    // +1 = forward skip (next / auto-advance), −1 = back — forwarded to the
    // single-column body for its directional cover ride-in.
    skipDirection: Int = 1,
    onTogglePlayPause: () -> Unit,
    // Opens the Spotify app (no song) from the "can't reach Spotify" page.
    onOpenSpotify: () -> Unit = {},
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSeek: (Float) -> Unit,
    onSeekToMs: (Long) -> Unit = {},
    lyricsSearchState: LyricsSearchState = LyricsSearchState(),
    onOpenLyricsSearch: () -> Unit = {},
    onLyricsSearchQueryChange: (String) -> Unit = {},
    onSearchLyrics: (String) -> Unit = {},
    onApplyLyricsSearchResult: (LyricsSearchResultUi) -> Unit = {},
    onRestoreOriginalLyrics: () -> Unit = {},
    onDismissLyricsSearch: () -> Unit = {},
    onTranslateLyrics: () -> Unit = {},
    onApplyLyrics: (String) -> Unit = {},
    onLyricsMessage: (String) -> Unit = {},
    // Once per press on the rating bar, with the value it lifts at (NowPlayingRatingBar).
    onRatingChange: (Float) -> Unit,
    // The rating dragged onto the clear button under the bar (back to not rated, RatingClearSlot),
    // with the stored score it had (null: none stored yet) for the snackbar's Undo.
    onRatingClear: (was: Float?) -> Unit = {},
    onToggleFavorite: () -> Unit,
    onAddCurrentToLibrary: () -> Unit = {},
    onAddCurrentToPlaylist: () -> Unit,
    onSkipToQueueItem: (QueueRow) -> Unit,
    queueEditor: QueueEditActions = QueueEditActions.None,
    onSetPlayMode: (PlayMode) -> Unit = {},
    onAlbumClick: (String) -> Unit = {},
    onArtistClick: (String) -> Unit = {},
    onPlaylistClick: (String) -> Unit = {},
    onBlendClick: ((String) -> Unit)? = null,
    onDismiss: () -> Unit = {},
    dismissFraction: () -> Float = { 0f },
    aboutUiState: AboutUiState = AboutUiState.Idle,
    onRetryFetchSongInfo: () -> Unit = {},
    askState: AskBarState = AskBarState.Idle,
    onAboutOpened: () -> Unit = {},
    onAskQuestion: (String, AskContext) -> Unit = { _, _ -> },
    onAskBarFocused: () -> Unit = {},
    onAskBarCollapseRequested: () -> Unit = {},
    onDismissAskError: () -> Unit = {},
    stageMode: NowPlayingStageMode = NowPlayingStageMode.Compact,
    stageProgress: NowPlayingStageProgress? = null,
    detailPage: NowPlayingDetailPage = NowPlayingDetailPage.Lyrics,
    onStageModeChange: (NowPlayingStageMode) -> Unit = {},
    onStageBack: () -> Boolean = { false },
    onDetailPageChange: (NowPlayingDetailPage) -> Unit = {},
    notesState: List<SongNote> = emptyList(),
    onSaveNote: (NoteSaveRequest) -> Unit = {},
    onDeleteNote: (String) -> Unit = {},
    // A tap on a to-do's box in a note: (note id, line) → NowPlayingViewModel.toggleNoteChecklist.
    onToggleNoteChecklist: ((String, Int) -> Unit)? = null,
    // The one note draft. Held at this root by default (survives a recycled
    // pager page, Expanded → Compact, a layout swap and a song change); a
    // host that passes the view model's (NowPlayingViewModel.noteDraft) also
    // keeps it across closing Now Playing.
    noteDraft: NoteDraftState = rememberNoteDraftState(),
    devicesState: DevicesSheetState = DevicesSheetState(),
    onRefreshDevices: () -> Unit = {},
    onSelectDevice: (YoinDevice) -> Unit = {},
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    // Which frame this window gives Now Playing (断点交接 §3.4): the phone
    // column, the enlarged phone, the two-column player or the tabletop split.
    // The host decides; this only draws it.
    presentation: NowPlayingPresentation = NowPlayingPresentation.Phone,
    enlarged: NowPlayingEnlargedSpec? = null,
    // The two-column player's resting About / Notes slot: its hint, once per open (YOI-146); null = none.
    shelf: NowPlayingShelf? = null,
    onClaimLyricIdleHint: () -> Boolean = { false },
    // Focus v15 (FocusInkStage) offered. False for a screen that never goes into focus (the tips' demo
    // phones): the stage isn't prepared at rest, so no cover decode, lyric layout, pool thread or frame loop.
    focusInk: Boolean = true,
    modifier: Modifier = Modifier,
) {
    // Note ordering is a reading preference, not per-song state — held here
    // so the compact pane, expanded pane, and every window layout share one
    // choice. Saveable so rotation keeps it.
    var noteSortMode by rememberSaveable { mutableStateOf(NoteSortMode.Timeline) }
    // Delete with undo: a deleted note leaves every pane (and the seek-bar
    // notches) at once, is offered back in its place on the Note page, and
    // is deleted for real only when the undo window closes — or when Now
    // Playing leaves the screen, or the app leaves it (stopped: the process
    // may be killed in the background before the window would close, and the
    // note would come back).
    val noteDeletion = remember { NoteDeletionState() }
    val latestDeleteNote by rememberUpdatedState(onDeleteNote)
    val latestNotes by rememberUpdatedState(notesState)
    LaunchedEffect(noteDeletion.pending) {
        // The window closes NoteUndoWindowMs on — later if a finger is on the list.
        noteDeletion.runUndoWindow { latestDeleteNote(it) }
    }
    DisposableEffect(noteDeletion) {
        onDispose { noteDeletion.commit(latestDeleteNote) }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { noteDeletion.commit(latestDeleteNote) }
    LaunchedEffect(notesState) { noteDeletion.prune(notesState) }
    val visibleNotes = remember(notesState, noteDeletion.hiddenIds) { noteDeletion.visible(notesState) }
    val requestNoteDelete: (String) -> Unit = remember(noteDeletion) {
        { id -> latestNotes.firstOrNull { it.id == id }?.let { noteDeletion.delete(it, latestDeleteNote) } }
    }
    val scheme = MaterialTheme.colorScheme
    // Dark focus: the room in this screen's own dark scheme (owner
    // 2026-11-03), with the same field motion and dots. From the cover's
    // resolved scheme, so a song change crosses the room over on the field's
    // own fade, not in the theme wash's few steps.
    val roomScheme = LocalCoverDarkScheme.current ?: scheme
    // Its other hues are the cover's own swatches where it has them.
    val roomSwatches = LocalCoverField.current?.swatches
    val darkRoom = remember(roomScheme, roomSwatches) {
        darkRoomOf(
            primary = roomScheme.primary.toArgb(),
            secondary = roomScheme.secondary.toArgb(),
            tertiary = roomScheme.tertiary.toArgb(),
            coverSwatches = roomSwatches ?: IntArray(0),
        )
    }
    // Light focus: the same seeds, toned pale (owner 2026-11-05).
    val lightRoom = remember(roomScheme, roomSwatches) {
        lightRoomOf(
            primary = roomScheme.primary.toArgb(),
            secondary = roomScheme.secondary.toArgb(),
            tertiary = roomScheme.tertiary.toArgb(),
            coverSwatches = roomSwatches ?: IntArray(0),
        )
    }
    val background = scheme.background
    // The room's frame: the songs before / after this one, or (none there)
    // this cover's own secondary / tertiary container, never a grey edge.
    val neighbours = LocalCoverNeighbours.current
    val roomDark = background.luminance() < 0.5f
    val neighbourTop = neighbours.previous?.of(roomDark) ?: scheme.secondaryContainer
    val neighbourBottom = neighbours.next?.of(roomDark) ?: scheme.tertiaryContainer

    // Reactions for the Now Playing background (see nowPlayingAuroraBackground):
    //  • Gemini thinking (long wait) → a slow aurora wash blooms while Loading
    //    (an Ask Gemini question, or About's automatic first fetch).
    //  • play/pause + skip → a brief one-shot pulse; the trigger reads only the
    //    playing flag, song id and queue position so position ticks don't fire
    //    it. Which pulse (breath, ring, the light along the lyrics, or none) is
    //    resolveTransportPulse's call. Skip also crossfades the whole palette
    //    via the theme.
    // The About page's own first fetch is Gemini thinking too (owner
    // 2026-11-04), so it gets the same wash as a typed question.
    val auroraActive = askState is AskBarState.Loading || aboutUiState is AboutUiState.Loading
    // Gemini not set up: About keeps its own "no key" text; the background
    // adds a soft pink glow as a gentle nudge, at most every three days.
    val hintContext = LocalContext.current
    val keyMissing = aboutUiState is AboutUiState.ApiKeyMissing
    var keyHintActive by remember { mutableStateOf(false) }
    LaunchedEffect(keyMissing) {
        if (!keyMissing || !GeminiKeyHint.claim(hintContext)) return@LaunchedEffect
        keyHintActive = true
        try {
            delay(GEMINI_KEY_HINT_HOLD_MS)
        } finally {
            keyHintActive = false
        }
    }
    val playingState = uiState as? NowPlayingUiState.Playing
    val pulseTrigger = playingState?.let { TransportPulseKey(it.songId, it.isPlaying, it.currentQueueIndex, it.coverArtUrl) }
    val isPlayingNow = playingState?.isPlaying == true

    // The transport button (PLAY/PAUSE, deep in the shared PlaybackControls)
    // publishes its press state + stamped taps here so the background can answer
    // the finger: gather while held, ripple/sink from the tapped button on
    // commit. The lyrics column and the outro hand-over publish here too.
    // A signal from outside is the tips' demo phone's, which acts out a drag or lights a hold through it; the app has none.
    val transportSignal = LocalNowPlayingTransportSignal.current ?: remember { NowPlayingTransportSignal() }
    // YOI-70: while the wave bar is dragged (and its seek lands), everything here shows the song at the finger
    val livePositionMs = positionMs

    @Suppress("NAME_SHADOWING")
    val positionMs: () -> Long = remember(transportSignal, livePositionMs) { { transportSignal.shownPositionMs(livePositionMs()) } }
    // Focus v15 (focusink/FocusInkStage): the phone column tells it where the transport sits.
    val focusInkHost = LocalFocusInkHost.current ?: remember { FocusInkHost() }
    val latestStageMode by rememberUpdatedState(stageMode)
    // Read readiness where the pose is consumed. Checking it only in SideEffect let the
    // layout start on the regular spring, then jump back when the first ink frame arrived.
    DisposableEffect(stageProgress, focusInkHost) {
        stageProgress?.immersiveDriver = { if (focusInkHost.drivesFocus) focusInkHost.appPose else null }
        onDispose { stageProgress?.immersiveDriver = null }
    }
    SideEffect {
        focusInkHost.dismissProgress = dismissFraction
        focusInkHost.scrubbing = { transportSignal.scrubbing }
    }
    // The edge dots (EdgeDotBand) keep their short reminder over the v15 pool.
    val focusBandOverlay = remember { FocusBandOverlay() }

    // Action lights (ActionGlow.kt) for the actions decided up here; the
    // controls (heart, rating, play mode, wave bar) fire their own.
    val latestOnSaveNote by rememberUpdatedState(onSaveNote)
    val latestCurrentSongId by rememberUpdatedState(playingState?.songId)
    val latestOnSelectDevice by rememberUpdatedState(onSelectDevice)
    val latestOnApplySearchResult by rememberUpdatedState(onApplyLyricsSearchResult)
    val latestOnRestoreOriginalLyrics by rememberUpdatedState(onRestoreOriginalLyrics)
    val latestOnApplyLyrics by rememberUpdatedState(onApplyLyrics)
    val latestRequestNoteDelete by rememberUpdatedState(requestNoteDelete)
    val glowSaveNote: (NoteSaveRequest) -> Unit = remember(transportSignal) {
        save@{ request ->
            // The note menu's edit saved empty deletes its note, with the same undo as its Delete.
            if (request.editingNoteId != null && request.content.isBlank()) {
                val signal = transportSignal
                signal.glow(
                    ActionGlowKind.NoteDelete,
                    signal.lyricsAreaRoot ?: signal.anchorOf(GlowAnchor.Write),
                    targetY = signal.currentLineRootY ?: Float.NaN,
                )
                latestRequestNoteDelete(request.editingNoteId)
                return@save
            }
            if (shouldGlowNoteSave(request.target?.songId, latestCurrentSongId)) {
                val signal = transportSignal
                val from = signal.anchorOf(GlowAnchor.Write)
                    ?: signal.lyricsAreaRoot?.let { Rect(Offset(it.center.x, it.bottom), 1f) }
                signal.glow(ActionGlowKind.NoteSave, from, targetY = signal.currentLineRootY ?: Float.NaN)
            }
            latestOnSaveNote(request)
        }
    }
    val glowDeleteNote: (String) -> Unit = remember(transportSignal) {
        { id ->
            val signal = transportSignal
            signal.glow(
                ActionGlowKind.NoteDelete,
                signal.lyricsAreaRoot ?: signal.anchorOf(GlowAnchor.Write),
                targetY = signal.currentLineRootY ?: Float.NaN,
            )
            latestRequestNoteDelete(id)
        }
    }
    val glowSelectDevice: (YoinDevice) -> Unit = remember(transportSignal) {
        { device ->
            transportSignal.glow(ActionGlowKind.DeviceHandoff, transportSignal.anchorOf(GlowAnchor.Devices))
            latestOnSelectDevice(device)
        }
    }
    val revealLyrics = remember(transportSignal) {
        { transportSignal.glow(ActionGlowKind.LyricsReveal, null, areaRoot = transportSignal.lyricsAreaRoot) }
    }
    // Applying lyrics (a search result, the editor) is asynchronous and can
    // fail: the reveal waits for the new lines to arrive on this song.
    var lyricsRevealOwedAt by remember { mutableLongStateOf(0L) }
    val glowApplySearchResult: (LyricsSearchResultUi) -> Unit = remember {
        { result ->
            lyricsRevealOwedAt = SystemClock.uptimeMillis()
            latestOnApplySearchResult(result)
        }
    }
    val glowRestoreOriginalLyrics: () -> Unit = remember {
        {
            lyricsRevealOwedAt = SystemClock.uptimeMillis()
            latestOnRestoreOriginalLyrics()
        }
    }
    val glowApplyLyrics: (String) -> Unit = remember {
        { text ->
            lyricsRevealOwedAt = SystemClock.uptimeMillis()
            latestOnApplyLyrics(text)
        }
    }
    val revealSongId = (uiState as? NowPlayingUiState.Playing)?.songId
    val revealLines = (uiState as? NowPlayingUiState.Playing)?.lyrics
    LaunchedEffect(revealSongId) { lyricsRevealOwedAt = 0L }
    LaunchedEffect(revealLines) {
        val owed = lyricsRevealOwedAt
        if (owed == 0L || revealLines.isNullOrEmpty()) return@LaunchedEffect
        lyricsRevealOwedAt = 0L
        if (SystemClock.uptimeMillis() - owed <= LyricsRevealWaitMs) revealLyrics()
    }
    // A translation: the slow sweep while it is fetched; showing or hiding it
    // sends a wave down the page (below).
    val translating = (uiState as? NowPlayingUiState.Playing)?.lyricsActionInFlight == LyricsAction.Translate
    val translationShown = (uiState as? NowPlayingUiState.Playing)?.showLyricsTranslation == true
    // Translation shown / hidden on the same song: a soft pluck that rings
    // while the lines open (or close) down the page. A song change clears
    // translation silently.
    val translationHaptics = rememberYoinHaptics()
    val translationSeen = remember { arrayOf<Any?>(translationShown, revealSongId) }
    LaunchedEffect(translationShown, revealSongId) {
        val (lastShown, lastSong) = translationSeen
        if (revealSongId != null && lastSong == revealSongId && lastShown != translationShown) {
            translationHaptics.performPluck(opening = translationShown)
            // The background answers every show / hide with the same wave.
            transportSignal.glow(
                ActionGlowKind.TranslationWave,
                null,
                value = if (translationShown) 1f else 0f,
                targetY = transportSignal.currentLineRootY ?: Float.NaN,
                areaRoot = transportSignal.lyricsAreaRoot,
            )
        }
        translationSeen[0] = translationShown
        translationSeen[1] = revealSongId
    }
    LaunchedEffect(translating) {
        transportSignal.lyricsWaiting = translating
    }
    // Every user seek (lyric line, note row, wave bar) tells the background
    // first: the player may buffer at the new spot, and that dip is the
    // seek's, not a play/pause (NowPlayingTransportSignal.recordSeek).
    val latestOnSeek by rememberUpdatedState(onSeek)
    val latestOnSeekToMs by rememberUpdatedState(onSeekToMs)
    val seekSettled: (Float) -> Unit = remember(transportSignal) {
        { fraction ->
            transportSignal.recordSeek()
            latestOnSeek(fraction)
        }
    }
    val seekToMsSettled: (Long) -> Unit = remember(transportSignal) {
        { targetMs ->
            transportSignal.recordSeek()
            // A lyric line / note row: a faint band lights at its height.
            transportSignal.recordLineTap()
            latestOnSeekToMs(targetMs)
        }
    }

    // Focus's edge band swells once per lyric line (EdgeDotBand.kt).
    val bandLyrics = playingState?.lyrics
    val latestPositionMs by rememberUpdatedState(positionMs)
    // Focus's colour journey enters from the side the song came from, latched
    // per song: skipDirection is −1 while a skip back's new song composes.
    val journeyFromRight = remember(playingState?.songId) { skipDirection > 0 }
    val bandLine by remember(bandLyrics) {
        derivedStateOf { bandLyrics?.currentLyricLine(latestPositionMs(), showTranslation = false)?.first ?: -1 }
    }
    LaunchedEffect(bandLine) {
        if (bandLine >= 0) transportSignal.lyricLineChanged()
    }

    val twoColumn = presentation.showsPageAtRest
    val restingInk = rememberRestingInkHost(
        coverField = LocalCoverField.current,
        twoColumn = twoColumn,
        // (an older focus field is a room of its own; over Focus's pool the texts take the pool's ink)
        resting = {
            focusInkHost.poolActive || (stageProgress?.immersive ?: if (latestStageMode == NowPlayingStageMode.Immersive) 1f else 0f) < 0.5f
        },
    )

    ReportMotionPressure(
        tag = "now-playing",
        isHighPressure = uiState is NowPlayingUiState.Playing &&
            uiState.isPlaying &&
            hasAudioSpectrum,
    )

    val pendingHandOver = remember { PendingHandOver() }

    ProvideYoinMotionRole(role = YoinMotionRole.Expressive) {
      CompositionLocalProvider(
        LocalNowPlayingTransportSignal provides transportSignal,
        // [focusInk] off: the layouts get no host, so none makes the stage eligible and it stays out.
        LocalFocusInkHost provides focusInkHost.takeIf { focusInk },
        LocalRestingInk provides restingInk,
        LocalNoteDeletion provides noteDeletion,
        LocalNoteMenuSave provides glowSaveNote,
        LocalNoteChecklistToggle provides onToggleNoteChecklist,
      ) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .restingInkBox(restingInk)
                .nowPlayingAuroraBackground(
                    background = background,
                    darkTop = scheme.surfaceContainer,
                    accentColors = listOf(scheme.primary, scheme.secondary, scheme.tertiary),
                    neighbourTop = neighbourTop,
                    neighbourBottom = neighbourBottom,
                    auroraActive = auroraActive,
                    pulseTrigger = pulseTrigger,
                    isPlaying = isPlayingNow,
                    pressActive = transportSignal.playHeld,
                    gatherFocalRoot = { transportSignal.gatherAnchorRoot },
                    burstFocalRoot = null,
                    transportSignal = transportSignal,
                    coverField = LocalCoverField.current,
                    // Focus = the immersive stage (tap the cover); read in draw.
                    focusProgress = { stageProgress?.immersive ?: 0f },
                    // Focus v15 paints the room: the old field steps aside, the dots move above the pool,
                    // and once the pool covers the screen the room underneath isn't drawn at all.
                    focusPoolOwned = { focusInkHost.poolActive },
                    // the dots burst as the stage's band opens (round 7c: they spent their burst unseen)
                    bandBirthAt = { if (focusInkHost.drivesFocus) 0.5f else 0.02f },
                    focusPoolOpaque = {
                        focusInkHost.poolActive && pendingHandOver.playerAlpha >= 1f && focusInkHost.stageProgress >= 0.995f && focusInkHost.dismissProgress() <= 0f &&
                            // (a back preview shows the room round the card)
                            focusBackPreview.progress.value <= 0f
                    },
                    bandOverlay = focusBandOverlay,
                    darkRoom = darkRoom,
                    lightRoom = lightRoom,
                    songProgress = {
                        val d = playingState?.durationMs ?: 0L
                        if (d > 0L) (latestPositionMs().toFloat() / d).coerceIn(0f, 1f) else 0f
                    },
                    journeyFromRight = journeyFromRight,
                    keyHintActive = keyHintActive,
                    // The current lyric line is drawn in primary.
                    lyricColor = scheme.primary,
                    lightsForText = twoColumn,
                )
                // a tap on Focus's lyrics goes to that line (before anything under it sees the tap)
                .focusInkTaps(focusInkHost, seekToMsSettled) { transportSignal.focusCoverRoot }
                // YOI-70: the wave bar drag's return mark (drawn here, over everything, so no row clips it)
                .scrubCancelMark(
                    transportSignal,
                    surface = scheme.inverseSurface.copy(alpha = 0.9f),
                    ink = scheme.inverseOnSurface,
                    hot = scheme.primary,
                    onHot = scheme.onPrimary,
                ),
        ) {
          Box(Modifier.fillMaxSize().backPreviewTransform(focusBackPreview, corner = { ScreenCorners.radius })) {
            pendingHandOver.Drive(
                uiState = uiState,
                // Still rising (or already going down): the player's cover is on its own way over the page then.
                atOnce = animatedVisibilityScope?.transition?.let { it.currentState != it.targetState } == true,
            )
            if (uiState is NowPlayingUiState.Playing) {
              // The stage shrinks in place with the rest on a predictive-back preview.
              Box(
                  Modifier
                      .fillMaxSize()
                      .backPreviewTransform(backPreview)
                      // YOI-47: pulled down, Focus fades with the pull (the app's own cover flies on)
                      .graphicsLayer { alpha = (1f - focusDismissFade(dismissFraction())) * pendingHandOver.playerAlpha }
                      .then(if (focusInkHost.eligible) Modifier.testTag(FocusInkStageTag) else Modifier),
              ) {
                key(focusInkHost) {
                    FocusInkStage(
                        songId = uiState.songId,
                        coverUrl = uiState.coverArtUrl,
                        lyrics = uiState.lyrics,
                        positionMs = latestPositionMs,
                        isPlaying = uiState.isPlaying,
                        dark = roomDark,
                        skipDirection = skipDirection,
                        // the raw request: the app's own immersive progress rides the stage's clock (round 7c)
                        focus = {
                            val p = stageProgress
                            if (p == null) {
                                0f
                            } else if (focusInkHost.drivesFocus) {
                                if (latestStageMode == NowPlayingStageMode.Immersive && p.detail < 0.001f) 1f else 0f
                            } else {
                                p.immersive * (1f - p.detail)
                            }
                        },
                        coverRoot = { transportSignal.focusCoverRoot },
                        host = focusInkHost,
                        transportTap = {
                            transportSignal.lastTap?.let { t ->
                                FocusTransportTap(
                                    t.centerRoot.x,
                                    t.centerRoot.y,
                                    t.uptimeMs,
                                    when (t.kind) {
                                        TransportTapKind.PlayPause -> 0
                                        TransportTapKind.SkipNext -> 1
                                        TransportTapKind.SkipPrevious -> 2
                                    },
                                )
                            }
                        },
                    )
                }
                // the edge dots rise ~.15 s after the water line (focus-entry)
                FocusBandOverlayLayer(focusBandOverlay, active = { focusInkHost.poolActive }, alpha = { focusInkHost.bandIn })
                FocusInkSpine(focusInkHost, uiState, aboutUiState)
                FocusInkAbout(focusInkHost, uiState, aboutUiState)
              }
            }
            when (uiState) {
                is NowPlayingUiState.Idle -> IdleContent()
                // Drawn below, over the player that takes their place.
                is NowPlayingUiState.Launching, is NowPlayingUiState.ConnectError -> Unit
                is NowPlayingUiState.Playing -> Box(
                    Modifier.fillMaxSize().graphicsLayer { alpha = pendingHandOver.playerAlpha },
                ) {
                  PlayingContent(
                    state = uiState,
                    positionMs = positionMs,
                    bufferedMs = bufferedMs,
                    onTogglePlayPause = onTogglePlayPause,
                    onSkipNext = onSkipNext,
                    onSkipPrevious = onSkipPrevious,
                    onSeek = seekSettled,
                    onSeekToMs = seekToMsSettled,
                    lyricsSearchState = lyricsSearchState,
                    onOpenLyricsSearch = onOpenLyricsSearch,
                    onLyricsSearchQueryChange = onLyricsSearchQueryChange,
                    onSearchLyrics = onSearchLyrics,
                    onApplyLyricsSearchResult = glowApplySearchResult,
                    onRestoreOriginalLyrics = glowRestoreOriginalLyrics,
                    onDismissLyricsSearch = onDismissLyricsSearch,
                    onTranslateLyrics = onTranslateLyrics,
                    onApplyLyrics = glowApplyLyrics,
                    onLyricsMessage = onLyricsMessage,
                    onRatingChange = onRatingChange,
                    onRatingClear = onRatingClear,
                    onToggleFavorite = onToggleFavorite,
                    onAddCurrentToLibrary = onAddCurrentToLibrary,
                    onAddCurrentToPlaylist = onAddCurrentToPlaylist,
                    onSkipToQueueItem = onSkipToQueueItem,
                    queueEditor = queueEditor,
                    onSetPlayMode = onSetPlayMode,
                    onAlbumClick = onAlbumClick,
                    onArtistClick = onArtistClick,
                    onPlaylistClick = onPlaylistClick,
                    onBlendClick = onBlendClick,
                    onDismiss = onDismiss,
                    dismissFraction = dismissFraction,
                    aboutUiState = aboutUiState,
                    onRetryFetchSongInfo = onRetryFetchSongInfo,
                    askState = askState,
                    onAboutOpened = onAboutOpened,
                    onAskQuestion = onAskQuestion,
                    onAskBarFocused = onAskBarFocused,
                    onAskBarCollapseRequested = onAskBarCollapseRequested,
                    onDismissAskError = onDismissAskError,
                    stageMode = stageMode,
                    stageProgress = stageProgress,
                    detailPage = detailPage,
                    onStageModeChange = onStageModeChange,
                    onStageBack = onStageBack,
                    onDetailPageChange = onDetailPageChange,
                    notesState = visibleNotes,
                    onSaveNote = glowSaveNote,
                    noteSortMode = noteSortMode,
                    onNoteSortModeChange = { noteSortMode = it },
                    noteDraft = noteDraft,
                    onDeleteNote = glowDeleteNote,
                    devicesState = devicesState,
                    onRefreshDevices = onRefreshDevices,
                    onSelectDevice = glowSelectDevice,
                    sharedTransitionScope = sharedTransitionScope,
                    animatedVisibilityScope = animatedVisibilityScope,
                    backPreview = backPreview,
                    skipDirection = skipDirection,
                    presentation = presentation,
                    enlarged = enlarged,
                    shelf = shelf,
                    onClaimLyricIdleHint = onClaimLyricIdleHint,
                  )
                }
            }
            PendingPages(
                handOver = pendingHandOver,
                uiState = uiState,
                onDismiss = onDismiss,
                onOpenSpotify = onOpenSpotify,
                dismissFraction = dismissFraction,
            )
          }
        }
      }
    }
}

/**
 * Nothing playing. The shell no longer opens the player onto this (it goes to Library instead, owner
 * 2026-12-02); it can still show if playback is cleared while the player is open: the Note page's
 * wave landing as a note, over the line.
 */
@Composable
private fun IdleContent(modifier: Modifier = Modifier) {
    BoxWithConstraints(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        val doodle = doodleSize(maxWidth - 48.dp, maxHeight, reserve = 64.dp)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (doodle != null) {
                NoteEmptyDoodle(NoteDoodle.Stroke, Modifier.size(doodle))
                Spacer(modifier = Modifier.height(16.dp))
            }
            Text(
                text = stringResource(R.string.np_empty_nothing_playing),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * The page a song starts from (still connecting, or that failed) giving way to the player. Both are see-through and
 * both show the cover, so the page goes first and then the player comes: [turn] runs from -1 (the page) to 1 (the
 * player). A player opened on a song that plays is simply there.
 */
@Stable
internal class PendingHandOver {
    private val turn = Animatable(1f)

    /** The last page shown, kept for its way out. */
    var page: NowPlayingUiState? = null

    val playerAlpha: Float get() = turn.value.coerceIn(0f, 1f)
    val pageAlpha: Float get() = (-turn.value).coerceIn(0f, 1f)

    @Composable
    fun Drive(uiState: NowPlayingUiState, atOnce: Boolean) {
        val cut by rememberUpdatedState(atOnce)
        val pending = uiState.isPending
        LaunchedEffect(pending, uiState is NowPlayingUiState.Playing) {
            when {
                pending -> turn.snapTo(-1f)
                uiState !is NowPlayingUiState.Playing || cut -> turn.snapTo(1f)
                // Paced: the player is composed for the first time on these very frames.
                else -> withPacedFrames { turn.animateTo(1f, YoinMotion.handOverSpec(PendingHandOverMs)) }
            }
        }
    }
}

private const val PendingHandOverMs = 180

private val NowPlayingUiState.isPending: Boolean
    get() = this is NowPlayingUiState.Launching || this is NowPlayingUiState.ConnectError

/** The connecting page and the one that says it failed, one after the other; [handOver] takes them out. */
@Composable
private fun PendingPages(
    handOver: PendingHandOver,
    uiState: NowPlayingUiState,
    onDismiss: () -> Unit,
    onOpenSpotify: () -> Unit,
    dismissFraction: () -> Float,
) {
    val pending = uiState.isPending
    if (pending) handOver.page = uiState
    val leaves by remember(handOver) { derivedStateOf { handOver.pageAlpha > 0f } }
    val page = handOver.page
    if (page == null || !(pending || (leaves && uiState is NowPlayingUiState.Playing))) return
    AnimatedContent(
        targetState = page,
        contentKey = { it::class },
        transitionSpec = { YoinMotion.stateSwap(heightAtOnce = true, clip = false) },
        label = "pendingPage",
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = if (pending) 1f else handOver.pageAlpha }
            .leaving(!pending),
    ) { shown ->
        Box(Modifier.fillMaxSize().leaving(transition.targetState == EnterExitState.PostExit)) {
            when (shown) {
                is NowPlayingUiState.Launching -> LaunchingContent(
                    state = shown,
                    onDismiss = onDismiss,
                    dismissFraction = dismissFraction,
                )
                is NowPlayingUiState.ConnectError -> ConnectErrorContent(
                    state = shown,
                    onDismiss = onDismiss,
                    onOpenSpotify = onOpenSpotify,
                    dismissFraction = dismissFraction,
                )
                else -> Unit
            }
        }
    }
}

/**
 * Backend is still negotiating (Spotify App Remote most commonly). Show the
 * track the user tapped as "about to play", but do NOT render a playing
 * state — no progress, no spinning controls. Dismiss collapses Now Playing.
 */
@Composable
private fun LaunchingContent(
    state: NowPlayingUiState.Launching,
    onDismiss: () -> Unit,
    dismissFraction: () -> Float = { 0f },
    modifier: Modifier = Modifier,
) {
    PendingSongContent(
        songTitle = state.songTitle,
        artist = state.artist,
        coverArtUrl = state.coverArtUrl,
        coverMax = 240.dp,
        collapseDescription = stringResource(R.string.np_cd_launching_collapse),
        onDismiss = onDismiss,
        dismissFraction = dismissFraction,
        modifier = modifier,
    ) { _ ->
        // The app's own indicator beside a quiet line (owner 2026-12-02: no stray default progress UI).
        Spacer(modifier = Modifier.height(24.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            YoinLoadingIndicator(size = 28.dp)
            Text(
                text = state.hint.asString(),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Backend refused / lost the connection mid-launch. Show the failing track
 * with the user-facing error message. Shell snackbar also surfaces the
 * actionable recovery (open Settings / install Spotify / reconnect); this
 * screen just tells the user what they were trying to play and why it
 * didn't work.
 */
@Composable
private fun ConnectErrorContent(
    state: NowPlayingUiState.ConnectError,
    onDismiss: () -> Unit,
    onOpenSpotify: () -> Unit = {},
    dismissFraction: () -> Float = { 0f },
    modifier: Modifier = Modifier,
) {
    PendingSongContent(
        songTitle = state.songTitle,
        artist = state.artist,
        coverArtUrl = state.coverArtUrl,
        coverMax = 200.dp,
        collapseDescription = stringResource(R.string.np_cd_connect_error_collapse),
        onDismiss = onDismiss,
        dismissFraction = dismissFraction,
        modifier = modifier,
    ) { sideBySide ->
        Spacer(modifier = Modifier.height(24.dp))
        // A plain line, not alarm red (owner 2026-12-02): the way out is the button under it.
        Text(
            text = state.message.asString(),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = if (sideBySide) TextAlign.Start else TextAlign.Center,
        )
        if (state.opensSpotify) {
            // The way out sits on the page itself: the shell snackbar that also
            // offers it is hidden behind Now Playing and gone after a few seconds.
            Spacer(modifier = Modifier.height(16.dp))
            YoinFilledTonalButton(
                onClick = onOpenSpotify,
                modifier = Modifier
                    .handPointer()
                    .testTag(PendingOpenSpotifyTag),
            ) {
                Text(text = stringResource(R.string.shell_snackbar_open_spotify))
            }
        }
    }
}

/**
 * The page of a song that isn't playing yet (launching, or its connection
 * failed): the back arrow fixed at the top start, tinted like every top bar,
 * then the cover, the title and [details]. A window shorter than
 * [PendingSideBySideMaxHeight] (a phone on its side) sets the cover beside the
 * text; the text scrolls wherever it can't fit, so the error and its recovery
 * button never fall off the screen (review 2026-11-27).
 */
@Composable
private fun PendingSongContent(
    songTitle: String,
    artist: String,
    coverArtUrl: String?,
    coverMax: Dp,
    collapseDescription: String,
    onDismiss: () -> Unit,
    dismissFraction: () -> Float,
    modifier: Modifier = Modifier,
    details: @Composable (sideBySide: Boolean) -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))
            .padding(horizontal = 8.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(TopBarTouchHeight),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onDismiss, modifier = Modifier.handPointer().testTag(PendingBackTag)) {
                Icon(
                    imageVector = YoinSymbols.ChevronDown,
                    contentDescription = collapseDescription,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(28.dp)
                        .graphicsLayer { rotationZ = 180f * dismissFraction() },
                )
            }
        }
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        ) {
            val sideBySide = maxHeight < PendingSideBySideMaxHeight && maxWidth > maxHeight
            val frameHeight = maxHeight
            val scroll = rememberScrollState()
            val cover: @Composable (Dp) -> Unit = { side ->
                Box(
                    modifier = Modifier
                        .size(side)
                        .clip(YoinArtworkShapes.NowPlayingCover)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                    contentAlignment = Alignment.Center,
                ) {
                    if (coverArtUrl != null) {
                        AsyncImage(
                            model = coverArtUrl,
                            contentDescription = songTitle,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        // No cover yet: the album mark, as the artwork's fallback, not a blank tile.
                        Icon(
                            imageVector = YoinSymbols.Album,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier.size(side * 0.28f),
                        )
                    }
                }
            }
            val titleBlock: @Composable (TextAlign) -> Unit = { align ->
                Text(
                    text = songTitle,
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = align,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = artist,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = align,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (sideBySide) {
                // The cover fills the height it has (less a little air), beside the text.
                val side = minOf(coverMax, maxHeight - 16.dp, maxWidth * 0.4f).coerceAtLeast(0.dp)
                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(32.dp, Alignment.CenterHorizontally),
                ) {
                    cover(side)
                    Column(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .widthIn(max = PendingTextMaxWidth)
                            .fillMaxHeight()
                            .verticalScroll(scroll),
                    ) {
                        Column(
                            modifier = Modifier.heightIn(min = frameHeight),
                            verticalArrangement = Arrangement.Center,
                        ) {
                            titleBlock(TextAlign.Start)
                            details(true)
                        }
                    }
                }
            } else {
                val side = minOf(coverMax, maxWidth, maxHeight * 0.45f).coerceAtLeast(0.dp)
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(scroll),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = frameHeight)
                            .padding(vertical = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        cover(side)
                        Spacer(modifier = Modifier.height(28.dp))
                        titleBlock(TextAlign.Center)
                        details(false)
                    }
                }
            }
        }
    }
}

/** Below this the launching / error page sets the cover beside the text. */
private val PendingSideBySideMaxHeight = 480.dp
private val PendingTextMaxWidth = 420.dp
internal const val PendingBackTag = "pendingBack"
internal const val PendingOpenSpotifyTag = "pendingOpenSpotify"

private data class NowPlayingPlaybackActions(
    val onTogglePlayPause: () -> Unit,
    val onSkipNext: () -> Unit,
    val onSkipPrevious: () -> Unit,
    val onSeek: (Float) -> Unit,
    val onSetPlayMode: (PlayMode) -> Unit,
)

private data class NowPlayingLyricsActions(
    val onSeekToMs: (Long) -> Unit,
    val onOpenLyricsSearch: () -> Unit,
    val onLyricsSearchQueryChange: (String) -> Unit,
    val onSearchLyrics: (String) -> Unit,
    val onApplyLyricsSearchResult: (LyricsSearchResultUi) -> Unit,
    val onRestoreOriginalLyrics: () -> Unit,
    val onDismissLyricsSearch: () -> Unit,
    val onTranslateLyrics: () -> Unit,
    val onApplyLyrics: (String) -> Unit,
)

private data class NowPlayingNavigationActions(
    val onAlbumClick: (String) -> Unit,
    val onArtistClick: (String) -> Unit,
    val onPlaylistClick: (String) -> Unit,
    val onBlendClick: ((String) -> Unit)? = null,
)

@OptIn(ExperimentalSharedTransitionApi::class)
/**
 * Render-target dispatch for the playing state. The presentation (orthogonal
 * to [NowPlayingStageMode]) selects WHICH body draws: the single column
 * ([CompactPlayingContent]: phone, enlarged phone) or the
 * two-column player ([TwoColumnPlayingContent]: DualPane, a landscape
 * handset, Tabletop); the stage state machine is untouched.
 */
@Composable
private fun PlayingContent(
    state: NowPlayingUiState.Playing,
    // 4Hz playhead readers — threaded down untouched; only leaves invoke them.
    positionMs: () -> Long,
    bufferedMs: () -> Long,
    // Predictive-back collapse preview: the STAGE (cover / tabs / lyrics) recedes to
    // this scale while the top bar, controls, title/artist and pills stay fixed as a
    // stable frame. 1f = inert.
    // Back-preview scale, read in the draw phase only (a gesture frame must
    // not recompose the player).
    backPreview: StageBackPreview = StageBackPreview.Rest,
    // +1 = forward skip (next / auto-advance), −1 = back — forwarded to the
    // single-column body for its directional cover ride-in.
    skipDirection: Int = 1,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSeek: (Float) -> Unit,
    onSeekToMs: (Long) -> Unit = {},
    lyricsSearchState: LyricsSearchState = LyricsSearchState(),
    onOpenLyricsSearch: () -> Unit = {},
    onLyricsSearchQueryChange: (String) -> Unit = {},
    onSearchLyrics: (String) -> Unit = {},
    onApplyLyricsSearchResult: (LyricsSearchResultUi) -> Unit = {},
    onRestoreOriginalLyrics: () -> Unit = {},
    onDismissLyricsSearch: () -> Unit = {},
    onTranslateLyrics: () -> Unit = {},
    onApplyLyrics: (String) -> Unit = {},
    onLyricsMessage: (String) -> Unit = {},
    onRatingChange: (Float) -> Unit,
    // The rating dragged onto the clear button under the bar (back to not rated, RatingClearSlot),
    // with the stored score it had (null: none stored yet) for the snackbar's Undo.
    onRatingClear: (was: Float?) -> Unit = {},
    onToggleFavorite: () -> Unit,
    onAddCurrentToLibrary: () -> Unit = {},
    onAddCurrentToPlaylist: () -> Unit,
    onSkipToQueueItem: (QueueRow) -> Unit,
    queueEditor: QueueEditActions = QueueEditActions.None,
    onSetPlayMode: (PlayMode) -> Unit = {},
    onAlbumClick: (String) -> Unit = {},
    onArtistClick: (String) -> Unit = {},
    onPlaylistClick: (String) -> Unit = {},
    onBlendClick: ((String) -> Unit)? = null,
    onDismiss: () -> Unit = {},
    dismissFraction: () -> Float = { 0f },
    aboutUiState: AboutUiState = AboutUiState.Idle,
    onRetryFetchSongInfo: () -> Unit = {},
    askState: AskBarState = AskBarState.Idle,
    onAboutOpened: () -> Unit = {},
    onAskQuestion: (String, AskContext) -> Unit = { _, _ -> },
    onAskBarFocused: () -> Unit = {},
    onAskBarCollapseRequested: () -> Unit = {},
    onDismissAskError: () -> Unit = {},
    stageMode: NowPlayingStageMode = NowPlayingStageMode.Compact,
    stageProgress: NowPlayingStageProgress? = null,
    detailPage: NowPlayingDetailPage = NowPlayingDetailPage.Lyrics,
    onStageModeChange: (NowPlayingStageMode) -> Unit = {},
    onStageBack: () -> Boolean = { false },
    onDetailPageChange: (NowPlayingDetailPage) -> Unit = {},
    notesState: List<SongNote> = emptyList(),
    onSaveNote: (NoteSaveRequest) -> Unit = {},
    noteSortMode: NoteSortMode = NoteSortMode.Timeline,
    onNoteSortModeChange: (NoteSortMode) -> Unit = {},
    noteDraft: NoteDraftState,
    onDeleteNote: (String) -> Unit = {},
    devicesState: DevicesSheetState = DevicesSheetState(),
    onRefreshDevices: () -> Unit = {},
    onSelectDevice: (YoinDevice) -> Unit = {},
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    presentation: NowPlayingPresentation = NowPlayingPresentation.Phone,
    enlarged: NowPlayingEnlargedSpec? = null,
    shelf: NowPlayingShelf? = null,
    onClaimLyricIdleHint: () -> Boolean = { false },
    modifier: Modifier = Modifier,
) {
    // Entering focus answers with a confirm tick (owner 2026-11-04), however
    // it was entered (the cover, the docked cover in the top bar).
    val focusHaptics = rememberYoinHaptics()
    val lastStageMode = remember { arrayOf(stageMode) }
    LaunchedEffect(stageMode) {
        if (stageMode == NowPlayingStageMode.Immersive && lastStageMode[0] != NowPlayingStageMode.Immersive) {
            focusHaptics.performConfirm()
        }
        lastStageMode[0] = stageMode
    }
    // Animate posture/size swaps (fold ↔ unfold, enter/leave tabletop). Official
    // adaptive guidance: a posture change is just a state change — animate it with
    // AnimatedContent (fade + slight scale, spring). Deliberately NO shared elements
    // / lookahead here: a posture change is the most lookahead-hostile moment (the
    // hinge resizes the window mid-measure) and that path crashes the shell
    // ButtonGroup on a real foldable. A plain fade+scale needs no lookahead pass.
    AnimatedContent(
        // The host resolved the frame (NowPlayingPresentation): the two-column
        // player where the window/pane is Wide AND tall, or short (a phone on
        // its side), and on the hinge; everything else — phone, enlarged
        // phone — is the single column.
        targetState = when (presentation) {
            // A short window is the same two-column body as the tall one (dense), so a resize
            // across 480dp keeps its state instead of swapping bodies.
            NowPlayingPresentation.DualPane,
            NowPlayingPresentation.Landscape,
            -> NowPlayingPresentation.DualPane
            NowPlayingPresentation.Tabletop -> presentation
            NowPlayingPresentation.Phone,
            NowPlayingPresentation.Enlarged,
            -> NowPlayingPresentation.Phone
        },
        transitionSpec = {
            // Expressive (overshooting) spring on the scale so the posture swap
            // bounces; a 0.88 start/target gives the spring real travel. Fades stay
            // on the fast non-bouncy effects spec so opacity resolves before the
            // spring settles (bounce lands on an opaque surface, not mid-fade).
            // Still NO shared elements / lookahead — safe on the foldable hinge.
            (
                YoinMotion.fadeIn(role = YoinMotionRole.Standard, speed = YoinMotionSpeed.Fast) +
                    YoinMotion.scaleIn(role = YoinMotionRole.Expressive, initialScale = 0.88f)
            ).togetherWith(
                YoinMotion.fadeOut(role = YoinMotionRole.Standard, speed = YoinMotionSpeed.Fast) +
                    YoinMotion.scaleOut(role = YoinMotionRole.Expressive, targetScale = 0.88f),
                // Both bodies fill the window, so the container takes its new size at once. Animated, it was
                // for a while taller than a window just turned and hung centred out of it; a density change
                // on the way (a fold) left the reported places there, and Focus's lyrics off the screen.
            ) using null
        },
        label = "nowPlayingPosture",
    ) { body ->
    // During rotation both layouts can be composed at the new size. The departing
    // portrait layout must not dismiss Focus or overwrite the new column's bounds.
    if (stageMode == NowPlayingStageMode.Immersive && transition.targetState != EnterExitState.Visible) {
        return@AnimatedContent
    }
    // Posture swaps animate with no finger down — vote High for their
    // duration or the fold/unfold spring paces at ARR-Normal (60Hz).
    val posturing = transition.currentState != transition.targetState
    when (body) {
        // The two-column player (DualPane, a short landscape window, the hinge): one body, three
        // arrangements of the same pieces (TwoColumnForm).
        NowPlayingPresentation.DualPane,
        NowPlayingPresentation.Landscape,
        NowPlayingPresentation.Tabletop,
        -> TwoColumnPlayingContent(
            form = when {
                body == NowPlayingPresentation.Tabletop -> TwoColumnForm.Hinge
                presentation == NowPlayingPresentation.Landscape -> TwoColumnForm.Dense
                else -> TwoColumnForm.Wide
            },
            state = state,
            skipDirection = skipDirection,
            backPreview = backPreview,
            positionMs = positionMs,
            bufferedMs = bufferedMs,
            onTogglePlayPause = onTogglePlayPause,
            onSkipNext = onSkipNext,
            onSkipPrevious = onSkipPrevious,
            onSeek = onSeek,
            onSeekToMs = onSeekToMs,
            lyricsSearchState = lyricsSearchState,
            onOpenLyricsSearch = onOpenLyricsSearch,
            onLyricsSearchQueryChange = onLyricsSearchQueryChange,
            onSearchLyrics = onSearchLyrics,
            onApplyLyricsSearchResult = onApplyLyricsSearchResult,
            onRestoreOriginalLyrics = onRestoreOriginalLyrics,
            onDismissLyricsSearch = onDismissLyricsSearch,
            onTranslateLyrics = onTranslateLyrics,
            onApplyLyrics = onApplyLyrics,
            onLyricsMessage = onLyricsMessage,
            onRatingChange = onRatingChange,
            onRatingClear = onRatingClear,
            onToggleFavorite = onToggleFavorite,
            onAddCurrentToLibrary = onAddCurrentToLibrary,
            onAddCurrentToPlaylist = onAddCurrentToPlaylist,
            onSkipToQueueItem = onSkipToQueueItem,
            queueEditor = queueEditor,
            onSetPlayMode = onSetPlayMode,
            onAlbumClick = onAlbumClick,
            onArtistClick = onArtistClick,
            onPlaylistClick = onPlaylistClick,
            onBlendClick = onBlendClick,
            onDismiss = onDismiss,
            dismissFraction = dismissFraction,
            aboutUiState = aboutUiState,
            onRetryFetchSongInfo = onRetryFetchSongInfo,
            askState = askState,
            onAboutOpened = onAboutOpened,
            onAskQuestion = onAskQuestion,
            onAskBarFocused = onAskBarFocused,
            onAskBarCollapseRequested = onAskBarCollapseRequested,
            onDismissAskError = onDismissAskError,
            stageMode = stageMode,
            stageProgress = stageProgress,
            detailPage = detailPage,
            onStageModeChange = onStageModeChange,
            onStageBack = onStageBack,
            onDetailPageChange = onDetailPageChange,
            notesState = notesState,
            onSaveNote = onSaveNote,
            noteSortMode = noteSortMode,
            onNoteSortModeChange = onNoteSortModeChange,
            noteDraft = noteDraft,
            onDeleteNote = onDeleteNote,
            devicesState = devicesState,
            onRefreshDevices = onRefreshDevices,
            onSelectDevice = onSelectDevice,
            sharedTransitionScope = sharedTransitionScope,
            animatedVisibilityScope = animatedVisibilityScope,
            shelfActions = shelf,
            modifier = modifier.voteHighFrameRate(posturing),
        )
        NowPlayingPresentation.Phone,
        NowPlayingPresentation.Enlarged,
        -> CompactPlayingContent(
            state = state,
            positionMs = positionMs,
            bufferedMs = bufferedMs,
            backPreview = backPreview,
            skipDirection = skipDirection,
            onTogglePlayPause = onTogglePlayPause,
            onSkipNext = onSkipNext,
            onSkipPrevious = onSkipPrevious,
            onSeek = onSeek,
            onSeekToMs = onSeekToMs,
            lyricsSearchState = lyricsSearchState,
            onOpenLyricsSearch = onOpenLyricsSearch,
            onLyricsSearchQueryChange = onLyricsSearchQueryChange,
            onSearchLyrics = onSearchLyrics,
            onApplyLyricsSearchResult = onApplyLyricsSearchResult,
            onRestoreOriginalLyrics = onRestoreOriginalLyrics,
            onDismissLyricsSearch = onDismissLyricsSearch,
            onTranslateLyrics = onTranslateLyrics,
            onApplyLyrics = onApplyLyrics,
            onLyricsMessage = onLyricsMessage,
            onRatingChange = onRatingChange,
            onRatingClear = onRatingClear,
            onToggleFavorite = onToggleFavorite,
            onAddCurrentToLibrary = onAddCurrentToLibrary,
            onAddCurrentToPlaylist = onAddCurrentToPlaylist,
            onSkipToQueueItem = onSkipToQueueItem,
            queueEditor = queueEditor,
            onSetPlayMode = onSetPlayMode,
            onAlbumClick = onAlbumClick,
            onArtistClick = onArtistClick,
            onPlaylistClick = onPlaylistClick,
            onBlendClick = onBlendClick,
            onDismiss = onDismiss,
            dismissFraction = dismissFraction,
            aboutUiState = aboutUiState,
            onRetryFetchSongInfo = onRetryFetchSongInfo,
            askState = askState,
            onAboutOpened = onAboutOpened,
            onAskQuestion = onAskQuestion,
            onAskBarFocused = onAskBarFocused,
            onAskBarCollapseRequested = onAskBarCollapseRequested,
            onDismissAskError = onDismissAskError,
            stageMode = stageMode,
            stageProgress = stageProgress,
            detailPage = detailPage,
            onStageModeChange = onStageModeChange,
            onStageBack = onStageBack,
            onDetailPageChange = onDetailPageChange,
            notesState = notesState,
            onSaveNote = onSaveNote,
            noteSortMode = noteSortMode,
            onNoteSortModeChange = onNoteSortModeChange,
            noteDraft = noteDraft,
            onDeleteNote = onDeleteNote,
            devicesState = devicesState,
            onRefreshDevices = onRefreshDevices,
            onSelectDevice = onSelectDevice,
            sharedTransitionScope = sharedTransitionScope,
            animatedVisibilityScope = animatedVisibilityScope,
            enlarged = if (presentation == NowPlayingPresentation.Enlarged) enlarged else null,
            onClaimLyricIdleHint = onClaimLyricIdleHint,
            modifier = modifier.voteHighFrameRate(posturing),
        )
    }
    }
}

/** System bars around the single column, with a floor under the pills ([stageColumnBottomInset]). */
@Composable
private fun stageColumnInsets(): PaddingValues {
    val bars = WindowInsets.systemBars.asPaddingValues()
    val direction = LocalLayoutDirection.current
    return PaddingValues(
        start = bars.calculateStartPadding(direction),
        top = bars.calculateTopPadding(),
        end = bars.calculateEndPadding(direction),
        bottom = stageColumnBottomInset(bars.calculateBottomPadding()),
    )
}

/**
 * The single-column player — phones, outer foldable screens, narrow split-screen,
 * and, with [enlarged], the enlarged phone of a Medium window (断点交接 §3.4). Short
 * windows fold the lyric window to one tappable line (§3.1).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CompactPlayingContent(
    state: NowPlayingUiState.Playing,
    // 4Hz playhead readers; invoked only by TickingPlaybackControls / lyrics leaves.
    positionMs: () -> Long,
    bufferedMs: () -> Long,
    // Predictive-back collapse preview: the STAGE recedes to this scale; the
    // controls, title/artist and pills stay fixed. 1f = inert.
    // Back-preview scale, read in the draw phase only (a gesture frame must
    // not recompose the player).
    backPreview: StageBackPreview = StageBackPreview.Rest,
    // +1 = forward skip (next / auto-advance), −1 = back — the cover ride-in's
    // travel direction on track change.
    skipDirection: Int = 1,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSeek: (Float) -> Unit,
    onSeekToMs: (Long) -> Unit = {},
    lyricsSearchState: LyricsSearchState = LyricsSearchState(),
    onOpenLyricsSearch: () -> Unit = {},
    onLyricsSearchQueryChange: (String) -> Unit = {},
    onSearchLyrics: (String) -> Unit = {},
    onApplyLyricsSearchResult: (LyricsSearchResultUi) -> Unit = {},
    onRestoreOriginalLyrics: () -> Unit = {},
    onDismissLyricsSearch: () -> Unit = {},
    onTranslateLyrics: () -> Unit = {},
    onApplyLyrics: (String) -> Unit = {},
    onLyricsMessage: (String) -> Unit = {},
    onRatingChange: (Float) -> Unit,
    // The rating dragged onto the clear button under the bar (back to not rated, RatingClearSlot),
    // with the stored score it had (null: none stored yet) for the snackbar's Undo.
    onRatingClear: (was: Float?) -> Unit = {},
    onToggleFavorite: () -> Unit,
    onAddCurrentToLibrary: () -> Unit = {},
    onAddCurrentToPlaylist: () -> Unit,
    onSkipToQueueItem: (QueueRow) -> Unit,
    queueEditor: QueueEditActions = QueueEditActions.None,
    onSetPlayMode: (PlayMode) -> Unit = {},
    onAlbumClick: (String) -> Unit = {},
    onArtistClick: (String) -> Unit = {},
    onPlaylistClick: (String) -> Unit = {},
    onBlendClick: ((String) -> Unit)? = null,
    onDismiss: () -> Unit = {},
    dismissFraction: () -> Float = { 0f },
    aboutUiState: AboutUiState = AboutUiState.Idle,
    onRetryFetchSongInfo: () -> Unit = {},
    askState: AskBarState = AskBarState.Idle,
    onAboutOpened: () -> Unit = {},
    onAskQuestion: (String, AskContext) -> Unit = { _, _ -> },
    onAskBarFocused: () -> Unit = {},
    onAskBarCollapseRequested: () -> Unit = {},
    onDismissAskError: () -> Unit = {},
    stageMode: NowPlayingStageMode = NowPlayingStageMode.Compact,
    stageProgress: NowPlayingStageProgress? = null,
    detailPage: NowPlayingDetailPage = NowPlayingDetailPage.Lyrics,
    onStageModeChange: (NowPlayingStageMode) -> Unit = {},
    onStageBack: () -> Boolean = { false },
    onDetailPageChange: (NowPlayingDetailPage) -> Unit = {},
    notesState: List<SongNote> = emptyList(),
    onSaveNote: (NoteSaveRequest) -> Unit = {},
    noteSortMode: NoteSortMode = NoteSortMode.Timeline,
    onNoteSortModeChange: (NoteSortMode) -> Unit = {},
    noteDraft: NoteDraftState,
    onDeleteNote: (String) -> Unit = {},
    devicesState: DevicesSheetState = DevicesSheetState(),
    onRefreshDevices: () -> Unit = {},
    onSelectDevice: (YoinDevice) -> Unit = {},
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    // Medium's "enlarged phone" (断点交接 §3.4): the same column, centred and
    // scaled up. Null = a phone.
    enlarged: NowPlayingEnlargedSpec? = null,
    // Claims today's single "tap to expand" hint (once a day, §3.1).
    onClaimLyricIdleHint: () -> Boolean = { false },
    modifier: Modifier = Modifier,
) {
    val lyricsSearchBarState = rememberContainedSearchBarState()
    val motionProfile = LocalMotionProfile.current
    val heroStretchSpec = if (motionProfile == MotionProfile.Full) {
        YoinMotion.slowSpatialSpec<Float>(role = YoinMotionRole.Expressive)
    } else {
        YoinMotion.fastSpatialSpec<Float>(role = YoinMotionRole.Expressive)
    }

    val queueSheet = rememberNowPlayingQueueSheet()
    var showDevicesSheet by remember(state.songId) { mutableStateOf(false) }
    // The Note page's write bar; the Write pill asks it for the keyboard.
    val noteBar = rememberNoteWriteBarState(noteDraft)
    ExpirePendingNoteWrite(noteBar)
    val playInteractionSource = rememberNowPlayingButtonGroupInteractionSource()
    val nextInteractionSource = rememberNowPlayingButtonGroupInteractionSource()
    val playPressed by playInteractionSource.collectIsPressedAsState()
    val nextPressed by nextInteractionSource.collectIsPressedAsState()
    val transportPressed = playPressed || nextPressed
    val playbackActions = NowPlayingPlaybackActions(
        onTogglePlayPause = onTogglePlayPause,
        onSkipNext = onSkipNext,
        onSkipPrevious = onSkipPrevious,
        onSeek = onSeek,
        onSetPlayMode = onSetPlayMode,
    )
    val lyricsActions = NowPlayingLyricsActions(
        onSeekToMs = onSeekToMs,
        onOpenLyricsSearch = onOpenLyricsSearch,
        onLyricsSearchQueryChange = onLyricsSearchQueryChange,
        onSearchLyrics = onSearchLyrics,
        onApplyLyricsSearchResult = onApplyLyricsSearchResult,
        onRestoreOriginalLyrics = onRestoreOriginalLyrics,
        onDismissLyricsSearch = onDismissLyricsSearch,
        onTranslateLyrics = onTranslateLyrics,
        onApplyLyrics = onApplyLyrics,
    )
    val navigationActions = NowPlayingNavigationActions(
        onAlbumClick = onAlbumClick,
        onArtistClick = onArtistClick,
        onPlaylistClick = onPlaylistClick,
        onBlendClick = onBlendClick,
    )

    val resolvedStageProgress = stageProgress ?: rememberNowPlayingStageProgress(stageMode)
    // The reshape (Compact ⇄ Expanded) runs on `detail`, one value a frame. It is read at LAYOUT and DRAW only
    // (the `() ->` lengths and layers below): read here, every frame of the spring recomposed this whole page
    // first, half of what made the lyrics' expansion late (YOI-160). What the composition does need from it
    // (which pages are mounted, which tabs show) flips at a threshold, through derivedStateOf.
    val detailNow: () -> Float = { resolvedStageProgress.detail }
    val compactNow: () -> Float = { resolvedStageProgress.compact }
    val detailBegun by remember(resolvedStageProgress) {
        derivedStateOf { resolvedStageProgress.detail > HiddenLayerVisibilityThreshold }
    }
    // The same for Focus: read at layout and draw, never here (the ink stage moves it on every frame).
    val immersiveNow: () -> Float = { resolvedStageProgress.immersive }
    // Stage reshapes (Compact ⇄ Expanded) settle after the finger lifts —
    // vote High while any stage value is moving.
    val stageMoving by remember(resolvedStageProgress) {
        derivedStateOf { resolvedStageProgress.isMoving }
    }
    // The transport row under the expanded page is 0 dp tall and alpha 0: its
    // wave and glide stop until the stage starts to collapse (flips only at
    // the reshape's ends, not per frame).
    val stageControlsLive by remember(resolvedStageProgress) {
        derivedStateOf { resolvedStageProgress.compact > HiddenLayerVisibilityThreshold }
    }

    val titleStretchScale by animateFloatAsState(
        targetValue = when {
            motionProfile == MotionProfile.AdaptiveReduced && transportPressed -> 1.02f
            motionProfile == MotionProfile.AdaptiveReduced && state.isPlaying -> 1.01f
            motionProfile == MotionProfile.AdaptiveReduced -> 0.99f
            transportPressed -> 1.05f
            state.isPlaying -> 1.03f
            else -> 0.97f
        },
        animationSpec = heroStretchSpec,
        label = "titleStretch",
    )
    val artistStretchScale by animateFloatAsState(
        targetValue = when {
            motionProfile == MotionProfile.AdaptiveReduced && transportPressed -> 1.015f
            motionProfile == MotionProfile.AdaptiveReduced && state.isPlaying -> 1.008f
            motionProfile == MotionProfile.AdaptiveReduced -> 0.992f
            transportPressed -> 1.04f
            state.isPlaying -> 1.02f
            else -> 0.98f
        },
        animationSpec = heroStretchSpec,
        label = "artistStretch",
    )
    val titleRouteInteraction = state.albumId?.let { albumId ->
        rememberNowPlayingRouteInteraction(
            onNavigate = { navigationActions.onAlbumClick(albumId) },
        )
    }
    val artistRouteInteraction = state.artistId?.let { artistId ->
        rememberNowPlayingRouteInteraction(
            onNavigate = { navigationActions.onArtistClick(artistId) },
        )
    }
    var lyricsAutoScroll by remember(state.songId) { mutableStateOf(true) }
    var lyricsRecenterTick by remember(state.songId) { mutableIntStateOf(0) }
    val hasSyncedLyrics = remember(state.lyrics) { state.lyrics.any { it.startMs != null } }
    var showApplyDialog by remember(state.songId) { mutableStateOf(false) }
    val pagerState = rememberPagerState(
        initialPage = detailPage.ordinal,
        pageCount = { 3 },
    )
    val pagerScope = rememberCoroutineScope()
    // ONE driver per direction (see SyncDetailPageWithPager).
    SyncDetailPageWithPager(
        pagerState = pagerState,
        detailPage = detailPage,
        onDetailPageChange = onDetailPageChange,
        onAboutOpened = onAboutOpened,
    )
    // The bottom accessory strip mirrors the detail pager one-way. It must
    // NOT share pagerState: a PagerState supports a single attached pager,
    // and a second attachment steals the remeasurement slot, freezing the
    // first pager's drag handling entirely.
    val accessoryPagerState = rememberPagerState(
        initialPage = detailPage.ordinal,
        pageCount = { 3 },
    )
    LaunchedEffect(pagerState, accessoryPagerState) {
        snapshotFlow { pagerState.currentPage + pagerState.currentPageOffsetFraction }
            .collect { position ->
                val page = position.roundToInt()
                    .coerceIn(0, NowPlayingDetailPage.entries.lastIndex)
                accessoryPagerState.scrollToPage(
                    page = page,
                    pageOffsetFraction = (position - page).coerceIn(-0.5f, 0.5f),
                )
            }
    }

    // Auto-immersive (断点交接 §3.2): playing + Lyrics + synced lyrics +
    // LyricToolsIdleMs without a touch → ONLY the four lyric tools step away.
    // A touch, a manual lyrics scroll (recenter lit), a pause or select mode
    // brings them straight back.
    val lyricToolsIdle = rememberLyricToolsIdleState()
    // Focus at ease (owner 2026-11-05, layout v4): FocusIdleMs without a touch
    // while the lyrics play, both transport rows and the progress bar fade
    // together and the lyrics run on into their place; the first touch only
    // brings them back.
    val focusIdle = rememberLyricToolsIdleState()
    val lyricsSelection = rememberLyricsSelectionState(state.songId, state.lyrics)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .voteHighFrameRate(stageMoving)
            // Focus at ease: the first tap anywhere only brings the controls back.
            .focusIdleWakeGuard(focusIdle, stageMode == NowPlayingStageMode.Immersive)
            .lyricToolsTouchTracker(lyricToolsIdle)
            .lyricToolsTouchTracker(focusIdle, wakeOnTapOnly = true)
            .padding(stageColumnInsets()),
    ) {
        val horizontalPadding = YoinTokens.NowPlaying.COLUMN_PADDING.dp
        // The enlarged column only where its cover is bigger than the phone
        // column's (layout v4: widening a window never shrinks the cover).
        val column = enlarged?.takeIf { spec ->
            val specMetrics = rememberStageColumnMetrics(
                minOf(maxWidth, spec.columnWidth + horizontalPadding * 2),
                spec.controlSize,
            )
            remember(maxWidth, maxHeight, specMetrics, spec) {
                enlargedColumnWins(maxWidth, maxHeight, specMetrics, spec)
            }
        }
        // Enlarged phone: the column is centred at its own width; every width
        // below reads stageWidth. A phone keeps reading maxWidth, unchanged.
        val stageMaxWidth = column?.let { minOf(maxWidth, it.columnWidth + horizontalPadding * 2) } ?: maxWidth
        val ratingColumn = column?.ratingColumn ?: YoinTokens.NowPlaying.PHONE_RATING_COLUMN.dp
        val stageControlSize = column?.controlSize ?: YoinTokens.NowPlaying.CONTROL_SIZE.dp
        // Height budget (adaptive-principles §6, NowPlayingBudget.kt): measured
        // content + compressible gaps. Short windows spend the air under the
        // cover first, then the upper gaps, then fold the lyrics to ONE
        // tappable line (the 16:9 gate, §3.1), and only then shrink the cover.
        val lastLyricFrame = remember { arrayOfNulls<LyricFrame>(1) }
        val firstMetrics = rememberStageColumnMetrics(stageMaxWidth, stageControlSize)
        val linePresence = rememberFocusLyricsLaid(state.songId, hasSyncedLyrics, state.lyricsLoading)
        val lyricsLaid = if (maxWidth > maxHeight) linePresence else 1f
        val firstBudget = remember(maxWidth, maxHeight, firstMetrics, column) {
            resolveStageColumnBudget(maxWidth, maxHeight, firstMetrics, column, lastLyricFrame[0], true)
        }
        // A height-bound enlarged cover pulls the stage in with it, which can
        // move the time labels under the wave: measure again at that width.
        val metrics = rememberStageColumnMetrics(firstBudget.stageWidth, stageControlSize)
        val lyricBudget = if (metrics == firstMetrics) {
            firstBudget
        } else {
            remember(maxWidth, maxHeight, metrics, column) {
                resolveStageColumnBudget(maxWidth, maxHeight, metrics, column, lastLyricFrame[0], true)
            }
        }
        val noLyricBudget = remember(maxWidth, maxHeight, metrics, column) {
            resolveStageColumnBudget(maxWidth, maxHeight, metrics, column, lastLyricFrame[0], false)
        }
        val budget = blendStageColumnBudget(noLyricBudget, lyricBudget, lyricsLaid)
        SideEffect { lastLyricFrame[0] = budget.rest.lyricFrame }
        val restPose = budget.rest
        // Focus (tap the cover) exists wherever there is a cover; without one
        // a stale Immersive drops back to Compact.
        val focusOffered = budget.focusOffered
        val focusPose = budget.focus ?: restPose
        LaunchedEffect(focusOffered, stageMode) {
            if (!focusOffered && stageMode == NowPlayingStageMode.Immersive) {
                onStageModeChange(NowPlayingStageMode.Compact)
            }
        }
        val lyricOneLine = restPose.lyricFrame == LyricFrame.OneLine
        // Height alone decides (owner 2026-11-27): a short window (the one-line path) carries the tabs at
        // the top bar's end, at rest and expanded; everywhere else, the enlarged phone included, the
        // expanded page keeps the big tab row.
        val tabsInTopBar = nowPlayingTabsInTopBar(lyricOneLine)
        val expandedTabRow = if (tabsInTopBar) 0.dp else ExpandedTabRowHeight
        val expandedTabGap = if (tabsInTopBar) 0.dp else ExpandedTabGap
        // In focus the lyric slot keeps its list where four lines still fit
        // (tablet portrait), else it cross-fades to the one-line preview.
        val focusKeepsList = focusPose.lyricFrame == LyricFrame.List
        // A short resting window can still offer the list in focus: the
        // one-line row hands over to the list as the cover focuses.
        val focusOpensList = lyricOneLine && focusKeepsList
        // Focus v15 (FocusInkStage) wherever the column offers focus: phones, the enlarged column (tablets
        // in portrait, near-square windows) and short windows alike — the stage lays out its own cover and
        // lyrics (FocusInkUniforms.focusStageGeometry), so the lyrics always get their room.
        val focusInkHost = LocalFocusInkHost.current
        val focusInkEligible = focusInkHost != null && focusOffered
        // Where the ink lyrics run: the focus column's text column (static per window, so the
        // stage never re-lays its lines mid-transition), lined up with the app's own list.
        // (the lyric layout's, also while the composition shifts: a moving column would re-lay the lines)
        val inkPadding = if (maxHeight > maxWidth && maxWidth < FocusSpineMinWindow.dp) {
            (horizontalPadding - 6.dp).coerceAtLeast(0.dp)
        } else {
            horizontalPadding
        }
        // (near square, a height-bound column is a phone's or less beside the big ink cover: a long line has
        // no room for its rows under it. The lines take the window's width there, their type stays)
        val inkSqueezed = maxWidth >= FocusSpineMinWindow.dp && maxHeight < maxWidth * InkNearSquare &&
            lyricBudget.focusStageWidth < stageMaxWidth
        val inkStageWidth = if (inkSqueezed) maxWidth else lyricBudget.focusStageWidth
        val inkColumnLeft = ((maxWidth - inkStageWidth) / 2 + inkPadding).value
        val inkColumnWidth = (inkStageWidth - inkPadding * 2).value
        val inkTypeColumn = if (inkSqueezed) (lyricBudget.focusStageWidth - inkPadding * 2).value else Float.NaN
        // Said, never taken back on leaving: the layout that takes over says its own. Between the two the
        // stage must stay composed, or it restarts at rest and replays its entry over the turned window.
        SideEffect {
            if (focusInkHost != null) {
                focusInkHost.eligible = focusInkEligible
                focusInkHost.twoColumn = false
                focusInkHost.soloCover = null
                focusInkHost.columnShown = 1f
                focusInkHost.portraitInsetFraction = if (maxHeight > maxWidth) focusPortraitInset(linePresence) else 0f
                focusInkHost.lyricsLaid = lyricsLaid
                val c = focusInkHost.lyricColumn
                if (c.first != inkColumnLeft || c.second != inkColumnWidth) {
                    focusInkHost.lyricColumn = inkColumnLeft to inkColumnWidth
                }
                if (!focusInkHost.lyricTypeColumn.equals(inkTypeColumn)) focusInkHost.lyricTypeColumn = inkTypeColumn
            }
        }
        val stageWidth = budget.stageWidth
        // Focus narrows the column to the cover, centred: the cover keeps the
        // same margin left, top and right, and everything under it lines up
        // with its edges (owner 2026-11-04).
        val focusStageWidth = budget.focusStageWidth
        val liveStageWidth: () -> Dp = { resolvedStageProgress.stageDp(stageWidth, focusStageWidth, stageWidth) }
        val windowWidth = maxWidth
        val stageOffsetX: () -> Dp = { (windowWidth - liveStageWidth()) / 2 }
        // Where the ink lyrics leave the narrow column for the window's width, the title leaves with them:
        // one left edge in focus, and room for the whole title. The controls stay under the cover.
        val heroSpread: () -> Dp = {
            if (inkSqueezed) {
                focusHeroSpread(
                    restOffset = (windowWidth - stageWidth) / 2,
                    offset = stageOffsetX(),
                    focus = resolvedStageProgress.immersive * (1f - resolvedStageProgress.detail),
                )
            } else {
                0.dp
            }
        }
        // Short-window focus (owner 2026-11-05, prototype v3): the transport
        // folds to one row and keeps the full width with the title; only the
        // lyrics narrow to the centred cover, their dotted lines running on
        // under the transport (drawn over them) before they fade.
        // (derived: 0 all through a reshape from rest, so it recomposes nothing there)
        val compactFocusProgress by remember(resolvedStageProgress, budget.compactFocus, lyricsLaid) {
            derivedStateOf {
                if (budget.compactFocus) {
                    (resolvedStageProgress.immersive * (1f - resolvedStageProgress.detail) * lyricsLaid).coerceIn(0f, 1f)
                } else {
                    0f
                }
            }
        }
        val focusIdleEligible = stageMode == NowPlayingStageMode.Immersive && (focusKeepsList || !hasSyncedLyrics) &&
            state.isPlaying && !lyricsSelection.active
        val focusEntryIdle = rememberFocusEntryIdle(stageMode == NowPlayingStageMode.Immersive, FocusIdleMs, FocusEnterIdleMs)
        LyricToolsIdleEffect(focusIdle, focusIdleEligible, FocusIdleMs, focusEntryIdle)
        // Focus's ink lyrics cover the app's own: a tap that just missed a key went through to those and swapped
        // Focus for the lyrics page.
        val underInkLyrics = stageMode == NowPlayingStageMode.Immersive && hasSyncedLyrics && focusInkHost?.drivesFocus == true
        SideEffect { focusInkHost?.onLyricTap = { focusIdle.onPassingTap(FocusLyricTapIdleMs.toFloat() / FocusIdleMs) } }
        val focusIdleProgress by animateFloatAsState(
            targetValue = if (focusIdleEligible && focusIdle.idle) 1f else 0f,
            animationSpec = YoinMotion.slowSpatialSpec(role = YoinMotionRole.Standard),
            label = "npFocusIdle",
        )
        // Capped by the focus itself: leaving focus at ease, the run-on
        // unwinds on the focus's own clock, as one move with the cover and the
        // transport, instead of trailing it on the slower idle clock.
        val focusIdleShown by remember(resolvedStageProgress) {
            derivedStateOf {
                (focusIdleAmount(focusIdleProgress, resolvedStageProgress.immersive) * (1f - resolvedStageProgress.detail))
                    .coerceIn(0f, 1f)
            }
        }
        // Focus v15: the ink lyrics stay clear of the transport while it shows (Rebecca's review, YOI-31)
        // Portrait keeps its cover at the top. Only the empty lyric space becomes About. (Read here, for the
        // effect to run again as it moves: with lyrics there is nothing to read.)
        val aboutNow = if (maxHeight > maxWidth && !hasSyncedLyrics) focusIdleShown * (1f - linePresence) else 0f
        SideEffect {
            focusInkHost?.liveControlsShown = { 1f - focusIdleShown }
            focusInkHost?.aboutShown = aboutNow
        }
        val focusLyricInset = budget.focusLyricInset * compactFocusProgress
        // Awake, the lyrics fade out just above the transport; at ease it
        // fades and the lyrics run on through its whole slot to the title,
        // which stays put (layout v4).
        // (all three at layout and draw: the way in and out of Focus moves them on every frame)
        val focusLyricOverflow: () -> Dp = { focusPose.controls * focusIdleShown }
        val focusDensity = LocalDensity.current
        val focusLyricOverflowPx: () -> Int = { with(focusDensity) { focusLyricOverflow().roundToPx() } }
        // Awake, the lyrics are clear well above the transport's first row; at
        // ease only the run-on's last stretch fades, over the title.
        val focusShown by remember(resolvedStageProgress) {
            derivedStateOf { (resolvedStageProgress.immersive * (1f - resolvedStageProgress.detail)).coerceIn(0f, 1f) }
        }
        val focusLyricFadePx: () -> Float = {
            val shown = if (focusKeepsList) focusShown else 0f
            val awake = with(focusDensity) { FocusLyricsEndFade.toPx() } * shown
            awake + (focusLyricOverflowPx() * RunOnFadeShareAtEase - awake) * focusIdleShown
        }
        // Focus v15: the chrome that steps away for focus (top bar, rating, pills) follows the stage's own
        // progress too, so it stays away until the stage has run home (no pop-in over a full-bleed cover).
        val chromeFocus: () -> Float = {
            // focus-entry: the chrome goes by the script's .30 s and comes back only as the stage leaves
            maxOf(resolvedStageProgress.immersive * (1f - resolvedStageProgress.detail), focusInkHost?.entryChrome ?: 0f)
        }
        val inkArmed = focusInkHost?.armed == true
        // Focus is the shared stage's Immersive, offered where the budget says the cover grows
        // (focusOffered); elsewhere the cover is a plain image. There is no private short-window
        // focus any more (owner 2026-11-27): the short window's focus is the budget's compactFocus.
        val coverRowHeight: () -> Dp = { resolvedStageProgress.stageDp(restPose.cover, focusPose.cover, 0.dp) }
        val topBarHeight: () -> Dp = {
            resolvedStageProgress.stageDp(restPose.topBar, focusPose.topBar, ExpandedTopBarHeight)
        }
        val tabHeight: () -> Dp = { resolvedStageProgress.stageDp(restPose.tabs, focusPose.tabs, expandedTabRow) }
        val tabSpacerHeight: () -> Dp = { resolvedStageProgress.stageDp(restPose.tabGap, focusPose.tabGap, expandedTabGap) }
        val ratingRetreat: () -> Float = { maxOf(resolvedStageProgress.immersive, resolvedStageProgress.detail) }
        val ratingGap: () -> Dp = { lerpDp(YoinTokens.NowPlaying.RATING_GAP.dp, 0.dp, ratingRetreat()) }
        // A height-capped cover (Fold outer, 16:9) leaves a band between it and the
        // rating bar: the spine (书脊, NowPlayingSpine) reads the song there, one
        // fact at a time — the cached About credits and, on Subsonic, the
        // server's facts (owner 2026-10-30 / 2026-11-03).
        val spineBand = spineBand(stageWidth - horizontalPadding * 2 - ratingColumn - restPose.cover)
        val showSpine = spineBand >= SpineMinWidth
        val ratingSlotWidth: () -> Dp = { lerpDp(ratingColumn, 0.dp, ratingRetreat()) }
        // Focus: the bar and the heart go whole, over the edge of their closing slot. The lyrics page keeps its cut.
        val ratingLeavesWhole: () -> Float = { ratingWhole(resolvedStageProgress.immersive, resolvedStageProgress.detail) }
        val ratingDots: () -> Float = { if (inkArmed) chromeFocus() else immersiveNow() }
        val lyricsPageSelected = detailPage == NowPlayingDetailPage.Lyrics
        val portraitSingEnabled = LocalNowPlayingSing.current?.isEnabled == true
        // A back gesture's preview (and its cancel) is not idle time: the system gesture sends the player no
        // touches, so the count ran on under the finger and the tools vanished mid-preview, gone after a cancel
        // until the next tap (YOI-65). While the stage gesture drives, the tools stay; a fresh count starts after.
        val idleEligible = lyricToolsIdleEligible(
            isPlaying = state.isPlaying,
            hasSyncedLyrics = hasSyncedLyrics,
            autoScroll = lyricsAutoScroll,
            lyricsPageSelected = lyricsPageSelected,
            toolsOnScreen = stageMode == NowPlayingStageMode.Expanded,
            selectingLines = lyricsSelection.active,
            singEnabled = portraitSingEnabled,
        ) && !resolvedStageProgress.isGestureDriving
        LyricToolsIdleEffect(lyricToolsIdle, idleEligible)
        // A finger resting on the resting page is about to open it: the expanded page is composed under the still
        // finger (fully transparent), not in the first frames of the reshape, which it held up for two or three.
        val stagePress = remember(resolvedStageProgress) { StagePressAhead() }
        LaunchedEffect(stagePress) { stagePress.run() }
        // Once the expanded Lyrics pane leaves composition (back to Compact/Focus, or
        // paged away to Note where HorizontalPager discards page 0's LazyListState),
        // restore auto-scroll so re-entering expanded Lyrics lands on the playing line
        // instead of stalling at item 0.
        val expandedMounted = stageMode == NowPlayingStageMode.Expanded || detailBegun || stagePress.ahead
        LaunchedEffect(expandedMounted) {
            if (!expandedMounted) lyricsAutoScroll = true
        }
        // The expanded pages and tools BESIDE the one opening wait until it has landed: composed with it,
        // they doubled the opening's first frame, for something no one can see yet. A swipe brings them at once.
        var stageLanded by remember(resolvedStageProgress) { mutableStateOf(false) }
        LaunchedEffect(resolvedStageProgress, expandedMounted) {
            if (expandedMounted) {
                snapshotFlow { resolvedStageProgress.detail >= 1f && !resolvedStageProgress.isMoving }.first { it }
            }
            stageLanded = expandedMounted
        }
        LaunchedEffect(pagerState.settledPage) {
            if (pagerState.settledPage == NowPlayingDetailPage.Note.ordinal) lyricsAutoScroll = true
        }
        // Select mode lives on the expanded Lyrics page; leaving it leaves the mode.
        LyricsSelectionHost(
            state = state,
            selection = lyricsSelection,
            lyricsPageOnScreen = stageMode == NowPlayingStageMode.Expanded &&
                pagerState.targetPage == NowPlayingDetailPage.Lyrics.ordinal,
            onMessage = onLyricsMessage,
        )
        val lyricToolsAlpha by rememberLyricToolsAlpha(lyricToolsIdle, label = "lyricToolsAlpha")
        // Bottom tools (and the page's Share beside them) collapse their slot
        // when they step away (idle): the title sinks to where the tools'
        // bottom edge was and the lyrics grow into the space. Every column
        // keeps them at the bottom now — the fat one's tabs went up to the
        // top bar, not its tools (option B).
        val toolsSlotCollapsesWhenIdle = stageMode == NowPlayingStageMode.Expanded && lyricsPageSelected
        val accessoryToolsCollapsed = stageMode == NowPlayingStageMode.Expanded && lyricsPageSelected &&
            lyricToolsIdle.idle
        // The Expanded page's accessory (lyric tools / Ask / Note) animates
        // between its own heights; at rest the slot is the budget's pill slot.
        // Keyboard up over the expanded Note page: the title steps aside (into
        // the top bar), so the write bar sits right on the keyboard.
        val noteOwnsBottom = noteComposerOwnsBottom(stageMode, detailPage, isImeUp())
        val noteHeroYield by animateFloatAsState(
            targetValue = if (noteOwnsBottom) 1f else 0f,
            animationSpec = YoinMotion.defaultSpatialSpec(role = YoinMotionRole.Expressive),
            label = "noteHeroYield",
        )
        val noteTitleAway by remember { derivedStateOf { noteHeroYield > 0f } }
        val expandedAccessoryTargetHeight = when {
            detailPage == NowPlayingDetailPage.About && askState is AskBarState.Focused -> 276.dp
            // The write bar: its capsule at rest (= the slot), its card's own
            // height while writing.
            detailPage == NowPlayingDetailPage.Note ->
                noteBar.height(LocalDensity.current) + NoteWriteBarDefaults.TopGap
            accessoryToolsCollapsed -> 0.dp
            else -> ExpandedAccessoryHeight
        }
        val expandedAccessoryHeight by animateDpAsState(
            targetValue = expandedAccessoryTargetHeight,
            animationSpec = YoinMotion.defaultSpatialSpec(role = YoinMotionRole.Expressive),
            label = "nowPlayingBottomAccessoryHeight",
        )
        val bottomAccessoryHeight: () -> Dp = {
            resolvedStageProgress.stageDp(restPose.accessory, focusPose.accessory, expandedAccessoryHeight)
        }
        val controlsHeight: () -> Dp = { resolvedStageProgress.stageDp(restPose.controls, focusPose.controls, 0.dp) }
        val coverSpacerHeight: () -> Dp = {
            resolvedStageProgress.stageDp(restPose.coverGap, focusPose.coverGap, ExpandedCoverGap)
        }
        // The title keeps its resting slot in Expanded — unless the Note
        // composer owns the bottom edge (keyboard up).
        val expandedHeroHeight: () -> Dp = { lerpDp(restPose.hero, 0.dp, noteHeroYield.coerceIn(0f, 1f)) }
        // The short arrangement keeps the title row exactly as the focus has it.
        val heroHeight: () -> Dp = { resolvedStageProgress.stageDp(restPose.hero, focusPose.hero, expandedHeroHeight()) }
        // Add back the space the surrounding slots will release at Expanded.
        // Round each slot separately, exactly as their layout modifiers do, so
        // the lazy list receives identical pixel constraints on every frame.
        // Less the run-on the pager already measures (runOnBelow).
        val stageDensity = LocalDensity.current
        // The part of that growth released ABOVE the lyric window (top bar,
        // cover row, gaps, tab row): the window's top rises by this much, its
        // bottom drops by the rest. The lyric seat reads the final top from it.
        val lyricsViewportGrowthAbovePx: () -> Int = {
            with(stageDensity) {
                topBarHeight().roundToPx() - ExpandedTopBarHeight.roundToPx() +
                    coverRowHeight().roundToPx() +
                    coverSpacerHeight().roundToPx() - ExpandedCoverGap.roundToPx() +
                    tabHeight().roundToPx() - expandedTabRow.roundToPx() +
                    tabSpacerHeight().roundToPx() - expandedTabGap.roundToPx()
            }
        }
        val lyricsViewportGrowthPx: () -> Int = {
            with(stageDensity) {
                lyricsViewportGrowthAbovePx() + controlsHeight().roundToPx() +
                    heroHeight().roundToPx() - expandedHeroHeight().roundToPx() +
                    bottomAccessoryHeight().roundToPx() - expandedAccessoryHeight.roundToPx() -
                    focusLyricOverflowPx()
            }
        }
        val viewportGrowthNow by rememberUpdatedState(lyricsViewportGrowthPx)
        // The small list moves with the reshape where it is the resting page (not under the one-line row, nor
        // the list only focus opens, which keeps its own place).
        val listReshape = remember(resolvedStageProgress, stagePress) {
            LyricsWindowReshape(
                active = {
                    (resolvedStageProgress.detail > 0f || stagePress.ahead) && resolvedStageProgress.immersive == 0f
                },
                growthPx = { viewportGrowthNow() },
            )
        }.takeIf { !lyricOneLine }
        val noteFocusReached by remember(resolvedStageProgress) {
            derivedStateOf { resolvedStageProgress.detail >= NoteWriteFocusStageProgress }
        }
        val lyricTools: @Composable (iconSize: Dp) -> Unit = { iconSize ->
            LyricsTools(
                state = state,
                selection = lyricsSelection,
                searchBarState = lyricsSearchBarState,
                canRecenter = !lyricsAutoScroll && hasSyncedLyrics,
                onSearchClick = lyricsActions.onOpenLyricsSearch,
                onTranslateClick = lyricsActions.onTranslateLyrics,
                onRecenterClick = {
                    lyricsAutoScroll = true
                    lyricsRecenterTick += 1
                },
                onEditLyricsClick = { showApplyDialog = true },
                onMessage = onLyricsMessage,
                // Select mode lives on the expanded page.
                onBeforeSelect = {
                    if (stageMode != NowPlayingStageMode.Expanded) {
                        onStageModeChange(NowPlayingStageMode.Expanded)
                    }
                },
                iconSize = iconSize,
                idle = lyricToolsIdle,
            )
        }

        val tabsSelected = NowPlayingDetailPage.entries[pagerState.targetPage]
        val onSelectTab: (NowPlayingDetailPage) -> Unit = { page ->
            pagerScope.launch { pagerState.settleToPage(page.ordinal) }
        }
        // The top bar's tabs (short windows). They ride in and out with the docked cover; caught mid-collapse
        // (the stage already at rest) a tap opens the page it names, and the one line under the cover is the
        // lyrics, so Lyrics reads as the chosen one until the page has expanded.
        val pastHalfway by remember(resolvedStageProgress) { derivedStateOf { resolvedStageProgress.detail > 0.5f } }
        val topBarTabsSelected = if (stageMode == NowPlayingStageMode.Expanded || pastHalfway) {
            tabsSelected
        } else {
            NowPlayingDetailPage.Lyrics
        }
        val onSelectTopBarTab: (NowPlayingDetailPage) -> Unit = { page ->
            if (stageMode == NowPlayingStageMode.Expanded) {
                onSelectTab(page)
            } else {
                onDetailPageChange(page)
                onStageModeChange(NowPlayingStageMode.Expanded)
            }
        }
        val pageShare = rememberPageShares(state, aboutUiState, notesState)

        Column(
            modifier = Modifier
                .fillMaxHeight()
                .liveWidth(liveStageWidth)
                .align(Alignment.TopCenter),
            horizontalAlignment = Alignment.Start,
            verticalArrangement = Arrangement.Top,
        ) {
            StageTopBar(
                state = state,
                stageMode = stageMode,
                detailProgress = detailNow,
                dismissFraction = dismissFraction,
                onBack = {
                    when (stageMode) {
                        NowPlayingStageMode.Expanded -> if (!onStageBack()) {
                            onDismiss()
                        }
                        NowPlayingStageMode.Compact,
                        NowPlayingStageMode.Immersive,
                        -> onDismiss()
                    }
                },
                // YOI-62: the docked cover is part of the back button (it no longer enters Focus); the
                // arrow shows the back preview's turn.
                arrowPreview = { backPreview.collapseArrow.value },
                onAlbumClick = navigationActions.onAlbumClick,
                onArtistClick = navigationActions.onArtistClick,
                onPlaylistClick = navigationActions.onPlaylistClick,
                onBlendClick = navigationActions.onBlendClick,
                endTabs = if (tabsInTopBar) {
                    {
                        CompactTextTabs(
                            selected = topBarTabsSelected,
                            onSelect = onSelectTopBarTab,
                        )
                    }
                } else {
                    null
                },
                // Clean focus: the bar steps up and away; its slot keeps only
                // a little air above the grown cover (owner 2026-11-03). The
                // row keeps its touch height and the slot clips it.
                height = { maxOf(topBarHeight(), TopBarTouchHeight) },
                // Writing with the keyboard up: the title that stepped aside
                // reads here, beside the docked cover.
                trackTitleFraction = if (noteOwnsBottom || noteTitleAway) {
                    { noteHeroYield }
                } else {
                    null
                },
                modifier = Modifier
                    .liveHeight(topBarHeight)
                    .clipToBounds()
                    .wrapContentHeight(Alignment.Bottom, unbounded = true)
                    .padding(horizontal = horizontalPadding)
                    .focusRetreat(chromeFocus),
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    // Collapse-preview recede of the whole stage below the top bar.
                    .backPreviewTransform(backPreview),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        // Idle tools collapse their slot and the title sinks onto
                        // it: the first tap where title + tools stood only wakes
                        // the tools (never the title's album route).
                        .lyricToolsWakeGuard(
                            state = lyricToolsIdle,
                            enabled = toolsSlotCollapsesWhenIdle,
                            band = restPose.hero + ExpandedAccessoryHeight,
                        ),
                    horizontalAlignment = Alignment.Start,
                ) {
                    StageHeightSlot(
                        height = coverRowHeight,
                        alpha = compactNow,
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = horizontalPadding),
                            verticalAlignment = Alignment.Top,
                        ) {
                            // On the tip page's phone the cover dips under the demo touch.
                            val demo = LocalDemoTargets.current
                            val coverClickSource = remember(demo) { demo?.pressSource("cover") ?: MutableInteractionSource() }
                            val coverMenu = rememberCoverMenuState()
                            // YOI-47: in Focus a double tap on the cover likes the song (a single tap exits)
                            val focusLike = rememberFocusLike(state, onToggleFavorite, focusInkHost)
                            // Always a square: size by the slot HEIGHT (AlbumCover adds
                            // aspectRatio(1f)) instead of weighting the WIDTH. On wide
                            // viewports a width-weighted box exceeded the height-capped
                            // slot, so ContentScale.Crop cut the square art top/bottom.
                            // The weighted wrapper keeps the rating slot's position.
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                                // Focus centres the cover in its column.
                                contentAlignment = remember(resolvedStageProgress) {
                                    // (asked at placement, so the way there only places the cover again)
                                    Alignment { size, space, direction ->
                                        BiasAlignment(
                                            horizontalBias = -1f + resolvedStageProgress.immersive,
                                            verticalBias = -1f,
                                        ).align(size, space, direction)
                                    }
                                },
                            ) {
                                if (showSpine) {
                                    NowPlayingSpine(
                                        items = rememberNowPlayingSpineItems(state, aboutUiState),
                                        songKey = state.songId,
                                        length = restPose.cover,
                                        thickness = spineBand,
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .width(spineBand)
                                            .height(restPose.cover)
                                            .graphicsLayer { alpha = 1f - ratingRetreat() },
                                    )
                                }
                                val coverTap = stageCoverTap(stageMode, focusOffered)
                                // Under its flight the cover is not drawn: it keeps its size instead of
                                // shrinking with the row on every frame.
                                Box(
                                    Modifier.fillMaxHeight().holdHeight {
                                        resolvedStageProgress.detail.let { it > HiddenLayerVisibilityThreshold && it < 1f } &&
                                            resolvedStageProgress.immersive == 0f
                                    },
                                ) {
                                    AlbumCover(
                                        songId = state.songId,
                                        coverArtUrl = state.coverArtUrl,
                                        revealDirection = skipDirection,
                                        sharedTransitionScope = sharedTransitionScope,
                                        animatedVisibilityScope = animatedVisibilityScope,
                                        sharedTransitionEnabled = !detailBegun,
                                        interactionSource = coverClickSource,
                                        menu = coverMenu,
                                        modifier = Modifier
                                            .fillMaxHeight()
                                            .graphicsLayer {
                                                // Binary gate only: the CoverTransitionOverlay proxy carries
                                                // the morph, and the parent slot already fades with
                                                // `compact` — a fractional alpha here double-fades. The
                                                // COMPOSED flag, so it flips in the frame the proxy mounts.
                                                val detail = detailNow()
                                                alpha = if (detailBegun) {
                                                    0f
                                                } else {
                                                    // Focus v15 draws its own full-bleed cover over this one's place.
                                                    1f - (focusInkHost?.coverOwned ?: 0f)
                                                }
                                                translationY = -36.dp.toPx() * detail
                                                val coverScale = 1f - 0.08f * detail
                                                scaleX = coverScale
                                                scaleY = coverScale
                                                transformOrigin = TransformOrigin(0.5f, 0f)
                                            }
                                            // Tap = focus the artwork, only where it visibly
                                            // grows; long-press = the song menu, always.
                                            .nowPlayingCoverGestures(
                                                interactionSource = coverClickSource,
                                                menu = coverMenu,
                                                onClickLabel = when (coverTap) {
                                                    StageCoverTap.LeaveFocus -> stringResource(R.string.np_cd_show_lyrics_rating)
                                                    StageCoverTap.Collapse -> stringResource(R.string.np_cd_stage_back_now_playing)
                                                    StageCoverTap.EnterFocus, null -> stringResource(R.string.np_cd_focus_artwork)
                                                },
                                                onClick = when (coverTap) {
                                                    null -> null
                                                    StageCoverTap.LeaveFocus -> {
                                                        { onStageModeChange(NowPlayingStageMode.Compact) }
                                                    }
                                                    StageCoverTap.EnterFocus -> {
                                                        {
                                                            onDetailPageChange(NowPlayingDetailPage.Lyrics)
                                                            onStageModeChange(NowPlayingStageMode.Immersive)
                                                        }
                                                    }
                                                    // YOI-62: never Focus from the expanded page — back, like the docked cover.
                                                    StageCoverTap.Collapse -> {
                                                        { if (!onStageBack()) onStageModeChange(NowPlayingStageMode.Compact) }
                                                    }
                                                },
                                                onDoubleClick = focusLike.takeIf { stageMode == NowPlayingStageMode.Immersive },
                                                likeLabel = stringResource(R.string.np_focus_like),
                                            )
                                            .reportFocusCover()
                                            .demoTarget("cover")
                                            .testTag(StageCoverTag),
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.liveWidth(ratingGap))

                            Box(
                                modifier = Modifier
                                    .liveWidth(ratingSlotWidth)
                                    .fillMaxHeight()
                                    .clipSlot(ratingColumn, whole = ratingLeavesWhole, gone = { dotsGone(ratingDots()) }),
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier
                                        .width(ratingColumn)
                                        .fillMaxHeight()
                                        .graphicsLayer {
                                            // Focus breaks it into dots instead (below).
                                            alpha = (1f - detailNow()).coerceIn(0f, 1f)
                                            translationX = ratingShift(
                                                focus = resolvedStageProgress.immersive,
                                                page = resolvedStageProgress.detail,
                                                margin = horizontalPadding.toPx(),
                                                column = ratingColumn.toPx(),
                                                slide = 72.dp.toPx(),
                                            )
                                        }
                                        .dotDissolve(ratingDots)
                                        .retreatInput(chromeFocus),
                                ) {
                                    val portraitSing = LocalNowPlayingSing.current
                                    val portraitLyricsSingVisible = !lyricsSelection.active &&
                                        detailPage == NowPlayingDetailPage.Lyrics &&
                                        stageMode == NowPlayingStageMode.Expanded
                                    val showPortraitSingInRating = portraitSing?.isActive == true && !portraitLyricsSingVisible
                                    val showPortraitSingInFavorite = portraitSing?.isEnabled == true && !portraitLyricsSingVisible
                                    // Hold the bar: the heart turns into the clear button (RatingClearSlot).
                                    val ratingClear = remember(state.songId) { RatingClearTarget() }
                                    SingAwareRatingBarSlot(
                                        showSing = showPortraitSingInRating,
                                        sing = portraitSing,
                                        ratingFraction = ((state.rating ?: 0f) / 10f).coerceIn(0f, 1f),
                                        orientation = Orientation.Vertical,
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        if (state.temporary != null) {
                                            LockedRatingBar(Modifier.fillMaxSize())
                                        } else {
                                            NowPlayingRatingBar(
                                                songId = state.songId,
                                                rating = state.rating,
                                                onRatingCommit = onRatingChange,
                                                clear = ratingClear,
                                                onRatingClear = onRatingClear,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                        }
                                    }

                                    Spacer(modifier = Modifier.height(YoinTokens.NowPlaying.RATING_TO_HEART_GAP.dp))

                                    RatingClearSlot(target = ratingClear, starred = state.isStarred) {
                                    SingAwareFavoriteSlot(
                                        showSing = showPortraitSingInFavorite,
                                        sing = portraitSing,
                                        isStarred = state.isStarred,
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            if (state.temporary != null) {
                                                KeepInLibraryButton()
                                            } else if (state.serviceFeatures.supportsFavorites) {
                                                FavoriteButton(
                                                    isStarred = state.isStarred,
                                                    quietFlips = state.favoriteQuietFlips,
                                                    actionLabel = stringResource(
                                                        if (state.isStarred) {
                                                            state.serviceFeatures.removeLabel
                                                        } else {
                                                            state.serviceFeatures.saveLabel
                                                        },
                                                    ),
                                                    onClick = onToggleFavorite,
                                                    onLongClick = onAddCurrentToPlaylist,
                                                    modifier = Modifier.demoTarget("heart"),
                                                )
                                            }
                                            if (Capability.LIBRARY_ADD in state.serviceFeatures.capabilities) {
                                                NowPlayingLibraryButton(
                                                    membership = state.libraryMembership,
                                                    isWorking = state.libraryActionInFlight,
                                                    onClick = onAddCurrentToLibrary,
                                                )
                                            }
                                        }
                                    }
                                    }

                                    // Room for the heart's tap-bounce (scales to
                                    // 1.25×) so its overflow isn't cut by the
                                    // rating slot's clipToBounds at this edge.
                                    Spacer(modifier = Modifier.height(6.dp))
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.liveHeight(coverSpacerHeight))

                    StageTabs(
                        selected = tabsSelected,
                        detailProgress = detailNow,
                        height = tabHeight,
                        onSelect = onSelectTab,
                        // 16:9: the row folds away at rest; expanded, the tabs ride the top bar.
                        textOnly = lyricOneLine,
                        expandedInTopBar = tabsInTopBar,
                        modifier = Modifier
                            .padding(horizontal = horizontalPadding)
                            .dotDissolve(immersiveNow),
                    )

                    Spacer(modifier = Modifier.liveHeight(tabSpacerHeight))

                    val pagerClickSource = remember { MutableInteractionSource() }
                    // Select mode: picked lines' containers reach into the page
                    // margin, so the swipe fade steps aside (and the swipe with it).
                    val pagerEdgeFade = if (lyricsSelection.active) 0.dp else horizontalPadding
                    // The lyrics lead when their page is current and visible:
                    // the expanded page, or the small window at rest (not the
                    // one-line row). In focus the cover leads, list or not: a
                    // song change flows in from the tapped side (owner 2026-11-03).
                    val lyricsLead = detailPage == NowPlayingDetailPage.Lyrics &&
                        (
                            stageMode == NowPlayingStageMode.Expanded ||
                                !lyricOneLine && stageMode != NowPlayingStageMode.Immersive
                            )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .stagePressAhead(stagePress, enabled = stageMode == NowPlayingStageMode.Compact)
                            .runOnBelow(focusLyricOverflowPx)
                            .reportLyricsSurface(
                                primary = lyricsLead,
                                landingFromTop = if (stageMode == NowPlayingStageMode.Expanded) {
                                    LyricsPageLandingFromTop
                                } else {
                                    LyricsWindowLandingFromTop
                                },
                                clipLight = false,
                            )
                            .edgeFade(start = pagerEdgeFade, end = pagerEdgeFade)
                            .fadeBottom(focusLyricFadePx),
                    ) {
                        HorizontalPager(
                            state = pagerState,
                            beyondViewportPageCount = 1,
                            // The one-line row is not a pager page: swipe only
                            // once the lyric page has expanded.
                            // (Focus v15 lines its ink lyrics up with this page's top.)
                            userScrollEnabled = stageMode != NowPlayingStageMode.Immersive &&
                                !(lyricOneLine && stageMode == NowPlayingStageMode.Compact) &&
                                !lyricsSelection.active,
                            modifier = Modifier
                                .fillMaxSize()
                                .onGloballyPositioned { c -> focusInkHost?.lyricsTop = c.positionInRoot().y },
                        ) { page ->
                            val pageModifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = horizontalPadding)
                            // Off screen (and no swipe on the way): nothing here is seen, so the reshape
                            // neither mounts it nor lays it out again on every frame.
                            val offScreen: () -> Boolean = {
                                page != pagerState.currentPage && page != pagerState.targetPage &&
                                    !pagerState.isScrollInProgress
                            }
                            val offScreenNow by rememberUpdatedState(offScreen)
                            val expandedPageShown by remember(page) { derivedStateOf { stageLanded || !offScreenNow() } }
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .tapWithoutConsumingDrag(
                                        enabled = stageMode != NowPlayingStageMode.Expanded && !underInkLyrics,
                                    ) {
                                        onStageModeChange(NowPlayingStageMode.Expanded)
                                    },
                            ) {
                                Box(Modifier.fillMaxSize().holdHeight { resolvedStageProgress.detail > 0f && offScreen() }) {
                                    CompactDetailPage(
                                        page = NowPlayingDetailPage.entries[page],
                                        // Short-window focus: the lyrics line up with the cover.
                                        // A list shown only in focus keeps the focus's width
                                        // all the way (it fades with the focus instead): a
                                        // width that eases re-wraps the lines mid-exit, which
                                        // read as a one-frame jump (QA 2026-11-05).
                                        pageInset = if (focusOpensList) budget.focusLyricInset else focusLyricInset,
                                        // The run-on under the transport: looser dots
                                        // while it shows (owner 2026-11-05).
                                        listCoveredPx = focusLyricOverflowPx,
                                        listCoveredShown = { 1f - focusIdleShown },
                                        state = state,
                                        positionMs = positionMs,
                                        aboutUiState = aboutUiState,
                                        notes = notesState,
                                        immersiveProgress = if (focusKeepsList) NoFocus else immersiveNow,
                                        onRetryFetchSongInfo = onRetryFetchSongInfo,
                                        onWriteNote = {
                                            noteBar.requestWriting()
                                            onDetailPageChange(NowPlayingDetailPage.Note)
                                            onStageModeChange(NowPlayingStageMode.Expanded)
                                        },
                                        listFocus = if (focusKeepsList) {
                                            { resolvedStageProgress.immersive }
                                        } else {
                                            { 0f }
                                        },
                                        // Shown only in focus (one resting line): it
                                        // opens pinned, so it never glides up a line
                                        // as the anchor would move mid-focus.
                                        listAnchorFocus = if (focusOpensList) {
                                            { 1f }
                                        } else if (focusKeepsList) {
                                            { resolvedStageProgress.immersive }
                                        } else {
                                            { 0f }
                                        },
                                        // Focus prints the lines a size up, in proportion
                                        // with the title and transport (owner 2026-11-04).
                                        // The focus-only list holds the focus size, as it
                                        // holds the width: a shrinking font re-wraps the
                                        // lines mid-exit (QA 2026-11-05).
                                        lyricScale = if (focusOpensList) {
                                            FocusLyricScale
                                        } else if (inkArmed) {
                                            // the ink lyrics take over: the app's list leaves at its rest size
                                            // (round 7c: scaling while it faded read as jitter)
                                            1f
                                        } else if (focusKeepsList) {
                                            1f + (FocusLyricScale - 1f) * immersiveNow()
                                        } else {
                                            1f
                                        },
                                        upNext = if (focusKeepsList && stageMode == NowPlayingStageMode.Immersive) {
                                            state.upNextLyrics
                                        } else {
                                            null
                                        },
                                        endOverflow = horizontalPadding,
                                        // Only the resting page the eye is on scrolls: not under the
                                        // expanded page, nor under the one-line lyric.
                                        aboutScrollEnabled = stageMode == NowPlayingStageMode.Compact && !lyricOneLine,
                                        listReshape = listReshape,
                                        // Progress read in the layer, not captured: the
                                        // modifier stays the same across reshape frames,
                                        // so the hidden compact page can skip them.
                                        modifier = pageModifier.graphicsLayer {
                                            val compact = resolvedStageProgress.compact
                                            // Focus v15 draws the lyrics itself (the list stays for TalkBack).
                                            val inkOwned = if (page == NowPlayingDetailPage.Lyrics.ordinal) {
                                                // the stage's hand-off: out over its e 0 → .35 while the ink comes in
                                                if (hasSyncedLyrics) 1f - (focusInkHost?.listShown ?: 1f) else resolvedStageProgress.immersive
                                            } else {
                                                0f
                                            }
                                            alpha = when {
                                                focusOpensList -> resolvedStageProgress.immersive * compact
                                                lyricOneLine -> 0f
                                                else -> compact
                                            } * (1f - inkOwned)
                                            translationY = 12.dp.toPx() * resolvedStageProgress.detail
                                        }.drawUnless { page == NowPlayingDetailPage.Lyrics.ordinal && hasSyncedLyrics && focusInkHost?.listGone == true },
                                    )
                                }
                                if (expandedMounted && expandedPageShown) {
                                    Box(Modifier.fillMaxSize().holdHeight { resolvedStageProgress.detail < 1f && offScreen() }) {
                                        ExpandedDetailPage(
                                            page = NowPlayingDetailPage.entries[page],
                                            state = state,
                                            positionMs = positionMs,
                                            aboutUiState = aboutUiState,
                                            notes = notesState,
                                            noteSortMode = noteSortMode,
                                            onNoteSortModeChange = onNoteSortModeChange,
                                            lyricsViewportGrowthPx = lyricsViewportGrowthPx,
                                            lyricsViewportGrowthAbovePx = lyricsViewportGrowthAbovePx,
                                            lyricsAutoScroll = lyricsAutoScroll,
                                            lyricsRecenterTick = lyricsRecenterTick,
                                            lyricsSelection = lyricsSelection,
                                            onLyricsUserScroll = { lyricsAutoScroll = false },
                                            onSeekToMs = { targetMs ->
                                                lyricsAutoScroll = true
                                                lyricsRecenterTick += 1
                                                lyricsActions.onSeekToMs(targetMs)
                                            },
                                            onRetryCanonical = onRetryFetchSongInfo,
                                            onDeleteNote = onDeleteNote,
                                            noteDraft = noteDraft,
                                            noteWriting = noteBar.open,
                                            lyricsEndOverflow = horizontalPadding,
                                            modifier = pageModifier.graphicsLayer {
                                                // Fade + grow the lyrics IN WITH the
                                                // reshape (fully visible by ~70%),
                                                // instead of a late upward slide that
                                                // read as "expand first, lyrics after".
                                                val detail = resolvedStageProgress.detail
                                                alpha = ((detail - 0.1f) / 0.6f)
                                                    .coerceIn(0f, 1f)
                                                val sc = 0.96f + 0.04f * detail
                                                scaleX = sc
                                                scaleY = sc
                                                transformOrigin = TransformOrigin(0.5f, 0.5f)
                                            },
                                        )
                                    }
                                }
                            }
                        }

                        val oneLineShown by remember(resolvedStageProgress) {
                            derivedStateOf { resolvedStageProgress.detail < 1f - HiddenLayerVisibilityThreshold }
                        }
                        if (lyricOneLine && oneLineShown) {
                            // 16:9: the whole row IS the expand button (no
                            // separate key — it sat too far from the lyric).
                            OneLineLyricRow(
                                state = state,
                                positionMs = positionMs,
                                onExpand = {
                                    onDetailPageChange(NowPlayingDetailPage.Lyrics)
                                    onStageModeChange(NowPlayingStageMode.Expanded)
                                },
                                expandable = !underInkLyrics,
                                onClaimIdleHint = onClaimLyricIdleHint,
                                // Centred in its slot (the budget gives it ≥ 36,
                                // the text needs 32), focus included.
                                modifier = Modifier
                                    .align(Alignment.CenterStart)
                                    // Centred in the slot, not in the run-on below it. At rest,
                                    // centred between the cover's bottom edge and the transport's
                                    // top (owner 2026-11-30): the slot starts a cover gap below the
                                    // cover and ends right on the PLAY row, so it rises by half that
                                    // gap. The gap's own spring carries it into Expanded, and focus
                                    // keeps its slot centring.
                                    .offset {
                                        val rest = coverSpacerHeight().toPx() * (1f - immersiveNow()) / 2f
                                        IntOffset(0, -focusLyricOverflowPx() / 2 - rest.roundToInt())
                                    }
                                    .fillMaxWidth()
                                    .heightIn(max = OneLineLyricRowHeight)
                                    .padding(horizontal = horizontalPadding)
                                    .graphicsLayer {
                                        val ink = if (hasSyncedLyrics) 1f - (focusInkHost?.listShown ?: 1f) else resolvedStageProgress.immersive
                                        alpha = if (focusOpensList) {
                                            compactNow() * (1f - resolvedStageProgress.immersive)
                                        } else {
                                            compactNow()
                                        } * (1f - ink)
                                    },
                            )
                        }

                        if (stageMode == NowPlayingStageMode.Immersive && !underInkLyrics) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    // Not the run-on: the transport's gaps stay the transport's.
                                    .padding(bottom = focusLyricOverflow())
                                    .handPointer()
                                    .clickable(
                                        interactionSource = pagerClickSource,
                                        indication = null,
                                    ) {
                                        onDetailPageChange(NowPlayingDetailPage.Lyrics)
                                        onStageModeChange(NowPlayingStageMode.Expanded)
                                    },
                            )
                        }
                    }

                    StageHeightSlot(
                        height = controlsHeight,
                        alpha = compactNow,
                        modifier = Modifier.onGloballyPositioned { c ->
                            focusInkHost?.controlsTop = c.positionInRoot().y
                        },
                    ) {
                        // Their own height whatever the slot's, on a wrapper: the slot closing over them
                        // doesn't lay them out again.
                        Box(Modifier.wrapContentHeight(align = Alignment.Top, unbounded = true)) {
                            TickingPlaybackControls(
                                noteAnchorsMs = remember(notesState) { notesState.mapNotNull { it.positionMs }.sorted() },
                                isPlaying = state.isPlaying,
                                onTogglePlayPause = playbackActions.onTogglePlayPause,
                                onSkipNext = playbackActions.onSkipNext,
                                onSkipPrevious = playbackActions.onSkipPrevious,
                                positionMs = positionMs,
                                bufferedMs = bufferedMs,
                                durationMs = state.durationMs,
                                onSeek = playbackActions.onSeek,
                                playInteractionSource = playInteractionSource,
                                nextInteractionSource = nextInteractionSource,
                                playPressed = playPressed,
                                playMode = state.playMode,
                                onSetPlayMode = playbackActions.onSetPlayMode,
                                controlSize = stageControlSize,
                                live = stageControlsLive,
                                prevToTopRow = compactFocusProgress,
                                atEase = { focusIdleShown },
                                modifier = Modifier
                                    .padding(horizontal = horizontalPadding)
                                    .graphicsLayer {
                                        translationY = 48.dp.toPx() * detailNow()
                                    }
                                    // Focus: taps here are the controls', never a lyric line's (YOI-47)
                                    .onGloballyPositioned { c -> focusInkHost?.controlsRect = c.boundsInRoot() },
                            )
                        }
                    }

                    CompactBottomHero(
                        state = state,
                        sharedTransitionScope = sharedTransitionScope,
                        animatedVisibilityScope = animatedVisibilityScope,
                        titleStretchScale = { titleStretchScale },
                        artistStretchScale = { artistStretchScale },
                        titleRouteInteraction = titleRouteInteraction,
                        artistRouteInteraction = artistRouteInteraction,
                        height = heroHeight,
                        // Gone before the slot, closing over it, reaches the letters; the top bar's title comes after.
                        alpha = { (1f - 4f * noteHeroYield).coerceIn(0f, 1f) },
                        oneLine = budget.heroOneLine,
                        modifier = Modifier
                            .spreadSideways(heroSpread)
                            .padding(horizontal = horizontalPadding)
                            .reportFocusTitle(
                                focusInkHost, state, MaterialTheme.typography.displaySmall, MaterialTheme.typography.titleMedium,
                                beside = budget.heroOneLine,
                            ),
                    )

                    StageHeightSlot(
                        height = bottomAccessoryHeight,
                        alpha = { 1f },
                        // Edge-to-edge (no adjustResize) means we must consume the IME
                        // inset ourselves, or the keyboard covers the Ask Gemini bar.
                        // Applied here (outside the slot's fixed height) so the whole
                        // accessory lifts above the keyboard; 0 when the IME is hidden.
                        // The column already cleared the nav bar (padding, not
                        // consumed), and the IME inset spans it: lift by the
                        // keyboard minus the bar, or the bar counts twice.
                        modifier = Modifier.windowInsetsPadding(
                            imeAboveNavigationBarInsets(
                                LocalAskAttachDemo.current?.keyboard ?: WindowInsets.ime,
                                WindowInsets.navigationBars,
                            ),
                        ),
                    ) {
                        // Everything in it stands on the slot's foot, so while the slot eases between its two
                        // heights the row keeps the taller one instead of laying out again.
                        Box(
                            Modifier.fillMaxSize().holdHeight(grows = true, alignment = Alignment.Bottom) {
                                resolvedStageProgress.detail.let { it > 0f && it < 1f } && resolvedStageProgress.immersive == 0f
                            },
                        ) {
                            Box(
                                // Edge-to-edge like the lyrics pager: the accessory
                                // pager slides full-width and the screen edges are
                                // soft-masked (not inset). The 24dp content inset moves
                                // onto the pills and onto each pager page instead.
                                modifier = Modifier
                                    .fillMaxSize()
                                    .edgeFade(start = horizontalPadding, end = horizontalPadding),
                                contentAlignment = Alignment.BottomStart,
                            ) {
                                BottomPills(
                                    showDevices = state.serviceFeatures.hasDevices,
                                    playingOn = state.playingOn,
                                    onQueueClick = { queueSheet.setOpen(true) },
                                    onDevicesClick = { showDevicesSheet = true },
                                    onWriteClick = {
                                        noteBar.requestWriting()
                                        onDetailPageChange(NowPlayingDetailPage.Note)
                                        onStageModeChange(NowPlayingStageMode.Expanded)
                                    },
                                    // Pure crossfade with the accessory pager — no
                                    // downward translation. The slot clipToBounds sits
                                    // at the bottom safe-area edge, so sliding the pills
                                    // DOWN clipped them mid-fade and exposed the near-
                                    // white gradient bottom under the nav bar.
                                    // Padding (was on the wrapper Box) keeps the pills
                                    // at the 24dp inset now that the Box is edge-to-edge.
                                    // Clean focus: the pills break into dots and
                                    // stop taking taps (owner 2026-11-03).
                                    // Focus v15: the pills simply fade with the stage (no dot dissolve over the pool).
                                    modifier = Modifier
                                        .padding(horizontal = horizontalPadding)
                                        .graphicsLayer {
                                            alpha = if (inkArmed) {
                                                compactNow() * (1f - smoothstepUnit(chromeFocus() / 0.3f))
                                            } else {
                                                compactNow()
                                            }
                                        }
                                        .dotDissolve { if (inkArmed) 0f else immersiveNow() }
                                        .retreatInput { if (inkArmed) chromeFocus() else resolvedStageProgress.immersive },
                                )
                                // Only compose the accessory action-bar pager while
                                // it's at least partly visible. Otherwise, when
                                // collapsed (alpha 0) it still sits ON TOP of the
                                // BottomPills and intercepts taps — so Queue/Devices
                                // taps would hit the invisible lyrics action bar.
                                if (expandedMounted) {
                                    HorizontalPager(
                                        state = accessoryPagerState,
                                        userScrollEnabled = false,
                                        beyondViewportPageCount = if (stageLanded) 1 else 0,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .graphicsLayer {
                                                alpha = detailNow()
                                            },
                                    ) { page ->
                                        Box(
                                            // Per-page 24dp inset (mirrors the main
                                            // pager's pageModifier) so the action bars
                                            // keep their margin while the pager itself
                                            // slides edge-to-edge under the edge mask.
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .padding(horizontal = horizontalPadding),
                                            contentAlignment = Alignment.BottomStart,
                                        ) {
                                            val detail = NowPlayingDetailPage.entries[page]
                                            // The page's action fills the row; About and Note end it with Share
                                            // (the lyric keys end with Select instead).
                                            when (detail) {
                                                NowPlayingDetailPage.Lyrics -> Box(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(LyricKeySize)
                                                        .graphicsLayer { alpha = lyricToolsAlpha },
                                                    contentAlignment = Alignment.CenterStart,
                                                ) {
                                                    lyricTools(LyricKeySize)
                                                }
                                                NowPlayingDetailPage.About -> PageActionRow(
                                                    share = pageShare(detail),
                                                    showShare = askState !is AskBarState.Focused,
                                                    modifier = Modifier.fillMaxSize(),
                                                ) { lead ->
                                                    Box(modifier = lead, contentAlignment = Alignment.BottomStart) {
                                                        AskGeminiBar(
                                                            askState = askState,
                                                            onSubmit = { question, attached ->
                                                                onAskQuestion(
                                                                    question,
                                                                    askContextOf(attached, state.lyrics, notesState, positionMs()),
                                                                )
                                                            },
                                                            attachable = remember(state.lyrics, notesState) {
                                                                askAttachable(state.lyrics, notesState)
                                                            },
                                                            onFocus = onAskBarFocused,
                                                            onCollapseRequest = onAskBarCollapseRequested,
                                                            onDismissError = onDismissAskError,
                                                            asked = aboutUiState.askedQuestions(),
                                                            aboutEntries = (aboutUiState as? AboutUiState.Ready)?.entries.orEmpty(),
                                                        )
                                                    }
                                                }
                                                NowPlayingDetailPage.Note -> PageActionRow(
                                                    share = pageShare(detail),
                                                    showShare = !noteBar.open,
                                                    modifier = Modifier.fillMaxSize(),
                                                ) { lead ->
                                                    NoteWriteBar(
                                                        state = noteBar,
                                                        current = state.noteTarget(),
                                                        positionMs = positionMs,
                                                        onSave = onSaveNote,
                                                        filledAtRest = true,
                                                        // The keyboard comes once the page
                                                        // has landed, not mid-reshape.
                                                        focusGate = stageMode == NowPlayingStageMode.Expanded &&
                                                            pagerState.settledPage == NowPlayingDetailPage.Note.ordinal &&
                                                            noteFocusReached,
                                                        modifier = lead.padding(top = NoteWriteBarDefaults.TopGap),
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Lyrics takes ownership as soon as its stage starts moving. Keeping
        // the opening shared cover enabled would bypass the hero's alpha/clip
        // and leave a full-size cover in the shared overlay until it settles.
        // The flight's start follows a Focus still on its way out, only while there is a flight.
        val flightFocus = if (detailBegun) immersiveNow() else 0f
        CoverTransitionOverlay(
            coverArtUrl = state.coverArtUrl,
            progress = detailNow,
            startX = { stageOffsetX() + horizontalPadding },
            startY = lerpDp(restPose.topBar, focusPose.topBar, flightFocus),
            // The cover as drawn (the budget's row IS the cover square).
            startSize = lerpDp(restPose.cover, focusPose.cover, flightFocus),
            requestSize = maxOf(restPose.cover, focusPose.cover),
            endX = { stageOffsetX() + horizontalPadding + 56.dp },
            // The docked cover's 48dp slot is centred in the 56dp bar.
            endY = (ExpandedTopBarHeight - DockedCoverSlot) / 2,
            endSize = 44.dp,
        )

        LyricsSearchSheet(
            searchBarState = lyricsSearchBarState,
            state = lyricsSearchState,
            onQueryChange = lyricsActions.onLyricsSearchQueryChange,
            onSearch = lyricsActions.onSearchLyrics,
            onSelect = lyricsActions.onApplyLyricsSearchResult,
            onRestoreOriginal = lyricsActions.onRestoreOriginalLyrics,
            onDismiss = lyricsActions.onDismissLyricsSearch,
        )

        if (showApplyDialog) {
            LyricsApplyDialog(
                initialText = remember(state.songId, state.lyrics) {
                    state.lyrics.toEditableLyricsText()
                },
                onDismiss = { showApplyDialog = false },
                onApply = { rawLyrics ->
                    showApplyDialog = false
                    lyricsActions.onApplyLyrics(rawLyrics)
                },
            )
        }
    }

    // Queue bottom sheet: a song picked in it starts once the sheet is down.
    val afterQueue = remember { SheetAfter() }
    SheetPresence(state.takeIf { queueSheet.open }, whenGone = afterQueue) { shown ->
        ProvideYoinMotionRole(role = YoinMotionRole.Standard) {
            QueueSheet(
                queue = shown.queue,
                currentIndex = shown.currentQueueIndex,
                upcoming = shown.upcomingQueue,
                activityContext = shown.activityContext,
                isPlaying = shown.isPlaying,
                edit = shown.queueEdit,
                shuffling = shown.playMode.shuffle,
                onItemClick = { row ->
                    queueSheet.setOpen(false)
                    afterQueue.put { onSkipToQueueItem(row) }
                },
                editor = queueEditor,
                onDismiss = { queueSheet.setOpen(false) },
            )
        }
    }

    SheetPresence(showDevicesSheet) {
        ProvideYoinMotionRole(role = YoinMotionRole.Standard) {
            DevicesSheet(
                providerId = devicesState.providerId,
                devices = devicesState.devices.localizedForSheet(),
                loading = devicesState.loading,
                busyDeviceId = devicesState.busyDeviceId,
                errorMessage = devicesState.errorMessage?.asString(),
                onRefresh = onRefreshDevices,
                onSelect = onSelectDevice,
                onDismiss = { showDevicesSheet = false },
            )
        }
    }
}

/**
 * How [TwoColumnPlayingContent] arranges the one set of two-column pieces — the cover with its rating
 * column, the controls, the title, the Lyrics / About / Note tabs over an always-present page, and the
 * page's own action row at its foot (owner 2026-11-27, PR 3: no separate landscape or hinge body).
 */
private enum class TwoColumnForm {
    /**
     * [NowPlayingPresentation.DualPane]: a Wide, tall window. The top bar runs across both columns;
     * the left column is the cover, the controls and the title set at its foot.
     */
    Wide,

    /**
     * [NowPlayingPresentation.Landscape]: any window under 480dp tall (a phone on its side), whatever
     * its width. The cover leads the left column with the controls always under it (the title over
     * the artist, one progress row with the times beside it, one row of keys); the right column's top row
     * carries the back arrow, the album, the tabs and the queue / devices icons, and its foot the
     * page's actions. Focus left at ease fades the controls in place.
     */
    Dense,

    /**
     * [NowPlayingPresentation.Tabletop]: half folded on a horizontal hinge. Above it the top bar, the
     * cover with its rating column, the title, the tabs and the page; below it the controls and the
     * page's actions.
     */
    Hinge,
}

/**
 * The two-column player (断点交接 §3.4), in one of three [TwoColumnForm]s. Every form shows the page
 * (Lyrics, About or Note) at all times, so there is no Expanded stage here (the host turns a stale
 * one back to Compact), no CoverTransitionOverlay and no pull-down on the page. Tapping the cover is
 * the shared focus: the rating, the tabs and the lyric tools step away and the lyrics print as
 * halftone; left FocusIdleMs without a touch, the controls fade too, and a tap brings them back.
 * State is LOCAL: the single- and two-column bodies are mutually exclusive in the dispatcher.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TwoColumnPlayingContent(
    form: TwoColumnForm,
    state: NowPlayingUiState.Playing,
    skipDirection: Int,
    // Stage-collapse predictive-back preview: the two-column body recedes uniformly, the same
    // language as the single column's stage scale. Read in the draw phase only.
    backPreview: StageBackPreview = StageBackPreview.Rest,
    // 4Hz playhead readers; invoked only by TickingPlaybackControls / lyrics leaves.
    positionMs: () -> Long,
    bufferedMs: () -> Long,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSeek: (Float) -> Unit,
    onSeekToMs: (Long) -> Unit = {},
    lyricsSearchState: LyricsSearchState = LyricsSearchState(),
    onOpenLyricsSearch: () -> Unit = {},
    onLyricsSearchQueryChange: (String) -> Unit = {},
    onSearchLyrics: (String) -> Unit = {},
    onApplyLyricsSearchResult: (LyricsSearchResultUi) -> Unit = {},
    onRestoreOriginalLyrics: () -> Unit = {},
    onDismissLyricsSearch: () -> Unit = {},
    onTranslateLyrics: () -> Unit = {},
    onApplyLyrics: (String) -> Unit = {},
    onLyricsMessage: (String) -> Unit = {},
    onRatingChange: (Float) -> Unit,
    // The rating dragged onto the clear button under the bar (back to not rated, RatingClearSlot),
    // with the stored score it had (null: none stored yet) for the snackbar's Undo.
    onRatingClear: (was: Float?) -> Unit = {},
    onToggleFavorite: () -> Unit,
    onAddCurrentToLibrary: () -> Unit = {},
    onAddCurrentToPlaylist: () -> Unit,
    onSkipToQueueItem: (QueueRow) -> Unit,
    queueEditor: QueueEditActions = QueueEditActions.None,
    onSetPlayMode: (PlayMode) -> Unit = {},
    onAlbumClick: (String) -> Unit = {},
    onArtistClick: (String) -> Unit = {},
    onPlaylistClick: (String) -> Unit = {},
    onBlendClick: ((String) -> Unit)? = null,
    onDismiss: () -> Unit = {},
    dismissFraction: () -> Float = { 0f },
    aboutUiState: AboutUiState = AboutUiState.Idle,
    onRetryFetchSongInfo: () -> Unit = {},
    askState: AskBarState = AskBarState.Idle,
    onAboutOpened: () -> Unit = {},
    onAskQuestion: (String, AskContext) -> Unit = { _, _ -> },
    onAskBarFocused: () -> Unit = {},
    onAskBarCollapseRequested: () -> Unit = {},
    onDismissAskError: () -> Unit = {},
    stageMode: NowPlayingStageMode = NowPlayingStageMode.Compact,
    stageProgress: NowPlayingStageProgress? = null,
    detailPage: NowPlayingDetailPage = NowPlayingDetailPage.Lyrics,
    onStageModeChange: (NowPlayingStageMode) -> Unit = {},
    onStageBack: () -> Boolean = { false },
    onDetailPageChange: (NowPlayingDetailPage) -> Unit = {},
    notesState: List<SongNote> = emptyList(),
    onSaveNote: (NoteSaveRequest) -> Unit = {},
    noteSortMode: NoteSortMode = NoteSortMode.Timeline,
    onNoteSortModeChange: (NoteSortMode) -> Unit = {},
    noteDraft: NoteDraftState,
    onDeleteNote: (String) -> Unit = {},
    devicesState: DevicesSheetState = DevicesSheetState(),
    onRefreshDevices: () -> Unit = {},
    onSelectDevice: (YoinDevice) -> Unit = {},
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    // The resting About / Notes slot's host side: its hint, once per open (YOI-146); null = none.
    shelfActions: NowPlayingShelf? = null,
    modifier: Modifier = Modifier,
) {
    val dense = form == TwoColumnForm.Dense
    val lyricsSearchBarState = rememberContainedSearchBarState()
    val queueSheet = rememberNowPlayingQueueSheet()
    var showDevicesSheet by remember(state.songId) { mutableStateOf(false) }
    // The Note page's write bar; the Write icon asks it for the keyboard.
    val noteBar = rememberNoteWriteBarState(noteDraft)
    ExpirePendingNoteWrite(noteBar)
    val pageShare = rememberPageShares(state, aboutUiState, notesState)
    var lyricsAutoScroll by remember(state.songId) { mutableStateOf(true) }
    var lyricsRecenterTick by remember(state.songId) { mutableIntStateOf(0) }
    var showApplyDialog by remember(state.songId) { mutableStateOf(false) }
    val hasSyncedLyrics = remember(state.lyrics) { state.lyrics.any { it.startMs != null } }

    val playInteractionSource = rememberNowPlayingButtonGroupInteractionSource()
    val nextInteractionSource = rememberNowPlayingButtonGroupInteractionSource()
    val playPressed by playInteractionSource.collectIsPressedAsState()

    val pagerState = rememberPagerState(initialPage = detailPage.ordinal, pageCount = { 3 })
    val pagerScope = rememberCoroutineScope()
    // The About / Notes shelf (the wide form, where the left column has room, owner 2026-12-03): the
    // lyrics keep the right column, and About and Notes open over the left one as the phone's
    // expanded page (the Expanded stage), so the page pager is not on screen. Set by the form that
    // lays it out (pageSync below).
    var spineShown by remember { mutableStateOf(false) }
    val leftPageOpen = spineShown && stageMode == NowPlayingStageMode.Expanded && detailPage.opensSpine
    // ONE driver per direction (see SyncDetailPageWithPager); with the shelf the model's page drives
    // the left page directly. Called by each form, which knows whether it shows the shelf.
    val pageSync: @Composable (Boolean) -> Unit = { spine ->
        if (spine) {
            SpineDetailPageEffects(
                detailPage = detailPage,
                open = stageMode == NowPlayingStageMode.Expanded,
                onAboutOpened = onAboutOpened,
                onAboutLeft = onAskBarCollapseRequested,
            )
        } else {
            SyncDetailPageWithPager(
                pagerState = pagerState,
                detailPage = detailPage,
                onDetailPageChange = onDetailPageChange,
                onAboutOpened = onAboutOpened,
            )
        }
        SideEffect { spineShown = spine }
    }
    // The page's action row mirrors the detail pager one-way via a SECOND PagerState — a PagerState
    // only supports one attached pager, so reusing pagerState would freeze the main pager's drag.
    // With the spine it follows the model's page: the box's About or Notes, else the lyrics.
    val accessoryPagerState = rememberPagerState(initialPage = detailPage.ordinal, pageCount = { 3 })
    LaunchedEffect(pagerState, accessoryPagerState) {
        snapshotFlow { if (spineShown) null else pagerState.currentPage + pagerState.currentPageOffsetFraction }
            .filterNotNull()
            .collect { position ->
                val page = position.roundToInt().coerceIn(0, NowPlayingDetailPage.entries.lastIndex)
                accessoryPagerState.scrollToPage(
                    page = page,
                    pageOffsetFraction = (position - page).coerceIn(-0.5f, 0.5f),
                )
            }
    }
    LaunchedEffect(pagerState.settledPage) {
        if (pagerState.settledPage == NowPlayingDetailPage.Note.ordinal) lyricsAutoScroll = true
    }
    // Auto-immersive (断点交接 §3.2), as everywhere: the lyric tools step away after
    // LyricToolsIdleMs without a touch while synced lyrics play.
    val lyricToolsIdle = rememberLyricToolsIdleState()
    // The About hint's own idle count (YOI-146): any touch on the player restarts it.
    val shelfHintIdle = rememberLyricToolsIdleState()
    val lyricsSelection = rememberLyricsSelectionState(state.songId, state.lyrics)
    val sing = LocalNowPlayingSing.current
    LyricToolsIdleEffect(
        lyricToolsIdle,
        lyricToolsIdleEligible(
            isPlaying = state.isPlaying,
            hasSyncedLyrics = hasSyncedLyrics,
            autoScroll = lyricsAutoScroll,
            lyricsPageSelected = spineShown || detailPage == NowPlayingDetailPage.Lyrics,
            toolsOnScreen = true,
            selectingLines = lyricsSelection.active,
            singEnabled = sing?.isEnabled == true,
        ),
    )
    LyricsSelectionHost(
        state = state,
        selection = lyricsSelection,
        lyricsPageOnScreen = spineShown || pagerState.targetPage == NowPlayingDetailPage.Lyrics.ordinal,
        onMessage = onLyricsMessage,
    )
    val lyricToolsAlpha by rememberLyricToolsAlpha(lyricToolsIdle, label = "twoColumnLyricToolsAlpha")
    // The transport fades during playback even when the cover is the only subject.
    val inFocus = stageMode == NowPlayingStageMode.Immersive
    val focusIdle = rememberLyricToolsIdleState()
    val focusIdleEligible = inFocus && state.isPlaying && !lyricsSelection.active
    val focusEntryIdle = rememberFocusEntryIdle(inFocus, FocusIdleMs, FocusEnterIdleMs)
    // YOI-65: Focus always hands back a list that follows the song (whatever touched it while hidden)
    LaunchedEffect(inFocus) { if (!inFocus) lyricsAutoScroll = true }
    LyricToolsIdleEffect(focusIdle, focusIdleEligible, FocusIdleMs, focusEntryIdle)
    val focusIdleProgress by animateFloatAsState(
        targetValue = if (focusIdleEligible && focusIdle.idle) 1f else 0f,
        animationSpec = YoinMotion.slowSpatialSpec(role = YoinMotionRole.Standard),
        label = "twoColumnFocusIdle",
    )
    val resolvedStageProgress = stageProgress ?: rememberNowPlayingStageProgress(stageMode)

    val albumRoute = state.albumId?.let { id -> rememberNowPlayingRouteInteraction(onNavigate = { onAlbumClick(id) }) }
    val artistRoute = state.artistId?.let { id -> rememberNowPlayingRouteInteraction(onNavigate = { onArtistClick(id) }) }
    val coverInteraction = remember { MutableInteractionSource() }
    val coverMenu = rememberCoverMenuState()
    val focusLike = rememberFocusLike(state, onToggleFavorite, LocalFocusInkHost.current)
    val density = LocalDensity.current
    val barMetrics = rememberDualPaneMetrics(navBottom = with(density) { WindowInsets.navigationBars.getBottom(density).toDp() })
    val pageInset = if (dense) DensePageInset else WidePageInset
    val keySize = if (dense) DenseKeySize else LyricKeySize

    // Where Sing lives: in the lyric keys while the lyrics page shows them, else in the rating
    // column (the vocal control is never lost or doubled).
    val lyricsSingVisible = !lyricsSelection.active && !inFocus &&
        (spineShown || detailPage == NowPlayingDetailPage.Lyrics)
    val singInRating = sing?.isActive == true && !lyricsSingVisible
    val singInFavorite = sing?.isEnabled == true && !lyricsSingVisible

    // Focus is always offered (layout v4), except on the hinge; the retreating layers read its
    // progress in the draw phase.
    val focusOffered = form != TwoColumnForm.Hinge
    // Focus v15 in two columns: cover top-left running into the pool, ink lyrics in the right column.
    val focusInkHost = LocalFocusInkHost.current
    SideEffect { focusInkHost?.onLyricTap = { focusIdle.onPassingTap(FocusLyricTapIdleMs.toFloat() / FocusIdleMs) } }
    SideEffect {
        if (focusInkHost != null) {
            focusInkHost.eligible = focusOffered
            focusInkHost.twoColumn = true
            focusInkHost.portraitInsetFraction = 0f
        }
    }
    val inkDensity = LocalDensity.current.density
    LaunchedEffect(focusOffered, stageMode) {
        if (!focusOffered && stageMode == NowPlayingStageMode.Immersive) {
            onStageModeChange(NowPlayingStageMode.Compact)
        }
    }
    val focusGate by rememberUpdatedState(focusOffered)
    val noteFocusReached by remember(resolvedStageProgress) {
        derivedStateOf { resolvedStageProgress.detail >= NoteWriteFocusStageProgress }
    }
    val focusNow: () -> Float = { if (focusGate) resolvedStageProgress.immersive else 0f }
    // The rating and buttons fade before the growing print crosses their slots.
    // Their layout and the cover continue to travel on the same geometry curve.
    val chromeNow: () -> Float = { maxOf(focusNow(), focusInkHost?.entryChrome ?: 0f) }
    val focus = if (focusOffered) resolvedStageProgress.immersive else 0f
    // Capped by the focus itself, so leaving focus at ease brings the buttons back with the cover.
    val atEase = focusIdleAmount(focusIdleProgress, focus)
    // Focus v15: the About facts show under the cover as the controls (in the same place) step away
    SideEffect {
        focusInkHost?.aboutShown = if (dense) 0f else atEase
        focusInkHost?.liveControlsShown = { 1f - focusIdleAmount(focusIdleProgress, focusNow()) }
    }
    // Focus at ease hides the status bar with the controls (Rebecca's review, YOI-31): on a tablet it
    // carries the system's app handle, a white bar over the top of the cover. The frame pads by the
    // bars' stable insets ([stableSystemBars]), so nothing moves when it goes.
    // round 7c: on the stage's clock — hidden only once the stage is well in (past .7), shown again as the
    // cover comes home (not at the frame the mode flips)
    val barsWereHidden = remember { booleanArrayOf(false) }
    // (only the crossing recomposes: read raw, the whole page did on every frame of the stage)
    val hostDeep by remember(focusInkHost) { derivedStateOf { focusInkHost != null && focusInkHost.stageProgress > 0.7f } }
    val stageDeep = if (focusInkHost == null) inFocus else hostDeep
    val barsHidden = if (inFocus) {
        focusOffered && focusIdleEligible && focusIdle.idle && stageDeep
    } else {
        barsWereHidden[0] && stageDeep
    }
    barsWereHidden[0] = barsHidden
    FocusStatusBarsHidden(hidden = barsHidden)
    val onBack = { if (stageMode != NowPlayingStageMode.Immersive || !onStageBack()) onDismiss() }

    // ── The pieces ───────────────────────────────────────────────────────

    val cover: @Composable (Modifier) -> Unit = { coverModifier ->
        AlbumCover(
            songId = state.songId,
            coverArtUrl = state.coverArtUrl,
            revealDirection = skipDirection,
            // The pill's cover grows into this one (PillMorph.Cover) when the player opens or
            // closes over the bar. It must stay BOUNDED (callers size it): a fillMaxWidth shared
            // cover resolved to an unbounded width in the shared-transition lookahead and crashed
            // the shell bar. The hinge keeps no shared cover (posture swaps resize mid-measure).
            sharedTransitionScope = if (form == TwoColumnForm.Hinge) null else sharedTransitionScope,
            animatedVisibilityScope = if (form == TwoColumnForm.Hinge) null else animatedVisibilityScope,
            interactionSource = coverInteraction,
            menu = coverMenu,
            modifier = coverModifier
                // Focus v15 draws its own cover over this one's place.
                .graphicsLayer { alpha = 1f - (focusInkHost?.coverOwned ?: 0f) }
                // YOI-47: in Focus a double tap on the cover likes the song (a single tap exits)
                .nowPlayingCoverGestures(
                    onDoubleClick = focusLike.takeIf { inFocus },
                    likeLabel = stringResource(R.string.np_focus_like),
                    interactionSource = coverInteraction,
                    menu = coverMenu,
                    onClickLabel = if (inFocus) {
                        stringResource(R.string.np_cd_show_lyrics_rating_wide)
                    } else {
                        stringResource(R.string.np_cd_focus_artwork_wide)
                    },
                    onClick = if (focusOffered || inFocus) {
                        {
                            if (inFocus) {
                                onStageModeChange(NowPlayingStageMode.Compact)
                            } else {
                                // Focus shows the lyrics, as in the single column.
                                onDetailPageChange(NowPlayingDetailPage.Lyrics)
                                onStageModeChange(NowPlayingStageMode.Immersive)
                            }
                        }
                    } else {
                        null
                    },
                )
                .reportFocusCover()
                .testTag(TwoColumnCoverTag),
        )
    }
    // The standard rating column: the bar, the heart under it; it retreats in focus.
    val ratingColumn: @Composable (Modifier) -> Unit = { columnModifier ->
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = columnModifier) {
            // Hold the bar: the heart turns into the clear button (RatingClearSlot).
            val ratingClear = remember(state.songId) { RatingClearTarget() }
            SingAwareRatingBarSlot(
                showSing = singInRating,
                sing = sing,
                ratingFraction = ((state.rating ?: 0f) / 10f).coerceIn(0f, 1f),
                orientation = Orientation.Vertical,
                modifier = Modifier.weight(1f),
            ) {
                if (state.temporary != null) {
                    LockedRatingBar(Modifier.fillMaxSize())
                } else {
                    NowPlayingRatingBar(
                        songId = state.songId,
                        rating = state.rating,
                        onRatingCommit = onRatingChange,
                        clear = ratingClear,
                        onRatingClear = onRatingClear,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Spacer(modifier = Modifier.height(YoinTokens.NowPlaying.RATING_TO_HEART_GAP.dp))
            RatingClearSlot(target = ratingClear, starred = state.isStarred) {
                SingAwareFavoriteSlot(showSing = singInFavorite, sing = sing, isStarred = state.isStarred) {
                    TwoColumnFavoriteButtons(
                        state = state,
                        onToggleFavorite = onToggleFavorite,
                        onAddCurrentToPlaylist = onAddCurrentToPlaylist,
                        onAddCurrentToLibrary = onAddCurrentToLibrary,
                    )
                }
            }
            // Room for the heart's tap-bounce (scales to 1.25×).
            Spacer(modifier = Modifier.height(6.dp))
        }
    }
    // The spine's facts, read by the spine beside the cover and by the one-line ticker over the controls;
    // the fact the spine shows now (null: no spine), so the ticker never shows the same one. Read only
    // by the ticker, so the column doesn't recompose as the spine turns.
    val spineItems = rememberNowPlayingSpineItems(state, aboutUiState)
    val spineCurrent = remember { mutableStateOf<Int?>(null) }
    // The cover with the rating column at its right: the rating retreats in focus, the cover
    // takes its place. Where the column leaves room between them at rest ([spineRoom]), the spine
    // fills it; the rating column keeps its standard width.
    @Composable
    fun coverWithRating(coverSide: Dp, ratingSide: Dp, spineRoom: Dp, expansion: Modifier = Modifier) {
        Row(modifier = Modifier.height(coverSide)) {
            cover(Modifier.size(coverSide).then(expansion))
            val band = spineBand(spineRoom)
            if (band >= SpineMinWidth) {
                Box(
                    modifier = Modifier
                        .width((spineRoom - (DualPaneRatingSide - DualPaneRatingColumn)) * (1f - focus))
                        .fillMaxHeight()
                        .clipToBounds(),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    NowPlayingSpine(
                        items = spineItems,
                        songKey = state.songId,
                        length = coverSide,
                        thickness = band,
                        onCurrent = { spineCurrent.value = it },
                        modifier = Modifier
                            .requiredWidth(band)
                            .fillMaxHeight()
                            .graphicsLayer { alpha = 1f - chromeNow() },
                    )
                }
            }
            Box(
                modifier = Modifier
                    .width(ratingSide)
                    .fillMaxHeight()
                    // (they fade out within the first fifth of the way, before the growing cover reaches them)
                    .clipSlot(
                        full = DualPaneRatingSide,
                        whole = { if (chromeNow() > 0f) 1f else 0f },
                        gone = { chromeNow() >= 0.99f },
                    ),
            ) {
                ratingColumn(
                    Modifier
                        .padding(start = DualPaneRatingSide - DualPaneRatingColumn)
                        .width(DualPaneRatingColumn)
                        .fillMaxHeight()
                        .graphicsLayer {
                            val away = chromeNow()
                            alpha = (1f - away).coerceIn(0f, 1f)
                            translationX = 24.dp.toPx() * away
                        }
                        .retreatInput(chromeNow),
                )
            }
        }
    }
    val transport: @Composable (Modifier) -> Unit = { transportModifier ->
        TickingPlaybackControls(
            // Two columns: the times on the wave's two sides.
            labelsBesideWave = true,
            noteAnchorsMs = remember(notesState) { notesState.mapNotNull { it.positionMs }.sorted() },
            isPlaying = state.isPlaying,
            onTogglePlayPause = onTogglePlayPause,
            onSkipNext = onSkipNext,
            onSkipPrevious = onSkipPrevious,
            positionMs = positionMs,
            bufferedMs = bufferedMs,
            durationMs = state.durationMs,
            onSeek = onSeek,
            playInteractionSource = playInteractionSource,
            nextInteractionSource = nextInteractionSource,
            playPressed = playPressed,
            playMode = state.playMode,
            onSetPlayMode = onSetPlayMode,
            // Dense: one row of keys under the progress row (PREVIOUS joins PLAY and NEXT).
            controlSize = if (dense) DenseControlSize else 56.dp,
            prevToTopRow = if (dense) 1f else 0f,
            progressFirst = dense,
            atEase = { if (form == TwoColumnForm.Hinge) 0f else focusIdleAmount(focusIdleProgress, chromeNow()) },
            // Focus: taps here are the controls', never a lyric line's (YOI-47)
            modifier = transportModifier.onGloballyPositioned { c -> focusInkHost?.controlsRect = c.boundsInRoot() },
        )
    }
    // Over a pale room the page, its tabs and the top row go toward white until they read (RestingInk.kt).
    val columnSpot = rememberInkSpot()
    val tabsSpot = rememberInkSpot()
    val barSpot = rememberInkSpot()
    val tabs: @Composable (Modifier) -> Unit = { tabsModifier ->
        CompactTextTabs(
            selected = NowPlayingDetailPage.entries[pagerState.targetPage],
            onSelect = { page -> pagerScope.launch { pagerState.settleToPage(page.ordinal) } },
            modifier = tabsModifier,
        )
    }
    val topIcons: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TopBarActionIcons(
                showDevices = state.serviceFeatures.hasDevices,
                onQueueClick = { queueSheet.setOpen(true) },
                onDevicesClick = { showDevicesSheet = true },
                onWriteClick = {
                    noteBar.requestWriting()
                    onDetailPageChange(NowPlayingDetailPage.Note)
                    // With the shelf, Notes opens over the left column.
                    if (spineShown) onStageModeChange(NowPlayingStageMode.Expanded)
                },
                playingOn = state.playingOn,
                // Dense: the Note tab's write bar is the way to write; the row keeps its room for the tabs.
                showWrite = !dense,
            )
        }
    }
    // One page — Lyrics, About or Notes — wherever the form shows it: in the pager, beside the spine,
    // or in the spine's box.
    val detailPageContent: @Composable (NowPlayingDetailPage, Modifier) -> Unit = { page, pageModifier ->
        ExpandedDetailPage(
            page = page,
            state = state,
            positionMs = positionMs,
            aboutUiState = aboutUiState,
            notes = notesState,
            noteSortMode = noteSortMode,
            onNoteSortModeChange = onNoteSortModeChange,
            lyricsAutoScroll = lyricsAutoScroll,
            lyricsRecenterTick = lyricsRecenterTick,
            lyricsSelection = lyricsSelection,
            onLyricsUserScroll = { lyricsAutoScroll = false },
            onSeekToMs = { targetMs ->
                lyricsAutoScroll = true
                lyricsRecenterTick += 1
                onSeekToMs(targetMs)
            },
            onRetryCanonical = onRetryFetchSongInfo,
            onDeleteNote = onDeleteNote,
            noteDraft = noteDraft,
            noteWriting = noteBar.open,
            lyricsFocus = focusNow,
            // YOI-65 (Rebecca, build 43): in Focus the list under the ink is hidden; a pull-down over it
            // scrolled it to its top and turned following off, so the lyrics were stuck after Focus.
            lyricsScrollEnabled = !inFocus,
            // The action row is a slot of its own under the page, so the About list only
            // keeps a little air past its last paragraph (its foot clears the Ask bar).
            aboutBottomPadding = PageEndAir,
            modifier = pageModifier,
        )
    }
    // Focus v15 draws the lyrics as ink (the list stays for TalkBack): the pager's Lyrics page
    // and, with the shelf, the lyrics-only column both report where the ink column is.
    val focusInkLyrics: Modifier = if (focusInkHost == null) {
        Modifier
    } else {
        Modifier
            .graphicsLayer { alpha = focusInkHost.listShown }
            .drawUnless { focusInkHost.listGone }
            .onGloballyPositioned { c ->
                val p = c.positionInRoot()
                focusInkHost.lyricsLeft = p.x
                focusInkHost.lyricsTop = p.y
                focusInkHost.lyricsBottom = p.y + c.size.height
                focusInkHost.controlsTop = p.y + c.size.height
                val left = p.x / inkDensity
                val width = c.size.width / inkDensity
                val old = focusInkHost.lyricColumn
                // only real moves, and only where the layout is settled (at rest or
                // in focus): the stage re-lays its lines when this changes
                val settledPose = focusInkHost.stageProgress <= 0f || focusInkHost.stageProgress >= 1f
                if (old.first.isNaN() || settledPose && (abs(old.first - left) > 2f || abs(old.second - width) > 2f)) {
                    focusInkHost.lyricColumn = left to width
                }
            }
    }
    // The page: Lyrics / About / Note, always on screen.
    val pager: @Composable (Modifier) -> Unit = { pagerModifier ->
        Box(
            modifier = pagerModifier
                .inkSpot(columnSpot, LocalRestingInk.current)
                .reportLyricsSurface(
                    primary = detailPage == NowPlayingDetailPage.Lyrics,
                    landingFromTop = LyricsPageLandingFromTop,
                    clipLight = true,
                )
                // The page fades at its sides during the swipe; select mode's picked lines reach
                // into the margin, so the fade (and the swipe) step aside.
                .edgeFade(
                    start = if (lyricsSelection.active) 0.dp else pageInset,
                    end = if (lyricsSelection.active) 0.dp else pageInset,
                ),
        ) {
            RestingInkRegion(columnSpot) {
                HorizontalPager(
                    state = pagerState,
                    beyondViewportPageCount = 1,
                    // Focus holds the Lyrics page (its tabs have stepped away).
                    userScrollEnabled = !lyricsSelection.active && !inFocus,
                    modifier = Modifier.fillMaxSize(),
                ) { page ->
                    // Inset by what the edgeFade masks, so the fade lands in the gap.
                    detailPageContent(
                        NowPlayingDetailPage.entries[page],
                        Modifier
                            .fillMaxSize()
                            .padding(horizontal = pageInset)
                            .then(if (page == NowPlayingDetailPage.Lyrics.ordinal) focusInkLyrics else Modifier),
                    )
                }
            }
        }
    }
    // The spine's right column: the lyrics alone, always on screen.
    val lyricsPage: @Composable (Modifier) -> Unit = { lyricsModifier ->
        Box(
            modifier = lyricsModifier
                .inkSpot(columnSpot, LocalRestingInk.current)
                .reportLyricsSurface(
                    primary = true,
                    landingFromTop = LyricsPageLandingFromTop,
                    clipLight = true,
                )
                .edgeFade(
                    start = if (lyricsSelection.active) 0.dp else pageInset,
                    end = if (lyricsSelection.active) 0.dp else pageInset,
                ),
        ) {
            RestingInkRegion(columnSpot) {
                detailPageContent(
                    NowPlayingDetailPage.Lyrics,
                    Modifier
                        .fillMaxSize()
                        .padding(horizontal = pageInset)
                        .then(focusInkLyrics),
                )
            }
        }
    }
    // Ask or the write bar, without the Share beside it.
    val pageLeadFor: @Composable (NowPlayingDetailPage, Dp, Modifier) -> Unit = { detail, askFocusedHeight, lead ->
        if (detail == NowPlayingDetailPage.Note) {
            NoteWriteBar(
                state = noteBar,
                current = state.noteTarget(),
                positionMs = positionMs,
                onSave = onSaveNote,
                filledAtRest = true,
                // Dense: the keyboard leaves little height — Save at the line's end.
                inline = dense,
                focusGate = if (spineShown) {
                    leftPageOpen && detailPage == NowPlayingDetailPage.Note &&
                        noteFocusReached
                } else {
                    pagerState.settledPage == NowPlayingDetailPage.Note.ordinal
                },
                live = !spineShown || detailPage == NowPlayingDetailPage.Note,
                modifier = lead.padding(top = NoteWriteBarDefaults.TopGap),
            )
        } else {
            Box(modifier = lead, contentAlignment = Alignment.BottomStart) {
                AskGeminiBar(
                    askState = askState,
                    onSubmit = { question, attached ->
                        onAskQuestion(question, askContextOf(attached, state.lyrics, notesState, positionMs()))
                    },
                    attachable = remember(state.lyrics, notesState) { askAttachable(state.lyrics, notesState) },
                    onFocus = onAskBarFocused,
                    onCollapseRequest = onAskBarCollapseRequested,
                    onDismissError = onDismissAskError,
                    asked = aboutUiState.askedQuestions(),
                    aboutEntries = (aboutUiState as? AboutUiState.Ready)?.entries.orEmpty(),
                    focusedHeight = askFocusedHeight,
                    modifier = Modifier.testTag(PageAskTag),
                )
            }
        }
    }
    val pageShowsShare: (NowPlayingDetailPage) -> Boolean = { detail ->
        if (detail == NowPlayingDetailPage.Note) !noteBar.open else askState !is AskBarState.Focused
    }
    // The page's action row: the lyric keys (ending with Select), Ask with Share, the write bar
    // with Share — the same row as the single column's expanded page.
    // One page's actions: the lyric keys (ending with Select), Ask with Share, the write bar with Share.
    val pageActionFor: @Composable (NowPlayingDetailPage, Dp) -> Unit = { detail, askFocusedHeight ->
        when (detail) {
            NowPlayingDetailPage.Lyrics -> Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(keySize)
                    .graphicsLayer { alpha = lyricToolsAlpha }
                    .focusRetreat(chromeNow),
                contentAlignment = Alignment.CenterStart,
            ) {
                LyricsTools(
                    state = state,
                    selection = lyricsSelection,
                    modifier = Modifier.fillMaxWidth(),
                    searchBarState = lyricsSearchBarState,
                    canRecenter = !lyricsAutoScroll && hasSyncedLyrics,
                    onSearchClick = onOpenLyricsSearch,
                    onTranslateClick = onTranslateLyrics,
                    onRecenterClick = {
                        lyricsAutoScroll = true
                        lyricsRecenterTick += 1
                    },
                    onEditLyricsClick = { showApplyDialog = true },
                    onMessage = onLyricsMessage,
                    iconSize = keySize,
                    idle = lyricToolsIdle,
                )
            }
            else -> PageActionRow(
                share = pageShare(detail),
                showShare = pageShowsShare(detail),
                modifier = Modifier.fillMaxSize(),
            ) { lead -> pageLeadFor(detail, askFocusedHeight, lead) }
        }
    }
    val pageActions: @Composable (Modifier, () -> Dp, Dp) -> Unit = { actionsModifier, height, askFocusedHeight ->
        val lyricKeys = detailPage == NowPlayingDetailPage.Lyrics
        val open = if (dense) DenseActionsHeight else WideAccessoryHeight
        StageHeightSlot(
            height = height,
            alpha = { 1f },
            modifier = actionsModifier,
            clip = { !lyricKeys || lyricKeysClipped(height(), open, keySize) },
        ) {
            Box(
                modifier = Modifier
                    .then(
                        if (lyricKeys) {
                            // Faded here, as tall as they are: on the lower slot the fade's own layer cut their tops.
                            Modifier
                                .keepOpen(height, open)
                                .graphicsLayer { alpha = lyricKeysShown(height(), open, keySize) }
                        } else {
                            Modifier.fillMaxSize()
                        },
                    )
                    .edgeFade(start = pageInset, end = pageInset),
                contentAlignment = Alignment.BottomStart,
            ) {
                HorizontalPager(
                    state = accessoryPagerState,
                    userScrollEnabled = false,
                    beyondViewportPageCount = 1,
                    modifier = Modifier.fillMaxSize(),
                ) { page ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = pageInset),
                        contentAlignment = Alignment.BottomStart,
                    ) {
                        pageActionFor(NowPlayingDetailPage.entries[page], askFocusedHeight)
                    }
                }
            }
        }
    }
    // The row's height: small by default, Ask growing when focused; the lyric tools step away in
    // focus and when idle (the lyrics grow into their room). Read at layout: read here, every frame of
    // its spring recomposed the whole form.
    val noteBarHeight = noteBar.height(density) + NoteWriteBarDefaults.TopGap
    @Composable
    fun pageActionsHeight(askFocusedHeight: Dp, rest: Dp): () -> Dp {
        val target = when {
            detailPage == NowPlayingDetailPage.About && askState is AskBarState.Focused ->
                askFocusedHeight + AskBarFocusedSlack
            inFocus && detailPage == NowPlayingDetailPage.Lyrics -> 0.dp
            detailPage == NowPlayingDetailPage.Lyrics && lyricToolsIdle.idle -> 0.dp
            detailPage == NowPlayingDetailPage.Note -> noteBarHeight
            else -> rest
        }
        val height = animateDpAsState(
            targetValue = target,
            animationSpec = YoinMotion.defaultSpatialSpec(role = YoinMotionRole.Expressive),
            label = "twoColumnActionsHeight",
        )
        return remember(height) { { height.value } }
    }

    // ── The forms ────────────────────────────────────────────────────────

    BoxWithConstraints(
        // Edge-to-edge: the screen's gradient fills behind the system bars; each form insets its
        // own content (a blanket systemBars padding showed the window background as a band).
        modifier = modifier
            .fillMaxSize()
            // Focus at ease: the first tap anywhere only brings the controls back.
            .focusIdleWakeGuard(focusIdle, stageMode == NowPlayingStageMode.Immersive)
            .lyricToolsTouchTracker(lyricToolsIdle)
            .lyricToolsTouchTracker(focusIdle, wakeOnTapOnly = true)
            .lyricToolsTouchTracker(shelfHintIdle),
    ) {
        val stageHeight = maxHeight
        val stageWidth = maxWidth
        // Only the wide form has room for the spine; it syncs its pages where it decides.
        if (form != TwoColumnForm.Wide) pageSync(false)
        when (form) {
            TwoColumnForm.Wide -> {
                val layoutDirection = LocalLayoutDirection.current
                val frameInsets = stableSystemBars().only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
                val topInset = with(density) { frameInsets.getTop(density).toDp() }
                val sideInsets = with(density) {
                    (frameInsets.getLeft(density, layoutDirection) + frameInsets.getRight(density, layoutDirection)).toDp()
                }
                // A wide window (layout v4): the background stays full-bleed, the two columns
                // keep a centred maximum width and the cover grows with the height.
                val wide = NowPlayingStage.isWide(maxWidth.value)
                val contentWidth = minOf(maxWidth, NowPlayingStage.WIDE_MAX_CONTENT.dp)
                // The left stack is ALWAYS laid out at DualPaneStackWidth: the cover takes the
                // height the measured stack leaves, never the stack's width.
                // No lyrics (none found, or an instrumental): focus centres the left stack in the
                // window, the empty page stepping away (layout v4).
                // Lyrics that turn up late (or turn out to be none) shift between the two, never pop (YOI-47).
                val lyricsLaid = if (maxWidth > maxHeight) rememberFocusLyricsLaid(state.songId, hasSyncedLyrics, state.lyricsLoading) else 1f
                fun dualBudget(lyrics: Boolean, metrics: DualPaneMetrics) = resolveDualPaneBudget(
                    rowWidth = contentWidth - sideInsets - WideFramePadding * 2,
                    contentHeight = maxHeight - topInset,
                    barHeight = WideTopBarHeight,
                    metrics = metrics,
                    wide = wide,
                    lyrics = lyrics,
                    shelf = true,
                )
                // A window without a navigation bar (a desktop window, the upper half of a split) keeps the
                // bar's air under the title, or what a short one has of it before the title would leave the stack.
                val dualMetrics = remember(contentWidth, maxHeight, topInset, sideInsets, barMetrics, wide) {
                    WideBottomAir.map { barMetrics.copy(navBottom = maxOf(it, barMetrics.navBottom)) }
                        .firstOrNull { dualBudget(true, it).titleForm != DualPaneTitleForm.TopBar } ?: barMetrics
                }
                val navBottom = dualMetrics.navBottom
                val bottomBar = WindowInsets.navigationBars.union(WindowInsets(bottom = navBottom))
                val lyricBudget = remember(contentWidth, maxHeight, topInset, sideInsets, dualMetrics, wide) { dualBudget(true, dualMetrics) }
                val noLyricBudget = remember(contentWidth, maxHeight, topInset, sideInsets, dualMetrics, wide) { dualBudget(false, dualMetrics) }
                val budget = lyricBudget.copy(focusLift = lerpDp(noLyricBudget.focusLift, lyricBudget.focusLift, lyricsLaid))
                val cutout = WindowInsets.displayCutout
                val frameLeft = with(density) { frameInsets.getLeft(density, layoutDirection).toDp() }
                val contentLeft = (maxWidth - contentWidth) / 2 + frameLeft + WideFramePadding
                val solo = rememberFocusSolo(
                    width = maxWidth,
                    height = stageHeight,
                    textLeft = maxOf(contentLeft, with(density) { cutout.getLeft(density, layoutDirection).toDp() } + WideFramePadding),
                    textRight = maxOf(
                        (maxWidth - contentWidth) / 2 + sideInsets - frameLeft,
                        with(density) { cutout.getRight(density, layoutDirection).toDp() },
                    ) + WideFramePadding,
                    columnMin = FocusSoloColumnMin,
                )
                SideEffect { focusInkHost?.laySolo(solo, lyricsLaid) }
                val shelf = budget.shelf
                pageSync(shelf != null)
                // The resting slot shows the song's About (its facts, or the page): load it as the About
                // page would — without this it never had facts unless About had been opened (YOI-146).
                val shelfHost by rememberUpdatedState(shelfActions)
                DisposableEffect(shelf != null) {
                    shelfHost?.onAboutAtRest?.invoke(shelf != null)
                    onDispose { shelfHost?.onAboutAtRest?.invoke(false) }
                }
                // No shelf here (a window too short for it): About and Notes stay tabs beside the lyrics,
                // so the phone's Expanded stage has nothing to open.
                LaunchedEffect(shelf != null, stageMode) {
                    if (shelf == null && stageMode == NowPlayingStageMode.Expanded) {
                        onStageModeChange(NowPlayingStageMode.Compact)
                    }
                }
                // The left page (About / Notes, the phone's expanded page) over the resting left
                // column, on the stage's own detail progress (the host's stage spring).
                // Read per frame where it is drawn; composition only learns whether it shows.
                val leftPageShown by remember(resolvedStageProgress, shelf != null) {
                    derivedStateOf { shelf != null && resolvedStageProgress.detail > HiddenLayerVisibilityThreshold }
                }
                val leftPageNow: () -> Float = {
                    if (shelf != null) resolvedStageProgress.detail.coerceIn(0f, 1f) else 0f
                }
                // YOI-180: the page opens out of the shelf's line as the phone's does out of its block. What
                // rests goes first, what comes follows it, and the cover flies to the header between them.
                val restAway: () -> Float = { leftPageRestAway(leftPageNow()) }
                if (shelf != null) WarmCoverFlight(state.coverArtUrl, budget.rest.cover)
                val frame = remember { arrayOfNulls<LayoutCoordinates>(1) }
                var shelfSpan by remember { mutableStateOf<ClosedFloatingPointRange<Float>?>(null) }
                val centred = (1f - lyricsLaid) * focus
                val centredNow by rememberUpdatedState(centred)
                val restPose = budget.rest
                val focusPose = budget.focus
                // Focus v15: the stage's cover from this settled size, never from the cover in motion
                SideEffect { focusInkHost?.focusCoverSize = focusPose.cover.value }
                val titleInBar = budget.titleForm == DualPaneTitleForm.TopBar
                // A short window keeps its bar in focus: it carries the title. Elsewhere the bar
                // steps away and gives its height to the cover.
                val barStays by rememberUpdatedState(titleInBar)
                val barRetreat: () -> Float = { if (barStays) 0f else chromeNow() }
                val barShown = if (titleInBar) 1f else 1f - focus
                val focusLift = budget.focusLift * focus
                val actionsHeight = pageActionsHeight(AskBarFocusedHeight, WideAccessoryHeight)
                // With the shelf the right column's foot is the lyric keys alone.
                val lyricKeysHeight by animateDpAsState(
                    targetValue = if (inFocus || lyricToolsIdle.idle) 0.dp else WideAccessoryHeight,
                    animationSpec = YoinMotion.defaultSpatialSpec(role = YoinMotionRole.Expressive),
                    label = "twoColumnLyricKeysHeight",
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxHeight()
                        .widthIn(max = contentWidth)
                        .windowInsetsPadding(frameInsets)
                        .padding(
                            start = WideFramePadding,
                            end = WideFramePadding,
                            top = budget.frameTop,
                            bottom = budget.frameBottom,
                        )
                        .onPlaced { frame[0] = it },
                ) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        // Full-width "NOW PLAYING" row spanning both columns.
                        RestingInkRegion(barSpot) {
                            WideTopBar(
                                state = state,
                                dismissFraction = dismissFraction,
                                // "Title - Artist" under the label when the window is too short for the
                                // title block (focus keeps the title in place).
                                subline = { if (titleInBar) 1f else 0f },
                                // Its back steps out of focus first, like the system back.
                                onBack = onBack,
                                onAlbumClick = onAlbumClick,
                                onArtistClick = onArtistClick,
                                onPlaylistClick = onPlaylistClick,
                                onBlendClick = onBlendClick,
                                // The left page brings the phone's own header (back, docked cover, label).
                                leadingAway = restAway,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(
                                        if (titleInBar) {
                                            Modifier
                                        } else {
                                            Modifier
                                                .height(WideTopBarHeight * barShown)
                                                .clipToBounds()
                                                .wrapContentHeight(Alignment.Bottom, unbounded = true)
                                        },
                                    )
                                    .focusRetreat(barRetreat)
                                    .inkSpot(barSpot, LocalRestingInk.current),
                                // The queue / devices / write icons at the bar's end (owner
                                // 2026-11-06: 「左下角的三个按钮移到右上角」).
                                trailingAction = topIcons,
                            )
                        }
                        Spacer(modifier = Modifier.height(budget.barGap * barShown))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .backPreviewTransform(backPreview),
                        ) {
                            // LEFT (owner 2026-11-06, prototype v10): the cover with the rating column
                            // at its right, the controls under them, the title set at the bottom. It
                            // steps aside while the left page is open.
                            val slotWidth = lerpDp(restPose.slot, focusPose.slot, focus)
                            // the keys and the title, on their way into the one column beside the cover
                            val inColumn = Modifier
                                .offset(x = (solo.columnX - contentLeft) * solo.moved(centred))
                                .wrapContentWidth(Alignment.Start, unbounded = true)
                                .width(lerpDp(slotWidth, solo.columnWidth, solo.moved(centred)))
                                .graphicsLayer { alpha = solo.shown(centred) }
                            Column(
                                modifier = Modifier
                                    .zIndex(centred)
                                    .width(slotWidth + WideColumnGap)
                                    .fillMaxHeight()
                                    .padding(end = WideColumnGap)
                                    // Clears the nav bar like the right column's tools.
                                    .windowInsetsPadding(bottomBar.only(WindowInsetsSides.Bottom))
                                    .graphicsLayer { alpha = 1f - restAway() }
                                    .retreatInput(leftPageNow),
                                horizontalAlignment = Alignment.Start,
                            ) {
                                Spacer(modifier = Modifier.height(focusLift))
                                // Only the art crosses the screen: the rest keeps the title's reading edge.
                                val coverTop = topInset + budget.frameTop + (WideTopBarHeight + budget.barGap) * barShown + focusLift
                                Box(Modifier.givesHeight(centred)) {
                                    coverWithRating(
                                        lerpDp(restPose.cover, focusPose.cover, focus),
                                        lerpDp(restPose.ratingSide, focusPose.ratingSide, focus),
                                        restPose.slot - restPose.cover - DualPaneRatingColumn,
                                        soloArtwork(solo.cover, contentLeft, coverTop, centred)
                                            // The flight carries the cover from its first frame to the header.
                                            .graphicsLayer { alpha = if (leftPageShown) 0f else 1f },
                                    )
                                }
                                Spacer(
                                    modifier = Modifier.height(
                                        lerpDp(restPose.coverToTransport, focusPose.coverToTransport, focus),
                                    ),
                                )
                                // About and Notes where the phone column sets its page: between the
                                // cover and the controls (owner 2026-12-03), the room the stack leaves.
                                // Focus folds it away and the room goes back under the controls.
                                val shelfShare = (1f - focus).coerceIn(ShelfWeightFloor, 1f)
                                if (shelf != null) {
                                    val tickerFacts = remember(spineItems) { tickerItems(spineItems) }
                                    val slot = shelfSlot(shelf, tickerFacts) ?: ShelfSlot.Hint
                                    // No facts on the one line: a faint hint fades in once per open,
                                    // after a while without a touch (51, YOI-146).
                                    val hintEligible = shelfHintEligible(
                                        slot = slot,
                                        shelf = shelfActions,
                                        resting = stageMode == NowPlayingStageMode.Compact,
                                    )
                                    LyricToolsIdleEffect(shelfHintIdle, hintEligible, ShelfHintIdleMs)
                                    LaunchedEffect(hintEligible, shelfHintIdle.idle, state.songId) {
                                        if (hintEligible && shelfHintIdle.idle) shelfActions?.claimHint?.invoke(state.songId)
                                    }
                                    TwoColumnShelf(
                                        slot = slot,
                                        hintShown = shelfActions?.hintShownFor == state.songId,
                                        tickerFacts = tickerFacts,
                                        besideSpine = spineBand(restPose.slot - restPose.cover - DualPaneRatingColumn) >=
                                            SpineMinWidth,
                                        spineCurrent = { spineCurrent.value },
                                        state = state,
                                        positionMs = positionMs,
                                        aboutUiState = aboutUiState,
                                        notes = notesState,
                                        initialPage = if (detailPage.opensSpine) detailPage else NowPlayingDetailPage.About,
                                        onRetryFetchSongInfo = onRetryFetchSongInfo,
                                        onOpen = { page ->
                                            onDetailPageChange(page)
                                            onStageModeChange(NowPlayingStageMode.Expanded)
                                        },
                                        onWriteNote = {
                                            noteBar.requestWriting()
                                            onDetailPageChange(NowPlayingDetailPage.Note)
                                            onStageModeChange(NowPlayingStageMode.Expanded)
                                        },
                                        modifier = Modifier
                                            .weight(shelfShare)
                                            .width(slotWidth)
                                            .onGloballyPositioned { c ->
                                                val box = frame[0]?.takeIf { it.isAttached } ?: return@onGloballyPositioned
                                                val top = box.localPositionOf(c, Offset.Zero).y
                                                shelfSpan = top..(top + c.size.height)
                                            }
                                            .clipToBounds()
                                            .graphicsLayer { alpha = 1f - chromeNow() }
                                            .retreatInput(chromeNow),
                                    )
                                    Spacer(modifier = Modifier.height(shelf.gap * (1f - focus)))
                                }
                                // Without lyrics the keys come down to the title, over the About facts.
                                val under = if (shelf != null) focus else 1f
                                if (centred > 0f) Spacer(Modifier.weight((under * centred).coerceAtLeast(ShelfWeightFloor)))
                                transport(inColumn)
                                // The title sinks to the bottom (owner 2026-11-06 「文字优先靠下」).
                                Spacer(
                                    modifier = Modifier.weight((under * (1f - centred)).coerceIn(ShelfWeightFloor, 1f)),
                                )
                                Spacer(modifier = Modifier.height(FocusSoloAboutHeight.dp * centred))
                                if (!titleInBar) {
                                    Spacer(modifier = Modifier.height(restPose.transportToTitle))
                                    WideTitleBlock(
                                        state = state,
                                        twoLines = budget.titleForm == DualPaneTitleForm.TwoLines,
                                        albumRoute = albumRoute,
                                        artistRoute = artistRoute,
                                        // Focus v15 keeps the About facts above it (under the cover)
                                        modifier = inColumn.reportFocusTitle(
                                            focusInkHost, state, MaterialTheme.typography.headlineMedium, MaterialTheme.typography.titleMedium,
                                        ),
                                    )
                                }
                                Spacer(modifier = Modifier.height(focusLift))
                            }
                            // RIGHT: the tabs, the page, its action row; with the shelf, the lyrics alone.
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .graphicsLayer { alpha = 1f - centred }
                                    .retreatInput { centredNow }
                                    // Idle tools collapse their slot and the lyrics grow into it: the
                                    // first tap there only wakes the tools.
                                    .lyricToolsWakeGuard(
                                        state = lyricToolsIdle,
                                        enabled = (shelf != null || detailPage == NowPlayingDetailPage.Lyrics) && !inFocus,
                                        band = WideAccessoryHeight + navBottom,
                                    ),
                            ) {
                                if (shelf == null) {
                                    RestingInkRegion(tabsSpot) {
                                        tabs(
                                            Modifier
                                                .padding(start = pageInset)
                                                .focusRetreat(chromeNow)
                                                .inkSpot(tabsSpot, LocalRestingInk.current),
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(12.dp))
                                }
                                // A wide window's broad column sets the lyrics a type step up.
                                CompositionLocalProvider(LocalLyricsLargeType provides wide) {
                                    if (shelf == null) {
                                        pager(Modifier.weight(1f).fillMaxWidth())
                                    } else {
                                        lyricsPage(Modifier.weight(1f).fillMaxWidth())
                                    }
                                }
                                Spacer(modifier = Modifier.height(12.dp))
                                if (shelf == null) {
                                    pageActions(
                                        Modifier
                                            .fillMaxWidth()
                                            .windowInsetsPadding(bottomBar.only(WindowInsetsSides.Bottom))
                                            .imePadding(),
                                        actionsHeight,
                                        AskBarFocusedHeight,
                                    )
                                } else {
                                    StageHeightSlot(
                                        height = { lyricKeysHeight },
                                        alpha = { 1f },
                                        clip = { lyricKeysClipped(lyricKeysHeight, WideAccessoryHeight, keySize) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .windowInsetsPadding(bottomBar.only(WindowInsetsSides.Bottom)),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .keepOpen({ lyricKeysHeight }, WideAccessoryHeight)
                                                .graphicsLayer { alpha = lyricKeysShown(lyricKeysHeight, WideAccessoryHeight, keySize) }
                                                .padding(horizontal = pageInset),
                                            contentAlignment = Alignment.BottomStart,
                                        ) {
                                            pageActionFor(NowPlayingDetailPage.Lyrics, AskBarFocusedHeight)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    // The left page: the phone's expanded About / Notes page over the left column
                    // (its header with the back arrow and docked cover, the two tabs, the page, the
                    // title, Ask or the write bar at its foot). Composed only while it shows.
                    if (shelf != null && (leftPageOpen || leftPageShown)) {
                        TwoColumnLeftPage(
                            state = state,
                            page = if (detailPage.opensSpine) detailPage else NowPlayingDetailPage.About,
                            dismissFraction = dismissFraction,
                            onBack = { if (!onStageBack()) onStageModeChange(NowPlayingStageMode.Compact) },
                            arrowPreview = { backPreview.collapseArrow.value },
                            opened = leftPageNow,
                            origin = { shelfSpan },
                            onSelect = onDetailPageChange,
                            onAlbumClick = onAlbumClick,
                            onArtistClick = onArtistClick,
                            onPlaylistClick = onPlaylistClick,
                            onBlendClick = onBlendClick,
                            albumRoute = albumRoute,
                            artistRoute = artistRoute,
                            actionsHeight = actionsHeight,
                            pageContent = { tab ->
                                detailPageContent(tab, Modifier.fillMaxSize())
                            },
                            share = pageShare,
                            showsShare = pageShowsShare,
                            writing = noteBar.open,
                            actions = { tab, lead -> pageLeadFor(tab, AskBarFocusedHeight, lead) },
                            modifier = Modifier
                                .width(restPose.slot)
                                .fillMaxHeight()
                                .backPreviewTransform(backPreview)
                                .retreatInput { 1f - leftPageNow() },
                        )
                        // On the page's own layer, so a back preview moves the two as one.
                        Box(
                            modifier = Modifier
                                .width(restPose.slot)
                                .fillMaxHeight()
                                .backPreviewTransform(backPreview),
                        ) {
                            CoverTransitionOverlay(
                                coverArtUrl = state.coverArtUrl,
                                progress = leftPageNow,
                                startX = { 0.dp },
                                startY = WideTopBarHeight + budget.barGap,
                                startSize = restPose.cover,
                                endX = { WideDockedCoverX },
                                // The docked cover's 48dp slot is as tall as this bar.
                                endY = (WideTopBarHeight - DockedCoverSlot) / 2,
                                endSize = 44.dp,
                            )
                        }
                    }
                }
            }
            TwoColumnForm.Dense -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    // The cover side also clears the camera cutout (a cover under the hole reads
                    // as damage); the far edge clears it in the right column.
                    .windowInsetsPadding(
                        stableSystemBars().union(WindowInsets.displayCutout.only(WindowInsetsSides.Start)),
                    )
                    .padding(horizontal = DenseFramePadding, vertical = DenseFrameVertical),
            ) {
                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val endCutout = WindowInsets.displayCutout.only(WindowInsetsSides.End).asPaddingValues()
                        .calculateEndPadding(LocalLayoutDirection.current)
                    val typography = MaterialTheme.typography
                    val artistLine = typography.labelLarge.setLineDp(density)
                    val titleRow = typography.titleLarge.setLineDp(density) + artistLine
                    val lyricsLaid = if (maxWidth > maxHeight) rememberFocusLyricsLaid(state.songId, hasSyncedLyrics, state.lyricsLoading) else 1f
                    val centred = (1f - lyricsLaid) * focus
                    val centredNow by rememberUpdatedState(centred)
                    val controls = titleRow + DenseTitleToProgress + shortFocusControlsHeight(DenseControlSize)
                    val geometry = remember(maxWidth, maxHeight, endCutout, controls) {
                        resolveDenseTwoColumn(
                            rowWidth = maxWidth - endCutout,
                            height = maxHeight,
                            controls = controls,
                            controlsAtEase = titleRow,
                        )
                    }
                    // The open Ask card takes what the right column leaves under its top row (one line,
                    // or two where the tabs dropped under it).
                    var topRowHeight by remember { mutableStateOf(DenseTopRowHeight) }
                    val askFocusedHeight = (maxHeight - topRowHeight - DenseRowGap * 2 - AskBarFocusedSlack)
                        .coerceIn(0.dp, AskBarFocusedHeight)
                    val actionsHeight = pageActionsHeight(askFocusedHeight, DenseActionsHeight)
                    // Keep the lyric column fixed. Only the left stack moves as the keys fade.
                    val ease = atEase.coerceIn(0f, 1f)
                    val inkSide = lerpDp(geometry.focusCover, geometry.easeCover, ease)
                    val coverSide = lerpDp(geometry.restCover, geometry.focusCover, focus) +
                        (geometry.easeCover - geometry.focusCover) * ease
                    val direction = LocalLayoutDirection.current
                    val insets = stableSystemBars().union(WindowInsets.displayCutout.only(WindowInsetsSides.Start)).asPaddingValues()
                    val contentLeft = insets.calculateStartPadding(direction) + DenseFramePadding
                    val solo = rememberFocusSolo(
                        width = stageWidth,
                        height = stageHeight,
                        textLeft = contentLeft,
                        textRight = insets.calculateEndPadding(direction) + DenseFramePadding + endCutout,
                        columnMin = FocusSoloDenseColumnMin,
                    )
                    SideEffect {
                        focusInkHost?.laySolo(solo, lyricsLaid)
                        focusInkHost?.focusCoverSize = inkSide.value
                    }
                    val moved = solo.moved(centred)
                    val columnX = (solo.columnX - contentLeft) * moved
                    val columnWidth = lerpDp(geometry.leftWidth, solo.columnWidth, moved)
                    // Without lyrics the keys stand over the title, not under it: they never cross it, but go and
                    // come up in their other place.
                    val keysOver = centred >= 0.5f
                    // Focus sets a long artist whole, on two lines where they hold it: the title goes up by one.
                    val twoLines = rememberArtistSecondLine(state.artist, typography.labelLarge, geometry.leftWidth) * lyricsLaid +
                        rememberArtistSecondLine(state.artist, typography.labelLarge, solo.columnWidth) * (1f - lyricsLaid)
                    val second = if (controls + artistLine <= maxHeight * DenseTitleShare) twoLines * focus else 0f
                    val titleBlock = titleRow + artistLine * second
                    val titleScale = focusShortTitleScale(
                        typography.titleLarge, density, focusInkHost?.lyricTypeDp ?: Float.NaN, stageHeight, focus * lyricsLaid,
                    )
                    val keysLift = titleBlock + FocusSoloAboutHeight.dp + DenseTitleToProgress + 8.dp
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .backPreviewTransform(backPreview),
                    ) {
                        Box(
                            modifier = Modifier
                                .width(geometry.leftWidth)
                                .fillMaxHeight()
                                .zIndex(centred),
                        ) {
                            Box(Modifier.align(Alignment.TopStart).fillMaxWidth()) {
                                coverWithRating(
                                    coverSide,
                                    lerpDp(DualPaneRatingSide, 0.dp, focus),
                                    geometry.leftWidth - geometry.restCover - DualPaneRatingColumn,
                                    soloArtwork(solo.cover, contentLeft, insets.calculateTopPadding() + DenseFrameVertical, centred),
                                )
                            }
                            DenseTitleBlock(
                                state = state,
                                albumRoute = albumRoute,
                                artistRoute = artistRoute,
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .offset(x = columnX, y = -(controls - titleRow) * (1f - ease) * (1f - moved))
                                    .wrapContentWidth(Alignment.Start, unbounded = true)
                                    .width(columnWidth)
                                    .height(titleBlock)
                                    .graphicsLayer { alpha = solo.shown(centred) }
                                    .reportFocusTitle(focusInkHost, state, typography.titleLarge, typography.labelLarge, titleScale),
                                titleLast = moved,
                                titleScale = titleScale,
                                second = second,
                            )
                            transport(
                                Modifier
                                    .align(Alignment.BottomStart)
                                    .offset(x = columnX, y = if (keysOver) -keysLift else 0.dp)
                                    .wrapContentWidth(Alignment.Start, unbounded = true)
                                    .width(columnWidth)
                                    .graphicsLayer { alpha = minOf(solo.shown(centred), abs(2f * centred - 1f)) },
                            )
                        }
                        Spacer(modifier = Modifier.width(DenseColumnGap))
                        // RIGHT: one top row (back, album, tabs, icons), the page, its actions.
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .graphicsLayer { alpha = 1f - centred }
                                .retreatInput { centredNow }
                                .padding(end = endCutout)
                                .lyricToolsWakeGuard(
                                    state = lyricToolsIdle,
                                    enabled = detailPage == NowPlayingDetailPage.Lyrics && !inFocus,
                                    band = DenseActionsHeight,
                                ),
                        ) {
                            RestingInkRegion(barSpot) {
                                DenseTopRow(
                                    back = {
                                        IconButton(onClick = onBack, modifier = Modifier.size(DenseTopRowHeight).handPointer()) {
                                            Icon(
                                                imageVector = YoinSymbols.ChevronDown,
                                                contentDescription = stringResource(R.string.np_cd_wide_close),
                                                tint = roomInk().quiet,
                                                modifier = Modifier.graphicsLayer { rotationZ = 180f * dismissFraction() },
                                            )
                                        }
                                    },
                                    label = {
                                        PlayingFromLabel(
                                            activityContext = state.activityContext,
                                            temporary = state.temporary,
                                            fallbackAlbumName = state.albumName,
                                            onAlbumClick = onAlbumClick,
                                            onArtistClick = onArtistClick,
                                            onPlaylistClick = onPlaylistClick,
                                            onBlendClick = onBlendClick,
                                            nameOnly = true,
                                        )
                                    },
                                    tabs = { tabs(Modifier) },
                                    icons = topIcons,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .onSizeChanged { topRowHeight = with(density) { it.height.toDp() } }
                                        .focusRetreat(chromeNow)
                                        .inkSpot(barSpot, LocalRestingInk.current),
                                )
                            }
                            Spacer(modifier = Modifier.height(DenseRowGap))
                            pager(Modifier.weight(1f).fillMaxWidth())
                            Spacer(modifier = Modifier.height(DenseRowGap))
                            pageActions(Modifier.fillMaxWidth().imePadding(), actionsHeight, askFocusedHeight)
                        }
                    }
                }
            }
            TwoColumnForm.Hinge -> {
                // Split on the physical hinge (window coordinates → this body's), or in half when
                // the bounds are missing; the fold itself stays empty.
                val hinge = LocalYoinWindowInfo.current.hingeBounds
                var windowTop by remember { mutableFloatStateOf(0f) }
                val totalHeight = maxHeight
                val topHeight = hinge?.let { with(density) { (it.top - windowTop).toDp() } }
                    ?.coerceIn(0.dp, totalHeight) ?: (totalHeight / 2)
                val hingeGap = hinge?.let { with(density) { it.height.toDp() } }?.coerceAtLeast(0.dp) ?: 0.dp
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .onPlaced { windowTop = it.positionInWindow().y },
                ) {
                    // ABOVE the hinge, upright: the top bar, the cover and its rating column, the
                    // title, the tabs and the page.
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(topHeight)
                            .windowInsetsPadding(
                                stableSystemBars().only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                            )
                            .padding(start = WideFramePadding, end = WideFramePadding, top = 8.dp, bottom = 12.dp),
                    ) {
                        RestingInkRegion(barSpot) {
                            WideTopBar(
                                state = state,
                                dismissFraction = dismissFraction,
                                subline = { 0f },
                                onBack = onBack,
                                onAlbumClick = onAlbumClick,
                                onArtistClick = onArtistClick,
                                onPlaylistClick = onPlaylistClick,
                                onBlendClick = onBlendClick,
                                modifier = Modifier.fillMaxWidth().inkSpot(barSpot, LocalRestingInk.current),
                                trailingAction = topIcons,
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        BoxWithConstraints(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                        ) {
                            val coverSide = minOf(maxHeight, maxWidth * HingeCoverShare - DualPaneRatingSide)
                                .coerceAtLeast(0.dp)
                            Row(modifier = Modifier.fillMaxSize()) {
                                coverWithRating(coverSide, DualPaneRatingSide, 0.dp)
                                Spacer(modifier = Modifier.width(WideColumnGap - pageInset))
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight(),
                                ) {
                                    HingeTitleBlock(
                                        state = state,
                                        albumRoute = albumRoute,
                                        artistRoute = artistRoute,
                                        modifier = Modifier.padding(horizontal = pageInset),
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    RestingInkRegion(tabsSpot) {
                                        tabs(Modifier.padding(start = pageInset).inkSpot(tabsSpot, LocalRestingInk.current))
                                    }
                                    Spacer(modifier = Modifier.height(4.dp))
                                    pager(Modifier.weight(1f).fillMaxWidth())
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(hingeGap))
                    // BELOW it, flat: the controls and the page's actions — the standard 56dp keys.
                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .windowInsetsPadding(
                                stableSystemBars().only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal),
                            )
                            .padding(horizontal = WideFramePadding, vertical = 16.dp),
                    ) {
                        val transportHeight = playbackControlsHeight(56.dp, labelsBeside = true)
                        val askFocusedHeight = (maxHeight - transportHeight - HingeDeckGap - AskBarFocusedSlack)
                            .coerceIn(0.dp, AskBarFocusedHeight)
                        val actionsHeight = pageActionsHeight(askFocusedHeight, WideAccessoryHeight)
                        Column(modifier = Modifier.fillMaxSize()) {
                            transport(Modifier.fillMaxWidth())
                            Spacer(modifier = Modifier.heightIn(min = HingeDeckGap).weight(1f))
                            pageActions(Modifier.fillMaxWidth().imePadding(), actionsHeight, askFocusedHeight)
                        }
                    }
                }
            }
        }
    }

    TwoColumnSheets(
        state = state,
        lyricsSearchBarState = lyricsSearchBarState,
        lyricsSearchState = lyricsSearchState,
        onLyricsSearchQueryChange = onLyricsSearchQueryChange,
        onSearchLyrics = onSearchLyrics,
        onApplyLyricsSearchResult = onApplyLyricsSearchResult,
        onRestoreOriginalLyrics = onRestoreOriginalLyrics,
        onDismissLyricsSearch = onDismissLyricsSearch,
        showApplyDialog = showApplyDialog,
        onDismissApplyDialog = { showApplyDialog = false },
        onApplyLyrics = onApplyLyrics,
        showQueue = queueSheet.open,
        onDismissQueue = { queueSheet.setOpen(false) },
        onSkipToQueueItem = onSkipToQueueItem,
        queueEditor = queueEditor,
        showDevices = showDevicesSheet,
        onDismissDevices = { showDevicesSheet = false },
        devicesState = devicesState,
        onRefreshDevices = onRefreshDevices,
        onSelectDevice = onSelectDevice,
    )
}

/** The lyrics search, the lyrics editor, the queue and the devices, over any two-column form. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TwoColumnSheets(
    state: NowPlayingUiState.Playing,
    lyricsSearchBarState: SearchBarState,
    lyricsSearchState: LyricsSearchState,
    onLyricsSearchQueryChange: (String) -> Unit,
    onSearchLyrics: (String) -> Unit,
    onApplyLyricsSearchResult: (LyricsSearchResultUi) -> Unit,
    onRestoreOriginalLyrics: () -> Unit,
    onDismissLyricsSearch: () -> Unit,
    showApplyDialog: Boolean,
    onDismissApplyDialog: () -> Unit,
    onApplyLyrics: (String) -> Unit,
    showQueue: Boolean,
    onDismissQueue: () -> Unit,
    onSkipToQueueItem: (QueueRow) -> Unit,
    queueEditor: QueueEditActions,
    showDevices: Boolean,
    onDismissDevices: () -> Unit,
    devicesState: DevicesSheetState,
    onRefreshDevices: () -> Unit,
    onSelectDevice: (YoinDevice) -> Unit,
) {
    LyricsSearchSheet(
        searchBarState = lyricsSearchBarState,
        state = lyricsSearchState,
        onQueryChange = onLyricsSearchQueryChange,
        onSearch = onSearchLyrics,
        onSelect = onApplyLyricsSearchResult,
        onRestoreOriginal = onRestoreOriginalLyrics,
        onDismiss = onDismissLyricsSearch,
    )
    if (showApplyDialog) {
        LyricsApplyDialog(
            initialText = remember(state.songId, state.lyrics) { state.lyrics.toEditableLyricsText() },
            onDismiss = onDismissApplyDialog,
            onApply = { rawLyrics ->
                onDismissApplyDialog()
                onApplyLyrics(rawLyrics)
            },
        )
    }
    val afterQueue = remember { SheetAfter() }
    SheetPresence(state.takeIf { showQueue }, whenGone = afterQueue) { shown ->
        ProvideYoinMotionRole(role = YoinMotionRole.Standard) {
            QueueSheet(
                queue = shown.queue,
                currentIndex = shown.currentQueueIndex,
                upcoming = shown.upcomingQueue,
                activityContext = shown.activityContext,
                isPlaying = shown.isPlaying,
                edit = shown.queueEdit,
                shuffling = shown.playMode.shuffle,
                onItemClick = { row ->
                    onDismissQueue()
                    afterQueue.put { onSkipToQueueItem(row) }
                },
                editor = queueEditor,
                onDismiss = onDismissQueue,
            )
        }
    }
    SheetPresence(showDevices) {
        ProvideYoinMotionRole(role = YoinMotionRole.Standard) {
            DevicesSheet(
                providerId = devicesState.providerId,
                devices = devicesState.devices.localizedForSheet(),
                loading = devicesState.loading,
                busyDeviceId = devicesState.busyDeviceId,
                errorMessage = devicesState.errorMessage?.asString(),
                onRefresh = onRefreshDevices,
                onSelect = onSelectDevice,
                onDismiss = onDismissDevices,
            )
        }
    }
}

/** A title, artist or album line that goes to its page: the route stretch, no ripple. */
private fun Modifier.routeTap(route: NowPlayingRouteInteraction?): Modifier = if (route == null) {
    this
} else {
    graphicsLayer {
        scaleX = route.scaleX
        transformOrigin = TransformOrigin(0f, 0.5f)
    }
        .pointerPressPreview(route.interactionSource)
        .noRippleClickable(interactionSource = route.interactionSource, onClick = route.onClick)
}

/** The Wide left column's foot: the artist (with the quality tags) over the title. */
/**
 * The two-column player's resting About / Notes (owner 2026-12-03: 「参考直板机的 Lyrics」): the
 * phone column's resting page block, between the cover and the controls. With room ([ShelfSlot.Block]),
 * the phone's text tabs (About, Note) over its resting pages, swiped between like the phone's
 * pager; a tab picks the page, a tap on the page opens it ([onOpen]) as the left page. Short of room,
 * one line ([slot]): the spine's facts turning on it (owner 2026-12-06, YOI-5), a tap opening About; with
 * no facts (the song's About not parsed), a faint hint once per open ([hintShown], YOI-146: never the
 * About / Note tab row), a tap opening About.
 */
@Composable
private fun TwoColumnShelf(
    slot: ShelfSlot,
    hintShown: Boolean,
    tickerFacts: List<SpineItem>,
    besideSpine: Boolean,
    spineCurrent: () -> Int?,
    state: NowPlayingUiState.Playing,
    positionMs: () -> Long,
    aboutUiState: AboutUiState,
    notes: List<SongNote>,
    initialPage: NowPlayingDetailPage,
    onRetryFetchSongInfo: () -> Unit,
    onOpen: (NowPlayingDetailPage) -> Unit,
    onWriteNote: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (slot == ShelfSlot.Ticker) {
        Box(modifier = modifier.testTag(TwoColumnShelfTag), contentAlignment = Alignment.CenterStart) {
            NowPlayingSpineTicker(
                items = tickerFacts,
                songKey = state.songId,
                onOpen = { onOpen(NowPlayingDetailPage.About) },
                besideSpine = besideSpine,
                spineCurrent = spineCurrent,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = TopBarTouchHeight),
            )
        }
        return
    }
    if (slot == ShelfSlot.Hint) {
        Box(modifier = modifier.testTag(TwoColumnShelfTag), contentAlignment = Alignment.CenterStart) {
            ShelfHintLine(
                shown = hintShown,
                onOpen = { onOpen(NowPlayingDetailPage.About) },
                modifier = Modifier.heightIn(min = TopBarTouchHeight),
            )
        }
        return
    }
    val pagerState = rememberPagerState(initialPage = ShelfPages.indexOf(initialPage).coerceAtLeast(0)) { ShelfPages.size }
    val scope = rememberCoroutineScope()
    Column(modifier = modifier.testTag(TwoColumnShelfTag)) {
        CompactTextTabs(
            selected = ShelfPages[pagerState.targetPage],
            onSelect = { page -> scope.launch { pagerState.settleToPage(ShelfPages.indexOf(page)) } },
            pages = ShelfPages,
            modifier = Modifier.height(ShelfTabRow),
        )
        Spacer(modifier = Modifier.height(ShelfTabGap))
        HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = 1,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) { index ->
            val page = ShelfPages[index]
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .tapWithoutConsumingDrag(enabled = true) { onOpen(page) },
            ) {
                CompactDetailPage(
                    page = page,
                    state = state,
                    positionMs = positionMs,
                    aboutUiState = aboutUiState,
                    notes = notes,
                    immersiveProgress = NoFocus,
                    onRetryFetchSongInfo = onRetryFetchSongInfo,
                    onWriteNote = onWriteNote,
                    aboutScrollEnabled = pagerState.settledPage == index,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

/**
 * The one-line slot's hint (51, YOI-146: 「点击此处以展开关于/笔记」): quiet text that fades in on the
 * effects spring when [shown], a tap opening About / Notes. Nothing — and nothing to tap — before.
 */
@Composable
private fun ShelfHintLine(
    shown: Boolean,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val alpha by animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = YoinMotion.defaultEffectsSpec(role = YoinMotionRole.Standard),
        label = "shelfHint",
    )
    if (!shown && alpha <= 0f) return
    val haptics = rememberYoinHaptics()
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .testTag(ShelfHintTag)
            .graphicsLayer { this.alpha = alpha }
            .semantics(mergeDescendants = true) { role = Role.Button }
            .pointerPressPreview(interaction)
            .noRippleClickable(interactionSource = interaction, enabled = shown) {
                haptics.performClick()
                onOpen()
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            text = stringResource(R.string.np_shelf_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = ShelfHintEmphasis),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** The hint is low emphasis: the variant ink, faded further. */
private const val ShelfHintEmphasis = 0.6f

/** Test tag of the one-line slot's About hint. */
internal const val ShelfHintTag = "np_shelf_hint"

private val ShelfPages = listOf(NowPlayingDetailPage.About, NowPlayingDetailPage.Note)
private val ShelfTabRow = 30.dp
private val ShelfTabGap = 4.dp

/** A Column weight can't be 0: the share the shelf (or the room under the controls) keeps at the least. */
private const val ShelfWeightFloor = 0.0001f

/** Test tag of the stage top bar's back button: the arrow and, on an expanded page, the docked cover (YOI-62). */
internal const val StageBackTargetTag = "np_stage_back_target"

/** Test tag of the docked cover inside [StageBackTargetTag]. */
internal const val StageDockedCoverTag = "np_stage_docked_cover"

/** Test tag of the two-column player's resting About / Notes. */
internal const val TwoColumnShelfTag = "np_two_column_shelf"

/**
 * The two-column player's left page (owner 2026-12-03): About or Notes over the left column, built
 * from the phone's expanded page — its header (the back arrow, the docked cover, Playing from), the
 * button-group tabs (About and Note only: the lyrics stay on the right), the page, the hero title,
 * and the page's action row (Ask, or the write bar, with Share) at the foot. [pageContent] and
 * [actions] are the same page and bar the phone shows; [actionsHeight] the row's animated height;
 * [writing] the write bar is an open card, not its resting pill.
 *
 * It opens as the phone's does (YOI-180): out of the shelf's line ([origin]) to the whole column as [opened]
 * goes to 1, its tabs and page rising from there, while the cover flies to the header.
 */
@Composable
private fun TwoColumnLeftPage(
    state: NowPlayingUiState.Playing,
    page: NowPlayingDetailPage,
    dismissFraction: () -> Float,
    onBack: () -> Unit,
    arrowPreview: () -> Float,
    // How open the page is (0..1), and the shelf's span down the column it opens from, in px: read as it draws.
    opened: () -> Float,
    origin: () -> ClosedFloatingPointRange<Float>?,
    onSelect: (NowPlayingDetailPage) -> Unit,
    onAlbumClick: (String) -> Unit,
    onArtistClick: (String) -> Unit,
    onPlaylistClick: (String) -> Unit,
    onBlendClick: ((String) -> Unit)? = null,
    albumRoute: NowPlayingRouteInteraction?,
    artistRoute: NowPlayingRouteInteraction?,
    actionsHeight: () -> Dp,
    pageContent: @Composable (NowPlayingDetailPage) -> Unit,
    share: (NowPlayingDetailPage) -> PageShare,
    showsShare: (NowPlayingDetailPage) -> Boolean,
    writing: Boolean,
    actions: @Composable (NowPlayingDetailPage, Modifier) -> Unit,
    modifier: Modifier = Modifier,
) {
    val metrics = rememberStageColumnMetrics(width = DualPaneStackWidth, controlSize = YoinTokens.NowPlaying.CONTROL_SIZE.dp)
    // The line as the block under the header has it.
    val belowBar: Density.() -> ClosedFloatingPointRange<Float>? = {
        origin()?.let { it.start - WideTopBarHeight.toPx()..it.endInclusive - WideTopBarHeight.toPx() }
    }
    Column(modifier = modifier.testTag(TwoColumnLeftPageTag)) {
        StageTopBar(
            state = state,
            stageMode = NowPlayingStageMode.Expanded,
            detailProgress = opened,
            dismissFraction = dismissFraction,
            onBack = onBack,
            onAlbumClick = onAlbumClick,
            onArtistClick = onArtistClick,
            onPlaylistClick = onPlaylistClick,
            onBlendClick = onBlendClick,
            height = { WideTopBarHeight },
            arrowPreview = arrowPreview,
            labelAlpha = { leftPageLabelCame(opened()) },
            // The bar's arrow sits where the resting player's does.
            modifier = Modifier
                .offset(x = (-4).dp)
                .graphicsLayer { alpha = leftPageRestAway(opened()) },
        )
        // The tabs and the page rise out of the line; the foot comes where it stands.
        Box(modifier = Modifier.weight(1f).clipToBounds().opensFrom(opened, belowBar)) {
            Column(
                modifier = Modifier.graphicsLayer {
                    val from = origin()?.start ?: return@graphicsLayer
                    translationY = (from - WideTopBarHeight.toPx()) * (1f - opened())
                },
            ) {
                Spacer(modifier = Modifier.height(8.dp))
                FullscreenTabGroup(
                    selected = page,
                    onSelect = onSelect,
                    pages = LeftPages,
                )
                Spacer(modifier = Modifier.height(ExpandedTabGap))
                AnimatedContent(
                    targetState = page,
                    transitionSpec = {
                        YoinMotion.fadeIn(role = YoinMotionRole.Standard) togetherWith
                            YoinMotion.fadeOut(role = YoinMotionRole.Standard)
                    },
                    label = "twoColumnLeftPage",
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                ) { tab ->
                    pageContent(tab)
                }
            }
        }
        Column(modifier = Modifier.graphicsLayer { alpha = leftPageCame(opened()) }) {
            CompactBottomHero(
                state = state,
                titleStretchScale = { 1f },
                artistStretchScale = { 1f },
                titleRouteInteraction = albumRoute,
                artistRouteInteraction = artistRoute,
                sharedTransitionScope = null,
                animatedVisibilityScope = null,
                height = { metrics.hero },
                alpha = { 1f },
            )
            StageHeightSlot(
                height = actionsHeight,
                alpha = { 1f },
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding(),
            ) {
                // One pill for both pages: its colour goes from one to the other under them, and only what stands on
                // it goes and comes. Share stays where it is.
                PageActionRow(share = share(page), showShare = showsShare(page), modifier = Modifier.fillMaxSize()) { lead ->
                    val turn = updateTransition(page, label = "twoColumnLeftActions")
                    // A colour alone, in the time the words take.
                    val toNote by turn.animateFloat({ YoinMotion.fillInPlaceSpec() }, label = "twoColumnLeftPlate") { tab ->
                        if (tab == NowPlayingDetailPage.Note) 1f else 0f
                    }
                    // An open write card goes without a pill, for the whole turn: it closes a frame into it.
                    val wrote = heldWhile(live = !turn.isRunning, value = writing)
                    val scheme = MaterialTheme.colorScheme
                    turn.AnimatedContent(
                        transitionSpec = { YoinMotion.outThenIn(YoinMotion.FILL_IN_PLACE_MS) },
                        modifier = lead.drawBehind {
                            if (wrote || writing || !turn.isRunning) return@drawBehind
                            // As tall as what stands on it: an open Ask card fills the row as it comes down, the bars at
                            // rest leave their gap above.
                            val rest = AskBarRestHeight.toPx()
                            val gap = NoteWriteBarDefaults.TopGap.toPx()
                            val ask = minOf(AskBarFocusedHeight.toPx(), size.height, 2f * (size.height - gap) - rest)
                            val height = (ask + (size.height - gap - ask) * toNote).coerceIn(0f, size.height)
                            drawRoundRect(
                                color = lerp(scheme.tertiaryContainer, scheme.primary, toNote),
                                topLeft = Offset(0f, size.height - height),
                                size = Size(size.width, height),
                                cornerRadius = CornerRadius(minOf(rest, height) / 2f),
                            )
                        },
                    ) { tab ->
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .then(if (tab != page) Modifier.retreatInput { 1f } else Modifier),
                            contentAlignment = Alignment.BottomStart,
                        ) {
                            actions(tab, Modifier.fillMaxSize())
                        }
                    }
                }
            }
        }
    }
}

/** The left page's tabs: the lyrics keep the right column. */
private val LeftPages = listOf(NowPlayingDetailPage.About, NowPlayingDetailPage.Note)

/** Test tag of the two-column player's left page. */
internal const val TwoColumnLeftPageTag = "np_two_column_left_page"

@Composable
private fun WideTitleBlock(
    state: NowPlayingUiState.Playing,
    twoLines: Boolean,
    albumRoute: NowPlayingRouteInteraction?,
    artistRoute: NowPlayingRouteInteraction?,
    modifier: Modifier = Modifier,
) {
    val artistSpot = rememberInkSpot()
    val restingInk = LocalRestingInk.current
    val artistInk = rememberRestingInk(artistSpot, MaterialTheme.colorScheme.onSurfaceVariant)
    val titleInk = rememberRestingInk(artistSpot, MaterialTheme.colorScheme.onSurface)
    Column(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // A long artist scrolls rather than ending in "…" (YOI-71); hugs its text so the tags follow it.
            MarqueeText(
                text = state.artist,
                style = MaterialTheme.typography.titleMedium,
                color = rememberFocusTextColor(artistInk, dim = true),
                running = LocalMotionProfile.current != MotionProfile.AdaptiveReduced,
                modifier = Modifier.weight(1f, fill = false).routeTap(artistRoute).width(IntrinsicSize.Max).inkSpot(artistSpot, restingInk),
            )
            NowPlayingFormatTags(state)
        }
        Spacer(modifier = Modifier.height(2.dp))
        // A short window sets the title on one marquee line (decided per window, never per song).
        if (twoLines) {
            ExplicitTitle(
                text = state.songTitle,
                explicit = state.isExplicit,
                style = MaterialTheme.typography.headlineMedium,
                maxLines = 2,
                hero = true,
                modifier = Modifier.routeTap(albumRoute),
            ) { titleModifier ->
                Text(
                    text = state.songTitle,
                    style = MaterialTheme.typography.headlineMedium,
                    color = rememberFocusTextColor(titleInk, dim = false),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = titleModifier,
                )
            }
        } else {
            NowPlayingMarqueeTitle(
                text = state.songTitle,
                explicit = state.isExplicit,
                style = MaterialTheme.typography.headlineMedium,
                color = rememberFocusTextColor(titleInk, dim = false),
                stretchScale = { 1f },
                modifier = Modifier
                    .fillMaxWidth()
                    .routeTap(albumRoute),
            )
        }
    }
}

/**
 * The dense left column's title: the title (a marquee line, to the album) over the artist (to the
 * artist page) and the quality tags (layout v4: two lines, the cover gives the room).
 */
@Composable
private fun DenseTitleBlock(
    state: NowPlayingUiState.Playing,
    albumRoute: NowPlayingRouteInteraction?,
    artistRoute: NowPlayingRouteInteraction?,
    modifier: Modifier = Modifier,
    // Focus without lyrics sets the title lowest, as everywhere else in Focus: 0..1 on the way there.
    titleLast: Float = 0f,
    // Focus: the title under the lyrics' size, and 0..1 the artist's second line.
    titleScale: Float = 1f,
    second: Float = 0f,
) {
    val artistSpot = rememberInkSpot()
    val restingInk = LocalRestingInk.current
    val artistInk = rememberRestingInk(artistSpot, MaterialTheme.colorScheme.onSurfaceVariant)
    val titleInk = rememberRestingInk(artistSpot, MaterialTheme.colorScheme.onSurface)
    val density = LocalDensity.current
    val titleHeight = MaterialTheme.typography.titleLarge.setLineDp(density)
    val artistHeight = MaterialTheme.typography.labelLarge.setLineDp(density) * (1f + second)
    Column(modifier = modifier) {
        NowPlayingMarqueeTitle(
            text = state.songTitle,
            explicit = state.isExplicit,
            style = MaterialTheme.typography.titleLarge,
            color = rememberFocusTextColor(titleInk, dim = false),
            stretchScale = { 1f },
            modifier = Modifier
                .offset(y = artistHeight * titleLast)
                .setAtScale(titleScale)
                .routeTap(albumRoute),
        )
        // (the artist doesn't cross the title: gone by half way, it comes up over it)
        val artistStyle = MaterialTheme.typography.labelLarge
        val artistColor = rememberFocusTextColor(artistInk, dim = true)
        FocusArtistLines(
            artist = state.artist,
            style = artistStyle,
            color = artistColor,
            second = second,
            modifier = Modifier
                .offset(y = if (titleLast < 0.5f) 0.dp else -titleHeight)
                .graphicsLayer { alpha = abs(2f * titleLast - 1f) },
            linesModifier = Modifier.routeTap(artistRoute),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MarqueeText(
                    text = state.artist,
                    style = artistStyle,
                    color = artistColor,
                    running = LocalMotionProfile.current != MotionProfile.AdaptiveReduced,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .routeTap(artistRoute)
                        .width(IntrinsicSize.Max)
                        .inkSpot(artistSpot, restingInk),
                )
                NowPlayingFormatTags(state)
            }
        }
    }
}

/** The hinge's title over the tabs: the title on one marquee line, the artist and the quality tags under it. */
@Composable
private fun HingeTitleBlock(
    state: NowPlayingUiState.Playing,
    albumRoute: NowPlayingRouteInteraction?,
    artistRoute: NowPlayingRouteInteraction?,
    modifier: Modifier = Modifier,
) {
    val artistSpot = rememberInkSpot()
    val restingInk = LocalRestingInk.current
    val artistInk = rememberRestingInk(artistSpot, MaterialTheme.colorScheme.onSurfaceVariant)
    val titleInk = rememberRestingInk(artistSpot, MaterialTheme.colorScheme.onSurface)
    Column(modifier = modifier) {
        NowPlayingMarqueeTitle(
            text = state.songTitle,
            explicit = state.isExplicit,
            style = MaterialTheme.typography.headlineSmall,
            color = titleInk,
            stretchScale = { 1f },
            modifier = Modifier
                .fillMaxWidth()
                .routeTap(albumRoute),
        )
        Spacer(modifier = Modifier.height(2.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            // A long artist scrolls rather than ending in "…" (YOI-71); hugs its text so the tags follow it.
            MarqueeText(
                text = state.artist,
                style = MaterialTheme.typography.titleMedium,
                color = artistInk,
                running = LocalMotionProfile.current != MotionProfile.AdaptiveReduced,
                modifier = Modifier.weight(1f, fill = false).routeTap(artistRoute).width(IntrinsicSize.Max).inkSpot(artistSpot, restingInk),
            )
            NowPlayingFormatTags(state)
        }
    }
}

/**
 * The dense right column's single top row: [back], the album / playlist name ([label], given what is
 * left), the tabs and the [icons]. Where the window is too narrow for the four on one line (a
 * 568dp phone with side navigation), the tabs drop to a line of their own under it — no item is
 * squeezed or dropped.
 */
@Composable
private fun DenseTopRow(
    back: @Composable () -> Unit,
    label: @Composable () -> Unit,
    tabs: @Composable () -> Unit,
    icons: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    Layout(contents = listOf(back, label, tabs, icons), modifier = modifier) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val width = constraints.maxWidth
        val gap = DenseTopRowGap.roundToPx()
        val rowHeight = DenseTopRowHeight.roundToPx()
        val backPlaceable = measurables[0].first().measure(loose)
        val tabsPlaceable = measurables[2].first().measure(loose)
        val iconsPlaceable = measurables[3].first().measure(loose)
        val oneLine = backPlaceable.width + gap + tabsPlaceable.width + gap + iconsPlaceable.width <= width
        val labelWidth = if (oneLine) {
            width - backPlaceable.width - tabsPlaceable.width - iconsPlaceable.width - gap * 3
        } else {
            width - backPlaceable.width - iconsPlaceable.width - gap * 2
        }
        val labelPlaceable = if (labelWidth >= DenseLabelMinWidth.roundToPx()) {
            measurables[1].first().measure(Constraints(maxWidth = labelWidth, maxHeight = rowHeight))
        } else {
            null
        }
        val tabsRow = if (oneLine) 0 else tabsPlaceable.height + gap
        layout(width, rowHeight + tabsRow) {
            fun centred(height: Int) = (rowHeight - height) / 2
            backPlaceable.placeRelative(0, centred(backPlaceable.height))
            labelPlaceable?.placeRelative(backPlaceable.width + gap, centred(labelPlaceable.height))
            iconsPlaceable.placeRelative(width - iconsPlaceable.width, centred(iconsPlaceable.height))
            if (oneLine) {
                tabsPlaceable.placeRelative(
                    width - iconsPlaceable.width - gap - tabsPlaceable.width,
                    centred(tabsPlaceable.height),
                )
            } else {
                tabsPlaceable.placeRelative(backPlaceable.width + gap, rowHeight)
            }
        }
    }
}

/** The heart (and the library add, where the service has one) under a rating bar. */
@Composable
private fun TwoColumnFavoriteButtons(
    state: NowPlayingUiState.Playing,
    onToggleFavorite: () -> Unit,
    onAddCurrentToPlaylist: () -> Unit,
    onAddCurrentToLibrary: () -> Unit,
) {
    if (state.temporary != null) {
        KeepInLibraryButton()
    } else if (state.serviceFeatures.supportsFavorites) {
        FavoriteButton(
            isStarred = state.isStarred,
            quietFlips = state.favoriteQuietFlips,
            actionLabel = stringResource(
                if (state.isStarred) {
                    state.serviceFeatures.removeLabel
                } else {
                    state.serviceFeatures.saveLabel
                },
            ),
            onClick = onToggleFavorite,
            onLongClick = onAddCurrentToPlaylist,
        )
    }
    if (Capability.LIBRARY_ADD in state.serviceFeatures.capabilities) {
        NowPlayingLibraryButton(
            membership = state.libraryMembership,
            isWorking = state.libraryActionInFlight,
            onClick = onAddCurrentToLibrary,
        )
    }
}

/** Test tag of the two-column player's cover. */
internal const val TwoColumnCoverTag = "np_two_column_cover"

/** Test tag of the Ask bar on a two-column page's foot. */
internal const val PageAskTag = "pageAsk"

/** The open Ask card's slot over its card: the row's air above and below it. */
private val AskBarFocusedSlack = 24.dp

/** The two-column page's air past its last row (the action row is its own slot under it). */
private val PageEndAir = 24.dp

/** The page's side inset (and the swipe fade over it): Wide and the hinge, the dense column. */
private val WidePageInset = 24.dp
private val DensePageInset = 16.dp

/** Dense: the frame inside the system bars, the gap between the columns and the rows. */
private val DenseFramePadding = 16.dp
private val DenseFrameVertical = 8.dp

// Takes the actual artwork (and its tap target) from its slot at [slotX], [slotY] in the window to [target]
// (window dp, x y w h) without moving the title or transport.
// The ink stage reads this same rectangle via reportFocusCover, including during the return.
private fun soloArtwork(target: FloatArray, slotX: Dp, slotY: Dp, progress: Float): Modifier {
    if (progress <= 0f) return Modifier
    val amount = progress.coerceAtMost(1f)
    return Modifier.layout { measurable, constraints ->
        val slot = constraints.maxWidth
        val side = slot + ((target[2].dp.roundToPx() - slot) * amount).roundToInt()
        val art = measurable.measure(Constraints.fixed(side, side))
        layout(slot, constraints.maxHeight) {
            art.place(
                ((target[0].dp - slotX).toPx() * amount).roundToInt(),
                ((target[1].dp - slotY).toPx() * amount).roundToInt(),
            )
        }
    }
}

/** Gives [share] of its height back to the column it stands in; its content stays where it was. */
private fun Modifier.givesHeight(share: Float): Modifier = if (share <= 0f) {
    this
} else {
    layout { measurable, constraints ->
        val content = measurable.measure(constraints)
        layout(content.width, (content.height * (1f - share)).roundToInt().coerceAtLeast(0)) { content.place(0, 0) }
    }
}

/** Where the title stands: the About facts over the pool keep to it, and the ink carries it. */
@Composable
private fun Modifier.reportFocusTitle(
    host: FocusInkHost?,
    state: NowPlayingUiState.Playing,
    titleStyle: androidx.compose.ui.text.TextStyle,
    artistStyle: androidx.compose.ui.text.TextStyle,
    titleScale: Float = 1f,
    beside: Boolean = false,
): Modifier {
    if (host == null) return this
    val ink = rememberFocusTitleInk(state.songTitle, titleStyle, state.artist, artistStyle, titleScale, beside)
    return onGloballyPositioned { c ->
        val at = c.positionInRoot()
        host.titleTop = at.y
        host.titleLeft = at.x
        host.titleBottom = at.y + c.size.height
        host.titleInkWidth = minOf(ink, c.size.width.toFloat())
    }
}

private fun FocusInkHost.laySolo(solo: FocusSolo, laid: Float) {
    lyricsLaid = laid
    soloCover = solo.cover
    soloSide = solo.side
    columnWidth = solo.columnWidth.value
    columnShown = solo.shown(1f - laid)
}
private val DenseColumnGap = 20.dp
private val DenseRowGap = 6.dp

/** Dense: the top row (back, album, tabs, icons), its gaps and the least room the album name takes. */
private val DenseTopRowHeight = 44.dp
private val DenseTopRowGap = 8.dp
private val DenseLabelMinWidth = 56.dp

/** Dense: the transport's keys (the 48dp floor every key keeps) and the lyric keys (≥ 44dp). */
private val DenseControlSize = 48.dp
private val DenseKeySize = 48.dp

/** Dense: the page's action row at rest (the 56dp Ask pill and Share). */
private val DenseActionsHeight = 56.dp

/** Dense: between the title row and the progress row. */
private val DenseTitleToProgress = 4.dp

/** Dense: the most of the height the title's block and the controls take together, for an artist on two lines. */
private const val DenseTitleShare = 0.7f

/** The hinge: the cover (with its rating column) takes up to this share of the width above the fold. */
private const val HingeCoverShare = 0.42f

/** The hinge: the least air between the controls and the page's actions below the fold. */
private val HingeDeckGap = 12.dp

/**
 * The wide-layout "NOW PLAYING" header row: a collapse chevron (rotates with the
 * drag-to-dismiss progress) plus a label, spanning both columns. Unlike
 * [StageTopBar] it has no docked-cover / reshape machinery — Wide has no stage
 * reshape, so it is just a back affordance.
 */
@Composable
private fun WideTopBar(
    state: NowPlayingUiState.Playing,
    dismissFraction: () -> Float,
    // 0..1 alpha of the "Title - Artist" subline (focus, or a title folded
    // into the bar on a short window).
    subline: () -> Float,
    onBack: () -> Unit,
    onAlbumClick: (String) -> Unit,
    onArtistClick: (String) -> Unit,
    onPlaylistClick: (String) -> Unit,
    onBlendClick: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
    // The queue / devices / write icons at the row end.
    trailingAction: (@Composable () -> Unit)? = null,
    // 0..1 (draw phase): the back arrow and the label step away for the left page's own header.
    leadingAway: () -> Float = { 0f },
) {
    Row(
        // heightIn (not a fixed height) so the bar can grow by one line for the
        // zoom-revealed "Title - Artist" subline, then collapse back at rest.
        modifier = modifier.heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(
            onClick = onBack,
            modifier = Modifier
                .graphicsLayer { alpha = 1f - leadingAway() }
                .retreatInput(leadingAway)
                .handPointer(),
        ) {
            Icon(
                imageVector = YoinSymbols.ChevronDown,
                contentDescription = stringResource(R.string.np_cd_wide_close),
                // Tinted like every top bar's arrow (untinted it drew black on the dark aurora).
                tint = roomInk().quiet,
                modifier = Modifier.graphicsLayer { rotationZ = 180f * dismissFraction() },
            )
        }
        Spacer(modifier = Modifier.width(4.dp))
        Column(
            modifier = Modifier
                .weight(1f)
                .graphicsLayer { alpha = 1f - leadingAway() }
                .retreatInput(leadingAway),
        ) {
            // Single-line "PLAYING FROM <kind> <name>" that uses the full bar
            // width (Wide has plenty); falls back to "NOW PLAYING" with no context.
            PlayingFromLabel(
                activityContext = state.activityContext,
                temporary = state.temporary,
                fallbackAlbumName = state.albumName,
                onAlbumClick = onAlbumClick,
                onArtistClick = onArtistClick,
                onPlaylistClick = onPlaylistClick,
                onBlendClick = onBlendClick,
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            // When the cover is tapped to fill (title/artist in the left column
            // fade out), hand the identity to this subline directly under the
            // label — fading IN on the same 0..1 curve the left block fades OUT.
            val zoom = subline()
            if (zoom > 0f) {
                MarqueeText(
                    text = "${state.songTitle} - ${state.artist}",
                    style = MaterialTheme.typography.labelMedium,
                    color = roomInk().strong,
                    running = LocalMotionProfile.current != MotionProfile.AdaptiveReduced,
                    modifier = Modifier
                        .padding(start = 4.dp)
                        .graphicsLayer { alpha = zoom.coerceIn(0f, 1f) },
                )
            }
        }
        if (trailingAction != null) {
            Spacer(modifier = Modifier.width(8.dp))
            trailingAction()
        }
    }
}

@Composable
internal fun StageTopBar(
    state: NowPlayingUiState.Playing,
    stageMode: NowPlayingStageMode,
    // Read at layout and draw time (every frame of the reshape), never in this composition.
    detailProgress: () -> Float,
    dismissFraction: () -> Float,
    onBack: () -> Unit,
    onAlbumClick: (String) -> Unit,
    onArtistClick: (String) -> Unit,
    onPlaylistClick: (String) -> Unit,
    onBlendClick: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
    trailingAction: (@Composable () -> Unit)? = null,
    // The height budget may tighten the bar to its 48dp touch target.
    height: () -> Dp = { ExpandedTopBarHeight },
    // YOI-62: the back preview's turn of the arrow (StageBackPreview.collapseArrow), read at draw time.
    arrowPreview: () -> Float = { 0f },
    // The "playing from" label's own fade, read at draw time: the two-column left page's follows the resting
    // bar's out, never one text over the other.
    labelAlpha: () -> Float = { 1f },
    // Writing a note with the keyboard up: the song's title and artist take
    // the "playing from" slot beside the docked cover (0 → 1, read at draw
    // time). Null = never.
    trackTitleFraction: (() -> Float)? = null,
    // Short windows (option B): the text tabs at the bar's end, arriving with the docked cover as the page
    // expands and leaving with it as it collapses (owner 2026-11-30: at rest they read odd up there, so the
    // 2026-11-27 rest-state tabs are gone). Null: the tabs keep their row under the bar.
    endTabs: (@Composable () -> Unit)? = null,
) {
    val currentProgress by rememberUpdatedState(detailProgress)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .liveHeight(height)
            // The row keeps one height, centred in the bar's: the bar easing between two heights moves it
            // without laying it out (and its two lines of text) again.
            .wrapContentHeight(unbounded = true),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(ExpandedTopBarHeight)
                .padding(start = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // YOI-62 (51): the back arrow and the docked cover are ONE back button — a tap on either collapses the
            // page through the stage's back controller (the host's onStageBack: the arrow's preview turn, then the
            // collapse), never Focus. One target, one description; the press shows on both (the arrow's ripple, the
            // cover's press). The cover's slot is 0 wide at rest, so there the target is the arrow alone.
            val backInteraction = remember { MutableInteractionSource() }
            val backDescription = if (stageMode == NowPlayingStageMode.Compact) {
                stringResource(R.string.np_cd_stage_close_now_playing)
            } else {
                stringResource(R.string.np_cd_stage_back_now_playing)
            }
            Row(
                modifier = Modifier
                    .testTag(StageBackTargetTag)
                    .semantics { contentDescription = backDescription }
                    .handPointer()
                    .clickable(
                        interactionSource = backInteraction,
                        indication = null,
                        role = Role.Button,
                        onClick = onBack,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(StageBackArrowTarget)
                        .demoTarget("npBack")
                        .indication(backInteraction, ripple(bounded = false, radius = StageBackArrowRipple)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = YoinSymbols.ChevronDown,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .size(28.dp)
                            .graphicsLayer {
                                rotationZ = stageBackArrowRotation(
                                    dismiss = dismissFraction(),
                                    dock = detailProgress(),
                                    preview = arrowPreview(),
                                )
                            },
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                StageHeightSlot(
                    height = { DockedCoverSlot },
                    width = { lerpDp(0.dp, DockedCoverSlot, detailProgress()) },
                    alpha = detailProgress,
                    // The button's description speaks for the cover.
                    modifier = Modifier.clearAndSetSemantics { },
                ) {
                    // The flight carries the cover here and hands over at its end. Composed, not read in the
                    // layer: it flips in the frame the flight leaves the composition, never a frame apart.
                    val landed by remember { derivedStateOf { currentProgress() >= 1f - HiddenLayerVisibilityThreshold } }
                    DockedAlbumCover(
                        coverArtUrl = state.coverArtUrl,
                        interactionSource = backInteraction,
                        modifier = Modifier
                            .testTag(StageDockedCoverTag)
                            .size(44.dp)
                            .graphicsLayer {
                                val dock = detailProgress()
                                alpha = if (landed) 1f else 0f
                                translationY = 18.dp.toPx() * (1f - dock)
                                val coverScale = 0.78f + 0.22f * dock
                                scaleX = coverScale
                                scaleY = coverScale
                            }
                            // It squeezes with the back press (elasticPress): no square hover wash over the cover (YOI-97).
                            .handPointer(),
                    )
                }
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .graphicsLayer {
                        translationX = 10.dp.toPx() * detailProgress()
                        alpha = labelAlpha()
                    },
                contentAlignment = Alignment.CenterStart,
            ) {
                PlayingFromLabel(
                    activityContext = state.activityContext,
                    temporary = state.temporary,
                    fallbackAlbumName = state.albumName,
                    onAlbumClick = onAlbumClick,
                    onArtistClick = onArtistClick,
                    onPlaylistClick = onPlaylistClick,
                    onBlendClick = onBlendClick,
                    modifier = Modifier
                        .fillMaxWidth()
                        // The two take turns: never one text over the other.
                        .graphicsLayer { alpha = (1f - 2f * (trackTitleFraction?.invoke() ?: 0f)).coerceIn(0f, 1f) },
                )
                if (trackTitleFraction != null) {
                    Column(
                        modifier = Modifier
                            .matchParentSize()
                            .graphicsLayer { alpha = (2f * trackTitleFraction() - 1f).coerceIn(0f, 1f) }
                            // Over the faded label: its album / artist links must
                            // not answer taps nobody can see.
                            .pointerInput(Unit) { detectTapGestures { } },
                        verticalArrangement = Arrangement.Center,
                    ) {
                        val stageMarquee = LocalMotionProfile.current != MotionProfile.AdaptiveReduced
                        ExplicitTitle(
                            text = state.songTitle,
                            explicit = state.isExplicit,
                            style = MaterialTheme.typography.titleSmall,
                            fillsWidth = true,
                        ) { titleModifier ->
                            MarqueeText(
                                text = state.songTitle,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                running = stageMarquee,
                                modifier = titleModifier,
                            )
                        }
                        MarqueeText(
                            text = state.artist,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            running = stageMarquee,
                        )
                    }
                }
            }
            // Composed only while shown: invisible tabs must not take taps.
            val endTabsShown by remember { derivedStateOf { currentProgress() > HiddenLayerVisibilityThreshold } }
            if (endTabs != null && endTabsShown) {
                Spacer(modifier = Modifier.width(12.dp))
                Box(
                    modifier = Modifier.graphicsLayer {
                        val dock = detailProgress()
                        alpha = dock
                        translationY = 8.dp.toPx() * (1f - dock)
                    },
                ) {
                    endTabs()
                }
            }
            if (trailingAction != null) {
                Spacer(modifier = Modifier.width(8.dp))
                trailingAction()
            }
        }
    }
}

/**
 * Whether the cover's flight to the docked slot draws: mid-transition only, and only with a cover to
 * fly. A short window's budget drops the cover to 0dp (a phone on its side). Turning a phone with the
 * lyrics page open lays the single column out there while the posture swap fades it, and the two
 * columns collapse the page meanwhile (detail 1 → 0 through the flight's window): a 0dp flight
 * decoded at 0px (Coil throws, "px must be > 0.") and scaled by end / 0 (YOI-147).
 */
internal fun coverFlightShown(progress: Float, startSize: Dp, requestSize: Dp): Boolean =
    progress > HiddenLayerVisibilityThreshold &&
        progress < 1f - HiddenLayerVisibilityThreshold &&
        startSize > 0.dp &&
        requestSize > 0.dp

/**
 * Decodes the flight's picture while the player rests. The flight asks at its own fixed size, which the
 * resting cover never puts in memory, so the first flight of a song used to start as an empty square.
 */
@Composable
private fun WarmCoverFlight(coverArtUrl: String?, requestSize: Dp) {
    val context = LocalContext.current
    val sizePx = artworkRequestSize(with(LocalDensity.current) { requestSize.roundToPx() }) ?: return
    val url = coverArtUrl?.takeIf { it.isNotBlank() } ?: return
    LaunchedEffect(context, url, sizePx) {
        // After the resting cover's own load, so this one reads the disk instead of downloading it twice.
        delay(CoverFlightWarmDelayMs)
        SingletonImageLoader.get(context).enqueue(artworkRequest(context, url, sizePx))
    }
}

private const val CoverFlightWarmDelayMs = 600L

/** Test tag of the cover on its way between the resting player's cover and the header's. */
internal const val CoverFlightTag = "np_cover_flight"

@Composable
private fun CoverTransitionOverlay(
    coverArtUrl: String?,
    progress: () -> Float,
    startX: () -> Dp,
    startY: Dp,
    startSize: Dp,
    endX: () -> Dp,
    endY: Dp,
    endSize: Dp,
    // The size the bitmap is decoded at. It must not follow [startSize] when
    // that moves (lyrics opened from focus step back while the cover grows
    // back to its focus size): a new request size every frame restarts the
    // load and the flight shows its empty placeholder.
    requestSize: Dp = startSize,
    // Start radius tracks the resting hero cover (favourite-button radius, 22dp)
    // so there is no corner-size pop when the flight proxy takes over on expand;
    // the proxy itself stays a plain rounded corner (continuous smoothing is
    // scoped to the static hero). End radius matches the docked cover (Small, 8dp).
    startCornerRadius: Dp = 22.dp,
    endCornerRadius: Dp = 8.dp,
    modifier: Modifier = Modifier,
) {
    val currentProgress by rememberUpdatedState(progress)
    val shown by remember(startSize, requestSize) {
        derivedStateOf { coverFlightShown(currentProgress(), startSize = startSize, requestSize = requestSize) }
    }
    WarmCoverFlight(coverArtUrl, requestSize)
    if (!shown) return
    val interactionSource = remember { MutableInteractionSource() }
    // Decode the bitmap ONCE at the flight's large end (fixed requestSizePx):
    // letting Coil resolve at the live, shrinking size resamples high-contrast
    // artwork against the clip edge into shimmering stair-steps.
    val requestSizePx = with(LocalDensity.current) { requestSize.roundToPx() }

    // Draw-only transform: the box stays a FIXED startSize and is moved/shrunk
    // entirely in graphicsLayer (translation + scale). The previous per-frame
    // .offset(lerpDp)+.size(lerpDp) forced a full re-layout of the artwork
    // subtree every spring frame — the dominant jank source on expand. The
    // rounded clip lives in this same layer with a corner radius counter-scaled
    // by `s` so the visual radius stays on-spec while the layer is scaled.
    PlainAlbumCover(
        coverArtUrl = coverArtUrl,
        interactionSource = interactionSource,
        shape = RectangleShape,
        border = null,
        filterQuality = FilterQuality.Medium,
        requestSizePx = requestSizePx,
        modifier = modifier
            .offset { IntOffset(startX().roundToPx(), startY.roundToPx()) }
            .size(startSize)
            .graphicsLayer {
                val p = progress().coerceIn(0f, 1f)
                val s = 1f + (endSize.toPx() / startSize.toPx() - 1f) * p
                translationX = (endX().toPx() - startX().toPx()) * p
                translationY = (endY.toPx() - startY.toPx()) * p
                scaleX = s
                scaleY = s
                transformOrigin = TransformOrigin(0f, 0f)
                clip = true
                val visualRadiusPx =
                    startCornerRadius.toPx() + (endCornerRadius.toPx() - startCornerRadius.toPx()) * p
                // Continuous curvature matching the static covers at both
                // endpoints — a circular clip here would pop at hand-off.
                val corner = CornerSize(visualRadiusPx / s)
                shape = ContinuousRoundedCornerShape(corner, corner, corner, corner)
                alpha = 1f
            }
            // After the transform: its bounds are the cover as drawn.
            .testTag(CoverFlightTag),
    )
}

@Composable
internal fun StageTabs(
    selected: NowPlayingDetailPage,
    // Read at layout and draw time (every frame of the reshape), never in this composition.
    detailProgress: () -> Float,
    height: () -> Dp,
    onSelect: (NowPlayingDetailPage) -> Unit,
    modifier: Modifier = Modifier,
    // 16:9 (断点交接 §3.1): the expanded page keeps the TEXT tabs instead of
    // swapping to the big button group. The lyric tools never ride this row:
    // they live at the expanded page's foot on every size (owner 2026-11-27).
    textOnly: Boolean = false,
    // Option B: the expanded page's tabs ride the top bar's end, so this row only ever holds the resting
    // text tabs (and fades them as the page expands); there is no button group.
    expandedInTopBar: Boolean = false,
) {
    val currentProgress by rememberUpdatedState(detailProgress)
    val restingTabsShown by remember { derivedStateOf { currentProgress() < 1f } }
    val expandedTabsShown by remember { derivedStateOf { currentProgress() > 0f } }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .liveHeight(height)
            .clipToBounds(),
    ) {
        // The fat column's row is folded away at rest (one lyric line) and its tabs are up in the top bar
        // once expanded: nothing to draw here.
        if (textOnly && expandedInTopBar) return@Box
        if (textOnly) {
            Row(
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CompactTextTabs(selected = selected, onSelect = onSelect)
            }
            return@Box
        }
        // Conditional composition, not just alpha: an alpha-0 layer still
        // hit-tests, so the invisible big buttons were swallowing collapsed-tab
        // clicks (and vice versa).
        if (restingTabsShown) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .wrapContentHeight(Alignment.Top, unbounded = true)
                    .graphicsLayer {
                        val detail = detailProgress()
                        alpha = (1f - detail).coerceIn(0f, 1f)
                        translationY = -6.dp.toPx() * detail
                    },
                verticalAlignment = Alignment.Top,
            ) {
                CompactTextTabs(selected = selected, onSelect = onSelect)
            }
        }
        if (expandedTabsShown && !expandedInTopBar) {
            FullscreenTabGroup(
                selected = selected,
                onSelect = onSelect,
                modifier = Modifier.graphicsLayer {
                    val detail = detailProgress()
                    alpha = detail
                    translationY = 8.dp.toPx() * (1f - detail)
                },
            )
        }
    }
}

@Composable
private fun CompactTextTabs(
    selected: NowPlayingDetailPage,
    onSelect: (NowPlayingDetailPage) -> Unit,
    modifier: Modifier = Modifier,
    // The two-column shelf leaves Lyrics out (the lyrics keep the right column).
    pages: List<NowPlayingDetailPage> = NowPlayingDetailPage.entries,
) {
    val lyricsLabel = stringResource(R.string.np_text_tab_lyrics)
    val aboutLabel = stringResource(R.string.np_text_tab_about)
    val noteLabel = stringResource(R.string.np_text_tab_note)
    val ink = roomInk()
    Row(
        modifier = modifier,
        // Gaps are each tab's own start padding.
        verticalAlignment = Alignment.CenterVertically,
    ) {
        pages.forEachIndexed { index, page ->
            val isSelected = page == selected
            // Same language as the title/artist rows: a left-anchored
            // text-width stretch (press dips, selection widens) instead of a
            // background indicator — no bounded ripple rectangle either.
            val interaction = remember { MutableInteractionSource() }
            val pressed by interaction.collectIsPressedAsState()
            val stretch by animateFloatAsState(
                targetValue = when {
                    pressed -> 0.92f
                    isSelected -> 1.08f
                    else -> 1f
                },
                animationSpec = YoinMotion.defaultSpatialSpec(role = YoinMotionRole.Expressive),
                label = "tabStretch",
            )
            Text(
                text = when (page) {
                    NowPlayingDetailPage.Lyrics -> lyricsLabel
                    NowPlayingDetailPage.About -> aboutLabel
                    NowPlayingDetailPage.Note -> noteLabel
                },
                style = MaterialTheme.typography.labelLarge.let {
                    if (isSelected) it.copy(fontWeight = FontWeight.Bold) else it
                },
                // The chosen one in full onSurface, the rest neutral and quiet (owner 2026-11-26: in dark
                // Expressive schemes the tinted variants read as one tone).
                color = ink.strong,
                modifier = Modifier
                    .padding(start = if (index == 0) 0.dp else 12.dp)
                    .graphicsLayer {
                        // At once, as the weight: bold and still dim, or thin and still bright, reads as neither.
                        alpha = if (isSelected) 1f else ink.restAlpha(UnselectedTextTabAlpha)
                        scaleX = stretch
                        transformOrigin = TransformOrigin(0f, 0.5f)
                    }
                    .pointerPressPreview(interaction)
                    .clickable(
                        interactionSource = interaction,
                        indication = null,
                    ) { onSelect(page) }
                    .testTag(TextTabTag),
            )
        }
    }
}

/** Test tag of each Lyrics / About / Note text tab. */
internal const val TextTabTag = "np_text_tab"

/** The resting one-line lyric row (its text is centred in it). */
internal const val OneLineLyricTag = "np_one_line_lyric"

/** The resting page: no Focus over it. */
private val NoFocus: () -> Float = { 0f }

@Composable
private fun CompactDetailPage(
    page: NowPlayingDetailPage,
    state: NowPlayingUiState.Playing,
    positionMs: () -> Long,
    aboutUiState: AboutUiState,
    notes: List<SongNote>,
    // Read at layout and draw.
    immersiveProgress: () -> Float,
    onRetryFetchSongInfo: () -> Unit,
    modifier: Modifier = Modifier,
    // The empty Note pane's 写笔记: the same as the Write pill (open the write bar).
    onWriteNote: () -> Unit = {},
    // Focus with the list kept (owner 2026-11-03): the lines print through
    // dots and the outro plays here (last line held, next song's first line);
    // read in draw. 0 = the resting page.
    listFocus: () -> Float = { 0f },
    // The lyric list's type scale (focus: up to [FocusLyricScale]).
    lyricScale: Float = 1f,
    upNext: UpNextLyrics? = null,
    // The page's end padding up to the screen edge: the held last line may
    // run on into it (the lines still wrap at the page edge).
    endOverflow: Dp = 0.dp,
    // Extra inset on both sides (short-window focus: the cover's edges).
    pageInset: Dp = 0.dp,
    // The current line's anchor (LyricsDisplay.anchorFocus); follows [listFocus].
    listAnchorFocus: () -> Float = listFocus,
    // The list's bottom px under the transport and how much it shows
    // (LyricsDisplay.coveredPx / coveredShown).
    listCoveredPx: () -> Int = { 0 },
    listCoveredShown: () -> Float = { 0f },
    // The collapsed About scrolls under the finger only while it is the page on screen.
    aboutScrollEnabled: Boolean = false,
    // The stage reshape the small lyric list moves with (LyricsDisplay.reshape).
    listReshape: LyricsWindowReshape? = null,
) {
    val insetModifier = modifier.padding(horizontal = pageInset)
    when (page) {
        NowPlayingDetailPage.Lyrics -> Box(
            // Clipped top and bottom only: the held last line may run on past
            // the page's end edge.
            modifier = insetModifier.drawWithContent {
                clipRect(
                    left = -endOverflow.toPx(),
                    top = 0f,
                    right = size.width + endOverflow.toPx(),
                    bottom = size.height,
                ) { this@drawWithContent.drawContent() }
            },
        ) {
            LyricsDisplay(
                lyrics = state.lyrics,
                positionMs = positionMs,
                loading = state.lyricsLoading,
                trackKey = state.songId,
                queueIndex = state.currentQueueIndex,
                focus = listFocus,
                anchorFocus = listAnchorFocus,
                coveredPx = listCoveredPx,
                coveredShown = listCoveredShown,
                fontScale = lyricScale,
                durationMs = state.durationMs,
                upNext = upNext,
                endOverflow = endOverflow,
                reshape = listReshape,
                modifier = Modifier
                    .fillMaxSize()
                    .ignoreParentHorizontalPadding(start = { 0.dp }, end = { endOverflow })
                    .graphicsLayer { translationY = -8.dp.toPx() * immersiveProgress() }
                    // Focus: the list breaks into dots as the one line takes over.
                    .dotDissolve(immersiveProgress),
            )
            // Nothing of it shows until focus: the window changing around it doesn't lay it out again.
            Box(Modifier.fillMaxSize().holdHeight { immersiveProgress() <= 0f }) {
                OneLineLyricPreview(
                    state = state,
                    positionMs = positionMs,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            alpha = immersiveProgress().coerceIn(0f, 1f)
                            translationY = 8.dp.toPx() * (1f - immersiveProgress())
                        },
                )
            }
        }
        NowPlayingDetailPage.About -> SongInfoDisplay(
            aboutUiState = aboutUiState,
            onRetry = onRetryFetchSongInfo,
            credits = state.lyricCredits,
            facts = state.spineFacts,
            songKey = "${state.songTitle}\u0000${state.artist}\u0000${state.albumName}",
            scrollEnabled = aboutScrollEnabled,
            modifier = insetModifier,
        )
        NowPlayingDetailPage.Note -> {
            // Where else this song is mentioned (the empty pane's hint line).
            val mentionTarget = remember(state.songId, state.songTitle, state.artist, state.albumName) {
                MediaId.parseOrNull(state.songId)?.let { id ->
                    BacklinkTarget.Track(id, state.songTitle, state.artist, state.albumName.ifBlank { null })
                }
            }
            NoteCompactPane(
                notes = notes,
                positionMs = positionMs,
                onWrite = onWriteNote,
                backlinks = if (notes.isEmpty()) rememberNoteBacklinks(mentionTarget) else emptyList(),
                modifier = insetModifier,
            )
        }
    }
}

@Composable
internal fun OneLineLyricPreview(
    state: NowPlayingUiState.Playing,
    positionMs: () -> Long,
    modifier: Modifier = Modifier,
) {
    // derivedStateOf absorbs the 4Hz position tick: the text recomputes per
    // tick, but this composable only recomposes when the resolved line changes.
    val currentPositionMs by rememberUpdatedState(positionMs)
    val activeLine by remember(state.lyrics, state.showLyricsTranslation) {
        derivedStateOf {
            state.lyrics.currentLyricLine(
                positionMs = currentPositionMs(),
                showTranslation = state.showLyricsTranslation,
            )
        }
    }
    val (lineIndex, lyricText) = activeLine
    val displayText = when {
        state.lyricsLoading -> stringResource(R.string.np_lyric_loading)
        lyricText.isNotBlank() -> lyricText
        else -> state.songTitle
    }
    // Same voice as the active line of the multi-line view (LyricsDisplay):
    // bodyLarge in the rounded cut at SemiBold, so shrinking to one line
    // keeps the line the user was reading, only alone.
    val style = MaterialTheme.typography.bodyLarge.copy(
        fontFamily = GoogleSansFlexRounded,
        fontWeight = FontWeight.SemiBold,
    )
    AnimatedContent(
        // Keyed by line, not just text: a repeated line ("oh, oh") still
        // reads as the lyric moving on. The song id makes a song change move
        // too when both songs sit on line 0.
        targetState = OneLineLyricFrame(state.songId, lineIndex, displayText, state.lyricsLoading),
        contentKey = { Triple(it.songId, it.lineIndex, it.text) },
        transitionSpec = { oneLineLyricLanding() using SizeTransform(clip = false) },
        contentAlignment = Alignment.TopStart,
        label = "oneLineLyric",
        modifier = modifier,
    ) { (_, _, text, loading) ->
        Text(
            text = text,
            style = style,
            color = if (loading) {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else {
                MaterialTheme.colorScheme.primary
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
        )
    }
}

private data class OneLineLyricFrame(
    val songId: String,
    val lineIndex: Int,
    val text: String,
    val loading: Boolean,
)

/**
 * The next line lands: it grows from 94% at its left edge, the same landing
 * the active line does in the multi-line view, while the old line settles
 * back and fades. Movement rides the spatial spring, alpha the effects spring.
 */
internal fun oneLineLyricLanding(): ContentTransform {
    val leftEdge = TransformOrigin(0f, 0.5f)
    val enter = YoinMotion.scaleIn(
        role = YoinMotionRole.Expressive,
        initialScale = 0.94f,
        transformOrigin = leftEdge,
    ) + YoinMotion.slideInVertically(role = YoinMotionRole.Expressive) { it / 6 } +
        YoinMotion.fadeIn(role = YoinMotionRole.Standard)
    val exit = YoinMotion.scaleOut(
        role = YoinMotionRole.Standard,
        targetScale = 0.94f,
        transformOrigin = leftEdge,
    ) + YoinMotion.fadeOut(role = YoinMotionRole.Standard, speed = YoinMotionSpeed.Fast)
    return enter togetherWith exit
}

/**
 * The 16:9 lyric entry (断点交接 §3.1): the current line, rounded primary, one
 * line, and the whole row is the button that expands the lyrics page.
 *
 * When a line holds for [LyricIdleHintDelayMs] (intro, break, a long note)
 * the row cross-fades, at most once a day, to an animated unfold symbol,
 * shown only while the symbol moves, then fades back.
 */
@Composable
internal fun OneLineLyricRow(
    state: NowPlayingUiState.Playing,
    positionMs: () -> Long,
    onExpand: () -> Unit,
    onClaimIdleHint: () -> Boolean,
    modifier: Modifier = Modifier,
    expandable: Boolean = true,
) {
    val currentPositionMs by rememberUpdatedState(positionMs)
    val activeLine by remember(state.lyrics) {
        derivedStateOf {
            val position = currentPositionMs()
            state.lyrics.indexOfLast { line -> line.startMs?.let { position >= it } == true }
        }
    }
    val hasSyncedLyrics = remember(state.lyrics) { state.lyrics.any { it.startMs != null } }
    val claimHint by rememberUpdatedState(onClaimIdleHint)
    var hintShowing by remember(state.songId) { mutableStateOf(false) }
    LaunchedEffect(activeLine, state.isPlaying, state.songId, hasSyncedLyrics) {
        hintShowing = false
        if (!state.isPlaying || !hasSyncedLyrics) return@LaunchedEffect
        delay(LyricIdleHintDelayMs)
        if (claimHint()) {
            hintShowing = true
            // Fixed hold: under a 0× animator scale the symbol snaps still and
            // the text simply stays ~2s.
            delay(LyricIdleHintShowMs)
            hintShowing = false
        }
    }
    val hintAlpha by animateFloatAsState(
        targetValue = if (hintShowing) 1f else 0f,
        animationSpec = YoinMotion.defaultEffectsSpec(role = YoinMotionRole.Standard),
        label = "lyricIdleHint",
    )
    val haptics = rememberYoinHaptics()
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .testTag(OneLineLyricTag)
            .semantics(mergeDescendants = true) { role = Role.Button }
            .pointerPressPreview(interaction)
            .noRippleClickable(enabled = expandable, interactionSource = interaction) {
                haptics.performClick()
                onExpand()
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        OneLineLyricPreview(
            state = state,
            positionMs = positionMs,
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer { alpha = 1f - hintAlpha },
        )
        if (hintAlpha > 0.01f) {
            Row(
                modifier = Modifier.graphicsLayer { alpha = hintAlpha },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                UnfoldHintSymbol(
                    playing = hintShowing,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
    }
}

/**
 * `ic_yoin_unfold_more` drawn live: the two chevrons press ~1.8dp toward the
 * centre line, then spring ~2.6dp outward and settle (spatial springs).
 * Yoin Symbols 0.1.0 only ships a static `UnfoldMore` (no motion painter);
 * two paths on a Canvas are the whole symbol, so it stays drawn here (§3.1)
 * until the library gains an animated twin.
 */
@Composable
private fun UnfoldHintSymbol(
    playing: Boolean,
    color: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier,
) {
    val displacement = remember { Animatable(0f) }
    val pressSpec = YoinMotion.fastSpatialSpec<Float>(role = YoinMotionRole.Expressive)
    val bounceSpec = YoinMotion.defaultSpatialSpec<Float>(role = YoinMotionRole.Expressive)
    LaunchedEffect(playing) {
        if (!playing) return@LaunchedEffect
        displacement.snapTo(0f)
        displacement.animateTo(-UnfoldPressDp, pressSpec)
        displacement.animateTo(UnfoldBounceDp, bounceSpec)
        displacement.animateTo(0f, bounceSpec)
    }
    Canvas(modifier = modifier) {
        val unit = size.width / 24f
        // Negative = toward the centre line: the upper chevron moves down,
        // the lower one up.
        val d = displacement.value.dp.toPx()
        val stroke = Stroke(
            width = 1.5f * unit,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
        )
        val upper = Path().apply {
            moveTo(8f * unit, 9.1f * unit - d)
            lineTo(12f * unit, 5.1f * unit - d)
            lineTo(16f * unit, 9.1f * unit - d)
        }
        val lower = Path().apply {
            moveTo(8f * unit, 14.9f * unit + d)
            lineTo(12f * unit, 18.9f * unit + d)
            lineTo(16f * unit, 14.9f * unit + d)
        }
        drawPath(upper, color, style = stroke)
        drawPath(lower, color, style = stroke)
    }
}

private const val UnfoldPressDp = 1.8f
private const val UnfoldBounceDp = 2.6f

/** How long the hint (and its moving symbol) stays before the lyric returns. */
private const val LyricIdleHintShowMs = 1_800L

@Composable
private fun ExpandedDetailPage(
    page: NowPlayingDetailPage,
    state: NowPlayingUiState.Playing,
    positionMs: () -> Long,
    aboutUiState: AboutUiState,
    notes: List<SongNote>,
    noteSortMode: NoteSortMode,
    onNoteSortModeChange: (NoteSortMode) -> Unit,
    lyricsAutoScroll: Boolean,
    lyricsRecenterTick: Int,
    onLyricsUserScroll: () -> Unit,
    onSeekToMs: (Long) -> Unit,
    onRetryCanonical: () -> Unit,
    onDeleteNote: (String) -> Unit,
    noteDraft: NoteDraftState,
    modifier: Modifier = Modifier,
    // The write bar below the page is open: the note list holds still and
    // shows where the draft will land.
    noteWriting: Boolean = false,
    lyricsViewportGrowthPx: () -> Int = { 0 },
    lyricsViewportGrowthAbovePx: () -> Int = lyricsViewportGrowthPx,
    lyricsSelection: LyricsSelectionState? = null,
    // The page's end padding up to the screen edge (single column): the held
    // last line may run on into it.
    lyricsEndOverflow: Dp = 0.dp,
    // Two-column focus (0..1, draw phase): the lyrics print as halftone.
    lyricsFocus: () -> Float = { 0f },
    // The About list's room past its last paragraph: the single column's Ask bar rides over the
    // page; the two-column page ends above its own action row.
    aboutBottomPadding: Dp = 96.dp,
    // YOI-65: false while Focus's ink owns the lyrics — the hidden list must not take a drag.
    lyricsScrollEnabled: Boolean = true,
) {
    val haptics = rememberYoinHaptics()
    when (page) {
        NowPlayingDetailPage.Lyrics -> LyricsFullscreenPane(
            selecting = lyricsSelection?.active == true,
            selectedLines = lyricsSelection?.selected.orEmpty(),
            onToggleLine = { index ->
                haptics.performTick()
                lyricsSelection?.toggle(index)
            },
            viewportGrowthPx = lyricsViewportGrowthPx,
            viewportGrowthAbovePx = lyricsViewportGrowthAbovePx,
            trackKey = state.songId,
            queueIndex = state.currentQueueIndex,
            // Every song's list opens on its title card, faint and never lit
            // (owner 2026-12, YOI-48). The up-next block stages the next
            // song's card at the top during the outro; without a card of its
            // own the next list swapped in a card's height higher, so the
            // lines jumped up a second after the song changed.
            songTitle = state.songTitle,
            artist = state.artist,
            upNext = state.upNextLyrics,
            durationMs = state.durationMs,
            lyrics = state.lyrics,
            positionMs = positionMs,
            loading = state.lyricsLoading,
            showTranslation = state.showLyricsTranslation,
            autoScrollEnabled = lyricsAutoScroll,
            recenterRequestKey = lyricsRecenterTick,
            onUserScroll = onLyricsUserScroll,
            onSeekToMs = onSeekToMs,
            endOverflow = lyricsEndOverflow,
            focus = lyricsFocus,
            scrollEnabled = lyricsScrollEnabled,
            modifier = modifier,
        )
        NowPlayingDetailPage.About -> AboutFullscreenPane(
            aboutUiState = aboutUiState,
            onRetryCanonical = onRetryCanonical,
            credits = state.lyricCredits,
            facts = state.spineFacts,
            contentBottomPadding = aboutBottomPadding,
            links = LocalConfiguration.current.locales[0].language.let { language ->
                remember(state.songTitle, state.artist, state.isSong, language) {
                    if (state.isSong) YoinAboutLinks.forSong(state.songTitle, state.artist, language) else emptyList()
                }
            },
            modifier = modifier,
        )
        // An Inbox entry's own audio (Inbox phase 2): no notes until it is kept in a library.
        NowPlayingDetailPage.Note -> if (state.temporary != null) {
            LockedNotePane(modifier)
        } else {
            val deletion = LocalNoteDeletion.current
            NoteFullscreenPane(
                notes = notes,
                sortMode = noteSortMode,
                onSortModeChange = onNoteSortModeChange,
                positionMs = positionMs,
                onSeekToMs = onSeekToMs,
                draftState = noteDraft,
                current = state.noteTarget(),
                writing = noteWriting,
                onDelete = onDeleteNote,
                deleted = deletion?.pending?.takeIf { it.isForSong(state.songId) },
                onUndoDelete = { deletion?.undo() },
                // The undo window waits for a finger on the list to lift.
                onListHeldChange = { held -> deletion?.onListHeldChange(held) },
                onSave = LocalNoteMenuSave.current ?: {},
                onShare = rememberNoteShare(),
                modifier = modifier,
            )
        }
    }
}

/**
 * Thin wrapper around [PlaybackControls] that owns the 4Hz playhead reads.
 * [positionMs]/[bufferedMs] are invoked HERE — a dedicated restartable scope —
 * so each position tick recomposes only this transport row, never the
 * enclosing Compact/Wide/Tabletop layout body. Progress/buffered fractions
 * are derived here too, so the callers stay entirely position-free.
 */
@Composable
private fun TickingPlaybackControls(
    isPlaying: Boolean,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    positionMs: () -> Long,
    bufferedMs: () -> Long,
    durationMs: Long,
    onSeek: (Float) -> Unit,
    playInteractionSource: MutableInteractionSource,
    nextInteractionSource: MutableInteractionSource,
    playPressed: Boolean,
    playMode: PlayMode = PlayMode.RepeatAll,
    onSetPlayMode: (PlayMode) -> Unit = {},
    controlSize: Dp = 56.dp,
    noteAnchorsMs: List<Long> = emptyList(),
    modifier: Modifier = Modifier,
    live: Boolean = true,
    prevToTopRow: Float = 0f,
    atEase: () -> Float = { 0f },
    labelsBesideWave: Boolean = false,
    progressFirst: Boolean = false,
) {
    val position = positionMs()
    val progress = if (durationMs > 0) {
        (position.toFloat() / durationMs).coerceIn(0f, 1f)
    } else {
        0f
    }
    val buffered = if (durationMs > 0) {
        (bufferedMs().toFloat() / durationMs).coerceIn(0f, 1f)
    } else {
        0f
    }
    PlaybackControls(
        noteAnchorsMs = noteAnchorsMs,
        isPlaying = isPlaying,
        onTogglePlayPause = onTogglePlayPause,
        onSkipNext = onSkipNext,
        onSkipPrevious = onSkipPrevious,
        positionMs = position,
        durationMs = durationMs,
        progress = progress,
        buffered = buffered,
        onSeek = onSeek,
        playInteractionSource = playInteractionSource,
        nextInteractionSource = nextInteractionSource,
        playPressed = playPressed,
        playMode = playMode,
        onSetPlayMode = onSetPlayMode,
        controlSize = controlSize,
        modifier = modifier,
        live = live,
        prevToTopRow = prevToTopRow,
        atEase = atEase,
        labelsBesideWave = labelsBesideWave,
        progressFirst = progressFirst,
    )
}

/** Tags the Focus v15 stage while a layout has handed focus to it (tests). */
internal const val FocusInkStageTag = "focus-ink-stage"

/** 0..1 smoothstep of [x] clamped to 0..1. */
private fun smoothstepUnit(x: Float): Float {
    val t = x.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/** Focus v15's stage, for the phone column to report where its transport sits (FocusInkStage). */
internal val LocalFocusInkHost = staticCompositionLocalOf<FocusInkHost?> { null }

@Composable
private fun StageHeightSlot(
    // All three read at layout / draw time: a reshape frame moves the slot without recomposing it.
    height: () -> Dp,
    alpha: () -> Float,
    modifier: Modifier = Modifier,
    width: (() -> Dp)? = null,
    // Whether what stands out of the slot is cut; null: always.
    clip: (() -> Boolean)? = null,
    content: @Composable () -> Unit,
) {
    val sizedModifier = if (width != null) {
        modifier
            .liveWidth(width)
            .liveHeight(height)
    } else {
        modifier
            .fillMaxWidth()
            .liveHeight(height)
    }
    Box(
        modifier = sizedModifier
            .then(if (clip == null) Modifier.clipToBounds() else Modifier.graphicsLayer { this.clip = clip() })
            .graphicsLayer { this.alpha = alpha().coerceIn(0f, 1f) },
    ) {
        content()
    }
}

/**
 * The two columns' lyric keys fold with their slot (idle, and through Focus). They stay whole on the slot's foot and
 * fade with it: gone by the time it is a [LyricKeysReach] lower than they are, where they would reach the lyrics.
 */
internal fun lyricKeysShown(height: Dp, open: Dp, key: Dp): Float {
    val gone = key - LyricKeysReach
    return ((height - gone) / (open - gone)).coerceIn(0f, 1f)
}

/** Cut while the slot is open (as it always was) and once they are gone: unseen keys must take no taps from the lyrics. */
internal fun lyricKeysClipped(height: Dp, open: Dp, key: Dp): Boolean =
    height >= open || lyricKeysShown(height, open, key) <= 0f

/** Keeps the height the content has in the [open] slot, on its foot, while the slot is lower. */
private fun Modifier.keepOpen(height: () -> Dp, open: Dp): Modifier = this
    .fillMaxWidth()
    .wrapContentHeight(Alignment.Bottom, unbounded = true)
    .liveHeight { maxOf(height(), open) }

/** The gap between the lyrics and their keys. */
private val LyricKeysReach = 12.dp

/**
 * How far the title reaches past each side of its column, [offset] in from the window's edges: at rest none
 * ([restOffset] is the column's own margin there), in full [focus] all the way out. The title's edge goes
 * straight between the two while the column narrows under it.
 */
internal fun focusHeroSpread(restOffset: Dp, offset: Dp, focus: Float): Dp =
    (offset - restOffset * (1f - focus.coerceIn(0f, 1f))).coerceAtLeast(0.dp)

/** Lays the content out [by] wider on each side than its place, which keeps its size; read at layout, as [liveWidth]. */
private fun Modifier.spreadSideways(by: () -> Dp): Modifier = layout { measurable, constraints ->
    val extra = by().roundToPx()
    val placeable = measurable.measure(constraints.offset(horizontal = extra * 2))
    layout((placeable.width - extra * 2).coerceAtLeast(0), placeable.height) { placeable.place(-extra, 0) }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun CompactBottomHero(
    state: NowPlayingUiState.Playing,
    // Read in the layer and draw only: every press of the transport springs them.
    titleStretchScale: () -> Float,
    artistStretchScale: () -> Float,
    titleRouteInteraction: NowPlayingRouteInteraction?,
    artistRouteInteraction: NowPlayingRouteInteraction?,
    sharedTransitionScope: SharedTransitionScope?,
    animatedVisibilityScope: AnimatedVisibilityScope?,
    height: () -> Dp,
    alpha: () -> Float,
    modifier: Modifier = Modifier,
    // Short windows (the height budget's one-row hero): title, then the
    // artist on the same baseline.
    oneLine: Boolean = false,
) {
    // Reopened before its close finished, Now Playing keeps this composition,
    // and the one-row hero's reused title/artist bounds then settle on the
    // pill's rect instead of morphing (the pill's small title is drawn there,
    // the hero title is gone until the transition ends). Each open gets fresh
    // shared-bounds nodes, as a first open does.
    val heroOpenCount = remember { intArrayOf(0) }
    val heroOpening = animatedVisibilityScope?.transition?.targetState == EnterExitState.Visible
    val heroOpenGeneration = remember(heroOpening) {
        if (heroOpening) ++heroOpenCount[0] else heroOpenCount[0]
    }
    val heroBounds = rememberPillBoundsTransform()
    StageHeightSlot(height = height, alpha = alpha, modifier = modifier) {
        key(heroOpenGeneration) {
            val titleModifier = if (
                sharedTransitionScope != null &&
                animatedVisibilityScope != null
            ) {
                val sharedContentConfig =
                    rememberActiveOnlySharedContentConfig(
                        animatedVisibilityScope = animatedVisibilityScope,
                    )
                with(sharedTransitionScope) {
                    Modifier
                        .sharedBounds(
                            sharedContentState = rememberSharedContentState(
                                key = "np_title",
                                config = sharedContentConfig,
                            ),
                            animatedVisibilityScope = rememberPillFlight(animatedVisibilityScope),
                            enter = PillTextHandOver.targetContentEnter,
                            exit = PillTextHandOver.initialContentExit,
                            boundsTransform = heroBounds,
                            resizeMode = NowPlayingHeroTextResize,
                        )
                }
            } else {
                Modifier
            }
            val titleClickModifier = titleRouteInteraction?.let { routeInteraction ->
                Modifier
                    .graphicsLayer {
                        scaleX = routeInteraction.scaleX
                        transformOrigin = TransformOrigin(0f, 0.5f)
                    }
                    .pointerPressPreview(routeInteraction.interactionSource)
                    .noRippleClickable(
                        interactionSource = routeInteraction.interactionSource,
                        onClick = routeInteraction.onClick,
                    )
            } ?: Modifier
            val artistModifier = if (
                sharedTransitionScope != null &&
                animatedVisibilityScope != null
            ) {
                val sharedContentConfig =
                    rememberActiveOnlySharedContentConfig(
                        animatedVisibilityScope = animatedVisibilityScope,
                    )
                with(sharedTransitionScope) {
                    Modifier
                        .sharedBounds(
                            sharedContentState = rememberSharedContentState(
                                key = "np_artist",
                                config = sharedContentConfig,
                            ),
                            animatedVisibilityScope = rememberPillFlight(animatedVisibilityScope),
                            enter = PillTextHandOver.targetContentEnter,
                            exit = PillTextHandOver.initialContentExit,
                            boundsTransform = heroBounds,
                            resizeMode = NowPlayingHeroTextResize,
                        )
                }
            } else {
                Modifier
            }
            val artistClickModifier = artistRouteInteraction?.let { routeInteraction ->
                Modifier
                    .graphicsLayer {
                        scaleX = routeInteraction.scaleX
                        transformOrigin = TransformOrigin(0f, 0.5f)
                    }
                    .pointerPressPreview(routeInteraction.interactionSource)
                    .noRippleClickable(
                        interactionSource = routeInteraction.interactionSource,
                        onClick = routeInteraction.onClick,
                    )
            } ?: Modifier
            val artistStyle = MaterialTheme.typography.titleMedium.copy(
                fontSize = MaterialTheme.typography.titleMedium.fontSize * 0.9f,
            )
            val artistSpot = rememberInkSpot()
            val restingInk = LocalRestingInk.current
            val artistInk = rememberRestingInk(artistSpot, MaterialTheme.colorScheme.onSurfaceVariant)
            val titleInk = rememberRestingInk(artistSpot, MaterialTheme.colorScheme.onSurface)
            val artistColor = rememberFocusTextColor(artistInk, dim = true)
            val titleColor = rememberFocusTextColor(titleInk, dim = false)
            val artistMarquee = LocalMotionProfile.current != MotionProfile.AdaptiveReduced
            val artistText: @Composable (Modifier) -> Unit = { textModifier ->
                // A long artist scrolls rather than ending in "…" (YOI-71); it hugs its text, so the
                // one-line row still gives the title what a short artist leaves.
                MarqueeText(
                    text = state.artist,
                    style = artistStyle,
                    color = artistColor,
                    running = artistMarquee,
                    modifier = textModifier
                        .width(IntrinsicSize.Max)
                        .inkSpot(artistSpot, restingInk)
                        .graphicsLayer {
                            scaleX = artistStretchScale()
                            transformOrigin = TransformOrigin(0f, 0.5f)
                        },
                )
            }
            val titlePlayingStretchScale = if (LocalMotionProfile.current == MotionProfile.AdaptiveReduced) {
                1.01f
            } else {
                1.03f
            }
            if (oneLine) {
                // The title's stretch (playing) and press scale grow it past its
                // layout box from the start edge; the artist rides that growth
                // so the gap holds instead of the title running onto the artist
                // (owner 2026-10-29, Fold outer screen). It rides only into the
                // row's free end: a long (marquee) title fills the row, so there
                // the title's growth is clipped at its own slot instead and the
                // artist stays put, never pushed off the edge (owner 2026-10-30).
                var titleWidthPx by remember { mutableIntStateOf(0) }
                var artistWidthPx by remember { mutableIntStateOf(0) }
                var rowWidthPx by remember { mutableIntStateOf(0) }
                val gapPx = with(LocalDensity.current) { HeroOneLineGap.toPx() }
                val ltr = LocalLayoutDirection.current == LayoutDirection.Ltr
                fun titleGrowthPx(): Float {
                    val grown = titleStretchScale() * (titleRouteInteraction?.scaleX ?: 1f) - 1f
                    return ceil(titleWidthPx * grown.coerceAtLeast(0f))
                }
                fun rowFreePx(): Float = (rowWidthPx - titleWidthPx - gapPx - artistWidthPx).coerceAtLeast(0f)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onSizeChanged { rowWidthPx = it.width },
                    horizontalArrangement = Arrangement.spacedBy(HeroOneLineGap),
                ) {
                    // The artist is measured first (capped), the title takes
                    // the rest and marquees when it overflows.
                    Box(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .alignByBaseline()
                            .onSizeChanged { titleWidthPx = it.width }
                            // Only the end edge clips (glyph tops and the start stay whole).
                            .drawWithContent {
                                if (!ltr) {
                                    drawContent()
                                    return@drawWithContent
                                }
                                val end = size.width + minOf(titleGrowthPx(), rowFreePx())
                                clipRect(
                                    left = -size.width,
                                    top = -size.height,
                                    right = end,
                                    bottom = size.height * 2f,
                                ) {
                                    this@drawWithContent.drawContent()
                                }
                            }
                            .then(titleModifier)
                            .then(titleClickModifier),
                    ) {
                        NowPlayingMarqueeTitle(
                            text = state.songTitle,
                            explicit = state.isExplicit,
                            style = MaterialTheme.typography.displaySmall,
                            color = titleColor,
                            stretchScale = titleStretchScale,
                            overflowStretchScale = titlePlayingStretchScale,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .maxWidthFraction(HeroOneLineArtistShare)
                            .alignByBaseline()
                            .onSizeChanged { artistWidthPx = it.width }
                            .graphicsLayer {
                                if (ltr) translationX = minOf(titleGrowthPx(), rowFreePx())
                            }
                            .then(artistModifier)
                            .then(artistClickModifier),
                    ) {
                        artistText(Modifier)
                    }
                }
            } else {
                Column(modifier = Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(artistModifier),
                    ) {
                        // The format tags ride the artist line: no height of their own.
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(modifier = Modifier.weight(1f, fill = false).then(artistClickModifier)) {
                                artistText(Modifier)
                            }
                            NowPlayingFormatTags(state)
                        }
                    }
                    Spacer(modifier = Modifier.height(2.dp))

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(titleModifier)
                            .then(titleClickModifier),
                    ) {
                        NowPlayingMarqueeTitle(
                            text = state.songTitle,
                            explicit = state.isExplicit,
                            style = MaterialTheme.typography.displaySmall,
                            color = titleColor,
                            stretchScale = titleStretchScale,
                            overflowStretchScale = titlePlayingStretchScale,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

/** What the spine reads for [state]: the cached About credits and the server's facts ([quality]: the file's own among them). */
@Composable
private fun rememberNowPlayingSpineItems(
    state: NowPlayingUiState.Playing,
    aboutUiState: AboutUiState,
    quality: Boolean = true,
): List<SpineItem> {
    val labels = rememberSpineLabels()
    val aboutEntries = (aboutUiState as? AboutUiState.Ready)?.entries.orEmpty()
    return remember(aboutEntries, state.lyricCredits, state.spineFacts, state.songId, labels, quality) {
        spineItems(
            entries = aboutEntries,
            credits = state.lyricCredits,
            facts = if (quality) state.spineFacts else state.spineFacts?.withoutQuality(),
            albumName = state.albumName,
            artist = state.artist,
            title = state.songTitle,
            labels = labels,
        )
    }
}

@Composable
private fun DockedAlbumCover(
    coverArtUrl: String?,
    interactionSource: MutableInteractionSource?,
    modifier: Modifier = Modifier,
) {
    PlainAlbumCover(
        coverArtUrl = coverArtUrl,
        interactionSource = interactionSource,
        modifier = modifier,
        shape = YoinArtworkShapes.NowPlayingCoverDocked,
    )
}

@Composable
internal fun PlainAlbumCover(
    coverArtUrl: String?,
    interactionSource: MutableInteractionSource?,
    modifier: Modifier = Modifier,
    shape: androidx.compose.ui.graphics.Shape,
    border: BorderStroke? = null,
    filterQuality: FilterQuality = FilterQuality.Low,
    requestSizePx: Int? = null,
) {
    ExpressiveMediaArtwork(
        model = coverArtUrl,
        contentDescription = stringResource(R.string.np_cd_plain_album_cover),
        modifier = modifier,
        shape = shape,
        fallbackIcon = YoinSymbols.PlayArrow,
        interactionSource = interactionSource,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = border,
        filterQuality = filterQuality,
        requestSizePx = requestSizePx,
    )
}

private fun lerpDp(start: Dp, end: Dp, fraction: Float): Dp =
    start + (end - start) * fraction.coerceIn(0f, 1f)

// The active line's index (0 before the first timestamp, -1 with no lyrics)
// and the text to show for it.
private fun List<LyricLine>.currentLyricLine(
    positionMs: Long,
    showTranslation: Boolean,
): Pair<Int, String> {
    if (isEmpty()) return -1 to ""
    val index = indexOfLast { line ->
        line.startMs?.let { positionMs >= it } == true
    }.coerceAtLeast(0)
    val active = this[index]
    val text = if (showTranslation && !active.translation.isNullOrBlank()) {
        active.translation.orEmpty()
    } else {
        active.text
    }
    return index to text
}

private fun Modifier.tapWithoutConsumingDrag(
    enabled: Boolean = true,
    onTap: () -> Unit,
): Modifier = if (!enabled) {
    this
} else {
    composed {
        val latestOnTap by rememberUpdatedState(onTap)
        pointerInput(Unit) {
            detectTapGestures {
                latestOnTap()
            }
        }
    }
}

private const val NowPlayingRouteNavigationDelayMs = 72L

/** The one tappable lyric line that replaces tabs + lyric window on 16:9 screens. */
internal val OneLineLyricRowHeight = 44.dp

/** The Expanded stage's fixed geometry (the budget's third endpoint). */
private val ExpandedTopBarHeight = 56.dp

/** The text tabs not chosen: quiet, but never the chosen one's weight. */
internal const val UnselectedTextTabAlpha = 0.55f

/** The top bar's touch height; in focus its slot shrinks below it and clips. */
private val TopBarTouchHeight = 48.dp
private val ExpandedCoverGap = 8.dp
private val ExpandedTabRowHeight = 52.dp
private val ExpandedTabGap = 12.dp
private val ExpandedAccessoryHeight = 68.dp

/** The lyric tools' keys in the bottom row. */
private val LyricKeySize = 52.dp

/** The wide layout's right-column action bar (lyric tools / Ask Gemini) at rest. */
private val WideAccessoryHeight = 68.dp
private val DockedCoverSlot = 48.dp

// The stage top bar's back arrow: the 48dp touch target and the 40dp state layer an M3 IconButton draws.
private val StageBackArrowTarget = 48.dp
private val StageBackArrowRipple = 20.dp

/** Caps a child at [fraction] of the width offered to it, keeping it no wider than its content. */
private fun Modifier.maxWidthFraction(fraction: Float): Modifier = layout { measurable, constraints ->
    val cap = if (constraints.hasBoundedWidth) (constraints.maxWidth * fraction).roundToInt() else constraints.maxWidth
    val placeable = measurable.measure(constraints.copy(minWidth = 0, maxWidth = cap))
    layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
}

/** The one-row hero: gap after the title; the artist takes at most this share. */
internal val HeroOneLineGap = 12.dp

private const val HeroOneLineArtistShare = 0.4f

/** Enlarged phone: the lyric tools at the end of the tab row. */

private val WideColumnGap = 24.dp
private val WideFramePadding = 24.dp

/** The least air under the wide two columns: what a tablet's navigation bar gives them, or a short window's half of it. */
private val WideBottomAir = listOf(32.dp, 16.dp)

/** Taller than this × its width, a window leaves the ink lyrics their rows under the big cover at the column's width. */
private const val InkNearSquare = 1.3f

/** The standard rating column beside the two-pane cover (the side minus its gap). */
private val DualPaneRatingColumn = 56.dp
private val WideTopBarHeight = 48.dp

/** The docked cover's left edge in the two-column left page: past the back arrow's target and its 4dp gap. */
private val WideDockedCoverX = StageBackArrowTarget + 4.dp
private const val HiddenLayerVisibilityThreshold = 0.01f

internal data class NowPlayingRouteInteraction(
    val interactionSource: MutableInteractionSource,
    val scaleX: Float,
    val onClick: () -> Unit,
)

@Composable
private fun rememberNowPlayingRouteInteraction(
    onNavigate: () -> Unit,
    pressedScale: Float = 1.08f,
    releaseScale: Float = 0.93f,
): NowPlayingRouteInteraction {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val latestOnNavigate by rememberUpdatedState(onNavigate)
    val scope = rememberCoroutineScope()
    var releasePulse by remember { mutableIntStateOf(0) }
    var releaseActive by remember { mutableStateOf(false) }
    var navigationPending by remember { mutableStateOf(false) }

    LaunchedEffect(releasePulse) {
        if (releasePulse == 0) return@LaunchedEffect
        releaseActive = true
        delay(NowPlayingRouteNavigationDelayMs)
        releaseActive = false
    }

    val scaleX by animateFloatAsState(
        targetValue = when {
            isPressed -> pressedScale
            releaseActive -> releaseScale
            else -> 1f
        },
        animationSpec = if (isPressed || releaseActive) {
            YoinMotion.fastSpatialSpec<Float>(role = YoinMotionRole.Expressive)
        } else {
            YoinMotion.defaultSpatialSpec<Float>(role = YoinMotionRole.Expressive)
        },
        label = "nowPlayingRouteScaleX",
    )

    val onClick = {
        if (!navigationPending) {
            releasePulse++
            navigationPending = true
            scope.launch {
                try {
                    delay(NowPlayingRouteNavigationDelayMs)
                    latestOnNavigate()
                } finally {
                    navigationPending = false
                }
            }
        }
    }

    return NowPlayingRouteInteraction(
        interactionSource = interactionSource,
        scaleX = scaleX,
        onClick = onClick,
    )
}

@Composable
private fun PlayingFromLabel(
    activityContext: ActivityContext,
    fallbackAlbumName: String,
    onAlbumClick: (String) -> Unit,
    onArtistClick: (String) -> Unit,
    onPlaylistClick: (String) -> Unit,
    onBlendClick: ((String) -> Unit)? = null,
    singleLine: Boolean = false,
    modifier: Modifier = Modifier,
    /**
     * Only the album / playlist / artist name, on one line, without the small
     * "PLAYING FROM ALBUM" over it: a bar that also carries the tabs and a
     * trailing control (the dense two-column top row) keeps the one line that names it.
     */
    nameOnly: Boolean = false,
    /** An Inbox entry's own audio plays (Inbox phase 2): the small 收件箱 badge instead. */
    temporary: NowPlayingTemporaryUi? = null,
) {
    if (temporary != null) {
        Box(modifier, contentAlignment = Alignment.CenterStart) { TemporaryBadge(temporary) }
        return
    }
    val kindLabel: String?
    val nameLabel: String
    val clickAction: (() -> Unit)?
    when (activityContext) {
        is ActivityContext.Album -> {
            kindLabel = stringResource(R.string.np_from_album)
            nameLabel = activityContext.shownAlbumName
            clickAction = { onAlbumClick(activityContext.albumId) }
        }
        is ActivityContext.Playlist -> {
            kindLabel = stringResource(R.string.np_from_playlist)
            nameLabel = activityContext.playlistName
            clickAction = { onPlaylistClick(activityContext.playlistId) }
        }
        is ActivityContext.Artist -> {
            kindLabel = stringResource(R.string.np_from_artist)
            nameLabel = activityContext.artistName
            clickAction = { onArtistClick(activityContext.artistId) }
        }
        is ActivityContext.Blend -> {
            kindLabel = stringResource(R.string.np_from_blend)
            nameLabel = activityContext.blendName
            clickAction = onBlendClick?.let { callback -> { callback(activityContext.blendId) } }
        }
        is ActivityContext.LikedSongs,
        ActivityContext.None,
        -> {
            kindLabel = null
            nameLabel = stringResource(R.string.np_from_now_playing)
            clickAction = null
        }
    }

    val routeInteraction = clickAction?.let { action ->
        rememberNowPlayingRouteInteraction(onNavigate = action)
    }
    val interactionModifier = Modifier
        .then(
            routeInteraction?.let { interaction ->
                Modifier
                    .graphicsLayer {
                        scaleX = interaction.scaleX
                        transformOrigin = TransformOrigin(0f, 0.5f)
                    }
                    .pointerPressPreview(interaction.interactionSource)
                    .noRippleClickable(
                        interactionSource = interaction.interactionSource,
                        onClick = interaction.onClick,
                    )
            } ?: Modifier
        )
        .padding(vertical = 2.dp, horizontal = 4.dp)
    val columnModifier = modifier.then(interactionModifier)
    val ink = roomInk()

    // The album / playlist / artist name scrolls rather than ending in "…" (YOI-71), hugging its text.
    // (held still in a Tips demo: a running marquee keeps its scripted frames from settling, and its taps land early)
    val nameMarquee = LocalMotionProfile.current != MotionProfile.AdaptiveReduced && LocalDemoTargets.current == null
    if (nameOnly && kindLabel != null) {
        MarqueeText(
            text = nameLabel,
            style = MaterialTheme.typography.labelMedium,
            color = ink.strong,
            running = nameMarquee,
            modifier = columnModifier.width(IntrinsicSize.Max),
        )
    } else if (singleLine && kindLabel != null) {
        // Wide: kind + name on ONE horizontal line using the full bar width, so
        // the label never wraps to a second row.
        Row(
            modifier = columnModifier,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = kindLabel,
                style = MaterialTheme.typography.labelSmall,
                color = ink.quiet.copy(alpha = ink.labelAlpha(0.55f)),
                maxLines = 1,
                overflow = TextOverflow.Clip,
            )
            Spacer(modifier = Modifier.width(6.dp))
            MarqueeText(
                text = nameLabel,
                style = MaterialTheme.typography.labelMedium,
                color = ink.strong,
                running = nameMarquee,
                modifier = Modifier.weight(1f, fill = false).width(IntrinsicSize.Max),
            )
        }
    } else {
        Column(modifier = columnModifier) {
            if (kindLabel != null) {
                Text(
                    text = kindLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = ink.quiet.copy(alpha = ink.labelAlpha(0.55f)),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                MarqueeText(
                    text = nameLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = ink.strong,
                    running = nameMarquee,
                    modifier = Modifier.width(IntrinsicSize.Max),
                )
            } else {
                Text(
                    text = nameLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = ink.quiet.copy(alpha = ink.labelAlpha(0.72f)),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** The spine shows only in a band at least this wide. */
private val SpineMinWidth = 24.dp

/** Test tag of the single column's cover. */
internal const val StageCoverTag = "np_stage_cover"

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun FavoriteButton(
    isStarred: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    actionLabel: String = stringResource(
        if (isStarred) R.string.np_cd_remove_favorite else R.string.np_cd_add_favorite,
    ),
    modifier: Modifier = Modifier,
    // NowPlayingUiState.Playing.favoriteQuietFlips: late answers from Spotify crossfade, no beat.
    quietFlips: Int = 0,
) {
    ProvideYoinMotionRole(role = YoinMotionRole.Standard) {
        val haptics = rememberYoinHaptics()
        val heartColor by animateColorAsState(
            targetValue = if (isStarred) {
                MaterialTheme.colorScheme.onTertiary
            } else {
                MaterialTheme.colorScheme.onTertiaryContainer
            },
            animationSpec = YoinMotion.defaultEffectsSpec(),
            label = "heartColor",
        )
        val heartContainerColor by animateColorAsState(
            targetValue = if (isStarred) {
                MaterialTheme.colorScheme.tertiary
            } else {
                MaterialTheme.colorScheme.tertiaryContainer
            },
            animationSpec = YoinMotion.defaultEffectsSpec(),
            label = "heartContainerColor",
        )

        // Drop FilledIconButton's single-click overload — a secondary
        // pointerInput layered on top breaks the ripple on some API levels.
        // Replicate its look (44dp circle, filled-tonal palette) with a Box
        // and put both click + long-click on the same combinedClickable so
        // gesture dispatch stays on one clickable node.
        val interactionSource = remember { MutableInteractionSource() }
        // Action lights (ActionGlow.kt): the heart fills or empties with a light from itself.
        val glowSignal = LocalNowPlayingTransportSignal.current
        val glowBounds = remember { GlowBounds() }
        val pop = rememberTogglePop()
        Box(
            modifier = modifier
                .size(44.dp)
                .minimumTouchTarget()
                .trackGlowBounds(glowBounds)
                .graphicsLayer {
                    scaleX = pop.scale
                    scaleY = pop.scale
                }
                .clip(CircleShape)
                .background(heartContainerColor)
                .handPointer()
                .combinedClickable(
                    interactionSource = interactionSource,
                    indication = ripple(),
                    onClick = {
                        pop.pop(filling = !isStarred)
                        if (!isStarred) {
                            haptics.performConfirm()
                        } else {
                            haptics.performTick()
                        }
                        glowSignal?.glow(
                            if (isStarred) ActionGlowKind.FavoriteOff else ActionGlowKind.FavoriteOn,
                            glowBounds.rootBounds,
                        )
                        onClick()
                    },
                    onLongClick = onLongClick?.let { longClick ->
                        {
                            haptics.performLongPress()
                            glowSignal?.glow(ActionGlowKind.GatherInto, glowBounds.rootBounds)
                            longClick()
                        }
                    },
                    role = Role.Button,
                ),
            contentAlignment = Alignment.Center,
        ) {
            FavoriteGlyphIcon(
                favorite = isStarred,
                quietFlips = quietFlips,
                contentDescription = actionLabel,
                tint = heartColor,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun AlbumCover(
    songId: String,
    coverArtUrl: String?,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    modifier: Modifier = Modifier,
    sharedTransitionEnabled: Boolean = true,
    revealDirection: Int = 1,
    // Press dip: the biggest tap target on the screen shouldn't be the only
    // silent one — forwarded to ExpressiveMediaArtwork's elasticPress.
    interactionSource: MutableInteractionSource? = null,
    // The long-press song sheet (see nowPlayingCoverGestures).
    menu: CoverMenuState? = null,
) {
    val baseModifier = modifier
        .aspectRatio(1f)
    val coverBounds = rememberPillBoundsTransform()

    val finalModifier = if (
        sharedTransitionScope != null &&
        animatedVisibilityScope != null
    ) {
        val sharedContentConfig =
            rememberActiveOnlySharedContentConfig(
                animatedVisibilityScope = animatedVisibilityScope,
                enabled = sharedTransitionEnabled,
            )
        with(sharedTransitionScope) {
            baseModifier.sharedBounds(
                sharedContentState = rememberSharedContentState(
                    key = nowPlayingCoverSharedKey(songId),
                    config = sharedContentConfig,
                ),
                animatedVisibilityScope = rememberPillFlight(animatedVisibilityScope),
                boundsTransform = coverBounds,
            )
        }
    } else {
        baseModifier
    }

    val artwork: @Composable (Modifier) -> Unit = { artworkModifier ->
        ExpressiveMediaArtwork(
            model = coverArtUrl,
            reveal = com.gpo.yoin.ui.component.ArtworkReveal.DotDissolve,
            revealDirection = revealDirection,
            contentDescription = stringResource(R.string.np_cd_album_cover),
            modifier = artworkModifier,
            shape = YoinArtworkShapes.NowPlayingCover,
            fallbackIcon = YoinSymbols.PlayArrow,
            interactionSource = interactionSource,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            border = null,
        )
    }
    artwork(finalModifier)
    // The song sheet is its own window; it only needs to be composed here while open.
    if (menu != null) NowPlayingCoverMenu(songId = songId, menu = menu)
}

/**
 * The Now Playing title on one line: scrolls (marquee) when it doesn't fit, else sits at its
 * width, stretched by [stretchScale] from its start. [explicit]: the "E" badge ([ExplicitBadge])
 * follows it, taken out of the title's room first so it never scrolls away, and rides the stretch.
 * With the system's animations removed, a title that doesn't fit stays and ends in "…".
 */
@Composable
internal fun NowPlayingMarqueeTitle(
    text: String,
    style: androidx.compose.ui.text.TextStyle,
    color: androidx.compose.ui.graphics.Color,
    stretchScale: () -> Float,
    modifier: Modifier = Modifier,
    overflowStretchScale: Float = 1f,
    explicit: Boolean = false,
) {
    // "Explicit" is said by the title, so TalkBack reads it even where the badge is left out.
    BoxWithConstraints(modifier = if (explicit) modifier.explicitTitleSemantics() else modifier) {
        val textMeasurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val layoutDirection = LocalLayoutDirection.current
        val fallbackSize = androidx.compose.material3.LocalTextStyle.current.fontSize
        val effectiveOverflowScale = overflowStretchScale.coerceAtLeast(1f)
        val measuredWidthPx = remember(text, style, textMeasurer, density, layoutDirection) {
            textMeasurer.measure(
                text = AnnotatedString(text),
                style = style,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip,
                constraints = Constraints(maxWidth = Constraints.Infinity),
            ).size.width
        }
        val fullBadgeRoomPx = if (explicit) {
            with(density) {
                ceil(explicitBadgeSidePx(style, fallbackSize, hero = true)).toInt() +
                    explicitBadgeGapPx(style, fallbackSize, hero = true)
            }
        } else {
            0
        }
        // The title wins: in a box too narrow to leave it half (or all of itself), no badge.
        val showBadge = explicit && (
            constraints.maxWidth == Constraints.Infinity ||
                explicitBadgeFits(constraints.maxWidth, constraints.maxWidth - fullBadgeRoomPx, measuredWidthPx)
            )
        val badgeRoomPx = if (showBadge) fullBadgeRoomPx else 0
        val availableWidthPx = if (constraints.maxWidth == Constraints.Infinity) {
            Constraints.Infinity
        } else {
            (constraints.maxWidth - badgeRoomPx).coerceAtLeast(0)
        }
        val shouldMarquee = availableWidthPx > 0 && availableWidthPx != Constraints.Infinity &&
            ceil(measuredWidthPx * effectiveOverflowScale).toInt() > availableWidthPx
        val originX = if (layoutDirection == LayoutDirection.Ltr) 0f else 1f
        val still = rememberAnimationsRemoved()

        val title: @Composable () -> Unit = {
            if (shouldMarquee) {
                Box(
                    modifier = Modifier
                        .then(
                            if (showBadge) {
                                Modifier.width(with(density) { availableWidthPx.toDp() })
                            } else {
                                Modifier.fillMaxWidth()
                            },
                        )
                        .clipToBounds()
                        .then(
                            if (still) {
                                Modifier
                            } else {
                                Modifier
                                    .horizontalFadeMask(edgeWidth = 28.dp)
                                    .basicMarquee(
                                        iterations = Int.MAX_VALUE,
                                        repeatDelayMillis = 2000,
                                        initialDelayMillis = 1500,
                                    )
                            },
                        ),
                ) {
                    Text(
                        text = text,
                        style = style,
                        color = color,
                        maxLines = 1,
                        softWrap = false,
                        overflow = if (still) TextOverflow.Ellipsis else TextOverflow.Clip,
                        modifier = Modifier
                            .layout { measurable, constraints ->
                                // Standing still, the "…" has to fit the room at the title's full stretch.
                                val room = if (still) {
                                    constraints.copy(maxWidth = (constraints.maxWidth / effectiveOverflowScale).toInt())
                                } else {
                                    constraints
                                }
                                val placeable = measurable.measure(room)
                                val scaledWidth = ceil(placeable.width * effectiveOverflowScale).toInt()
                                val baseline = placeable[FirstBaseline]
                                val alignmentLines: Map<AlignmentLine, Int> =
                                    if (baseline != AlignmentLine.Unspecified) {
                                        mapOf<AlignmentLine, Int>(FirstBaseline to baseline)
                                    } else {
                                        emptyMap()
                                    }
                                layout(scaledWidth, placeable.height, alignmentLines = alignmentLines) {
                                    placeable.placeRelative(0, 0)
                                }
                            }
                            .graphicsLayer {
                                scaleX = stretchScale()
                                transformOrigin = TransformOrigin(originX, 0.5f)
                            },
                    )
                }
            } else {
                // A title that fits wraps its text, so a one-row hero can set the
                // artist right after it; the caller's modifier decides the width.
                Box {
                    Text(
                        text = text,
                        style = style,
                        color = color,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Clip,
                        modifier = Modifier.graphicsLayer {
                            scaleX = stretchScale()
                            transformOrigin = TransformOrigin(originX, 0.5f)
                        },
                    )
                }
            }
        }
        if (!showBadge) {
            title()
            return@BoxWithConstraints
        }
        // The badge sits on the title's baseline (its square's bottom is its baseline).
        Row {
            Box(modifier = Modifier.alignByBaseline()) { title() }
            ExplicitBadge(
                textStyle = style,
                describe = false,
                hero = true,
                modifier = Modifier
                    .alignByBaseline()
                    .padding(start = with(density) { explicitBadgeGapPx(style, fallbackSize, hero = true).toDp() })
                    .graphicsLayer {
                        // Rides the fitted title's stretch, so the gap stays the same.
                        if (!shouldMarquee) {
                            val growth = measuredWidthPx * (stretchScale() - 1f)
                            translationX = if (layoutDirection == LayoutDirection.Ltr) growth else -growth
                        }
                    },
            )
        }
    }
}

// ── Previews ────────────────────────────────────────────────────────────

private val previewPlayingState = NowPlayingUiState.Playing(
    songTitle = "Starlight",
    artist = "Muse",
    albumName = "Black Holes and Revelations",
    coverArtUrl = null,
    isPlaying = true,
    durationMs = 240_000L,
    songId = "1",
    rating = 7.4f,
    isStarred = true,
    lyrics = listOf(
        LyricLine(startMs = 0, text = "Far away…"),
        LyricLine(startMs = 60_000, text = "This ship is taking me far away"),
        LyricLine(startMs = 120_000, text = "Far away from the memories"),
        LyricLine(startMs = 180_000, text = "Of the people who care if I live or die"),
    ),
    showLyricsTranslation = false,
    lyricsActionInFlight = null,
    lyricsLoading = false,
    queue = listOf(
        QueueItem("1", "Starlight", "Muse", null),
        QueueItem("2", "Supermassive Black Hole", "Muse", null),
        QueueItem("3", "Map of the Problematique", "Muse", null),
    ),
    currentQueueIndex = 0,
    playMode = PlayMode.RepeatAll,
    albumId = null,
    artistId = null,
    activityContext = ActivityContext.None,
)

@Preview(showBackground = true, backgroundColor = 0xFF1C1B1F, showSystemUi = true)
@Composable
private fun NowPlayingScreenPlayingPreview() {
    YoinTheme {
        NowPlayingScreen(
            uiState = previewPlayingState,
            positionMs = { 125_000L },
            bufferedMs = { 180_000L },
            hasAudioSpectrum = true,
            onTogglePlayPause = {},
            onSkipNext = {},
            onSkipPrevious = {},
            onSeek = {},
            onRatingChange = {},
            onToggleFavorite = {},
            onAddCurrentToPlaylist = {},
            onSkipToQueueItem = {},
        )
    }
}

/** One breakpoint of the player (断点交接 §3 previews: 16:9, enlarged, TabletNP). */
@Composable
private fun NowPlayingBreakpointPreview(
    widthDp: Int,
    heightDp: Int,
    presentation: NowPlayingPresentation,
) {
    YoinTheme {
        ProvidePreviewWindow(widthDp = widthDp, heightDp = heightDp) {
            NowPlayingScreen(
                uiState = previewPlayingState,
                positionMs = { 125_000L },
                bufferedMs = { 180_000L },
                hasAudioSpectrum = true,
                onTogglePlayPause = {},
                onSkipNext = {},
                onSkipPrevious = {},
                onSeek = {},
                onRatingChange = {},
                onToggleFavorite = {},
                onAddCurrentToPlaylist = {},
                onSkipToQueueItem = {},
                presentation = presentation,
                enlarged = nowPlayingEnlargedSpec(widthDp.dp),
            )
        }
    }
}

@Preview(name = "16:9 · one lyric line", widthDp = 375, heightDp = 667, showBackground = true)
@Composable
private fun NowPlayingShortPhonePreview() {
    NowPlayingBreakpointPreview(375, 667, NowPlayingPresentation.Phone)
}

@Preview(name = "Enlarged phone · tablet portrait", widthDp = 800, heightDp = 1280, showBackground = true)
@Composable
private fun NowPlayingEnlargedTabletPreview() {
    NowPlayingBreakpointPreview(800, 1280, NowPlayingPresentation.Enlarged)
}

@Preview(name = "Enlarged phone · fold", widthDp = 690, heightDp = 840, showBackground = true)
@Composable
private fun NowPlayingEnlargedFoldPreview() {
    NowPlayingBreakpointPreview(690, 840, NowPlayingPresentation.Enlarged)
}

/** A 1/2 split of a landscape tablet: the enlarged phone with a lyric window kept. */
@Preview(name = "Enlarged · split half", widthDp = 640, heightDp = 800, showBackground = true)
@Composable
private fun NowPlayingEnlargedSplitHalfPreview() {
    NowPlayingBreakpointPreview(640, 800, NowPlayingPresentation.Enlarged)
}

@Preview(name = "TabletNP · two columns", widthDp = 1280, heightDp = 800, showBackground = true)
@Composable
private fun NowPlayingDualPanePreview() {
    NowPlayingBreakpointPreview(1280, 800, NowPlayingPresentation.DualPane)
}

@Preview(name = "Two columns · dense (phone landscape)", widthDp = 915, heightDp = 412, showBackground = true)
@Composable
private fun NowPlayingDensePreview() {
    NowPlayingBreakpointPreview(915, 412, NowPlayingPresentation.Landscape)
}

@Preview(showBackground = true, backgroundColor = 0xFF1C1B1F, showSystemUi = true)
@Composable
private fun NowPlayingScreenIdlePreview() {
    YoinTheme {
        NowPlayingScreen(
            uiState = NowPlayingUiState.Idle,
            positionMs = { 0L },
            bufferedMs = { 0L },
            hasAudioSpectrum = false,
            onTogglePlayPause = {},
            onSkipNext = {},
            onSkipPrevious = {},
            onSeek = {},
            onRatingChange = {},
            onToggleFavorite = {},
            onAddCurrentToPlaylist = {},
            onSkipToQueueItem = {},
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF1C1B1F)
@Composable
private fun PlaybackControlsPreview() {
    YoinTheme {
        val playInteractionSource = remember { MutableInteractionSource() }
        val nextInteractionSource = remember { MutableInteractionSource() }
        PlaybackControls(
            isPlaying = false,
            onTogglePlayPause = {},
            onSkipNext = {},
            onSkipPrevious = {},
            positionMs = 96_000L,
            durationMs = 240_000L,
            progress = 0.4f,
            buffered = 0.7f,
            onSeek = {},
            playInteractionSource = playInteractionSource,
            nextInteractionSource = nextInteractionSource,
            playPressed = false,
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF1C1B1F)
@Composable
private fun AlbumCoverPreview() {
    YoinTheme {
        AlbumCover(
            songId = "preview-song",
            coverArtUrl = null,
            modifier = Modifier.size(300.dp),
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF1C1B1F)
@Composable
private fun FavoriteButtonPreview() {
    YoinTheme {
        FavoriteButton(
            isStarred = true,
            onClick = {},
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF1C1B1F)
@Composable
private fun BottomPillsPreview() {
    YoinTheme {
        BottomPills(
            onQueueClick = {},
            onDevicesClick = {},
            onWriteClick = {},
        )
    }
}

/**
 * What is playing, as format tags after the artist ("FLAC 24/96", "Opus 192",
 * "5.1"), then "Spatial" while the system spatializes it; nothing when nothing
 * is known (Spotify, Apple Music). They fade in and out on the effects spring:
 * once per open, for a few seconds ([OpeningFormatTags]); the artist, to their
 * left, stays put and takes the room they leave.
 */
@Composable
private fun NowPlayingFormatTags(state: NowPlayingUiState.Playing) {
    val lastFormat = remember { mutableStateOf<PlayingFormat?>(null) }
    AnimatedVisibility(
        visible = state.formatTags.isNotEmpty() && LocalOpeningFormatTags.current?.shown != false,
        enter = YoinMotion.fadeIn(role = YoinMotionRole.Standard),
        exit = YoinMotion.fadeOut(role = YoinMotionRole.Standard),
    ) {
        // (a song without tags as they leave keeps the ones it had)
        val format = state.playingFormat() ?: lastFormat.value ?: return@AnimatedVisibility
        SideEffect { lastFormat.value = format }
        AudioFormatTagRow(
            tags = format.tags,
            transcodedFrom = format.transcodedFrom,
            accentTag = if (format.spatialized) stringResource(R.string.np_format_spatial) else null,
            modifier = Modifier.padding(start = 8.dp),
        )
    }
}

/**
 * Measures the content [runOnPx] taller than its slot but reports the slot:
 * the extra runs on under the rows that follow (drawn over it).
 */
private fun Modifier.runOnBelow(runOnPx: () -> Int): Modifier = layout { measurable, constraints ->
    val runOn = runOnPx().coerceAtLeast(0)
    val placeable = measurable.measure(
        if (constraints.hasBoundedHeight) {
            constraints.copy(
                minHeight = constraints.minHeight + runOn,
                maxHeight = constraints.maxHeight + runOn,
            )
        } else {
            constraints
        },
    )
    val height = (placeable.height - runOn).coerceIn(constraints.minHeight, constraints.maxHeight)
    layout(placeable.width, height) { placeable.place(0, 0) }
}

/** Under a layer that has faded out: its rows' own layers were rendered on, unseen. Layout and semantics stay. */
private fun Modifier.drawUnless(gone: () -> Boolean): Modifier = drawWithContent { if (!gone()) drawContent() }

/**
 * Fades the content's last [fadePx] out, on its own alpha. Sits inside an
 * offscreen layer (edgeFade's).
 */
private fun Modifier.fadeBottom(fadePx: () -> Float): Modifier = drawWithContent {
    drawContent()
    val fade = fadePx().coerceAtMost(size.height)
    if (fade <= 0f) return@drawWithContent
    val top = size.height - fade
    drawRect(
        brush = Brush.verticalGradient(
            colors = RunOnFadeStops,
            startY = top,
            endY = size.height,
        ),
        topLeft = Offset(0f, top),
        size = Size(size.width, fade),
        blendMode = BlendMode.DstIn,
    )
}

// At ease the lines are the content there: only the last stretch fades.
private const val RunOnFadeShareAtEase = 0.3f

// Focus, awake: the lyrics fade out over this much above the transport.
private val FocusLyricsEndFade = 48.dp

/** Focus at ease: this long without a touch, the transport steps away. */
private const val FocusIdleMs = 4_000L

/** After a tap on a lyric line they leave sooner (51: the tap was for the line); any other touch counts [FocusIdleMs] again. */
private const val FocusLyricTapIdleMs = 2_000L

/**
 * Focus v15: the app's texts over the pool (title, artist, time stamps) take the pool's own text tones
 * (the palette's title / dim, made for the pool) as the stage comes in, and give them back as it goes.
 * Round 5 tried a box under them (it read as a UI panel), round 5b a soft Shadow halo: on device the
 * halo was cut straight by the hero's bounds and sat over the paper's grain, a stippled, dirty outline
 * (round 6). Art first (owner): no halo, no box — the letters stay clean. Null outside Focus v15.
 */
@Composable
internal fun rememberFocusTextColor(base: Color, dim: Boolean): Color {
    val host = LocalFocusInkHost.current ?: return base
    val shown = host.textShown
    val tone = if (dim) host.textDim else host.textTitle
    if (shown <= 0.001f || tone == Color.Unspecified) return base
    return androidx.compose.ui.graphics.lerp(base, tone, shown)
}

/** How far type over Focus's pool has taken its ink: 0 outside Focus, 1 in it. */
@Composable
internal fun focusTextShown(): Float = LocalFocusInkHost.current?.textShown ?: 0f

/** A transport key's fill and glyph: [base] outside Focus, [pick]'s ink in it, on the same clock as the title's. */
@Composable
internal fun rememberFocusKeyColors(base: KeyColors, pick: (FocusKeyInks) -> FocusKeyInk): KeyColors {
    val host = LocalFocusInkHost.current ?: return base
    val key = pick(host.keyInks ?: return base)
    // (another cover's ink, or a play mode that lights up, comes in over the effects spring)
    val fill by animateColorAsState(Color(key.fill.toArgb()), YoinMotion.defaultEffectsSpec(), label = "focusKeyFill")
    val glyph by animateColorAsState(Color(key.glyph.toArgb()), YoinMotion.defaultEffectsSpec(), label = "focusKeyGlyph")
    val shown = host.textShown
    if (shown <= 0.001f) return base
    return KeyColors(
        androidx.compose.ui.graphics.lerp(base.fill, fill, shown),
        androidx.compose.ui.graphics.lerp(base.glyph, glyph, shown),
    )
}

/**
 * Focus v15's spine (owner, round 5): on near-square, portrait-tablet and two-column windows the album's
 * spine (书脊, [NowPlayingSpine]) stands on the pool beside the top-left cover, where the stage puts it
 * ([FocusInkHost.spine]); it comes in with the stage's last stretch and leaves first.
 */
@Composable
private fun FocusInkSpine(host: FocusInkHost, state: NowPlayingUiState.Playing, aboutUiState: AboutUiState) {
    // composed only while the stage is up (it is the stage's; at rest the layout has its own)
    val up by remember(host) { derivedStateOf { host.poolActive && host.stageProgress > 0.001f } }
    if (!up) return
    // (after that: at rest its place follows the title through every reshape of the page, for nobody)
    val rect = host.spine ?: return
    val items = rememberNowPlayingSpineItems(state, aboutUiState, quality = false)
    if (items.isEmpty()) return
    DisposableEffect(host) { onDispose { host.spineInkShown = 0f } }
    var showing by remember(state.songId) { mutableIntStateOf(0) }
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val style = MaterialTheme.typography.labelLarge
    val set = remember(items, showing, style, measurer, density) {
        val item = items[showing.mod(items.size)]
        val text = if (item.label.isEmpty()) item.value else item.label + "  " + item.value
        measurer.measure(text, style, softWrap = false, maxLines = 1).size.width / density.density
    }
    // (the ground under it follows as the facts turn, over the effects spring)
    val inkLength = animateFloatAsState(set, YoinMotion.defaultEffectsSpec(), label = "focusSpineInk")
    NowPlayingSpine(
        items = items,
        songKey = state.songId,
        length = rect[3].dp,
        thickness = rect[2].dp,
        modifier = Modifier
            .offset(x = rect[0].dp, y = rect[1].dp)
            .size(width = rect[2].dp, height = rect[3].dp)
            .graphicsLayer {
                val p = ((host.stageProgress - FocusSpineFrom) / (1f - FocusSpineFrom)).coerceIn(0f, 1f)
                // the centred composition (no lyrics) has no spine beside its cover (YOI-47)
                alpha = if (host.poolActive) p * p * (3f - 2f * p) * host.lyricsLaid else 0f
                host.spineInkShown = alpha
                host.spineInkLength = inkLength.value
            },
        onCurrent = { it?.let { index -> showing = index } },
    )
}

private const val FocusSpineFrom = 0.6f

/**
 * Focus v15's About in two columns (owner, round 6): the facts the spine reads (lyricist, composer,
 * producer …, [rememberNowPlayingSpineItems]) set horizontally under the cover, several at once in the
 * spine's label · value style — and, where there are more than fit, turning a page at the spine's pace.
 * The type is a touch wet: a faint, smooth bleed of itself behind the letters (no grain, no box). They
 * sit where the controls sit, so they show as the controls step away ([FocusInkHost.aboutShown]).
 */
@Composable
private fun FocusInkAbout(host: FocusInkHost, state: NowPlayingUiState.Playing, aboutUiState: AboutUiState) {
    val up by remember(host) { derivedStateOf { host.poolActive && host.stageProgress > 0.001f } }
    if (!up) return
    val rect = host.aboutBlock ?: return
    val credits = rememberNowPlayingSpineItems(state, aboutUiState, quality = false)
    val portrait = !host.twoColumn
    val items = remember(credits, portrait) {
        // The fallback repeats the artist and title already printed just below.
        if (portrait) credits.filter { it.label.isNotBlank() } else credits.sortedBy { it.label.length + it.value.length }
    }
    if (items.isEmpty()) return
    val style = MaterialTheme.typography.labelLarge
    val lineDp = with(LocalDensity.current) { style.lineHeight.toDp() } + FocusAboutLineGap
    val rows = if (portrait) 1 else ((rect[3] - rect[1]).dp / (lineDp + FocusWetPadV * 2)).toInt().coerceIn(1, FocusAboutMaxRows)
    val pages = (items.size + rows - 1) / rows
    var page by remember(state.songId, portrait) { mutableIntStateOf(0) }
    LaunchedEffect(state.songId, portrait, pages) {
        if (pages < 2) return@LaunchedEffect
        while (true) {
            delay(FocusAboutPageMs)
            page = (page + 1) % pages
        }
    }
    // YOI-47: the same continuous tone as the title and artist over the pool (rememberFocusTextColor): the
    // values in the title's ink, their labels in the artist's
    val ink = rememberFocusTextColor(MaterialTheme.colorScheme.onSurface, dim = false)
    val quiet = rememberFocusTextColor(MaterialTheme.colorScheme.onSurfaceVariant, dim = true)
    val density = LocalDensity.current
    val setLine = style.setLineDp(density) + FocusWetPadV * 2
    DisposableEffect(host) { onDispose { host.aboutInkShown = 0f } }
    Box(
        modifier = Modifier
            .offset { IntOffset((rect[0].dp - FocusWetPad).roundToPx(), (rect[1].dp - FocusWetPadV).roundToPx()) }
            .width(minOf(rect[2].dp, 360.dp) + FocusWetPad * 2)
            .graphicsLayer {
                val p = ((host.stageProgress - FocusSpineFrom) / (1f - FocusSpineFrom)).coerceIn(0f, 1f)
                // Beside the lyrics they stand where the controls do, and take turns with them. Without lyrics two
                // columns have room for both; a single one keeps the cover and the title alone (YOI-47).
                val solo = if (portrait) 0f else 1f - host.lyricsLaid
                val shown = host.aboutShown * host.lyricsLaid + (1f - host.aboutShown * host.lyricsLaid) * solo * solo
                alpha = p * p * (3f - 2f * p) * shown * host.columnShown
                host.aboutInkShown = alpha
            },
    ) {
        // (one page after the other, in a crossfade's time: in the same place both at once are a blot, not words)
        AnimatedContent(
            targetState = page.coerceIn(0, pages - 1),
            transitionSpec = { YoinMotion.outThenIn(FocusAboutFadeMs) },
            contentAlignment = Alignment.BottomStart,
            label = "focusAbout",
        ) { pg ->
            // Pin even a short last page to the artist, leaving the wash above uninterrupted.
            val set = items.drop(pg * rows).take(rows)
            Column(
                modifier = Modifier
                    .onSizeChanged { host.aboutInk = floatArrayOf(it.width / density.density, setLine.value * set.size) }
                    .height((rect[3] - rect[1]).dp),
                verticalArrangement = Arrangement.Bottom,
            ) {
                set.forEach { item ->
                    FocusWetText(
                        text = buildAnnotatedString {
                            if (item.label.isNotEmpty()) {
                                withStyle(SpanStyle(color = quiet, fontWeight = FontWeight.Normal)) { append(item.label) }
                                append("  ")
                            }
                            append(item.value)
                        },
                        style = style,
                        color = ink,
                    )
                }
            }
        }
    }
}

private const val FocusAboutMaxRows = 2
private val FocusAboutLineGap = 2.dp
private const val FocusAboutPageMs = 9_000L
private const val FocusAboutFadeMs = 900

/** One line of wet type: the letters over a faint, smooth bleed of themselves. */
@Composable
private fun FocusWetText(text: AnnotatedString, style: androidx.compose.ui.text.TextStyle, color: Color) {
    if (text.isBlank()) return
    Box {
        Text(
            text = text,
            style = style,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .graphicsLayer {
                    val r = FocusWetBlur.toPx()
                    renderEffect = androidx.compose.ui.graphics.BlurEffect(r, r, androidx.compose.ui.graphics.TileMode.Decal)
                    alpha = FocusWetAlpha
                }
                .padding(horizontal = FocusWetPad, vertical = FocusWetPadV),
        )
        Text(
            text = text,
            style = style,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = FocusWetPad, vertical = FocusWetPadV),
        )
    }
}

/** The wet bleed: its blur, its strength, and the room around the letters it may use (no edge cuts it). */
private val FocusWetBlur = 1.6.dp
private const val FocusWetAlpha = 0.45f
private val FocusWetPad = 8.dp
private val FocusWetPadV = 3.dp

/**
 * Focus's taps on the stage. A tap on a lyric line goes to that line ([seekToMs]) and brings the controls up
 * for a short while, whether they showed or not (51; it reverses YOI-47, where every tap was the controls'
 * only). The line is the one drawn under the finger ([focusLyricTap]); a line all but faded out doesn't count.
 * Anywhere else a tap brings the controls back and parts the ink from the finger, or stirs it a little when
 * they already show.
 *
 * The controls (and round them, while they show) come first, then the cover, unless the tap is on the words of
 * a line that runs over it. The lift is consumed on the way in, so the app's own (hidden) lyric list underneath
 * doesn't also act on it; the down and any drag pass through untouched (the pull-down, swipes, predictive back).
 */
internal fun Modifier.focusInkTaps(host: FocusInkHost, seekToMs: (Long) -> Unit, coverRoot: () -> Rect?): Modifier = pointerInput(host, seekToMs) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (!host.poolActive || host.stageProgress < 0.999f) return@awaitEachGesture
        // the controls first (YOI-47: on a Fold's cover screen PLAY's taps landed on the line above it)
        val margin = FocusControlsTapMargin.toPx()
        if (host.onControls(down.position.x, down.position.y, margin)) return@awaitEachGesture
        val wasHidden = host.controlsShown < 0.5f
        val start = down.position
        var lift: androidx.compose.ui.input.pointer.PointerInputChange? = null
        while (true) {
            val ev = awaitPointerEvent(PointerEventPass.Initial)
            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
            if ((ch.position - start).getDistance() > viewConfiguration.touchSlop) break
            if (!ch.pressed) {
                if (!ch.isConsumed) lift = ch
                break
            }
        }
        val up = lift ?: return@awaitEachGesture
        if (up.uptimeMillis - down.uptimeMillis > viewConfiguration.longPressTimeoutMillis) return@awaitEachGesture
        val onColumn = !host.onControls(up.position.x, up.position.y, margin) && host.lyricsOwned > 0.99f
        val line = if (onColumn) host.lyricTapAt(up.position.x, up.position.y) else null
        // Cover taps exit or like. Neither should also stir the ink under the transport.
        val onCover = coverRoot()?.contains(up.position) == true
        if (onCover && line?.onText != true) return@awaitEachGesture
        val onLyrics = line != null || (onColumn && host.onLyrics(up.position.x, up.position.y))
        // The idle guard owns the first real tap while hidden. Leave its lift
        // intact so it can distinguish a tap from a cancelled system swipe. (It leaves the cover's alone.)
        if (onLyrics && (!wasHidden || onCover)) up.consume()
        if (line != null) {
            host.seekRequest = line
            seekToMs(line.startMs)
            host.onLyricTap()
        } else if (wasHidden) {
            host.summonRequest = floatArrayOf(up.position.x, up.position.y)
        } else if (onLyrics) {
            host.stirRequest = floatArrayOf(up.position.x, up.position.y)
        }
    }
}

/**
 * Focus at ease: the first tap anywhere only brings the controls back — except on the cover, which always
 * takes its own taps (YOI-47: its single tap exits, its double tap likes; at ease the first tap of a double
 * tap was swallowed and the second one exited).
 */
@Composable
internal fun Modifier.focusIdleWakeGuard(state: LyricToolsIdleState, inFocus: Boolean): Modifier {
    val signal = LocalNowPlayingTransportSignal.current
    val coords = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }
    val focusNow by rememberUpdatedState(inFocus)
    return this
        .onGloballyPositioned { coords[0] = it }
        .lyricToolsInPlaceWakeGuard(state) { p ->
            val c = coords[0]
            val cover = signal?.focusCoverRoot
            focusNow && c != null && c.isAttached && cover != null && cover.contains(c.localToRoot(p))
        }
}

/** Round the transport, while it shows, a tap is the controls' (YOI-47). */
private val FocusControlsTapMargin = 16.dp

/** The system bars' insets whether they show or not: Focus at ease hides the status bar without moving the frame. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun stableSystemBars(): WindowInsets = WindowInsets.systemBarsIgnoringVisibility

/** Hides the status bar (and with it a tablet's app handle) while [hidden]; a swipe shows it transiently. */
@Composable
private fun FocusStatusBarsHidden(hidden: Boolean) {
    val activity = androidx.activity.compose.LocalActivity.current ?: return
    val view = androidx.compose.ui.platform.LocalView.current
    // In split screen or a free window the bar is not this window's to hide: the system keeps it, and pushes the
    // whole page down below a plain strip instead. (Read with the configuration, which changes with the mode.)
    val window = androidx.compose.ui.platform.LocalConfiguration.current
    val hides = remember(activity, window, hidden) { hidden && !activity.isInMultiWindowMode }
    DisposableEffect(activity, view, hides) {
        val controller = androidx.core.view.WindowCompat.getInsetsController(activity.window, view)
        if (hides) {
            controller.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(androidx.core.view.WindowInsetsCompat.Type.statusBars())
        }
        onDispose {
            if (hides) controller.show(androidx.core.view.WindowInsetsCompat.Type.statusBars())
        }
    }
}

/**
 * Entering Focus by tapping the cover: the controls leave with the entry itself (focus-entry script A:
 * gone within .35 s; round 7b: at 0.9 s they still stood over the sinking cover).
 */
private const val FocusEnterIdleMs = 1L

// Smoothstep from opaque to clear: no visible onset line.
private val RunOnFadeStops = listOf(1f, 0.896f, 0.648f, 0.352f, 0.104f, 0f).map { Color.Black.copy(alpha = it) }

/** New lyrics landing this long after an apply still get its reveal. */
private const val LyricsRevealWaitMs = 15_000L

/** The compact text tabs' About-loading slot (indicator + its gap) and indicator size. */
