package com.gpo.yoin.ui.detail

import com.gpo.yoin.ui.component.pagePieceFace
import com.gpo.yoin.ui.component.ExplicitBadge
import com.gpo.yoin.ui.component.ExplicitBadgeGap
import com.gpo.yoin.ui.component.handPointer
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.gpo.yoin.R
import com.gpo.yoin.ui.component.doodle.DoodleViewBoxHeight
import com.gpo.yoin.ui.component.doodle.DoodleViewBoxWidth
import com.gpo.yoin.ui.component.doodle.EmptyDoodle
import com.gpo.yoin.ui.component.doodle.EmptyStateDoodle
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.common.asString
import com.gpo.yoin.ui.component.BarExtraAction
import com.gpo.yoin.ui.component.DetailErrorState
import com.gpo.yoin.ui.component.ExpressiveMediaArtwork
import com.gpo.yoin.ui.component.ExpressivePageBackground
import com.gpo.yoin.ui.component.MarqueeText
import com.gpo.yoin.ui.component.MetaGroup
import com.gpo.yoin.ui.component.NoteMarker
import com.gpo.yoin.ui.component.MetaOverflow
import com.gpo.yoin.ui.component.StagedReveal
import com.gpo.yoin.ui.component.formatTotalDuration
import com.gpo.yoin.ui.component.formatTrackDuration
import com.gpo.yoin.ui.component.rememberStagedReveal
import com.gpo.yoin.ui.component.seamDissolve
import com.gpo.yoin.ui.component.seamDissolveViewport
import com.gpo.yoin.ui.component.seamFade
import com.gpo.yoin.ui.component.seamRemainingPx
import com.gpo.yoin.ui.component.seamScrolledPx
import com.gpo.yoin.ui.component.expressivePageSeamBackground
import com.gpo.yoin.ui.component.stagedBeat
import com.gpo.yoin.ui.component.yoinPageContentWidth
import com.gpo.yoin.ui.experience.LayoutMode
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.LocalYoinWindowInfo
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.experience.RevealState
import com.gpo.yoin.ui.experience.rememberRevealState
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.experience.topBars
import com.gpo.yoin.ui.experience.topBarsPadding
import com.gpo.yoin.ui.navigation.YoinSection
import com.gpo.yoin.ui.theme.ProvideYoinMotionRole
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import com.gpo.yoin.ui.theme.YoinContainerShapes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinTheme
import com.gpo.yoin.ui.theme.rememberCoverColorScheme
import com.gpo.yoin.ui.theme.withTabularFigures
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.drop

@Composable
fun PlaylistDetailScreen(
    uiState: PlaylistDetailUiState,
    onBackClick: () -> Unit,
    // The actual window exit, invoked by the back-collapse handler AFTER its
    // commit motion. Defaults to onBackClick so previews/tests keep the old
    // direct-exit behaviour; the Activity passes a dispatcher-routed
    // onBackClick + a finish()-ing onLeavePage.
    onLeavePage: () -> Unit = onBackClick,
    // A successful deletion exits through the same controller as the page's
    // back affordance, so content, bar and the revealed window settle together.
    leavePageRequests: Flow<Unit>? = null,
    onPlayAllClick: () -> Unit,
    onShufflePlay: () -> Unit = {},
    onSongClick: (songId: String) -> Unit,
    // Null: nothing to retry (a page that is gone).
    onRetry: (() -> Unit)?,
    onRename: (name: String) -> Unit = {},
    onDelete: () -> Unit = {},
    onShare: () -> Unit = {},
    // "Cloud backup" (docs/playlist-transfer.md §7) in the ▾ menu: null hides
    // the row; the row waits while [backingUp].
    onBackUp: (() -> Unit)? = null,
    backingUp: Boolean = false,
    onAddToBlend: (() -> Unit)? = null,
    // Download / Remove download in the ▾ menu; null leaves it out (Spotify, Apple Music).
    offline: OfflineToggle? = null,
    // The ▾ menu's Rename / Delete dialogs. The shell's detail column hoists it:
    // its bar is the shell's, which carries this page's rows ([PlaylistMenuRows]).
    menuState: PlaylistPageMenuState = rememberPlaylistPageMenuState(),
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
    // The rows' songs that carry a note (MediaId strings, PlaylistSong.id's
    // form): those rows wear the album row's note marker.
    notedSongIds: Set<String> = emptySet(),
    // A song row's long-press sheet (album rows have the same); null leaves rows tap-only.
    trackMenu: TrackMenuHost? = null,
    // The sheet's "Remove from playlist", by the row's key; shown when the
    // account can edit the playlist (Content.canRemoveSongs).
    onRemoveSong: ((rowKey: String) -> Unit)? = null,
    // A page that reads as a playlist but isn't one (a Blend): its own parts in the page's places.
    parts: PlaylistPageParts? = null,
    modifier: Modifier = Modifier,
) {
    val content = uiState as? PlaylistDetailUiState.Content
    // The row the sheet was opened on: a song can be in the playlist twice.
    var menuSong by remember { mutableStateOf<PlaylistSong?>(null) }
    if (trackMenu != null) {
        menuSong?.let { song ->
            TrackMenuSheet(
                songId = song.id,
                onDismissRequest = { menuSong = null },
                host = trackMenu,
                onRemoveFromPlaylist = onRemoveSong
                    ?.takeIf { content?.canRemoveSongs == true }
                    ?.let { remove -> { remove(song.rowKey) } },
            )
        }
    }
    val onSongLongClick: ((PlaylistSong) -> Unit)? = trackMenu?.let { { song -> menuSong = song } }

    // Header title/subtitle colours seeded from the cover (same MCU path as the
    // Album & Artist pages); animated so the resolve doesn't pop.
    val coverScheme = rememberCoverColorScheme(content?.coverArtUrl)
    val headerScheme = coverScheme ?: MaterialTheme.colorScheme
    val titleColorState =
        animateColorAsState(headerScheme.primary, YoinMotion.effectsSpring(), label = "playlistTitleColor")
    val titleColor by titleColorState
    // The rows' note markers read it while drawing: the colour spring repaints
    // them instead of recomposing the track list every frame.
    val rowAccent: () -> Color = remember(titleColorState) { { titleColorState.value } }

    val accentColor = rememberDetailPageAccent(content?.coverArtUrl)
    val kind = parts?.kind ?: stringResource(R.string.detail_playlist_kind)

    // The pull-up lives here, not in the overview: the header's spectrum bar
    // follows it too. fraction 1 = hero, 0 = track list; `expanded` is the
    // durable truth, and one spring at a time settles to it (see
    // DetailPullUpReshape).
    val revealState = rememberRevealState(initialFraction = 1f)
    var expanded by rememberSaveable(content?.playlistId) { mutableStateOf(false) }
    DetailPullUpReconcile(revealState, expanded)
    // Rows can only be worked on in the open list: it opens for that, and closing it ends it.
    val listAtWork = parts?.listAtWork == true
    val currentOnListClosed by rememberUpdatedState(parts?.onListClosed)
    LaunchedEffect(listAtWork) { if (listAtWork) expanded = true }
    LaunchedEffect(Unit) {
        snapshotFlow { expanded }.drop(1).collect { open -> if (!open) currentOnListClosed?.invoke() }
    }
    // Staged "启幕": the cover lands first, the meta + titles rise a beat later.
    val stagedReveal = rememberStagedReveal("playlist-${content?.playlistId}")
    // The sleeves behind the cover open a beat after it, left then right.
    val sleeveReveal = rememberPlaylistSleeveReveal(stagedReveal)

    // The Album's cover → spectrum bar (AlbumSpectrumBar.kt), on the portrait
    // pull-up — the overview PlaylistDetailContent picks for a Compact or
    // Tabletop window. Pulling up flies the cover into the header as a stamp
    // and turns the header into the cover's spectrum, exactly as on an album.
    val windowInfo = LocalYoinWindowInfo.current
    val useBar = content != null &&
        !windowInfo.isCompactHeight &&
        (windowInfo.layoutMode == LayoutMode.Compact || windowInfo.layoutMode == LayoutMode.Tabletop)
    val spectrumSource = rememberAlbumSpectrumSource(
        model = content?.coverArtUrl?.takeIf { useBar },
        fallback = listOf(headerScheme.primary, headerScheme.secondary, headerScheme.tertiary),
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
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val reduced = LocalMotionProfile.current == MotionProfile.AdaptiveReduced
    val inColumn = LocalDetailHostMode.current == DetailHostMode.Pane
    val surface = MaterialTheme.colorScheme.surface
    var headerHeight by remember { mutableIntStateOf(0) }
    // The header's title row, for the stamp: below the status bar and the
    // header's top padding, above its bottom padding.
    val titleRowTopPx = WindowInsets.topBars.getTop(density) +
        with(density) { PlaylistHeaderTopPadding.toPx() }
    val titleRowBottomPx = with(density) { PlaylistHeaderBottomPadding.toPx() }
    // The header has no ⋮ (its actions are in the ▾ menu): header, stamp and
    // title room are the Album's, and the title gives up its room as the bar forms.
    val stampEndInsetPx = 0f
    val titleEndRoom = AlbumBarStampSize + AlbumBarTitleGap

    ProvideYoinMotionRole(role = YoinMotionRole.Expressive) {
        // In-window predictive back (AOSP cross-activity math): the whole page
        // — background included — collapses as one card over the LIVE window
        // beneath (the Activity turns translucent for the gesture); the bar is a
        // sibling on top and never transforms. The pulled-up track list is
        // in-page state, not a back stop.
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
        val currentOnBackClick by rememberUpdatedState(onBackClick)
        LaunchedEffect(leavePageRequests) {
            leavePageRequests?.collect { currentOnBackClick() }
        }
        val enterIntro = rememberDetailEnterIntro(
            barHandoff = enterBarHandoff && bridgeBackToShell,
            visualReady = uiState !is PlaylistDetailUiState.Loading,
            back = backCollapse,
        )
        Box(
            modifier = modifier.then(
                rememberDetailMotionFrameRateModifier(backCollapse, enterIntro),
            ),
        ) {
            if (enterIntro.pageVisible) {
                DetailEnterPageMountEffect(enterIntro)
                ExpressivePageBackground(
                    accentColor = accentColor,
                    modifier = Modifier
                        .fillMaxSize()
                        .detailBackCollapseTransform(backCollapse)
                        .detailEnterIntroTransform(enterIntro),
                ) {
                    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                        val widthPx = constraints.maxWidth.toFloat()
                        val heightPx = constraints.maxHeight.toFloat()
                        // Read lazily (layout / draw): the header measures in the same
                        // pass, before the flying cover, so the cover never misses a frame.
                        val geometryState = remember(
                            useBar,
                            widthPx,
                            heightPx,
                            titleRowTopPx,
                            titleRowBottomPx,
                            stampEndInsetPx,
                            rtl,
                            density,
                            inColumn,
                        ) {
                            derivedStateOf {
                                if (!useBar || headerHeight == 0) {
                                    null
                                } else {
                                    albumBarGeometry(
                                        layout = AlbumBarLayout.Compact,
                                        width = widthPx,
                                        height = heightPx,
                                        headerHeight = headerHeight.toFloat(),
                                        titleRowTop = titleRowTopPx,
                                        titleRowHeight = headerHeight - titleRowTopPx - titleRowBottomPx,
                                        startInset = 0f,
                                        endInset = stampEndInsetPx,
                                        rtl = rtl,
                                        density = density,
                                        pageEdgesAreScreenEdges = !inColumn,
                                    )
                                }
                            }
                        }
                        val geometry: () -> AlbumBarGeometry? = { geometryState.value }
                        val progress: () -> Float = { if (useBar) 1f - revealState.fraction else 0f }
                        val coverNow: () -> Rect = { geometry()?.cover ?: Rect.Zero }
                        val noPageShift: () -> Float = { 0f }
                        val docked by remember(useBar) {
                            derivedStateOf { useBar && progress() > AlbumBarDockedThreshold }
                        }
                        AlbumBarStatusBarEffect(
                            enabled = useBar && !inColumn && !nowPlayingOpen,
                            docked = { docked },
                            darkTheme = isSystemInDarkTheme(),
                        )

                        if (useBar && content != null) {
                            AlbumSpectrumLayer(
                                geometry = geometry,
                                source = spectrumSource,
                                previous = previousSpectrum,
                                swap = { spectrumSwap.value },
                                // Unused: no butterfly on this page (the sleeves stand there).
                                blockA = titleColor,
                                blockB = titleColor,
                                surface = surface,
                                reduced = reduced,
                                rtl = rtl,
                                progress = progress,
                                coverNow = coverNow,
                                pageShift = noPageShift,
                                butterfly = false,
                            )
                            // The playlist's own albums fanned behind the cover
                            // (PlaylistSleeves.kt): whole, never clipped, and on the
                            // pull-up they break up into dots where they rest.
                            // Above the spectrum, below the cover.
                            val sleeveClearancePx = with(density) { PlaylistSleeveEdgeClearance.toPx() }
                            val heroCornerPx = with(density) { PlaylistHeroCorner.toPx() }
                            val heroRisePx = with(density) { PlaylistHeroRise.toPx() }
                            PlaylistSleeves(
                                covers = content.sleeveCoverUrls,
                                reveal = sleeveReveal,
                                restingSide = { geometry()?.cover?.width ?: 0f },
                                // They stay where the cover rests and break up into
                                // dots as it flies to the stamp (owner 2026-11-06).
                                cover = coverNow,
                                corner = { heroCornerPx },
                                // The tighter of the cover's two sides to the page edges.
                                spread = {
                                    val rest = geometry()?.cover
                                    if (rest == null) {
                                        0f
                                    } else {
                                        val room = minOf(rest.left, widthPx - rest.right) - sleeveClearancePx
                                        playlistSleeveSpread(rest.width, room)
                                    }
                                },
                                leaving = { smoothStep(0f, PlaylistSleeveLeaveEnd, progress()) },
                                // Reduced motion: no dots, they fade out with the cover.
                                fade = { if (reduced) (1f - 2f * progress()).coerceIn(0f, 1f) else 1f },
                                reduced = reduced,
                                // The cover lands on its staged beat (risen, grown in):
                                // its ring follows what is actually on screen, and goes
                                // as soon as the cover starts to leave.
                                coverRing = {
                                    stagedBeatRect(coverNow(), stagedReveal.hero, heroRisePx, PlaylistHeroScaleFrom)
                                },
                                coverAlpha = { stagedReveal.hero * (1f - smoothStep(0f, 0.2f, progress())) },
                                modifier = Modifier.fillMaxSize(),
                            )
                            // Below the header and body on purpose: the artwork's
                            // Surface swallows touches, so the page above must get the
                            // pull-up drag first. The stamp still takes taps — nothing
                            // in the header is touchable at its spot.
                            val showCoverLabel = stringResource(R.string.detail_album_cd_show_cover)
                            AlbumFlyingCover(
                                geometry = geometry,
                                progress = progress,
                                coverNow = coverNow,
                                pageShift = noPageShift,
                                // Hero → Thumb (YoinArtworkShapes), as arcs while they move.
                                restingCorner = PlaylistHeroCorner,
                                stampCorner = PlaylistStampCorner,
                                modifier = Modifier.fillMaxSize(),
                                reduced = reduced,
                            ) {
                                PlaylistCover(
                                    content = content,
                                    parts = parts,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .pagePieceFace()
                                        .stagedBeat(
                                            progress = { stagedReveal.hero },
                                            rise = PlaylistHeroRise,
                                            scaleFrom = PlaylistHeroScaleFrom,
                                        )
                                        // Only the stamp is a button; the resting cover is just a picture.
                                        .then(
                                            if (docked) {
                                                Modifier.handPointer().clickable(
                                                    role = Role.Button,
                                                    onClickLabel = showCoverLabel,
                                                ) { expanded = false }
                                            } else {
                                                Modifier
                                            },
                                        ),
                                    shape = RectangleShape,
                                    requestSizePx = 640,
                                )
                            }
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .detailChromeBand(),
                        ) {
                            val textProgress: () -> Float = { if (useBar) albumBarTextProgress(progress()) else 0f }
                            val titleEndProgress: () -> Float = { if (useBar) smoothStep(0f, 1f, progress()) else 0f }
                            // The title rises into the bar as it forms (Album parity).
                            val titleLift: () -> Float = { if (useBar) albumBarTitleLift(progress()) else 0f }
                            // The bar's rect in the header's own coordinates (portrait
                            // only, so the header spans the page).
                            val barInHeader: () -> Rect = { Rect(0f, 0f, widthPx, headerHeight.toFloat()) }
                            Box {
                                // The header persists across Loading/Error/Content (it
                                // carries the back affordance); only the body crossfades.
                                PlaylistTopHeader(
                                    playlistName = content?.playlistName.orEmpty(),
                                    owner = content?.owner,
                                    kind = kind,
                                    titleColor = titleColor,
                                    onBackClick = onBackClick,
                                    titleEndRoom = if (useBar) titleEndRoom else 0.dp,
                                    titleEndProgress = titleEndProgress,
                                    lift = titleLift,
                                    modifier = Modifier
                                        .onSizeChanged { headerHeight = it.height }
                                        .albumBarHeaderFade(textProgress, barInHeader),
                                )
                                if (useBar) {
                                    // White twin over the bar (visual only — touches fall
                                    // through to the header below).
                                    val showTwin by remember(useBar) { derivedStateOf { textProgress() > 0f } }
                                    if (showTwin) {
                                        PlaylistBarHeaderTwin(
                                            playlistName = content?.playlistName.orEmpty(),
                                            owner = content?.owner,
                                            kind = kind,
                                            titleEndRoom = titleEndRoom,
                                            titleEndProgress = titleEndProgress,
                                            lift = titleLift,
                                            modifier = Modifier
                                                .graphicsLayer { alpha = textProgress() }
                                                .drawWithContent {
                                                    val r = barInHeader()
                                                    clipRect(r.left, r.top, r.right, r.bottom) {
                                                        this@drawWithContent.drawContent()
                                                    }
                                                },
                                        )
                                    }
                                }
                            }
                            AnimatedContent(
                                targetState = uiState,
                                transitionSpec = {
                                    YoinMotion.fadeIn(role = YoinMotionRole.Standard) togetherWith
                                        YoinMotion.fadeOut(role = YoinMotionRole.Standard)
                                },
                                // Keyed on the state class: Content→Content refreshes
                                // (rename, remove-track) update in place, no re-fade.
                                contentKey = { it::class },
                                label = "playlistDetailState",
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f),
                            ) { state ->
                                if (state is PlaylistDetailUiState.Content) {
                                    DetailPerfVisibleEffect(parts?.perfKind ?: "playlist", state.playlistId)
                                }
                                when (state) {
                                    is PlaylistDetailUiState.Loading -> {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .navigationBarsPadding(),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            DetailLoadingIndicator(enterIntro)
                                        }
                                    }

                                    // No onBack: the persistent header above already
                                    // carries the back affordance on this page.
                                    is PlaylistDetailUiState.Error ->
                                        DetailErrorState(
                                            message = state.message.asString(),
                                            onRetry = onRetry,
                                            diagnostics = state.diagnostics,
                                        )

                                    is PlaylistDetailUiState.Content ->
                                        PlaylistDetailContent(
                                            content = state,
                                            sleeveReveal = sleeveReveal,
                                            rowMarks = PlaylistRowMarks(
                                                notedSongIds,
                                                accent = rowAccent,
                                                onLongClick = onSongLongClick,
                                            ),
                                            onSongClick = onSongClick,
                                            revealState = revealState,
                                            expanded = expanded,
                                            onExpandedCommit = { expanded = it },
                                            stagedReveal = stagedReveal,
                                            parts = parts,
                                        )
                                }
                            }
                        }
                    }
                }
            }

            // Persistent bottom bar — rendered in ALL states (the bar never
            // waits for page data; the shell's morph is already playing when
            // this window fades in). Play rides the cover-seeded primary; on an
            // empty playlist it simply no-ops.
            DetailBottomBar(
                riseAfter = { enterIntro.slideReleased },
                playContainer = headerScheme.primary,
                playContent = headerScheme.onPrimary,
                onPlay = onPlayAllClick,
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
                promotable = parts?.promotable ?: listOf(
                    BarExtraAction(
                        icon = YoinSymbols.Share,
                        label = stringResource(R.string.detail_playlist_share),
                        onClick = onShare,
                    ),
                ),
                // The page's own actions, after Shuffle play (owner 2026-12-07: no ⋮ in the header).
                menuItems = { dismissMenu ->
                    if (parts != null) {
                        parts.menuRows(this, dismissMenu)
                    } else if (content != null) {
                        PlaylistMenuRows(
                            canWrite = content.canWrite,
                            offline = offline,
                            onBackUp = onBackUp,
                            backingUp = backingUp,
                            state = menuState,
                            dismissMenu = dismissMenu,
                            onAddToBlend = onAddToBlend,
                        )
                    }
                },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }

    if (menuState.renaming && content != null) {
        RenamePlaylistDialog(
            initialName = content.playlistName,
            onDismiss = { menuState.renaming = false },
            onConfirm = { newName ->
                menuState.renaming = false
                onRename(newName)
            },
        )
    }

    if (menuState.confirmingDelete && content != null) {
        val haptics = rememberYoinHaptics()
        AlertDialog(
            onDismissRequest = { menuState.confirmingDelete = false },
            title = { Text(stringResource(R.string.detail_playlist_delete_title)) },
            text = {
                // Spotify implements delete as unfollow-own, but the user-
                // visible effect is the same: the playlist disappears. The
                // message stays product-neutral.
                Text(stringResource(R.string.detail_playlist_delete_body, content.playlistName))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        haptics.performReject()
                        menuState.confirmingDelete = false
                        onDelete()
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                    modifier = Modifier.handPointer(),
                ) { Text(stringResource(R.string.detail_playlist_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { menuState.confirmingDelete = false }, modifier = Modifier.handPointer()) {
                    Text(stringResource(R.string.detail_playlist_cancel_delete))
                }
            },
        )
    }
}

/**
 * The Album page's compact header, in playlist terms: back, title, owner, and
 * Playlist. No ⋮: Download, Cloud backup, Rename and Delete are in the Play
 * split's ▾ menu ([PlaylistMenuRows]), as an album's page actions are.
 */
@Composable
private fun PlaylistTopHeader(
    playlistName: String,
    owner: String?,
    kind: String,
    titleColor: Color,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
    // The bar's stamp: the title gives up this much room at its end as the bar forms.
    titleEndRoom: Dp = 0.dp,
    titleEndProgress: () -> Float = { 0f },
    // 0…1: the title cluster rising into the bar as it forms (albumBarTitleLift).
    lift: () -> Float = { 0f },
    // The bar's white twin: drawn only, never touched (the real header sits below it).
    visualOnly: Boolean = false,
) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Row(
        modifier = modifier
            .fillMaxWidth()
            .topBarsPadding()
            .padding(
                start = 8.dp,
                end = 16.dp,
                top = PlaylistHeaderTopPadding,
                bottom = PlaylistHeaderBottomPadding,
            )
            // Inside the caller's bar clip: the stamp is placed off the resting
            // row and lifted by the same amount.
            .albumBarHeaderLift(lift),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (visualOnly) {
            DetailBackButtonFace(
                containerColor = Color.White.copy(alpha = 0.18f),
                contentColor = Color.White,
            )
        } else {
            DetailBackButton(onClick = onBackClick)
        }
        // Air between the button's touch halo and the title cluster (Album parity).
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f).albumBarTitleSettle(lift, rtl)) {
            // A long name scrolls rather than ending in "…" (YOI-71); the white twin resizes with
            // the header, so the two scroll in step.
            MarqueeText(
                text = playlistName,
                style = MaterialTheme.typography.headlineSmall,
                color = titleColor,
                running = LocalMotionProfile.current != MotionProfile.AdaptiveReduced,
            )
            DetailMetaLine(
                groups = buildList {
                    owner?.takeIf { it.isNotBlank() }?.let { add(MetaGroup.Plain(it)) }
                    add(MetaGroup.Kind(kind, accent = true))
                },
                style = MaterialTheme.typography.bodyMedium,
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
}

/**
 * The header in white, for over the spectrum bar (the Album's
 * AlbumBarHeaderTwin). Same layout as the real header, so the caller clips it
 * to the bar and fades it in on top; it has no touch targets and no semantics.
 */
@Composable
private fun PlaylistBarHeaderTwin(
    playlistName: String,
    owner: String?,
    kind: String,
    titleEndRoom: Dp,
    titleEndProgress: () -> Float,
    modifier: Modifier = Modifier,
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
        PlaylistTopHeader(
            playlistName = playlistName,
            owner = owner,
            kind = kind,
            titleColor = onBar,
            onBackClick = {},
            titleEndRoom = titleEndRoom,
            titleEndProgress = titleEndProgress,
            lift = lift,
            visualOnly = true,
            modifier = modifier.clearAndSetSemantics {},
        )
    }
}

/** The page's cover on every layout: flat, no shadow or border, like the Album's. A page of its own [parts] draws its own. */
@Composable
private fun PlaylistCover(
    content: PlaylistDetailUiState.Content,
    parts: PlaylistPageParts?,
    shape: Shape,
    requestSizePx: Int,
    modifier: Modifier = Modifier,
) {
    if (parts != null) {
        parts.cover(modifier, shape, requestSizePx)
        return
    }
    ExpressiveMediaArtwork(
        model = content.coverArtUrl,
        contentDescription = content.playlistName,
        modifier = modifier,
        shape = shape,
        fallbackIcon = YoinSymbols.Playlist,
        fallbackName = content.playlistName,
        border = null,
        shadowElevation = 0.dp,
        tonalElevation = 3.dp,
        requestSizePx = requestSizePx,
    )
}

private val PlaylistHeaderTopPadding = 4.dp
private val PlaylistHeaderBottomPadding = 6.dp

// The hero cover's corner (YoinArtworkShapes.Hero) and the stamp's (Thumb); the
// sleeves behind the cover always match the cover's.
private val PlaylistHeroCorner = 8.dp
private val PlaylistStampCorner = 4.dp

// The Compact cover's staged beat: it rises this far and grows from this scale.
private val PlaylistHeroRise = 20.dp
private const val PlaylistHeroScaleFrom = 0.94f


/** Names a playlist anew, or a Blend ([title] says which). */
@Composable
internal fun RenamePlaylistDialog(
    initialName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
    title: String = stringResource(R.string.detail_playlist_rename_title),
) {
    var name by remember { mutableStateOf(initialName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.detail_playlist_name)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name.trim()) },
                enabled = name.trim().isNotEmpty() && name.trim() != initialName,
                modifier = Modifier.handPointer(enabled = name.trim().isNotEmpty() && name.trim() != initialName),
            ) { Text(stringResource(R.string.detail_playlist_rename_confirm)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.handPointer()) { Text(stringResource(R.string.detail_playlist_cancel_rename)) }
        },
    )
}

/**
 * Compact: the Album page's two-state pull-up — hero (cover on its album
 * sleeves, meta, flowing titles) ⇄ track list, the cover docking to a straight
 * full-bleed band (or a capsule for short playlists). >= Medium (Tabletop
 * stays Compact): one plain scrolling list with a hero row on top, like the
 * Album's Medium overview.
 */
@Composable
private fun PlaylistDetailContent(
    content: PlaylistDetailUiState.Content,
    sleeveReveal: PlaylistSleeveReveal,
    rowMarks: PlaylistRowMarks,
    onSongClick: (songId: String) -> Unit,
    revealState: RevealState,
    expanded: Boolean,
    onExpandedCommit: (Boolean) -> Unit,
    stagedReveal: StagedReveal,
    parts: PlaylistPageParts?,
) {
    // Same breakpoints as the Album (断点交接 §5): height first — a landscape
    // handset turns the hero sideways and keeps the pull-up — then width.
    val windowInfo = LocalYoinWindowInfo.current
    val layoutMode = windowInfo.layoutMode
    when {
        windowInfo.isCompactHeight -> PlaylistPullUpOverview(
            content = content,
            sleeveReveal = sleeveReveal,
            rowMarks = rowMarks,
            onSongClick = onSongClick,
            revealState = revealState,
            expanded = expanded,
            onExpandedCommit = onExpandedCommit,
            stagedReveal = stagedReveal,
            landscape = true,
            parts = parts,
        )
        layoutMode == LayoutMode.Wide -> PlaylistWideOverview(
            content = content,
            sleeveReveal = sleeveReveal,
            rowMarks = rowMarks,
            onSongClick = onSongClick,
            parts = parts,
        )
        layoutMode != LayoutMode.Compact && layoutMode != LayoutMode.Tabletop ->
            PlaylistMediumOverview(
                content = content,
                sleeveReveal = sleeveReveal,
                rowMarks = rowMarks,
                onSongClick = onSongClick,
                parts = parts,
            )
        else -> PlaylistPullUpOverview(
            content = content,
            sleeveReveal = sleeveReveal,
            rowMarks = rowMarks,
            onSongClick = onSongClick,
            revealState = revealState,
            expanded = expanded,
            onExpandedCommit = onExpandedCommit,
            stagedReveal = stagedReveal,
            parts = parts,
        )
    }
}

// Wide full window: the Album's identity column (cover 360 on its album
// sleeves, Length | Owner) beside the full list (max 800).
@Composable
private fun PlaylistWideOverview(
    content: PlaylistDetailUiState.Content,
    sleeveReveal: PlaylistSleeveReveal,
    rowMarks: PlaylistRowMarks,
    onSongClick: (songId: String) -> Unit,
    parts: PlaylistPageParts?,
) {
    val listState = parts?.listState ?: rememberLazyListState()
    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(end = 24.dp),
    ) {
        Column(
            modifier = Modifier
                // The 40dp start margin and the 40dp gutter to the list sit
                // inside the scroll column: a vertical scroll clips its sides,
                // and the sleeves fan out past the cover into that room.
                .width(PlaylistWideIdentityWidth + PlaylistWideMargin * 2)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState())
                .padding(
                    start = PlaylistWideMargin,
                    end = PlaylistWideMargin,
                    top = 24.dp,
                    bottom = 120.dp,
                ),
        ) {
            Box(
                modifier = Modifier.size(PlaylistWideCoverSide + PlaylistWideCoverInset * 2),
                contentAlignment = Alignment.Center,
            ) {
                PlaylistCoverSleeves(
                    covers = content.sleeveCoverUrls,
                    reveal = sleeveReveal,
                    coverSide = PlaylistWideCoverSide,
                    sideRoom = PlaylistWideCoverInset + PlaylistWideMargin,
                    corner = PlaylistHeroCorner,
                    modifier = Modifier.size(PlaylistWideCoverSide),
                )
                PlaylistCover(
                    content = content,
                    parts = parts,
                    modifier = Modifier.size(PlaylistWideCoverSide).pagePieceFace(),
                    shape = YoinArtworkShapes.Hero,
                    requestSizePx = 900,
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
            PlaylistHeroMeta(content = content, parts = parts, modifier = Modifier.width(PlaylistWideCoverSide))
        }
        PlaylistTrackList(
            content = content,
            listState = listState,
            rowMarks = rowMarks,
            onSongClick = onSongClick,
            modifier = Modifier
                .weight(1f)
                .widthIn(max = PlaylistWideListMaxWidth)
                .fillMaxHeight()
                .padding(top = 16.dp),
            emptyDoodle = true,
            parts = parts,
        )
    }
}

private val PlaylistWideIdentityWidth = 400.dp
private val PlaylistWideCoverSide = 360.dp

// The cover's inset in its 400dp box, and the room on either side of the
// identity column (window start margin; gutter to the list).
private val PlaylistWideCoverInset = 20.dp
private val PlaylistWideMargin = 40.dp
private val PlaylistWideListMaxWidth = 800.dp

@Composable
internal fun PlaylistPullUpOverview(
    content: PlaylistDetailUiState.Content,
    sleeveReveal: PlaylistSleeveReveal,
    rowMarks: PlaylistRowMarks,
    onSongClick: (songId: String) -> Unit,
    // The pull-up, hoisted to the screen (its spectrum bar follows it too).
    revealState: RevealState,
    expanded: Boolean,
    onExpandedCommit: (Boolean) -> Unit,
    stagedReveal: StagedReveal,
    // Landscape handset (PlaylistLandscape): the hero turned sideways — cover
    // on its album sleeves at the left, Length | Owner and the flowing titles on
    // the right — over the SAME pull-up into the list.
    landscape: Boolean = false,
    parts: PlaylistPageParts? = null,
) {
    val density = LocalDensity.current
    val listState = parts?.listState ?: rememberLazyListState()
    val travelPx = remember { mutableFloatStateOf(1f) }
    val gestures = rememberDetailPullUpGestures(
        revealState = revealState,
        listState = listState,
        travelPx = travelPx,
        onExpandedCommit = onExpandedCommit,
    )

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        travelPx.floatValue = with(density) { maxHeight.toPx() } * DetailPullUpTravelFraction
        val maxW = maxWidth
        // Never read in composition: a pull-up frame places and draws the page, it doesn't recompose it.
        val expandNow: () -> Float = remember(revealState) { { 1f - revealState.fraction } }
        if (landscape) {
            PlaylistLandscapeLayers(
                content = content,
                sleeveReveal = sleeveReveal,
                expandNow = expandNow,
                expanded = expanded,
                coverSide = minOf(PlaylistLandscapeCoverSide, maxHeight - 36.dp),
                gestures = gestures,
                listState = listState,
                rowMarks = rowMarks,
                onSongClick = onSongClick,
                parts = parts,
            )
            return@BoxWithConstraints
        }

        // Pane-relative: the Album hero's cover footprint (0.74 × width, ≤ 300dp).
        val heroCoverSide = minOf(maxW * 0.74f, 300.dp)
        val shown = rememberPlaylistPullUpShown(expandNow)
        PlaylistPullUpLayers(
            // The hero slot: the cover's square plus its band. The cover and its
            // sleeves are drawn by the screen's bar layer behind this page
            // (AlbumFlyingCover, as on the Album); here the slot only makes room for
            // them, and closes as the cover flies into the bar, so the list docks
            // straight under the header.
            restingSlot = heroCoverSide + PlaylistHeroBand,
            expand = expandNow,
            modifier = Modifier
                .fillMaxSize()
                .then(gestures.heroDrag(enabled = !expanded)),
            list = {
                if (shown.list.value) {
                    PlaylistTrackList(
                        content = content,
                        listState = listState,
                        rowMarks = rowMarks,
                        onSongClick = onSongClick,
                        modifier = Modifier
                            .fillMaxSize()
                            .pullUpListLayer(expandNow)
                            .nestedScroll(gestures.listConnection),
                        parts = parts,
                        footer = {
                            // The hero's meta block again at the end of the
                            // list (the Album's "liner notes"), fading in only
                            // over the last 40% of the reshape so it never
                            // doubles the hero's fading copy mid-drag.
                            PlaylistHeroMeta(
                                content = content,
                                parts = parts,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 8.dp, end = 8.dp, top = 28.dp)
                                    .playlistLinerNotesFade(expandNow),
                            )
                        },
                    )
                }
            },
            hero = {
                if (shown.hero.value) {
                    PlaylistHeroDetails(
                        content = content,
                        contentWidth = heroCoverSide,
                        // Stop interacting with the fading-out hero once the
                        // list is the dominant layer, so its (still-composed,
                        // alpha≈0) title links can't intercept taps over the list.
                        interactive = shown.heroInteractive.value,
                        onSongClick = onSongClick,
                        parts = parts,
                        modifier = Modifier
                            .fillMaxSize()
                            .pullUpHeroLayer(expand = expandNow)
                            .stagedBeat(
                                progress = { stagedReveal.meta },
                                rise = 14.dp,
                            ),
                    )
                }
            },
        )
    }
}

/** What the pull-up has on the page, each flipping once on the way: read by the layer it concerns. */
private class PlaylistPullUpShown(expand: () -> Float) {
    val list = derivedStateOf { expand() > 0.001f }
    val hero = derivedStateOf { expand() < 0.999f }
    val heroInteractive = derivedStateOf { expand() < 0.5f }
}

@Composable
private fun rememberPlaylistPullUpShown(expand: () -> Float): PlaylistPullUpShown =
    remember(expand) { PlaylistPullUpShown(expand) }

/** The liner notes come in over the last 40% of the pull-up: never beside the hero's own copy. Draw only. */
private fun Modifier.playlistLinerNotesFade(expand: () -> Float): Modifier = graphicsLayer {
    alpha = ((expand() - 0.6f) / 0.4f).coerceIn(0f, 1f)
}

/**
 * The track list and the hero under the cover's slot: [restingSlot] tall with the
 * hero ([expand] 0), closed with the list (1). Both are measured once, at the
 * page's full height, and only placed as the slot closes: laid out at the height
 * left over, the list measured its rows again on every frame. What hangs below
 * the page meanwhile lies past its edge; the hero runs down there too, so its
 * flowing titles never show their layer's lower edge as they come up.
 */
@Composable
internal fun PlaylistPullUpLayers(
    restingSlot: Dp,
    expand: () -> Float,
    modifier: Modifier = Modifier,
    list: @Composable () -> Unit,
    hero: @Composable () -> Unit,
) {
    Layout(contents = listOf(list, hero), modifier = modifier) { (lists, heroes), constraints ->
        val margin = 16.dp.roundToPx()
        val width = constraints.maxWidth
        val layer = Constraints.fixed((width - margin * 2).coerceAtLeast(0), constraints.maxHeight)
        val listLayers = lists.map { it.measure(layer) }
        val heroLayers = heroes.map { it.measure(layer) }
        val slot = restingSlot.roundToPx()
        layout(width, constraints.maxHeight) {
            val y = lerp(slot, 0, expand().coerceIn(0f, 1f))
            listLayers.forEach { it.placeRelative(margin, y) }
            heroLayers.forEach { it.placeRelative(margin, y) }
        }
    }
}

// Room the hero band adds around the cover (albumHeroBandPx's 56dp): the
// sleeves hang at most ~0.07 × the side below the cover, well inside it.
private val PlaylistHeroBand = 56.dp

/** The empty playlist's cassette: a little smaller than a page's doodle, it sits under the hero. */
private val PlaylistDoodleSize = DpSize(160.dp, 160.dp * (DoodleViewBoxHeight / DoodleViewBoxWidth))

private val PlaylistLandscapeCoverSide = 256.dp

// The landscape cover's start margin and its gutter to the meta: the sleeves
// fan out into whichever is tighter.
private val PlaylistLandscapeCoverStart = 44.dp
private val PlaylistLandscapeGutter = 40.dp

@Composable
private fun PlaylistLandscapeLayers(
    content: PlaylistDetailUiState.Content,
    sleeveReveal: PlaylistSleeveReveal,
    // The pull-up, read while drawing only.
    expandNow: () -> Float,
    expanded: Boolean,
    coverSide: Dp,
    gestures: DetailPullUpGestures,
    listState: LazyListState,
    rowMarks: PlaylistRowMarks,
    onSongClick: (songId: String) -> Unit,
    parts: PlaylistPageParts?,
) {
    val shown = rememberPlaylistPullUpShown(expandNow)
    Box(modifier = Modifier.fillMaxSize()) {
        if (shown.list.value) {
            PlaylistTrackList(
                content = content,
                listState = listState,
                rowMarks = rowMarks,
                onSongClick = onSongClick,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp)
                    .pullUpListLayer(expandNow)
                    .nestedScroll(gestures.listConnection),
                parts = parts,
                footer = {
                    PlaylistHeroMeta(
                        content = content,
                        parts = parts,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 8.dp, end = 8.dp, top = 28.dp)
                            .playlistLinerNotesFade(expandNow),
                    )
                },
            )
        }
        if (shown.hero.value) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .then(gestures.heroDrag(enabled = !expanded))
                    .pullUpHeroLayer(expand = expandNow)
                    .padding(start = PlaylistLandscapeCoverStart, top = 24.dp, end = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(PlaylistLandscapeGutter),
            ) {
                Box(
                    modifier = Modifier.size(coverSide),
                    contentAlignment = Alignment.Center,
                ) {
                    // Whole sleeves around the cover, fanned no wider than the
                    // start margin and the gutter to the meta allow; the pull-up
                    // breaks them up into dots as the hero fades.
                    PlaylistCoverSleeves(
                        covers = content.sleeveCoverUrls,
                        reveal = sleeveReveal,
                        coverSide = coverSide,
                        sideRoom = minOf(PlaylistLandscapeCoverStart, PlaylistLandscapeGutter),
                        corner = PlaylistHeroCorner,
                        leaving = { smoothStep(0f, PlaylistSleeveLeaveEnd, expandNow()) },
                        modifier = Modifier.fillMaxSize(),
                    )
                    PlaylistCover(
                        content = content,
                        parts = parts,
                        modifier = Modifier.fillMaxSize().pagePieceFace(),
                        shape = YoinArtworkShapes.Hero,
                        requestSizePx = 640,
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    PlaylistHeroMeta(content = content, parts = parts, modifier = Modifier.widthIn(max = 300.dp))
                    Spacer(modifier = Modifier.height(20.dp))
                    if (content.songs.isNotEmpty()) {
                        Text(
                            text = buildPlaylistTrackTitles(
                                songs = content.songs,
                                onSongClick = if (shown.heroInteractive.value) onSongClick else null,
                            ),
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            overflow = TextOverflow.Visible,
                            modifier = Modifier
                                .fillMaxWidth()
                                .wrapContentHeight(align = Alignment.Top, unbounded = true),
                        )
                    } else if (parts != null) {
                        parts.empty(this, Alignment.Start)
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaylistHeroDetails(
    content: PlaylistDetailUiState.Content,
    contentWidth: Dp,
    interactive: Boolean,
    onSongClick: (String) -> Unit,
    modifier: Modifier = Modifier,
    parts: PlaylistPageParts? = null,
) {
    Column(
        modifier = modifier.padding(top = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        PlaylistHeroMeta(content = content, parts = parts, modifier = Modifier.width(contentWidth))
        Spacer(modifier = Modifier.height(28.dp))
        if (content.songs.isNotEmpty()) {
            // Flowing track titles — each title is its own clickable link that
            // plays just that song. Not clipped: it flows down behind the
            // toolbar and past the bottom safe area (Album parity); pull up for
            // the full list. Only the first PlaylistHeroTitleCap titles are laid
            // out, more than ever reach the bottom edge.
            Text(
                text = buildPlaylistTrackTitles(
                    songs = content.songs,
                    onSongClick = if (interactive) onSongClick else null,
                ),
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface,
                overflow = TextOverflow.Visible,
                modifier = Modifier
                    .fillMaxWidth()
                    .wrapContentHeight(align = Alignment.Top, unbounded = true),
            )
        } else {
            // Quiet empty state: the blank cassette over the line. The
            // always-armed bottom bar stays; Play just no-ops here.
            if (!content.tracksUnavailable) {
                EmptyStateDoodle(EmptyDoodle.EmptyPlaylist, Modifier.size(PlaylistDoodleSize))
                Spacer(modifier = Modifier.height(12.dp))
            }
            if (parts != null) {
                parts.empty(this, Alignment.CenterHorizontally)
            } else {
                Text(
                    text = stringResource(
                        if (content.tracksUnavailable) {
                            R.string.detail_playlist_tracks_unavailable
                        } else {
                            R.string.detail_playlist_empty_hero
                        },
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
internal fun PlaylistTrackList(
    content: PlaylistDetailUiState.Content,
    listState: LazyListState,
    rowMarks: PlaylistRowMarks,
    onSongClick: (songId: String) -> Unit,
    modifier: Modifier = Modifier,
    // >= Medium overview only: a leading hero item that scrolls away with the list.
    header: (@Composable () -> Unit)? = null,
    // Compact pulled-up state only: the trailing liner-notes item.
    footer: (@Composable () -> Unit)? = null,
    // Medium and Wide: the empty line gets the blank cassette over it (Compact's hero carries it).
    emptyDoodle: Boolean = false,
    parts: PlaylistPageParts? = null,
) {
    if (parts == null) {
        PlaylistTrackRows(content, listState, rowMarks, onSongClick, modifier, header, footer, emptyDoodle)
    } else {
        Column(modifier = modifier) {
            parts.listTop()
            PlaylistTrackRows(
                content = content,
                listState = listState,
                rowMarks = rowMarks,
                onSongClick = onSongClick,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                header = header,
                footer = footer,
                emptyDoodle = emptyDoodle,
                parts = parts,
            )
        }
    }
}

@Composable
private fun PlaylistTrackRows(
    content: PlaylistDetailUiState.Content,
    listState: LazyListState,
    rowMarks: PlaylistRowMarks,
    onSongClick: (songId: String) -> Unit,
    modifier: Modifier,
    header: (@Composable () -> Unit)?,
    footer: (@Composable () -> Unit)?,
    emptyDoodle: Boolean,
    parts: PlaylistPageParts? = null,
) {
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    LazyColumn(
        state = listState,
        // The seam is the list's top edge (the docked band's lower edge in the
        // Compact pull-up): rows break into the halftone instead of being cut.
        // At the bottom the bar's halftone field takes the thumbnails.
        modifier = modifier.seamDissolveViewport(
            background = expressivePageSeamBackground(),
            remainingPx = { listState.seamRemainingPx() },
        ) { listState.seamScrolledPx() },
        contentPadding = PaddingValues(top = 4.dp, bottom = 112.dp + navBottom),
    ) {
        if (header != null) {
            item(key = "playlist-medium-hero") { header() }
        }
        // The count and the empty line trade places on a fade when the last
        // song is removed (or one comes back).
        if (content.songs.isNotEmpty()) {
            item(key = "playlist-count") {
                AlbumTrackCountLabel(
                    count = content.songCount ?: content.songs.size,
                    totalDurationSeconds = content.totalDuration,
                    modifier = Modifier
                        .animateItem(
                            fadeInSpec = YoinMotion.effectsSpring(),
                            placementSpec = null,
                            fadeOutSpec = YoinMotion.effectsSpring(),
                        )
                        .padding(start = 8.dp, top = 2.dp, bottom = 10.dp)
                        .seamFade(),
                )
            }
        } else {
            item(key = "playlist-empty") {
                Column(
                    modifier = Modifier
                        .animateItem(
                            fadeInSpec = YoinMotion.effectsSpring(),
                            placementSpec = null,
                            fadeOutSpec = YoinMotion.effectsSpring(),
                        )
                        .padding(start = 8.dp, top = 8.dp),
                ) {
                    if (emptyDoodle && !content.tracksUnavailable) {
                        EmptyStateDoodle(EmptyDoodle.EmptyPlaylist, Modifier.size(PlaylistDoodleSize))
                        Spacer(modifier = Modifier.height(12.dp))
                    }
                    if (parts != null) {
                        parts.empty(this, Alignment.Start)
                    } else {
                        Text(
                            text = stringResource(
                                if (content.tracksUnavailable) {
                                    R.string.detail_playlist_tracks_unavailable
                                } else {
                                    R.string.detail_playlist_empty_list
                                },
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        parts?.rows?.invoke(this)
        // Keyed by the entry (a playlist may hold the same song twice), so a
        // row removed from the playlist fades out and the rows under it move up.
        items(
            items = if (parts == null) content.songs else emptyList(),
            key = { song -> song.rowKey },
        ) { song ->
            PlaylistTrackRow(
                song = song,
                hasNote = song.id in rowMarks.notedSongIds,
                accent = rowMarks.accent,
                onClick = { onSongClick(song.id) },
                onLongClick = rowMarks.onLongClick?.let { open -> { open(song) } },
                modifier = Modifier.animateItem(
                    fadeInSpec = YoinMotion.effectsSpring(),
                    placementSpec = YoinMotion.spatialSpring(),
                    fadeOutSpec = YoinMotion.effectsSpring(),
                ),
            )
        }
        if (footer != null) {
            item(key = "playlist-liner-notes") {
                // Moves up with the rows above it.
                Box(
                    modifier = Modifier
                        .animateItem(
                            fadeInSpec = null,
                            placementSpec = YoinMotion.spatialSpring(),
                            fadeOutSpec = null,
                        )
                        .seamFade(),
                ) { footer() }
            }
        }
    }
}

/** The playlist row's artist-and-album line, for tests. */
internal const val PlaylistTrackCreditTag = "playlist_track_credit"

@Composable
private fun PlaylistTrackCredit(artist: String, album: String) {
    val groups = buildList {
        if (artist.isNotBlank()) add(MetaGroup.Plain(artist))
        if (album.isNotBlank()) add(MetaGroup.Plain(album, muted = artist.isNotBlank()))
    }
    if (groups.isEmpty()) return
    // Artist and album share the row: each ellipsizes, neither drops the other (Galaxy S25 report).
    DetailMetaLine(
        groups = groups,
        style = MaterialTheme.typography.bodySmall,
        overflow = MetaOverflow.Share,
        modifier = Modifier.testTag(PlaylistTrackCreditTag),
    )
}

/**
 * What the rows mark beyond the song itself: the songs carrying a note (MediaId
 * strings, [PlaylistSong.id]'s form) and the page accent their note marker is
 * tinted with (the cover scheme's primary, as the album rows' accent). The
 * accent is read while drawing, so its colour spring never recomposes a row.
 */
@Immutable
internal data class PlaylistRowMarks(
    val notedSongIds: Set<String>,
    val accent: () -> Color,
    /** Opens the row's long-press sheet; null where the page has none. */
    val onLongClick: ((song: PlaylistSong) -> Unit)? = null,
)

/**
 * One playlist row: tracks come from different albums, so the row leads with
 * the album thumbnail (not a track number) and credits artist, then album. A
 * song with a note wears the album row's note marker after its title.
 */
@Composable
internal fun PlaylistTrackRow(
    song: PlaylistSong,
    hasNote: Boolean,
    accent: () -> Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
) {
    PlaylistRowFrame(
        coverUrl = song.coverArtUrl,
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier,
        title = {
            PlaylistRowTitle(song.title)
            if (song.isExplicit) {
                ExplicitBadge(
                    textStyle = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = ExplicitBadgeGap),
                )
            }
            // The album row's note marker (AlbumTrackRow).
            NoteMarker(
                visible = hasNote,
                description = stringResource(R.string.detail_album_cd_has_note),
                tint = { accent().copy(alpha = 0.8f) }
            )
        },
        credit = { PlaylistTrackCredit(artist = song.artist, album = song.album) },
        trailing = { song.duration?.let { PlaylistRowDuration(it) } },
    )
}

/** A playlist row's body, whatever it is about: a cover, a title line over a credit line, and what ends the row. */
@Composable
internal fun PlaylistRowFrame(
    coverUrl: String?,
    title: @Composable RowScope.() -> Unit,
    credit: @Composable () -> Unit,
    trailing: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    // Null leaves the row still: it is being moved, or is not to be opened.
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    fallbackIcon: ImageVector = YoinSymbols.MusicNote,
    // Draws the row's face down (a song that can't play); its touch area stays.
    faceModifier: Modifier = Modifier,
    coverModifier: Modifier = Modifier,
) {
    val haptics = rememberYoinHaptics()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(YoinContainerShapes.ListRow)
            .then(
                if (onClick == null) {
                    Modifier
                } else {
                    Modifier.handPointer().combinedClickable(
                        onClick = {
                            haptics.performClick()
                            onClick()
                        },
                        onLongClickLabel = onLongClickLabel,
                        onLongClick = onLongClick?.let { open ->
                            {
                                haptics.performLongPress()
                                open()
                            }
                        },
                    )
                },
            )
            .padding(horizontal = 8.dp, vertical = 8.dp)
            .then(faceModifier),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ExpressiveMediaArtwork(
            model = coverUrl,
            contentDescription = null,
            modifier = coverModifier
                .size(PlaylistRowCoverSide)
                .seamDissolve(),
            shape = YoinArtworkShapes.Thumb,
            fallbackIcon = fallbackIcon,
            border = null,
            shadowElevation = 0.dp,
            requestSizePx = 120,
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .seamFade(),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, content = title)
            credit()
        }
        trailing()
    }
}

internal val PlaylistRowCoverSide = 44.dp

@Composable
internal fun RowScope.PlaylistRowTitle(text: String, color: Color = MaterialTheme.colorScheme.onSurface) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        color = color,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f, fill = false),
    )
}

@Composable
internal fun PlaylistRowDuration(seconds: Int) {
    Text(
        text = formatTrackDuration(seconds),
        style = MaterialTheme.typography.labelLarge.withTabularFigures(),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.seamFade(),
    )
}

// >= Medium hero cover: a fixed side (no reshape to travel), like the Album's.
private val PlaylistMediumHeroCoverSide = 240.dp

// The room the >= Medium cover keeps on each side for its sleeves.
private val PlaylistMediumSleeveRoom = 40.dp

@Composable
private fun PlaylistMediumOverview(
    content: PlaylistDetailUiState.Content,
    sleeveReveal: PlaylistSleeveReveal,
    rowMarks: PlaylistRowMarks,
    onSongClick: (songId: String) -> Unit,
    parts: PlaylistPageParts?,
) {
    val listState = parts?.listState ?: rememberLazyListState()
    // Room beside the cover for its sleeves: the list clips its sides, so the
    // cover steps in from the list's start and away from the meta. Only with
    // sleeves; a refresh that adds or drops them moves the cover on a spring.
    val sleeveRoomNow by animateDpAsState(
        targetValue = if (content.sleeveCoverUrls.isNotEmpty()) PlaylistMediumSleeveRoom else 0.dp,
        animationSpec = YoinMotion.spatialSpring(),
        label = "playlistMediumSleeveRoom",
    )
    // The spring swings past its end: no padding below nothing.
    val sleeveRoom = sleeveRoomNow.coerceAtLeast(0.dp)
    PlaylistTrackList(
        content = content,
        listState = listState,
        rowMarks = rowMarks,
        onSongClick = onSongClick,
        // Content container carries the width cap; backgrounds stay full-bleed upstream.
        modifier = Modifier
            .fillMaxSize()
            .yoinPageContentWidth()
            .padding(horizontal = 16.dp),
        emptyDoodle = true,
        parts = parts,
        header = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(24.dp + sleeveRoom),
            ) {
                // The sleeves scroll with the cover (they live in its row) and
                // break into the seam's halftone with it.
                Box(
                    modifier = Modifier
                        .padding(start = sleeveRoom)
                        .size(PlaylistMediumHeroCoverSide),
                ) {
                    PlaylistCoverSleeves(
                        covers = content.sleeveCoverUrls,
                        reveal = sleeveReveal,
                        coverSide = PlaylistMediumHeroCoverSide,
                        sideRoom = PlaylistMediumSleeveRoom,
                        corner = PlaylistHeroCorner,
                        modifier = Modifier.fillMaxSize(),
                        artworkModifier = Modifier.seamDissolve(),
                    )
                    PlaylistCover(
                        content = content,
                        parts = parts,
                        modifier = Modifier
                            .fillMaxSize()
                            .seamDissolve(),
                        shape = YoinArtworkShapes.Hero,
                        requestSizePx = 640,
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    PlaylistHeroMeta(content = content, parts = parts)
                }
            }
        },
    )
}

/**
 * The Album hero's cover-width meta block, in playlist terms: "Length" (track
 * count + runtime, two lines like Last Play) and "Owner" (name +
 * visibility), then the description under a label like the album
 * Comment.
 */
@Composable
private fun PlaylistHeroMeta(
    content: PlaylistDetailUiState.Content,
    modifier: Modifier = Modifier,
    parts: PlaylistPageParts? = null,
) {
    val count = content.songCount ?: content.songs.size
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                AlbumSectionLabel(text = stringResource(R.string.detail_playlist_length))
                Text(
                    text = pluralStringResource(R.plurals.detail_playlist_tracks, count, count),
                    style = MaterialTheme.typography.bodyLarge.withTabularFigures(),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                // Songs without durations (a Spotify-made playlist read over App Remote) leave the line out
                // rather than show "—" under a count that is there.
                val totalDuration = content.totalDuration?.takeIf { it > 0 }?.let(::formatTotalDuration)
                if (totalDuration != null || count == 0) {
                    Text(
                        text = totalDuration ?: "—",
                        style = MaterialTheme.typography.bodyMedium.withTabularFigures(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            // Its lines can be long (an account's name): kept off Length.
            parts?.metaAside?.let { aside ->
                Column(
                    modifier = Modifier.padding(start = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    content = aside,
                )
            }
            if (content.owner.isNotBlank()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    AlbumSectionLabel(text = stringResource(R.string.detail_playlist_owner))
                    Text(
                        text = content.owner,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    content.isPublic?.let { public ->
                        Text(
                            text = stringResource(
                                if (public) R.string.detail_playlist_public else R.string.detail_playlist_private,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        content.comment?.takeIf { it.isNotBlank() }?.let { description ->
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                AlbumSectionLabel(text = stringResource(R.string.detail_playlist_description))
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

// Plain text normally (no link blue / underline — inherit the surrounding style);
// an underline appears while a title is pressed. Mirrors the Album hero titles.
private val PlaylistTitleLinkStyles = TextLinkStyles(
    style = SpanStyle(),
    pressedStyle = SpanStyle(textDecoration = TextDecoration.Underline),
)

@Composable
private fun buildPlaylistTrackTitles(
    songs: List<PlaylistSong>,
    onSongClick: ((String) -> Unit)?,
): AnnotatedString {
    val primary = MaterialTheme.colorScheme.onSurface
    val variant = MaterialTheme.colorScheme.onSurfaceVariant
    val clickable = onSongClick != null
    val latestClick = rememberUpdatedState(onSongClick)
    // Built once per list / tone / clickability, not on every frame of the pull-up (it reads `expand`).
    return remember(songs, primary, variant, clickable) {
        buildAnnotatedString {
            fun appendTitle(index: Int, song: PlaylistSong) {
                val tone = if (flowingTitleUsesPrimaryTone(index)) primary else variant
                withStyle(SpanStyle(color = tone)) { append(flowingTitle(song.title)) }
            }
            // Only the head of the list: the titles flow past the bottom of the first screen anyway, and laying
            // out every title of a 700-song playlist (each its own link) janked the hero (ticket 42dd1115).
            playlistHeroTitles(songs).forEachIndexed { index, song ->
                if (index > 0) append(FlowingTitleGap)
                if (clickable) {
                    withLink(
                        LinkAnnotation.Clickable(
                            tag = song.id,
                            styles = PlaylistTitleLinkStyles,
                            linkInteractionListener = { latestClick.value?.invoke(song.id) },
                        ),
                    ) { appendTitle(index, song) }
                } else {
                    appendTitle(index, song)
                }
            }
        }
    }
}

/**
 * The most titles the hero's flowing text lays out. More than any screen shows before the text runs past its
 * bottom edge (the widest layout fits a few dozen), so the cut is never seen; the full list is one pull up.
 */
internal const val PlaylistHeroTitleCap = 120

/** The songs whose titles the hero lays out: the first [PlaylistHeroTitleCap]. */
internal fun <T> playlistHeroTitles(songs: List<T>): List<T> = songs.take(PlaylistHeroTitleCap)

@Preview(showBackground = true, backgroundColor = 0xFF1C1B1F)
@Composable
private fun PlaylistDetailContentPreview() {
    YoinTheme { PlaylistDetailPreviewContent() }
}

@Preview(name = "Landscape handset", widthDp = 844, heightDp = 390, showBackground = true)
@Composable
private fun PlaylistDetailLandscapePreview() {
    YoinTheme { ProvidePreviewWindow(widthDp = 844, heightDp = 390) { PlaylistDetailPreviewContent() } }
}

// The cover rests in place here (no staged beat), so the sleeves behind it show.
@Preview(name = "Medium", widthDp = 700, heightDp = 1000, showBackground = true)
@Composable
private fun PlaylistDetailMediumPreview() {
    YoinTheme { ProvidePreviewWindow(widthDp = 700, heightDp = 1000) { PlaylistDetailPreviewContent() } }
}

@Preview(name = "Wide", widthDp = 1280, heightDp = 800, showBackground = true)
@Composable
private fun PlaylistDetailWidePreview() {
    YoinTheme { ProvidePreviewWindow(widthDp = 1280, heightDp = 800) { PlaylistDetailPreviewContent() } }
}

@Composable
private fun PlaylistDetailPreviewContent() {
        PlaylistDetailScreen(
            uiState = PlaylistDetailUiState.Content(
                playlistId = "playlist-preview",
                playlistName = "Late Night Rotation",
                owner = "gpo",
                comment = "Pulled from Navidrome",
                isPublic = false,
                songCount = 2,
                totalDuration = 768,
                coverArtUrl = null,
                // Two of its albums fanned behind the cover.
                sleeveCoverUrls = listOf("preview://ok-computer", "preview://the-wall"),
                songs = listOf(
                    PlaylistSong(
                        id = "1",
                        title = "Paranoid Android",
                        artist = "Radiohead",
                        album = "OK Computer",
                        duration = 386,
                        coverArtUrl = null,
                        rowKey = "row-0",
                    ),
                    PlaylistSong(
                        id = "2",
                        title = "Comfortably Numb",
                        artist = "Pink Floyd",
                        album = "The Wall",
                        duration = 382,
                        coverArtUrl = null,
                        rowKey = "row-1",
                    ),
                ),
            ),
            onBackClick = {},
            onPlayAllClick = {},
            onSongClick = {},
            onRetry = {},
        )
}
