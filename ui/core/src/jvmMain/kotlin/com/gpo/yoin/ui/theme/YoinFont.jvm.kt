package com.gpo.yoin.ui.theme

import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font

actual fun yoinFont(file: GoogleSansFlexFile, weight: FontWeight, axes: Map<String, Float>): Font = Font(
    resource = "font/google_sans_flex_" + when (file) {
        GoogleSansFlexFile.Regular -> "400"
        GoogleSansFlexFile.Medium -> "500"
        GoogleSansFlexFile.SemiBold -> "600"
        GoogleSansFlexFile.Bold -> "700"
        GoogleSansFlexFile.Variable -> "variable"
    } + ".ttf",
    weight = weight,
    variationSettings = FontVariation.Settings(
        *axes.map { (tag, value) -> FontVariation.Setting(tag, value) }.toTypedArray(),
    ),
)
