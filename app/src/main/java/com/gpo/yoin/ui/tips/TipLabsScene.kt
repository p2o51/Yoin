package com.gpo.yoin.ui.tips

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.gpo.yoin.R
import com.gpo.yoin.data.highlight.NanoStatus
import com.gpo.yoin.data.profile.ProfileManager
import com.gpo.yoin.player.sing.SingModelDownloadStatus
import com.gpo.yoin.player.sing.SingModelOverview
import com.gpo.yoin.ui.settings.DeleteConfirmState
import com.gpo.yoin.ui.settings.LabsPageBody
import com.gpo.yoin.ui.settings.LabsState
import com.gpo.yoin.ui.settings.SettingsContent
import com.gpo.yoin.ui.settings.SettingsFeature
import com.gpo.yoin.ui.settings.SettingsFeaturePageFrame
import com.gpo.yoin.ui.settings.SettingsUiState
import kotlinx.coroutines.delay

/**
 * Yoin Labs: a tap on its row in Settings opens the page, and the dot turns Yoin Blend on. The real Settings and
 * the real Labs page, as a phone with Gemini Nano and the Sing model has it. The demo keeps the switches to
 * itself: it never changes the real ones.
 */
@Composable
internal fun LabsDemo(playing: Boolean) {
    var open by remember { mutableStateOf(false) }
    var labs by remember { mutableStateOf(DemoLabs) }
    DemoPhone(playing = playing, script = {
        open = false
        delay(400)
        moveTo("labsRow", fx = 0.4f)
        delay(250)
        tap { open = true }
        delay(1_000)
        moveTo("labsBlend")
        delay(250)
        tap { labs = labs.copy(blendOn = true) }
        delay(1_500)
        moveTo(BackFx, BackFy)
        delay(200)
        tap { open = false }
        lift()
        delay(400)
        labs = DemoLabs
    }) {
        DemoDetailHost {
            DemoPagePush(
                opened = open,
                page = {
                    SettingsFeaturePageFrame(title = stringResource(R.string.settings_labs_title), onBackClick = { open = false }) {
                        LabsPageBody(
                            state = labs,
                            onDownload = {},
                            onCheckAgain = {},
                            onLyricsChange = { labs = labs.copy(lyricsOn = it) },
                            onBlendChange = { labs = labs.copy(blendOn = it) },
                            blendSwitchModifier = Modifier.demoTarget("labsBlend"),
                            onOpenDiagnostics = {},
                            onGreetingsChange = { labs = labs.copy(greetingsOn = it) },
                            onAboutFollowUpsChange = { labs = labs.copy(aboutFollowUpsOn = it) },
                            onDownloadSingModel = {},
                            onRemoveSingModel = {},
                            onOpenTensorEasterEgg = {},
                        )
                    }
                },
                under = { DemoSettings(onOpenLabs = { open = true }) },
            )
        }
    }
}

/** The Settings page over the demo accounts; only the Labs row opens anything. */
@Composable
private fun DemoSettings(onOpenLabs: () -> Unit) {
    SettingsContent(
        uiState = remember {
            SettingsUiState.Content(
                profileCards = DemoAccounts,
                activeProfileId = DemoAccounts.first().id,
                canAddProfile = true,
            )
        },
        switchingState = ProfileManager.SwitchState.Idle,
        providerPickerVisible = false,
        deleteConfirmState = DeleteConfirmState.Hidden,
        onBackClick = {},
        onSwitchToProfile = {},
        onOpenService = {},
        onRequestDeleteProfile = {},
        onShowProviderPicker = {},
        onHideProviderPicker = {},
        onDismissSwitchError = {},
        onDismissDeleteConfirm = {},
        onConfirmDeleteProfile = {},
        onClearCache = {},
        onOpenFeature = { if (it == SettingsFeature.Labs) onOpenLabs() },
        labsRowModifier = Modifier.demoTarget("labsRow"),
    )
}

private val DemoLabs = LabsState(
    nano = NanoStatus.AVAILABLE,
    lyricsOn = true,
    singModel = SingModelOverview(status = SingModelDownloadStatus.Ready, totalInstalledBytes = SingModelOverview.GENERIC_PACK_BYTES),
)

/** The page's back button on the demo screen (fractions of it). */
private const val BackFx = 0.12f
private const val BackFy = 0.05f
