package com.gpo.yoin.desktop.shell

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.draw.drawBehind
import kotlinx.coroutines.flow.collectLatest
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.a11y_close
import com.gpo.yoin.desktop.res.mem_cd_emblem_unrated
import com.gpo.yoin.desktop.res.snack_rated_badge
import com.gpo.yoin.desktop.ported.component.ratingLabel
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.Snack
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.image.CoverImage
import com.gpo.yoin.desktop.ported.theme.YoinArtworkShapes
import com.gpo.yoin.desktop.ported.theme.YoinMotion
import com.gpo.yoin.desktop.theme.LocalYoinDark
import com.gpo.yoin.symbols.YoinSymbols
import kotlinx.coroutines.launch

object ToastTags {
    const val HOST = "toasts"
    const val NEWEST = "snack"
    const val NEWEST_ACTION = "snack.action"
    const val BADGE = "snack.badge"
    fun toast(i: Int) = "toast.$i"
    fun close(i: Int) = "toast.$i.close"
}

/**
 * Toasts (feedback after an action): bottom-left, 16 from the window's edge and 12 above the bar band, over the rail
 * — out of the way of the centre and of the bar's popovers. Up to three stack, newest at the bottom (older ones
 * shrink a little and dim); each lives 4 s (6 s with an action), paused while the pointer is on it, and shows its
 * time left as a hairline.
 */
@Composable
fun ToastHost(app: YoinApp, modifier: Modifier = Modifier) {
    val list = app.toasts.toList()
    if (list.isEmpty()) return
    Box(modifier.fillMaxSize()) {
        Column(
            Modifier.align(Alignment.BottomStart).padding(start = 16.dp, bottom = (ShellLayout.BAR_BAND + 12f).dp).testTag(ToastTags.HOST),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            list.forEachIndexed { i, t ->
                key(t.id) { Toast(app, t, i, newest = i == list.lastIndex) }
            }
        }
    }
}

@Composable
private fun Toast(app: YoinApp, t: Snack, index: Int, newest: Boolean) {
    // Counted always (an atomic increment): the latency probe and the tests read how often this recomposes.
    androidx.compose.runtime.SideEffect { com.gpo.yoin.desktop.app.LatencyProbe.count("toast") }
    val c = MaterialTheme.colorScheme
    val dark = LocalYoinDark.current
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val hoveredNow by rememberUpdatedState(hovered)
    // Time left as a fraction, animated linearly and read only in the hairline's draw (YOI-61 phase 3): the countdown
    // recomposes nothing; it was a `withFrameMillis` loop writing a state the layout read, a recomposition every frame.
    val left = remember { Animatable(1f) }
    val enter = remember { Animatable(0f) }
    val leave = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    var leaving by remember { mutableStateOf(false) }
    fun dismiss() {
        if (leaving) return
        leaving = true
        scope.launch {
            leave.animateTo(0f, YoinMotion.fastEffectsSpec())
            app.dismissToast(t.id)
        }
    }
    LaunchedEffect(t.id) { enter.animateTo(1f, YoinMotion.spatialSpring()) }
    LaunchedEffect(t.id) {
        // Runs down while the pointer is off the toast; hovering holds it where it is.
        snapshotFlow { hoveredNow }.collectLatest { hovering ->
            if (hovering || left.value <= 0f) return@collectLatest
            left.animateTo(0f, tween((left.value * t.showMs).toInt().coerceAtLeast(1), easing = LinearEasing))
            dismiss()
        }
    }
    val older by animateFloatAsState(if (newest) 0f else 1f, YoinMotion.spatialSpring())
    val bg = lerpTo(c.inverseSurface, c.inverseOnSurface, 0.12f * older)
    val shape = RoundedCornerShape(14.dp)
    val closeLabel = stringResource(Res.string.a11y_close)
    Box(
        Modifier.testTag(if (newest) ToastTags.NEWEST else ToastTags.toast(index))
            .graphicsLayer {
                val e = enter.value
                alpha = (e * leave.value).coerceIn(0f, 1f)
                translationY = (1f - e) * YoinMotion.offsetFrom(16.dp.toPx())
                val s = 1f - 0.04f * older
                scaleX = s
                scaleY = s
                transformOrigin = TransformOrigin(0f, 1f)
            }
            .boxShadow(shape, listOf(BoxShadow(6.dp, if (dark) 18.dp else 16.dp, 0.dp, Color.Black.copy(alpha = if (dark) 0.5f else 0.16f))))
            .clip(shape).background(bg)
            .hoverable(source)
            .widthIn(max = 420.dp).heightIn(min = 48.dp),
    ) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (t.badge != null) {
                // The score cookie as the album page and the scrapbook draw it; read out as "Rated 8.6 out of 10".
                val badgeLabel = t.badge.score?.let { stringResource(Res.string.snack_rated_badge, ratingLabel(it).orEmpty()) }
                    ?: stringResource(Res.string.mem_cd_emblem_unrated)
                com.gpo.yoin.desktop.ported.component.ScoreCookie(
                    t.badge.score,
                    Modifier.testTag(ToastTags.BADGE).semantics { contentDescription = badgeLabel },
                    size = 32.dp,
                )
                Spacer(Modifier.width(12.dp))
            } else if (t.coverUrl != null) {
                CoverImage(t.coverUrl, Modifier.size(32.dp), YoinArtworkShapes.Thumb, requestSize = 64.dp)
                Spacer(Modifier.width(12.dp))
            } else {
                Spacer(Modifier.width(8.dp))
            }
            Text(
                t.text, style = MaterialTheme.typography.bodyMedium, color = c.inverseOnSurface,
                maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false).padding(end = 4.dp),
            )
            if (t.action != null) {
                Box(
                    Modifier.padding(start = 8.dp).height(32.dp).clip(RoundedCornerShape(50)).testTag(if (newest) ToastTags.NEWEST_ACTION else ToastTags.toast(index) + ".action")
                        .pointerHoverIcon(PointerIcon.Hand)
                        .clickable { app.dismissToast(t.id); t.onAction?.invoke() }
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(t.action, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold), color = c.inversePrimary)
                }
            }
            Box(
                Modifier.padding(start = 4.dp).size(28.dp).clip(CircleShape).testTag(ToastTags.close(index))
                    .pointerHoverIcon(PointerIcon.Hand).clickable(role = androidx.compose.ui.semantics.Role.Button, onClickLabel = closeLabel) { dismiss() }
                    .semantics(mergeDescendants = true) { contentDescription = closeLabel },
                contentAlignment = Alignment.Center,
            ) {
                Icon(YoinSymbols.Close, null, Modifier.size(16.dp), tint = c.inverseOnSurface.copy(alpha = 0.7f))
            }
        }
        // Time left: a hairline along the bottom edge.
        Box(Modifier.matchParentSize(), contentAlignment = Alignment.BottomStart) {
            val ink = c.inversePrimary.copy(alpha = 0.7f)
            Box(
                Modifier.fillMaxWidth().height(2.dp).drawBehind {
                    val w = size.width * left.value.coerceIn(0f, 1f)
                    drawRoundRect(ink, size = androidx.compose.ui.geometry.Size(w, size.height), cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()))
                },
            )
        }
    }
}
