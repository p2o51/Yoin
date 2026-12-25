package com.gpo.yoin.desktop.theme

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign

/** Centred variant, for numbers in round slots. */
fun TextStyle.centred(): TextStyle = copy(textAlign = TextAlign.Center)
