package com.gpo.yoin.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.TextStyle

internal fun TextStyle.withTabularFigures(): TextStyle = copy(fontFeatureSettings = "tnum")

/**
 * How much larger a Latin-only label is set among CJK ones. At one size Google Sans Flex's capitals stand 0.72 em
 * and its lowercase 0.51 em, while the system CJK face's ideographs fill about 0.8 em of theirs: "Blend" between
 * 收件箱 and 播放列表 read a size smaller and lighter than its neighbours (YOI-146). At 1.1× its capitals and
 * ascenders reach the ideographs' height and its stems their weight; the line height stays the role's.
 */
internal const val LatinAmongCjkScale = 1.1f

private val CjkLanguages = setOf("zh", "ja", "ko")

/**
 * [this] style for [text], a label set in a row of others (Library's chips): in a Chinese, Japanese or Korean UI,
 * a label with no CJK in it ("Blend", a service's name) is optically matched to its CJK neighbours
 * ([LatinAmongCjkScale]); any other label, and every label in another language, keeps the style as it is.
 */
@Composable
@ReadOnlyComposable
internal fun TextStyle.matchedAmongCjk(text: String): TextStyle {
    val language = LocalConfiguration.current.locales[0]?.language
    if (language !in CjkLanguages || !text.isLatinOnly()) return this
    return copy(fontSize = fontSize * LatinAmongCjkScale)
}

/** Letters, and only Latin ones (spaces, digits and punctuation allowed): no CJK to set it beside. */
internal fun String.isLatinOnly(): Boolean = any { it.isLetter() } &&
    all { !it.isLetter() || Character.UnicodeScript.of(it.code) == Character.UnicodeScript.LATIN }
