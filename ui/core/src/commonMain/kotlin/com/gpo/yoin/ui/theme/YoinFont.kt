package com.gpo.yoin.ui.theme

import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontWeight

/** The Google Sans Flex files Yoin ships (`ui/core/src/sharedRes/font`): four static text cuts and the variable font. */
enum class GoogleSansFlexFile { Regular, Medium, SemiBold, Bold, Variable }

/**
 * A Google Sans Flex [Font]: [file] drawn as [weight], with variation settings [axes] (`wght`, `ROND`, `wdth`, `opsz` …).
 *
 * Android keeps the weight of the Chinese, Japanese and Korean glyphs Google Sans Flex doesn't have
 * (`CjkFallbackFont`); the desktop's text engine does that by itself.
 */
expect fun yoinFont(file: GoogleSansFlexFile, weight: FontWeight, axes: Map<String, Float> = emptyMap()): Font
