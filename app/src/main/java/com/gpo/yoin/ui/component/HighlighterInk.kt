package com.gpo.yoin.ui.component

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import hct.Hct

/**
 * The marker pen behind a search hit (Library search's tiles, the scrapbook's mention clippings), drawn under text in
 * the page's own on-surface colour.
 *
 * Light: the tertiary container, a pale marker under dark text. Dark (owner 2026-12-03, 「深色模式荧光笔没有改」):
 * SPEC_2025's dark tertiary container is a bright tone, so the light text on it washed out (a lime band behind
 * "GRWM"). The ink keeps that container's hue and chroma at [DarkHighlighterTone], a dark marker the light text
 * reads on, as the lyrics' selection keeps its text readable on its own container.
 */
internal fun searchHighlighterInk(scheme: ColorScheme): Color {
    if (scheme.surface.luminance() >= 0.5f) return scheme.tertiaryContainer
    val container = Hct.fromInt(scheme.tertiaryContainer.toArgb())
    return Color(Hct.from(container.hue, container.chroma, DarkHighlighterTone).toInt())
}

/** The dark marker's HCT tone: M3's classic dark container tone, well under on-surface (~T90). */
internal const val DarkHighlighterTone = 30.0
