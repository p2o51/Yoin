package com.gpo.yoin.ui.component

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import kotlin.math.abs
import kotlin.math.ln

/**
 * The words' colour on a [container] on its way from one colour to another: whichever of [one] and [other] reads
 * better on it just now. It turns once, half-way; two colours animated against each other meet in one tone, and the
 * words are gone there.
 */
internal fun turningInk(container: Color, one: Color, other: Color): Color =
    if (toneGap(container, one) >= toneGap(container, other)) one else other

/** How far apart two colours read: their contrast, as a log. */
internal fun toneGap(a: Color, b: Color): Float = abs(ln((a.luminance() + 0.05f) / (b.luminance() + 0.05f)))
