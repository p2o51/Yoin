package com.gpo.yoin.desktop.share

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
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
import com.gpo.yoin.desktop.res.yoin_share_mark
import com.gpo.yoin.desktop.theme.expressiveScheme
import com.gpo.yoin.shared.share.ShareFormat
import com.gpo.yoin.shared.share.ShareInk
import com.gpo.yoin.shared.share.ShareInkSource
import com.gpo.yoin.shared.share.ShareRole
import com.gpo.yoin.shared.share.ShareTone
import com.gpo.yoin.shared.share.ShareZoomSearch
import com.gpo.yoin.shared.share.YoinShareCards
import com.gpo.yoin.shared.tidecode.TideCode
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.min
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/*
 * The share images' kit on the desktop (Android LyricsShareCard.kt / ShareCards.kt / AlbumShareCards.kt): the frame
 * every image draws in (360dp Card / 360 × 640 Story, the tone's colours from the cover's scheme), the foot with the
 * Yoin mark, the cover, the Story's zoom to fit. The rules are :shared's [YoinShareCards]; the layouts live in
 * ShareCards.kt, and the lyrics card (the lyrics work) draws in the same frame. [ShareCardExport] turns any of them
 * into the PNG.
 */

/** One tone's colours: the card, its text, its secondary text, and the Story's backdrop (Android `ShareCardColors`). */
data class ShareCardColors(
    val card: Color,
    val content: Color,
    val secondary: Color,
    val backdrop: Color,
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
                ShareFormat.Story -> Box(
                    Modifier.fillMaxSize().background(if (poster) colors.card else colors.backdrop)
                        .padding(horizontal = StoryHorizontalMargin, vertical = StoryVerticalMargin),
                    contentAlignment = Alignment.Center,
                ) {
                    ShareZoomToFit(maxZoom = maxStoryZoom, fillHeight = poster) {
                        CompositionLocalProvider(LocalShareStory provides true) {
                            if (poster) {
                                Box { body(colors, true) }
                            } else {
                                Box(Modifier.clip(StoryCardShape).background(colors.card).padding(CardPadding)) { body(colors, true) }
                            }
                        }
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

/** Yoin's monochrome mark (Android `ic_yoin_launcher_monochrome`), tinted. */
@Composable
fun ShareMark(tint: Color, size: Dp = 22.dp) {
    Icon(
        painterResource(Res.drawable.yoin_share_mark), contentDescription = null, tint = tint,
        // The glyph sits inside the launcher's safe circle: scaled to fill its slot (Android `MonochromeGlyphScale`).
        modifier = Modifier.size(size).graphicsLayer { scaleX = 1.5f; scaleY = 1.5f },
    )
}

/**
 * The mark + "Yoin", then, at the end, who wrote the words ("由 AI 整理", "写于 …"). Inside a Story ([LocalShareStory])
 * it is [StoryFoot] (Android `ShareFoot(story = true)`): the 潮汐码 goes after the mark, and a zoomed-in story has no
 * room for it, "Yoin" and the sign on one line.
 */
@Composable
fun ShareFoot(colors: ShareCardColors, sign: (@Composable () -> Unit)? = null, ink: Color = colors.content) {
    if (LocalShareStory.current) {
        StoryFoot(sign, ink)
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        ShareMark(ink)
        Spacer(Modifier.width(6.dp))
        ShareWordmark(ink)
        if (sign == null) {
            Spacer(Modifier.weight(1f))
        } else {
            Spacer(Modifier.width(SignGap))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) { sign() }
        }
    }
}

/** True inside a Story's frame ([ShareCardFrame]). */
val LocalShareStory = staticCompositionLocalOf { false }

/** "Yoin" beside the mark ([text]: "From Yoin" on a story's own line), in the rounded cut (Android `ShareWordmark`). */
@Composable
fun ShareWordmark(ink: Color, text: String = stringResource(Res.string.share_card_brand)) {
    Text(text, style = MaterialTheme.typography.labelLarge.copy(fontFamily = googleSansFlexRounded(), fontWeight = FontWeight.SemiBold), color = ink)
}

/** Where a story's foot puts "Yoin" (Android `StoryBrand`). */
enum class StoryBrand { MarkOnly, OwnLine }

/** The switch (Android `StoryBrandDefault`): [StoryBrand.MarkOnly] until 51 picks. */
val StoryBrandDefault = StoryBrand.MarkOnly

/**
 * A story's foot (Android `StoryFoot`): the mark and the 潮汐码's place after it on the first line; the sign at that
 * line's end when it fits there on one line, else on the next line, right-aligned. [StoryBrand.OwnLine] puts
 * "From Yoin" on the second line, the sign after it when it fits there on one line, else on a third line.
 */
@Composable
private fun StoryFoot(sign: (@Composable () -> Unit)?, ink: Color, brand: StoryBrand = StoryBrandDefault) {
    val from = stringResource(Res.string.share_card_brand_from, stringResource(Res.string.share_card_brand))
    Layout(
        contents = listOf(
            { ShareMark(ink) },
            { if (brand == StoryBrand.OwnLine) ShareWordmark(ink, from) },
            { if (sign != null) Box(contentAlignment = Alignment.CenterEnd) { sign() } },
        ),
        modifier = Modifier.fillMaxWidth(),
    ) { (markM, brandM, signM), constraints ->
        val width = constraints.maxWidth
        val gap = SignGap.roundToPx()
        val mark = markM.first().measure(Constraints(maxWidth = width))
        val brandLine = brandM.firstOrNull()?.measure(Constraints(maxWidth = width))
        val signM1 = signM.firstOrNull()
        val signWidth = signM1?.maxIntrinsicWidth(Constraints.Infinity) ?: 0
        // The sign goes where it fits on one line: beside the code's place; else after "From Yoin" on the second
        // line; else on a line of its own under them (it may wrap only there, at the full width).
        val besideRoom = width - mark.width - (FootCodeGap + FootCodeWidth).roundToPx() - gap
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
        val first = maxOf(mark.height, if (beside) signP!!.height else 0)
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
            mark.place(0, (first - mark.height) / 2)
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

/** At least this between "Yoin" and the sign. */
private val SignGap = 16.dp

/** The 潮汐码 on a foot (Android `FootCodeWidth`): the mark's 22dp tall, 13 design units after the mark. */
private val FootCodeWidth = 22.dp * (TideCode.WIDTH / TideCode.HEIGHT).toFloat()
private val FootCodeGap = 22.dp * (13.0 / TideCode.HEIGHT).toFloat()

/** Between a story foot's lines. */
private val StoryFootLineGap = 10.dp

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
