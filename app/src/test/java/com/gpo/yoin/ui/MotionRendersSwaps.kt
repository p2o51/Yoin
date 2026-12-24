package com.gpo.yoin.ui

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.model.YoinDevice
import com.gpo.yoin.data.profile.ProfileManager.SwitchState
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.data.sync.CloudDeviceFiles
import com.gpo.yoin.golden.Goldens
import com.gpo.yoin.player.PlayMode
import com.gpo.yoin.ui.component.DeviceRow
import com.gpo.yoin.ui.component.DeviceStatusDlnaProtocols
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.ui.component.NoteDraftState
import com.gpo.yoin.ui.desktop.DesktopFocus
import com.gpo.yoin.ui.desktop.DesktopNowPlayingPages
import com.gpo.yoin.ui.experience.ProvidePreviewWindow
import com.gpo.yoin.ui.home.HomeContent
import com.gpo.yoin.ui.home.HomeUiState
import com.gpo.yoin.ui.nowplaying.AboutUiState
import com.gpo.yoin.ui.nowplaying.LyricLine
import com.gpo.yoin.ui.nowplaying.NowPlayingScreen
import com.gpo.yoin.ui.nowplaying.NowPlayingUiState
import com.gpo.yoin.ui.settings.ProfileSwitchOverlay
import com.gpo.yoin.ui.settings.backup.PlaylistBackupScreen
import com.gpo.yoin.ui.settings.backup.PlaylistBackupUiState
import com.gpo.yoin.ui.settings.backup.previewBackup
import com.gpo.yoin.ui.settings.sync.CloudDataLoad
import com.gpo.yoin.ui.settings.sync.CloudFilesPage
import com.gpo.yoin.ui.settings.sync.CloudSyncSamples
import com.gpo.yoin.ui.settings.sync.TransferAccountUi
import com.gpo.yoin.ui.settings.sync.TransferActions
import com.gpo.yoin.ui.settings.sync.TransferFlow
import com.gpo.yoin.ui.settings.sync.TransferSamples
import com.gpo.yoin.ui.settings.sync.TransferStep
import com.gpo.yoin.ui.settings.sync.TransferUiState
import com.gpo.yoin.ui.theme.ProvideYoinMotionRole
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinTheme
import java.io.File
import java.util.Locale
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Review renders of the swaps that no film shows (not a check: skipped unless YOIN_RENDER_OUT names a folder):
 * `<YOIN_RENDER_OUT>/<spot>/<spot>-NN.png`, a frame every 16 ms, 00 being the rest before the change.
 *
 * `YOIN_RENDER_OUT=/path ./gradlew :app:testDebugUnitTest --tests '*MotionRendersSwaps'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-w400dp-h800dp-notnight-mdpi")
class MotionRendersSwaps {

    @get:Rule
    val rule = createComposeRule()

    private val out: File? = Goldens.renderOut("MotionSwaps")

    @Test fun deviceStatus() {
        var connected by mutableStateOf(false)
        spot("device-status", {
            Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val back = "Tap to switch back".takeIf { connected }
                DeviceRow(YoinDevice.LocalPlayback(isActive = !connected, statusText = back), busy = false, onClick = {})
                val status = if (connected) "Connected" else DeviceStatusDlnaProtocols
                DeviceRow(YoinDevice.Dlna("d", "Living room", isActive = connected, statusText = status), busy = false, onClick = {})
            }
        }) { connected = true }
    }

    @Test fun switchDone() = switch("switch-done", SwitchState.Idle)

    @Test fun switchFails() = switch("switch-fails", SwitchState.Error("b", "The server did not answer in time."))

    private fun switch(name: String, to: SwitchState) {
        var state: SwitchState by mutableStateOf(SwitchState.Switching("b", SwitchState.Stage.Connecting))
        spot(name, {
            ProfileSwitchOverlay(state, activeName = "Home server".takeIf { state is SwitchState.Switching }, onDismissError = {})
        }) { state = to }
    }

    @Test fun homeErrorComes() = home("home-error-comes", HomeUiState.Loading, HomeUiState.Error("Couldn't reach the server"))

    @Test fun homeErrorGoes() = home("home-error-goes", HomeUiState.Error("Couldn't reach the server"), HomeUiState.Loading)

    private fun home(name: String, from: HomeUiState, to: HomeUiState) {
        var state by mutableStateOf(from)
        spot(name, {
            HomeContent(
                uiState = state,
                isPlaying = false,
                activeSongId = null,
                onNavigateToSettings = {},
                onNavigateToMemories = {},
                onAlbumClick = { _, _ -> },
                onArtistClick = {},
                onPlaylistClick = {},
                onSongClick = { _ -> },
                onRetry = {},
                buildCoverArtUrl = { "" },
            )
        }) { state = to }
    }

    @Test fun cloudFiles() {
        var files: CloudDataLoad<List<CloudDeviceFiles>> by mutableStateOf(CloudDataLoad.Loading)
        spot("cloud-files", { CloudFilesPage(files, Now, {}, {}, {}) }) { files = CloudDataLoad.Ready(CloudSyncSamples.files(Now)) }
    }

    @Test fun backUpNow() {
        var busy by mutableStateOf(false)
        spot("back-up-now", {
            PlaylistBackupScreen(
                uiState = PlaylistBackupUiState.Content(previewBackup()),
                onBackClick = {},
                onRestore = {},
                onDelete = {},
                backingUp = busy,
                nowMs = 1_760_950_000_000L,
            )
        }) { busy = true }
    }

    @Test fun backedUp() {
        var busy by mutableStateOf(true)
        spot("backed-up", {
            PlaylistBackupScreen(
                uiState = PlaylistBackupUiState.Content(previewBackup()),
                onBackClick = {},
                onRestore = {},
                onDelete = {},
                backingUp = busy,
                nowMs = 1_760_950_000_000L,
            )
        }) { busy = false }
    }

    @Test fun transferSummary() = transfer("transfer-summary", { it.copy(draft = null, draftLoading = true) }) { it }

    @Test fun transferFooterGoes() = transfer("transfer-footer-goes", { it }) { it.copy(step = TransferStep.Copying) }

    @Test fun transferFooterComes() =
        transfer("transfer-footer-comes", { it.copy(step = TransferStep.Loading) }) { it.copy(step = TransferStep.Source) }

    private fun transfer(name: String, from: (TransferUiState) -> TransferUiState, to: (TransferUiState) -> TransferUiState) {
        val accounts = TransferSamples.sources.map { (source, account) -> TransferAccountUi(account.scope, source, account) }
        val summary = TransferUiState(
            step = TransferStep.Summary,
            accounts = accounts,
            sourceKey = "s-nav",
            targetKey = "am-cn",
            draft = TransferSamples.unmatchedDraft(TransferSamples.sources.first().first, "am"),
        )
        var state by mutableStateOf(from(summary))
        spot(name, { TransferFlow(state, onBack = {}, actions = TransferActions()) }) { state = to(summary) }
    }

    @Test fun playerConnected() = player("player-connected", Launching, Playing)

    @Test fun playerFails() = player("player-fails", Launching, Failed)

    private fun player(name: String, from: NowPlayingUiState, to: NowPlayingUiState) {
        var state by mutableStateOf(from)
        spot(name, {
            Box(Modifier.fillMaxSize().padding(top = 32.dp, bottom = 24.dp)) {
                NowPlayingScreen(
                    uiState = state,
                    positionMs = { 47_000L },
                    bufferedMs = { 80_000L },
                    hasAudioSpectrum = false,
                    onTogglePlayPause = {},
                    onSkipNext = {},
                    onSkipPrevious = {},
                    onSeek = {},
                    onRatingChange = {},
                    onToggleFavorite = {},
                    onAddCurrentToPlaylist = {},
                    onSkipToQueueItem = {},
                    aboutUiState = AboutUiState.Ready(emptyList()),
                )
            }
        }) { state = to }
    }

    @Test
    @Config(qualifiers = "en-w1280dp-h800dp-notnight-mdpi")
    fun desktopFocusAlone() = desktop("desktop-focus-alone", from = true)

    @Test
    @Config(qualifiers = "en-w1280dp-h800dp-notnight-mdpi")
    fun desktopFocusBeside() = desktop("desktop-focus-beside", from = false)

    /** The same mirrored: the title runs into the lyrics from their right edge. */
    @Test
    @Config(qualifiers = "ar-ldrtl-w1280dp-h800dp-notnight-mdpi")
    fun desktopFocusAloneMirrored() = desktop("desktop-focus-alone-rtl", from = true)

    private fun desktop(name: String, from: Boolean) {
        var sung by mutableStateOf(from)
        spot(name, { DesktopFocus(pages = pages(sung), onExit = {}) }, width = 1280) { sung = !from }
    }

    private fun pages(sung: Boolean) = DesktopNowPlayingPages(
        state = if (sung) Playing else Playing.copy(lyrics = emptyList()),
        positionMs = { 47_000L },
        aboutUiState = AboutUiState.Idle,
        notes = emptyList(),
        noteDraft = NoteDraftState(),
        onSeekToMs = {},
        onAboutOpened = {},
        onRetryAbout = {},
        onSaveNote = {},
        onDeleteNote = {},
    )

    private fun spot(name: String, content: @Composable () -> Unit, width: Int = 400, act: () -> Unit) {
        val root = out
        assumeTrue("YOIN_RENDER_OUT not set (or not a golden run)", root != null)
        val dir = File(root, name).apply {
            deleteRecursively()
            mkdirs()
        }
        rule.mainClock.autoAdvance = false
        rule.setContent {
            YoinTheme {
                ProvidePreviewWindow(widthDp = width, heightDp = 800) {
                    ProvideYoinMotionRole(YoinMotionRole.Standard) {
                        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) { content() }
                    }
                }
            }
        }
        rule.mainClock.advanceTimeBy(2_000L)
        save(dir, name, 0)
        act()
        repeat(Shots) { shot ->
            Snapshot.sendApplyNotifications()
            rule.mainClock.advanceTimeBy(16L)
            save(dir, name, shot + 1)
        }
    }

    private fun save(dir: File, name: String, shot: Int) {
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, true)
        Goldens.saveRender(bitmap, File(dir, "%s-%02d.png".format(Locale.ROOT, name, shot)), golden = null)
    }

    private companion object {
        const val Shots = 32
        const val Now = Goldens.FixedNow

        val Launching = NowPlayingUiState.Launching(
            songTitle = "Goodnight, Tokyo",
            artist = "The Meridians",
            albumName = "Glass Orchard",
            coverArtUrl = null,
            durationMs = 240_000L,
            hint = UiText.Res(R.string.np_msg_connecting_spotify),
        )
        val Failed = NowPlayingUiState.ConnectError(
            songTitle = "Goodnight, Tokyo",
            artist = "The Meridians",
            coverArtUrl = null,
            message = UiText.Res(R.string.np_msg_couldnt_start),
            opensSpotify = true,
        )
        val Playing = NowPlayingUiState.Playing(
            songTitle = "Goodnight, Tokyo, and all the lights along the harbor",
            artist = "The Meridians",
            albumName = "Glass Orchard",
            coverArtUrl = null,
            isPlaying = true,
            durationMs = 240_000L,
            songId = "subsonic:1",
            rating = 8.4f,
            isStarred = true,
            lyrics = List(12) { LyricLine(startMs = it * 15_000L, text = "Paper lanterns, carry me home $it") },
            showLyricsTranslation = false,
            lyricsActionInFlight = null,
            lyricsLoading = false,
            queue = emptyList(),
            currentQueueIndex = 0,
            playMode = PlayMode.RepeatAll,
            albumId = "a1",
            artistId = "ar1",
            activityContext = ActivityContext.None,
        )
    }
}
