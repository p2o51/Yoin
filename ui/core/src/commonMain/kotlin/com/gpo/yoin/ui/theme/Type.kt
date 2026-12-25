package com.gpo.yoin.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.gpo.yoin.shared.tokens.YoinTokens

/** Every GSF font goes through [yoinFont] so CJK fallback keeps its weight (Samsung). */
val GoogleSansFlex = FontFamily(
    yoinFont(GoogleSansFlexFile.Regular, FontWeight.Normal),
    yoinFont(GoogleSansFlexFile.Medium, FontWeight.Medium),
    yoinFont(GoogleSansFlexFile.SemiBold, FontWeight.SemiBold),
    yoinFont(GoogleSansFlexFile.Bold, FontWeight.Bold),
)

/**
 * Rounded cuts from the FULL Google Sans Flex variable font (ROND 100 +
 * exact wght instancing) — the softened-terminal voice the four static
 * files can't produce. Reserved for the lyric current line, where the
 * rounding reads at display sizes, and the landing mascot's speech bubble
 * (its voice).
 */
val GoogleSansFlexRounded = FontFamily(
    roundedFont(YoinTokens.Typography.roundedMedium),
    roundedFont(YoinTokens.Typography.roundedSemiBold),
)

/**
 * The steps from [GoogleSansFlex] Normal to [GoogleSansFlexRounded] SemiBold: weight and roundness grow together,
 * for a lyric line on its way to being the current one and back. Resting text never uses them.
 */
val GoogleSansFlexRounding = FontFamily(
    listOf(450 to 25f, 500 to 50f, 550 to 75f).map { (weight, round) ->
        yoinFont(
            GoogleSansFlexFile.Variable,
            FontWeight(weight),
            mapOf("wght" to weight.toFloat(), "ROND" to round),
        )
    },
)

/** One rounded cut: the token's wght as both the font weight and the axis, plus its ROND. */
private fun roundedFont(axes: YoinTokens.Typography.Axes, opticalSize: Float? = null) = yoinFont(
    GoogleSansFlexFile.Variable,
    FontWeight(axes.weight),
    buildMap {
        put("wght", axes.weight.toFloat())
        put("ROND", axes.round.toFloat())
        opticalSize?.let { put("opsz", it) }
    },
)

/**
 * The optical size large titles (24sp and up) are cut at. The four static files are the variable font's
 * text master (opsz 18): at display sizes its spacing reads loose. opsz 72 is the display master — tighter
 * Latin fitting (≈3–5 % narrower at the same size), finer joins. Letter-spacing is unchanged; the CJK
 * fallback ([yoinFont]) has no opsz axis and draws exactly as before.
 */
private val DisplayOpticalSize = YoinTokens.Typography.DISPLAY_OPTICAL_SIZE.toFloat()

/** Text this size (sp) and larger is a display title and takes the display optical size. */
val DisplayTypeMinSp = YoinTokens.Typography.DISPLAY_MIN_SIZE.toFloat()

/**
 * Google Sans Flex at the display optical size ([DisplayOpticalSize]): the M3 display / headline roles.
 * Same four weights as [GoogleSansFlex], instanced from the variable font, so a role copied to SemiBold
 * or Bold stays in the display cut.
 */
val GoogleSansFlexDisplay = FontFamily(
    displayFont(FontWeight.Normal),
    displayFont(FontWeight.Medium),
    displayFont(FontWeight.SemiBold),
    displayFont(FontWeight.Bold),
)

private fun displayFont(weight: FontWeight) = yoinFont(
    GoogleSansFlexFile.Variable,
    weight,
    mapOf("wght" to weight.weight.toFloat(), "opsz" to DisplayOpticalSize),
)

/** [GoogleSansFlexRounded] at the display optical size: Home's greeting title, the share cards' big lyric. */
val GoogleSansFlexRoundedDisplay = FontFamily(
    roundedFont(YoinTokens.Typography.roundedMedium, DisplayOpticalSize),
    roundedFont(YoinTokens.Typography.roundedSemiBold, DisplayOpticalSize),
)

/**
 * 记忆表面（Memories 卡 + 首页 Jump Back In）的字体法则（owner 定稿 2026-07-26，
 * 同日收窄）：
 *
 *  - **宋体只属于 AI 拟题（memoryTitle）**——那一枚生成的标题，在 JBI memory
 *    卡与 Memories 卡印章旁两处出现。其它标题（专辑名、歌名）维持 GSF，只做
 *    字号加大。Pixel 上 [FontFamily.Serif] 解析到 Noto Serif / Noto Serif CJK
 *    （思源宋体同源字形）；部分 OEM ROM 裁掉 CJK 衬线包时中文会静默落回黑体
 *    —— 层级仍由字号/字重兜底，不视为损坏。
 *  - **用户正文**：乐评、笔记、日记（Memories 卡、日记写作、专辑第 2 页）也用
 *    GSF（owner T1，2026-10-07：不再用系统默认字面，全 app 不留 Roboto）。
 *  - **GSF = 其余一切**：界面标题、Yoin 文案（带署名）、数字、标签、按钮维持
 *    [GoogleSansFlex]。
 */
val YoinSerifTitle = FontFamily.Serif

private val defaultTypography = Typography()

/**
 * MD3 type scale using Google Sans Flex, with tracking retuned for it.
 *
 * The M3 defaults carry Roboto's letter-spacing (body +0.25…0.5sp, labels
 * +0.5sp). Google Sans Flex is drawn with wider, rounder counters and is
 * meant to be set solid — and half of this app's content is CJK, where
 * positive tracking visibly scatters the glyphs. So: 0 across the scale,
 * except a hair (+0.1sp) on the two smallest label styles where tiny Latin
 * text benefits from a touch of air. Deliberate per-moment exceptions (the
 * Now Playing time's play-state tracking pulse) stay local to their screens.
 *
 * Display and headline roles (24sp and up) use [GoogleSansFlexDisplay], the display optical size;
 * title and smaller keep the static text cut.
 */
val YoinTypography = Typography(
    displayLarge = defaultTypography.displayLarge.copy(
        fontFamily = GoogleSansFlexDisplay,
        letterSpacing = 0.sp,
    ),
    displayMedium = defaultTypography.displayMedium.copy(
        fontFamily = GoogleSansFlexDisplay,
        letterSpacing = 0.sp,
    ),
    displaySmall = defaultTypography.displaySmall.copy(
        fontFamily = GoogleSansFlexDisplay,
        letterSpacing = 0.sp,
    ),
    headlineLarge = defaultTypography.headlineLarge.copy(
        fontFamily = GoogleSansFlexDisplay,
        letterSpacing = 0.sp,
    ),
    headlineMedium = defaultTypography.headlineMedium.copy(
        fontFamily = GoogleSansFlexDisplay,
        letterSpacing = 0.sp,
    ),
    headlineSmall = defaultTypography.headlineSmall.copy(
        fontFamily = GoogleSansFlexDisplay,
        letterSpacing = 0.sp,
    ),
    titleLarge = defaultTypography.titleLarge.copy(
        fontFamily = GoogleSansFlex,
        letterSpacing = 0.sp,
    ),
    titleMedium = defaultTypography.titleMedium.copy(
        fontFamily = GoogleSansFlex,
        letterSpacing = 0.sp,
    ),
    titleSmall = defaultTypography.titleSmall.copy(
        fontFamily = GoogleSansFlex,
        letterSpacing = 0.sp,
    ),
    bodyLarge = defaultTypography.bodyLarge.copy(
        fontFamily = GoogleSansFlex,
        letterSpacing = 0.sp,
    ),
    bodyMedium = defaultTypography.bodyMedium.copy(
        fontFamily = GoogleSansFlex,
        letterSpacing = 0.sp,
    ),
    bodySmall = defaultTypography.bodySmall.copy(
        fontFamily = GoogleSansFlex,
        letterSpacing = 0.sp,
    ),
    labelLarge = defaultTypography.labelLarge.copy(
        fontFamily = GoogleSansFlex,
        letterSpacing = 0.sp,
    ),
    labelMedium = defaultTypography.labelMedium.copy(
        fontFamily = GoogleSansFlex,
        letterSpacing = 0.1.sp,
    ),
    labelSmall = defaultTypography.labelSmall.copy(
        fontFamily = GoogleSansFlex,
        letterSpacing = 0.1.sp,
    ),
)

/** One letter drawn as a mark in this style's family: its own weight and size, and nothing else of the style. */
fun TextStyle.glyph(weight: FontWeight, size: TextUnit): TextStyle =
    TextStyle(fontFamily = fontFamily, fontWeight = weight, fontSize = size, letterSpacing = 0.sp)
