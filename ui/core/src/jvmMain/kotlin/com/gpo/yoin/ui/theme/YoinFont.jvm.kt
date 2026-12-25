package com.gpo.yoin.ui.theme

import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import java.util.concurrent.ConcurrentHashMap

private val fontBytes = ConcurrentHashMap<String, ByteArray>()

/**
 * Compose caches a desktop typeface by the font's identity, weight and style, not by its axes, and a resource font's
 * identity is only its file. The cuts of the variable file would all draw as whichever was laid out first, so each
 * one is named after its axes here.
 */
actual fun yoinFont(file: GoogleSansFlexFile, weight: FontWeight, axes: Map<String, Float>): Font {
    val resource = "font/google_sans_flex_" + when (file) {
        GoogleSansFlexFile.Regular -> "400"
        GoogleSansFlexFile.Medium -> "500"
        GoogleSansFlexFile.SemiBold -> "600"
        GoogleSansFlexFile.Bold -> "700"
        GoogleSansFlexFile.Variable -> "variable"
    } + ".ttf"
    return Font(
        identity = resource + axes.entries.joinToString("") { (tag, value) -> ":$tag=$value" },
        getData = { fontBytes.getOrPut(resource) { readFont(resource) } },
        weight = weight,
        style = FontStyle.Normal,
        variationSettings = FontVariation.Settings(
            *axes.map { (tag, value) -> FontVariation.Setting(tag, value) }.toTypedArray(),
        ),
    )
}

private fun readFont(resource: String): ByteArray =
    checkNotNull(GoogleSansFlexFile::class.java.classLoader.getResourceAsStream(resource)) { "No $resource on the classpath" }
        .use { it.readBytes() }
