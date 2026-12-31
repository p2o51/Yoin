package com.gpo.yoin.ui.nowplaying

import androidx.compose.foundation.Canvas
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.tidecode.ShareCodeSource
import com.gpo.yoin.shared.tidecode.TideCode
import com.gpo.yoin.shared.tidecode.TideMark
import com.gpo.yoin.ui.component.drawYoinShareMark
import com.gpo.yoin.ui.theme.GoogleSansFlexRounded
import kotlinx.coroutines.flow.first

/*
 * Yoin's brand on share images: the mark, the 潮汐码 (v2: the mark is its anchor), "Yoin" and "From Yoin".
 *
 * The mark is the themed icon's line drawing ([TideMark.PATH], :shared, the same path the code reader looks for)
 * drawn as a path ([drawYoinShareMark]). Through painterResource it was drawn into a bitmap cached at the 22dp slot's
 * size, which a graphicsLayer enlarged 1.7× and the export scaled up again to 1080 / 1440 px, so the mark came out
 * soft; a path drawn at its final transform stays sharp at any scale.
 */

/** The Yoin mark alone, exactly as a [height]-tall 潮汐码 draws it: the drawing as tall as the code's dots would be. */
@Composable
internal fun ShareMark(tint: Color, height: Dp = FootCodeHeight) {
    Canvas(Modifier.size(width = height * (TideCode.MARK_SIZE / TideCode.HEIGHT).toFloat(), height = height).testTag(ShareMarkTag)) {
        val s = size.height / TideCode.HEIGHT.toFloat()
        translate(top = TideCode.MARK_TOP.toFloat() * s) { drawYoinShareMark(TideCode.MARK_SIZE.toFloat() * s, tint) }
    }
}

/** The share's code ID ([shareTideCode]); none: the mark alone, as before codes. */
internal val LocalShareTideCode = staticCompositionLocalOf<Long?> { null }

/**
 * The code the open sheet's image prints for [song]: at once when it is known, else as soon as it is found ([source] looks
 * it up while the image shows the mark). It comes in only while [free]: an image being saved or shared, or just
 * saved, stays the one on show.
 */
@Composable
internal fun shareTideCode(source: ShareCodeSource?, song: ShareSong, free: () -> Boolean): Long? {
    if (source == null) return null
    val isFree by rememberUpdatedState(free)
    var code by remember(source, song) { mutableStateOf(source.known(song)) }
    LaunchedEffect(source, song) {
        if (code != null) return@LaunchedEffect
        val found = source.codeFor(song) ?: return@LaunchedEffect
        snapshotFlow { isFree() }.first { it }
        code = found
    }
    return code
}

/** Where an image's code stands on its dot paper ([box], in the paper's pixels; null without a code): the paper is blank there. */
@Stable
internal class CodeClearing {
    var box by mutableStateOf<Rect?>(null)
        private set
    private var paper: LayoutCoordinates? = null
    private var code: LayoutCoordinates? = null

    fun placePaper(at: LayoutCoordinates) {
        paper = at
        measure()
    }

    /** Null when the code is gone. */
    fun placeCode(at: LayoutCoordinates?) {
        code = at
        measure()
    }

    private fun measure() {
        val on = paper?.takeIf { it.isAttached }
        val of = code?.takeIf { it.isAttached }
        box = if (on != null && of != null) on.localBoundingBoxOf(of, clipBounds = false) else null
    }
}

/** The image's own ([ShareImage]); null outside one. */
internal val LocalCodeClearing = staticCompositionLocalOf<CodeClearing?> { null }

/** The v2 潮汐码 for [id]: the mark, then its dots, [height] tall ([TideCode.V2_WIDTH] / [TideCode.HEIGHT] as wide). */
@Composable
internal fun ShareTideCode(id: Long, ink: Color, height: Dp = FootCodeHeight) {
    val layout = remember(id) { TideCode.encode(id) }
    val clearing = LocalCodeClearing.current
    DisposableEffect(clearing) { onDispose { clearing?.placeCode(null) } }
    Canvas(
        Modifier
            .size(width = height * (layout.width / layout.height).toFloat(), height = height)
            .onGloballyPositioned { clearing?.placeCode(it) }
            .testTag(ShareTideCodeTag),
    ) {
        val s = size.height / layout.height.toFloat()
        layout.mark?.let { m -> translate(m.x.toFloat() * s, m.y.toFloat() * s) { drawYoinShareMark(m.size.toFloat() * s, ink) } }
        for (d in layout.dots) drawCircle(ink, d.diameter.toFloat() / 2 * s, Offset(d.x.toFloat() * s, d.y.toFloat() * s))
    }
}

/** The code, [codeHeight] tall, when the image has one ([LocalShareTideCode]), else the mark. */
@Composable
internal fun ShareCodeOrMark(ink: Color, codeHeight: Dp = FootCodeHeight) {
    val id = LocalShareTideCode.current
    if (id != null) ShareTideCode(id, ink, codeHeight) else ShareMark(ink)
}

/** "Yoin" beside the mark, in the rounded cut (51, 2026-12-21). */
@Composable
internal fun ShareWordmark(ink: Color) {
    Text(
        text = stringResource(R.string.np_share_brand),
        style = MaterialTheme.typography.labelLarge.copy(fontFamily = GoogleSansFlexRounded, fontWeight = FontWeight.SemiBold),
        color = ink,
        modifier = Modifier.testTag(ShareWordmarkTag),
    )
}

/** "From Yoin" / 「来自 Yoin」: the words regular, "Yoin" as the wordmark (51, 2026-12-21: 来自 not bold). */
@Composable
internal fun ShareFromBrand(ink: Color) {
    val template = stringResource(R.string.np_share_brand_from)
    val brand = stringResource(R.string.np_share_brand)
    Text(
        text = remember(template, brand) { fromBrandText(template, brand) },
        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Normal),
        color = ink,
        modifier = Modifier.testTag(ShareFromBrandTag),
    )
}

/** [template] ("From %1$s") with [brand] in its place as the wordmark: the translation decides the order. */
internal fun fromBrandText(template: String, brand: String): AnnotatedString = buildAnnotatedString {
    val slot = "%1\$s"
    val at = template.indexOf(slot)
    if (at < 0) {
        append(template)
        return@buildAnnotatedString
    }
    append(template.substring(0, at))
    withStyle(SpanStyle(fontFamily = GoogleSansFlexRounded, fontWeight = FontWeight.SemiBold)) { append(brand) }
    append(template.substring(at + slot.length))
}

/** Whether a story shows "From Yoin" beside its code (51, 2026-12-21: yes; the switch for a quieter story). */
internal enum class StoryBrand {
    /** The code (or the mark) alone. */
    MarkOnly,

    /** "From Yoin" / 「来自 Yoin」 too, at the other end of the row. */
    OwnLine,
}

/** The story's brand: the switch. */
internal val StoryBrandDefault = StoryBrand.OwnLine

/** [StoryBrandDefault]; the renders provide the other one to compare. */
internal val LocalStoryBrand = staticCompositionLocalOf { StoryBrandDefault }

/**
 * A Story's card on its backdrop (51, 2026-12-21: 「Yoin 那个放在背景最外面一圈」): the card zoomed into the frame,
 * and under it, on the backdrop, the brand row: the code (or the mark) at the bottom left, "From Yoin" at the
 * bottom right, inked [onBackdrop]. The row stays inside the frame ([StoryVerticalMargin] keeps clear of the
 * chrome stories draw over the image), at its bottom; the card is centred in what is left.
 */
@Composable
internal fun StoryOnBackdrop(backdrop: Color, onBackdrop: Color, maxZoom: Float, card: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(backdrop)
            .padding(horizontal = StoryHorizontalMargin, vertical = StoryVerticalMargin),
    ) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            ZoomToFit(maxZoom = maxZoom) { card() }
        }
        Spacer(Modifier.height(StoryBrandGap))
        StoryBrandRow(onBackdrop)
    }
}

/** The code (or the mark) at the start, "From Yoin" at the end ([LocalStoryBrand]); as tall with a code as without. */
@Composable
internal fun StoryBrandRow(ink: Color, brand: StoryBrand = LocalStoryBrand.current) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().heightIn(min = StoryCodeHeight).testTag(StoryBrandRowTag),
    ) {
        ShareCodeOrMark(ink, codeHeight = StoryCodeHeight)
        Spacer(Modifier.weight(1f).width(SignGap))
        if (brand == StoryBrand.OwnLine) ShareFromBrand(ink)
    }
}

/**
 * A poster story's foot (the layout is the whole image, no backdrop): the code's place (or the code) on the first
 * line; the sign at that line's end when it fits there on one line, else on the next, right-aligned, after
 * "From Yoin" when that fits too ([StoryBrand.OwnLine]), else on a line of its own. Nothing moves when a code prints:
 * without one the mark keeps the code's width.
 */
@Composable
internal fun PosterFoot(sign: (@Composable () -> Unit)?, ink: Color, brand: StoryBrand = LocalStoryBrand.current) {
    Layout(
        contents = listOf(
            {
                if (LocalShareTideCode.current != null) {
                    ShareCodeOrMark(ink)
                } else {
                    Box(Modifier.width(FootCodeWidth)) { ShareMark(ink) }
                }
            },
            { if (brand == StoryBrand.OwnLine) ShareFromBrand(ink) },
            { if (sign != null) Box(Modifier.testTag(ShareSignTag), contentAlignment = Alignment.CenterEnd) { sign() } },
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

internal const val ShareTideCodeTag = "shareTideCode"
internal const val ShareFromBrandTag = "shareFromBrand"
internal const val StoryBrandRowTag = "storyBrandRow"

/** The mark's (and the 潮汐码's) height: the foot row's 22dp. */
internal val FootCodeHeight = 22.dp

/**
 * The 潮汐码's height on a story's backdrop (51, 2026-12-22): larger than a card's, so a photo of a screen reads it from
 * farther away. The mark alone keeps [FootCodeHeight].
 */
internal val StoryCodeHeight = 28.dp

/** The v2 潮汐码's width at [FootCodeHeight]: the mark's box and the dots after it (~106dp). */
internal val FootCodeWidth = FootCodeHeight * (TideCode.V2_WIDTH / TideCode.HEIGHT).toFloat()

/** The dot paper's blank around the code: about the distance between two of its dots. */
internal val CodeClearingMargin = 4.dp

/** At least this between the brand and the sign (or "From Yoin"). */
internal val SignGap = 16.dp

/** Between a poster foot's lines. */
internal val StoryFootLineGap = 10.dp

/** Between a Story's card and the brand row under it. */
internal val StoryBrandGap = 16.dp
