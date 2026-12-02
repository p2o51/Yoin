package com.gpo.yoin.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.openin.MusicLinkMetadata
import com.gpo.yoin.data.openin.OpenInPrompt
import com.gpo.yoin.data.openin.OpenInTarget
import com.gpo.yoin.shared.openin.YoinMusicLink
import com.gpo.yoin.shared.openin.YoinMusicLinkKind
import com.gpo.yoin.shared.openin.YoinMusicLinkService
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.seamFade
import com.gpo.yoin.ui.continueon.continueOnCardScheme
import com.gpo.yoin.ui.experience.LocalMotionProfile
import com.gpo.yoin.ui.experience.MotionProfile
import com.gpo.yoin.ui.nowplaying.DoodleInk
import com.gpo.yoin.ui.openin.OpenInCardBody
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * The top of Settings › Smart assist (智慧辅助; owner 2026-12-02: "让插画做一个 transition 变成各种辅助 UI").
 *
 * The mother form is a doodle in the Note empty state's hand (its inks, line weights and springs): a tilted
 * lyric sheet with a translation under each line, a sparkle at its corner, and a ribbon pulled out of the sheet
 * that loops once and lands as a note. It draws itself, rests, then turns in turn into the assists' own UI and
 * back:
 *   - the ribbon straightens into a line that opens into the Magic links card (the real clipboard card);
 *   - the sheet flattens and its strokes become bilingual lyrics (the translation unrolls as on the lyrics page);
 *   - the sparkle grows into an Ask bubble, and the answer comes under it;
 *   - the bubble folds into Home's greeting capsule; then it all settles back into the doodle.
 * Every move is a spring on one progress per part; the doodle's other parts fade while one part is something
 * else. The caption under it says what the current form is for. Reduced motion and previews: the doodle, still.
 * Decorative for accessibility: the rows below say the same.
 */

/** What the header is showing (its caption follows this). */
private enum class AssistForm { Doodle, Link, Lyrics, Ask, Home }

@Composable
internal fun SmartAssistHeader(modifier: Modifier = Modifier) {
    val still = LocalInspectionMode.current || LocalMotionProfile.current == MotionProfile.AdaptiveReduced
    val drawn = remember { DrawOrder.map { Animatable(if (still) 1f else 0f) } }
    val link = remember { Animatable(0f) }
    val lyrics = remember { Animatable(0f) }
    val ask = remember { Animatable(0f) }
    val home = remember { Animatable(0f) }
    var form by remember { mutableStateOf(AssistForm.Doodle) }
    var captionShown by remember { mutableStateOf(true) }
    var linkRead by remember { mutableStateOf(false) }
    var translated by remember { mutableStateOf(false) }
    var answered by remember { mutableStateOf(false) }

    val strokeSpec = YoinMotion.slowEffectsSpec<Float>()
    val shortStroke = YoinMotion.defaultEffectsSpec<Float>()
    val pop = YoinMotion.defaultSpatialSpec<Float>(role = YoinMotionRole.Expressive)
    val morph = YoinMotion.assistMorphSpring()

    LaunchedEffect(still) {
        if (still) return@LaunchedEffect
        // Draw the doodle in, as the Note doodles do.
        coroutineScope {
            DrawOrder.forEachIndexed { index, part ->
                launch {
                    delay(part.delayMs)
                    val spec: FiniteAnimationSpec<Float> = when {
                        part.fill -> pop
                        part.long -> strokeSpec
                        else -> shortStroke
                    }
                    drawn[index].animateTo(1f, spec)
                }
            }
        }
        suspend fun turn(into: AssistForm) {
            captionShown = false
            delay(CaptionSwapMs)
            form = into
            captionShown = true
        }
        while (true) {
            delay(RestMs)
            // The ribbon straightens into the Magic links card; the card reads the link into a song.
            launch { turn(AssistForm.Link) }
            link.animateTo(1f, morph)
            delay(BeatMs)
            linkRead = true
            delay(SceneMs)
            launch { turn(AssistForm.Doodle) }
            link.animateTo(0f, morph)
            linkRead = false
            delay(BetweenMs)
            // The sheet flattens into bilingual lyrics.
            launch { turn(AssistForm.Lyrics) }
            lyrics.animateTo(1f, morph)
            delay(BeatMs)
            translated = true
            delay(SceneMs)
            translated = false
            launch { turn(AssistForm.Doodle) }
            lyrics.animateTo(0f, morph)
            delay(BetweenMs)
            // The sparkle grows into an Ask bubble, and the answer comes.
            launch { turn(AssistForm.Ask) }
            ask.animateTo(1f, morph)
            delay(BeatMs)
            answered = true
            delay(SceneMs)
            // The bubble folds into Home's greeting.
            launch { turn(AssistForm.Home) }
            home.animateTo(1f, morph)
            answered = false
            delay(SceneMs)
            // And back into the doodle.
            launch { turn(AssistForm.Doodle) }
            coroutineScope {
                launch { home.animateTo(0f, morph) }
                launch { ask.animateTo(0f, morph) }
            }
        }
    }

    val scheme = MaterialTheme.colorScheme
    val cardScheme = remember(scheme) { continueOnCardScheme(scheme) }
    Column(
        modifier = modifier.fillMaxWidth().testTag(AssistHeaderTag).clearAndSetSemantics {},
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            val width = minOf(maxWidth, HeaderMaxWidth)
            val unit = width / ViewBoxWidth
            Box(Modifier.size(width, unit * ViewBoxHeight)) {
                Canvas(Modifier.fillMaxSize()) {
                    val px = size.width / ViewBoxWidth
                    scale(px, px, pivot = Offset.Zero) {
                        drawAssist(
                            scheme = scheme,
                            cardColor = cardScheme.surface,
                            drawn = { drawn[it].value },
                            link = link.value.coerceIn(0f, 1f),
                            lyrics = lyrics.value.coerceIn(0f, 1f),
                            ask = ask.value.coerceIn(0f, 1f),
                            home = home.value.coerceIn(0f, 1f),
                        )
                    }
                }
                // The real UI each form turns into, faded in on its part's progress (read in the layer only).
                Placed(LinkCardRect, unit, alpha = { smoothstep(0.72f, 1f, link.value) }) {
                    LinkCard(read = linkRead, width = unit * LinkCardRect.width)
                }
                Placed(LyricsRect, unit, alpha = { smoothstep(0.62f, 1f, lyrics.value) }) {
                    LyricsCard(translated = translated)
                }
                Placed(BubbleRect, unit, alpha = { smoothstep(0.6f, 1f, ask.value) * (1f - smoothstep(0f, 0.35f, home.value)) }) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = stringResource(R.string.assist_scene_about_question),
                            style = MaterialTheme.typography.bodyLarge,
                            color = scheme.onPrimaryContainer,
                            maxLines = 1,
                        )
                    }
                }
                Placed(AnswerRect, unit, alpha = { 1f - smoothstep(0f, 0.35f, home.value) }) {
                    AnswerRow(shown = answered)
                }
                Placed(CapsuleRect, unit, alpha = { smoothstep(0.6f, 1f, home.value) }) {
                    GreetingCapsule()
                }
            }
        }
        val captionAlpha by animateFloatAsState(
            targetValue = if (captionShown) 1f else 0f,
            animationSpec = if (captionShown) YoinMotion.defaultEffectsSpec() else YoinMotion.fastEffectsSpec(),
            label = "assistCaption",
        )
        Text(
            text = stringResource(
                when (form) {
                    AssistForm.Doodle -> R.string.settings_assist_caption
                    AssistForm.Link -> R.string.assist_scene_link_caption
                    AssistForm.Lyrics -> R.string.assist_scene_lyrics_caption
                    AssistForm.Ask -> R.string.assist_scene_about_caption
                    AssistForm.Home -> R.string.assist_scene_home_caption
                },
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp)
                .graphicsLayer { alpha = captionAlpha }
                .seamFade(),
        )
    }
}

/** [content] laid out on [rect] (viewBox units, [unit] dp each), drawn at [alpha] and skipped while it is 0. */
@Composable
private fun Placed(rect: Rect, unit: Dp, alpha: () -> Float, content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .offset(x = unit * rect.left, y = unit * rect.top)
            .size(unit * rect.width, unit * rect.height)
            .graphicsLayer { this.alpha = alpha() },
    ) { content() }
}

/** The clipboard card as the app shows it: "Spotify link in clipboard", then the song once it's read. */
@Composable
private fun LinkCard(read: Boolean, width: Dp) {
    val prompt = remember(read) {
        OpenInPrompt(
            serial = 1,
            link = YoinMusicLink(
                YoinMusicLinkService.Spotify,
                YoinMusicLinkKind.Track,
                "4uLU6hMCjMI75M1A2tKUQC",
                storefront = null,
                url = "https://open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC",
            ),
            target = OpenInTarget.Hit("demo", "Spotify", MediaId.PROVIDER_SPOTIFY),
            metadata = if (read) MusicLinkMetadata(YoinMusicLinkKind.Track, "Slow Light", "Mira Sol") else null,
        )
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        OpenInCardBody(
            prompt = prompt,
            currentProvider = MediaId.PROVIDER_SPOTIFY,
            menuOpen = false,
            onMenuOpenChange = {},
            onAccept = {},
            onAcceptProfile = {},
            onDismiss = {},
            modifier = Modifier.width(width).wrapContentHeight(unbounded = true),
        )
    }
}

/** Two lyric lines on the flattened sheet; their translations unroll as on the lyrics page. */
@Composable
private fun LyricsCard(translated: Boolean) {
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
    ) {
        LyricLine(R.string.assist_scene_lyric_1, R.string.assist_scene_lyric_1_translation, translated, current = true)
        LyricLine(R.string.assist_scene_lyric_2, R.string.assist_scene_lyric_2_translation, translated, current = false)
    }
}

@Composable
private fun LyricLine(line: Int, translation: Int, translated: Boolean, current: Boolean) {
    val scheme = MaterialTheme.colorScheme
    Column {
        Text(
            text = stringResource(line),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = scheme.onSurface.copy(alpha = if (current) 1f else 0.5f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        AnimatedVisibility(visible = translated, enter = YoinMotion.translationEnter(), exit = YoinMotion.translationExit()) {
            Text(
                text = stringResource(translation),
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant.copy(alpha = if (current) 1f else 0.6f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** The answer under the Ask bubble, after a beat. */
@Composable
private fun AnswerRow(shown: Boolean) {
    AnimatedVisibility(
        visible = shown,
        enter = YoinMotion.expandVertically(role = YoinMotionRole.Standard) + YoinMotion.fadeIn(role = YoinMotionRole.Standard),
        exit = YoinMotion.fadeOut(role = YoinMotionRole.Standard),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(
                imageVector = YoinSymbols.Sparkle,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = stringResource(R.string.assist_scene_about_answer),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 3,
            )
        }
    }
}

/** Home's greeting, one line in the capsule the bubble folded into. */
@Composable
private fun GreetingCapsule() {
    Row(
        modifier = Modifier.fillMaxSize().padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = YoinSymbols.LightMode,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.tertiary,
            modifier = Modifier.size(22.dp),
        )
        Text(
            text = stringResource(R.string.assist_scene_home_greeting),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

// ── Drawing ────────────────────────────────────────────────────────────

/** A run of cubic segments: [points] = start, then (control 1, control 2, end) per segment. */
private class Cubics(val points: List<Offset>) {
    fun lerpTo(other: Cubics, t: Float): Cubics =
        Cubics(points.zip(other.points) { a, b -> androidx.compose.ui.geometry.lerp(a, b, t) })

    fun path(): Path = Path().apply {
        moveTo(points[0].x, points[0].y)
        var i = 1
        while (i + 2 <= points.lastIndex) {
            cubicTo(points[i].x, points[i].y, points[i + 1].x, points[i + 1].y, points[i + 2].x, points[i + 2].y)
            i += 3
        }
    }
}

private fun cubics(vararg xy: Float): Cubics = Cubics(xy.toList().chunked(2) { Offset(it[0], it[1]) })

/** A straight line as [segments] cubics, so it can be lerped against a curve of as many. */
private fun straight(from: Offset, to: Offset, segments: Int): Cubics {
    val points = mutableListOf(from)
    for (s in 0 until segments) {
        for (k in 1..3) points += androidx.compose.ui.geometry.lerp(from, to, (s * 3 + k) / (segments * 3f))
    }
    return Cubics(points)
}

/** One part of the doodle, in the order it draws itself in. */
private class Part(val delayMs: Long, val fill: Boolean = false, val long: Boolean = false)

private val DrawOrder = listOf(
    Part(0, fill = true), // 0 sheet
    Part(100, long = true), // 1 sheet outline
    Part(850), // 2 fold
    Part(1_000), // 3 lyric 1
    Part(1_250), // 4 translation 1
    Part(1_450), // 5 lyric 2
    Part(1_700), // 6 translation 2
    Part(1_900, fill = true), // 7 sparkle
    Part(2_050, fill = true), // 8 dot
    Part(2_100, long = true), // 9 ribbon
    Part(3_000, fill = true), // 10 note head
    Part(3_050), // 11 stem
    Part(3_250), // 12 tick 1
    Part(3_350), // 13 tick 2
)

// The doodle, in the Note doodles' 260 × 170 box.
private val SheetCorners = listOf(Offset(30f, 34f), Offset(142f, 24f), Offset(150f, 138f), Offset(40f, 148f))
private val Fold = cubics(128f, 140f, 130f, 130f, 134f, 124f, 149f, 121f)
private val LyricStrokes = listOf(
    cubics(48f, 58f, 72f, 54f, 100f, 57f, 126f, 51f),
    cubics(50f, 71f, 64f, 69f, 80f, 71f, 98f, 68f),
    cubics(50f, 94f, 76f, 90f, 102f, 93f, 130f, 87f),
    cubics(52f, 107f, 66f, 105f, 84f, 107f, 104f, 104f),
)
private val SparkleCenter = Offset(156f, 20f)
private const val SparkleRadius = 12f
private val DotCenter = Offset(177.5f, 38f)
private val Ribbon = cubics(
    150f, 98f, 164f, 100f, 170f, 80f, 182f, 76f,
    196f, 72f, 202f, 90f, 192f, 98f,
    182f, 106f, 174f, 88f, 186f, 78f,
    198f, 68f, 214f, 76f, 214f, 92f,
    214f, 96f, 214f, 100f, 214f, 104f,
)
private val NoteCenter = Offset(206f, 122f)
private val Stem = cubics(215f, 119f, 214.7f, 114f, 214.3f, 109f, 214f, 104f)
private val Ticks = listOf(cubics(232f, 70f, 234.7f, 67.3f, 237.3f, 64.7f, 240f, 62f), cubics(238f, 86f, 241.3f, 85.3f, 244.7f, 84.7f, 248f, 84f))

// What the parts become.
// The clipboard card at its own size in the box (about 310 × 128dp at the widest header).
private val LinkCardRect = Rect(12f, 36f, 248f, 134f)
private val RibbonStraight = straight(Offset(12f, 85f), Offset(248f, 85f), segments = 5)
private val LyricsRect = Rect(14f, 22f, 246f, 148f)
private val LyricsStraight = listOf(
    straight(Offset(30f, 52f), Offset(200f, 52f), 1),
    straight(Offset(30f, 68f), Offset(160f, 68f), 1),
    straight(Offset(30f, 102f), Offset(206f, 102f), 1),
    straight(Offset(30f, 118f), Offset(150f, 118f), 1),
)
private val BubbleRect = Rect(80f, 30f, 246f, 64f)
private val AnswerRect = Rect(14f, 76f, 246f, 150f)
private val CapsuleRect = Rect(14f, 62f, 246f, 108f)

private fun DrawScope.drawAssist(
    scheme: ColorScheme,
    cardColor: Color,
    drawn: (Int) -> Float,
    link: Float,
    lyrics: Float,
    ask: Float,
    home: Float,
) {
    val primary = DoodleInk.Primary.color(scheme)
    val secondary = DoodleInk.Secondary.color(scheme)
    val tertiary = DoodleInk.Tertiary.color(scheme)
    val paper = DoodleInk.Paper.color(scheme)
    // A part that is something else now: the rest of the doodle steps back.
    fun rest(own: Float = 0f): Float = 1f - smoothstep(0f, 0.4f, maxOf(link, lyrics, ask, home) - own).coerceIn(0f, 1f)
    val restOfSheet = rest(lyrics)
    val restOfRibbon = rest(link)
    val restOfSparkle = rest(maxOf(ask, home))
    val restAll = rest()

    // The sheet: flattens into the lyrics card (its paper stays as the card, its outline lifts off).
    val flat = smoothstep(0f, 0.7f, lyrics)
    val corners = SheetCorners.zip(listOf(LyricsRect.topLeft, LyricsRect.topRight, LyricsRect.bottomRight, LyricsRect.bottomLeft)) { a, b ->
        androidx.compose.ui.geometry.lerp(a, b, flat)
    }
    // Its corners round off as it flattens, into a card's.
    val sheet = roundedPolygon(corners, radius = 14f * flat)
    drawPop(drawn(0), sheet.getBounds().center) { drawPath(sheet, paper.copy(alpha = restOfSheet)) }
    drawStroke(sheet, drawn(1), secondary.copy(alpha = restOfSheet * (1f - smoothstep(0.4f, 0.9f, lyrics))), 2.4f)
    drawStroke(Fold.path(), drawn(2), secondary.copy(alpha = restOfSheet * (1f - smoothstep(0f, 0.3f, lyrics))), 2.4f)
    LyricStrokes.forEachIndexed { i, stroke ->
        val shape = stroke.lerpTo(LyricsStraight[i], smoothstep(0f, 0.6f, lyrics))
        val translation = i % 2 == 1
        val ink = if (translation) tertiary else primary
        drawStroke(
            shape.path(),
            drawn(3 + i),
            ink.copy(alpha = restOfSheet * (1f - smoothstep(0.6f, 0.9f, lyrics))),
            if (translation) 2.2f else 3f,
        )
    }

    // The sparkle: grows into the Ask bubble, which folds into Home's capsule.
    val grow = smoothstep(0f, 0.8f, ask)
    val fold = smoothstep(0f, 0.8f, home)
    drawPop(drawn(7), SparkleCenter, rotation = 12f) {
        val s = 1f + grow * 0.8f
        withTransform({ scale(s, s, pivot = SparkleCenter) }) {
            drawPath(sparkle(SparkleCenter, SparkleRadius), tertiary.copy(alpha = restOfSparkle * (1f - smoothstep(0f, 0.5f, ask))))
        }
    }
    if (ask > 0f) {
        val star = Rect(SparkleCenter, SparkleRadius)
        val bubble = lerpRect(lerpRect(star, BubbleRect, grow), CapsuleRect, fold)
        val fillColor = lerp(scheme.primaryContainer, scheme.surfaceContainerHighest, fold)
        drawRoundRect(
            color = fillColor.copy(alpha = smoothstep(0.3f, 0.65f, ask)),
            topLeft = bubble.topLeft,
            size = bubble.size,
            cornerRadius = CornerRadius(bubble.height / 2f),
        )
    }
    drawPop(drawn(8), DotCenter) { drawCircle(primary.copy(alpha = restAll), radius = 3.5f, center = DotCenter) }

    // The ribbon: straightens into a line that opens into the Magic links card.
    val straighten = smoothstep(0f, 0.55f, link)
    val open = smoothstep(0.4f, 1f, link)
    if (open > 0f) {
        val half = LinkCardRect.height / 2f * open
        val mid = LinkCardRect.center.y
        drawRoundRect(
            // The card's own surface growing out of the line; the real card takes over on top of it.
            color = cardColor.copy(alpha = smoothstep(0.4f, 0.6f, link) * (1f - smoothstep(0.92f, 1f, link))),
            topLeft = Offset(LinkCardRect.left, mid - half),
            size = Size(LinkCardRect.width, half * 2f),
            cornerRadius = CornerRadius(minOf(28f / 1.35f, half)),
        )
    }
    drawStroke(
        Ribbon.lerpTo(RibbonStraight, straighten).path(),
        drawn(9),
        primary.copy(alpha = restOfRibbon * (1f - smoothstep(0.45f, 0.65f, link))),
        3.2f,
    )
    val noteAt = androidx.compose.ui.geometry.lerp(NoteCenter, Offset(LinkCardRect.left + 28f, LinkCardRect.top + 30f), straighten)
    drawPop(drawn(10), noteAt, rotation = -22f) {
        drawOval(
            color = secondary.copy(alpha = restOfRibbon * (1f - smoothstep(0.05f, 0.3f, link))),
            topLeft = noteAt - Offset(10f, 7.5f),
            size = Size(20f, 15f),
        )
    }
    drawStroke(Stem.path(), drawn(11), secondary.copy(alpha = restOfRibbon * (1f - smoothstep(0f, 0.25f, link))), 3f)
    Ticks.forEachIndexed { i, tick -> drawStroke(tick.path(), drawn(12 + i), tertiary.copy(alpha = restAll), 2.4f) }
}

private fun DrawScope.drawStroke(path: Path, progress: Float, color: Color, width: Float) {
    if (progress <= 0f || color.alpha <= 0f) return
    val shown = if (progress >= 1f) {
        path
    } else {
        val measure = PathMeasure().apply { setPath(path, false) }
        Path().also { measure.getSegment(0f, measure.length * progress, it, true) }
    }
    drawPath(shown, color, style = Stroke(width = width, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** A filled shape popping in on [progress] (scaled from its centre), as the Note doodles' fills do. */
private fun DrawScope.drawPop(progress: Float, center: Offset, rotation: Float = 0f, block: DrawScope.() -> Unit) {
    if (progress <= 0f) return
    withTransform({
        scale(progress, progress, pivot = center)
        rotate(rotation, pivot = center)
    }) { block() }
}

/** A four-point sparkle of [radius] around [c]. */
private fun sparkle(c: Offset, radius: Float): Path {
    val k = radius * 0.13f
    val m = radius * 0.3f
    return Path().apply {
        moveTo(c.x, c.y - radius)
        cubicTo(c.x + k, c.y - m, c.x + m, c.y - k, c.x + radius, c.y)
        cubicTo(c.x + m, c.y + k, c.x + k, c.y + m, c.x, c.y + radius)
        cubicTo(c.x - k, c.y + m, c.x - m, c.y + k, c.x - radius, c.y)
        cubicTo(c.x - m, c.y - k, c.x - k, c.y - m, c.x, c.y - radius)
        close()
    }
}

/** A closed polygon through [corners] with each corner rounded by [radius] (a quadratic through the corner). */
private fun roundedPolygon(corners: List<Offset>, radius: Float): Path = Path().apply {
    val n = corners.size
    fun toward(from: Offset, to: Offset, d: Float): Offset {
        val v = to - from
        val len = v.getDistance()
        return if (len == 0f) from else from + v * (minOf(d, len / 2f) / len)
    }
    for (i in 0 until n) {
        val c = corners[i]
        val before = toward(c, corners[(i + n - 1) % n], radius)
        val after = toward(c, corners[(i + 1) % n], radius)
        if (i == 0) moveTo(before.x, before.y) else lineTo(before.x, before.y)
        quadraticTo(c.x, c.y, after.x, after.y)
    }
    close()
}

private fun lerpRect(a: Rect, b: Rect, t: Float): Rect = Rect(
    a.left + (b.left - a.left) * t,
    a.top + (b.top - a.top) * t,
    a.right + (b.right - a.right) * t,
    a.bottom + (b.bottom - a.bottom) * t,
)

private fun smoothstep(from: Float, to: Float, x: Float): Float {
    val t = ((x - from) / (to - from)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/** Test tag of the header (renders crop to it). */
internal const val AssistHeaderTag = "assist-header"

private const val ViewBoxWidth = 260f
private const val ViewBoxHeight = 170f
private val HeaderMaxWidth: Dp = 340.dp

/** The doodle at rest before it turns into the next assist. */
internal const val RestMs = 1_600L
private const val BetweenMs = 900L

/** How long each assist's own UI stays, after its beat. */
private const val SceneMs = 2_200L

/** The pause before an assist does its thing (the card reads the link, the translation unrolls, the answer comes). */
private const val BeatMs = 500L
private const val CaptionSwapMs = 180L
