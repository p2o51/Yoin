@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase
@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.gpo.yoin.ui.inbox

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.inbox.InboxDraft
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.data.inbox.InboxOrigin
import com.gpo.yoin.data.recognition.RecognitionError
import com.gpo.yoin.data.recognition.SongRecognizer
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.YoinLoadingIndicator
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import com.gpo.yoin.ui.theme.YoinTheme

/**
 * 听歌识曲 in the "+" sheet: why the microphone (before Android asks), listening (rings going out from the
 * microphone, 取消), identifying, and what came of it — the song, already in the Inbox; nothing found, or a failure,
 * with 再试一次. The states swap in place, the sheet's height following on the spatial spring.
 */
@Composable
internal fun InboxRecognizeContent(
    state: InboxRecognizeState,
    onIdentify: () -> Unit,
    onAllowMic: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberYoinHaptics()
    Column(modifier.fillMaxWidth()) {
        SheetTitle(stringResource(R.string.inbox_sheet_identify))
        AnimatedContent(
            targetState = state,
            contentKey = { it::class },
            transitionSpec = {
                (
                    YoinMotion.fadeIn(role = YoinMotionRole.Standard) +
                        YoinMotion.scaleIn(role = YoinMotionRole.Expressive, initialScale = 0.96f)
                    )
                    .togetherWith(YoinMotion.fadeOut(role = YoinMotionRole.Standard))
                    .using(
                        SizeTransform(clip = false) { _, _ ->
                            YoinMotion.defaultSpatialSpec(role = YoinMotionRole.Expressive, expressiveScheme = MotionScheme.expressive())
                        },
                    )
            },
            label = "inboxRecognize",
        ) { shown ->
            when (shown) {
                InboxRecognizeState.Idle, InboxRecognizeState.Listening -> Centered {
                    ListeningIndicator()
                    Spacer(Modifier.height(20.dp))
                    Headline(stringResource(R.string.inbox_identify_listening))
                    Body(stringResource(R.string.inbox_identify_listening_hint))
                    Spacer(Modifier.height(16.dp))
                    Actions(secondary = stringResource(R.string.inbox_identify_cancel) to onCancel)
                }
                InboxRecognizeState.Matching -> Centered {
                    Box(Modifier.size(IndicatorSize), contentAlignment = Alignment.Center) { YoinLoadingIndicator(size = 88.dp) }
                    Spacer(Modifier.height(20.dp))
                    Headline(stringResource(R.string.inbox_identify_matching))
                    Spacer(Modifier.height(16.dp))
                    Actions(secondary = stringResource(R.string.inbox_identify_cancel) to onCancel)
                }
                is InboxRecognizeState.Added -> Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                    Text(
                        stringResource(R.string.inbox_identify_found),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 24.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    )
                    HitRow(shown.hit, onAdd = {}, cover = 60)
                    Actions(
                        primary = stringResource(R.string.inbox_identify_again) to {
                            haptics.performClick()
                            onIdentify()
                        },
                    )
                }
                InboxRecognizeState.NoMatch -> Centered {
                    Badge(YoinSymbols.Waves)
                    Spacer(Modifier.height(16.dp))
                    Headline(stringResource(R.string.inbox_identify_no_match))
                    Body(stringResource(R.string.inbox_identify_no_match_hint))
                    Spacer(Modifier.height(16.dp))
                    Actions(primary = stringResource(R.string.inbox_identify_retry) to onIdentify)
                }
                is InboxRecognizeState.Failed -> Centered {
                    Badge(YoinSymbols.Error)
                    Spacer(Modifier.height(16.dp))
                    Headline(
                        stringResource(
                            when (shown.reason) {
                                RecognitionError.Network -> R.string.inbox_identify_failed_network
                                RecognitionError.Microphone -> R.string.inbox_identify_failed_microphone
                                RecognitionError.PermissionMissing -> R.string.inbox_identify_mic_denied
                                RecognitionError.Unauthorized, RecognitionError.Unavailable -> R.string.inbox_identify_failed_unavailable
                            },
                        ),
                    )
                    Spacer(Modifier.height(16.dp))
                    Actions(primary = stringResource(R.string.inbox_identify_retry) to onIdentify)
                }
                InboxRecognizeState.Rationale -> Centered {
                    Badge(YoinSymbols.Mic)
                    Spacer(Modifier.height(16.dp))
                    Headline(stringResource(R.string.inbox_identify_mic_title))
                    Body(stringResource(R.string.inbox_identify_mic_body, (SongRecognizer.MAX_LISTEN_MS / 1000).toInt()))
                    Spacer(Modifier.height(16.dp))
                    Actions(
                        primary = stringResource(R.string.inbox_identify_mic_continue) to onAllowMic,
                        secondary = stringResource(R.string.inbox_identify_mic_not_now) to onCancel,
                    )
                }
                is InboxRecognizeState.Denied -> Centered {
                    Badge(YoinSymbols.Mic)
                    Spacer(Modifier.height(16.dp))
                    Headline(stringResource(R.string.inbox_identify_mic_denied))
                    Spacer(Modifier.height(16.dp))
                    Actions(
                        primary = if (shown.permanent) {
                            stringResource(R.string.inbox_identify_mic_settings) to onOpenAppSettings
                        } else {
                            stringResource(R.string.inbox_identify_mic_allow) to onAllowMic
                        },
                        secondary = stringResource(R.string.inbox_identify_mic_not_now) to onCancel,
                    )
                }
            }
        }
    }
}

private val IndicatorSize = 168.dp

@Composable
private fun Centered(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().heightIn(min = 280.dp).padding(horizontal = 24.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) { content() }
}

@Composable
private fun Headline(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleLarge,
        color = MaterialTheme.colorScheme.onSurface,
        textAlign = TextAlign.Center,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
}

@Composable
private fun Body(text: String) {
    Spacer(Modifier.height(6.dp))
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.widthIn(max = 360.dp),
    )
}

/** A state's symbol on the secondary cookie (the ways-in tiles' badge, larger). */
@Composable
private fun Badge(icon: ImageVector) {
    Box(
        Modifier.size(72.dp).background(MaterialTheme.colorScheme.secondaryContainer, MaterialShapes.Cookie9Sided.toShape()),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(32.dp))
    }
}

@Composable
private fun Actions(primary: Pair<String, () -> Unit>? = null, secondary: Pair<String, () -> Unit>? = null) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        secondary?.let { (label, onClick) ->
            if (primary == null) {
                OutlinedButton(onClick = onClick, shapes = ButtonDefaults.shapes(), modifier = Modifier.handPointer()) { Text(label) }
            } else {
                TextButton(onClick = onClick, shapes = ButtonDefaults.shapes(), modifier = Modifier.handPointer()) { Text(label) }
            }
        }
        primary?.let { (label, onClick) ->
            Button(onClick = onClick, shapes = ButtonDefaults.shapes(), modifier = Modifier.handPointer()) { Text(label) }
        }
    }
}

/**
 * Listening: the microphone on a slowly turning cookie, rings going out from it as long as the microphone is
 * open. Held still for renders ([InboxInspection.still]).
 */
@Composable
private fun ListeningIndicator(modifier: Modifier = Modifier) {
    val still = InboxInspection.still
    val transition = rememberInfiniteTransition(label = "inboxListening")
    val wave by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(RING_PERIOD_MS, easing = LinearEasing), RepeatMode.Restart),
        label = "rings",
    )
    val turn by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(TURN_PERIOD_MS, easing = LinearEasing), RepeatMode.Restart),
        label = "turn",
    )
    val ring = MaterialTheme.colorScheme.primaryContainer
    Box(modifier.size(IndicatorSize), contentAlignment = Alignment.Center) {
        repeat(RINGS) { i ->
            val p = ((if (still) 0.3f else wave) + i.toFloat() / RINGS) % 1f
            Box(
                Modifier.size(IndicatorSize)
                    .graphicsLayer {
                        val scale = 0.5f + 0.5f * p
                        scaleX = scale
                        scaleY = scale
                        alpha = (1f - p) * 0.7f
                    }
                    .background(ring, CircleShape),
            )
        }
        Box(
            Modifier.size(88.dp)
                .graphicsLayer { rotationZ = if (still) 0f else turn }
                .background(MaterialTheme.colorScheme.primary, MaterialShapes.Cookie9Sided.toShape()),
        )
        Icon(YoinSymbols.Mic, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(36.dp))
    }
}

private const val RINGS = 3
private const val RING_PERIOD_MS = 2_400
private const val TURN_PERIOD_MS = 12_000

@Preview(showBackground = true)
@Composable
private fun InboxRecognizeListeningPreview() {
    YoinTheme { InboxRecognizeContent(InboxRecognizeState.Listening, {}, {}, {}, {}) }
}

@Preview(showBackground = true)
@Composable
private fun InboxRecognizeAddedPreview() {
    YoinTheme {
        InboxRecognizeContent(
            state = InboxRecognizeState.Added(
                InboxHitUi(
                    key = "preview",
                    kind = InboxKind.Song,
                    title = "Ajala",
                    line = "Ezra Collective · Where I'm Meant to Be",
                    coverUrl = null,
                    inInbox = true,
                    draft = InboxDraft(InboxKind.Song, "Ajala", "Ezra Collective", origin = InboxOrigin.Recognized),
                ),
            ),
            onIdentify = {},
            onAllowMic = {},
            onOpenAppSettings = {},
            onCancel = {},
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun InboxRecognizeNoMatchPreview() {
    YoinTheme { InboxRecognizeContent(InboxRecognizeState.NoMatch, {}, {}, {}, {}) }
}
