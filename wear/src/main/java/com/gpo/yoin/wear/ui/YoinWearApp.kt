package com.gpo.yoin.wear.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.TimeText
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import com.gpo.yoin.shared.wear.WearRatingSteps
import com.gpo.yoin.wear.ui.home.HomeActions
import com.gpo.yoin.wear.ui.home.HomeScreen
import com.gpo.yoin.wear.ui.nowplaying.NowPlayingActions
import com.gpo.yoin.wear.ui.rating.RatingScreen
import com.gpo.yoin.wear.ui.theme.ScaledToLargeRound
import com.gpo.yoin.wear.ui.theme.YoinWearTheme

private const val HOME = "home"
private const val RATING = "rating"

/**
 * The watch app: Home (Now Playing or Continue playing, then the memories) and rating mode over it. Rating
 * mode is its own destination so the system's swipe-to-dismiss leaves it like any Wear screen.
 */
@Composable
fun YoinWearApp(viewModel: WearViewModel = viewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val volume by viewModel.volume.collectAsStateWithLifecycle()
    val navController = rememberSwipeDismissableNavController()
    ScaledToLargeRound {
        YoinWearTheme(state.nowPlaying?.state?.seedArgb ?: state.continueCard?.item?.seedArgb) {
            AppScaffold(timeText = { TimeText() }) {
                SwipeDismissableNavHost(navController = navController, startDestination = HOME) {
                    composable(HOME) {
                        HomeScreen(
                            state = state,
                            volume = volume,
                            actions = HomeActions(
                                nowPlaying = NowPlayingActions(
                                    onTogglePlaying = viewModel::togglePlaying,
                                    onPrevious = viewModel::previous,
                                    onNext = viewModel::next,
                                    onRate = { navController.navigate(RATING) },
                                    onToggleFavorite = viewModel::toggleFavorite,
                                ),
                                onAdjustVolume = viewModel::adjustVolume,
                                onStartContinue = viewModel::startContinue,
                                onStartMemory = viewModel::startMemory,
                            ),
                        )
                    }
                    composable(RATING) {
                        val np = state.nowPlaying?.state
                        // Rating mode is about the song it opened on: if that one is gone, leave without saving.
                        val trackId = remember { np?.trackId }
                        val sameSong = np != null && np.trackId == trackId
                        LaunchedEffect(sameSong) { if (!sameSong) navController.popBackStack(HOME, inclusive = false) }
                        if (np == null || !sameSong) return@composable
                        YoinWearTheme(np.seedArgb) {
                            RatingScreen(
                                title = np.title,
                                initialTenths = WearRatingSteps.tenthsOf(np.rating),
                                onDone = { tenths ->
                                    viewModel.setRating(trackId, tenths)
                                    navController.popBackStack(HOME, inclusive = false)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}
