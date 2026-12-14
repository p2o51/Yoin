package com.gpo.yoin.wear.ui

import android.Manifest
import android.app.RemoteInput
import android.view.inputmethod.EditorInfo
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.foundation.pager.rememberPagerState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.TimeText
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import androidx.wear.input.RemoteInputIntentHelper
import androidx.wear.input.wearableExtender
import com.gpo.yoin.shared.wear.WearPlace
import com.gpo.yoin.shared.wear.WearRatingSteps
import com.gpo.yoin.wear.R
import com.gpo.yoin.wear.ongoing.PhoneChip
import com.gpo.yoin.wear.ui.home.HomeActions
import com.gpo.yoin.wear.ui.home.HomePages
import com.gpo.yoin.wear.ui.home.HomeScreen
import com.gpo.yoin.wear.ui.library.ProfilesScreen
import com.gpo.yoin.wear.ui.library.TrackListScreen
import com.gpo.yoin.wear.ui.nowplaying.NowPlayingActions
import com.gpo.yoin.wear.ui.place.HeadsetScreen
import com.gpo.yoin.wear.ui.place.PlaceScreen
import com.gpo.yoin.wear.ui.rating.RatingScreen
import com.gpo.yoin.wear.ui.theme.ScaledToLargeRound
import com.gpo.yoin.wear.ui.theme.YoinWearTheme
import kotlinx.coroutines.launch

private const val HOME = "home"
private const val RATING = "rating"
private const val PROFILES = "profiles"
private const val PLACE = "place"
private const val HEADSET = "headset"
private const val TRACKS = "tracks"
private const val NOTE_KEY = "yoin_note"

/**
 * The watch app: Home (song / player / library pages) with rating mode, the account list, an album's or
 * playlist's songs (the track list, from the Library) and (P2) the play-location choice and the
 * connect-headphones prompt over it, each its own destination so the system's swipe-to-dismiss leaves it like
 * any Wear screen. Home's pager and Library list live here, above the destinations, so leaving the track list
 * comes back to the Library page where it was.
 */
@Composable
fun YoinWearApp(viewModel: WearViewModel = viewModel(), openPlayer: Int = 0) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val volume by viewModel.volume.collectAsStateWithLifecycle()
    val navController = rememberSwipeDismissableNavController()
    val pagerState = rememberPagerState(initialPage = HomePages.PLAYER) { HomePages.COUNT }
    val libraryState = rememberTransformingLazyColumnState()
    var landOnPlayer by remember { mutableStateOf(false) }
    // The Yoin chip on the watch face (or, Wear OS 7.1+, the system's media chip) opened the app: the player.
    LaunchedEffect(openPlayer) {
        if (openPlayer > 0) {
            navController.popBackStack(HOME, inclusive = false)
            landOnPlayer = true
        }
    }
    PhoneChipPermission(
        phonePlaying = state.connected && state.playingOn == WearPlace.PHONE && state.nowPlaying?.state?.playing == true,
    )
    // Dictation for a quick note: the system's voice input (keyboard as its fallback). The note is anchored
    // where the song was when the user started speaking.
    val notePosition = remember { mutableStateOf<Long?>(null) }
    val dictation = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val text = result.data?.let(RemoteInput::getResultsFromIntent)?.getCharSequence(NOTE_KEY)?.toString()
        if (!text.isNullOrBlank()) viewModel.addNote(text, notePosition.value)
    }
    val notePrompt = stringResource(R.string.wear_note_prompt)
    // P2: a watch start with no headphones asks to connect some (Wear media guidelines), once per wait.
    val waitingForHeadset = state.watch?.waitingForHeadset == true
    LaunchedEffect(waitingForHeadset) {
        if (waitingForHeadset && navController.currentDestination?.route != HEADSET) navController.navigate(HEADSET)
    }
    ScaledToLargeRound {
        YoinWearTheme(state.nowPlaying?.state?.seedArgb ?: state.continueCard?.item?.seedArgb) {
            AppScaffold(timeText = { TimeText() }) {
                SwipeDismissableNavHost(navController = navController, startDestination = HOME) {
                    composable(HOME) {
                        HomeScreen(
                            state = state,
                            volume = volume,
                            pagerState = pagerState,
                            libraryState = libraryState,
                            landOnPlayer = landOnPlayer,
                            onLanded = { landOnPlayer = false },
                            actions = HomeActions(
                                nowPlaying = NowPlayingActions(
                                    onTogglePlaying = viewModel::togglePlaying,
                                    onPrevious = viewModel::previous,
                                    onNext = viewModel::next,
                                    onRate = { navController.navigate(RATING) },
                                    onToggleFavorite = viewModel::toggleFavorite,
                                    onChoosePlace = { navController.navigate(PLACE) },
                                ),
                                onChoosePlace = viewModel::choosePlace,
                                onAdjustVolume = viewModel::adjustVolume,
                                onStartContinue = viewModel::startContinue,
                                onOpenLibraryItem = { item ->
                                    viewModel.openLibraryItem(item)
                                    navController.navigate(TRACKS)
                                },
                                onOpenMemory = { memory ->
                                    viewModel.openMemory(memory)
                                    navController.navigate(TRACKS)
                                },
                                onAddNote = {
                                    notePosition.value = viewModel.notePosition()
                                    val input = RemoteInput.Builder(NOTE_KEY)
                                        .setLabel(notePrompt)
                                        .wearableExtender {
                                            setEmojisAllowed(false)
                                            setInputActionType(EditorInfo.IME_ACTION_DONE)
                                        }
                                        .build()
                                    val intent = RemoteInputIntentHelper.createActionRemoteInputIntent()
                                    RemoteInputIntentHelper.putRemoteInputsExtra(intent, listOf(input))
                                    dictation.launch(intent)
                                },
                                onOpenProfiles = { navController.navigate(PROFILES) },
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
                    composable(TRACKS) {
                        val browse by viewModel.browse.collectAsStateWithLifecycle()
                        DisposableEffect(Unit) {
                            val opened = viewModel.browse.value?.item
                            onDispose { viewModel.closeList(opened) }
                        }
                        val shown = browse ?: return@composable
                        YoinWearTheme(shown.item.seedArgb ?: state.nowPlaying?.state?.seedArgb) {
                            TrackListScreen(
                                browse = shown,
                                starting = state.starting,
                                notice = state.notice,
                                place = state.nextPlace.takeIf { state.canChoosePlace },
                                currentTrackId = state.nowPlaying?.state?.trackId,
                                onRetry = viewModel::retryList,
                                onPlay = { trackId, shuffle ->
                                    viewModel.playFromList(trackId, shuffle) {
                                        // Started: to the player, like Spotify's watch app.
                                        landOnPlayer = true
                                        navController.popBackStack(HOME, inclusive = false)
                                    }
                                },
                            )
                        }
                    }
                    composable(PLACE) {
                        YoinWearTheme(state.nowPlaying?.state?.seedArgb) {
                            PlaceScreen(
                                state = state,
                                onChoose = { place ->
                                    viewModel.choosePlace(place)
                                    navController.popBackStack(HOME, inclusive = false)
                                },
                                onChooseOutput = viewModel::chooseOutput,
                            )
                        }
                    }
                    composable(HEADSET) {
                        // Headphones connected (it plays now), or the watch session ended: nothing left to ask.
                        val waiting = state.watch?.waitingForHeadset == true
                        LaunchedEffect(waiting) { if (!waiting) navController.popBackStack(HOME, inclusive = false) }
                        HeadsetScreen(
                            phoneReachable = state.connected,
                            onConnect = viewModel::chooseOutput,
                            onPlayOnPhone = { viewModel.choosePlace(WearPlace.PHONE) },
                            onUseSpeaker = viewModel::allowSpeaker,
                        )
                    }
                    composable(PROFILES) {
                        ProfilesScreen(
                            profiles = state.profiles,
                            switchingTo = state.switchingTo,
                            connected = state.connected,
                            onSwitch = { profile ->
                                viewModel.switchProfile(profile.id) { switched ->
                                    if (switched) navController.popBackStack(HOME, inclusive = false)
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

/**
 * The Yoin chip ([PhoneChip]) needs POST_NOTIFICATIONS (API 33+). Asked once, the first time the app is open
 * while the phone plays — the moment the chip means something; denied, there is no chip and nothing else
 * changes. Whenever the phone starts playing with the app open, the chip is brought up to date.
 */
@Composable
private fun PhoneChipPermission(phonePlaying: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) scope.launch { PhoneChip.refresh(context) }
    }
    LaunchedEffect(phonePlaying) {
        if (!phonePlaying) return@LaunchedEffect
        if (PhoneChip.needsPermission(context)) {
            if (PhoneChip.firstAsk(context)) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            PhoneChip.refresh(context)
        }
    }
}
