package com.gpo.yoin.golden

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import com.gpo.yoin.ui.component.ExplicitBadge
import com.gpo.yoin.ui.component.ExplicitTitle
import com.gpo.yoin.ui.component.MarqueeText
import com.gpo.yoin.ui.component.MetaFlow
import com.gpo.yoin.ui.component.MetaGroup
import com.gpo.yoin.ui.component.MetaLine
import com.gpo.yoin.ui.component.MetaOverflow
import com.gpo.yoin.ui.component.MorphProgressShape
import com.gpo.yoin.ui.component.RatingSlider
import com.gpo.yoin.ui.component.ScoreEmblem
import com.gpo.yoin.ui.component.ScoreEmblemColors
import com.gpo.yoin.ui.component.ScoreEmblemKind
import com.gpo.yoin.ui.component.ScoreEmblemSurface
import com.gpo.yoin.ui.component.WaveProgressBar
import com.gpo.yoin.ui.component.YoinArmTransform
import com.gpo.yoin.ui.component.YoinMark
import com.gpo.yoin.ui.component.dashedOutline
import com.gpo.yoin.ui.component.durationMetaGroup
import com.gpo.yoin.ui.component.edgeFade
import com.gpo.yoin.ui.component.formatTotalDuration
import com.gpo.yoin.ui.component.formatTrackDuration
import com.gpo.yoin.ui.component.ratingLabel
import com.gpo.yoin.ui.component.rememberPressMorphShape
import com.gpo.yoin.ui.theme.YoinShapeTokens
import org.junit.Rule
import org.junit.Test
import org.junit.experimental.categories.Category
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Goldens of the leaf components KMP package K4 moves into `:ui:components` (the ones the Mac already has copies
 * of, and their neighbours): wave progress, press morph, edge fade, rating slider and its format, score emblem,
 * dashed outline, Yoin mark, marquee, meta line, Explicit badge, durations. `app/src/test/goldens/LeafComponents/`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Category(GoldenTest::class)
class LeafComponentGoldens {

    @get:Rule
    val rule = createComposeRule()

    @Config(qualifiers = "w440dp-h1000dp-notnight-xhdpi")
    @Test fun lightEn() = rule.checkScenes(Group, "light", "en", scenes)

    @Config(qualifiers = "w440dp-h1000dp-night-xhdpi")
    @Test fun darkEn() = rule.checkScenes(Group, "dark", "en", scenes)

    @Config(qualifiers = "zh-rCN-w440dp-h1000dp-notnight-xhdpi")
    @Test fun lightZh() = rule.checkScenes(Group, "light", "zh", scenes)

    @Config(qualifiers = "zh-rCN-w440dp-h1000dp-night-xhdpi")
    @Test fun darkZh() = rule.checkScenes(Group, "dark", "zh", scenes)

    private val scenes = listOf(
        GoldenScene("wave-progress") { WaveProgress() },
        GoldenScene("press-morph") { PressMorph() },
        GoldenScene("edge-fade", textual = true) { zh -> EdgeFadeSample(zh) },
        GoldenScene("rating-slider", textual = true) { zh -> Ratings(zh) },
        GoldenScene("score-emblem", textual = true) { ScoreEmblems() },
        GoldenScene("dashed-outline") { DashedOutlines() },
        GoldenScene("yoin-mark") { YoinMarks() },
        GoldenScene("marquee", textual = true) { zh -> Marquee(zh) },
        GoldenScene("meta-line", textual = true) { zh -> MetaLines(zh) },
        GoldenScene("explicit-badge", textual = true) { zh -> ExplicitBadges(zh) },
    )

    private companion object {
        const val Group = "LeafComponents"
    }
}

@Composable
private fun WaveProgress() {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        WaveProgressBar(progress = 0.42f, buffered = 0.72f, durationMs = 220_000L, onSeek = {}, modifier = Modifier.fillMaxWidth())
        WaveProgressBar(
            progress = 0.42f,
            buffered = 0.72f,
            durationMs = 220_000L,
            onSeek = {},
            isPlaying = false,
            modifier = Modifier.fillMaxWidth(),
        )
        WaveProgressBar(
            progress = 0.8f,
            buffered = 1f,
            durationMs = 220_000L,
            onSeek = {},
            noteAnchorsMs = listOf(30_000L, 95_000L, 150_000L),
            modifier = Modifier.fillMaxWidth(),
        )
        WaveProgressBar(progress = 0f, buffered = 0f, durationMs = 0L, onSeek = {}, modifier = Modifier.fillMaxWidth())
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PressMorph() {
    val color = MaterialTheme.colorScheme.primaryContainer
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        listOf(MaterialShapes.Cookie9Sided, MaterialShapes.Circle, MaterialShapes.Square).forEach { base ->
            val morph = remember(base) { Morph(base, MaterialShapes.Triangle) }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                listOf(0f, 0.25f, 0.5f, 0.75f, 1f).forEach { progress ->
                    Box(Modifier.size(52.dp).background(color, MorphProgressShape(morph, progress)))
                }
            }
        }
        // The live shape, at rest and held down (the spring settles within the scene's clock).
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val rest = remember { MutableInteractionSource() }
            val held = remember { MutableInteractionSource() }
            LaunchedEffect(held) {
                // After the shape has started collecting (a press emitted before that is lost).
                withFrameNanos { }
                held.emit(PressInteraction.Press(Offset.Zero))
            }
            Box(Modifier.size(52.dp).background(MaterialTheme.colorScheme.tertiary, rememberPressMorphShape(MaterialShapes.Cookie9Sided, rest)))
            Box(Modifier.size(52.dp).background(MaterialTheme.colorScheme.tertiary, rememberPressMorphShape(MaterialShapes.Cookie9Sided, held)))
        }
    }
}

@Composable
private fun EdgeFadeSample(zh: Boolean) {
    val lines = if (zh) {
        listOf("纸灯笼，带我回家", "东京晚安", "玻璃果园", "子午线", "夜里慢慢听", "镰仓的秋天", "最后一班电车")
    } else {
        listOf("Paper lantern", "Good night, Tokyo", "Glass orchard", "Meridian", "Slow at night", "Autumn in Kamakura", "Last train")
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(
            modifier = Modifier
                .width(150.dp)
                .height(180.dp)
                .edgeFade(top = 32.dp, bottom = 48.dp)
                .background(MaterialTheme.colorScheme.secondaryContainer),
        ) {
            lines.forEach { Text(it, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSecondaryContainer) }
        }
        Box(
            modifier = Modifier
                .width(150.dp)
                .height(180.dp)
                .edgeFade(start = 40.dp, end = 40.dp)
                .background(MaterialTheme.colorScheme.tertiary),
        )
    }
}

@Composable
private fun Ratings(zh: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            listOf(3.7f, 10f, 0f, null).forEach { rating ->
                RatingSlider(
                    rating = rating,
                    onRatingChange = {},
                    modifier = Modifier.height(200.dp),
                    unratedHint = if (zh) "评分" else "Rate",
                )
            }
        }
        RatingSlider(rating = 8.4f, onRatingChange = {}, modifier = Modifier.width(300.dp), orientation = Orientation.Horizontal)
        RatingSlider(
            rating = null,
            onRatingChange = {},
            modifier = Modifier.width(300.dp),
            orientation = Orientation.Horizontal,
            unratedHint = if (zh) "拖动来评分" else "Drag to rate",
        )
        Text(
            listOf(null, 0f, 3.7f, 7.25f, 10f).joinToString("  ") { ratingLabel(it) ?: "–" } +
                "  ·  " + listOf(19, 245, 3_725).joinToString("  ") { formatTrackDuration(it) } +
                "  ·  " + formatTotalDuration(76 * 60 + 12),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

private val EmblemColors = ScoreEmblemColors(base = Color(0xFF3B2D8F), accent = Color(0xFFE2C27A))

@Composable
private fun ScoreEmblems() {
    val samples = listOf(
        Triple(9.5, ScoreEmblemKind.Album, List(10) { it < 4 }),
        Triple(7.8, ScoreEmblemKind.Average, List(8) { it < 6 }),
        Triple(null, ScoreEmblemKind.Unrated, List(12) { false }),
    )
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        samples.forEach { (score, kind, rated) ->
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                ScoreEmblem(score, kind, rated, EmblemColors, 96.dp)
                ScoreEmblem(score, kind, rated, EmblemColors, 48.dp)
                ScoreEmblem(score, kind, rated, EmblemColors, 48.dp, surface = ScoreEmblemSurface.Page)
            }
        }
    }
}

@Composable
private fun DashedOutlines() {
    val color = MaterialTheme.colorScheme.outline
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        listOf(0f, 0.5f, 1f).forEach { solidity ->
            Box(Modifier.size(72.dp).dashedOutline(YoinShapeTokens.Large, { color }, solidity = { solidity }))
        }
        Box(Modifier.size(72.dp).dashedOutline(CircleShape, { color }, width = 2.dp, dash = 10.dp, gap = 6.dp))
    }
}

@Composable
private fun YoinMarks() {
    val cs = MaterialTheme.colorScheme
    val colors = listOf(cs.tertiary, cs.primary, cs.secondary)
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        YoinMark(transforms = List(3) { YoinArmTransform() }, colors = colors, lineColor = Color.White, modifier = Modifier.size(96.dp))
        YoinMark(
            transforms = listOf(
                YoinArmTransform(scale = 0.8f, rotationDeg = -12f),
                YoinArmTransform(alpha = 0.6f, offsetX = 40f),
                YoinArmTransform(scale = 1.1f, offsetY = -30f),
            ),
            colors = colors,
            lineColor = cs.surface,
            modifier = Modifier.size(96.dp),
            groupScaleX = 1.1f,
            groupScaleY = 0.9f,
        )
    }
}

@Composable
private fun Marquee(zh: Boolean) {
    val text = if (zh) "纸灯笼，带我回家（2024 重制版）— 子午线与玻璃果园乐队" else "Paper Lantern, Take Me Home (2024 Remaster) — Meridian & The Glass Orchard"
    val style = MaterialTheme.typography.titleLarge
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        MarqueeText(text = text, style = style, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.width(240.dp))
        MarqueeText(
            text = text,
            style = style,
            color = MaterialTheme.colorScheme.onSurface,
            running = false,
            modifier = Modifier.width(240.dp),
        )
        MarqueeText(text = if (zh) "短标题" else "Short", style = style, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun MetaLines(zh: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        MetaLine(
            groups = listOf(
                MetaGroup.Plain("2024"),
                MetaGroup.Stat("12", if (zh) "首" else "tracks"),
                durationMetaGroup(76 * 60, if (zh) "小时" else "h", if (zh) "分钟" else "min"),
            ),
            modifier = Modifier.width(280.dp),
        )
        MetaLine(
            groups = listOf(
                MetaGroup.Kind(if (zh) "专辑" else "Album", accent = true),
                MetaGroup.Plain(if (zh) "艺人" else "Artist"),
                MetaGroup.Plain(if (zh) "一个很长很长的专辑名字" else "A very long album title", muted = true),
            ),
            modifier = Modifier.width(120.dp),
        )
        MetaLine(
            groups = listOf(
                MetaGroup.Plain("Kendrick Lamar, SZA, Travis Scott & Future"),
                MetaGroup.Plain("Black Panther: The Album (Music From and Inspired By)", muted = true),
            ),
            overflow = MetaOverflow.Share,
            modifier = Modifier.width(180.dp),
        )
        MetaFlow(
            groups = listOf(
                MetaGroup.Kind("EP", accent = true),
                MetaGroup.Plain(if (zh) "子午线" else "Meridian"),
                MetaGroup.Plain(if (zh) "玻璃果园" else "Glass Orchard", muted = true),
                MetaGroup.Plain("2023"),
                MetaGroup.Stat("6", if (zh) "首" else "tracks"),
            ),
            modifier = Modifier.width(160.dp),
        )
    }
}

@Composable
private fun ExplicitBadges(zh: Boolean) {
    val title = if (zh) "东京晚安" else "HUMBLE."
    val long = if (zh) "一个长到放不进这一行的歌曲标题" else "A title far too long to fit in the row"
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(
            MaterialTheme.typography.titleSmall,
            MaterialTheme.typography.titleMedium,
            MaterialTheme.typography.headlineSmall,
        ).forEach { style ->
            ExplicitTitle(text = title, explicit = true, style = style) { m ->
                Text(title, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = m)
            }
        }
        Row(modifier = Modifier.width(200.dp), verticalAlignment = Alignment.CenterVertically) {
            val style = MaterialTheme.typography.titleMedium
            ExplicitTitle(text = long, explicit = true, style = style) { m ->
                Text(long, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = m)
            }
        }
        ExplicitTitle(text = title, explicit = true, style = MaterialTheme.typography.headlineMedium, hero = true) { m ->
            Text(title, style = MaterialTheme.typography.headlineMedium, maxLines = 1, modifier = m)
        }
        ExplicitBadge(textStyle = MaterialTheme.typography.bodySmall)
    }
}
