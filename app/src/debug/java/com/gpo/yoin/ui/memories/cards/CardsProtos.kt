package com.gpo.yoin.ui.memories.cards

import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineBreak
import com.gpo.yoin.R
import com.gpo.yoin.ui.component.ratingLabel
import com.gpo.yoin.ui.detail.DetailBackButtonFace
import com.gpo.yoin.ui.memories.emblem.GrooveEmblem
import com.gpo.yoin.ui.memories.emblem.GrooveKind
import com.gpo.yoin.ui.memories.emblem.GrooveModel
import com.gpo.yoin.ui.memories.emblem.GrooveSurface
import com.gpo.yoin.ui.memories.showcase.MemoryPalette
import com.gpo.yoin.ui.memories.showcase.mixSrgb
import com.gpo.yoin.ui.theme.ContinuousRoundedCornerShape
import com.gpo.yoin.ui.theme.GoogleSansFlex
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.min

/*
 * YOI-96 round 2 (render-only; the shipping page is untouched): All Memories as portrait cards, one card per
 * album memory, each with its cover, its title (the listener's, else Yoin's, else the album name), the album
 * and artist always, the day (or "a year ago today"), the words worth quoting and the groove emblem when scored.
 *   V1  [CardStreamProto]  a stream: one tall card in focus, the next peeking, snapping one card at a time;
 *        the leaving card shrinks and dissolves under the bar, the next grows in, the page takes the focused
 *        cover's colour and slides between colours as you scroll.
 *   V1b [CardStreamProto] stacked = true: the same cards as a deck; the next three sit behind, lower and
 *        smaller, and rise into place as the top one is swiped away.
 *   V2  [CardGridProto]  two columns (three on Medium) of portrait cards in a staggered grid, by month.
 * Production would drive V1 / V1b with a VerticalPager and these same transforms keyed on the page offset; here
 * the scroll position is a parameter so mid-scroll frames can be drawn.
 */

// ── colour ─────────────────────────────────────────────────────────────────────────────────────────────

/** Every colour of one card, lerped from its album's palette (never fromSeed, never a hue rotation). */
internal data class CardColors(
    val page: Color,
    val card: Color,
    val ink: Color,
    val text: Color,
    val body: Color,
    val muted: Color,
    val rule: Color,
)

private val LightText = Color(0xFF1C1A20)
private val DarkText = Color(0xFFF4EFF4)
private val Night = Color(0xFF0E0D10)

internal fun cardColors(p: MemoryPalette, dark: Boolean): CardColors = if (!dark) {
    val card = mixSrgb(p.soft, Color.White, 0.5)
    CardColors(
        page = mixSrgb(p.soft, p.base, 0.16),
        card = card,
        ink = p.base,
        text = LightText,
        body = mixSrgb(LightText, p.deep, 0.35),
        muted = mixSrgb(p.base, card, 0.42),
        rule = mixSrgb(p.base, card, 0.75),
    )
} else {
    // the page keeps enough of the album that its fill reads against the app's dark surface; the card one
    // step lighter again
    val ink = mixSrgb(p.base, p.soft, 0.62)
    val card = mixSrgb(p.base, Night, 0.44)
    CardColors(
        page = mixSrgb(p.base, Night, 0.68),
        card = card,
        ink = ink,
        text = DarkText,
        body = mixSrgb(DarkText, p.soft, 0.25).copy(alpha = 0.92f),
        muted = mixSrgb(ink, card, 0.38),
        rule = mixSrgb(ink, card, 0.72),
    )
}

private fun lerpColors(a: CardColors, b: CardColors, t: Float) = CardColors(
    page = lerp(a.page, b.page, t),
    card = lerp(a.card, b.card, t),
    ink = lerp(a.ink, b.ink, t),
    text = lerp(a.text, b.text, t),
    body = lerp(a.body, b.body, t),
    muted = lerp(a.muted, b.muted, t),
    rule = lerp(a.rule, b.rule, t),
)

// ── copy ───────────────────────────────────────────────────────────────────────────────────────────────

/** Prototype copy with no string resource yet: Chinese or English, by the configuration. */
@Composable
internal fun copy(zh: String, en: String): String =
    if (LocalConfiguration.current.locales[0].language == "zh") zh else en

internal fun dateOf(at: Long, deck: CardsDeck): LocalDate = Instant.ofEpochMilli(at).atZone(deck.zone).toLocalDate()

internal fun dayLabel(date: LocalDate, today: LocalDate): String {
    val locale = Locale.getDefault()
    val skeleton = if (date.year == today.year) "MMMd" else "yMMMd"
    return DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale).format(date)
}

internal fun monthLabel(month: YearMonth, today: LocalDate): String {
    val locale = Locale.getDefault()
    val skeleton = if (month.year == today.year) "MMMM" else "yMMMM"
    return DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale).format(month)
}

/** "A year ago today" when the memory was kept on this day in an earlier year. */
@Composable
private fun anniversary(memory: CardMemory, deck: CardsDeck): String? {
    val date = dateOf(memory.at, deck)
    val years = deck.today.year - date.year
    if (years < 1 || date.monthValue != deck.today.monthValue || date.dayOfMonth != deck.today.dayOfMonth) return null
    val zhYears = listOf("", "一年", "两年", "三年", "四年", "五年").getOrElse(years) { "$years 年" }
    return copy("${zhYears}前的今天", if (years == 1) "A year ago today" else "$years years ago today")
}

private fun position(ms: Long?): String? =
    ms?.takeIf { it > 0 }?.let { "${it / 60_000}:${"%02d".format((it / 1000) % 60)}" }

internal fun style(family: FontFamily, weight: FontWeight, size: Float, line: Float, tracking: Float = 0f) = TextStyle(
    fontFamily = family,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = (size * line).sp,
    letterSpacing = tracking.sp,
)

// ── the card ───────────────────────────────────────────────────────────────────────────────────────────

/**
 * One card's measures. The cover runs to the card's edges (the card's corners round its top); [pad] is the
 * inset of the stamp on the cover and of the words from the card's edges together with [text].
 */
internal data class CardSpec(
    val pad: Dp,
    val corner: Dp,
    val text: Dp,
    val title: Float,
    val album: Float,
    val body: Float,
    val label: Float,
    /** The score's groove emblem, on the title's row. */
    val emblem: Dp,
    val excerptLines: Int,
    val titleLines: Int = 2,
    val textTop: Dp = 18.dp,
)

internal val PhoneCard = CardSpec(
    pad = 12.dp, corner = 30.dp, text = 10.dp,
    title = 26f, album = 15f, body = 15.5f, label = 13f, emblem = 56.dp, excerptLines = 3,
)
internal val TabletCard = CardSpec(
    pad = 16.dp, corner = 38.dp, text = 14.dp,
    title = 32f, album = 18f, body = 18f, label = 15f, emblem = 68.dp, excerptLines = 3,
)

/**
 * Medium and Expanded: the stream's card lies on its side, the cover a square on the start side (to the card's
 * edges, its corners the card's) and the words beside it.
 */
internal val WideCard = CardSpec(
    pad = 18.dp, corner = 36.dp, text = 18.dp,
    title = 28f, album = 16.5f, body = 17f, label = 14f, emblem = 64.dp, excerptLines = 6, textTop = 34.dp,
)

/**
 * The same card in a tall Medium window (a tablet held upright): a 440 dp cover, the title a size up and allowed
 * a third line, the words on a narrower column (tighter sides, a smaller emblem) so the title keeps its width.
 */
internal val WideTallCard = WideCard.copy(
    text = 12.dp, title = 30f, label = 14.5f, emblem = 56.dp, titleLines = 3, excerptLines = 7, textTop = 30.dp,
)

/**
 * A tall portrait card. The cover to the card's edges on top, taking every dp the words leave; under it the
 * day, the title with the score beside it, the album and artist, and the quote (or the songs scored).
 */
@Composable
internal fun MemoryPortraitCard(
    memory: CardMemory,
    deck: CardsDeck,
    colors: CardColors,
    spec: CardSpec,
    width: Dp,
    height: Dp,
    modifier: Modifier = Modifier,
    /** Off: the deck's small face, cover and title only. */
    foot: Boolean = true,
) {
    val art = deck.art(memory)
    val shape = ContinuousRoundedCornerShape(spec.corner)
    Box(
        modifier
            .size(width, height)
            .clip(shape)
            // a single is lighter than a memory: the page's own colour, drawn round with its ink
            .background(if (memory.isSingle) colors.page else colors.card)
            .then(if (memory.isSingle) Modifier.border(1.5.dp, colors.rule, shape) else Modifier),
    ) {
        Column(Modifier.fillMaxSize()) {
            // the words take what they need; every spare dp goes to the cover (square or taller, cropped)
            CardCover(memory, deck, art.cover, spec, colors, Modifier.weight(1f).fillMaxWidth())
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = spec.pad + spec.text)
                    .padding(top = spec.textTop, bottom = spec.pad + 8.dp),
            ) {
                CardWords(memory, deck, colors, spec, foot, Modifier)
            }
        }
    }
}

/**
 * The stream's card on Medium and Expanded: the cover a full-height square on the start side, to the card's
 * edges, and the same words as the portrait card beside it.
 */
@Composable
internal fun MemoryLandscapeCard(
    memory: CardMemory,
    deck: CardsDeck,
    colors: CardColors,
    spec: CardSpec,
    width: Dp,
    height: Dp,
    modifier: Modifier = Modifier,
) {
    val art = deck.art(memory)
    val shape = ContinuousRoundedCornerShape(spec.corner)
    Row(
        modifier
            .size(width, height)
            .clip(shape)
            .background(if (memory.isSingle) colors.page else colors.card)
            .then(if (memory.isSingle) Modifier.border(1.5.dp, colors.rule, shape) else Modifier),
    ) {
        CardCover(memory, deck, art.cover, spec, colors, Modifier.size(height))
        // the words as one block, centred on the cover's height; a long quote fills it from the top and fades
        Column(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(horizontal = spec.text + 12.dp)
                .padding(vertical = spec.textTop),
            verticalArrangement = Arrangement.Center,
        ) {
            CardWords(memory, deck, colors, spec, foot = true, Modifier)
        }
    }
}

/** The stream's card for this layout: on its side when [wide], else the portrait card. */
@Composable
internal fun MemoryStreamCard(
    memory: CardMemory,
    deck: CardsDeck,
    colors: CardColors,
    spec: CardSpec,
    width: Dp,
    height: Dp,
    wide: Boolean,
) {
    if (wide) {
        MemoryLandscapeCard(memory, deck, colors, spec, width, height)
    } else {
        MemoryPortraitCard(memory, deck, colors, spec, width, height)
    }
}

/** The words of a card, top to bottom: the day, the title and its score, the album and artist, the foot. */
@Composable
private fun ColumnScope.CardWords(
    memory: CardMemory,
    deck: CardsDeck,
    colors: CardColors,
    spec: CardSpec,
    foot: Boolean,
    modifier: Modifier,
) {
    Text(
        text = dayLabel(dateOf(memory.at, deck), deck.today),
        style = style(GoogleSansFlex, FontWeight.SemiBold, spec.label, 1.3f, 0.2f),
        color = colors.ink,
        maxLines = 1,
        modifier = modifier,
    )
    Spacer(Modifier.height(if (foot) 6.dp else 3.dp))
    TitleRow(memory, deck, colors, spec)
    Spacer(Modifier.height(if (foot) 6.dp else 3.dp))
    AlbumLine(memory, colors, spec.album, maxLines = 1, dropArtist = !foot)
    if (memory.isSingle) {
        Text(
            text = memory.album.name,
            style = style(GoogleSansFlex, FontWeight.Medium, spec.label, 1.3f),
            color = colors.muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
    if (foot && (memory.excerpt != null || memory.songs.isNotEmpty())) {
        Spacer(Modifier.height(16.dp))
        CardFoot(memory, colors, deck, spec)
    }
}

/** The title at the start, the score at the end, centred on each other. */
@Composable
private fun TitleRow(memory: CardMemory, deck: CardsDeck, colors: CardColors, spec: CardSpec) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { CardTitle(memory, deck, colors, spec.title, spec.titleLines) }
        if (memory.scoreKind != GrooveKind.Unrated) {
            Spacer(Modifier.width(12.dp))
            ScoreBadge(memory, deck, colors, spec)
        }
    }
}

/**
 * The score: the groove emblem (its rings the tracks, cut where scored). A track average is not the listener's
 * own album score, so it says so under the emblem (平均 / Avg) and the emblem keeps its single rim and plain label.
 */
@Composable
private fun ScoreBadge(memory: CardMemory, deck: CardsDeck, colors: CardColors, spec: CardSpec) {
    val art = deck.art(memory)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        GrooveEmblem(
            model = GrooveModel(memory.scoreKind, memory.score?.toDouble(), memory.trackRated, art.palette),
            size = spec.emblem,
            surface = GrooveSurface.Bar,
        )
        if (memory.scoreKind == GrooveKind.Average) {
            Text(
                text = copy("平均", "Avg"),
                style = style(GoogleSansFlex, FontWeight.SemiBold, spec.label - 1.5f, 1.1f, 0.4f),
                color = colors.ink,
                modifier = Modifier.padding(top = 3.dp),
            )
        }
    }
}

/** The cover, to the edges of where it sits, and on it, when it is one, the anniversary as a small stamp. */
@Composable
private fun CardCover(
    memory: CardMemory,
    deck: CardsDeck,
    bitmap: androidx.compose.ui.graphics.ImageBitmap?,
    spec: CardSpec,
    colors: CardColors,
    modifier: Modifier,
) {
    Box(modifier.clipToBounds()) {
        if (bitmap != null) {
            Image(bitmap, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Box(Modifier.fillMaxSize().background(colors.rule))
        }
        (anniversary(memory, deck) ?: if (memory.isSingle) copy("单曲", "Single") else null)?.let { label ->
            Text(
                text = label,
                style = style(GoogleSansFlex, FontWeight.SemiBold, spec.label, 1.2f, 0.2f),
                color = colors.text,
                modifier = Modifier
                    .padding(spec.pad + 4.dp)
                    .background(colors.card, CircleShape)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun CardTitle(memory: CardMemory, deck: CardsDeck, colors: CardColors, size: Float, maxLines: Int) {
    val written = memory.titleSource != CardTitleSource.None
    Text(
        text = memory.headline,
        // balanced lines (no lone last character: 小城女孩的 / 笨拙勇气, not 小城女孩的笨拙勇 / 气)
        style = if (written) {
            style(deck.serif, FontWeight.SemiBold, size, 1.28f)
        } else {
            style(GoogleSansFlex, FontWeight.SemiBold, size, 1.22f, -0.2f)
        }.copy(lineBreak = LineBreak.Heading),
        color = colors.text,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

/**
 * The album name, strong, then the artist; the name drops out when it already is the headline. With
 * [dropArtist] (the deck's small faces), when both don't fit on the line the artist drops out rather than being
 * cut to a few letters.
 */
@Composable
private fun AlbumLine(memory: CardMemory, colors: CardColors, size: Float, maxLines: Int, dropArtist: Boolean = false) {
    fun line(withArtist: Boolean) = buildAnnotatedString {
        if (memory.title != null) {
            withStyle(SpanStyle(color = colors.text, fontWeight = FontWeight.SemiBold)) { append(memory.album.name) }
            if (withArtist) append("   ")
        }
        if (withArtist || memory.title == null) {
            withStyle(SpanStyle(color = colors.muted, fontWeight = FontWeight.Medium)) { append(memory.album.artist) }
        }
    }
    val textStyle = style(GoogleSansFlex, FontWeight.Medium, size, 1.32f)
    if (!dropArtist || memory.title == null) {
        Text(text = line(true), style = textStyle, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
        return
    }
    val measurer = rememberTextMeasurer()
    BoxWithConstraints {
        val full = line(true)
        val fits = !measurer.measure(full, textStyle, maxLines = maxLines, constraints = constraints.copy(minWidth = 0))
            .hasVisualOverflow
        Text(
            text = if (fits) full else line(false),
            style = textStyle,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * The foot of a card: the quote, else the songs scored. An album under the coverage gate has no score to show,
 * so its songs scored follow the quote.
 */
@Composable
private fun ColumnScope.CardFoot(memory: CardMemory, colors: CardColors, deck: CardsDeck, spec: CardSpec) {
    val excerpt = memory.excerpt
    val listSongs = memory.songs.isNotEmpty() && (excerpt == null || memory.scoreKind == GrooveKind.Unrated)
    if (excerpt != null) {
        val lines = if (listSongs) (spec.excerptLines - 1).coerceAtLeast(2) else spec.excerptLines
        Excerpt(excerpt, colors, deck, spec.body, spec.label, lines, Modifier.weight(1f, fill = false))
    }
    if (listSongs) {
        if (excerpt != null) Spacer(Modifier.height(12.dp))
        Receipt(memory.songs, colors, spec.body, max = if (excerpt != null) 2 else 3)
    }
}

/** The listener's own words in the serif, behind a short rule in the album's ink; whose words, under them. */
@Composable
private fun Excerpt(
    excerpt: CardExcerpt,
    colors: CardColors,
    deck: CardsDeck,
    body: Float,
    label: Float,
    lines: Int,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        Box(Modifier.width(22.dp).height(2.dp).background(colors.ink, CircleShape))
        Spacer(Modifier.height(10.dp))
        // cut short, the quote fades out over its last line instead of ending on an ellipsis
        var cut by remember(excerpt.text) { mutableStateOf(false) }
        Text(
            text = excerpt.text,
            style = style(deck.serif, FontWeight.Normal, body, 1.62f),
            color = colors.body,
            maxLines = lines,
            overflow = TextOverflow.Clip,
            onTextLayout = { cut = it.hasVisualOverflow },
            modifier = Modifier
                .weight(1f, fill = false)
                .then(if (cut) Modifier.fadeFoot((body * 1.62f * 1.4f).dp) else Modifier),
        )
        // a review is the album's: nothing to say under it. A song note says which song, and where in it.
        val track = excerpt.track?.takeIf { !excerpt.review }
        if (track != null) Spacer(Modifier.height(8.dp))
        if (track != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = track,
                style = style(GoogleSansFlex, FontWeight.SemiBold, label - 0.5f, 1.3f, 0.1f),
                color = colors.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            position(excerpt.positionMs)?.let {
                Text(it, style = style(GoogleSansFlex, FontWeight.Medium, label - 0.5f, 1.3f), color = colors.muted)
            }
        }
    }
}

/** Fades the foot of what it draws to nothing over [length]. */
private fun Modifier.fadeFoot(length: Dp): Modifier = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val h = length.toPx().coerceAtMost(size.height)
        drawRect(
            brush = Brush.verticalGradient(
                0f to Color.Black,
                1f to Color.Transparent,
                startY = size.height - h,
                endY = size.height,
            ),
            blendMode = BlendMode.DstIn,
        )
    }

/** The songs scored, as the album's receipt has them: a dashed rule over each line. */
@Composable
private fun Receipt(songs: List<CardSong>, colors: CardColors, body: Float, max: Int) {
    Column {
        songs.take(max).forEach { song ->
            DashedRule(colors.rule)
            Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = song.title,
                    style = style(GoogleSansFlex, FontWeight.Medium, body - 1.5f, 1.3f),
                    color = colors.body,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = ratingLabel(song.score).orEmpty(),
                    style = style(GoogleSansFlex, FontWeight.SemiBold, body, 1.2f),
                    color = colors.ink,
                )
            }
        }
        DashedRule(colors.rule)
    }
}

@Composable
private fun DashedRule(color: Color) {
    Canvas(Modifier.fillMaxWidth().height(1.dp)) {
        drawLine(
            color = color,
            start = Offset(0f, size.height / 2),
            end = Offset(size.width, size.height / 2),
            strokeWidth = 1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())),
        )
    }
}

// ── V1 / V1b: the stream ───────────────────────────────────────────────────────────────────────────────

private data class StreamMetrics(
    val wide: Boolean,
    /** Where the cards start; on Medium the end side keeps a gutter for the rail. */
    val left: Dp,
    val top: Dp,
    val cardW: Dp,
    val cardH: Dp,
    /** Stream: the space between two cards. */
    val gap: Dp,
    /** Deck: how much lower each card behind sits. */
    val step: Dp,
    val spec: CardSpec,
)

private fun streamMetrics(width: Dp, stacked: Boolean): StreamMetrics {
    val wide = width >= 600.dp
    val cardW = if (wide) 600.dp else width - 40.dp
    val ratio = when {
        wide && stacked -> 0.63f
        wide -> 0.67f
        stacked -> 0.53f
        else -> 0.59f
    }
    val cardH = cardW / ratio
    val peek = if (wide) 30.dp else 22.dp
    return StreamMetrics(
        wide = wide,
        left = if (wide) (width - cardW - RailGutter) / 2 else (width - cardW) / 2,
        top = if (wide) 108.dp else 84.dp,
        cardW = cardW,
        cardH = cardH,
        gap = if (wide) 24.dp else 16.dp,
        step = cardH * DeckShrink + peek,
        spec = (if (wide) TabletCard else PhoneCard).let { if (stacked) it.copy(excerptLines = 4) else it },
    )
}

private val RailGutter = 72.dp

/** Deck: each card behind is this much smaller than the one in front. */
private const val DeckShrink = 0.05f

/**
 * V1 (and V1b with [stacked]): the cards at scroll [position] (0 = the first card in focus, 0.5 = halfway to the
 * second). The page's colour is the focused card's, lerped toward the next by the fraction scrolled.
 */
@Composable
internal fun CardStreamProto(deck: CardsDeck, position: Float = 0f, stacked: Boolean = false) {
    val dark = isSystemInDarkTheme()
    val memories = deck.memories
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val pageWidth = maxWidth
        val m = streamMetrics(pageWidth, stacked)
        val focus = floor(position).toInt().coerceIn(0, memories.lastIndex)
        val fraction = (position - focus).coerceIn(0f, 1f)
        val colorsOf = { i: Int -> cardColors(deck.art(memories[i.coerceIn(0, memories.lastIndex)]).palette, dark) }
        val now = lerpColors(colorsOf(focus), colorsOf(focus + 1), fraction)
        Box(Modifier.fillMaxSize().background(now.page)) {
            val last = min(memories.lastIndex, focus + if (stacked) 4 else 2)
            for (i in last downTo (focus - 1).coerceAtLeast(0)) {
                val d = i - position
                StreamCard(memories[i], deck, colorsOf(i), now.page, d, m, stacked, pageWidth)
            }
            // the bar: the page's own colour over the top, dissolving the card that leaves under it
            Box(
                Modifier
                    .zIndex(20f)
                    .fillMaxWidth()
                    .height(m.top + 8.dp)
                    .background(
                        Brush.verticalGradient(
                            0f to now.page,
                            0.72f to now.page,
                            1f to now.page.copy(alpha = 0f),
                        ),
                    ),
            )
            Box(Modifier.zIndex(21f)) {
                StreamBar(deck, memories[focus], now, m)
                if (m.wide) StreamRail(deck, position, now, m, pageWidth)
            }
        }
    }
}

@Composable
private fun StreamCard(
    memory: CardMemory,
    deck: CardsDeck,
    colors: CardColors,
    page: Color,
    d: Float,
    m: StreamMetrics,
    stacked: Boolean,
    width: Dp,
) {
    val ahead = d.coerceAtLeast(0f)
    val gone = (-d).coerceIn(0f, 1f)
    val y: Dp
    val scale: Float
    val shade: Float
    if (!stacked) {
        // a stream: cards a page apart; the next waits a little smaller and lifts to full size as it arrives
        y = m.top + (m.cardH + m.gap) * d
        scale = 1f - 0.06f * min(ahead, 1f) - 0.1f * gone
        shade = 0.22f * min(ahead, 1f)
    } else {
        // a deck: the next ones sit behind, each a step lower and smaller, and rise into place
        y = if (d >= 0f) m.top + m.step * min(ahead, 3.4f) else m.top + (m.cardH + m.gap) * d
        scale = 1f - DeckShrink * min(ahead, 3.4f)
        shade = 0.64f * min(ahead, 1f) + 0.06f * (min(ahead, 3.4f) - 1f).coerceAtLeast(0f)
    }
    // what recedes is veiled: in the page's colour, but in light a deck's cards keep their own hue, so the
    // edges behind read as a stack of albums rather than one pale block
    val veil = when {
        !stacked -> page
        isSystemInDarkTheme() -> lerp(page, colors.ink, 0.22f)
        else -> lerp(page, colors.ink, 0.55f)
    }
    Box(
        Modifier
            .zIndex(if (d < 0f) 10f + d else -d)
            .offset(x = m.left, y = y)
            .size(m.cardW, m.cardH)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                transformOrigin = if (d < 0f) TransformOrigin(0.5f, 1f) else TransformOrigin(0.5f, 0f)
                // the stream's leaving card fades as it goes; the deck's top card stays solid over the one rising
                alpha = if (stacked) 1f else 1f - 0.85f * gone
                if (stacked) rotationZ = -2.5f * gone
            },
    ) {
        MemoryPortraitCard(memory, deck, colors, m.spec, m.cardW, m.cardH)
        if (shade > 0f) {
            Box(
                Modifier
                    .size(m.cardW, m.cardH)
                    .clip(ContinuousRoundedCornerShape(m.spec.corner))
                    .background(veil.copy(alpha = shade.coerceAtMost(0.8f))),
            )
        }
    }
}

/** Back, the page's name, and the month the focused card is in. */
@Composable
private fun StreamBar(deck: CardsDeck, focused: CardMemory, colors: CardColors, m: StreamMetrics) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 24.dp, top = if (m.wide) 28.dp else 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DetailBackButtonFace(containerColor = colors.card, contentColor = colors.text)
        Spacer(Modifier.width(8.dp))
        Text(
            text = stringResource(R.string.memory_ledger_title),
            style = style(GoogleSansFlex, FontWeight.SemiBold, if (m.wide) 24f else 20f, 1.2f),
            color = colors.text,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = monthLabel(YearMonth.from(dateOf(focused.at, deck)), deck.today),
            style = style(GoogleSansFlex, FontWeight.SemiBold, if (m.wide) 16f else 14f, 1.2f, 0.2f),
            color = colors.ink,
        )
    }
}

/**
 * Medium only: a rail of the covers down the end side, the focused one large on its card colour, so the
 * stream shows where in it you are and the rail can be dragged to jump.
 */
@Composable
private fun StreamRail(deck: CardsDeck, position: Float, colors: CardColors, m: StreamMetrics, width: Dp) {
    val memories = deck.memories
    val end = m.left + m.cardW
    Column(
        Modifier
            .offset(x = end + (width - end) / 2 - 20.dp, y = m.top + 12.dp)
            .width(40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        memories.forEachIndexed { i, memory ->
            val near = (1f - abs(i - position)).coerceIn(0f, 1f)
            val size = 28.dp + 12.dp * near
            val bitmap = deck.art(memory).cover
            Box(
                Modifier
                    .size(size)
                    .clip(ContinuousRoundedCornerShape(8.dp + 2.dp * near))
                    .background(colors.rule)
                    .graphicsLayer { alpha = 0.45f + 0.55f * near },
            ) {
                if (bitmap != null) Image(bitmap, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
        }
    }
}

// ── V2: the staggered grid ─────────────────────────────────────────────────────────────────────────────

private val GridPhone = CardSpec(
    pad = 7.dp, corner = 24.dp, text = 6.dp,
    title = 17f, album = 12.5f, body = 14f, label = 12f, emblem = 50.dp, excerptLines = 6, titleLines = 3,
)
private val GridTablet = GridPhone.copy(title = 19f, album = 13.5f, body = 15f, label = 12.5f, emblem = 56.dp)

/** V2: the page's title, then by month a staggered grid of portrait cards whose height is what they hold. */
@Composable
internal fun CardGridProto(deck: CardsDeck) {
    val dark = isSystemInDarkTheme()
    val months = deck.memories.groupBy { YearMonth.from(dateOf(it.at, deck)) }
    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        val wide = maxWidth >= 600.dp
        val spec = if (wide) GridTablet else GridPhone
        val onSurface = MaterialTheme.colorScheme.onSurface
        LazyVerticalStaggeredGrid(
            columns = StaggeredGridCells.Fixed(if (wide) 3 else 2),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = 48.dp),
            verticalItemSpacing = 12.dp,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item(span = StaggeredGridItemSpan.FullLine) {
                Column(Modifier.padding(top = if (wide) 28.dp else 18.dp)) {
                    DetailBackButtonFace(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        contentColor = onSurface,
                    )
                    Text(
                        text = stringResource(R.string.memory_ledger_title),
                        style = style(GoogleSansFlex, FontWeight.Normal, if (wide) 40f else 34f, 1.2f),
                        color = onSurface,
                        modifier = Modifier.padding(start = 8.dp, top = 36.dp),
                    )
                }
            }
            months.forEach { (month, inMonth) ->
                item(span = StaggeredGridItemSpan.FullLine, key = "m-$month") {
                    Row(
                        Modifier.padding(start = 8.dp, top = 22.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = monthLabel(month, deck.today),
                            style = style(deck.serif, FontWeight.SemiBold, if (wide) 26f else 22f, 1.2f),
                            color = onSurface,
                        )
                        Text(
                            text = copy("${inMonth.size} 张", if (inMonth.size == 1) "1 album" else "${inMonth.size} albums"),
                            style = style(GoogleSansFlex, FontWeight.Medium, 13f, 1.3f),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 3.dp),
                        )
                    }
                }
                inMonth.forEach { memory ->
                    item(key = memory.key) {
                        GridCard(memory, deck, cardColors(deck.art(memory).palette, dark), spec)
                    }
                }
            }
        }
    }
}

@Composable
private fun GridCard(memory: CardMemory, deck: CardsDeck, colors: CardColors, spec: CardSpec) {
    val art = deck.art(memory)
    val shape: Shape = ContinuousRoundedCornerShape(spec.corner)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.card)
            .padding(spec.pad),
    ) {
        Box(Modifier.zIndex(1f)) {
            CardCover(
                memory, deck, art.cover, spec, colors,
                Modifier.fillMaxWidth().aspectRatio(1f).clip(ContinuousRoundedCornerShape(spec.corner - spec.pad)),
            )
            if (memory.scoreKind != GrooveKind.Unrated) {
                GrooveEmblem(
                    model = GrooveModel(memory.scoreKind, memory.score?.toDouble(), memory.trackRated, art.palette),
                    size = spec.emblem,
                    surface = GrooveSurface.Cover,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .offset(x = (-8).dp, y = spec.emblem * 0.4f),
                )
            }
        }
        Column(Modifier.padding(horizontal = spec.text).padding(top = 12.dp, bottom = 8.dp)) {
            Text(
                text = dayLabel(dateOf(memory.at, deck), deck.today),
                style = style(GoogleSansFlex, FontWeight.SemiBold, spec.label, 1.3f, 0.2f),
                color = colors.ink,
                maxLines = 1,
            )
            Spacer(Modifier.height(6.dp))
            CardTitle(memory, deck, colors, spec.title, spec.titleLines)
            Spacer(Modifier.height(4.dp))
            AlbumLine(memory, colors, spec.album, maxLines = 2)
            memory.excerpt?.let {
                Spacer(Modifier.height(14.dp))
                Excerpt(it, colors, deck, spec.body, spec.label, spec.excerptLines)
            }
            if (memory.excerpt == null && memory.songs.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Receipt(memory.songs, colors, spec.body, max = 2)
            }
        }
    }
}
