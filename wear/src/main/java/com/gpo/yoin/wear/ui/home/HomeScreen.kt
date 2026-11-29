package com.gpo.yoin.wear.ui.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.wear.compose.foundation.pager.PagerState
import androidx.wear.compose.foundation.pager.VerticalPager
import androidx.wear.compose.foundation.pager.rememberPagerState
import androidx.wear.compose.material3.AnimatedPage
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.VerticalPageIndicator
import androidx.wear.compose.material3.VerticalPagerScaffold
import com.gpo.yoin.shared.wear.WearMemory
import com.gpo.yoin.wear.data.WearUiState
import com.gpo.yoin.wear.ui.VolumeLevel
import com.gpo.yoin.wear.ui.components.crownSteps
import com.gpo.yoin.wear.ui.nowplaying.NowPlayingActions
import com.gpo.yoin.wear.ui.nowplaying.NowPlayingPage
import com.gpo.yoin.wear.ui.theme.YoinWearTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Everything Home can do. */
class HomeActions(
    val nowPlaying: NowPlayingActions = NowPlayingActions(),
    val onAdjustVolume: (Int) -> Unit = {},
    val onStartContinue: () -> Unit = {},
    val onStartMemory: (WearMemory) -> Unit = {},
)

/**
 * Home (A′): one thing on the first page — Now Playing when the phone has a song loaded, else Continue
 * playing — and the memories one page each below it. The crown turns the volume on Now Playing (the
 * default, owner A′) and moves between pages elsewhere.
 */
@Composable
fun HomeScreen(
    state: WearUiState,
    volume: VolumeLevel?,
    actions: HomeActions,
    modifier: Modifier = Modifier,
    pagerState: PagerState = rememberPagerState { 1 + state.memories.size },
    crownEnabled: Boolean = true,
    volumeShownInitially: Boolean = false,
    nowMs: (() -> Long)? = null,
) {
    val focus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    // Volume shown while the crown turns it, and a moment after (mock 4).
    var volumeTurns by remember { mutableIntStateOf(if (volumeShownInitially) 1 else 0) }
    var volumeShown by remember { mutableStateOf(volumeShownInitially) }
    LaunchedEffect(volumeTurns) {
        if (volumeTurns == 0 || volumeShownInitially) return@LaunchedEffect
        volumeShown = true
        delay(VOLUME_SHOWN_MS)
        volumeShown = false
    }
    val crown = if (crownEnabled) {
        Modifier.crownSteps(focus) { steps ->
            if (pagerState.currentPage == 0 && state.nowPlaying != null) {
                actions.onAdjustVolume(steps)
                volumeTurns++
            } else {
                val target = (pagerState.currentPage + steps.coerceIn(-1, 1)).coerceIn(0, pagerState.pageCount - 1)
                scope.launch { pagerState.animateScrollToPage(target) }
            }
        }
    } else {
        Modifier
    }
    Box(modifier.fillMaxSize().then(crown)) {
        VerticalPagerScaffold(
            pagerState = pagerState,
            // One page (no memories yet): no indicator for a pager that doesn't page.
            pageIndicator = { if (pagerState.pageCount > 1) VerticalPageIndicator(pagerState) },
        ) {
            VerticalPager(state = pagerState, rotaryScrollableBehavior = null) { page ->
                AnimatedPage(pageIndex = page, pagerState = pagerState) {
                    ScreenScaffold(timeText = if (page == 0 && state.nowPlaying != null) ({}) else null) {
                        HomePage(page, state, volume, volumeShown, actions, nowMs)
                    }
                }
            }
        }
    }
}

@Composable
private fun HomePage(
    page: Int,
    state: WearUiState,
    volume: VolumeLevel?,
    volumeShown: Boolean,
    actions: HomeActions,
    nowMs: (() -> Long)?,
) {
    if (page > 0) {
        val card = state.memories.getOrNull(page - 1) ?: return
        YoinWearTheme(card.memory.seedArgb) {
            MemoryPage(
                card = card,
                status = state.status,
                notice = state.notice,
                starting = state.starting,
                onPlay = { actions.onStartMemory(card.memory) },
                nowMs = nowMs?.invoke() ?: System.currentTimeMillis(),
            )
        }
        return
    }
    val nowPlaying = state.nowPlaying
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
                nowMs = nowMs,
            )
        }
        continueCard != null -> YoinWearTheme(continueCard.item.seedArgb) {
            ContinuePage(
                card = continueCard,
                status = state.status,
                notice = state.notice,
                starting = state.starting,
                onPlay = actions.onStartContinue,
            )
        }
        else -> YoinWearTheme(null) { EmptyPage(state.status, state.notice) }
    }
}

private const val VOLUME_SHOWN_MS = 1_500L
