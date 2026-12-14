package com.gpo.yoin.desktop.shell

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.ConfirmSpec
import com.gpo.yoin.desktop.app.PopKey
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.image.CoverImage
import com.gpo.yoin.desktop.ported.theme.YoinArtworkShapes
import com.gpo.yoin.desktop.ported.theme.YoinMotion
import com.gpo.yoin.desktop.ported.theme.YoinShapeTokens
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.dialog_esc_hint
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

object DialogTags {
    const val DIALOG = "dialog"
    const val SCRIM = "dialog.scrim"
    const val CANCEL = "dialog.cancel"
    const val CONFIRM = "dialog.confirm"
}

@Composable
fun ConfirmDialogHost(app: YoinApp) {
    Presence(app.dialog) { spec, visible, onGone -> ConfirmDialog(app, spec, visible, onGone) }
}

/**
 * The desktop confirm dialog: centred, 400 wide, on a 32 % scrim over everything (the bar included) that does not
 * dismiss it. The red 9-sided cookie is the bar's "release to clear" shape. Focus starts on Cancel (the safe button);
 * Tab moves it, ↩ (or Space) presses the focused button, Esc cancels. It opens 0.9 → 1 on the default spatial spring.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ConfirmDialog(app: YoinApp, spec: ConfirmSpec, visible: Boolean, onGone: () -> Unit) {
    var focus by remember { mutableIntStateOf(0) }
    fun cancel() {
        if (app.dialog == spec) app.dialog = null
    }
    fun confirm() {
        if (app.dialog == spec) app.dialog = null
        spec.onConfirm()
    }
    KeyLayerEffect(app, enabled = visible) { k ->
        when (k.key) {
            PopKey.TAB, PopKey.SHIFT_TAB, PopKey.LEFT, PopKey.RIGHT -> focus = 1 - focus
            PopKey.ENTER, PopKey.SPACE -> if (focus == 0) cancel() else confirm()
            PopKey.ESCAPE -> cancel()
            PopKey.CMD_ENTER -> return@KeyLayerEffect false
            else -> Unit
        }
        true
    }
    // Desktop (YOI-61): fully drawn in its first frame, a ≈ 74 ms fade out; no 0.9 → 1 grow.
    val scale = remember { Animatable(YoinMotion.scaleFrom(0.9f)) }
    val alpha = remember { Animatable(if (YoinMotion.surfacesOpenInstantly) 1f else 0f) }
    val gone by rememberUpdatedState(onGone)
    LaunchedEffect(visible) {
        coroutineScope {
            if (visible) {
                launch { scale.animateTo(1f, YoinMotion.spatialSpring()) }
                launch { alpha.animateTo(1f, YoinMotion.defaultEffectsSpec()) }
            } else {
                launch { scale.animateTo(YoinMotion.scaleFrom(0.97f), YoinMotion.surfaceExitSpec()) }
                launch { alpha.animateTo(0f, YoinMotion.surfaceExitSpec()) }
            }
        }
        if (!visible) gone()
    }
    val c = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        // A modal scrim: it takes every press and does nothing with it (Esc / Cancel close the dialog).
        Box(
            Modifier.fillMaxSize().testTag(DialogTags.SCRIM)
                .graphicsLayer { this.alpha = alpha.value.coerceIn(0f, 1f) }
                .background(c.scrim.copy(alpha = 0.32f))
                .pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false).consume() } },
        )
        Column(
            Modifier.padding(bottom = 40.dp).width(400.dp).testTag(DialogTags.DIALOG)
                .graphicsLayer {
                    scaleX = scale.value
                    scaleY = scale.value
                    this.alpha = alpha.value.coerceIn(0f, 1f)
                }
                .popSurface(YoinShapeTokens.ExtraLarge, c.surfaceContainerHigh)
                .padding(24.dp),
        ) {
            spec.icon?.let { icon ->
                Box(Modifier.size(48.dp).clip(MaterialShapes.Cookie9Sided.toShape()).background(c.errorContainer), contentAlignment = Alignment.Center) {
                    Icon(icon, null, Modifier.size(24.dp), tint = c.onErrorContainer)
                }
                Spacer(Modifier.size(16.dp))
            }
            Text(spec.title, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Medium), color = c.onSurface)
            Spacer(Modifier.size(8.dp))
            Text(spec.body, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
            if (spec.objectTitle != null) {
                Row(
                    Modifier.padding(top = 16.dp, bottom = 4.dp).fillMaxWidth().clip(YoinShapeTokens.Large).background(c.surfaceContainerHighest).padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CoverImage(spec.objectCover, Modifier.size(40.dp), YoinArtworkShapes.Thumb, requestSize = 80.dp)
                    Column(Modifier.padding(start = 12.dp)) {
                        Text(spec.objectTitle, style = MaterialTheme.typography.titleSmall, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        spec.objectSubtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                }
            }
            Row(Modifier.padding(top = 24.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Kbd("Esc")
                    Text(stringResource(Res.string.dialog_esc_hint), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, modifier = Modifier.padding(start = 6.dp))
                }
                PopFilledButton(
                    spec.cancel, Modifier.testTag(DialogTags.CANCEL), container = c.secondaryContainer, content = c.onSecondaryContainer, focused = focus == 0,
                ) { cancel() }
                PopFilledButton(
                    spec.confirm, Modifier.testTag(DialogTags.CONFIRM), container = c.error, content = c.onError, focused = focus == 1,
                ) { confirm() }
            }
        }
    }
}
