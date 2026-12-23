package com.gpo.yoin.desktop.share

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.gpo.yoin.desktop.ported.theme.DisplayTypeMinSp
import com.gpo.yoin.desktop.ported.theme.YoinArtworkShapes
import com.gpo.yoin.desktop.ported.theme.googleSansFlexRounded
import com.gpo.yoin.desktop.ported.theme.googleSansFlexRoundedDisplay
import com.gpo.yoin.desktop.ported.theme.yoinTypography
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.share_card_brand
import com.gpo.yoin.desktop.res.share_card_brand_from
import com.gpo.yoin.desktop.theme.expressiveScheme
import com.gpo.yoin.shared.share.ShareFormat
import com.gpo.yoin.shared.share.ShareInk
import com.gpo.yoin.shared.share.ShareInkSource
import com.gpo.yoin.shared.share.ShareRole
import com.gpo.yoin.shared.share.ShareTone
import com.gpo.yoin.shared.share.ShareZoomSearch
import com.gpo.yoin.shared.share.YoinShareCards
import com.gpo.yoin.shared.tidecode.TideCode
import com.gpo.yoin.shared.tidecode.TideMark
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.min
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.stringResource

/*
 * The share images' kit on the desktop (Android LyricsShareCard.kt / ShareCards.kt / AlbumShareCards.kt): the frame
 * every image draws in (360dp Card / 360 × 640 Story, the tone's colours from the cover's scheme), the foot with the
 * Yoin mark, the cover, the Story's zoom to fit. The rules are :shared's [YoinShareCards]; the layouts live in
 * ShareCards.kt, and the lyrics card (the lyrics work) draws in the same frame. [ShareCardExport] turns any of them
 * into the PNG.
 */

/**
 * One tone's colours: the card, its text, its secondary text, the Story's backdrop, and the ink of the brand row on
 * that backdrop ([YoinShareCards.onBackdrop]; Android `ShareCardColors`).
 */
data class ShareCardColors(
    val card: Color,
    val content: Color,
    val secondary: Color,
    val backdrop: Color,
    val onBackdrop: Color = content,
)

/** Paper's card: white in both themes. */
val SharePaperCard = Color.White

/** [this] tone's colours for [role] from [scheme] ([YoinShareCards.toneColors]; Android `ShareTone.colors`). */
fun ShareTone.colors(scheme: ColorScheme, role: ShareRole): ShareCardColors {
    fun resolve(ink: ShareInk): Color {
        val base = when (ink.source) {
            ShareInkSource.Primary -> scheme.primary
            ShareInkSource.OnPrimary -> scheme.onPrimary
            ShareInkSource.PrimaryContainer -> scheme.primaryContainer
            ShareInkSource.OnPrimaryContainer -> scheme.onPrimaryContainer
            ShareInkSource.Tertiary -> scheme.tertiary
            ShareInkSource.OnTertiary -> scheme.onTertiary
            ShareInkSource.TertiaryContainer -> scheme.tertiaryContainer
            ShareInkSource.OnTertiaryContainer -> scheme.onTertiaryContainer
            ShareInkSource.White -> SharePaperCard
        }
        return ink.tone?.let { tone -> Color(YoinShareCards.retone(base.toArgb(), tone)) } ?: base
    }
    val colors = YoinShareCards.toneColors(this, role)
    val content = resolve(colors.content)
    return ShareCardColors(
        card = resolve(colors.card),
        content = content,
        secondary = content.copy(alpha = YoinShareCards.secondaryAlpha),
        backdrop = resolve(colors.backdrop),
        onBackdrop = resolve(YoinShareCards.onBackdrop(this, role)),
    )
}

/** The theme an image draws in: the cover's scheme ([seedArgb]) in [dark] or light, Yoin's type. */
@Composable
fun ShareCardTheme(seedArgb: Int, dark: Boolean, content: @Composable () -> Unit) {
    val scheme = remember(seedArgb, dark) { expressiveScheme(seedArgb, dark) }
    MaterialTheme(colorScheme = scheme, typography = yoinTypography(), content = content)
}

/** The fallback seed when a cover has no palette (Yoin's violet). */
const val ShareDefaultSeed: Int = 0xFF6750A4.toInt()

/** Test tag of an image's frame. */
const val ShareImageTag = "share.image"

private val CardPadding = 24.dp
private val StoryHorizontalMargin = YoinShareCards.storyMarginHorizontalDp.dp
private val StoryVerticalMargin = YoinShareCards.storyMarginVerticalDp.dp
private val StoryCardShape = androidx.compose.foundation.shape.RoundedCornerShape(28.dp)

/**
 * One share image at its logical size: a [ShareFormat.Card] is 360dp wide and as tall as its content; a
 * [ShareFormat.Story] is 360 × 640, the card centred on the tone's backdrop (or, for a [poster] layout, the card's own
 * colour edge to edge), zoomed to fit ([ShareZoomToFit]). [body] draws the layout in its [ShareCardColors]; it gets
 * the frame's padding already (24dp) and `story = true` inside a Story. Font scale is 1, so the image doesn't follow
 * the system's text size. Draw it inside [ShareCardTheme].
 */
@Composable
fun ShareCardFrame(
    format: ShareFormat,
    tone: ShareTone,
    role: ShareRole,
    modifier: Modifier = Modifier,
    poster: Boolean = false,
    maxStoryZoom: Float = if (poster) 1f else YoinShareCards.storyMaxZoom,
    body: @Composable (colors: ShareCardColors, story: Boolean) -> Unit,
) {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 1f)) {
        val colors = tone.colors(MaterialTheme.colorScheme, role)
        val size = when (format) {
            ShareFormat.Card -> Modifier.width(YoinShareCards.cardDesignWidthDp.dp)
            ShareFormat.Story -> Modifier.size(YoinShareCards.storyDesignWidthDp.dp, YoinShareCards.storyDesignHeightDp.dp)
        }
        Box(modifier.then(size).testTag(ShareImageTag)) {
            when (format) {
                ShareFormat.Card -> Box(Modifier.fillMaxWidth().background(colors.card).padding(CardPadding)) { body(colors, false) }
                ShareFormat.Story -> if (poster) {
                    Box(
                        Modifier.fillMaxSize().background(colors.card)
                            .padding(horizontal = StoryHorizontalMargin, vertical = StoryVerticalMargin),
                        contentAlignment = Alignment.Center,
                    ) {
                        ShareZoomToFit(maxZoom = maxStoryZoom, fillHeight = true) {
                            CompositionLocalProvider(LocalShareFrame provides ShareFrame.Poster) { Box { body(colors, true) } }
                        }
                    }
                } else {
                    // The card on its backdrop, the brand row under it on the backdrop (Android `StoryOnBackdrop`).
                    Column(
                        Modifier.fillMaxSize().background(colors.backdrop)
                            .padding(horizontal = StoryHorizontalMargin, vertical = StoryVerticalMargin),
                    ) {
                        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            ShareZoomToFit(maxZoom = maxStoryZoom) {
                                CompositionLocalProvider(LocalShareFrame provides ShareFrame.StoryCard) {
                                    Box(Modifier.clip(StoryCardShape).background(colors.card).padding(CardPadding)) { body(colors, true) }
                                }
                            }
                        }
                        Spacer(Modifier.height(StoryBrandGap))
                        StoryBrandRow(colors.onBackdrop)
                    }
                }
            }
        }
    }
}

/**
 * Lays its content out at the frame's width ÷ zoom and draws it back at the zoom: the largest zoom up to [maxZoom]
 * whose height fits (Android `ZoomToFit`, :shared [ShareZoomSearch]). One measurement a layout pass; the search moves
 * on a frame later, and the content stays invisible until it settles (the export renders a few frames for it).
 */
@Composable
fun ShareZoomToFit(maxZoom: Float, modifier: Modifier = Modifier, fillHeight: Boolean = false, content: @Composable () -> Unit) {
    val search = remember(maxZoom) { ZoomState(maxZoom) }
    Layout(content = content, modifier = modifier) { measurables, constraints ->
        val measurable = measurables.firstOrNull() ?: return@Layout layout(0, 0) {}
        if (!constraints.hasBoundedWidth || !constraints.hasBoundedHeight) {
            val p = measurable.measure(constraints)
            return@Layout layout(p.width, p.height) { p.place(0, 0) }
        }
        val frameWidth = constraints.maxWidth
        val frameHeight = constraints.maxHeight
        search.frame(frameWidth, frameHeight)
        val zoom = search.zoom
        val logicalWidth = (frameWidth / zoom).roundToInt()
        val minHeight = if (fillHeight) (frameHeight / zoom).toInt() else 0
        val placeable = measurable.measure(Constraints(minWidth = logicalWidth, maxWidth = logicalWidth, minHeight = minHeight))
        search.measured(YoinShareCards.storyFits(placeable.height, zoom, frameHeight), placeable.height)
        val scale = min(zoom, frameHeight.toFloat() / placeable.height.coerceAtLeast(1))
        layout(
            constraints.constrainWidth((placeable.width * scale).roundToInt()),
            constraints.constrainHeight((placeable.height * scale).roundToInt()),
        ) {
            placeable.placeWithLayer(0, 0) {
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(0f, 0f)
                alpha = if (search.settled) 1f else 0f
            }
        }
    }
}

/** [ShareZoomSearch] mirrored into snapshot state, so a step is a relayout (Android `ZoomSearch`). */
@Stable
private class ZoomState(maxZoom: Float) {
    private val search = ShareZoomSearch(maxZoom)
    var zoom: Float by mutableFloatStateOf(search.zoom)
        private set
    var settled: Boolean by mutableStateOf(search.settled)
        private set

    fun frame(width: Int, height: Int) = sync { search.frame(width, height) }

    fun measured(fits: Boolean, height: Int) = sync { search.measured(fits, height) }

    private inline fun sync(step: () -> Unit) {
        step()
        if (zoom != search.zoom) zoom = search.zoom
        if (settled != search.settled) settled = search.settled
    }
}

/** A cover already in memory (the export can't wait for a download); a quiet tile without one. */
@Composable
fun ShareCover(cover: ImageBitmap?, size: Dp, tint: Color, modifier: Modifier = Modifier, shape: Shape = YoinArtworkShapes.Thumb) {
    if (cover == null) {
        Box(modifier.size(size).clip(shape).background(tint.copy(alpha = 0.16f)))
    } else {
        Image(cover, contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier.size(size).clip(shape))
    }
}

/** Cover + title + artist (and [trailing], after the artist), as on the lyrics card. */
@Composable
fun ShareHead(title: String, artist: String, cover: ImageBitmap?, colors: ShareCardColors, coverSize: Dp = 44.dp, trailing: String? = null) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        ShareCover(cover, coverSize, colors.content)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = colors.content,
                maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
            val by = listOfNotNull(artist.takeIf(String::isNotBlank), trailing).joinToString(" · ")
            if (by.isNotEmpty()) {
                Text(
                    by, style = MaterialTheme.typography.bodySmall, color = colors.secondary,
                    maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** The mark's path ([TideMark.PATH]: the themed icon's line drawing, even–odd), parsed once (Android `YoinShareMarkPath`). */
private val ShareMarkPath: Path by lazy {
    PathParser().parsePathString(TideMark.PATH).toPath().apply { fillType = PathFillType.EvenOdd }
}

/** Draws the mark in a square box of [side] px at the scope's origin, at its final transform (Android `drawYoinShareMark`). */
private fun DrawScope.drawMark(side: Float, tint: Color) {
    val k = TideMark.scale(side.toDouble()).toFloat()
    withTransform({
        scale(k, k, pivot = Offset.Zero)
        translate(-TideMark.ORIGIN_X.toFloat(), -TideMark.ORIGIN_Y.toFloat())
    }) { drawPath(ShareMarkPath, tint) }
}

/**
 * The Yoin mark alone, exactly as a [height]-tall 潮汐码 draws it (Android `ShareMark`). Drawn as a path
 * ([TideMark.PATH], the one the code reader looks for) at its final transform, so it stays sharp when the export
 * scales the image up.
 */
@Composable
fun ShareMark(tint: Color, height: Dp = FootCodeHeight) {
    Canvas(Modifier.size(width = height * (TideCode.MARK_SIZE / TideCode.HEIGHT).toFloat(), height = height)) {
        val s = size.height / TideCode.HEIGHT.toFloat()
        translate(top = TideCode.MARK_TOP.toFloat() * s) { drawMark(TideCode.MARK_SIZE.toFloat() * s, tint) }
    }
}

/** The share's code ID, when the image has one; none: the mark alone (Android `LocalShareTideCode`). */
val LocalShareTideCode = staticCompositionLocalOf<Long?> { null }

/** The v2 潮汐码 for [id]: the mark, then its dots, [height] tall (Android `ShareTideCode`). */
@Composable
fun ShareTideCode(id: Long, ink: Color, height: Dp = FootCodeHeight) {
    val layout = remember(id) { TideCode.encode(id) }
    Canvas(Modifier.size(width = height * (layout.width / layout.height).toFloat(), height = height)) {
        val s = size.height / layout.height.toFloat()
        layout.mark?.let { m -> translate(m.x.toFloat() * s, m.y.toFloat() * s) { drawMark(m.size.toFloat() * s, ink) } }
        for (d in layout.dots) drawCircle(ink, d.diameter.toFloat() / 2 * s, Offset(d.x.toFloat() * s, d.y.toFloat() * s))
    }
}

/** The code, [codeHeight] tall, when the image has one ([LocalShareTideCode]), else the mark. */
@Composable
private fun ShareCodeOrMark(ink: Color, codeHeight: Dp = FootCodeHeight) {
    val id = LocalShareTideCode.current
    if (id != null) ShareTideCode(id, ink, codeHeight) else ShareMark(ink)
}

/** Which frame a body draws in (Android `ShareFrame`): the card, a Story's card on its backdrop, or a poster Story. */
enum class ShareFrame { Card, StoryCard, Poster }

/** The frame [ShareCardFrame] draws its body in. */
val LocalShareFrame = staticCompositionLocalOf { ShareFrame.Card }

/**
 * The foot (Android `ShareFoot`). On a card: the code (or the mark + "Yoin"), then, at the end, who wrote the words
 * ("由 AI 整理", "写于 …"). On a Story's card only the sign, right-aligned: the brand is on the backdrop under the card
 * ([StoryBrandRow]). On a poster Story, [PosterFoot].
 */
@Composable
fun ShareFoot(colors: ShareCardColors, sign: (@Composable () -> Unit)? = null, ink: Color = colors.content) {
    when (LocalShareFrame.current) {
        ShareFrame.StoryCard -> {
            if (sign != null) Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) { sign() }
            return
        }
        ShareFrame.Poster -> {
            PosterFoot(sign, ink)
            return
        }
        ShareFrame.Card -> Unit
    }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        val id = LocalShareTideCode.current
        if (id != null) {
            ShareTideCode(id, ink)
        } else {
            ShareMark(ink)
            Spacer(Modifier.width(6.dp))
            ShareWordmark(ink)
        }
        if (sign == null) {
            Spacer(Modifier.weight(1f))
        } else {
            Spacer(Modifier.width(SignGap))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) { sign() }
        }
    }
}

/** "Yoin" beside the mark, in the rounded cut (Android `ShareWordmark`). */
@Composable
fun ShareWordmark(ink: Color) {
    Text(
        stringResource(Res.string.share_card_brand),
        style = MaterialTheme.typography.labelLarge.copy(fontFamily = googleSansFlexRounded(), fontWeight = FontWeight.SemiBold),
        color = ink,
    )
}

/** "From Yoin" / 「来自 Yoin」: the words regular, "Yoin" as the wordmark (Android `ShareFromBrand`). */
@Composable
fun ShareFromBrand(ink: Color) {
    val template = stringResource(Res.string.share_card_brand_from)
    val brand = stringResource(Res.string.share_card_brand)
    val rounded = googleSansFlexRounded()
    Text(
        remember(template, brand, rounded) { fromBrandText(template, brand, SpanStyle(fontFamily = rounded, fontWeight = FontWeight.SemiBold)) },
        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Normal),
        color = ink,
    )
}

/** [template] ("From %1$s") with [brand] in its place, in [brandStyle]: the translation decides the order. */
internal fun fromBrandText(template: String, brand: String, brandStyle: SpanStyle): AnnotatedString = buildAnnotatedString {
    val slot = "%1\$s"
    val at = template.indexOf(slot)
    if (at < 0) {
        append(template)
        return@buildAnnotatedString
    }
    append(template.substring(0, at))
    withStyle(brandStyle) { append(brand) }
    append(template.substring(at + slot.length))
}

/** Whether a story shows "From Yoin" beside its code (Android `StoryBrand`). */
enum class StoryBrand { MarkOnly, OwnLine }

/** The switch (Android `StoryBrandDefault`): "From Yoin" on (51, 2026-12-21). */
val StoryBrandDefault = StoryBrand.OwnLine

/** [StoryBrandDefault]; renders provide the other one to compare. */
val LocalStoryBrand = staticCompositionLocalOf { StoryBrandDefault }

/** Under a Story's card, on the backdrop: the code (or the mark) at the start, "From Yoin" at the end (Android `StoryBrandRow`). */
@Composable
fun StoryBrandRow(ink: Color, brand: StoryBrand = LocalStoryBrand.current) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().heightIn(min = StoryCodeHeight).testTag(StoryBrandRowTag),
    ) {
        ShareCodeOrMark(ink, codeHeight = StoryCodeHeight)
        Spacer(Modifier.weight(1f).width(SignGap))
        if (brand == StoryBrand.OwnLine) ShareFromBrand(ink)
    }
}

/** Test tag of a Story's brand row. */
const val StoryBrandRowTag = "share.storyBrand"

/**
 * A poster Story's foot (Android `PosterFoot`): the code's place (or the code) on the first line; the sign at that
 * line's end when it fits there on one line, else on the next, after "From Yoin" when that fits too, else on a line
 * of its own, right-aligned.
 */
@Composable
private fun PosterFoot(sign: (@Composable () -> Unit)?, ink: Color, brand: StoryBrand = LocalStoryBrand.current) {
    Layout(
        contents = listOf(
            { if (LocalShareTideCode.current != null) ShareCodeOrMark(ink) else Box(Modifier.width(FootCodeWidth)) { ShareMark(ink) } },
            { if (brand == StoryBrand.OwnLine) ShareFromBrand(ink) },
            { if (sign != null) Box(contentAlignment = Alignment.CenterEnd) { sign() } },
        ),
        modifier = Modifier.fillMaxWidth(),
    ) { (codeM, brandM, signM), constraints ->
        val width = constraints.maxWidth
        val gap = SignGap.roundToPx()
        val code = codeM.first().measure(Constraints(maxWidth = width))
        val brandLine = brandM.firstOrNull()?.measure(Constraints(maxWidth = width))
        val signM1 = signM.firstOrNull()
        val signWidth = signM1?.maxIntrinsicWidth(Constraints.Infinity) ?: 0
        val besideRoom = width - code.width - gap
        val withBrandRoom = if (brandLine != null) width - brandLine.width - gap else -1
        val beside = signM1 != null && signWidth <= besideRoom
        val withBrand = signM1 != null && !beside && signWidth <= withBrandRoom
        val signRoom = when {
            beside -> besideRoom
            withBrand -> withBrandRoom
            else -> width
        }
        val signP = signM1?.measure(Constraints(maxWidth = signRoom.coerceAtLeast(0)))
        val lineGap = StoryFootLineGap.roundToPx()
        val first = maxOf(code.height, if (beside) signP!!.height else 0)
        val second = maxOf(brandLine?.height ?: 0, if (withBrand) signP!!.height else 0)
        val secondTop = first + lineGap
        val below = signP != null && !beside && !withBrand
        val thirdTop = if (second > 0) secondTop + second + lineGap else secondTop
        val height = when {
            below -> thirdTop + signP!!.height
            second > 0 -> secondTop + second
            else -> first
        }
        layout(width, height) {
            code.place(0, (first - code.height) / 2)
            brandLine?.place(0, secondTop + (second - brandLine.height) / 2)
            signP?.place(
                width - signP.width,
                when {
                    beside -> (first - signP.height) / 2
                    withBrand -> secondTop + (second - signP.height) / 2
                    else -> thirdTop
                },
            )
        }
    }
}

/** At least this between the brand and the sign (or "From Yoin"). */
private val SignGap = 16.dp

/** The mark's (and the 潮汐码's) height: the foot row's 22dp (Android `FootCodeHeight`). */
private val FootCodeHeight = 22.dp

/** The 潮汐码's height on a Story's backdrop (Android `StoryCodeHeight`). */
private val StoryCodeHeight = 28.dp

/** The v2 潮汐码's width at [FootCodeHeight] (Android `FootCodeWidth`). */
private val FootCodeWidth = FootCodeHeight * (TideCode.V2_WIDTH / TideCode.HEIGHT).toFloat()

/** Between a poster foot's lines. */
private val StoryFootLineGap = 10.dp

/** Between a Story's card and the brand row under it. */
private val StoryBrandGap = 16.dp

/** A quiet sign at the foot's end, right-aligned. */
@Composable
fun ShareSignText(text: String, color: Color) {
    Text(text, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Normal), color = color, textAlign = TextAlign.End)
}

/**
 * The hero type of the images: Google Sans Flex rounded, SemiBold (Android `lyricHeroStyle`); 24sp and up at the
 * display optical size.
 */
@Composable
fun shareHeroStyle(size: Float, lineHeight: Float = 1.3f) = TextStyle(
    fontFamily = if (size >= DisplayTypeMinSp) googleSansFlexRoundedDisplay() else googleSansFlexRounded(),
    fontWeight = FontWeight.SemiBold,
    fontSize = size.sp,
    lineHeight = lineHeight.em,
)

/** About's `**bold**` runs set bold, their markers dropped ([YoinShareCards.boldRuns]). */
fun shareBold(text: String): AnnotatedString = buildAnnotatedString {
    YoinShareCards.boldRuns(text).forEach { run ->
        if (run.bold) withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(run.text) } else append(run.text)
    }
}

/** A note's date on an image: the full date ("2026年7月18日", "July 18, 2026"); a relative one would age. */
fun shareDate(epochMs: Long, locale: Locale = Locale.getDefault()): String =
    DateFormat.getDateInstance(DateFormat.LONG, locale).format(Date(epochMs))
