package com.gpo.yoin.ui.detail

import com.gpo.yoin.ui.theme.YoinContainerShapes
import com.gpo.yoin.ui.component.pointerPressPreview
import androidx.compose.foundation.interaction.MutableInteractionSource
import com.gpo.yoin.ui.component.NoteMarkupText
import com.gpo.yoin.ui.component.handPointer
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.gpo.yoin.R
import com.gpo.yoin.data.album.AlbumScrapbookAboutRef
import com.gpo.yoin.ui.desktop.LocalDesktopShell
import com.gpo.yoin.data.model.albumNameWithoutVersion
import com.gpo.yoin.shared.tokens.YoinTokens
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.common.asString
import com.gpo.yoin.ui.component.AlbumVersionTitle
import com.gpo.yoin.ui.component.MarqueeText
import com.gpo.yoin.ui.component.BarExtraAction
import com.gpo.yoin.ui.component.DetailErrorState
import com.gpo.yoin.ui.component.ExpressiveMediaArtwork
import com.gpo.yoin.ui.component.ExpressivePageBackground
import com.gpo.yoin.ui.component.MetaGroup
import com.gpo.yoin.ui.component.StagedReveal
import com.gpo.yoin.ui.component.YoinDropdownMenu
import com.gpo.yoin.ui.component.YoinDropdownMenuItem
import com.gpo.yoin.ui.component.expressivePageSeamBackground
import com.gpo.yoin.ui.component.rememberStagedReveal
import com.gpo.yoin.ui.component.LocalSeamTornCard
import com.gpo.yoin.ui.component.SeamTopStyle
import com.gpo.yoin.ui.component.currentSeamTopStyle
import com.gpo.yoin.ui.component.seamDissolveViewport
import com.gpo.yoin.ui.component.seamFade
import com.gpo.yoin.ui.component.seamRemainingPx
import com.gpo.yoin.ui.component.seamScrolledPx
import com.gpo.yoin.ui.component.stagedBeat
import com.gpo.yoin.ui.component.yoinPageContentWidth
import com.gpo.yoin.ui.experience.LayoutMode
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.LocalShellChromeInsets
import com.gpo.yoin.ui.experience.LocalYoinWindowInfo
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.experience.RevealState
import com.gpo.yoin.ui.experience.rememberRevealState
import com.gpo.yoin.ui.experience.topBars
import com.gpo.yoin.ui.experience.topBarsPadding
import com.gpo.yoin.ui.navigation.YoinSection
import com.gpo.yoin.ui.theme.ProvideYoinMotionRole
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import com.gpo.yoin.ui.nowplaying.LocalNowPlayingPanelBeside
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinTheme
import com.gpo.yoin.ui.theme.rememberCoverColorScheme
import com.gpo.yoin.ui.theme.withTabularFigures
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import com.gpo.yoin.ui.component.nameWithoutKindSuffix
import com.gpo.yoin.data.model.ReleaseType
import com.gpo.yoin.ui.component.releaseKindLabel

// Page 1 of the pager is the scrapbook (AlbumScrapbookPage). Requires a host passing `scrapbook`;
// hosts that omit it remain single-page with the pager dots hidden. False disables it globally.
private const val ALBUM_SECONDARY_PAGE_ENABLED = true

@Composable
fun AlbumDetailScreen(
    uiState: AlbumDetailUiState,
    onBackClick: () -> Unit,
    // The actual window exit, invoked by the back-collapse handler AFTER its
    // commit motion. Defaults to onBackClick so previews/tests keep the old
    // direct-exit behaviour; the Activity passes a dispatcher-routed
    // onBackClick + a finish()-ing onLeavePage.
    onLeavePage: () -> Unit = onBackClick,
    onSongClick: (songId: String) -> Unit,
    onToggleStar: (songId: String) -> Unit,
    onRetry: () -> Unit,
    // The page is on screen again (its window resumed): the host re-asks for the rows' hearts.
    onResumed: () -> Unit = {},
    notedSongIds: Set<String> = emptySet(),
    currentTrackId: String? = null,
    // A song row's long-press menu (Play next, Add to queue, … ); null leaves rows without one.
    trackMenu: TrackMenuHost? = null,
    onRatingCommit: (Float) -> Unit = {},
    onReviewDraftChange: (String) -> Unit = {},
    // Rate sheet NeoDB sync lifecycle: opened reads status; closed persists review and syncs.
    neoDb: AlbumNeoDbSync = AlbumNeoDbSync.Unknown,
    onRateSheetOpened: () -> Unit = {},
    onRateSheetClosed: () -> Unit = {},
    onNeoDbSignIn: () -> Unit = {},
    onNeoDbRetry: () -> Unit = {},
    // Page 2 (the scrapbook). Null = this host doesn't provide it: one page, no dots.
    scrapbook: AlbumScrapbookUiState? = null,
    // A note line on page 2: play the song, then seek to the note's moment once it is ready.
    onNoteMomentClick: (songId: String, positionMs: Long?) -> Unit = { songId, _ -> onSongClick(songId) },
    // Page 2's Memory title: rename (blank = back to Yoin's) and restore the AI title.
    onRenameMemoryTitle: (String) -> Unit = {},
    onRestoreMemoryTitle: () -> Unit = {},
    // Page 2's track sheet: a track's score, an About row, a new entry, a note.
    onScrapEdit: (ScrapEdit) -> Unit = {},
    // The track sheet's lyrics (its Note tab) and Gemini's work from page 2.
    scrapFeeds: ScrapSheetFeeds = ScrapSheetFeeds.None,
    onPlayAlbum: () -> Unit = {},
    onShufflePlay: () -> Unit = {},
    onShare: () -> Unit = {},
    // A hold on Share: the page's links on the other services (docs/share-elsewhere.md). Null: no hold.
    onShareElsewhere: (() -> Unit)? = null,
    // The ▾ rows after Shuffle play (Play next, Add to queue, …): the host builds them.
    menu: DetailMenu = DetailMenu(),
    onOpenArtist: (() -> Unit)? = null,
    // The header's artist name: opens the artist page with this id (Content.artistLinks). Null keeps it plain.
    onOpenArtistPage: ((artistId: String) -> Unit)? = null,
    isPlaying: Boolean = false,
    onOpenNowPlaying: () -> Unit = {},
    nowPlayingOpen: Boolean = false,

    // True when a nav-pose bar sits beneath this window: predictive back
    // scrubs the bar toward nav chrome (matching the reveal underneath), and
    // without a shell hand-off the bar morphs nav→detail in-window on reveal.
    morphBarOnBack: Boolean = false,
    // FullChoreography only: the back pose is bridged to the shell (its content
    // plays the entering side, its bar morphs in lockstep). Plain pushes keep
    // the morph inside this window.
    bridgeBackToShell: Boolean = morphBarOnBack,
    // Shell tab at launch time (the back scrub's revealed selection) and
    // whether the launch used the bar hand-off window animation (delays the
    // content slide-in to match the transparent hold).
    navSection: YoinSection = YoinSection.HOME,
    enterBarHandoff: Boolean = false,
    // NP-origin: the back reveal is the expanded player (no bar there) — the
    // bar rides the gesture down off-screen instead of morphing.
    barExitsOnBack: Boolean = false,
    miniPlayerState: DetailMiniPlayerState? = null,
    playbackProgress: Float = 0f,
    modifier: Modifier = Modifier,
) {
    val content = uiState as? AlbumDetailUiState.Content
    val pageAccent = rememberDetailPageAccent(content?.coverArtUrl)
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { onResumed() }

    ProvideYoinMotionRole(role = YoinMotionRole.Expressive) {
        // In-window predictive back (AOSP cross-activity math): the whole
        // page — background included — collapses as one card over the LIVE
        // window beneath (the Activity turns translucent for the gesture);
        // the bar is a sibling on top and never transforms — it scrubs its
        // own morph off the same progress.
        val backCollapse = rememberDetailBackCollapse(
            onBack = onLeavePage,
            bridgeToShell = bridgeBackToShell,
        )
        // The header arrow leaves THIS page through its commit choreography —
        // never via the window's back dispatcher, where an open Now Playing
        // side panel ranks first and would take the tap. In the shell's
        // detail column it pops the column's stack, as before.
        @Suppress("NAME_SHADOWING")
        val onBackClick: () -> Unit = if (LocalDetailHostMode.current != DetailHostMode.Window) {
            onBackClick
        } else {
            backCollapse::requestBack
        }
        val enterIntro = rememberDetailEnterIntro(
            barHandoff = enterBarHandoff && bridgeBackToShell,
            visualReady = uiState !is AlbumDetailUiState.Loading,
            back = backCollapse,
        )
        Box(
            modifier = modifier.then(
                rememberDetailMotionFrameRateModifier(backCollapse, enterIntro),
            ),
        ) {
            // Do not mount the initial Loading page. The translucent window
            // then leaves the source page intact while data becomes visual-
            // ready; mounting only the current branch also avoids a hidden
            // Loading→Content crossfade becoming the first visible buffer.
            if (enterIntro.pageVisible) {
                DetailEnterPageMountEffect(enterIntro)
                ExpressivePageBackground(
                    accentColor = pageAccent,
                    modifier = Modifier
                        .fillMaxSize()
                        .detailBackCollapseTransform(backCollapse)
                        .detailEnterIntroTransform(enterIntro),
                ) {
                    AnimatedContent(
                        targetState = uiState,
                        transitionSpec = {
                            YoinMotion.fadeIn(role = YoinMotionRole.Standard) togetherWith
                                YoinMotion.fadeOut(role = YoinMotionRole.Standard)
                        },
                        // Class-keyed so Content→Content data updates (favorite
                        // toggles, rating merges) don't re-trigger the fade.
                        contentKey = { it::class },
                        label = "albumDetailState",
                        modifier = Modifier.fillMaxSize(),
                    ) { state ->
                        if (state is AlbumDetailUiState.Content) DetailPerfVisibleEffect("album", state.albumId)
                        // Landscape: header + body clear the capsule band; the
                        // background above (and the album's spectrum bar) stays
                        // full-bleed — Content applies the band inside itself.
                        when (state) {
                            is AlbumDetailUiState.Loading ->
                                Box(modifier = Modifier.fillMaxSize().detailChromeBand()) {
                                    AlbumLoadingState(intro = enterIntro, onBackClick = onBackClick)
                                }

                            is AlbumDetailUiState.Error ->
                                Box(modifier = Modifier.fillMaxSize().detailChromeBand()) {
                                    DetailErrorState(
                                        message = state.message.asString(),
                                        onRetry = onRetry,
                                        onBack = onBackClick,
                                        diagnostics = state.diagnostics,
                                    )
                                }

                            is AlbumDetailUiState.Content ->
                                AlbumDetailContent(
                                    content = state,
                                    nowPlayingOpen = nowPlayingOpen,
                                    onBackClick = onBackClick,
                                    onSongClick = onSongClick,
                                    onToggleStar = onToggleStar,
                                    notedSongIds = notedSongIds,
                                    currentTrackId = currentTrackId,
                                    isPlaying = isPlaying,
                                    trackMenu = trackMenu,
                                    onRatingCommit = onRatingCommit,
                                    onReviewDraftChange = onReviewDraftChange,
                                    neoDb = neoDb,
                                    onRateSheetOpened = onRateSheetOpened,
                                    onRateSheetClosed = onRateSheetClosed,
                                    onNeoDbSignIn = onNeoDbSignIn,
                                    onNeoDbRetry = onNeoDbRetry,
                                    scrapbook = scrapbook,
                                    onNoteMomentClick = onNoteMomentClick,
                                    onRenameMemoryTitle = onRenameMemoryTitle,
                                    onRestoreMemoryTitle = onRestoreMemoryTitle,
                                    onScrapEdit = onScrapEdit,
                                    scrapFeeds = scrapFeeds,
                                    onOpenArtistPage = onOpenArtistPage,
                                )
                        }
                    }
                }
            }

            run {
                // Persistent bottom bar — rendered in ALL states (the bar
                // never waits for page data; the shell's morph is already
                // playing when this window fades in). Play/menu act on
                // Content and no-op during Loading/Error.
                val barScheme = rememberCoverColorScheme(content?.coverArtUrl)
                    ?: MaterialTheme.colorScheme
            DetailBottomBar(
                riseAfter = { enterIntro.slideReleased },
                    // Targets: the bar animates the change itself (YoinChromeGroup).
                    playContainer = barScheme.primary,
                    playContent = barScheme.onPrimary,
                    onPlay = onPlayAlbum,
                    onShuffle = onShufflePlay,
                    onOpenNowPlaying = onOpenNowPlaying,
                    miniPlayer = miniPlayerState,
                    playbackProgress = playbackProgress,
                nowPlayingOpen = nowPlayingOpen,

                interactionsEnabled = enterIntro.pageVisible,
                enterChromeProgress = rememberDetailBarEnterProgress(
                    followShell = enterBarHandoff && bridgeBackToShell,
                    back = backCollapse,
                    inWindowMorph = morphBarOnBack && !bridgeBackToShell,
                    intro = enterIntro,
                ),
                    backMorphProgress = if (morphBarOnBack) {
                        { backCollapse.progress }
                    } else {
                        { 0f }
                    },
                    navSection = navSection,
                    backExitProgress = if (barExitsOnBack) {
                        { detailBarExitProgress(enterIntro, backCollapse) }
                    } else {
                        { 0f }
                    },
                    promotable = listOfNotNull(
                        onOpenArtist?.let { openArtist ->
                            BarExtraAction(
                                icon = YoinSymbols.Artist,
                                label = stringResource(R.string.detail_album_go_to_artist),
                                onClick = openArtist,
                            )
                        },
                        BarExtraAction(
                            icon = YoinSymbols.Share,
                            label = stringResource(R.string.detail_album_share),
                            onLongClick = onShareElsewhere,
                            longClickLabel = stringResource(R.string.share_elsewhere_entry),
                            onClick = onShare,
                        ),
                    ),
                    menuItems = { dismissMenu -> DetailMenuRows(menu, dismissMenu) },
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AlbumDetailContent(
    content: AlbumDetailUiState.Content,
    nowPlayingOpen: Boolean,
    onBackClick: () -> Unit,
    onSongClick: (songId: String) -> Unit,
    onToggleStar: (songId: String) -> Unit,
    notedSongIds: Set<String>,
    currentTrackId: String?,
    isPlaying: Boolean,
    trackMenu: TrackMenuHost?,
    onRatingCommit: (Float) -> Unit,
    onReviewDraftChange: (String) -> Unit,
    neoDb: AlbumNeoDbSync,
    onRateSheetOpened: () -> Unit,
    onRateSheetClosed: () -> Unit,
    onNeoDbSignIn: () -> Unit,
    onNeoDbRetry: () -> Unit,
    scrapbook: AlbumScrapbookUiState?,
    onNoteMomentClick: (songId: String, positionMs: Long?) -> Unit,
    onRenameMemoryTitle: (String) -> Unit,
    onRestoreMemoryTitle: () -> Unit,
    onScrapEdit: (ScrapEdit) -> Unit,
    scrapFeeds: ScrapSheetFeeds,
    onOpenArtistPage: ((artistId: String) -> Unit)? = null,
) {
    // Material color roles seeded from the album's OWN cover (MCU
    // SchemeExpressive) — not raw Palette swatches, which read "off" used as
    // theme color. Falls back to the app theme while the cover loads / if it
    // yields no seed. Animate the block + title colors so the resolve doesn't pop.
    val coverScheme = rememberCoverColorScheme(content.coverArtUrl)
    val s = coverScheme ?: MaterialTheme.colorScheme
    val primaryBlock by animateColorAsState(s.primary, YoinMotion.effectsSpring(), label = "albumPrimaryBlock")
    val secondaryBlock by animateColorAsState(s.secondary, YoinMotion.effectsSpring(), label = "albumSecondaryBlock")
    val titleColor by animateColorAsState(s.primary, YoinMotion.effectsSpring(), label = "albumTitleColor")
    val accentText = s.secondary
    // The scrapbook's header card under the Torn seam: a deeper tone of the page's wash, from the cover.
    val tornHeader = currentSeamTopStyle() == SeamTopStyle.Torn
    val tornCard by animateColorAsState(albumTornCardColor(s), YoinMotion.effectsSpring(), label = "albumTornCard")

    // Height first (断点交接 §5 / §14.6): a landscape handset turns the portrait
    // hero sideways (cover left, what sits under it on the right) and keeps
    // the pull-up. Then width: >=Medium windows (Tabletop stays on the Compact
    // path) fork to a plain scrolling layout — hero row + list at Medium, an
    // identity column beside the full track list on a Wide full window.
    val windowInfo = LocalYoinWindowInfo.current
    val landscape = windowInfo.isCompactHeight
    val layoutMode = windowInfo.layoutMode
    // The desktop shell has its own album layout at every stage width (AlbumDesktopOverview): none of
    // the narrower forms' reshape, cover flight or bar header.
    val desktop = LocalDesktopShell.current
    val useWideOverview = desktop || (!landscape && layoutMode == LayoutMode.Wide)
    val useMediumOverview = !landscape && !useWideOverview &&
        layoutMode != LayoutMode.Compact && layoutMode != LayoutMode.Tabletop

    // Pull-up reshape: reuse RevealState. fraction 1 = hero, 0 = track list.
    // Compact and landscape only — the >=Medium overviews compose none of the
    // reveal machine, so the state (and its settle effect) does not exist there.
    val opensOnTrack = remember(content.albumId) { AlbumTrackFocusRequest.waitsFor(content.albumId) }
    val revealState = if (useMediumOverview || useWideOverview) {
        null
    } else {
        rememberRevealState(initialFraction = if (opensOnTrack) 0f else 1f)
    }
    var expanded by rememberSaveable(content.albumId) { mutableStateOf(opensOnTrack) }
    var highlightedSongId by rememberSaveable(content.albumId) { mutableStateOf<String?>(null) }
    if (revealState != null) {
        // SINGLE settle owner (cf. the NowPlaying "ONE settle driver" rule):
        // `expanded` is the durable source of truth; this one effect drives the
        // reveal fraction to match it — see DetailPullUpReshape.
        DetailPullUpReconcile(revealState, expanded)
    }

    // Horizontal pager: page 0 = this overview, page 1 = the scrapbook. Page 1 is
    // an in-page state, not a place: back leaves the album from either page
    // (like the pulled-up list), so no back handler is added for it.
    val hasScrapbook = ALBUM_SECONDARY_PAGE_ENABLED && scrapbook != null
    // The desktop shell (owner 2026-12-03): one page, the track list; the
    // scrapbook opens beside it on a song's click (AlbumDesktopOverview).
    var desktopScrapbookOpen by rememberSaveable(content.albumId) { mutableStateOf(false) }
    val pagedScrapbook = hasScrapbook && !desktop
    // When this page opened: a note link's request is for the window it opens, not one already behind.
    val pageOpenedAt = remember { android.os.SystemClock.elapsedRealtime() }
    // When opened specifically to focus a memory (e.g. Jump Back In, Library search, note mention,
    // or "View in Scrapbook"), land directly on the scrapbook page without animating past page 1.
    // Focus requests on an already-open album still animate smoothly.
    val opensOnScrapbook = remember {
        pagedScrapbook && ScrapbookFocusRequest.waitsFor(content.albumId, content.songs.map { it.id }, pageOpenedAt)
    }
    val pagerState = rememberPagerState(
        initialPage = if (opensOnScrapbook) 1 else 0,
        pageCount = { if (pagedScrapbook) 2 else 1 },
    )
    val pagerScope = rememberCoroutineScope()
    // The scrapbook's emblem stamps once per album page (not per swipe back and forth).
    var scrapbookStamped by rememberSaveable(content.albumId) { mutableStateOf(false) }
    val pageSpec = YoinMotion.defaultSpatialSpec<Float>()
    // "View in Scrapbook" (a song's sheet): page 2, with that song brought into view there.
    var scrapbookFocusSongId by remember { mutableStateOf<String?>(null) }
    // Now Playing's "Manage in Scrapbook": that song's sheet then opens on this About row's editor.
    var scrapbookFocusEdit by remember { mutableStateOf<AlbumScrapbookAboutRef?>(null) }
    // The desktop list's selected song: the one whose scrapbook pieces are shown beside it.
    var scrapbookSelectedSongId by rememberSaveable(content.albumId) { mutableStateOf<String?>(null) }
    val viewInScrapbook: (String) -> Unit = { songId ->
        scrapbookFocusSongId = songId
        if (desktop) {
            desktopScrapbookOpen = true
        } else {
            pagerScope.launch { pagerState.animateScrollToPage(1, animationSpec = pageSpec) }
        }
    }
    val pageTrackMenu = remember(trackMenu, hasScrapbook) {
        if (hasScrapbook) trackMenu?.withViewInScrapbook { viewInScrapbook(it) } else trackMenu
    }
    // The same from Now Playing's sheet: it opened this album with a ScrapbookFocusRequest.
    val pendingFocus = ScrapbookFocusRequest.pending
    LaunchedEffect(pendingFocus, hasScrapbook, content.songs) {
        if (pendingFocus == null || !hasScrapbook) return@LaunchedEffect
        ScrapbookFocusRequest.takeFor(content.songs.map { it.id }, pageOpenedAt)?.let { request ->
            scrapbookFocusEdit = request.edit
            viewInScrapbook(request.songId)
        }
    }
    // An album's memory opened from Library search or Home: page 2, on no particular song.
    val pendingAlbumFocus = ScrapbookFocusRequest.pendingAlbum
    LaunchedEffect(pendingAlbumFocus, hasScrapbook, content.albumId) {
        if (pendingAlbumFocus == null || !hasScrapbook) return@LaunchedEffect
        if (ScrapbookFocusRequest.takeForAlbum(content.albumId, pageOpenedAt)) {
            if (desktop) {
                desktopScrapbookOpen = true
            } else {
                pagerScope.launch { pagerState.animateScrollToPage(1, animationSpec = pageSpec) }
            }
        }
    }
    // A song link opened directly into its album: land on page 1, expand the track list, and highlight the song.
    val pendingTrackFocus = AlbumTrackFocusRequest.pending
    LaunchedEffect(pendingTrackFocus, content.albumId, content.songs) {
        if (pendingTrackFocus == null || content.songs.isEmpty()) return@LaunchedEffect
        AlbumTrackFocusRequest.takeFor(content.albumId, content.songs.map { it.id })?.let { songId ->
            highlightedSongId = songId
            expanded = true
            if (pagerState.currentPage != 0) {
                pagerScope.launch { pagerState.animateScrollToPage(0, animationSpec = pageSpec) }
            }
        }
    }
    val effectiveOnSongClick: (String) -> Unit = { songId ->
        highlightedSongId = null
        onSongClick(songId)
    }

    // Back always finishes the Activity (native cross-Activity predictive back):
    // the pulled-up track list is NOT a back stop, so one back press leaves the
    // page instead of first collapsing the reshape.

    var showEditSheet by remember { mutableStateOf(false) }

    // The cover → spectrum bar (AlbumSpectrumBar.kt): one rule for every size —
    // when the cover leaves view it turns into the header's spectrum. The pull-up
    // drives it on Compact and landscape, the page scroll on Medium; a Wide full
    // window keeps its cover in the identity column and never forms the bar.
    // (Picked inside the BoxWithConstraints below: Short needs the page height.)
    // Staged "启幕" for this album: cover lands first (grow-in), the hero meta
    // rises a beat later. Once per album per page instance — rotation never
    // replays, and the reveal compose stays out of the pull-up reshape math.
    val stagedReveal = rememberStagedReveal("album-${content.albumId}")
    val mediumListState = rememberLazyListState()
    val spectrumSource = rememberAlbumSpectrumSource(
        model = content.coverArtUrl,
        fallback = listOf(s.primary, s.secondary, s.tertiary),
    )
    // The theme's stand-in spectrum hands over to the cover's with an effects
    // spring (colours never snap).
    var shownSpectrum by remember { mutableStateOf(spectrumSource.spectrum) }
    var previousSpectrum by remember { mutableStateOf<AlbumSpectrum?>(null) }
    val spectrumSwap = remember { Animatable(1f) }
    val spectrumSwapSpec = YoinMotion.effectsSpring<Float>()
    LaunchedEffect(spectrumSource.spectrum) {
        if (spectrumSource.spectrum !== shownSpectrum) {
            previousSpectrum = shownSpectrum
            shownSpectrum = spectrumSource.spectrum
            spectrumSwap.snapTo(0f)
            spectrumSwap.animateTo(1f, spectrumSwapSpec)
            previousSpectrum = null
        }
    }
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val rtl = layoutDirection == LayoutDirection.Rtl
    val reduced = LocalMotionProfile.current == MotionProfile.AdaptiveReduced
    val chromeInsets = LocalShellChromeInsets.current
    val surface = MaterialTheme.colorScheme.surface
    var headerHeight by remember { mutableIntStateOf(0) }
    var titleRowTop by remember { mutableIntStateOf(0) }
    var titleRowHeight by remember { mutableIntStateOf(0) }
    val statusBarTopPx = WindowInsets.topBars.getTop(density)
    val headerTopPaddingPx = with(density) { AlbumHeaderTopPadding.roundToPx() }

    var pageFlight by remember { mutableStateOf<AlbumPageFlight?>(null) }
    BoxWithConstraints(modifier = Modifier.fillMaxSize().albumPageFlightOrigin(pageFlight)) {
        val widthPx = constraints.maxWidth.toFloat()
        val heightPx = constraints.maxHeight.toFloat()
        // The height breakpoint on Compact width (albumHeroFitsPortrait): when the
        // portrait hero would push every track title under the bar (a Fold outer
        // screen), the cover moves to the start and the meta stacks beside it.
        val shortPortrait = !landscape && !useWideOverview && !useMediumOverview &&
            !albumHeroFitsPortrait(maxWidth.value, maxHeight.value, density.fontScale)
        val barLayout = when {
            useWideOverview -> null
            useMediumOverview -> AlbumBarLayout.Medium
            landscape -> AlbumBarLayout.Landscape
            shortPortrait -> AlbumBarLayout.Short
            else -> AlbumBarLayout.Compact
        }
        // Beside the Now Playing side panel that is playing THIS album, the
        // panel already shows its cover: the phone-layout hero drops its own
        // (cover + blocks fade, the slot closes, the meta and titles move up)
        // — the portrait hero and the short one beside a landscape panel —
        // so the two columns never show the same cover twice. Only the hero at
        // rest yields; the pulled-up stamp, scrapbook page, and other layouts are unchanged.
        val coverYielded = albumHeroYieldsCover(
            layout = barLayout,
            panelBeside = LocalNowPlayingPanelBeside.current,
            playingThisAlbum = currentTrackId != null && content.songs.any { it.id == currentTrackId },
        )
        // Keyed on the layout: the panel opening or closing flips the page's
        // tier in one frame (its width at rest changes with the spring's first
        // frame), and each side of that switch starts from what it should show.
        // - Into a yielding layout (Medium → Compact as the panel opens, or
        //   "Go to album" from the panel): starts hidden, so the full cover
        //   never flashes for a few frames before fading.
        // - Out of one (Compact → Medium as the panel closes): starts from the
        //   last value shown, so the cover fades back in instead of popping.
        // A change inside one layout (the panel moves to or off this album)
        // simply animates.
        val lastYield = remember(content.albumId) { floatArrayOf(if (coverYielded) 1f else 0f) }
        val coverYield = remember(content.albumId, barLayout) {
            Animatable(if (coverYielded) 1f else lastYield[0])
        }
        val coverYieldSpec = YoinMotion.defaultSpatialSpec<Float>()
        LaunchedEffect(coverYield, coverYielded) {
            coverYield.animateTo(if (coverYielded) 1f else 0f, coverYieldSpec)
        }
        // Read in layout / draw only (never in composition: a per-frame
        // recomposition re-lays out the whole flowing title text and drops
        // frames). Remembers the last value shown for the next layout switch.
        val coverYieldNow: () -> Float = { coverYield.value.coerceIn(0f, 1f).also { lastYield[0] = it } }
        // Landscape handsets: the header and body clear the capsule band and a
        // cutout (detailChromeBand); the bar itself runs edge to edge under them.
        val startInsetPx = with(density) {
            if (landscape) chromeInsets.calculateStartPadding(layoutDirection).toPx() else 0f
        }
        val endInsetPx = with(density) {
            if (landscape) chromeInsets.calculateEndPadding(layoutDirection).toPx() else 0f
        }
        // Read lazily (layout / draw): the header measures in the same pass, before
        // the flying cover, so the cover never misses a frame waiting for it.
        val inColumn = LocalDetailHostMode.current == DetailHostMode.Pane
        val geometryState = remember(barLayout, widthPx, heightPx, startInsetPx, endInsetPx, rtl, density, inColumn) {
            derivedStateOf {
                if (barLayout == null || headerHeight == 0) {
                    null
                } else {
                    albumBarGeometry(
                        layout = barLayout,
                        width = widthPx,
                        height = heightPx,
                        headerHeight = headerHeight.toFloat(),
                        titleRowTop = titleRowTop.toFloat(),
                        titleRowHeight = titleRowHeight.toFloat(),
                        startInset = startInsetPx,
                        endInset = endInsetPx,
                        rtl = rtl,
                        density = density,
                        pageEdgesAreScreenEdges = !inColumn,
                    )
                }
            }
        }
        val geometry: () -> AlbumBarGeometry? = { geometryState.value }
        val progress: () -> Float = when (barLayout) {
            null -> { { 0f } }
            AlbumBarLayout.Medium -> {
                {
                    val g = geometry()
                    when {
                        g == null -> 0f
                        mediumListState.firstVisibleItemIndex > 0 -> 1f
                        else -> (mediumListState.firstVisibleItemScrollOffset / g.cover.height).coerceIn(0f, 1f)
                    }
                }
            }
            else -> { { 1f - (revealState?.fraction ?: 1f) } }
        }
        val coverNow: () -> Rect = {
            val g = geometry()
            when {
                g == null -> Rect.Zero
                barLayout != AlbumBarLayout.Medium -> g.cover
                mediumListState.firstVisibleItemIndex > 0 -> g.cover.translate(0f, -g.cover.bottom)
                else -> g.cover.translate(0f, -mediumListState.firstVisibleItemScrollOffset.toFloat())
            }
        }
        // The bar belongs to page 0: it slides away with it.
        val pageFraction: () -> Float = {
            (pagerState.currentPage + pagerState.currentPageOffsetFraction).coerceIn(0f, 1f)
        }
        val pageShift: () -> Float = { pageFraction() * widthPx * if (rtl) -1f else 1f }
        // How much of the yielded hero is hidden: all of it at rest, none once
        // pulled up to the stamp (it fades back in over the last half of the
        // flight, never as a half-faded copy over the meta).
        val heroYieldHidden: () -> Float = {
            coverYieldNow() * (1f - smoothStep(0.5f, 1f, progress()))
        }
        // Phone and short hero: the cover flies to the scrapbook page's cover with the pager.
        val flies = hasScrapbook && (barLayout == AlbumBarLayout.Compact || barLayout == AlbumBarLayout.Short)
        val flight = remember(flies, widthPx, rtl, reduced) {
            if (!flies) {
                null
            } else {
                AlbumPageFlight(
                    pageFraction = pageFraction,
                    pageWidthPx = widthPx,
                    rtl = rtl,
                    // Reduced motion: the cover slides off with page 0 (AlbumFlyingCover), so
                    // nothing flies and the scrapbook keeps its own cover showing.
                    flies = { !reduced },
                    openScrapbook = {
                        pagerScope.launch { pagerState.animateScrollToPage(1, animationSpec = pageSpec) }
                    },
                )
            }
        }
        SideEffect {
            pageFlight = flight
            // The flight's start, for the scrapbook paper to keep its dots off the cover (AlbumPageFlight.coverInFlight).
            flight?.coverFrom = { geometry()?.let { g -> albumBarCoverRect(g, coverNow(), progress().coerceIn(0f, 1f)) } }
        }
        val docked by remember(barLayout) {
            derivedStateOf { barLayout != null && progress() > AlbumBarDockedThreshold && pageFraction() < 0.5f }
        }
        AlbumBarStatusBarEffect(
            enabled = barLayout != null && !inColumn && !nowPlayingOpen,
            docked = { docked },
            darkTheme = isSystemInDarkTheme(),
        )
        val stampSize = if (barLayout == AlbumBarLayout.Landscape) AlbumBarLandscapeStampSize else AlbumBarStampSize

        if (barLayout != null) {
            AlbumSpectrumLayer(
                geometry = geometry,
                source = spectrumSource,
                previous = previousSpectrum,
                swap = { spectrumSwap.value },
                blockA = primaryBlock,
                blockB = secondaryBlock,
                surface = surface,
                reduced = reduced,
                rtl = rtl,
                progress = progress,
                coverNow = coverNow,
                pageShift = pageShift,
                // Omit butterfly blocks on Short and Medium layouts where tighter cover bounds
                // leave no room for them to frame the artwork cleanly.
                butterfly = barLayout != AlbumBarLayout.Short && barLayout != AlbumBarLayout.Medium,
                // The blocks sit behind the cover on their own layer: cubed, so
                // they fade out ahead of it (and in after it) and never show
                // through the half-faded cover as loose shapes.
                modifier = Modifier.graphicsLayer {
                    val shown = 1f - heroYieldHidden()
                    alpha = shown * shown * shown
                },
            )
        }

        // Below the header and pager on purpose: the artwork's Surface swallows
        // touches, so the page above must get the pull-up drag first. The stamp
        // still takes taps — nothing in the header is touchable at its spot.
        if (barLayout != null) {
            val showCoverLabel = stringResource(R.string.detail_album_cd_show_cover)
            AlbumFlyingCover(
                geometry = geometry,
                progress = progress,
                coverNow = coverNow,
                pageShift = pageShift,
                pageFlight = flight,
                // Hero → Thumb (YoinArtworkShapes), as arcs while they move.
                restingCorner = 8.dp,
                stampCorner = 4.dp,
                // The scrapbook page keeps its cover: the flight shows it again
                // as the pager carries it over.
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = 1f - heroYieldHidden() * (1f - pageFraction()) },
                reduced = reduced,
            ) {
                ExpressiveMediaArtwork(
                    model = content.coverArtUrl,
                    contentDescription = content.albumName,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(
                            if (barLayout == AlbumBarLayout.Compact || barLayout == AlbumBarLayout.Short) {
                                Modifier.stagedBeat(progress = { stagedReveal.hero }, rise = 20.dp, scaleFrom = 0.94f)
                            } else {
                                Modifier
                            },
                        )
                        // Only the stamp is a button; the resting cover is just a picture.
                        .then(
                            if (docked) {
                                Modifier.handPointer().clickable(
                                    role = Role.Button,
                                    onClickLabel = showCoverLabel,
                                ) {
                                    if (barLayout == AlbumBarLayout.Medium) {
                                        pagerScope.launch { mediumListState.animateScrollToItem(0) }
                                    } else {
                                        expanded = false
                                    }
                                }
                            } else {
                                Modifier
                            },
                        ),
                    shape = RectangleShape,
                    fallbackIcon = YoinSymbols.Album,
                    border = null,
                    shadowElevation = 0.dp,
                    tonalElevation = 3.dp,
                    requestSizePx = 640,
                )
            }
        }

        CompositionLocalProvider(LocalAlbumPageFlight provides flight) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .detailChromeBand(),
        ) {
            // The bar's rect in the header's own coordinates (the header sits
            // inside the landscape band padding).
            val headerLeftPx = if (rtl) endInsetPx else startInsetPx
            val barInHeader: () -> Rect = {
                Rect(-headerLeftPx - pageShift(), 0f, widthPx - headerLeftPx - pageShift(), headerHeight.toFloat())
            }
            val textProgress: () -> Float = { if (barLayout == null) 0f else albumBarTextProgress(progress()) }
            // The title rises into the bar with it, and back down as page 0 (and its bar) slides away.
            val titleLift: () -> Float = {
                if (barLayout == null) 0f else albumBarTitleLift(progress()) * (1f - pageFraction())
            }
            val pageCount = if (pagedScrapbook) 2 else 1
            Box {
                AlbumTopHeader(
                    albumName = content.albumName,
                    albumVersion = content.albumVersion,
                    albumExplicit = content.albumExplicit,
                    releaseType = content.releaseType,
                    artistName = content.artistName,
                    artistLinks = content.artistLinks,
                    onArtistClick = onOpenArtistPage,
                    releaseDate = albumHeaderDate(content.releaseDate, content.year),
                    titleColor = titleColor,
                    accentText = accentText,
                    pageFraction = { pagerState.currentPage + pagerState.currentPageOffsetFraction },
                    selectedPage = pagerState.settledPage,
                    pageCount = pageCount,
                    onPageClick = { page ->
                        pagerScope.launch { pagerState.animateScrollToPage(page, animationSpec = pageSpec) }
                    },
                    onBackClick = onBackClick,
                    dotsInTitleRow = shortPortrait,
                    titleEndRoom = if (barLayout == null) 0.dp else stampSize + AlbumBarTitleGap,
                    titleEndProgress = {
                        if (barLayout == null) 0f else smoothStep(0f, 1f, progress()) * (1f - pageFraction())
                    },
                    lift = titleLift,
                    // Inside the header's padding: the status bar and 4dp sit above it.
                    onTitleRowPlaced = { row ->
                        titleRowTop = statusBarTopPx + headerTopPaddingPx + row.positionInParent().y.roundToInt()
                        titleRowHeight = row.size.height
                    },
                    modifier = Modifier
                        // Torn (撕纸): over the scrapbook the header is a card of its own colour, so the
                        // tear under it reads as coloured cardstock. It comes in with the page swipe;
                        // outside Torn, or on page 0, the header stays on the page's wash.
                        .drawBehind {
                            val fraction = if (tornHeader) pageFraction() else 0f
                            if (fraction > 0f) drawRect(tornCard, alpha = fraction)
                        }
                        .onSizeChanged { headerHeight = it.height }
                        .albumBarHeaderFade(textProgress, barInHeader),
                )
                if (barLayout != null) {
                    // White twin over the bar (visual only — touches fall through to the header below).
                    val showTwin by remember(barLayout) { derivedStateOf { textProgress() > 0f } }
                    if (showTwin) {
                        AlbumBarHeaderTwin(
                            albumName = content.albumName,
                            albumVersion = content.albumVersion,
                            albumExplicit = content.albumExplicit,
                            releaseType = content.releaseType,
                            artistName = content.artistName,
                            releaseDate = albumHeaderDate(content.releaseDate, content.year),
                            pageFraction = { pagerState.currentPage + pagerState.currentPageOffsetFraction },
                            selectedPage = pagerState.settledPage,
                            pageCount = pageCount,
                            dotsInTitleRow = shortPortrait,
                            titleEndRoom = stampSize + AlbumBarTitleGap,
                            titleEndProgress = { smoothStep(0f, 1f, progress()) * (1f - pageFraction()) },
                            lift = titleLift,
                            modifier = Modifier
                                .graphicsLayer { alpha = textProgress() }
                                .drawWithContent {
                                    val r = barInHeader()
                                    clipRect(r.left, r.top, r.right, r.bottom) { this@drawWithContent.drawContent() }
                                },
                        )
                    }
                }
            }

                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier
                        .fillMaxSize()
                        .weight(1f)
                        // Where a page's pieces can be seen: the cover only flies to one in here.
                        .then(if (flight == null) Modifier else Modifier.onGloballyPositioned(flight::recordViewport)),
                ) { page ->
                    when (page) {
                        0 -> {
                            // Fork at the overview call site: reveal == null means
                            // the >=Medium layout; Compact is the untouched call.
                            val reveal = revealState
                            if (desktop) {
                                AlbumDesktopOverview(
                                    content = content,
                                    accent = primaryBlock,
                                    notedSongIds = notedSongIds,
                                    currentTrackId = currentTrackId,
                                    isPlaying = isPlaying,
                                    highlightedSongId = highlightedSongId,
                                    onSongPlay = effectiveOnSongClick,
                                    onToggleStar = onToggleStar,
                                    trackMenu = pageTrackMenu,
                                    onEditComment = { showEditSheet = true },
                                    scrapbookOpen = desktopScrapbookOpen && hasScrapbook,
                                    onScrapbookOpenChange = { desktopScrapbookOpen = it },
                                    selectedSongId = scrapbookSelectedSongId,
                                    onSongSelect = { songId ->
                                        scrapbookSelectedSongId = songId
                                        viewInScrapbook(songId)
                                    },
                                    scrapbook = { scrapModifier ->
                                        AlbumScrapbookPage(
                                            state = scrapbook ?: AlbumScrapbookUiState.Loading,
                                            content = content,
                                            colors = rememberScrapbookColors(s),
                                            currentTrackId = currentTrackId,
                                            pageOffset = { 0f },
                                            onSongClick = onSongClick,
                                            onNoteMomentClick = onNoteMomentClick,
                                            onEditReview = { showEditSheet = true },
                                            onRenameTitle = onRenameMemoryTitle,
                                            onRestoreTitle = onRestoreMemoryTitle,
                                            onEdit = onScrapEdit,
                                            settled = true,
                                            stamped = scrapbookStamped,
                                            onStamped = { scrapbookStamped = true },
                                            focusSongId = scrapbookFocusSongId,
                                            focusEdit = scrapbookFocusEdit,
                                            onFocused = {
                                                scrapbookFocusSongId = null
                                                scrapbookFocusEdit = null
                                            },
                                            feeds = scrapFeeds,
                                            modifier = scrapModifier,
                                        )
                                    },
                                )
                            } else if (useWideOverview) {
                                AlbumWideOverview(
                                    content = content,
                                    accent = primaryBlock,
                                    notedSongIds = notedSongIds,
                                    currentTrackId = currentTrackId,
                                    isPlaying = isPlaying,
                                    highlightedSongId = highlightedSongId,
                                    onSongClick = effectiveOnSongClick,
                                    onToggleStar = onToggleStar,
                                    trackMenu = pageTrackMenu,
                                    onEditComment = { showEditSheet = true },
                                )
                            } else if (reveal == null) {
                                AlbumMediumOverview(
                                    content = content,
                                    listState = mediumListState,
                                    accent = primaryBlock,
                                    notedSongIds = notedSongIds,
                                    currentTrackId = currentTrackId,
                                    isPlaying = isPlaying,
                                    highlightedSongId = highlightedSongId,
                                    onSongClick = effectiveOnSongClick,
                                    onToggleStar = onToggleStar,
                                    trackMenu = pageTrackMenu,
                                    onEditComment = { showEditSheet = true },
                                )
                            } else if (landscape) {
                                AlbumLandscapeOverview(
                                    content = content,
                                    accent = primaryBlock,
                                    revealState = reveal,
                                    expanded = expanded,
                                    onExpandedCommit = { expanded = it },
                                    notedSongIds = notedSongIds,
                                    currentTrackId = currentTrackId,
                                    isPlaying = isPlaying,
                                    highlightedSongId = highlightedSongId,
                                    onSongClick = effectiveOnSongClick,
                                    onToggleStar = onToggleStar,
                                    trackMenu = pageTrackMenu,
                                    onEditComment = { showEditSheet = true },
                                )
                            } else if (shortPortrait) {
                                AlbumShortOverview(
                                    content = content,
                                    stagedReveal = stagedReveal,
                                    accent = primaryBlock,
                                    revealState = reveal,
                                    coverYield = coverYieldNow,
                                    expanded = expanded,
                                    onExpandedCommit = { expanded = it },
                                    notedSongIds = notedSongIds,
                                    currentTrackId = currentTrackId,
                                    isPlaying = isPlaying,
                                    highlightedSongId = highlightedSongId,
                                    onSongClick = effectiveOnSongClick,
                                    onToggleStar = onToggleStar,
                                    trackMenu = pageTrackMenu,
                                    onEditComment = { showEditSheet = true },
                                )
                            } else {
                                AlbumOverviewPage(
                                    content = content,
                                    stagedReveal = stagedReveal,
                                    accent = primaryBlock,
                                    revealState = reveal,
                                    coverYield = coverYieldNow,
                                    expanded = expanded,
                                    onExpandedCommit = { expanded = it },
                                    notedSongIds = notedSongIds,
                                    currentTrackId = currentTrackId,
                                    isPlaying = isPlaying,
                                    highlightedSongId = highlightedSongId,
                                    onSongClick = effectiveOnSongClick,
                                    onToggleStar = onToggleStar,
                                    trackMenu = pageTrackMenu,
                                    onEditComment = { showEditSheet = true },
                                )
                            }
                        }

                        else -> CompositionLocalProvider(
                            LocalSeamTornCard provides if (tornHeader) tornCard else Color.Unspecified,
                        ) {
                            AlbumScrapbookPage(
                                state = scrapbook ?: AlbumScrapbookUiState.Loading,
                                content = content,
                                colors = rememberScrapbookColors(s),
                                currentTrackId = currentTrackId,
                                pageOffset = {
                                    // 0 settled here, 1 a whole page away (page 0): the
                                    // pieces' parallax, read in their graphicsLayer only.
                                    (1f - (pagerState.currentPage + pagerState.currentPageOffsetFraction))
                                        .coerceIn(0f, 1f)
                                },
                                onSongClick = onSongClick,
                                onNoteMomentClick = onNoteMomentClick,
                                onEditReview = { showEditSheet = true },
                                onRenameTitle = onRenameMemoryTitle,
                                onRestoreTitle = onRestoreMemoryTitle,
                                onEdit = onScrapEdit,
                                settled = pagerState.settledPage == 1,
                                stamped = scrapbookStamped,
                                onStamped = { scrapbookStamped = true },
                                focusSongId = scrapbookFocusSongId,
                                focusEdit = scrapbookFocusEdit,
                                onFocused = {
                                    scrapbookFocusSongId = null
                                    scrapbookFocusEdit = null
                                },
                                feeds = scrapFeeds,
                            )
                        }
                    }
                }

        }
        }

    }

    LaunchedEffect(showEditSheet) {
        if (showEditSheet) onRateSheetOpened()
    }
    if (showEditSheet) {
        AlbumRateSheet(
            content = content,
            neoDb = neoDb,
            onRatingCommit = onRatingCommit,
            onReviewDraftChange = onReviewDraftChange,
            onNeoDbSignIn = onNeoDbSignIn,
            onNeoDbRetry = onNeoDbRetry,
            onDismiss = {
                showEditSheet = false
                onRateSheetClosed()
            },
        )
    }
}

/**
 * Yields the hero cover to the Now Playing side panel so the two columns never
 * display the same cover twice. Only the portrait hero and the short hero beside
 * a landscape tablet panel yield, and only while the panel is playing a song
 * off THIS album — a panel playing anything else, a full-window player, a
 * closed player and every other layout keep the hero as it is.
 */
internal fun albumHeroYieldsCover(
    layout: AlbumBarLayout?,
    panelBeside: Boolean,
    playingThisAlbum: Boolean,
): Boolean = (layout == AlbumBarLayout.Compact || layout == AlbumBarLayout.Short) &&
    panelBeside &&
    playingThisAlbum

private val AlbumHeaderTopPadding = 4.dp

/** Torn (撕纸): the scrapbook header's card, the page wash's surface tinted this far toward the cover's primary. */
private const val AlbumTornCardTint = .3f

/** The album header's card colour under the Torn seam (the scrapbook side): a deeper tone of the page's wash. */
internal fun albumTornCardColor(scheme: androidx.compose.material3.ColorScheme): Color =
    androidx.compose.ui.graphics.lerp(scheme.surfaceContainer, scheme.primary, AlbumTornCardTint)

// Room the title leaves the stamp, besides the stamp itself.
internal val AlbumBarTitleGap = 12.dp

@Composable
internal fun AlbumTopHeader(
    albumName: String,
    albumVersion: String?,
    albumExplicit: Boolean,
    // The meta line's kind: EP / Single / Compilation as the service says; Album when unknown.
    releaseType: ReleaseType?,
    artistName: String,
    // The release date as the meta line shows it ("22.6.12", "22.6", "2022"); null shows none.
    releaseDate: String?,
    titleColor: Color,
    accentText: Color,
    pageFraction: () -> Float,
    selectedPage: Int,
    pageCount: Int,
    onPageClick: (Int) -> Unit,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
    // Short portrait: the page dots sit at the title row's end instead of a row of
    // their own under it, giving that row's height back to the page.
    dotsInTitleRow: Boolean = false,
    // The bar's stamp: the title gives up this much room at its end as the bar forms.
    titleEndRoom: Dp = 0.dp,
    titleEndProgress: () -> Float = { 0f },
    // 0…1: the title cluster rising into the bar as it forms (albumBarTitleLift).
    lift: () -> Float = { 0f },
    onTitleRowPlaced: (androidx.compose.ui.layout.LayoutCoordinates) -> Unit = {},
    // The bar's white twin: drawn only, never touched (the real header sits below it).
    visualOnly: Boolean = false,
    // The artist name's pages (Content.artistLinks): one opens at a tap, several drop a chooser.
    artistLinks: List<AlbumArtistLink> = emptyList(),
    onArtistClick: ((artistId: String) -> Unit)? = null,
) {
    val dotsInactive = if (visualOnly) {
        Color.White.copy(alpha = 0.4f)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f)
    }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Column(
        modifier = modifier
            .fillMaxWidth()
            .topBarsPadding()
            .padding(start = 8.dp, end = 16.dp, top = AlbumHeaderTopPadding, bottom = 6.dp)
            // Inside the caller's bar clip and the row's placement: the stamp is
            // measured off the resting row and lifted by the same amount.
            .albumBarHeaderLift(lift),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.onPlaced(onTitleRowPlaced),
        ) {
            if (visualOnly) {
                DetailBackButtonFace(
                    containerColor = Color.White.copy(alpha = 0.18f),
                    contentColor = Color.White,
                )
            } else {
                DetailBackButton(onClick = onBackClick)
            }
            // Air between the button's touch halo and the title cluster —
            // flush against the arrow it read as one crowded blob.
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f).albumBarTitleSettle(lift, rtl)) {
                // A long name scrolls rather than ending in "…" (YOI-71); the version tag and then the
                // E (the whole release's mark, Apple Music's order) follow its end. The white twin
                // starts with the header and resizes with it, so the two scroll in step.
                val titleStyle = MaterialTheme.typography.headlineSmall
                AlbumVersionTitle(
                    // The version is its own tag here, not repeated in the title.
                    name = nameWithoutKindSuffix(
                        albumNameWithoutVersion(albumName, albumVersion),
                        releaseType,
                    ),
                    version = albumVersion,
                    titleStyle = titleStyle,
                    tagStyle = MaterialTheme.typography.labelMedium,
                    nameEllipsizes = false,
                    explicit = albumExplicit,
                    tagOnBar = visualOnly,
                    tagGap = 8.dp,
                ) { text, titleModifier ->
                    MarqueeText(
                        text = text,
                        style = titleStyle,
                        color = titleColor,
                        running = LocalMotionProfile.current != MotionProfile.AdaptiveReduced,
                        modifier = titleModifier,
                    )
                }
                // Artist name links directly to the artist page, or opens a chooser when multiple artists are credited.
                var artistChooser by remember { mutableStateOf(false) }
                val openArtist: (() -> Unit)? = when {
                    visualOnly || onArtistClick == null || artistLinks.isEmpty() -> null
                    artistLinks.size == 1 -> { { onArtistClick(artistLinks.single().id) } }
                    else -> { { artistChooser = true } }
                }
                val goToArtist = stringResource(R.string.detail_album_go_to_artist)
                Box {
                    DetailMetaLine(
                        groups = buildList {
                            if (artistName.isNotBlank()) {
                                add(MetaGroup.Plain(artistName, onClick = openArtist, onClickLabel = goToArtist))
                            }
                            add(
                                MetaGroup.Kind(
                                    releaseKindLabel(releaseType)
                                        ?: stringResource(R.string.detail_album_kind),
                                    accent = true,
                                ),
                            )
                            if (releaseDate != null) add(MetaGroup.Plain(releaseDate))
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (onArtistClick != null && artistLinks.size > 1) {
                        YoinDropdownMenu(expanded = artistChooser, onDismissRequest = { artistChooser = false }) {
                            artistLinks.forEach { link ->
                                YoinDropdownMenuItem(
                                    text = link.name,
                                    onClick = {
                                        artistChooser = false
                                        onArtistClick(link.id)
                                    },
                                    leadingIcon = { Icon(YoinSymbols.Artist, contentDescription = null) },
                                )
                            }
                        }
                    }
                }
            }
            if (pageCount > 1 && dotsInTitleRow) {
                // Before the stamp's room, so the dots slide aside as the bar forms.
                AlbumPageDots(
                    activeFraction = pageFraction,
                    selectedPage = selectedPage,
                    activeColor = accentText,
                    inactiveColor = dotsInactive,
                    onPageClick = onPageClick,
                    count = pageCount,
                    visualOnly = visualOnly,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
            // Read in layout only: the title's end follows the stamp frame by frame.
            Spacer(
                modifier = Modifier.layout { measurable, constraints ->
                    val room = (titleEndRoom.toPx() * titleEndProgress().coerceIn(0f, 1f)).roundToInt()
                    measurable.measure(constraints.copy(minWidth = 0, maxWidth = room))
                    layout(room, 0) {}
                },
            )
        }
        if (pageCount > 1 && !dotsInTitleRow) {
            AlbumPageDots(
                activeFraction = pageFraction,
                selectedPage = selectedPage,
                activeColor = accentText,
                inactiveColor = dotsInactive,
                onPageClick = onPageClick,
                count = pageCount,
                visualOnly = visualOnly,
                // ~16dp from subtitle baseline to dots, balancing the ~16dp from dots to page content.
                modifier = Modifier
                    .padding(top = 5.dp)
                    .align(Alignment.CenterHorizontally),
            )
        }
    }
}

/**
 * The header in white, for over the spectrum bar. Same layout as the real
 * header, so the caller clips it to the bar and fades it in on top; it has no
 * touch targets and no semantics of its own.
 */
@Composable
internal fun AlbumBarHeaderTwin(
    albumName: String,
    albumVersion: String? = null,
    albumExplicit: Boolean = false,
    releaseType: ReleaseType? = null,
    artistName: String,
    releaseDate: String?,
    pageFraction: () -> Float,
    selectedPage: Int,
    pageCount: Int,
    titleEndRoom: Dp,
    titleEndProgress: () -> Float,
    modifier: Modifier = Modifier,
    dotsInTitleRow: Boolean = false,
    lift: () -> Float = { 0f },
) {
    val onBar = Color.White
    MaterialTheme(
        colorScheme = MaterialTheme.colorScheme.copy(
            primary = onBar.copy(alpha = 0.88f),
            onSurface = onBar,
            onSurfaceVariant = onBar.copy(alpha = 0.82f),
        ),
        typography = MaterialTheme.typography,
        shapes = MaterialTheme.shapes,
    ) {
        AlbumTopHeader(
            albumName = albumName,
            albumVersion = albumVersion,
            albumExplicit = albumExplicit,
            releaseType = releaseType,
            artistName = artistName,
            releaseDate = releaseDate,
            titleColor = onBar,
            accentText = onBar,
            pageFraction = pageFraction,
            selectedPage = selectedPage,
            pageCount = pageCount,
            onPageClick = {},
            onBackClick = {},
            dotsInTitleRow = dotsInTitleRow,
            titleEndRoom = titleEndRoom,
            titleEndProgress = titleEndProgress,
            lift = lift,
            visualOnly = true,
            modifier = modifier.clearAndSetSemantics {},
        )
    }
}

/**
 * The real header over the bar: drawn as usual beside it, faded out inside it
 * as the white twin fades in on top (so the two never stack into a dark rim).
 */
internal fun Modifier.albumBarHeaderFade(progress: () -> Float, bar: () -> Rect): Modifier = drawWithContent {
    val t = progress()
    if (t <= 0f) {
        drawContent()
        return@drawWithContent
    }
    val r = bar()
    clipRect(r.left, r.top, r.right, r.bottom, clipOp = ClipOp.Difference) { this@drawWithContent.drawContent() }
    if (t < 1f) {
        drawIntoCanvas { canvas ->
            canvas.saveLayer(r, Paint().apply { alpha = 1f - t })
            clipRect(r.left, r.top, r.right, r.bottom) { this@drawWithContent.drawContent() }
            canvas.restore()
        }
    }
}

@Composable
private fun AlbumOverviewPage(
    content: AlbumDetailUiState.Content,
    stagedReveal: StagedReveal,
    accent: Color,
    revealState: RevealState,
    expanded: Boolean,
    onExpandedCommit: (Boolean) -> Unit,
    notedSongIds: Set<String>,
    currentTrackId: String?,
    isPlaying: Boolean,
    highlightedSongId: String?,
    onSongClick: (songId: String) -> Unit,
    onToggleStar: (songId: String) -> Unit,
    trackMenu: TrackMenuHost?,
    onEditComment: () -> Unit,
    // 0 = the hero has its cover, 1 = it yielded it to the Now Playing panel
    // beside (see AlbumDetailContent): the cover's slot closes with it.
    coverYield: () -> Float = { 0f },
) {
    val density = LocalDensity.current
    val listState = rememberLazyListState()
    val pageFlight = LocalAlbumPageFlight.current
    // The reshape only traverses the upper region, not the full page height, so
    // scale the drag against a fraction of it for a closer-to-1:1 finger feel.
    // Held in state so the remembered draggable / connection read the latest.
    val travelPx = remember { mutableFloatStateOf(1f) }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        travelPx.floatValue = with(density) { maxHeight.toPx() } * DetailPullUpTravelFraction
        val maxW = maxWidth

        val gestures = rememberDetailPullUpGestures(
            revealState = revealState,
            listState = listState,
            travelPx = travelPx,
            onExpandedCommit = onExpandedCommit,
        )

        // Reveal fraction read HERE (not in the parent scope) so only this page —
        // not the whole screen, header, pager and toolbar — recomposes per frame
        // during the reshape settle. 1 = hero, 0 = track list; expand 0→1.
        val expand = 1f - revealState.fraction

        // The hero slot: the cover's square, 4dp above it and 28dp below. The cover
        // and the two blocks are drawn by the bar layer above the pager
        // (AlbumSpectrumLayer / AlbumFlyingCover); here the slot only makes room
        // for them, and closes as they fly into the bar, so the list docks
        // straight under the header.
        val heroCoverSide = minOf(
            maxW * YoinTokens.Detail.ALBUM_COVER_WIDTH_FRACTION.toFloat(),
            YoinTokens.Detail.ALBUM_COVER_MAX.dp,
        )
        val slotHeight = lerp(albumHeroSlotDp(heroCoverSide.value).dp, 0.dp, expand.coerceIn(0f, 1f))

        Box(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .then(gestures.heroDrag(enabled = !expanded)),
            ) {
                Spacer(
                    modifier = Modifier
                        .fillMaxWidth()
                        // The yield closes the slot in the layout pass, so its
                        // spring never recomposes the page.
                        .layout { measurable, constraints ->
                            val h = (slotHeight.toPx() * (1f - coverYield())).roundToInt().coerceAtLeast(0)
                            val placeable = measurable.measure(constraints.copy(minHeight = h, maxHeight = h))
                            layout(placeable.width, h) { placeable.place(0, 0) }
                        },
                )

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 16.dp),
                ) {
                    if (expand > 0.001f) {
                        AlbumTrackList(
                            content = content,
                            accent = accent,
                            notedSongIds = notedSongIds,
                            currentTrackId = currentTrackId,
                            isPlaying = isPlaying,
                            highlightedSongId = highlightedSongId,
                            onSongClick = onSongClick,
                            onToggleStar = onToggleStar,
                            trackMenu = trackMenu,
                            listState = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .pullUpListLayer { expand }
                                .nestedScroll(gestures.listConnection),
                            footer = {
                                // 封面 → 封底: the hero is the front cover, the
                                // pulled-up list reads like the back sleeve —
                                // tracklist first, then the same Last Play /
                                // score Bun / Comment blocks as liner notes.
                                AlbumHeroMetaBlocks(
                                    content = content,
                                    // Mirror of the hero gate: live only while
                                    // the list is the dominant layer.
                                    interactive = expand >= 0.5f,
                                    onEditComment = onEditComment,
                                    onTapBun = onEditComment,
                                    modifier = Modifier
                                        .padding(start = 8.dp, end = 8.dp, top = 28.dp)
                                        // Late fade-in (last 40% of the reshape):
                                        // mid-drag the hero's own copy of these
                                        // blocks is still fading out elsewhere,
                                        // so the two never read as a double.
                                        .graphicsLayer {
                                            val listExpand = 1f - revealState.fraction
                                            alpha = ((listExpand - 0.6f) / 0.4f).coerceIn(0f, 1f)
                                        },
                                )
                            },
                        )
                    }
                    if (expand < 0.999f) {
                        AlbumHeroDetails(
                            content = content,
                            contentWidth = heroCoverSide,
                            // Stop interacting with the fading-out hero once the
                            // list is the dominant layer, so its (still-composed,
                            // alpha≈0) buttons can't intercept taps over the list.
                            interactive = expand < 0.5f,
                            onEditComment = onEditComment,
                            onTapBun = onEditComment,
                            onSongClick = onSongClick,
                            modifier = Modifier
                                .fillMaxSize()
                                .pullUpHeroLayer(expand = { expand }, alpha = { albumHeroPageFade(pageFlight) })
                                .stagedBeat(
                                    progress = { stagedReveal.meta },
                                    rise = 14.dp,
                                ),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AlbumHeroDetails(
    content: AlbumDetailUiState.Content,
    contentWidth: Dp,
    interactive: Boolean,
    onEditComment: () -> Unit,
    onTapBun: () -> Unit,
    onSongClick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(top = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Score emblem + comment on one row; Last Play rides the track-count line below.
        AlbumHeroMetaBlocks(
            content = content,
            interactive = interactive,
            onEditComment = onEditComment,
            onTapBun = onTapBun,
            showLastPlay = false,
            scoreBesideComment = true,
            modifier = Modifier.width(contentWidth),
        )

        Spacer(modifier = Modifier.height(28.dp))

        // Total track count + runtime, then when it was last played — left-aligned
        // with the flowing titles. Tapping the time opens the scrapbook page.
        if (content.songs.isNotEmpty()) {
            // On one baseline (not centred): the count line and "今天 14:05" are separate texts whose fonts
            // put their baselines at different heights in their boxes.
            Row(modifier = Modifier.fillMaxWidth()) {
                AlbumTrackCountLabel(
                    count = content.trackTotal,
                    totalDurationSeconds = content.totalDuration,
                    modifier = Modifier.alignByBaseline(),
                )
                content.lastPlayedAt?.let { at ->
                    Spacer(modifier = Modifier.width(12.dp))
                    AlbumHeroLastPlay(epochMillis = at, interactive = interactive, modifier = Modifier.alignByBaseline())
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
        }

        // Flowing track titles — clickable, intentionally NOT truncated: it
        // flows down behind the toolbar and past the bottom safe area (unbounded
        // height + overflow Visible), which reads better than a hard ellipsis cut.
        Text(
            text = if (content.songs.isEmpty()) {
                buildAnnotatedString { append(content.albumName) }
            } else {
                buildAlbumTrackTitles(
                    songs = content.songs,
                    featColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    onSongClick = if (interactive) onSongClick else null,
                )
            },
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface,
            overflow = TextOverflow.Visible,
            modifier = Modifier
                .fillMaxWidth()
                .wrapContentHeight(align = Alignment.Top, unbounded = true),
        )
    }
}

// Last Play + score emblem + comment — the hero's metadata sub-blocks,
// extracted verbatim so the >=Medium overview reuses the exact same composables
// beside the cover. Width/placement belongs to the caller (modifier); the
// internals are shared and never re-styled per branch.
@Composable
internal fun AlbumHeroMetaBlocks(
    content: AlbumDetailUiState.Content,
    interactive: Boolean,
    onEditComment: () -> Unit,
    onTapBun: () -> Unit,
    modifier: Modifier = Modifier,
    // Short portrait: one block per line (Last Play, then the score, then the
    // comment) in the narrow column beside the cover, instead of Last Play | score.
    stacked: Boolean = false,
    // Compact portrait omits the Last Play block because the hero carries it on the track-count line.
    showLastPlay: Boolean = true,
    // Compact portrait: the score emblem and the comment share one row.
    scoreBesideComment: Boolean = false,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Step Last Play typography down in the narrow stacked column beside the cover.
        val dayStyle = if (stacked) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge
        val timeStyle = if (stacked) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium
        val lastPlay: @Composable () -> Unit = {
            Column {
                // The narrow column keeps the day and time but not the caption.
                if (!stacked) {
                    AlbumSectionLabel(
                        text = stringResource(R.string.detail_album_last_play),
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                }
                val resources = LocalContext.current.resources
                val labels = content.lastPlayedAt?.let { albumLastPlayLabels(it, resources) }
                // The first play on this page turns "Never" into a date and adds
                // the time row: the text crossfades and the row grows in, so the
                // hero doesn't jump a line taller in one frame.
                AnimatedContent(
                    targetState = labels?.first ?: stringResource(R.string.detail_album_never),
                    transitionSpec = {
                        YoinMotion.fadeIn(role = YoinMotionRole.Standard) togetherWith
                            YoinMotion.fadeOut(role = YoinMotionRole.Standard)
                    },
                    label = "albumLastPlayDay",
                ) { day ->
                    Text(
                        text = day,
                        style = dayStyle,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                // Keeps the time it last showed while it leaves.
                val shownTime = remember { mutableStateOf("") }.apply { labels?.let { value = it.second } }
                AnimatedVisibility(
                    visible = labels != null,
                    enter = expandVertically(YoinMotion.spatialSpring(), expandFrom = Alignment.Top) +
                        YoinMotion.fadeIn(role = YoinMotionRole.Standard),
                    exit = shrinkVertically(YoinMotion.spatialSpring(), shrinkTowards = Alignment.Top) +
                        YoinMotion.fadeOut(role = YoinMotionRole.Standard),
                ) {
                    // The gap rides inside the row so it grows in with it.
                    Text(
                        text = shownTime.value,
                        style = timeStyle.withTabularFigures(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
        // No "Rating"/"Avg." caption: the emblem is self-explanatory.
        val emblem: @Composable () -> Unit = {
            AlbumScoreEmblem(
                spec = content.emblemSpec(),
                coverArtUrl = content.coverArtUrl,
                ratedCount = content.ratedTrackCount,
                total = content.trackTotal,
                enabled = interactive,
                onClick = onTapBun,
            )
        }
        // The comment is the user's own words, so no "Comment" caption: written,
        // it shows as text (tap to edit); not written yet, only a pen.
        val comment: @Composable (Modifier) -> Unit = { commentModifier ->
            AlbumHeroComment(
                content = content,
                interactive = interactive,
                onEditComment = onEditComment,
                modifier = commentModifier,
            )
        }
        when {
            scoreBesideComment -> Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                emblem()
                comment(Modifier.weight(1f))
            }
            stacked -> {
                if (showLastPlay) lastPlay()
                emblem()
                comment(Modifier)
            }
            else -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (showLastPlay) lastPlay()
                    emblem()
                }
                comment(Modifier)
            }
        }
    }
}

@Composable
private fun AlbumHeroComment(
    content: AlbumDetailUiState.Content,
    interactive: Boolean,
    onEditComment: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier) {
        if (content.userReview.isNotBlank()) {
            val writtenAt = content.userReviewAt?.let { at ->
                albumLastPlayLabels(at, LocalContext.current.resources).first
            }
            val interaction = remember { MutableInteractionSource() }
            Column(
                // Text, not a tile: no square ripple behind the paragraph (a pointer's wash keeps the row's corners).
                modifier = Modifier
                    .pointerPressPreview(interaction, shape = YoinContainerShapes.ListRow, enabled = interactive)
                    .clickable(
                        interactionSource = interaction,
                        indication = null,
                        enabled = interactive,
                        role = Role.Button,
                        onClickLabel = stringResource(R.string.detail_album_cd_edit_comment),
                        onClick = onEditComment,
                    ),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                NoteMarkupText(
                    text = content.userReview,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                // Timestamp when the review was written.
                if (writtenAt != null) {
                    Text(
                        text = writtenAt,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            FilledTonalIconButton(
                onClick = onEditComment,
                enabled = interactive,
                modifier = Modifier.size(40.dp).handPointer(enabled = interactive),
            ) {
                Icon(
                    imageVector = YoinSymbols.Edit,
                    contentDescription = stringResource(R.string.detail_album_cd_write_comment),
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
internal fun AlbumTrackList(
    content: AlbumDetailUiState.Content,
    accent: Color,
    notedSongIds: Set<String>,
    currentTrackId: String?,
    isPlaying: Boolean,
    highlightedSongId: String? = null,
    onSongClick: (songId: String) -> Unit,
    onToggleStar: (songId: String) -> Unit,
    trackMenu: TrackMenuHost?,
    listState: androidx.compose.foundation.lazy.LazyListState,
    modifier: Modifier = Modifier,
    // >=Medium overview only: a leading item (the hero row) that scrolls away
    // with the list. Compact never passes one.
    header: (@Composable () -> Unit)? = null,
    // Compact pulled-up state only: a trailing "liner notes" item after the
    // last track (the hero's meta blocks), so the list keeps the album's
    // score / last play / comment instead of ending on a bare row.
    footer: (@Composable () -> Unit)? = null,
    // The desktop shell: a click selects ([onSongClick]), a double click plays.
    onSongDoubleClick: ((songId: String) -> Unit)? = null,
    selectedSongId: String? = null,
) {
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    LaunchedEffect(highlightedSongId, content.songs) {
        val targetId = highlightedSongId ?: return@LaunchedEffect
        var itemIndex = if (header != null) 1 else 0
        if (content.songs.isNotEmpty()) itemIndex += 1
        val discs = content.songs.mapNotNullTo(mutableSetOf()) { it.discNumber }
        var foundIndex: Int? = null
        content.songs.forEachIndexed { index, song ->
            val disc = song.discNumber
            if (discs.size > 1 && disc != null && content.songs.getOrNull(index - 1)?.discNumber != disc) {
                itemIndex += 1
            }
            if (song.id == targetId && foundIndex == null) {
                foundIndex = itemIndex
            }
            itemIndex += 1
        }
        foundIndex?.let { index ->
            listState.animateScrollToItem(index = index, scrollOffset = -160)
        }
    }
    // The song whose long-press sheet is up (null = none).
    var menuSongId by remember { mutableStateOf<String?>(null) }
    if (trackMenu != null) {
        menuSongId?.let { songId ->
            TrackMenuSheet(songId = songId, onDismissRequest = { menuSongId = null }, host = trackMenu)
        }
    }
    LazyColumn(
        state = listState,
        // The seam is the list's top edge (the docked band's lower edge in the
        // Compact pull-up): rows fade into it instead of being cut. At the
        // bottom the bar's halftone field takes the graphics; text passes under.
        modifier = modifier.seamDissolveViewport(
            background = expressivePageSeamBackground(),
            remainingPx = { listState.seamRemainingPx() },
        ) { listState.seamScrolledPx() },
        contentPadding = PaddingValues(top = AlbumTrackListTopPadding, bottom = 112.dp + navBottom),
    ) {
        if (header != null) {
            item(key = "album-medium-hero") { header() }
        }
        // Track count + runtime sits just below the docked band, above row 1.
        if (content.songs.isNotEmpty()) {
            item {
                AlbumTrackCountLabel(
                    count = content.trackTotal,
                    totalDurationSeconds = content.totalDuration,
                    modifier = Modifier
                        .padding(start = 8.dp, top = 2.dp, bottom = 10.dp)
                        .seamFade(),
                )
            }
        }
        // Index-qualified: a provider can list the same track twice on one
        // album (seen on Apple Music), and a repeated lazy key is fatal.
        val discs = content.songs.mapNotNullTo(mutableSetOf()) { it.discNumber }
        content.songs.forEachIndexed { index, song ->
            // A multi-disc album: each disc opens with its number.
            val disc = song.discNumber
            if (discs.size > 1 && disc != null && content.songs.getOrNull(index - 1)?.discNumber != disc) {
                item(key = "disc-$disc#$index") {
                    AlbumDiscHeading(
                        disc = disc,
                        modifier = Modifier
                            .padding(start = 8.dp, top = if (index == 0) 0.dp else 16.dp, bottom = 6.dp)
                            .seamFade(),
                    )
                }
            }
            item(key = "${song.id}#$index") {
                AlbumTrackRow(
                    index = index,
                    song = song,
                    hasNote = song.id in notedSongIds,
                    isNowPlaying = song.id == currentTrackId,
                    isPlaying = isPlaying,
                    isHighlighted = song.id == highlightedSongId || song.id == selectedSongId,
                    accent = accent,
                    onClick = { onSongClick(song.id) },
                    onDoubleClick = onSongDoubleClick?.let { play -> { play(song.id) } },
                    // Long-press opens the song sheet; notes live on the Scrapbook page now.
                    onLongClick = { if (trackMenu != null) menuSongId = song.id },
                    onToggleStar = { onToggleStar(song.id) },
                    showArtist = song.artist.isNotBlank() && song.artist != content.artistName,
                    modifier = Modifier.seamFade(),
                )
            }
        }
        // The release date closes the list, as precisely as the service dates it (Spotify does the same):
        // just the date, no label.
        val releaseDate = content.releaseDate
        if (releaseDate != null && content.songs.isNotEmpty()) {
            item(key = "album-release-date") {
                AlbumReleaseDateLine(
                    date = releaseDate,
                    modifier = Modifier
                        .padding(start = 8.dp, end = 8.dp, top = 14.dp, bottom = 6.dp)
                        .seamFade(),
                )
            }
        }
        if (footer != null) {
            item(key = "album-liner-notes") {
                Box(modifier = Modifier.seamFade()) { footer() }
            }
        }
    }
}

/** The track list's top inset (the Medium hero row starts this far below the header). */
internal val AlbumTrackListTopPadding = 4.dp

// >=Medium hero cover: a fixed side instead of Compact's window-fraction lerp —
// there is no reshape to travel, so the cover holds one calm size.
internal val AlbumMediumHeroCoverSide = 240.dp

// The >=Medium / Wide overview (Tabletop stays on the Compact path): hero row
// on top — cover left, the hero's metadata blocks right — and the same track
// list Compact uses permanently below, all in ONE plain vertically scrolling
// surface (the hero is a leading list item, so it scrolls away with the page).
// Deliberately absent: RevealState, the pull-up draggable, the docked band and
// the hero<->list crossfade — none of that machinery is composed here. The
// predictive-back collapse and the persistent bottom bar wrap the whole page
// upstream and are untouched by this fork.
@Composable
private fun AlbumMediumOverview(
    content: AlbumDetailUiState.Content,
    listState: androidx.compose.foundation.lazy.LazyListState,
    accent: Color,
    notedSongIds: Set<String>,
    currentTrackId: String?,
    isPlaying: Boolean,
    highlightedSongId: String?,
    onSongClick: (songId: String) -> Unit,
    onToggleStar: (songId: String) -> Unit,
    trackMenu: TrackMenuHost?,
    onEditComment: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AlbumTrackList(
        content = content,
        accent = accent,
        notedSongIds = notedSongIds,
        currentTrackId = currentTrackId,
        isPlaying = isPlaying,
        highlightedSongId = highlightedSongId,
        onSongClick = onSongClick,
        onToggleStar = onToggleStar,
        trackMenu = trackMenu,
        listState = listState,
        // Content container carries the width cap (backgrounds stay full-bleed
        // upstream); the 16dp inset mirrors the Compact list's content Box.
        modifier = modifier
            .fillMaxSize()
            .yoinPageContentWidth()
            .padding(horizontal = 16.dp),
        header = {
            AlbumMediumHeroRow(
                content = content,
                onEditComment = onEditComment,
            )
        },
    )
}

@Composable
private fun AlbumMediumHeroRow(
    content: AlbumDetailUiState.Content,
    onEditComment: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        // The cover (and the two blocks hugging it) is drawn by the bar layer
        // above the pager, so it can fly into the header as the page scrolls.
        Spacer(modifier = Modifier.size(AlbumMediumHeroCoverSide))
        // The hero's own sub-blocks, reused unchanged; always interactive here
        // (there is no fading twin layer whose buttons could steal taps).
        Column(modifier = Modifier.weight(1f)) {
            AlbumHeroMetaBlocks(
                content = content,
                interactive = true,
                onEditComment = onEditComment,
                onTapBun = onEditComment,
            )
        }
    }
}

// Wide full window (AlbumDesktop): an identity column — cover 360, Last Play
// | Avg., Comment — beside the complete track list (max 800). No 720 clamp:
// the two columns share the canvas instead of centring one narrow feed.
private val AlbumWideIdentityWidth = 400.dp
private val AlbumWideCoverSide = 360.dp
private val AlbumWideListMaxWidth = 800.dp

@Composable
private fun AlbumWideOverview(
    content: AlbumDetailUiState.Content,
    accent: Color,
    notedSongIds: Set<String>,
    currentTrackId: String?,
    isPlaying: Boolean,
    highlightedSongId: String?,
    onSongClick: (songId: String) -> Unit,
    onToggleStar: (songId: String) -> Unit,
    trackMenu: TrackMenuHost?,
    onEditComment: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    Row(
        modifier = modifier
            .fillMaxSize()
            .padding(start = 40.dp, end = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(40.dp),
    ) {
        Column(
            modifier = Modifier
                .width(AlbumWideIdentityWidth)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState())
                // Align cover top with the track list's first row so spacing matches the gap above the dots.
                .padding(top = AlbumTrackListTopPadding, bottom = 120.dp),
        ) {
            // Omit hugging butterfly blocks on tablets while keeping the box width and 20dp bottom spacing.
            Box(
                modifier = Modifier.size(width = AlbumWideCoverSide + 40.dp, height = AlbumWideCoverSide + 20.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                ExpressiveMediaArtwork(
                    model = content.coverArtUrl,
                    contentDescription = content.albumName,
                    modifier = Modifier.size(AlbumWideCoverSide),
                    shape = YoinArtworkShapes.Hero,
                    fallbackIcon = YoinSymbols.Album,
                    border = null,
                    shadowElevation = 0.dp,
                    tonalElevation = 3.dp,
                    requestSizePx = 900,
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
            AlbumHeroMetaBlocks(
                content = content,
                interactive = true,
                onEditComment = onEditComment,
                onTapBun = onEditComment,
                modifier = Modifier.width(AlbumWideCoverSide),
            )
        }
        AlbumTrackList(
            content = content,
            accent = accent,
            notedSongIds = notedSongIds,
            currentTrackId = currentTrackId,
            isPlaying = isPlaying,
            highlightedSongId = highlightedSongId,
            onSongClick = onSongClick,
            onToggleStar = onToggleStar,
            trackMenu = trackMenu,
            listState = listState,
            modifier = Modifier
                .weight(1f)
                .widthIn(max = AlbumWideListMaxWidth)
                .fillMaxHeight()
                .padding(top = 16.dp),
        )
    }
}

// Landscape handset (AlbumLandscape): the portrait hero turned sideways —
// cover 256 on the left with the two blocks hugging it, and everything that
// sits under the cover on a phone on the right (Last Play | Avg., Comment,
// track count and duration, the flowing titles). Pulling up runs the SAME reshape
// machine as portrait (RevealState + DetailPullUpReconcile) into the list.
internal val AlbumLandscapeCoverSide = 256.dp

// Room left of the cover for the whole mark (1.3 × cover, centred on it).
internal val AlbumLandscapeCoverInset = 48.dp

@Composable
private fun AlbumLandscapeOverview(
    content: AlbumDetailUiState.Content,
    accent: Color,
    revealState: RevealState,
    expanded: Boolean,
    onExpandedCommit: (Boolean) -> Unit,
    notedSongIds: Set<String>,
    currentTrackId: String?,
    isPlaying: Boolean,
    highlightedSongId: String?,
    onSongClick: (songId: String) -> Unit,
    onToggleStar: (songId: String) -> Unit,
    trackMenu: TrackMenuHost?,
    onEditComment: () -> Unit,
) {
    val density = LocalDensity.current
    val listState = rememberLazyListState()
    val travelPx = remember { mutableFloatStateOf(1f) }
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        travelPx.floatValue = with(density) { maxHeight.toPx() } * DetailPullUpTravelFraction
        val gestures = rememberDetailPullUpGestures(
            revealState = revealState,
            listState = listState,
            travelPx = travelPx,
            onExpandedCommit = onExpandedCommit,
        )
        // Read HERE so only this page recomposes per reshape frame.
        val expand = 1f - revealState.fraction
        val coverSide = minOf(AlbumLandscapeCoverSide, maxHeight - 24.dp)
        if (expand > 0.001f) {
            AlbumTrackList(
                content = content,
                accent = accent,
                notedSongIds = notedSongIds,
                currentTrackId = currentTrackId,
                isPlaying = isPlaying,
                highlightedSongId = highlightedSongId,
                onSongClick = onSongClick,
                onToggleStar = onToggleStar,
                trackMenu = trackMenu,
                listState = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp)
                    .pullUpListLayer { expand }
                    .nestedScroll(gestures.listConnection),
                footer = {
                    AlbumHeroMetaBlocks(
                        content = content,
                        interactive = expand >= 0.5f,
                        onEditComment = onEditComment,
                        onTapBun = onEditComment,
                        modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 28.dp),
                    )
                },
            )
        }
        if (expand < 0.999f) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .then(gestures.heroDrag(enabled = !expanded))
                    .pullUpHeroLayer(expand = { expand })
                    .padding(start = AlbumLandscapeCoverInset, top = 4.dp, end = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(40.dp),
            ) {
                // The cover and its two blocks are drawn by the bar layer above the
                // pager (they fly into the header on the pull-up); this keeps their place.
                Spacer(modifier = Modifier.size(coverSide))
                Column(modifier = Modifier.weight(1f)) {
                    AlbumHeroMetaBlocks(
                        content = content,
                        interactive = expand < 0.5f,
                        onEditComment = onEditComment,
                        onTapBun = onEditComment,
                        modifier = Modifier.widthIn(max = 300.dp),
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    if (content.songs.isNotEmpty()) {
                        AlbumTrackCountLabel(
                            count = content.trackTotal,
                            totalDurationSeconds = content.totalDuration,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                    }
                    // Flowing titles, clickable, flowing on past the bottom edge
                    // exactly like portrait (overflow Visible, unbounded height).
                    Text(
                        text = if (content.songs.isEmpty()) {
                            buildAnnotatedString { append(content.albumName) }
                        } else {
                            buildAlbumTrackTitles(
                                songs = content.songs,
                                featColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                onSongClick = if (expand < 0.5f) onSongClick else null,
                            )
                        },
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        overflow = TextOverflow.Visible,
                        modifier = Modifier
                            .fillMaxWidth()
                            .wrapContentHeight(align = Alignment.Top, unbounded = true),
                    )
                }
            }
        }
    }
}

// Short portrait (AlbumBarLayout.Short — a Compact-width window too short for
// the portrait hero, e.g. a Fold outer screen; see albumHeroFitsPortrait): the
// cover moves to the start with the meta stacked beside it, one block per line,
// and the track count + flowing titles run full width underneath, so they show
// above the bar. Pulling up runs the SAME reshape as portrait into the list.
private val AlbumShortHeroGap = 16.dp

@Composable
private fun AlbumShortOverview(
    content: AlbumDetailUiState.Content,
    stagedReveal: StagedReveal,
    accent: Color,
    revealState: RevealState,
    expanded: Boolean,
    onExpandedCommit: (Boolean) -> Unit,
    notedSongIds: Set<String>,
    currentTrackId: String?,
    isPlaying: Boolean,
    highlightedSongId: String?,
    onSongClick: (songId: String) -> Unit,
    onToggleStar: (songId: String) -> Unit,
    trackMenu: TrackMenuHost?,
    onEditComment: () -> Unit,
    // As AlbumOverviewPage: 1 = the cover went to the Now Playing panel beside,
    // so its place beside the meta closes and the meta moves to the start.
    coverYield: () -> Float = { 0f },
) {
    val density = LocalDensity.current
    val listState = rememberLazyListState()
    val pageFlight = LocalAlbumPageFlight.current
    val travelPx = remember { mutableFloatStateOf(1f) }
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        travelPx.floatValue = with(density) { maxHeight.toPx() } * DetailPullUpTravelFraction
        val gestures = rememberDetailPullUpGestures(
            revealState = revealState,
            listState = listState,
            travelPx = travelPx,
            onExpandedCommit = onExpandedCommit,
        )
        // Read HERE so only this page recomposes per reshape frame.
        val expand = 1f - revealState.fraction
        // Same rule as the bar layer's geometry, so the cover lands in this slot.
        val coverSide = with(density) { albumShortCoverSidePx(constraints.maxWidth.toFloat(), density).toDp() }
        if (expand > 0.001f) {
            AlbumTrackList(
                content = content,
                accent = accent,
                notedSongIds = notedSongIds,
                currentTrackId = currentTrackId,
                isPlaying = isPlaying,
                highlightedSongId = highlightedSongId,
                onSongClick = onSongClick,
                onToggleStar = onToggleStar,
                trackMenu = trackMenu,
                listState = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp)
                    .pullUpListLayer { expand }
                    .nestedScroll(gestures.listConnection),
                footer = {
                    AlbumHeroMetaBlocks(
                        content = content,
                        interactive = expand >= 0.5f,
                        onEditComment = onEditComment,
                        onTapBun = onEditComment,
                        modifier = Modifier
                            .padding(start = 8.dp, end = 8.dp, top = 28.dp)
                            .graphicsLayer {
                                val listExpand = 1f - revealState.fraction
                                alpha = ((listExpand - 0.6f) / 0.4f).coerceIn(0f, 1f)
                            },
                    )
                },
            )
        }
        if (expand < 0.999f) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .then(gestures.heroDrag(enabled = !expanded))
                    .pullUpHeroLayer(expand = { expand }, alpha = { albumHeroPageFade(pageFlight) })
                    .stagedBeat(progress = { stagedReveal.meta }, rise = 14.dp)
                    .padding(start = AlbumShortCoverStart, end = 16.dp, top = 4.dp),
            ) {
                Row {
                    // The cover and its two blocks are drawn by the bar layer above the
                    // pager (they fly into the header on the pull-up); this keeps their place.
                    // It closes with the yield in the layout pass (no per-frame recomposition).
                    Spacer(
                        modifier = Modifier.layout { measurable, _ ->
                            val room = 1f - coverYield()
                            val side = (coverSide.toPx() * room).roundToInt()
                            val w = side + (AlbumShortHeroGap.toPx() * room).roundToInt()
                            val placeable = measurable.measure(Constraints.fixed(w, side))
                            layout(w, side) { placeable.place(0, 0) }
                        },
                    )
                    AlbumHeroMetaBlocks(
                        content = content,
                        interactive = expand < 0.5f,
                        onEditComment = onEditComment,
                        onTapBun = onEditComment,
                        stacked = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(modifier = Modifier.height(24.dp))
                if (content.songs.isNotEmpty()) {
                    AlbumTrackCountLabel(
                        count = content.trackTotal,
                        totalDurationSeconds = content.totalDuration,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                }
                // Flowing titles, clickable, flowing on past the bottom edge
                // exactly like portrait (overflow Visible, unbounded height).
                Text(
                    text = if (content.songs.isEmpty()) {
                        buildAnnotatedString { append(content.albumName) }
                    } else {
                        buildAlbumTrackTitles(
                            songs = content.songs,
                            featColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            onSongClick = if (expand < 0.5f) onSongClick else null,
                        )
                    },
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    overflow = TextOverflow.Visible,
                    modifier = Modifier
                        .fillMaxWidth()
                        .wrapContentHeight(align = Alignment.Top, unbounded = true),
                )
            }
        }
    }
}

@Composable
private fun AlbumLoadingState(
    intro: DetailEnterIntroState,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            DetailLoadingIndicator(intro)
        }
        // Mirrors AlbumTopHeader's nav slot — same insets AND the invisible
        // title-cluster line heights that set the row height — so the
        // Loading → Content crossfade doesn't jump the back button.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .topBarsPadding()
                .padding(start = 8.dp, end = 16.dp, top = 4.dp, bottom = 6.dp),
        ) {
            DetailBackButton(onClick = onBackClick)
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(text = "", style = MaterialTheme.typography.headlineSmall, maxLines = 1)
                Text(text = "", style = MaterialTheme.typography.bodyMedium, maxLines = 1)
            }
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF1C1B1F)
@Composable
private fun AlbumDetailScreenContentPreview() {
    YoinTheme {
        AlbumDetailPreviewContent()
    }
}

@Preview(name = "Landscape handset", widthDp = 844, heightDp = 390, showBackground = true)
@Composable
private fun AlbumDetailLandscapePreview() {
    YoinTheme {
        ProvidePreviewWindow(widthDp = 844, heightDp = 390) { AlbumDetailPreviewContent() }
    }
}

@Preview(name = "Short portrait (Fold outer screen)", widthDp = 420, heightDp = 640, showBackground = true)
@Composable
private fun AlbumDetailShortPortraitPreview() {
    YoinTheme {
        ProvidePreviewWindow(widthDp = 420, heightDp = 640) { AlbumDetailPreviewContent() }
    }
}

@Preview(name = "Wide full window", widthDp = 1440, heightDp = 900, showBackground = true)
@Composable
private fun AlbumDetailDesktopPreview() {
    YoinTheme {
        ProvidePreviewWindow(widthDp = 1440, heightDp = 900) { AlbumDetailPreviewContent() }
    }
}

@Composable
private fun AlbumDetailPreviewContent() {
        AlbumDetailScreen(
            uiState = AlbumDetailUiState.Content(
                albumId = "album-1",
                albumName = "Describe",
                artistName = "Hannah Jadagu",
                artistId = "artist-1",
                coverArtId = "cover-1",
                coverArtUrl = null,
                year = 2025,
                songCount = 8,
                totalDuration = 1680,
                songs = listOf(
                    AlbumSong("1", "Describe", "Hannah Jadagu", 1, 231, true),
                    AlbumSong("2", "Gimme Time", "Hannah Jadagu", 2, 232, true),
                    AlbumSong("3", "More", "Hannah Jadagu", 3, 201, false),
                    AlbumSong(
                        id = "4",
                        title = "Tell Me",
                        artist = "Hannah Jadagu feat. skjkhjashf",
                        trackNumber = 4,
                        duration = 172,
                        isStarred = true,
                        featArtist = "skjkhjashf",
                    ),
                ),
                averageTrackRating = null,
                ratedTrackCount = 0,
                lastPlayedAt = System.currentTimeMillis() - 86_400_000L,
                userReview = "我爱它我爱它我爱它",
            ),
            onBackClick = {},
            onSongClick = {},
            onToggleStar = {},
            onRetry = {},
        )
}
