package com.gpo.yoin.desktop.shell

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.player.sing.DesktopSingController
import com.gpo.yoin.desktop.player.sing.SingFailure
import com.gpo.yoin.desktop.player.sing.SingMode
import com.gpo.yoin.desktop.player.sing.SingUnavailableReason
import com.gpo.yoin.desktop.ported.theme.YoinMotion
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.sing
import com.gpo.yoin.desktop.res.sing_exit
import com.gpo.yoin.desktop.res.sing_failed_generic
import com.gpo.yoin.desktop.res.sing_failed_model
import com.gpo.yoin.desktop.res.sing_preparing
import com.gpo.yoin.desktop.res.sing_unavailable_no_source
import com.gpo.yoin.desktop.res.sing_unavailable_provider
import com.gpo.yoin.desktop.res.sing_vocal_volume
import com.gpo.yoin.shared.sing.SingGainCurve
import com.gpo.yoin.symbols.YoinSymbols
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/*
 * Sing in the lyric tools (Android's LyricsActionBar 5th key; design/hifi lyrics.html `sing=`): off, the mic key; on, the
 * short capsule — a surfaceVariant track with the primary fill at the vocal level, the detent notch at the default 12 %
 * (SingGainCurve), and the mic on its left, which turns Sing off. Click or drag along it to set the level. While the vocal
 * is still being separated the fill is faint (the song plays as it is), and the tip says so. Only where Sing exists (the
 * Mac's player) and for a song that can be sung, or with Sing already on (Android's rule).
 */

object SingTags {
    const val KEY = "lyrics.tools.sing"
    const val CAPSULE = "lyrics.tools.sing.capsule"
    const val EXIT = "lyrics.tools.sing.exit"
}

/** The Sing key / capsule for the lyric tools' pill, sized to its keys ([keySize]). Nothing where there's no Sing. */
@Composable
fun SingKey(app: YoinApp, keySize: Dp, iconSize: Dp, tipAbove: Boolean) {
    val sing = app.sing ?: return
    if (!sing.keyVisible) return
    // The failure cue: the mic in the error colour for a moment after Sing turned itself off.
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(sing.failureTick) {
        if (sing.failureTick == 0) return@LaunchedEffect
        failed = true
        delay(1_200)
        failed = false
    }
    AnimatedContent(
        sing.enabled,
        transitionSpec = { fadeIn(YoinMotion.defaultEffectsSpec()) togetherWith fadeOut(YoinMotion.fastEffectsSpec()) },
        contentAlignment = Alignment.CenterStart,
    ) { on ->
        if (!on) {
            RoundKey(
                YoinSymbols.Mic, stringResource(Res.string.sing), { sing.enter() },
                modifier = Modifier.testTag(SingTags.KEY), size = keySize, iconSize = iconSize, tipAbove = tipAbove,
                tint = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            SingCapsule(sing, keySize, iconSize, tipAbove)
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun SingCapsule(sing: DesktopSingController, keySize: Dp, iconSize: Dp, tipAbove: Boolean) {
    val c = MaterialTheme.colorScheme
    val width = keySize * (CAPSULE_WIDTH / KEY_SIZE)
    val micWidth = keySize * (MIC_WIDTH / KEY_SIZE)
    val mode = sing.mode
    val live = mode is SingMode.Ready
    val position = sing.level.position
    val fillAlpha by animateFloatAsState(if (live) 1f else 0.38f, YoinMotion.defaultEffectsSpec())
    val name = stringResource(Res.string.sing_vocal_volume)
    val tip = when (mode) {
        is SingMode.Preparing -> stringResource(Res.string.sing_preparing)
        is SingMode.Unavailable -> stringResource(singUnavailableText(mode.reason))
        else -> name
    }
    val notchX = maxOf(micWidth, width * SingGainCurve.DEFAULT_POSITION)
    val lit = position * width.value >= notchX.value
    val micOnFill = live && position * width.value >= micWidth.value * 0.6f
    Tip(tip, above = tipAbove) {
        Box(
            Modifier.testTag(SingTags.CAPSULE).size(width, keySize).clip(RoundedCornerShape(50)).background(c.surfaceVariant)
                .semantics {
                    contentDescription = name
                    progressBarRangeInfo = ProgressBarRangeInfo(position, 0f..1f)
                    setProgress { sing.setVocalLevel(it); true }
                }
                .pointerInput(sing) {
                    detectTapGestures { at ->
                        if (at.x < micWidth.toPx()) sing.exit() else sing.setVocalLevel(at.x / size.width)
                    }
                }
                .pointerInput(sing) {
                    detectHorizontalDragGestures { change, _ ->
                        change.consume()
                        sing.setVocalLevel(change.position.x / size.width)
                    }
                }
                .onPointerEvent(PointerEventType.Scroll) { e ->
                    // The wheel nudges the level (2 % a notch), as a slider would.
                    val dy = e.changes.firstOrNull()?.scrollDelta?.y ?: 0f
                    if (dy != 0f) sing.setVocalLevel(position - dy * 0.02f)
                },
        ) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(position).background(c.primary.copy(alpha = fillAlpha)))
            Box(
                Modifier.offset(x = notchX).align(Alignment.CenterStart).size(2.dp, keySize * (NOTCH_HEIGHT / KEY_SIZE))
                    .clip(RoundedCornerShape(1.dp))
                    .background(if (lit && live) c.onPrimary.copy(alpha = 0.48f) else c.onSurfaceVariant.copy(alpha = 0.36f)),
            )
            Box(
                Modifier.testTag(SingTags.EXIT).size(micWidth, keySize).padding(start = keySize * (8f / KEY_SIZE)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    YoinSymbols.Mic, contentDescription = stringResource(Res.string.sing_exit),
                    tint = if (micOnFill) c.onPrimary else c.onSurfaceVariant, modifier = Modifier.size(iconSize * 0.8f),
                )
            }
        }
    }
}

/** Why the playing song can't be sung (Android's strings_sing.xml). */
fun singUnavailableText(reason: SingUnavailableReason): StringResource = when (reason) {
    SingUnavailableReason.ProviderUnsupported -> Res.string.sing_unavailable_provider
    SingUnavailableReason.NoSource -> Res.string.sing_unavailable_no_source
}

/** What a failure says (Android's sing_failed_*). */
fun singFailureText(reason: SingFailure): StringResource = when (reason) {
    SingFailure.ModelUnavailable -> Res.string.sing_failed_model
    SingFailure.NoSource -> Res.string.sing_unavailable_no_source
    SingFailure.Decode, SingFailure.Inference -> Res.string.sing_failed_generic
}

// design/hifi lyrics.js toolRow(): 52 keys, the 124-wide capsule, a 34-wide mic, a 10-high notch.
private const val KEY_SIZE = 52f
private const val CAPSULE_WIDTH = 124f
private const val MIC_WIDTH = 34f
private const val NOTCH_HEIGHT = 10f
