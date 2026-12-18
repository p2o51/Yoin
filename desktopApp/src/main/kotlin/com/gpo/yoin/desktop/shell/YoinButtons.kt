package com.gpo.yoin.desktop.shell

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonShapes
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.ported.theme.YoinMotion

/**
 * The desktop's buttons (YOI-75): no shadow on hover or press (Material's filled and tonal buttons rise 1 dp on
 * hover, which reads as a grey smudge on the light surfaces), and Material 3 Expressive's squeeze instead, kept
 * light: pressed, the pill's corners tighten to 12 dp and the button shrinks to 97 %. Hover keeps only the state layer.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private val SqueezeShapes = ButtonShapes(shape = RoundedCornerShape(percent = 50), pressedShape = RoundedCornerShape(12.dp))

private const val PRESSED_SCALE = 0.97f

@Composable
private fun Modifier.squeeze(source: MutableInteractionSource): Modifier {
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) YoinMotion.scaleFrom(PRESSED_SCALE) else 1f, YoinMotion.fastSpatialSpring())
    return this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun YoinButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    val source = remember { MutableInteractionSource() }
    Button(
        onClick = onClick, shapes = SqueezeShapes, modifier = modifier.squeeze(source), enabled = enabled,
        elevation = null, interactionSource = source, content = content,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun YoinTonalButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    val source = remember { MutableInteractionSource() }
    FilledTonalButton(
        onClick = onClick, shapes = SqueezeShapes, modifier = modifier.squeeze(source), enabled = enabled,
        elevation = null, interactionSource = source, content = content,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun YoinOutlinedButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    val source = remember { MutableInteractionSource() }
    OutlinedButton(
        onClick = onClick, shapes = SqueezeShapes, modifier = modifier.squeeze(source), enabled = enabled,
        elevation = null, interactionSource = source, content = content,
    )
}
