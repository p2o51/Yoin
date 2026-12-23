package com.gpo.yoin.ui.tips

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Surface
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.gpo.yoin.ui.notes.editor.NoteEditCard
import com.gpo.yoin.ui.notes.editor.NoteEditorState
import com.gpo.yoin.ui.notes.editor.noteEditCardColors
import com.gpo.yoin.ui.nowplaying.NowPlayingStageProgress
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.luminance
import com.gpo.yoin.ui.nowplaying.LocalCoverDarkScheme
import com.gpo.yoin.ui.nowplaying.LocalCoverField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.gpo.yoin.data.local.SongNote
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.player.PlayMode
import com.gpo.yoin.shared.sing.SingGainCurve
import com.gpo.yoin.player.sing.SingMode
import com.gpo.yoin.player.sing.VocalLevel
import com.gpo.yoin.ui.nowplaying.AboutUiState
import com.gpo.yoin.ui.nowplaying.AskBarState
import com.gpo.yoin.ui.nowplaying.LocalNowPlayingSing
import com.gpo.yoin.ui.nowplaying.NowPlayingDetailPage
import com.gpo.yoin.ui.nowplaying.NowPlayingScreen
import com.gpo.yoin.ui.nowplaying.NowPlayingSingUi
import com.gpo.yoin.ui.nowplaying.NowPlayingStageMode
import com.gpo.yoin.ui.nowplaying.NowPlayingUiState
import kotlinx.coroutines.delay

/*
 * Now Playing's own tips on the real Now Playing screen (NowPlayingScreen), not a stand-in: the full-screen
 * lyrics with their keys for Sing, the Note page for a note's menu.
 */

/**
 * Sing: on the full-screen lyrics the microphone is the first key; a tap and it opens into the vocal
 * capsule, its fill down low — the vocals turned down — while the rating bar beside the cover turns into
 * the same vocal bar and the heart into the mic that ends it. The lyrics roll on, the line to sing lit.
 */
@Composable
internal fun SingModeDemo(playing: Boolean) {
    var mode by remember { mutableStateOf<SingMode>(SingMode.Off) }
    var level by remember { mutableStateOf(VocalLevel(1f)) }
    val position by rememberDemoPlayhead(playing)
    // The camera: 0 the whole screen, 1 close on the lyrics' foot (the lit line, the title, the keys).
    val zoom = remember { Animatable(0f) }
    val zoomSpec = YoinMotion.slowSpatialSpec<Float>(YoinMotionRole.Standard)
    DemoPhone(playing = playing, script = {
        mode = SingMode.Off
        level = VocalLevel(1f)
        zoom.snapTo(0f)
        delay(1_100)
        moveTo(SingMicFx, SingMicFy)
        delay(300)
        tap { mode = SingMode.Preparing(null) }
        lift()
        // In close while the mic gets ready, so the capsule opens large.
        zoom.animateTo(1f, zoomSpec)
        mode = SingMode.Ready
        delay(700)
        // The vocals go down: the capsule's fill slides from all the way to the 12% Sing starts at.
        val drop = Animatable(1f)
        drop.animateTo(SingGainCurve.DEFAULT_POSITION, tween(1_400)) { level = VocalLevel(value) }
        delay(2_200)
        zoom.animateTo(0f, zoomSpec)
        delay(900)
    }) {
        val sing = NowPlayingSingUi(
            mode = mode,
            vocalLevel = level,
            isSupported = true,
            onEnter = {
                mode = SingMode.Ready
                level = VocalLevel(SingGainCurve.DEFAULT_POSITION)
            },
            onExit = { mode = SingMode.Off },
            onSetVocalLevel = { level = VocalLevel(it) },
        )
        CompositionLocalProvider(LocalNowPlayingSing provides sing) {
            DemoNowPlayingScreen(
                playing = playing,
                positionMs = { position },
                stageMode = NowPlayingStageMode.Expanded,
                detailPage = NowPlayingDetailPage.Lyrics,
                modifier = Modifier.graphicsLayer {
                    val s = 1f + (SingZoom - 1f) * zoom.value
                    scaleX = s
                    scaleY = s
                    transformOrigin = SingZoomOrigin
                },
            )
        }
    }
}

/**
 * The real Now Playing screen over the demo song, at [stageMode] on [detailPage]. Focus stays out unless [focusInk]
 * (its demo, TipFocusGesturesScene.kt, brings the stage's own progress too).
 */
@Composable
internal fun DemoNowPlayingScreen(
    playing: Boolean,
    positionMs: () -> Long,
    stageMode: NowPlayingStageMode,
    detailPage: NowPlayingDetailPage,
    notes: List<SongNote> = emptyList(),
    modifier: Modifier = Modifier,
    starred: MutableState<Boolean> = remember { mutableStateOf(true) },
    onAddToPlaylist: () -> Unit = {},
    focusInk: Boolean = false,
    stageProgress: NowPlayingStageProgress? = null,
    onStageModeChange: (NowPlayingStageMode) -> Unit = {},
    onDismiss: () -> Unit = {},
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    about: AboutUiState = AboutUiState.Idle,
    ask: AskBarState = AskBarState.Idle,
    onAskFocus: () -> Unit = {},
    onAskCollapse: () -> Unit = {},
) {
    val album = DemoAlbums[0]
    val cover = demoCoverUrl(album)
    val lyrics = demoLyrics()
    val state = remember(playing, cover, lyrics, starred.value) {
        NowPlayingUiState.Playing(
            songTitle = DemoTrackTitles[0],
            artist = album.artist,
            albumName = album.name,
            coverArtUrl = cover,
            isPlaying = playing,
            durationMs = DemoDurationMs,
            songId = DemoSongId,
            rating = 8.2f,
            isStarred = starred.value,
            lyrics = lyrics,
            showLyricsTranslation = false,
            lyricsActionInFlight = null,
            lyricsLoading = false,
            queue = emptyList(),
            currentQueueIndex = 0,
            playMode = PlayMode.RepeatAll,
            albumId = null,
            artistId = null,
            activityContext = ActivityContext.Album(albumId = "tip-album", albumName = album.name),
            formatTags = DemoFormatTags,
        )
    }
    // The screen in the cover's colours, as the playback theme hands Now Playing its room.
    val room = rememberDemoCoverRoom(album.cover)
    val base = MaterialTheme.colorScheme
    val dark = base.surface.luminance() < 0.5f
    DemoDetailHost {
        MaterialTheme(colorScheme = room?.let { if (dark) it.dark else it.light } ?: base) {
        CompositionLocalProvider(
            LocalCoverDarkScheme provides room?.dark,
            LocalCoverField provides room?.field,
        ) {
        NowPlayingScreen(
            uiState = state,
            positionMs = positionMs,
            bufferedMs = { DemoDurationMs },
            hasAudioSpectrum = false,
            onTogglePlayPause = {},
            onSkipNext = {},
            onSkipPrevious = {},
            onSeek = {},
            onRatingChange = {},
            onToggleFavorite = { starred.value = !starred.value },
            onAddCurrentToPlaylist = onAddToPlaylist,
            onSkipToQueueItem = {},
            stageMode = stageMode,
            detailPage = detailPage,
            notesState = notes,
            aboutUiState = about,
            askState = ask,
            onAskBarFocused = onAskFocus,
            onAskBarCollapseRequested = onAskCollapse,
            // Only the Focus demo goes into focus. Prepared at rest, the Focus v15 stage decoded the cover, laid out
            // the lyrics and filled a pool texture on threads of its own, its frame loop running until they
            // were done: the demo's frames after it landed wherever that left them (a different hold ring and
            // note sheet from run to run in the goldens), and every demo phone paid for a stage it never shows.
            focusInk = focusInk,
            stageProgress = stageProgress,
            onStageModeChange = onStageModeChange,
            onDismiss = onDismiss,
            sharedTransitionScope = sharedTransitionScope,
            animatedVisibilityScope = animatedVisibilityScope,
            modifier = modifier.fillMaxSize(),
        )
        }
        }
    }
}

internal const val DemoSongId = "subsonic:tip-song"

/** Where the full-screen lyrics' microphone key sits on the demo screen (fractions of it). */
private const val SingMicFx = 0.15f
private const val SingMicFy = 0.9f

/** The close-up on the lyrics' foot: how near, and the point it closes in on (beside the mic key). */
private const val SingZoom = 1.45f
private val SingZoomOrigin = TransformOrigin(0.04f, 0.97f)


/**
 * A note's menu: on Now Playing's Note page a long press on a note (the ring fills) brings up the note menu
 * — its words to edit, Delete, Align to now with the playhead's moment, Done, and Share in the corner. A
 * tap on Align to now files the note at this second: the sheet goes and the note's time on the page reads it.
 */
@Composable
internal fun LongPressNoteDemo(playing: Boolean) {
    val position by rememberDemoPlayhead(playing)
    val notes = remember { mutableStateListOf<SongNote>().apply { addAll(demoSongNotes()) } }
    var menu by remember { mutableStateOf(false) }
    val held = notes.first { it.id == DemoHeldNoteId }
    DemoPhone(playing = playing, script = {
        menu = false
        notes.clear()
        notes.addAll(demoSongNotes())
        delay(1_000)
        moveTo(HeldNoteFx, HeldNoteFy)
        delay(250)
        hold { menu = true }
        delay(600)
        moveTo("noteMenu", fx = AlignFx, fy = AlignFy)
        delay(450)
        tap {
            val i = notes.indexOfFirst { it.id == DemoHeldNoteId }
            notes[i] = notes[i].copy(positionMs = position / 1_000L * 1_000L)
            menu = false
        }
        lift()
        delay(3_000)
    }) {
        DemoNowPlayingScreen(
            playing = playing,
            positionMs = { position },
            stageMode = NowPlayingStageMode.Expanded,
            detailPage = NowPlayingDetailPage.Note,
            notes = notes.sortedBy { it.positionMs },
        )
        // The page's own long press opens the menu in a window of its own: here the phone's sheet opens instead.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.62f)
                .demoLongPress { menu = true },
        )
        DemoNoteMenuSheet(
            open = menu,
            note = held,
            positionMs = { position },
            onDismiss = { menu = false },
            onAlign = { at ->
                val i = notes.indexOfFirst { it.id == DemoHeldNoteId }
                notes[i] = notes[i].copy(positionMs = at)
                menu = false
            },
        )
    }
}

/** NoteMenuSheet's body (the real note menu, [NoteEditCard]) in a sheet of the phone's own. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BoxScope.DemoNoteMenuSheet(
    open: Boolean,
    note: SongNote,
    positionMs: () -> Long,
    onDismiss: () -> Unit,
    onAlign: (Long) -> Unit,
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
            modifier = Modifier.fillMaxWidth().demoSheetFoot(MaterialTheme.colorScheme.surfaceContainerLow),
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                BottomSheetDefaults.DragHandle()
                val editor = remember(note.id, note.content) { NoteEditorState(note.content) }
                val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                NoteEditCard(
                    editor = editor,
                    positionMs = note.positionMs,
                    colors = noteEditCardColors(),
                    canDelete = true,
                    autoFocus = false,
                    onDelete = onDismiss,
                    onDone = { onDismiss() },
                    nowMs = positionMs,
                    onAlignToNow = { _, at -> onAlign(at) },
                    onShare = onDismiss,
                    modifier = Modifier
                        .padding(start = 16.dp, end = 16.dp, bottom = 16.dp + navBottom)
                        .demoTarget("noteMenu"),
                )
            }
        }
    }
}

/** The demo song's notes, on its timeline; the second is the one held. */
internal fun demoSongNotes(): List<SongNote> = listOf(
    demoSongNote("tip-n0", "Streetlights in the intro, so quiet", 14_000L), // i18n-allow: demo note words
    demoSongNote(DemoHeldNoteId, "The guitar drops out right before the chorus", 42_000L), // i18n-allow: demo note words
    demoSongNote("tip-n2", "Harbour lights, the whole way home", 96_000L), // i18n-allow: demo note words
    demoSongNote("tip-n3", "That last chord holds forever", 188_000L), // i18n-allow: demo note words
)

private fun demoSongNote(id: String, words: String, atMs: Long) = SongNote(
    id = id,
    trackId = DemoSongId,
    content = words,
    createdAt = atMs,
    updatedAt = atMs,
    title = DemoTrackTitles[0],
    artist = DemoAlbums[0].artist,
    positionMs = atMs,
)

private const val DemoHeldNoteId = "tip-n1"

/** Where the held note sits on the Note page, and Align to now inside the menu's card (fractions). */
private const val HeldNoteFx = 0.5f
private const val HeldNoteFy = 0.28f
private const val AlignFx = 0.5f
private const val AlignFy = 0.86f
