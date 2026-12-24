@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.desktop

import android.content.res.Configuration
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.util.lerp
import com.gpo.yoin.R
import com.gpo.yoin.data.local.SongNote
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.EasedHeight
import com.gpo.yoin.ui.component.ExpressiveMediaArtwork
import com.gpo.yoin.ui.component.NoteDraftState
import com.gpo.yoin.ui.component.NoteSaveRequest
import com.gpo.yoin.ui.component.NoteSortMode
import com.gpo.yoin.ui.component.NoteWriteBar
import com.gpo.yoin.ui.component.NoteWriteBarDefaults
import com.gpo.yoin.ui.component.NoteWriteBarState
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.heldOnceLeaving
import com.gpo.yoin.ui.component.leaving
import com.gpo.yoin.ui.component.rememberNoteWriteBarState
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.experience.topBars
import com.gpo.yoin.ui.nowplaying.AboutFullscreenPane
import com.gpo.yoin.ui.nowplaying.AboutUiState
import com.gpo.yoin.ui.nowplaying.LocalCoverDarkScheme
import com.gpo.yoin.ui.nowplaying.LocalCoverField
import com.gpo.yoin.ui.nowplaying.LyricsFullscreenPane
import com.gpo.yoin.ui.nowplaying.NoteFullscreenPane
import com.gpo.yoin.ui.nowplaying.NowPlayingDetailPage
import com.gpo.yoin.ui.nowplaying.NowPlayingUiState
import com.gpo.yoin.ui.nowplaying.StageTabs
import com.gpo.yoin.ui.nowplaying.darkRoomOf
import com.gpo.yoin.ui.nowplaying.lightRoomOf
import com.gpo.yoin.ui.nowplaying.noteTarget
import com.gpo.yoin.ui.nowplaying.nowPlayingAuroraBackground
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** What the Now Playing panel and Focus read about the song, and what they do with it. */
internal class DesktopNowPlayingPages(
    val state: NowPlayingUiState.Playing,
    val positionMs: () -> Long,
    val aboutUiState: AboutUiState,
    val notes: List<SongNote>,
    val noteDraft: NoteDraftState,
    val onSeekToMs: (Long) -> Unit,
    val onAboutOpened: () -> Unit,
    val onRetryAbout: () -> Unit,
    val onSaveNote: (NoteSaveRequest) -> Unit,
    val onDeleteNote: (String) -> Unit,
)

/**
 * The desktop shell's right panel (owner 2026-12-03): Now Playing's three
 * pages and nothing else. The cover, score, heart, transport and the write
 * row are the bar's; here are Lyrics, About and Note, each the expanded
 * page Now Playing itself shows. The Note page keeps its write bar at the
 * foot; the bar's Note key opens this page with the bar writing
 * ([writeRequest] ticks once per press).
 */
@Composable
internal fun DesktopNowPlayingPanel(
    pages: DesktopNowPlayingPages?,
    page: NowPlayingDetailPage,
    onPageChange: (NowPlayingDetailPage) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    writeRequest: Int = 0,
) {
    Column(modifier = modifier.fillMaxSize().padding(start = 20.dp, end = 8.dp, top = 8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().height(48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StageTabs(
                selected = page,
                detailProgress = { 0f },
                height = { 48.dp },
                onSelect = onPageChange,
                textOnly = true,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onClose, modifier = Modifier.handPointer()) {
                Icon(
                    imageVector = YoinSymbols.Close,
                    contentDescription = stringResource(R.string.np_cd_wide_close),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(end = 12.dp)) {
            if (pages == null) return@Box
            LaunchedEffect(page, pages.state.songId) {
                if (page == NowPlayingDetailPage.About) pages.onAboutOpened()
            }
            when (page) {
                NowPlayingDetailPage.Lyrics -> FollowingLyrics(pages = pages, modifier = Modifier.fillMaxSize())
                NowPlayingDetailPage.About -> AboutFullscreenPane(
                    aboutUiState = pages.aboutUiState,
                    onRetryCanonical = pages.onRetryAbout,
                    credits = pages.state.lyricCredits,
                    facts = pages.state.spineFacts,
                    contentBottomPadding = 24.dp,
                    modifier = Modifier.fillMaxSize(),
                )
                NowPlayingDetailPage.Note -> NotePage(pages = pages, writeRequest = writeRequest)
            }
        }
    }
}

@Composable
private fun NotePage(pages: DesktopNowPlayingPages, writeRequest: Int) {
    var sortMode by rememberSaveable { mutableStateOf(NoteSortMode.Timeline) }
    val noteBar = rememberNoteWriteBarState(pages.noteDraft)
    // The field takes focus (and the keyboard) only with a hardware keyboard at hand; by touch the soft
    // keyboard would cover half the window before anything is typed, so the bar waits for a tap.
    val configuration = LocalConfiguration.current
    val hardwareKeyboard = configuration.keyboard == Configuration.KEYBOARD_QWERTY &&
        configuration.hardKeyboardHidden == Configuration.HARDKEYBOARDHIDDEN_NO
    LaunchedEffect(writeRequest) { if (writeRequest > 0 && hardwareKeyboard) noteBar.requestWriting() }
    Column(modifier = Modifier.fillMaxSize()) {
        NoteFullscreenPane(
            notes = pages.notes,
            sortMode = sortMode,
            onSortModeChange = { sortMode = it },
            positionMs = pages.positionMs,
            onSeekToMs = pages.onSeekToMs,
            draftState = pages.noteDraft,
            current = pages.state.noteTarget(),
            writing = noteBar.open,
            onDelete = pages.onDeleteNote,
            onSave = pages.onSaveNote,
            modifier = Modifier.weight(1f).fillMaxWidth(),
        )
        NoteWriteBar(
            state = noteBar,
            current = pages.state.noteTarget(),
            positionMs = pages.positionMs,
            onSave = pages.onSaveNote,
            filledAtRest = true,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = NoteWriteBarDefaults.TopGap, bottom = 16.dp)
                .noteWriteBarSlot(noteBar),
        )
    }
}

/**
 * The write bar's slot: [bar]'s height, on the spatial spring as the capsule opens into the card and folds back,
 * read in the layout phase. A card already open when the page comes up is simply there: its height is known only
 * after the first measure. Reduced motion: the height changes at once.
 */
@Composable
internal fun Modifier.noteWriteBarSlot(bar: NoteWriteBarState): Modifier {
    val reduced = LocalMotionProfile.current == MotionProfile.AdaptiveReduced
    val known = remember(bar) { booleanArrayOf(false) }
    val height = animateDpAsState(
        targetValue = bar.height(LocalDensity.current),
        animationSpec = if (reduced || !known[0]) snap() else YoinMotion.defaultSpatialSpec(YoinMotionRole.Standard),
        label = "desktopNoteBarHeight",
    )
    val measured = !bar.open || bar.openHeightPx > 0
    SideEffect { if (measured) known[0] = true }
    return layout { measurable, constraints ->
        val px = constraints.constrainHeight(height.value.roundToPx())
        val placeable = measurable.measure(constraints.copy(minHeight = px, maxHeight = px))
        layout(placeable.width, px) { placeable.place(0, 0) }
    }
}

/** Lyrics that follow the playhead, and pick it up again a few seconds after the reader scrolled away. */
@Composable
private fun FollowingLyrics(pages: DesktopNowPlayingPages, modifier: Modifier = Modifier, leaving: Boolean = false) {
    var following by remember(pages.state.songId) { mutableStateOf(true) }
    var recenter by remember { mutableIntStateOf(0) }
    var scrolledAt by remember { mutableIntStateOf(0) }
    LaunchedEffect(scrolledAt) {
        if (scrolledAt == 0) return@LaunchedEffect
        delay(LyricsRefollowMs)
        following = true
        recenter++
    }
    LyricsFullscreenPane(
        lyrics = pages.state.lyrics,
        positionMs = pages.positionMs,
        loading = pages.state.lyricsLoading,
        showTranslation = pages.state.showLyricsTranslation,
        // On their way out they are the last song's: they do not run after the next one's time.
        autoScrollEnabled = following && !leaving,
        recenterRequestKey = recenter,
        onUserScroll = {
            following = false
            scrolledAt++
        },
        onSeekToMs = pages.onSeekToMs,
        trackKey = pages.state.songId,
        queueIndex = pages.state.currentQueueIndex,
        upNext = pages.state.upNextLyrics,
        durationMs = pages.state.durationMs,
        modifier = modifier,
    )
}

/**
 * Full-window Focus (prototype V1, owner 2026-12-03): Now Playing's room
 * (the focus field and its dots), the cover with the artist and title, and
 * the lyrics beside it; without lyrics the cover stands alone, larger. The
 * playback bar stays over the room and fades away while the pointer rests
 * ([DesktopShellScaffold]).
 */
@Composable
internal fun DesktopFocus(
    pages: DesktopNowPlayingPages?,
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val roomScheme = LocalCoverDarkScheme.current ?: scheme
    val swatches = LocalCoverField.current?.swatches
    val darkRoom = remember(roomScheme, swatches) {
        darkRoomOf(
            roomScheme.primary.toArgb(),
            roomScheme.secondary.toArgb(),
            roomScheme.tertiary.toArgb(),
            swatches ?: IntArray(0),
        )
    }
    val lightRoom = remember(roomScheme, swatches) {
        lightRoomOf(
            roomScheme.primary.toArgb(),
            roomScheme.secondary.toArgb(),
            roomScheme.tertiary.toArgb(),
            swatches ?: IntArray(0),
        )
    }
    val state = pages?.state
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .nowPlayingAuroraBackground(
                background = scheme.background,
                darkTop = scheme.surfaceContainer,
                accentColors = listOf(scheme.primary, scheme.secondary, scheme.tertiary),
                neighbourTop = scheme.secondaryContainer,
                neighbourBottom = scheme.tertiaryContainer,
                auroraActive = false,
                pulseTrigger = null,
                isPlaying = state?.isPlaying == true,
                pressActive = false,
                gatherFocalRoot = { null },
                burstFocalRoot = null,
                coverField = LocalCoverField.current,
                focusProgress = { 1f },
                darkRoom = darkRoom,
                lightRoom = lightRoom,
                songProgress = {
                    val duration = state?.durationMs ?: 0L
                    if (duration > 0L && pages != null) {
                        (pages.positionMs().toFloat() / duration).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                },
                lyricColor = scheme.primary,
            ),
    ) {
        val captionControls = rememberCaptionControlInsets()
        val hasLyrics = state != null && (state.lyrics.isNotEmpty() || state.lyricsLoading)
        val bottomRoom = DesktopShellMetrics.BarHeight + DesktopShellMetrics.Gap * 3
        DesktopFocusStage(
            pages = pages,
            hasLyrics = hasLyrics,
            sideBeside = min(maxWidth * 0.36f, maxHeight - bottomRoom - 180.dp).coerceAtLeast(120.dp),
            sideAlone = min(maxWidth * 0.5f, maxHeight - bottomRoom - 160.dp).coerceAtLeast(120.dp),
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 56.dp, end = 40.dp, top = 72.dp, bottom = bottomRoom),
        )
        IconButton(
            onClick = onExit,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .windowInsetsPadding(WindowInsets.topBars.only(WindowInsetsSides.Top))
                .padding(captionControls)
                .padding(top = 12.dp, end = 16.dp)
                .handPointer(),
        ) {
            Icon(
                imageVector = YoinSymbols.FullscreenExit,
                contentDescription = stringResource(R.string.desktop_exit_focus),
            )
        }
    }
}

/**
 * Focus's cover with the artist and title under it: [sideBeside] wide at the start with the lyrics beside it, or
 * [sideAlone] wide in the middle. From one to the other the cover grows and moves on one spring; the words under it
 * are set once, at the width they are going to, and the lyrics show only while the cover is clear of them.
 */
@Composable
private fun DesktopFocusStage(
    pages: DesktopNowPlayingPages?,
    hasLyrics: Boolean,
    sideBeside: Dp,
    sideAlone: Dp,
    modifier: Modifier = Modifier,
) {
    val state = pages?.state
    val reduced = LocalMotionProfile.current == MotionProfile.AdaptiveReduced
    val spring: FiniteAnimationSpec<Float> = if (reduced) snap() else YoinMotion.defaultSpatialSpec<Float>(role = YoinMotionRole.Standard)
    // 1: the lyrics beside it, 0: alone. A thousandth of the way is under a pixel, a hundredth would be a step at the end.
    val beside = animateFloatAsState(if (hasLyrics) 1f else 0f, spring, visibilityThreshold = 0.001f, label = "focusBeside")
    val lyricsStand by remember { derivedStateOf { beside.value > 0f } }
    val lyricsPages = heldOnceLeaving(!hasLyrics, pages)
    // The title may take another line at the other width: the middle of the block glides there with the cover.
    val scope = rememberCoroutineScope()
    val latestSpring by rememberUpdatedState(spring)
    val wordsHeight = remember { EasedHeight(scope) { latestSpring } }
    // Where a long title, already set for the wider cover, reaches into lyrics that are still fading: they give way.
    var titleOverLyrics by remember { mutableStateOf(Rect.Zero) }
    Layout(
        content = {
            Box {
                if (lyricsPages != null && (hasLyrics || lyricsStand)) {
                    FollowingLyrics(
                        pages = lyricsPages,
                        leaving = !hasLyrics,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                alpha = ((beside.value - FocusLyricsClear) / (1f - FocusLyricsClear)).coerceIn(0f, 1f)
                            }
                            .drawWithContent {
                                val over = titleOverLyrics
                                if (over.isEmpty) {
                                    drawContent()
                                } else {
                                    clipRect(over.left, over.top, over.right, over.bottom, ClipOp.Difference) {
                                        this@drawWithContent.drawContent()
                                    }
                                }
                            }
                            .leaving(!hasLyrics),
                    )
                }
            }
            Box(propagateMinConstraints = true) {
                ExpressiveMediaArtwork(
                    model = state?.coverArtUrl,
                    contentDescription = state?.albumName,
                    shape = YoinArtworkShapes.Hero,
                    fallbackIcon = YoinSymbols.Album,
                    shadowElevation = 12.dp,
                    requestSizePx = 1200,
                )
            }
            Column {
                if (state != null) {
                    Text(
                        text = state.artist,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = state.songTitle,
                        style = MaterialTheme.typography.headlineMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        },
        modifier = modifier,
    ) { (lyrics, cover, words), constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val way = beside.value
        val besidePx = minOf(sideBeside.roundToPx(), width)
        val alonePx = minOf(sideAlone.roundToPx(), width)
        val restPx = if (hasLyrics) besidePx else alonePx
        val gap = 20.dp.roundToPx()

        val side = lerp(alonePx.toFloat(), besidePx.toFloat(), way).roundToInt()
        val coverPlaceable = cover.measure(Constraints.fixed(side, minOf(side, height)))
        val wordsPlaceable = words.measure(
            Constraints(
                maxWidth = restPx,
                maxHeight = (height - minOf(restPx, height) - gap).coerceAtLeast(0),
            ),
        )
        val wordsRoom = wordsHeight.follow(restPx, wordsPlaceable.height, underWay = way != if (hasLyrics) 1f else 0f)
        val lyricsX = besidePx + 64.dp.roundToPx()
        val lyricsPlaceable = lyrics.measure(Constraints.fixed((width - lyricsX).coerceAtLeast(0), height))

        layout(width, height) {
            val x = lerp((width - alonePx) / 2f, 0f, way).roundToInt()
            val y = ((height - coverPlaceable.height - gap - wordsRoom) / 2f).roundToInt()
            val wordsY = y + coverPlaceable.height + gap
            val into = x + wordsPlaceable.width + 8.dp.roundToPx() - lyricsX
            titleOverLyrics = if (!hasLyrics && into > 0) {
                // From the lyrics' start edge, which is their right one when the layout is mirrored.
                val left = if (layoutDirection == LayoutDirection.Rtl) lyricsPlaceable.width - into else 0
                Rect(left.toFloat(), wordsY.toFloat(), (left + into).toFloat(), (wordsY + wordsPlaceable.height).toFloat())
            } else {
                Rect.Zero
            }
            lyricsPlaceable.placeRelative(lyricsX, 0)
            coverPlaceable.placeRelative(x, y)
            wordsPlaceable.placeRelative(x, wordsY)
        }
    }
}

/** How far the cover is on its way to its place beside the lyrics once none of it lies over them. */
private const val FocusLyricsClear = 0.85f

/** After the reader scrolls the lyrics, they follow the playhead again this much later. */
private const val LyricsRefollowMs = 4_000L
