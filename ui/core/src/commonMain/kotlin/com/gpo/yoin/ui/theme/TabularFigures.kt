package com.gpo.yoin.ui.theme

import androidx.compose.ui.text.TextStyle

/** Figures of one width, for times, counts and scores that change in place. */
fun TextStyle.withTabularFigures(): TextStyle = copy(fontFeatureSettings = "tnum")
