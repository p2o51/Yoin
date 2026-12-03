package com.gpo.yoin.ui.tips

import com.gpo.yoin.ui.component.handPointer
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import com.gpo.yoin.ui.experience.topBarsPadding
import com.gpo.yoin.ui.nowplaying.DotLayers
import com.gpo.yoin.ui.nowplaying.EdgeBandState
import com.gpo.yoin.ui.nowplaying.StageColumnPose
import com.gpo.yoin.ui.nowplaying.drawEdgeBand
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.player.PlayMode
import com.gpo.yoin.player.sing.VocalLevel
import com.gpo.yoin.shared.share.ShareTone
import com.gpo.yoin.symbols.rememberFavoriteSymbolPainter
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.LyricsDisplay
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.detail.TrackMenuGroup
import com.gpo.yoin.ui.detail.TrackMenuQuickAction
import com.gpo.yoin.ui.detail.TrackMenuRecord
import com.gpo.yoin.ui.detail.TrackMenuRow
import com.gpo.yoin.ui.detail.TrackMenuSheetBody
import com.gpo.yoin.ui.detail.TrackMenuToggleRow
import com.gpo.yoin.ui.nowplaying.AboutSharePick
import com.gpo.yoin.ui.nowplaying.AlbumCover
import com.gpo.yoin.ui.nowplaying.BottomPills
import com.gpo.yoin.ui.nowplaying.CompactBottomHero
import com.gpo.yoin.ui.nowplaying.FavoriteButton
import com.gpo.yoin.ui.nowplaying.LocalShareLayoutStore
import com.gpo.yoin.ui.nowplaying.LyricLine
import com.gpo.yoin.ui.nowplaying.LyricsShareFormat
import com.gpo.yoin.ui.nowplaying.LyricsSharePick
import com.gpo.yoin.ui.nowplaying.NoteSharePick
import com.gpo.yoin.ui.nowplaying.NowPlayingDetailPage
import com.gpo.yoin.ui.nowplaying.NowPlayingRatingBar
import com.gpo.yoin.ui.nowplaying.RatingClearSlot
import com.gpo.yoin.ui.nowplaying.SaveStatus
import com.gpo.yoin.ui.nowplaying.ShareContent
import com.gpo.yoin.ui.nowplaying.ShareCredit
import com.gpo.yoin.ui.nowplaying.ShareLayout
import com.gpo.yoin.ui.nowplaying.ShareLayoutStore
import com.gpo.yoin.ui.nowplaying.ShareSheetBody
import com.gpo.yoin.ui.nowplaying.ShareSong
import com.gpo.yoin.ui.nowplaying.ShareTab
import com.gpo.yoin.ui.nowplaying.SingVocalSlider
import com.gpo.yoin.ui.nowplaying.resolveLayout
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import com.gpo.yoin.ui.component.RatingClearArmDelayMs
import com.gpo.yoin.ui.component.RatingClearTarget
import com.gpo.yoin.ui.nowplaying.LyricFrame
import com.gpo.yoin.ui.nowplaying.OneLineLyricRow
import com.gpo.yoin.ui.nowplaying.OneLineLyricRowHeight
import com.gpo.yoin.ui.nowplaying.NowPlayingStageMode
import com.gpo.yoin.ui.nowplaying.NowPlayingUiState
import com.gpo.yoin.ui.nowplaying.PlayModeSplitHoldMs
import com.gpo.yoin.ui.nowplaying.PlaybackControls
import com.gpo.yoin.ui.nowplaying.StageTabs
import com.gpo.yoin.ui.nowplaying.StageTopBar
import com.gpo.yoin.ui.nowplaying.rememberStageColumnMetrics
import com.gpo.yoin.ui.nowplaying.resolveStageColumnBudget
import com.gpo.yoin.ui.nowplaying.stageColumnBottomInset
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import android.graphics.Bitmap
import androidx.annotation.DrawableRes
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.produceState
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import com.gpo.yoin.ui.nowplaying.CoverField
import com.gpo.yoin.ui.nowplaying.NowPlayingTransportSignal
import com.gpo.yoin.ui.nowplaying.buildCoverField
import com.gpo.yoin.ui.nowplaying.darkRoomOf
import com.gpo.yoin.ui.nowplaying.lightRoomOf
import com.gpo.yoin.ui.nowplaying.nowPlayingAuroraBackground
import com.gpo.yoin.ui.theme.CoverSeedExtractor
import com.gpo.yoin.ui.theme.ExpressiveColorSchemeFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/*
 * Now Playing on the demo phone: the real single-column player — top bar,
 * cover, rating bar and heart, text tabs, lyrics, transport with the wave
 * progress bar and its note anchors, the hero title and the pills — at the
 * slot heights the real height budget gives a phone of this size. Its sheet
 * is the real song sheet's body in a sheet of the phone's own.
 */

/** Long-press the cover → the song sheet; with [keepScreenOn], switch Keep screen on in it. */
@Composable
internal fun CoverMenuDemo(playing: Boolean, keepScreenOn: Boolean) {
    var open by remember { mutableStateOf(false) }
    var awake by remember { mutableStateOf(false) }
    val coverSource = remember { MutableInteractionSource() }
    val position by rememberDemoPlayhead(playing)
    val sheetScroll = rememberScrollState()
    DemoPhone(playing = playing, script = {
        open = false
        awake = false
        sheetScroll.scrollTo(0)
        delay(300)
        moveTo("cover", fy = 0.45f)
        hold(pressed = coverSource.pressedAt()) { open = true }
        if (keepScreenOn) {
            delay(500)
            // The sheet is taller than this phone: up to its last group first.
            moveTo(0.5f, 0.8f)
            coroutineScope {
                launch { sheetScroll.animateScrollTo(sheetScroll.maxValue, tween(700)) }
                drag(0.5f, 0.45f, ms = 700) {}
            }
            delay(300)
            moveTo("keep", fx = 0.86f)
            tap { awake = !awake }
            delay(1_200)
        } else {
            lift()
            delay(1_800)
        }
        moveTo("cover", fy = 0.3f)
        tap { open = false }
        delay(500)
    }) {
        DemoNowPlaying(
            playing = playing,
            positionMs = { position },
            coverSource = coverSource,
            onCoverLongPress = { open = true },
        )
        DemoSongSheet(
            open = open,
            onDismiss = { open = false },
            track = DemoNowPlayingTrack(),
            coverUrl = demoCoverUrl(DemoAlbums[0]),
            groups = demoSongSheetRows(withGoToAlbum = true, nowPlaying = true),
            quickActions = demoSongSheetQuickActions(nowPlaying = true),
            scrollState = sheetScroll,
            playerSection = {
                TrackMenuGroup(count = 1) { _, shape ->
                    Box(modifier = Modifier.demoTarget("keep")) {
                        TrackMenuToggleRow(
                            label = stringResource(R.string.np_keep_screen_on),
                            icon = YoinSymbols.LightMode,
                            checked = awake,
                            onCheckedChange = { awake = it },
                            shape = shape,
                        )
                    }
                }
            },
        )
    }
}

/**
 * Tap the cover → Focus, laid out by the real height budget's focus pose: the
 * top bar, the rating column, the tabs and the pills step away, the cover
 * grows and the column narrows to it, centred, while the edge band bursts out
 * around it; tap it again and the rest pose comes back.
 */
@Composable
internal fun FocusCoverDemo(playing: Boolean) {
    var focused by remember { mutableStateOf(false) }
    val coverSource = remember { MutableInteractionSource() }
    val position by rememberDemoPlayhead(playing)
    // 20:9: on a 16:9 screen focus keeps the cover's size (short-window focus).
    DemoPhone(playing = playing, tall = true, script = {
        focused = false
        delay(600)
        moveTo("cover", fy = 0.45f)
        tap { focused = true }
        lift()
        delay(2_400)
        moveTo("cover", fy = 0.45f)
        tap { focused = false }
        lift()
        delay(1_400)
    }) {
        DemoNowPlaying(
            playing = playing,
            positionMs = { position },
            coverSource = coverSource,
            focused = focused,
            onCoverClick = { focused = !focused },
            coverRoom = true,
        )
    }
}

/** The real play-mode button in its place in the transport: tap through the modes, hold to split. */
@Composable
internal fun PlayModesDemo(playing: Boolean) {
    var mode by remember { mutableStateOf(PlayMode.RepeatAll) }
    val split = remember { mutableStateOf(false) }
    val position by rememberDemoPlayhead(playing)
    DemoPhone(playing = playing, script = {
        split.value = false
        mode = PlayMode.RepeatAll
        delay(300)
        moveTo("mode")
        tap { mode = mode.next() }
        delay(600)
        tap { mode = mode.next() }
        delay(600)
        hold { split.value = true }
        delay(250)
        moveTo("mode", fx = 0.27f)
        tap { mode = mode.withShuffle(!mode.shuffle) }
        delay(500)
        moveTo("mode", fx = 0.73f)
        tap { mode = mode.nextRepeat() }
        lift()
        delay(PlayModeSplitHoldMs + 600)
    }) {
        DemoNowPlaying(
            playing = playing,
            positionMs = { position },
            playMode = mode,
            onSetPlayMode = { mode = it },
            playModeSplit = split,
        )
    }
}

/**
 * Hold the rating bar: the heart under it turns into the clear button. Slide the score down to it
 * and let go there: the bar is empty again — not rated, which is not 0.0 (RatingClearSlot).
 */
@Composable
internal fun RatingClearDemo(playing: Boolean) {
    var score by remember { mutableStateOf<Float?>(DemoClearScore) }
    val clear = remember { RatingClearTarget() }
    val position by rememberDemoPlayhead(playing)
    DemoPhone(playing = playing, script = {
        clear.reset()
        score = DemoClearScore
        delay(900)
        moveTo("rating", fy = 1f - DemoClearScore / 10f + 0.04f)
        press.animateTo(1f, tween(90))
        // Held a beat: the heart turns into the clear button.
        delay(RatingClearArmDelayMs)
        clear.armed = true
        delay(500)
        // The score slides down to 0.0…
        val bottom = at("rating", fy = 0.98f)
        val slide = Animatable(0f)
        coroutineScope {
            launch { y.animateTo(bottom.y, tween(900)) }
            slide.animateTo(1f, tween(900)) {
                score = ((DemoClearScore * (1f - value)) * 10f).roundToInt() / 10f
            }
        }
        delay(300)
        // …and on, onto the button: the bar shows empty.
        y.animateTo(at("clear", fy = 0.15f).y, tween(420))
        clear.over = true
        delay(900)
        // Let go there: not rated.
        score = null
        clear.reset()
        press.animateTo(0f, tween(120))
        lift()
        delay(2_200)
    }) {
        DemoNowPlaying(
            playing = playing,
            positionMs = { position },
            rating = { score },
            ratingClear = clear,
        )
    }
}

/** The clear demo's score before it is cleared. */
private const val DemoClearScore = 7.6f

/**
 * Write keeps the second it was tapped at as the note's anchor; scrubbing the
 * wave progress bar back across it, the bar catches there and its bubble reads
 * "Note" (WaveProgressBar's note anchors).
 */
@Composable
internal fun NoteMomentsDemo(playing: Boolean) {
    val position by rememberDemoPlayhead(playing)
    val anchors = remember { mutableStateListOf<Long>() }
    var scrub by remember { mutableStateOf<Float?>(null) }
    DemoPhone(playing = playing, script = {
        anchors.clear()
        scrub = null
        delay(900)
        moveTo("pills", fx = WritePillFx)
        tap { anchors += position }
        delay(1_600)
        val anchor = anchors.last().toFloat() / DemoDurationMs
        val from = anchor + 0.14f
        val to = anchor - 0.05f
        moveTo(barX(from), BarY)
        scrub = from
        drag(barX(anchor), BarY, ms = 1_100) { p -> scrub = from + (anchor - from) * p }
        // On the anchor the bar holds and its bubble reads Note.
        delay(1_100)
        drag(barX(to), BarY, ms = 500) { p -> scrub = anchor + (to - anchor) * p }
        delay(200)
        scrub = null
        lift()
        delay(1_600)
    }) {
        DemoNowPlaying(
            playing = playing,
            positionMs = { position },
            noteAnchorsMs = anchors.sorted(),
            onWrite = { anchors += position },
            actedScrub = { scrub },
        )
    }
}

/** The edge band's dot layers, as Now Playing's background keeps them. */
/** The format tags a lossless Subsonic song shows beside the artist. */
private val DemoFormatTags = listOf("FLAC", "24/96")

private const val DemoEdgeBandLayers = 12

private fun lerpDp(start: Dp, end: Dp, fraction: Float): Dp = start + (end - start) * fraction.coerceIn(0f, 1f)

/** Every slot of the column between [rest] and [focus]; the lyric frame switches halfway. */
private fun lerpPose(rest: StageColumnPose, focus: StageColumnPose, f: Float): StageColumnPose = StageColumnPose(
    topBar = lerpDp(rest.topBar, focus.topBar, f),
    cover = lerpDp(rest.cover, focus.cover, f),
    coverGap = lerpDp(rest.coverGap, focus.coverGap, f),
    tabs = lerpDp(rest.tabs, focus.tabs, f),
    tabGap = lerpDp(rest.tabGap, focus.tabGap, f),
    lyricSlot = lerpDp(rest.lyricSlot, focus.lyricSlot, f),
    lyricFrame = if (f < 0.5f) rest.lyricFrame else focus.lyricFrame,
    controls = lerpDp(rest.controls, focus.controls, f),
    hero = lerpDp(rest.hero, focus.hero, f),
    accessory = lerpDp(rest.accessory, focus.accessory, f),
    lower = rest.lower + (focus.lower - rest.lower) * f,
    upper = rest.upper + (focus.upper - rest.upper) * f,
)

/** The phone's x for [fraction] along the wave progress bar. */
private fun barX(fraction: Float): Float = BarStartX + (BarEndX - BarStartX) * fraction.coerceIn(0f, 1f)

/** The song the demo plays. */
@Composable
private fun DemoNowPlayingTrack(): Track = demoTrack(0, DemoAlbums[0], demoCoverUrl(DemoAlbums[0]))

/** The demo's playhead: moves while [playing], a quarter second at a time like the player's. */
@Composable
private fun rememberDemoPlayhead(playing: Boolean): State<Long> {
    val position = remember { mutableLongStateOf(DemoStartMs) }
    LaunchedEffect(playing) {
        if (!playing) return@LaunchedEffect
        while (true) {
            delay(PlayheadTickMs)
            position.longValue = (position.longValue + PlayheadTickMs) % DemoDurationMs
        }
    }
    return position
}

/** Press / release on [this] as the demo touch goes down and up (the cover's press dip). */
private fun MutableInteractionSource.pressedAt(): (Boolean) -> Unit {
    var press: PressInteraction.Press? = null
    return { down ->
        if (down) {
            press = PressInteraction.Press(Offset.Zero).also { tryEmit(it) }
        } else {
            press?.let { tryEmit(PressInteraction.Release(it)) }
            press = null
        }
    }
}

/**
 * CompactPlayingContent at rest, for a phone of the demo screen's size:
 * the same pieces in the same slots, with the heights the real budget gives.
 */
@Composable
private fun DemoNowPlaying(
    playing: Boolean,
    positionMs: () -> Long,
    playMode: PlayMode = PlayMode.RepeatAll,
    onSetPlayMode: (PlayMode) -> Unit = {},
    playModeSplit: MutableState<Boolean>? = null,
    noteAnchorsMs: List<Long> = emptyList(),
    coverSource: MutableInteractionSource = remember { MutableInteractionSource() },
    onCoverLongPress: (() -> Unit)? = null,
    onWrite: () -> Unit = {},
    actedScrub: (() -> Float?)? = null,
    focused: Boolean = false,
    onCoverClick: (() -> Unit)? = null,
    coverRoom: Boolean = false,
    rating: (() -> Float?)? = null,
    ratingClear: RatingClearTarget? = null,
) {
    // [coverRoom]: the screen in the cover's colours and the real Now Playing
    // background (its rest room, focus field and edge band), as the app has it.
    val room = if (coverRoom) rememberDemoCoverRoom(DemoAlbums[0].cover) else null
    val base = MaterialTheme.colorScheme
    val dark = base.surface.luminance() < 0.5f
    MaterialTheme(colorScheme = room?.let { if (dark) it.dark else it.light } ?: base) {
        DemoNowPlayingStage(
            playing = playing,
            positionMs = positionMs,
            playMode = playMode,
            onSetPlayMode = onSetPlayMode,
            playModeSplit = playModeSplit,
            noteAnchorsMs = noteAnchorsMs,
            coverSource = coverSource,
            onCoverLongPress = onCoverLongPress,
            onWrite = onWrite,
            actedScrub = actedScrub,
            focused = focused,
            onCoverClick = onCoverClick,
            room = room,
            rating = rating,
            ratingClear = ratingClear,
        )
    }
}

/** The demo cover as the playback theme reads it: its two schemes and its focus field. */
private class DemoCoverRoom(val light: ColorScheme, val dark: ColorScheme, val field: CoverField)

/** [cover] read the way PlaybackThemeState reads a playing cover (one Palette pass, seed + swatches + field). */
@Composable
private fun rememberDemoCoverRoom(@DrawableRes cover: Int): DemoCoverRoom? {
    val context = LocalContext.current
    return produceState<DemoCoverRoom?>(null, cover) {
        value = withContext(Dispatchers.Default) {
            val size = CoverSeedExtractor.BitmapSizePx
            val bitmap = ContextCompat.getDrawable(context, cover)
                ?.toBitmap(size, size, Bitmap.Config.ARGB_8888) ?: return@withContext null
            val palette = CoverSeedExtractor.palette(bitmap)
            val seed = CoverSeedExtractor.seedSwatch(palette)?.rgb ?: return@withContext null
            val swatches = listOfNotNull(
                palette.vibrantSwatch,
                palette.mutedSwatch,
                palette.darkVibrantSwatch,
                palette.lightVibrantSwatch,
                palette.darkMutedSwatch,
                palette.lightMutedSwatch,
                palette.dominantSwatch,
            ).map { it.rgb }.distinct().toIntArray()
            val pixels = IntArray(size * size)
            bitmap.getPixels(pixels, 0, size, 0, 0, size, size)
            val field = buildCoverField(pixels, size, size, swatches) ?: return@withContext null
            DemoCoverRoom(
                light = ExpressiveColorSchemeFactory.fromSeed(seed, isDark = false),
                dark = ExpressiveColorSchemeFactory.fromSeed(seed, isDark = true),
                field = field,
            )
        }
    }.value
}

@Composable
private fun DemoNowPlayingStage(
    playing: Boolean,
    positionMs: () -> Long,
    playMode: PlayMode = PlayMode.RepeatAll,
    onSetPlayMode: (PlayMode) -> Unit = {},
    playModeSplit: MutableState<Boolean>? = null,
    noteAnchorsMs: List<Long> = emptyList(),
    coverSource: MutableInteractionSource = remember { MutableInteractionSource() },
    onCoverLongPress: (() -> Unit)? = null,
    onWrite: () -> Unit = {},
    actedScrub: (() -> Float?)? = null,
    focused: Boolean = false,
    onCoverClick: (() -> Unit)? = null,
    room: DemoCoverRoom?,
    // The clear demo's own score (null: not rated) and its clear button; else the demo song's score.
    rating: (() -> Float?)? = null,
    ratingClear: RatingClearTarget? = null,
) {
    val colors = MaterialTheme.colorScheme
    // Focus as Now Playing does it (PR #120): the column moves from the
    // budget's rest pose to its focus pose on the spatial spring — the top
    // bar, the rating column, the tabs and the pills step away, the cover
    // grows and the column narrows to it, centred — and the retreating
    // pieces fade on the effects spring. The edge band bursts out around it.
    val focus by animateFloatAsState(
        targetValue = if (focused) 1f else 0f,
        animationSpec = YoinMotion.slowSpatialSpec(role = YoinMotionRole.Expressive),
        label = "tipFocus",
    )
    val chrome by animateFloatAsState(
        targetValue = if (focused) 0f else 1f,
        animationSpec = YoinMotion.defaultEffectsSpec(),
        label = "tipFocusChrome",
    )
    val band = remember { EdgeBandState() }
    val bandDots = remember { DotLayers(DemoEdgeBandLayers) }
    val clock = remember { mutableFloatStateOf(0f) }
    // The band's clock (ms) runs only while focused; entering focus bursts it.
    LaunchedEffect(focused) {
        if (!focused) return@LaunchedEffect
        band.enter(clock.floatValue)
        val base = clock.floatValue
        val start = withFrameMillis { it }
        while (true) {
            withFrameMillis { t -> clock.floatValue = base + (t - start) }
        }
    }
    var coverBounds by remember { mutableStateOf(Rect.Zero) }
    var stageOrigin by remember { mutableStateOf(Offset.Zero) }
    val album = DemoAlbums[0]
    val cover = demoCoverUrl(album)
    val lyrics = demoLyrics()
    var starred by remember { mutableStateOf(true) }
    val state = remember(playing, playMode, cover, lyrics, starred) {
        NowPlayingUiState.Playing(
            songTitle = DemoTrackTitles[0],
            artist = album.artist,
            albumName = album.name,
            coverArtUrl = cover,
            isPlaying = playing,
            durationMs = DemoDurationMs,
            songId = "tip-song",
            rating = 8.2f,
            isStarred = starred,
            lyrics = lyrics,
            showLyricsTranslation = false,
            lyricsActionInFlight = null,
            lyricsLoading = false,
            queue = emptyList(),
            currentQueueIndex = 0,
            playMode = playMode,
            albumId = null,
            artistId = null,
            activityContext = ActivityContext.Album(albumId = "tip-album", albumName = album.name),
            formatTags = DemoFormatTags,
        )
    }
    val bars = WindowInsets.systemBars.asPaddingValues()
    val direction = LocalLayoutDirection.current
    val horizontalPadding = 24.dp
    val heroSpec = YoinMotion.slowSpatialSpec<Rect>(
        role = YoinMotionRole.Expressive,
        expressiveScheme = MaterialTheme.motionScheme,
    )
    val playSource = remember { MutableInteractionSource() }
    val nextSource = remember { MutableInteractionSource() }
    val signal = remember { NowPlayingTransportSignal() }
    var backdrop by remember { mutableStateOf<LayoutCoordinates?>(null) }
    if (room != null) {
        // The real background, in the cover's own colours.
        val roomScheme = room.dark
        val darkRoom = remember(room) {
            darkRoomOf(roomScheme.primary.toArgb(), roomScheme.secondary.toArgb(), roomScheme.tertiary.toArgb(), room.field.swatches)
        }
        val lightRoom = remember(room) {
            lightRoomOf(roomScheme.primary.toArgb(), roomScheme.secondary.toArgb(), roomScheme.tertiary.toArgb(), room.field.swatches)
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onGloballyPositioned { backdrop = it }
                .nowPlayingAuroraBackground(
                    background = colors.background,
                    darkTop = colors.surfaceContainer,
                    accentColors = listOf(colors.primary, colors.secondary, colors.tertiary),
                    neighbourTop = colors.secondaryContainer,
                    neighbourBottom = colors.tertiaryContainer,
                    auroraActive = false,
                    pulseTrigger = null,
                    isPlaying = playing,
                    pressActive = false,
                    gatherFocalRoot = null,
                    burstFocalRoot = null,
                    transportSignal = signal,
                    coverField = room.field,
                    focusProgress = { focus },
                    darkRoom = darkRoom,
                    lightRoom = lightRoom,
                    songProgress = { (positionMs().toFloat() / DemoDurationMs).coerceIn(0f, 1f) },
                    lyricColor = colors.primary,
                ),
        )
    } else {
        val palette = remember(colors) {
            intArrayOf(colors.primary.toArgb(), colors.tertiary.toArgb(), colors.secondary.toArgb(), colors.primaryContainer.toArgb())
        }
        val dark = colors.surface.luminance() < 0.5f
        // The whole screen, status bar and all, as the real background draws:
        // focus washes it in the cover's colours and the band runs round its edge.
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .onGloballyPositioned { stageOrigin = it.positionInRoot() },
        ) {
            drawRect(Brush.verticalGradient(listOf(colors.surfaceContainer, colors.surface)))
            if (focus > 0.01f) {
                drawRect(
                    Brush.verticalGradient(
                        listOf(colors.primaryContainer, colors.tertiaryContainer, colors.secondaryContainer),
                    ),
                    alpha = 0.75f * focus.coerceIn(0f, 1f),
                )
            }
            val t = clock.floatValue
            if (focus > 0.01f && band.alive(t)) {
                drawEdgeBand(
                    state = band,
                    dots = bandDots,
                    nowMs = t,
                    focus = focus,
                    playing = if (playing) 1f else 0f,
                    cover = coverBounds.translate(-stageOrigin),
                    lyrics = null,
                    palette = palette,
                    primary = colors.primary,
                    dark = dark,
                )
            }
        }
    }
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .padding(
                PaddingValues(
                    start = bars.calculateStartPadding(direction),
                    top = bars.calculateTopPadding(),
                    end = bars.calculateEndPadding(direction),
                    bottom = stageColumnBottomInset(bars.calculateBottomPadding()),
                ),
            ),
    ) {
        val metrics = rememberStageColumnMetrics(maxWidth, DemoControlSize)
        val budget = remember(maxWidth, maxHeight, metrics) {
            resolveStageColumnBudget(maxWidth, maxHeight, metrics)
        }
        val pose = lerpPose(budget.rest, budget.focus ?: budget.rest, focus)
        val liveWidth = lerpDp(maxWidth, budget.focusStageWidth, focus)
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .width(liveWidth)
                .offset(x = (maxWidth - liveWidth) / 2),
        ) {
            StageTopBar(
                state = state,
                stageMode = NowPlayingStageMode.Compact,
                detailProgress = 0f,
                dismissFraction = { 0f },
                onBack = {},
                onEnterImmersive = {},
                onAlbumClick = {},
                onArtistClick = {},
                onPlaylistClick = {},
                height = pose.topBar,
                modifier = Modifier
                    .padding(horizontal = horizontalPadding)
                    .graphicsLayer { alpha = chrome },
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(pose.cover)
                    .padding(horizontal = horizontalPadding),
                verticalAlignment = Alignment.Top,
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .onGloballyPositioned { coords ->
                            coverBounds = coords.boundsInRoot()
                            // The background reads root px less its own root
                            // position; the demo screen is scaled, so hand it
                            // the cover in the backdrop's unscaled space.
                            backdrop?.takeIf { it.isAttached }?.let { bg ->
                                signal.focusCoverRoot = bg.localBoundingBoxOf(coords).translate(bg.positionInRoot())
                            }
                        },
                ) {
                    AlbumCover(
                        songId = state.songId,
                        coverArtUrl = state.coverArtUrl,
                        interactionSource = coverSource,
                        modifier = Modifier
                            .fillMaxHeight()
                            .demoTarget("cover")
                            .then(
                                if (onCoverLongPress != null) {
                                    Modifier.demoLongPress(coverSource, onCoverLongPress)
                                } else {
                                    Modifier
                                },
                            )
                            .then(
                                if (onCoverClick != null) {
                                    Modifier.handPointer().clickable(
                                        interactionSource = coverSource,
                                        indication = null,
                                        onClick = onCoverClick,
                                    )
                                } else {
                                    Modifier
                                },
                            ),
                    )
                }
                Spacer(modifier = Modifier.width(12.dp * (1f - focus)))
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .width(56.dp * (1f - focus))
                        .fillMaxHeight()
                        .clipToBounds()
                        .wrapContentWidth(Alignment.Start, unbounded = true)
                        .width(56.dp)
                        .graphicsLayer { alpha = chrome },
                ) {
                    NowPlayingRatingBar(
                        songId = state.songId,
                        rating = if (rating != null) rating() else state.rating,
                        onRatingCommit = {},
                        clear = ratingClear,
                        modifier = Modifier.weight(1f).demoTarget("rating"),
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    RatingClearSlot(target = ratingClear, starred = starred, modifier = Modifier.demoTarget("clear")) {
                        FavoriteButton(isStarred = starred, onClick = { starred = !starred })
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                }
            }
            Spacer(modifier = Modifier.height(pose.coverGap))
            if (pose.tabs > 0.dp) StageTabs(
                selected = NowPlayingDetailPage.Lyrics,
                detailProgress = 0f,
                height = pose.tabs,
                onSelect = {},
                modifier = Modifier
                    .padding(horizontal = horizontalPadding)
                    .graphicsLayer { alpha = chrome },
            )
            Spacer(modifier = Modifier.height(pose.tabGap))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = horizontalPadding),
            ) {
                if (pose.lyricFrame == LyricFrame.OneLine) {
                    // 16:9: one tappable current line, as the real column folds to.
                    OneLineLyricRow(
                        state = state,
                        positionMs = positionMs,
                        onExpand = {},
                        onClaimIdleHint = { false },
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            // Midway between the cover and the PLAY row, as the real column (owner 2026-11-30).
                            .offset(y = -pose.coverGap / 2)
                            .fillMaxWidth()
                            .heightIn(max = OneLineLyricRowHeight),
                    )
                } else {
                    LyricsDisplay(
                        lyrics = state.lyrics,
                        positionMs = positionMs,
                        trackKey = state.songId,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Box(modifier = Modifier.fillMaxWidth().height(pose.controls)) {
                val position = positionMs()
                PlaybackControls(
                    isPlaying = playing,
                    onTogglePlayPause = {},
                    onSkipNext = {},
                    onSkipPrevious = {},
                    positionMs = position,
                    durationMs = DemoDurationMs,
                    progress = position.toFloat() / DemoDurationMs,
                    buffered = 1f,
                    onSeek = {},
                    playInteractionSource = playSource,
                    nextInteractionSource = nextSource,
                    playPressed = false,
                    playMode = playMode,
                    onSetPlayMode = onSetPlayMode,
                    controlSize = DemoControlSize,
                    noteAnchorsMs = noteAnchorsMs,
                    live = playing,
                    playModeSplitState = playModeSplit,
                    playModeModifier = Modifier.demoTarget("mode"),
                    actedScrub = actedScrub,
                    modifier = Modifier.padding(horizontal = horizontalPadding),
                )
            }
            CompactBottomHero(
                state = state,
                heroBoundsSpec = heroSpec,
                titleStretchScale = if (playing) 1.03f else 0.97f,
                artistStretchScale = if (playing) 1.02f else 0.98f,
                titleRouteInteraction = null,
                artistRouteInteraction = null,
                sharedTransitionScope = null,
                animatedVisibilityScope = null,
                height = pose.hero,
                alpha = 1f,
                oneLine = budget.heroOneLine,
                modifier = Modifier.padding(horizontal = horizontalPadding),
            )
            Box(
                modifier = Modifier.fillMaxWidth().height(pose.accessory),
                contentAlignment = Alignment.BottomStart,
            ) {
                BottomPills(
                    onQueueClick = {},
                    onDevicesClick = {},
                    onWriteClick = onWrite,
                    modifier = Modifier
                        .padding(horizontal = horizontalPadding)
                        .graphicsLayer { alpha = chrome }
                        .demoTarget("pills"),
                )
            }
        }
    }
}

/** A song sheet as Now Playing and an album page raise it: the real sheet body in a bottom sheet on the phone. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BoxScope.DemoSongSheet(
    open: Boolean,
    onDismiss: () -> Unit,
    track: Track,
    coverUrl: String?,
    groups: List<List<TrackMenuRow>>,
    quickActions: List<TrackMenuQuickAction> = emptyList(),
    playerSection: (@Composable () -> Unit)? = null,
    scrollState: ScrollState = rememberScrollState(),
    rowModifier: (TrackMenuRow) -> Modifier = { Modifier },
    onRowClick: (TrackMenuRow) -> Unit = {},
    record: TrackMenuRecord? = DemoSongSheetRecord,
) {
    AnimatedVisibility(
        visible = open,
        enter = YoinMotion.fadeIn(YoinMotionRole.Standard),
        exit = YoinMotion.fadeOut(YoinMotionRole.Standard),
        modifier = Modifier.matchParentSize(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(BottomSheetDefaults.ScrimColor)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
        )
    }
    AnimatedVisibility(
        visible = open,
        enter = YoinMotion.slideInVertically(YoinMotionRole.Expressive) { it },
        exit = YoinMotion.slideOutVertically(YoinMotionRole.Standard) { it },
        modifier = Modifier.align(Alignment.BottomCenter),
    ) {
        Surface(
            shape = BottomSheetDefaults.ExpandedShape,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            // M3's modal sheet stops under the status bar.
            modifier = Modifier.fillMaxWidth().topBarsPadding().padding(top = SheetTopGap),
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                BottomSheetDefaults.DragHandle()
                val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                TrackMenuSheetBody(
                    track = track,
                    coverUrl = coverUrl,
                    groups = groups,
                    quickActions = quickActions,
                    onQuickActionClick = { if (!it.keepsOpen) onDismiss() },
                    onRowClick = { row ->
                        onRowClick(row)
                        onDismiss()
                    },
                    bottomPadding = 16.dp + navBottom,
                    playerSection = playerSection,
                    scrollState = scrollState,
                    rowModifier = rowModifier,
                    record = record,
                )
            }
        }
    }
}

/**
 * The sheet's top row for a song, as TrackMenuSheet builds it: Play next / Add to
 * queue / Favorite / Share, or for the playing song Favorite / Add to playlist / Share.
 */
@Composable
internal fun demoSongSheetQuickActions(nowPlaying: Boolean): List<TrackMenuQuickAction> {
    val playNext = stringResource(R.string.detail_menu_play_next)
    val addToQueue = stringResource(R.string.detail_menu_add_to_queue)
    val addToPlaylist = stringResource(R.string.detail_menu_add_to_playlist)
    val favorite = stringResource(R.string.track_menu_favorite)
    val share = stringResource(R.string.track_menu_share)
    val favoriteAction = TrackMenuQuickAction(favorite, { rememberFavoriteSymbolPainter(favorite = false) }, keepsOpen = true) {}
    val shareAction = TrackMenuQuickAction(share, { rememberVectorPainter(YoinSymbols.Share) }, keepsOpen = false) {}
    return remember(nowPlaying, playNext) {
        if (nowPlaying) {
            listOf(
                favoriteAction,
                TrackMenuQuickAction(addToPlaylist, { rememberVectorPainter(YoinSymbols.Playlist) }, keepsOpen = false) {},
                shareAction,
            )
        } else {
            listOf(
                TrackMenuQuickAction(playNext, { rememberVectorPainter(YoinSymbols.SkipNext) }, keepsOpen = true) {},
                TrackMenuQuickAction(addToQueue, { rememberVectorPainter(YoinSymbols.Queue) }, keepsOpen = true) {},
                favoriteAction,
                shareAction,
            )
        }
    }
}

/**
 * The sheet's record row for the demo song (owner 2026-12-03): three notes, one About, 8.6 on the bar, and the note
 * button to its Scrapbook. A tap on the bar moves it in the demo only; nothing is written.
 */
internal val DemoSongSheetRecord = TrackMenuRecord(
    songId = "tip-song-sheet",
    notes = 3,
    about = 1,
    rating = 8.6f,
    onRatingCommit = {},
    onOpenScrapbook = {},
)

/** The sheet's list rows for a song, as TrackMenuSheet lists them (Go to album only away from the album). */
@Composable
internal fun demoSongSheetRows(withGoToAlbum: Boolean, nowPlaying: Boolean = false): List<List<TrackMenuRow>> {
    val addToPlaylist = stringResource(R.string.detail_menu_add_to_playlist)
    val goToAlbum = stringResource(R.string.track_menu_go_to_album)
    val goToArtist = stringResource(R.string.track_menu_go_to_artist)
    return remember(withGoToAlbum, nowPlaying, goToAlbum) {
        listOf(
            if (nowPlaying) emptyList() else listOf(TrackMenuRow(addToPlaylist, YoinSymbols.Playlist) {}),
            listOfNotNull(
                if (withGoToAlbum) TrackMenuRow(goToAlbum, YoinSymbols.Album) {} else null,
                TrackMenuRow(goToArtist, YoinSymbols.Artist) {},
            ),
        )
    }
}

@Composable
private fun demoLyrics(): List<LyricLine> = remember {
    listOf(
        LyricLine(startMs = 0, text = "Streetlights hum a slower song"),
        LyricLine(startMs = 52_000, text = "I keep the window open wide"),
        LyricLine(startMs = 60_000, text = "The harbour folds into the dark"),
        LyricLine(startMs = 68_000, text = "And every light is passing by"),
        LyricLine(startMs = 76_000, text = "Hold the evening, let it stay"),
        LyricLine(startMs = 84_000, text = "Slow light, slow light"),
        LyricLine(startMs = 92_000, text = "Carry me the long way home"),
        LyricLine(startMs = 100_000, text = "Over water, under stone"),
    )
}

private val DemoControlSize: Dp = 56.dp

/** Air between the status bar and a full-height sheet. */
private val SheetTopGap: Dp = 24.dp

/** Write's centre across the pill row (Queue, Devices, Write, labelled, from the start). */
private const val WritePillFx = 0.72f

/** Where the wave progress bar runs on the phone (fractions of it), beside the previous button. */
private const val BarStartX = 0.255f
private const val BarEndX = 0.93f
private const val BarY = 0.79f

private const val DemoDurationMs = 214_000L
private const val DemoStartMs = 58_000L
private const val PlayheadTickMs = 250L

/**
 * Share cards: switch between Lyrics, About, and Note tabs and try different layouts and color tones.
 */
@Composable
internal fun ShareCardsDemo(playing: Boolean) {
    val album = DemoAlbums[0]
    val cover = demoCoverUrl(album)
    val lyrics = demoLyrics()
    val content = remember(cover, lyrics) {
        ShareContent(
            song = ShareSong(
                songId = "tip-song",
                title = DemoTrackTitles[0],
                artist = album.artist,
                coverArtUrl = cover,
                albumName = album.name,
                durationMs = DemoDurationMs,
            ),
            lyrics = LyricsSharePick(lines = lyrics.subList(1, 3), showTranslation = false),
            about = AboutSharePick(
                credits = listOf(ShareCredit(label = "Producer", value = album.artist, ai = false)), // i18n-allow: demo credit
                heading = "About", // i18n-allow: demo heading
                paragraph = "Recorded live to tape in a two-room studio overlooking the bay.", // i18n-allow: demo paragraph
            ),
            note = NoteSharePick(
                noteId = "tip-note",
                content = "The bass walks in right as the lights come on.", // i18n-allow: demo note
                positionMs = DemoStartMs,
                createdAt = 1_791_000_000_000L,
            ),
        )
    }
    var tab by remember { mutableStateOf(ShareTab.Lyrics) }
    var layout by remember { mutableStateOf(ShareLayout.LyricsPoster) }
    var tone by remember { mutableStateOf(ShareTone.Soft) }

    DemoPhone(playing = playing, script = {
        tab = ShareTab.Lyrics
        layout = ShareLayout.LyricsPoster
        tone = ShareTone.Soft
        delay(900)
        moveTo("shareSheet", fx = 0.5f, fy = 0.1f)
        tap {
            tab = ShareTab.About
            layout = content.resolveLayout(ShareTab.About, null) ?: ShareLayout.AboutReceipt
            tone = ShareTone.Paper
        }
        delay(1_200)
        moveTo("shareSheet", fx = 0.78f, fy = 0.1f)
        tap {
            tab = ShareTab.Note
            layout = content.resolveLayout(ShareTab.Note, null) ?: ShareLayout.NoteBig
            tone = ShareTone.Soft
        }
        delay(1_600)
    }) {
        DemoNowPlaying(playing = playing, positionMs = { DemoStartMs })
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            tonalElevation = 4.dp,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(top = SheetTopGap + 18.dp)
                .demoTarget("shareSheet"),
        ) {
            Box(modifier = Modifier.padding(top = 14.dp)) {
                CompositionLocalProvider(LocalShareLayoutStore provides ShareLayoutStore.InMemory()) {
                    ShareSheetBody(
                        content = content,
                        tabs = content.tabs,
                        tab = tab,
                        layout = layout,
                        format = LyricsShareFormat.Card,
                        tone = tone,
                        layers = remember { mutableMapOf() },
                        wide = false,
                        windowHeight = 640.dp,
                        navBottom = 12.dp,
                        title = "",
                        canSave = true,
                        saveStatus = SaveStatus.Idle,
                        sharing = false,
                        onTab = { next ->
                            tab = next
                            layout = content.resolveLayout(next, null) ?: layout
                        },
                        onLayout = { layout = it },
                        onFormat = {},
                        onTone = { tone = it },
                        onSave = {},
                        onShare = {},
                    )
                }
            }
        }
    }
}

/**
 * Long-press note: hold a note in Now Playing's Notes tab to edit it, align its timestamp to the
 * current second, or share it as a card.
 */
@Composable
internal fun LongPressNoteDemo(playing: Boolean) {
    var noteTime by remember { mutableStateOf("00:42") } // i18n-allow: demo timestamp
    var menuOpen by remember { mutableStateOf(false) }

    DemoPhone(playing = playing, script = {
        noteTime = "00:42" // i18n-allow: demo timestamp
        menuOpen = false
        delay(800)
        moveTo("npNoteCard")
        hold { menuOpen = true }
        lift()
        delay(900)
        moveTo("npNoteAlign")
        tap {
            noteTime = "00:58" // i18n-allow: demo timestamp
            menuOpen = false
        }
        delay(2_000)
    }) {
        DemoNowPlaying(playing = playing, positionMs = { DemoStartMs })
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            tonalElevation = 4.dp,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .demoTarget("npNoteCard")
                        .demoLongPress { menuOpen = true }
                        .handPointer(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(text = noteTime, style = MaterialTheme.typography.labelMedium)
                        Text(
                            text = "The guitar drops out right before the chorus", // i18n-allow: demo note
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
                AnimatedVisibility(visible = menuOpen) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Surface(
                            onClick = {
                                noteTime = "00:58" // i18n-allow: demo timestamp
                                menuOpen = false
                            },
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .demoTarget("npNoteAlign")
                                .handPointer(),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            ) {
                                Icon(imageVector = YoinSymbols.EditNote, contentDescription = null, modifier = Modifier.size(18.dp))
                                Text(text = stringResource(R.string.np_note_realign), style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
            }
        }
    }
}

/** Sing mode: tap the microphone button in full-screen lyrics and lower vocals with the vocal slider. */
@Composable
internal fun SingModeDemo(playing: Boolean) {
    var singActive by remember { mutableStateOf(false) }
    var vocalPos by remember { mutableFloatStateOf(0.85f) }
    val position by rememberDemoPlayhead(playing)

    DemoPhone(playing = playing, script = {
        singActive = false
        vocalPos = 0.85f
        delay(800)
        moveTo("singMicBtn")
        tap {
            singActive = true
            vocalPos = 0.25f
        }
        delay(2_200)
    }) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .statusBarsPadding()
                .padding(horizontal = 24.dp, vertical = 20.dp),
        ) {
            LyricsDisplay(
                lyrics = demoLyrics(),
                positionMs = { position },
                visibleLines = 7,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = 84.dp),
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(bottom = 16.dp),
            ) {
                FilledTonalIconToggleButton(
                    checked = singActive,
                    onCheckedChange = { singActive = it },
                    modifier = Modifier
                        .size(48.dp)
                        .demoTarget("singMicBtn")
                        .handPointer(),
                ) {
                    Icon(imageVector = YoinSymbols.Mic, contentDescription = null)
                }
                AnimatedVisibility(visible = singActive) {
                    SingVocalSlider(
                        level = VocalLevel(vocalPos),
                        onLevelChange = { vocalPos = it },
                        orientation = Orientation.Horizontal,
                        modifier = Modifier.width(156.dp),
                    )
                }
            }
        }
    }
}
