package com.gpo.yoin.ui.component

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.graphics.createBitmap
import com.gpo.yoin.R
import com.gpo.yoin.ui.memories.emblem.GrooveKind
import com.gpo.yoin.ui.memories.emblem.GrooveNeutrals
import com.gpo.yoin.ui.memories.emblem.drawGrooveEmblemAtRest
import com.gpo.yoin.ui.theme.defaultColorScheme
import kotlin.math.roundToInt

/**
 * [ScoreEmblem] as a bitmap, for surfaces that cannot compose — the home-screen widgets (RemoteViews). The very
 * emblem the app draws, at rest (no tilt, no award), drawn natively at [size] and rasterised at [pxPerDp].
 * [dark] picks the emblem's dark-theme colours and its neutral tokens (Yoin's default scheme, from the wallpaper),
 * since a bitmap cannot follow the theme by itself: redraw it when the theme changes.
 */
fun scoreEmblemBitmap(
    context: Context,
    score: Double?,
    kind: ScoreEmblemKind,
    trackRated: List<Boolean>,
    colors: ScoreEmblemColors,
    size: Dp,
    pxPerDp: Float,
    dark: Boolean,
    surface: ScoreEmblemSurface = ScoreEmblemSurface.Artwork,
): Bitmap {
    val px = (size.value * pxPerDp).roundToInt().coerceAtLeast(1)
    val bitmap = createBitmap(px, px)
    val density = Density(pxPerDp)
    val measurer = TextMeasurer(
        defaultFontFamilyResolver = createFontFamilyResolver(context),
        defaultDensity = density,
        defaultLayoutDirection = LayoutDirection.Ltr,
        cacheSize = 0,
    )
    val neutrals = GrooveNeutrals.from(defaultColorScheme(context, dark))
    val model = scoreEmblemModel(score, kind, trackRated, colors.toMemoryPalette())
    CanvasDrawScope().draw(density, LayoutDirection.Ltr, Canvas(bitmap.asImageBitmap()), Size(px.toFloat(), px.toFloat())) {
        drawGrooveEmblemAtRest(
            scope = this,
            model = model,
            sizeDp = size.value,
            surface = surface.toGrooveSurface(),
            neutrals = neutrals,
            textMeasurer = measurer,
            unratedWord = context.getString(R.string.mem_emblem_unrated),
        )
    }
    return bitmap
}

/** What a screen reader says for the emblem ("Album rating 9.2", "Track average 7.8", "Not rated"), as [ScoreEmblem]. */
fun scoreEmblemDescription(context: Context, score: Double?, kind: ScoreEmblemKind): String {
    val model = scoreEmblemModel(score, kind, emptyList(), com.gpo.yoin.ui.memories.showcase.MemoryPaletteSamples.M1)
    return when {
        model.kind == GrooveKind.Unrated || model.score == null -> context.getString(R.string.mem_cd_emblem_unrated)
        model.kind == GrooveKind.Album -> context.getString(R.string.mem_cd_emblem_album, model.scoreText)
        else -> context.getString(R.string.mem_cd_emblem_average, model.scoreText)
    }
}
