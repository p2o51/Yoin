package com.gpo.yoin.ui.component

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
internal fun ExpressiveBackdropArtwork(
    model: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    shape: Shape,
    fallbackIcon: ImageVector,
    interactionSource: MutableInteractionSource? = null,
    fillFraction: Float = 1f,
    tonalElevation: Dp = 1.dp,
    shadowElevation: Dp = 0.dp,
    extractBackdropColors: Boolean = true,
    // A playlist's name: its letter cover stands in for missing artwork (ExpressiveMediaArtwork).
    fallbackName: String? = null,
) {
    // This artwork does not draw palette colors; only warm them for page-level backgrounds
    // when requested. Disabled Library cards need no color state or animations.
    if (extractBackdropColors) {
        rememberExpressiveBackdropColors(
            model = model,
            fallbackBaseColor = MaterialTheme.colorScheme.secondaryContainer,
            fallbackAccentColor = MaterialTheme.colorScheme.tertiaryContainer,
        )
    }

    Box(modifier = modifier) {
        ExpressiveMediaArtwork(
            model = model,
            contentDescription = contentDescription,
            modifier = Modifier
                .fillMaxSize(fillFraction)
                .align(Alignment.Center),
            shape = shape,
            fallbackIcon = fallbackIcon,
            interactionSource = interactionSource,
            tonalElevation = tonalElevation,
            shadowElevation = shadowElevation,
            fallbackName = fallbackName,
        )
    }
}
