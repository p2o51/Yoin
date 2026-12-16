package com.gpo.yoin.desktop.shell

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.PopKey
import com.gpo.yoin.desktop.app.RichTipSpec
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.ported.theme.YoinMotion
import com.gpo.yoin.desktop.ported.theme.YoinShapeTokens
import com.gpo.yoin.symbols.YoinSymbols
import kotlin.math.roundToInt

object TipTags {
    const val CARD = "tip"
    const val RING = "tip.ring"
    const val GOT_IT = "tip.gotIt"
}

/** Closes the first-run tip (Got it, Esc, or the gesture it explains). */
fun YoinApp.dismissTip() {
    val t = tip ?: return
    tip = null
    t.onDismiss()
}

@Composable
fun RichTipHost(app: YoinApp) {
    Presence(app.tip) { spec, visible, onGone ->
        val anchor = app.anchors[spec.anchor] ?: return@Presence
        RichTip(app, spec, anchor, visible, onGone)
    }
}

/**
 * A first-run rich tip (replaces the one-time snackbar): a 320 card anchored under the thing it explains, with a
 * primary ring on that thing; no scrim, nothing blocked. Got it, Esc, or using the gesture closes it.
 */
@Composable
private fun RichTip(app: YoinApp, spec: RichTipSpec, firstRow: Rect, visible: Boolean, onGone: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val ring = Rect(firstRow.left, firstRow.top, firstRow.right, firstRow.top + firstRow.height * spec.ringRows)
    KeyLayerEffect(app, enabled = visible) { k -> if (k.key == PopKey.ESCAPE) { app.dismissTip(); true } else false }
    val shown by animateFloatAsState(if (visible) 1f else 0f, YoinMotion.defaultEffectsSpec())
    val density = LocalDensity.current
    Box(Modifier.fillMaxSize()) {
        with(density) {
            Box(
                Modifier.offset { IntOffset(ring.left.roundToInt(), ring.top.roundToInt()) }
                    .size(ring.width.toDp(), ring.height.toDp())
                    .graphicsLayer { alpha = shown }
                    .testTag(TipTags.RING)
                    .border(6.dp, c.primary.copy(alpha = 0.18f), RoundedCornerShape(16.dp))
                    .padding(4.dp)
                    .border(2.dp, c.primary, RoundedCornerShape(12.dp)),
            )
        }
        val gap = with(density) { 24.dp.toPx() }
        AnchoredSurface(
            anchor = Rect(ring.left + gap, ring.top, ring.left + gap + with(density) { 260.dp.toPx() }, ring.bottom),
            side = PopSide.BELOW,
            align = PopAlign.START,
            gap = 10.dp,
            visible = visible,
            onGone = onGone,
            shape = YoinShapeTokens.LargeIncreased,
            width = 320.dp,
            modifier = Modifier.testTag(TipTags.CARD),
        ) {
            Column(Modifier.padding(start = 20.dp, end = 16.dp, top = 16.dp, bottom = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(YoinSymbols.Sparkle, null, Modifier.size(14.dp), tint = c.primary)
                    Text(spec.eyebrow, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold), color = c.primary, modifier = Modifier.padding(start = 6.dp))
                }
                Text(spec.title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold), color = c.onSurface, modifier = Modifier.padding(top = 6.dp))
                Column(Modifier.padding(top = 8.dp)) {
                    spec.rows.forEach { (k, v) ->
                        Row(Modifier.padding(vertical = 3.dp)) {
                            Text(k, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium), color = c.onSurface, modifier = Modifier.width(104.dp))
                            Text(v, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        // A tip with no footer (Settings' Backup and migration) has no ? sheet entry to point at.
                        if (spec.footer.isNotEmpty()) {
                            Text(spec.footer, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, modifier = Modifier.padding(end = 6.dp))
                            Kbd("?")
                        }
                    }
                    PopTextButton(spec.gotIt, Modifier.testTag(TipTags.GOT_IT)) { app.dismissTip() }
                }
            }
        }
    }
}
