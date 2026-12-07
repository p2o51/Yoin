package com.gpo.yoin.golden

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gpo.yoin.ui.theme.ContinuousRoundedCornerShape
import com.gpo.yoin.ui.theme.GoogleSansFlex
import com.gpo.yoin.ui.theme.GoogleSansFlexRounded
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import com.gpo.yoin.ui.theme.YoinContainerShapes
import com.gpo.yoin.ui.theme.YoinSerifTitle
import com.gpo.yoin.ui.theme.YoinShapeTokens
import com.gpo.yoin.ui.theme.withTabularFigures
import org.junit.Rule
import org.junit.Test
import org.junit.experimental.categories.Category
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Goldens of `ui/theme` (KMP package K1 moves it into `:ui:core`): the default colour scheme's roles, the type
 * ramp in Google Sans Flex (Latin, figures, CJK fallback), the rounded and serif cuts, and the shape tokens.
 * `app/src/test/goldens/Theme/`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Category(GoldenTest::class)
class ThemeGoldens {

    @get:Rule
    val rule = createComposeRule()

    @Config(qualifiers = "w440dp-h1600dp-notnight-xhdpi")
    @Test fun lightEn() = rule.checkScenes("Theme", "light", "en", scenes)

    @Config(qualifiers = "w440dp-h1600dp-night-xhdpi")
    @Test fun darkEn() = rule.checkScenes("Theme", "dark", "en", scenes)

    @Config(qualifiers = "zh-rCN-w440dp-h1600dp-notnight-xhdpi")
    @Test fun lightZh() = rule.checkScenes("Theme", "light", "zh", scenes)

    @Config(qualifiers = "zh-rCN-w440dp-h1600dp-night-xhdpi")
    @Test fun darkZh() = rule.checkScenes("Theme", "dark", "zh", scenes)

    private val scenes = listOf(
        GoldenScene("color-scheme", widthDp = 420) { ColorRoles(MaterialTheme.colorScheme) },
        GoldenScene("type-ramp", widthDp = 420, textual = true) { zh -> TypeRamp(zh) },
        GoldenScene("font-cuts", textual = true) { zh -> FontCuts(zh) },
        GoldenScene("shapes", widthDp = 420) { Shapes() },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColorRoles(cs: ColorScheme) {
    val roles = listOf(
        "primary" to cs.primary, "onPrimary" to cs.onPrimary,
        "primaryContainer" to cs.primaryContainer, "onPrimaryContainer" to cs.onPrimaryContainer,
        "secondary" to cs.secondary, "onSecondary" to cs.onSecondary,
        "secondaryContainer" to cs.secondaryContainer, "onSecondaryContainer" to cs.onSecondaryContainer,
        "tertiary" to cs.tertiary, "onTertiary" to cs.onTertiary,
        "tertiaryContainer" to cs.tertiaryContainer, "onTertiaryContainer" to cs.onTertiaryContainer,
        "error" to cs.error, "errorContainer" to cs.errorContainer,
        "background" to cs.background, "onBackground" to cs.onBackground,
        "surface" to cs.surface, "onSurface" to cs.onSurface,
        "surfaceVariant" to cs.surfaceVariant, "onSurfaceVariant" to cs.onSurfaceVariant,
        "surfaceDim" to cs.surfaceDim, "surfaceBright" to cs.surfaceBright,
        "surfaceContainerLowest" to cs.surfaceContainerLowest, "surfaceContainerLow" to cs.surfaceContainerLow,
        "surfaceContainer" to cs.surfaceContainer, "surfaceContainerHigh" to cs.surfaceContainerHigh,
        "surfaceContainerHighest" to cs.surfaceContainerHighest, "inverseSurface" to cs.inverseSurface,
        "inversePrimary" to cs.inversePrimary, "outline" to cs.outline,
        "outlineVariant" to cs.outlineVariant, "scrim" to cs.scrim,
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        roles.forEach { (name, color) -> Swatch(name, color) }
    }
}

@Composable
private fun Swatch(name: String, color: Color) {
    Column(modifier = Modifier.width(92.dp)) {
        Box(
            modifier = Modifier
                .size(92.dp, 40.dp)
                .background(color, YoinShapeTokens.Small)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, YoinShapeTokens.Small),
        )
        Text(name, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
    }
}

@Composable
private fun TypeRamp(zh: Boolean) {
    val t = MaterialTheme.typography
    val ramp = listOf(
        "displayLarge" to t.displayLarge, "displayMedium" to t.displayMedium, "displaySmall" to t.displaySmall,
        "headlineLarge" to t.headlineLarge, "headlineMedium" to t.headlineMedium, "headlineSmall" to t.headlineSmall,
        "titleLarge" to t.titleLarge, "titleMedium" to t.titleMedium, "titleSmall" to t.titleSmall,
        "bodyLarge" to t.bodyLarge, "bodyMedium" to t.bodyMedium, "bodySmall" to t.bodySmall,
        "labelLarge" to t.labelLarge, "labelMedium" to t.labelMedium, "labelSmall" to t.labelSmall,
    )
    val sample = if (zh) "东京晚安 Yoin 12:04" else "Yoin Glass 12:04 东京"
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        ramp.forEach { (name, style) ->
            Text(
                "$name $sample",
                style = style,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun FontCuts(zh: Boolean) {
    val line = if (zh) "纸灯笼，带我回家 Aa" else "Paper lantern, home Aa"
    val ink = MaterialTheme.colorScheme.onSurface
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).forEach { weight ->
            Text(line, style = TextStyle(fontFamily = GoogleSansFlex, fontWeight = weight, fontSize = 18.sp), color = ink)
        }
        listOf(FontWeight.Medium, FontWeight.SemiBold).forEach { weight ->
            Text(
                line,
                style = TextStyle(fontFamily = GoogleSansFlexRounded, fontWeight = weight, fontSize = 22.sp),
                color = ink,
            )
        }
        Text(line, style = TextStyle(fontFamily = YoinSerifTitle, fontSize = 22.sp), color = ink)
        Text(
            "1:07 / 11:58 · 0123456789",
            style = MaterialTheme.typography.titleMedium.withTabularFigures(),
            color = ink,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Shapes() {
    val shapes: List<Shape> = listOf(
        YoinShapeTokens.ExtraSmall, YoinShapeTokens.Small, YoinShapeTokens.Medium, YoinShapeTokens.Large,
        YoinShapeTokens.LargeIncreased, YoinShapeTokens.ExtraLarge, YoinShapeTokens.ExtraLargeIncreased,
        YoinShapeTokens.ExtraExtraLarge, YoinShapeTokens.Full,
        YoinArtworkShapes.Thumb, YoinArtworkShapes.Cover, YoinArtworkShapes.Hero, YoinArtworkShapes.NowPlayingCover,
        YoinArtworkShapes.NowPlayingCoverDocked, YoinContainerShapes.Card, YoinContainerShapes.Panel,
        YoinContainerShapes.ListRow, ContinuousRoundedCornerShape(40.dp),
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        shapes.forEach { shape ->
            Box(
                modifier = Modifier
                    .size(88.dp)
                    .background(MaterialTheme.colorScheme.primaryContainer, shape)
                    .border(1.dp, MaterialTheme.colorScheme.primary, shape),
            )
        }
    }
}
