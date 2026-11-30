package com.gpo.yoin.widget

import android.content.Context
import android.os.Build
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.size
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.unit.ColorProvider
import com.gpo.yoin.R
import com.gpo.yoin.symbols.R as SymbolsR

/*
 * The redesign's widget chrome (2026-11 widgets proposal, decision 5): the outer corner follows the launcher
 * (`system_app_widget_background_radius`, Android 12+), inner pieces use `system_app_widget_inner_radius`, and the
 * keys keep Yoin's shape language — the play key a rounded square (24/64 of its size) that becomes a circle while
 * playing, the secondary keys circles. Before Android 12 the corners come from tinted shape drawables.
 */

/** The launcher's widget corner, in dp (24dp before Android 12, where launchers don't round widgets). */
internal fun widgetOuterRadius(context: Context): Dp {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return 24.dp
    val res = context.resources
    return (res.getDimension(android.R.dimen.system_app_widget_background_radius) / res.displayMetrics.density).dp
}

/** The launcher's radius for a piece inside the widget (a segment, a panel), in dp. */
internal fun widgetInnerRadius(context: Context): Dp {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return 16.dp
    val res = context.resources
    return (res.getDimension(android.R.dimen.system_app_widget_inner_radius) / res.displayMetrics.density).dp
}

/** The widget's own surface: [color] with the system's widget corner. */
internal fun GlanceModifier.widgetSurface(color: ColorProvider): GlanceModifier =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        background(color).cornerRadius(android.R.dimen.system_app_widget_background_radius)
    } else {
        roundedBackground(color, 24.dp)
    }

/** Clips what is inside to the system's widget corner (connected segments keep their own seam radius). */
internal fun GlanceModifier.widgetClip(): GlanceModifier =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        cornerRadius(android.R.dimen.system_app_widget_background_radius)
    } else {
        this
    }

/**
 * One of two connected segments: before Android 12 the old drawable ([fallback], outer corners 28, seam 16); from
 * 12 a flat piece with a [seam] radius, the outer corners cut by [widgetClip] on the parent.
 */
internal fun GlanceModifier.widgetSegment(color: ColorProvider, seam: Dp, @DrawableRes fallback: Int): GlanceModifier =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        background(color).cornerRadius(seam)
    } else {
        shapeBackground(fallback, color)
    }

/** A rounded piece inside the widget. */
internal fun GlanceModifier.widgetPanel(color: ColorProvider, radius: Dp): GlanceModifier =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) background(color).cornerRadius(radius) else roundedBackground(color, radius)

private fun GlanceModifier.keyShape(size: Dp, round: Boolean, color: ColorProvider): GlanceModifier =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        background(color).cornerRadius(if (round) size / 2 else size * (24f / 64f))
    } else {
        shapeBackground(
            when {
                round -> R.drawable.widget_circle
                size >= 60.dp -> R.drawable.widget_play_square
                else -> R.drawable.widget_play_square_small
            },
            color,
        )
    }

/**
 * Continue playing's key: play (a rounded square) or, while playing, pause (a circle) — the same morph the app's
 * play button makes. [modifier] carries the action.
 */
@Composable
internal fun WidgetTransportKey(
    size: Dp,
    playing: Boolean,
    color: ColorProvider,
    iconColor: ColorProvider,
    description: String,
    modifier: GlanceModifier = GlanceModifier,
) {
    Box(
        modifier = modifier.size(size).keyShape(size, round = playing, color = color).semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Image(
            provider = ImageProvider(if (playing) SymbolsR.drawable.ic_yoin_pause_filled else SymbolsR.drawable.ic_yoin_play_filled),
            contentDescription = null,
            colorFilter = ColorFilter.tint(iconColor),
            modifier = GlanceModifier.size(size * 0.42f),
        )
    }
}

/** A secondary round key (next, shuffle): [icon] on a [color] circle. */
@Composable
internal fun WidgetRoundKey(
    size: Dp,
    @DrawableRes icon: Int,
    color: ColorProvider,
    iconColor: ColorProvider,
    description: String,
    modifier: GlanceModifier = GlanceModifier,
) {
    Box(
        modifier = modifier.size(size).keyShape(size, round = true, color = color).semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Image(
            provider = ImageProvider(icon),
            contentDescription = null,
            colorFilter = ColorFilter.tint(iconColor),
            modifier = GlanceModifier.size(size * 0.46f),
        )
    }
}
