package com.gpo.yoin.desktop.shell

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.TooltipPlacement
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gpo.yoin.desktop.data.LibraryException
import com.gpo.yoin.desktop.ported.theme.YoinMotion
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.error_load
import com.gpo.yoin.desktop.res.error_sign_in_again
import com.gpo.yoin.desktop.res.error_unavailable
import com.gpo.yoin.desktop.res.error_unreachable
import com.gpo.yoin.desktop.res.retry
import kotlin.coroutines.cancellation.CancellationException
import org.jetbrains.compose.resources.stringResource

/** "⌘" on the Mac for the chords the prototype wrote with Ctrl. */
const val CMD = "⌘"

/** A hover tooltip naming the control and its chord (prototype data-tip "Label|Keys"). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Tip(label: String, keys: String? = null, above: Boolean = false, enabled: Boolean = true, content: @Composable () -> Unit) {
    // [enabled] = false keeps the same composition (a gesture under way on [content] isn't torn down) and shows nothing.
    TooltipArea(
        tooltip = {
            if (enabled) Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.inverseSurface,
                shadowElevation = 2.dp,
            ) {
                Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.inverseOnSurface)
                    if (keys != null) {
                        Text(
                            keys, style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.inverseOnSurface.copy(alpha = 0.65f),
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }
            }
        },
        delayMillis = 450,
        tooltipPlacement = TooltipPlacement.ComponentRect(
            anchor = if (above) Alignment.TopCenter else Alignment.BottomCenter,
            alignment = if (above) Alignment.TopCenter else Alignment.BottomCenter,
            offset = DpOffset(0.dp, if (above) (-6).dp else 6.dp),
        ),
        content = content,
    )
}

/**
 * A round icon key (prototype .pr / .v1-r): transparent until hovered, [selected] fills it with the
 * secondary container. [size] is the hit target; the glyph is 22dp.
 */
@Composable
fun RoundKey(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    keys: String? = null,
    selected: Boolean = false,
    enabled: Boolean = true,
    size: Dp = 40.dp,
    iconSize: Dp = 22.dp,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    tipAbove: Boolean = false,
) = RoundKey(rememberVectorPainter(icon), label, onClick, modifier, keys, selected, enabled, size, iconSize, tint, tipAbove)

/** [RoundKey] with a painter glyph (Yoin Symbols' animated painters). */
@Composable
fun RoundKey(
    icon: Painter,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    keys: String? = null,
    selected: Boolean = false,
    enabled: Boolean = true,
    size: Dp = 40.dp,
    iconSize: Dp = 22.dp,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    tipAbove: Boolean = false,
) {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val bg by animateColorAsState(
        when {
            selected -> MaterialTheme.colorScheme.secondaryContainer
            hovered && enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
            else -> Color.Transparent
        },
        YoinMotion.fastEffectsSpec(),
    )
    Tip(label, keys, above = tipAbove) {
        Box(
            modifier.size(size).clip(CircleShape).background(bg)
                .hoverable(source)
                .then(if (enabled) Modifier.pointerHoverIcon(PointerIcon.Hand).clickable(source, null, onClick = onClick) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon, contentDescription = label,
                tint = when {
                    !enabled -> tint.copy(alpha = 0.38f)
                    selected -> MaterialTheme.colorScheme.onSecondaryContainer
                    else -> tint
                },
                modifier = Modifier.size(iconSize),
            )
        }
    }
}

/** A keyboard key cap (prototype kbd). */
@Composable
fun Kbd(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier.clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .padding(horizontal = 7.dp, vertical = 2.dp),
    ) {
        Text(text, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The design-language section heading (Android HomeSectionTitle): 18sp SemiBold. */
@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(
            text,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold, fontSize = 18.sp),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        trailing?.invoke()
    }
}

/** A clickable surface that lifts a little on hover (Home cards, rows). */
@Composable
fun Modifier.hoverCard(shape: Shape, base: Color, onClick: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val c by animateColorAsState(if (hovered) lerpTo(base, MaterialTheme.colorScheme.onSurface, 0.06f) else base, YoinMotion.fastEffectsSpec())
    return this.clip(shape).background(c).hoverable(source).pointerHoverIcon(PointerIcon.Hand).clickable(source, null, onClick = onClick)
}

fun lerpTo(a: Color, b: Color, t: Float) = androidx.compose.ui.graphics.lerp(a, b, t)

/** One page load: loading, the value, or the failure with a retry. */
sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Ready<T>(val value: T) : Load<T>
    data class Failed(val error: Throwable) : Load<Nothing>
}

/** Runs [block] whenever [keys] change (or retry is pressed) and exposes it as a [Load]. */
@Composable
fun <T> rememberLoad(vararg keys: Any?, block: suspend () -> T): Pair<Load<T>, () -> Unit> {
    var attempt by remember { mutableIntStateOf(0) }
    var state by remember(*keys) { mutableStateOf<Load<T>>(Load.Loading) }
    LaunchedEffect(*keys, attempt) {
        if (state !is Load.Ready) state = Load.Loading
        state = try {
            Load.Ready(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Load.Failed(e)
        }
    }
    return state to { attempt++ }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LoadingState(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingIndicator() }
}

@Composable
fun FailedState(error: Throwable, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    val reason = (error as? LibraryException)?.reason
    Column(
        modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            stringResource(
                when (reason) {
                    LibraryException.Reason.SIGN_IN_AGAIN -> Res.string.error_sign_in_again
                    LibraryException.Reason.UNREACHABLE -> Res.string.error_unreachable
                    LibraryException.Reason.NOT_AVAILABLE -> Res.string.error_unavailable
                    else -> Res.string.error_load
                },
            ),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        TextButton(onClick = onRetry) { Text(stringResource(Res.string.retry)) }
    }
}

/**
 * The snackbar over the bottom bar (prototype .snack): inverse surface, the message and an optional
 * action (Undo); it rises in on the spatial spring and leaves after [com.gpo.yoin.desktop.app.Snack.showMs].
 */
@Composable
fun SnackHost(app: com.gpo.yoin.desktop.app.YoinApp, modifier: Modifier = Modifier) {
    val snack = app.snack
    androidx.compose.runtime.LaunchedEffect(snack?.id) {
        if (snack != null) {
            kotlinx.coroutines.delay(snack.showMs)
            if (app.snack?.id == snack.id) app.snack = null
        }
    }
    var last by remember { androidx.compose.runtime.mutableStateOf(snack) }
    if (snack != null) last = snack
    val shown by androidx.compose.animation.core.animateFloatAsState(if (snack != null) 1f else 0f, YoinMotion.spatialSpring())
    val s = last ?: return
    if (shown < 0.01f && snack == null) return
    Box(
        modifier.testTag("snack")
            .graphicsLayer { alpha = shown.coerceIn(0f, 1f); translationY = (1f - shown) * 16.dp.toPx() }
            .heightIn(min = 48.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.inverseSurface)
            .padding(start = 18.dp, end = if (s.action != null) 8.dp else 18.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(s.text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.inverseOnSurface, maxLines = 1)
            if (s.action != null) {
                Box(
                    Modifier.padding(start = 12.dp).clip(RoundedCornerShape(6.dp)).testTag("snack.action")
                        .pointerHoverIcon(PointerIcon.Hand)
                        .clickable(enabled = snack != null) { app.snack = null; s.onAction?.invoke() }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    Text(s.action, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.inversePrimary)
                }
            }
        }
    }
}
