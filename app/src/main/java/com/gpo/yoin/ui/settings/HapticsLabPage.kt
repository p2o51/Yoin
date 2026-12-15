package com.gpo.yoin.ui.settings

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.ScoreEmblem
import com.gpo.yoin.ui.component.ScoreEmblemColors
import com.gpo.yoin.ui.component.ScoreEmblemKind
import com.gpo.yoin.ui.component.YoinButton
import com.gpo.yoin.ui.component.YoinFilledTonalButton
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.rememberScoreEmblemAwardState
import com.gpo.yoin.ui.component.seamFade
import com.gpo.yoin.ui.experience.EnvelopeHaptics
import com.gpo.yoin.ui.experience.EnvelopeSupportReport
import com.gpo.yoin.ui.experience.HapticVoice
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.memories.emblem.GrooveBeat
import com.gpo.yoin.ui.memories.emblem.GrooveBeatMode
import com.gpo.yoin.ui.memories.emblem.GrooveHapticHandle
import com.gpo.yoin.ui.memories.emblem.GrooveKind
import com.gpo.yoin.ui.memories.emblem.GrooveModel
import com.gpo.yoin.ui.memories.emblem.awardBeats
import com.gpo.yoin.ui.memories.emblem.rememberGrooveHapticPlayer
import com.gpo.yoin.ui.memories.showcase.MemoryPaletteSamples

/*
 * Settings › About Yoin › Haptics lab (YOI-88; Yoin Nano only, BuildConfig.NANO_TEST). The owner feels each
 * signature moment two ways without playing music or signing in: Old (today's VibrationEffect.Composition) and
 * New (the Android 16 envelope, EnvelopeHapticTokens). This phone's envelope support and limits on top; the app-wide
 * switch, a live score badge and the real Tensor chip below, to feel the new haptics inside the real motion.
 */
@Composable
internal fun HapticsLabPageContent(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val haptics = rememberYoinHaptics()
    val groove = rememberGrooveHapticPlayer()
    val scope = rememberCoroutineScope()
    val report = remember(context) { EnvelopeHaptics.report(context) }
    var grooveRun by remember { mutableStateOf<GrooveHapticHandle?>(null) }
    DisposableEffect(Unit) { onDispose { grooveRun?.cancel() } }
    val playGroove: (List<GrooveBeat>, HapticVoice) -> Unit = { beats, voice ->
        grooveRun?.cancel()
        grooveRun = groove.play(beats, scope, tag = "haptics-lab", voice = voice)
    }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(28.dp)) {
        Text(
            text = stringResource(R.string.haptics_lab_intro),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp).seamFade(),
        )

        SettingsGroup(title = stringResource(R.string.haptics_lab_phone_section)) {
            item {
                SettingsItem(
                    icon = YoinSymbols.Smartphone,
                    title = stringResource(R.string.haptics_lab_android, report.sdkInt),
                    summary = "${Build.MANUFACTURER} ${Build.MODEL}",
                )
            }
            item {
                SettingsItem(
                    icon = if (report.envelopesSupported) YoinSymbols.Check else YoinSymbols.Error,
                    title = stringResource(R.string.haptics_lab_envelopes),
                    summary = stringResource(supportSummaryRes(report)),
                    summaryDetail = limitsLine(report),
                )
            }
        }

        SettingsGroup(title = stringResource(R.string.haptics_lab_moments_section)) {
            item(key = "pluck-open") {
                MomentRow(
                    icon = YoinSymbols.MusicNote,
                    title = stringResource(R.string.haptics_lab_pluck_open),
                    summary = stringResource(R.string.haptics_lab_pluck_open_detail),
                    play = { haptics.performPluck(opening = true, voice = it) },
                )
            }
            item(key = "pluck-close") {
                MomentRow(
                    icon = YoinSymbols.MusicNote,
                    title = stringResource(R.string.haptics_lab_pluck_close),
                    summary = stringResource(R.string.haptics_lab_pluck_close_detail),
                    play = { haptics.performPluck(opening = false, voice = it) },
                )
            }
            item(key = "tensor-tap") {
                MomentRow(
                    icon = YoinSymbols.Memory,
                    title = stringResource(R.string.haptics_lab_tensor_tap),
                    summary = stringResource(R.string.haptics_lab_tensor_tap_detail),
                    play = { haptics.performTensorTap(voice = it) },
                )
            }
            item(key = "tensor-land") {
                MomentRow(
                    icon = YoinSymbols.Memory,
                    title = stringResource(R.string.haptics_lab_tensor_land),
                    summary = stringResource(R.string.haptics_lab_tensor_land_detail),
                    play = { haptics.performTensorLand(voice = it) },
                )
            }
            item(key = "tensor-wave") {
                MomentRow(
                    icon = YoinSymbols.Waves,
                    title = stringResource(R.string.haptics_lab_tensor_wave),
                    summary = stringResource(R.string.haptics_lab_tensor_wave_detail),
                    play = { haptics.performTensorWave(voice = it) },
                )
            }
            item(key = "badge-10") {
                MomentRow(
                    icon = YoinSymbols.Insights,
                    title = stringResource(R.string.haptics_lab_badge_10),
                    summary = stringResource(R.string.haptics_lab_badge_detail),
                    play = { playGroove(HapticsLabBeats.badgeTen, it) },
                )
            }
            item(key = "badge-8") {
                MomentRow(
                    icon = YoinSymbols.Insights,
                    title = stringResource(R.string.haptics_lab_badge_8),
                    summary = stringResource(R.string.haptics_lab_badge_detail),
                    play = { playGroove(HapticsLabBeats.badgeEight, it) },
                )
            }
            item(key = "badge-nod") {
                MomentRow(
                    icon = YoinSymbols.Insights,
                    title = stringResource(R.string.haptics_lab_badge_nod),
                    summary = stringResource(R.string.haptics_lab_badge_nod_detail),
                    play = { playGroove(HapticsLabBeats.badgeNod, it) },
                )
            }
        }

        SettingsGroup(title = stringResource(R.string.haptics_lab_in_app_section)) {
            item(key = "switch") {
                val on = EnvelopeHaptics.enabled
                SettingsItem(
                    icon = YoinSymbols.Waves,
                    title = stringResource(R.string.haptics_lab_switch),
                    summary = stringResource(R.string.haptics_lab_switch_detail),
                    checked = on,
                    onClick = { EnvelopeHaptics.enabled = !on },
                    trailing = {
                        Switch(checked = on, onCheckedChange = null, modifier = Modifier.handPointer())
                    },
                )
            }
            item(key = "live-badge") { LiveBadgeRow() }
            item(key = "tensor") {
                SettingsItem(
                    icon = YoinSymbols.Memory,
                    title = stringResource(R.string.haptics_lab_open_tensor),
                    summary = stringResource(R.string.haptics_lab_open_tensor_detail),
                    onClick = {
                        context.startActivity(SettingsFeatureActivity.intent(context, SettingsFeature.TensorEasterEgg))
                    },
                    trailing = {
                        Icon(
                            imageVector = YoinSymbols.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                )
            }
        }
    }
}

/** One moment: Old plays today's composition, New the envelope (today's again when the phone can't). */
@Composable
private fun MomentRow(icon: ImageVector, title: String, summary: String, play: (HapticVoice) -> Unit) {
    SettingsItem(
        icon = icon,
        title = title,
        summary = summary,
        trailing = {
            YoinFilledTonalButton(
                onClick = { play(HapticVoice.Classic) },
                contentPadding = LabButtonPadding,
                modifier = Modifier.handPointer(),
            ) { Text(stringResource(R.string.haptics_lab_old)) }
            YoinButton(
                onClick = { play(HapticVoice.Envelope) },
                contentPadding = LabButtonPadding,
                modifier = Modifier.handPointer(),
            ) { Text(stringResource(R.string.haptics_lab_new)) }
        },
    )
}

/** A real 10.0 score badge: Play runs its award, picture and haptics, with whatever the switch says. */
@Composable
private fun LiveBadgeRow() {
    val award = rememberScoreEmblemAwardState(
        score = 10.0,
        kind = ScoreEmblemKind.Album,
        trackRated = HapticsLabBeats.tracks,
        size = LiveBadgeSize,
        tag = "haptics-lab-badge",
    )
    val colors = ScoreEmblemColors(
        base = MaterialTheme.colorScheme.primary,
        accent = MaterialTheme.colorScheme.tertiaryContainer,
    )
    SettingsItem(
        icon = YoinSymbols.Insights,
        title = stringResource(R.string.haptics_lab_live_badge),
        summary = stringResource(R.string.haptics_lab_live_badge_detail),
        trailing = {
            ScoreEmblem(
                score = 10.0,
                kind = ScoreEmblemKind.Album,
                trackRated = HapticsLabBeats.tracks,
                colors = colors,
                size = LiveBadgeSize,
                award = award,
            )
            YoinButton(
                onClick = { award.play() },
                contentPadding = LabButtonPadding,
                modifier = Modifier.handPointer(),
            ) { Text(stringResource(R.string.haptics_lab_play)) }
        },
    )
}

private fun supportSummaryRes(report: EnvelopeSupportReport): Int = when {
    !report.hasVibrator -> R.string.haptics_lab_no_vibrator
    report.envelopesSupported -> R.string.haptics_lab_supported
    report.sdkInt < Build.VERSION_CODES.BAKLAVA -> R.string.haptics_lab_needs_android_16
    else -> R.string.haptics_lab_unsupported
}

@Composable
private fun limitsLine(report: EnvelopeSupportReport): String? {
    val points = report.maxPoints ?: return null
    val min = report.minPointMs ?: return null
    val max = report.maxPointMs ?: return null
    val total = report.maxDurationMs ?: return null
    return stringResource(R.string.haptics_lab_limits, points, min.toInt(), max.toInt(), total.toInt())
}

private val LabButtonPadding = PaddingValues(horizontal = 14.dp)
private val LiveBadgeSize = 64.dp

/** The badge beat plans the lab plays: the same ones a real 10.0 / 8.6 album and a diary nod play. */
private object HapticsLabBeats {
    val tracks: List<Boolean> = List(10) { true }
    private const val Size = 96.0
    private val ten = GrooveModel(GrooveKind.Album, 10.0, tracks, MemoryPaletteSamples.M4)
    private val eightSix = GrooveModel(GrooveKind.Album, 8.6, tracks, MemoryPaletteSamples.M1)

    val badgeTen: List<GrooveBeat> by lazy { awardBeats(ten, GrooveBeatMode.First, Size) }
    val badgeEight: List<GrooveBeat> by lazy { awardBeats(eightSix, GrooveBeatMode.First, Size) }
    val badgeNod: List<GrooveBeat> by lazy { awardBeats(ten, GrooveBeatMode.Nod, Size) }
}
