package com.gpo.yoin.wear.ui.home

import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalView
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnState
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.foundation.pager.PagerState
import androidx.wear.compose.foundation.pager.VerticalPager
import androidx.wear.compose.foundation.pager.rememberPagerState
import androidx.wear.compose.material3.AnimatedPage
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.VerticalPageIndicator
import androidx.wear.compose.material3.VerticalPagerScaffold
import com.gpo.yoin.shared.wear.WearContinue
import com.gpo.yoin.shared.wear.WearMemory
import com.gpo.yoin.shared.wear.WearPlace
import com.gpo.yoin.wear.data.NowPlayingCard
import com.gpo.yoin.wear.data.WearUiState
import com.gpo.yoin.wear.ui.VolumeLevel
import com.gpo.yoin.wear.ui.components.crownInput
import com.gpo.yoin.wear.ui.components.watchUsable
import com.gpo.yoin.wear.ui.components.stepTick
import com.gpo.yoin.wear.ui.library.LibraryPage
import com.gpo.yoin.wear.ui.nowplaying.NowPlayingActions
import com.gpo.yoin.wear.ui.nowplaying.NowPlayingPage
import com.gpo.yoin.wear.ui.nowplaying.PlaceInfo
import com.gpo.yoin.wear.ui.nowplaying.PlaybackTimeText
import com.gpo.yoin.wear.ui.nowplaying.rememberPlaybackNow
import com.gpo.yoin.wear.ui.song.SongPage
import com.gpo.yoin.wear.ui.theme.YoinWearTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Home's three pages, top to bottom; the app opens on [PLAYER]. */
object HomePages {
    const val SONG = 0
    const val PLAYER = 1
    const val LIBRARY = 2
    const val COUNT = 3
}

/** Everything Home can do. */
class HomeActions(
    val nowPlaying: NowPlayingActions = NowPlayingActions(),
    val onAdjustVolume: (Int) -> Unit = {},
    val onStartContinue: () -> Unit = {},
    /** A Library item or memory opens its songs (the track list). */
    val onOpenLibraryItem: (WearContinue) -> Unit = {},
    val onOpenMemory: (WearMemory) -> Unit = {},
    val onAddNote: () -> Unit = {},
    val onOpenProfiles: () -> Unit = {},
    /** P2: the 「手机 | 手表」 switch on Continue and the Library page. */
    val onChoosePlace: (WearPlace) -> Unit = {},
)

/**
 * Home, a vertical pager laid out like Spotify's watch app (owner, 2026-11-30): the song on top (its rating
 * and notes), the player in the middle — where the app opens; Continue playing when the phone has nothing
 * loaded — and the Library at the bottom (the account switcher, recents, Memories). The pages keep their places
 * whatever plays, so a swipe always lands where it did. The crown: the phone's volume on the player, the list
 * on the Library page, the pages elsewhere.
 */
@Composable
fun HomeScreen(
    state: WearUiState,
    volume: VolumeLevel?,
    actions: HomeActions,
    modifier: Modifier = Modifier,
    pagerState: PagerState = rememberPagerState(initialPage = HomePages.PLAYER) { HomePages.COUNT },
    libraryState: TransformingLazyColumnState = rememberTransformingLazyColumnState(),
    crownEnabled: Boolean = true,
    volumeShownInitially: Boolean = false,
    nowMs: (() -> Long)? = null,
    /** Turn to the player (a start from the track list landed); [onLanded] once there. */
    landOnPlayer: Boolean = false,
    onLanded: () -> Unit = {},
) {
    val focus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    // The volume is shown while the crown turns it (or the output key asks), and a moment after.
    var volumeTurns by remember { mutableIntStateOf(if (volumeShownInitially) 1 else 0) }
    var volumeShown by remember { mutableStateOf(volumeShownInitially) }
    LaunchedEffect(volumeTurns) {
        if (volumeTurns == 0 || volumeShownInitially) return@LaunchedEffect
        volumeShown = true
        delay(VOLUME_SHOWN_MS)
        volumeShown = false
    }
    val crown = if (crownEnabled) {
        Modifier.crownInput(focus) { pixels, steps ->
            val page = pagerState.currentPage
            when {
                page == HomePages.PLAYER && state.nowPlaying != null -> if (steps != 0) {
                    view.stepTick()
                    actions.onAdjustVolume(steps)
                    volumeTurns++
                }
                // At the list's top, turning back leaves for the player.
                page == HomePages.LIBRARY && (pixels > 0f || libraryState.canScrollBackward) ->
                    scope.launch { libraryState.scrollBy(pixels) }
                steps != 0 -> {
                    val target = (page + steps.coerceIn(-1, 1)).coerceIn(0, HomePages.COUNT - 1)
                    scope.launch { pagerState.animateScrollToPage(target) }
                }
            }
        }
    } else {
        Modifier
    }
    // P2: a start on the watch (from Continue) lands on its player, like Spotify's watch app. Only on the change:
    // coming back from the track list (a swipe) to a watch that already played must stay on the Library.
    val playingOnWatch = state.playingOn == WearPlace.WATCH
    var seenOnWatch by rememberSaveable { mutableStateOf(playingOnWatch) }
    LaunchedEffect(playingOnWatch) {
        if (playingOnWatch && !seenOnWatch && pagerState.currentPage == HomePages.LIBRARY) {
            pagerState.animateScrollToPage(HomePages.PLAYER)
        }
        seenOnWatch = playingOnWatch
    }
    LaunchedEffect(landOnPlayer) {
        if (landOnPlayer) {
            pagerState.scrollToPage(HomePages.PLAYER)
            onLanded()
        }
    }
    val pageActions = actions.withVolume { volumeTurns++ }
    Box(modifier.fillMaxSize().then(crown)) {
        VerticalPagerScaffold(
            pagerState = pagerState,
            pageIndicator = { VerticalPageIndicator(pagerState) },
        ) {
            VerticalPager(state = pagerState, rotaryScrollableBehavior = null) { page ->
                AnimatedPage(pageIndex = page, pagerState = pagerState) {
                    HomePage(page, state, volume, volumeShown, pageActions, libraryState, nowMs)
                }
            }
        }
    }
}

private fun HomeActions.withVolume(show: () -> Unit) = HomeActions(
    nowPlaying = NowPlayingActions(
        onTogglePlaying = nowPlaying.onTogglePlaying,
        onPrevious = nowPlaying.onPrevious,
        onNext = nowPlaying.onNext,
        onRate = nowPlaying.onRate,
        onToggleFavorite = nowPlaying.onToggleFavorite,
        onShowVolume = {
            nowPlaying.onShowVolume()
            show()
        },
        onChoosePlace = nowPlaying.onChoosePlace,
    ),
    onAdjustVolume = onAdjustVolume,
    onStartContinue = onStartContinue,
    onOpenLibraryItem = onOpenLibraryItem,
    onOpenMemory = onOpenMemory,
    onAddNote = onAddNote,
    onOpenProfiles = onOpenProfiles,
    onChoosePlace = onChoosePlace,
)

@Composable
private fun HomePage(
    page: Int,
    state: WearUiState,
    volume: VolumeLevel?,
    volumeShown: Boolean,
    actions: HomeActions,
    libraryState: TransformingLazyColumnState,
    nowMs: (() -> Long)?,
) {
    val nowPlaying = state.nowPlaying
    val seed = nowPlaying?.state?.seedArgb ?: state.continueCard?.item?.seedArgb
    when (page) {
        HomePages.SONG -> ScreenScaffold {
            YoinWearTheme(seed) {
                SongPage(
                    nowPlaying = nowPlaying?.state,
                    status = state.status,
                    notice = state.notice,
                    onRate = actions.nowPlaying.onRate,
                    onAddNote = actions.onAddNote,
                )
            }
        }
        HomePages.LIBRARY -> YoinWearTheme(seed) {
            LibraryPage(
                state = state,
                listState = libraryState,
                onOpenProfiles = actions.onOpenProfiles,
                onOpen = actions.onOpenLibraryItem,
                onOpenMemory = actions.onOpenMemory,
                onChoosePlace = actions.onChoosePlace,
                nowMs = nowMs?.invoke() ?: System.currentTimeMillis(),
            )
        }
        else -> PlayerPage(nowPlaying, nowMs) { now ->
            val continueCard = state.continueCard
            when {
                nowPlaying != null -> YoinWearTheme(nowPlaying.state.seedArgb) {
                    NowPlayingPage(
                        card = nowPlaying,
                        status = state.status,
                        notice = state.notice,
                        volume = volume,
                        volumeShown = volumeShown,
                        actions = actions.nowPlaying,
                        now = now,
                        place = PlaceInfo(state.playingOn, state.canChoosePlace, state.watch),
                    )
                }
                continueCard != null -> YoinWearTheme(continueCard.item.seedArgb) {
                    ContinuePage(
                        card = continueCard,
                        status = state.status,
                        notice = state.notice,
                        starting = state.starting,
                        onPlay = actions.onStartContinue,
                        place = state.nextPlace.takeIf { state.canChoosePlace },
                        watchUsable = state.readiness.watchUsable,
                        onChoosePlace = actions.onChoosePlace,
                    )
                }
                else -> YoinWearTheme(null) { EmptyPage(state.status, state.notice) }
            }
        }
    }
}

/**
 * The player page's scaffold: with a song, the top of the dial shows where it is ("1:23 / 4:56") in place of the
 * clock, on the same clock as the ring; Continue playing and the empty page keep the time.
 */
@Composable
private fun PlayerPage(
    nowPlaying: NowPlayingCard?,
    nowMs: (() -> Long)?,
    content: @Composable (now: State<Long>) -> Unit,
) {
    val now = rememberPlaybackNow(nowPlaying?.state, nowMs)
    val timeText: (@Composable () -> Unit)? = nowPlaying?.let { card -> { PlaybackTimeText(card.state, now) } }
    ScreenScaffold(timeText = timeText) { content(now) }
}

private const val VOLUME_SHOWN_MS = 1_500L
