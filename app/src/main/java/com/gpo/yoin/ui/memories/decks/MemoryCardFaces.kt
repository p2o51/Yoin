package com.gpo.yoin.ui.memories.decks

import android.text.format.DateFormat
import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.gpo.yoin.R
import com.gpo.yoin.shared.notes.NoteMarkup
import com.gpo.yoin.ui.component.NoteMarkupBody
import com.gpo.yoin.ui.component.ratingLabel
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
import java.time.format.DateTimeFormatter
import java.util.Locale

/*
 * YOI-96: the faces of a memory card. The portrait card (the deck's face, and the stream's on Compact) has the
 * cover to its edges on top and the words under it; on Medium and up the stream's card lies on its side, the
 * cover a square on the start side. Every colour is lerped from the album's palette ([cardColors]).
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

/** How far the open deck's stage leans toward the deck's colour: an album page's own wash (ExpressivePageBackground). */
internal const val StageTint = 0.18f

/**
 * The open deck's colours: its top card's, on a stage that is the app's own surface leaning [StageTint] toward the
 * album, as an album page's wash does (owner 2026-12-19: the flat cover-grey page was not Yoin's, and a card the same
 * grey sank into it). Light, the stage is the surface container and the cards are lighter than it; dark, it is the
 * surface and the cards are lifted off it.
 */
internal fun stageColors(p: MemoryPalette, dark: Boolean, scheme: ColorScheme): CardColors =
    cardColors(p, dark).copy(page = lerp(if (dark) scheme.surface else scheme.surfaceContainer, p.base, StageTint))

/**
 * A card's colours in the open deck's stream. A single wears its album's page colour, which on the stage could be
 * the stage's own: there it takes the card colour (its rule still marks it a single).
 */
internal fun streamColors(memory: MemoryCard, colors: CardColors): CardColors =
    if (memory.isSingle) colors.copy(page = colors.card) else colors

// ── copy ───────────────────────────────────────────────────────────────────────────────────────────────

internal fun dateOf(at: Long, deck: MemoryCardSet): LocalDate = Instant.ofEpochMilli(at).atZone(deck.zone).toLocalDate()

internal fun dayLabel(date: LocalDate, today: LocalDate): String {
    val locale = Locale.getDefault()
    val skeleton = if (date.year == today.year) "MMMd" else "yMMMd"
    return DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale).format(date)
}

/** "A year ago today" when the memory was kept on this day in an earlier year. */
@Composable
private fun anniversary(memory: MemoryCard, deck: MemoryCardSet): String? {
    val date = dateOf(memory.at, deck)
    val years = deck.today.year - date.year
    if (years < 1 || date.monthValue != deck.today.monthValue || date.dayOfMonth != deck.today.dayOfMonth) return null
    return pluralStringResource(R.plurals.memory_decks_years_ago_today, years, years)
}

/** What a card says to an accessibility service: its title, album, artist, day, score and quote, in one line. */
@Composable
internal fun cardDescription(memory: MemoryCard, deck: MemoryCardSet): String {
    val day = dayLabel(dateOf(memory.at, deck), deck.today)
    val score = memory.score?.let(::ratingLabel)?.let { label ->
        if (memory.scoreKind == GrooveKind.Average) {
            stringResource(R.string.memory_decks_average_description, label)
        } else {
            stringResource(R.string.memory_decks_score_description, label)
        }
    }
    return listOfNotNull(
        memory.headline,
        memory.album.name.takeIf { it != memory.headline },
        memory.album.artist.takeIf(String::isNotBlank),
        day,
        score,
        memory.excerpt?.text?.let { NoteMarkup.plainText(it, " ") },
    ).joinToString(", ")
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
    memory: MemoryCard,
    deck: MemoryCardSet,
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
            CardCover(memory, deck, art, spec, colors, Modifier.weight(1f).fillMaxWidth())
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
    memory: MemoryCard,
    deck: MemoryCardSet,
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
        CardCover(memory, deck, art, spec, colors, Modifier.size(height))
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
    memory: MemoryCard,
    deck: MemoryCardSet,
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
    memory: MemoryCard,
    deck: MemoryCardSet,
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
private fun TitleRow(memory: MemoryCard, deck: MemoryCardSet, colors: CardColors, spec: CardSpec) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { CardTitle(memory, colors, spec.title, spec.titleLines) }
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
private fun ScoreBadge(memory: MemoryCard, deck: MemoryCardSet, colors: CardColors, spec: CardSpec) {
    val art = deck.art(memory)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        GrooveEmblem(
            model = GrooveModel(memory.scoreKind, memory.score?.toDouble(), memory.trackRated, art.palette),
            size = spec.emblem,
            surface = GrooveSurface.Bar,
        )
        if (memory.scoreKind == GrooveKind.Average) {
            Text(
                text = stringResource(R.string.memory_decks_average),
                style = style(GoogleSansFlex, FontWeight.SemiBold, spec.label - 1.5f, 1.1f, 0.4f),
                color = colors.ink,
                modifier = Modifier.padding(top = 3.dp),
            )
        }
    }
}

/**
 * The covers the page has drawn, by url. A card in flight is drawn anew, at another size, and its cover is decoded
 * again: until then it wears the one it had. Limited by size ([HeldCoversKb]), not by number: a cover read at the
 * stream's size weighs many of the list's.
 */
internal val LocalCardCovers = staticCompositionLocalOf<LruCache<String, Painter>?> { null }

/** A screen of decks and the open one's neighbours, with room to spare. */
internal const val HeldCoversKb = 24 * 1024

internal fun heldCovers(): LruCache<String, Painter> = object : LruCache<String, Painter>(HeldCoversKb) {
    override fun sizeOf(key: String, value: Painter): Int {
        val size = value.intrinsicSize
        return if (size.isSpecified) (size.width * size.height * BytesPerPixel / 1024f).toInt().coerceAtLeast(1) else 1
    }
}

private const val BytesPerPixel = 4

/** The cover, to the edges of where it sits, and on it, when it is one, the anniversary as a small stamp. */
@Composable
private fun CardCover(
    memory: MemoryCard,
    deck: MemoryCardSet,
    art: CardArt,
    spec: CardSpec,
    colors: CardColors,
    modifier: Modifier,
) {
    Box(modifier.clipToBounds()) {
        Box(Modifier.fillMaxSize().background(colors.rule))
        val bitmap = art.cover
        if (bitmap != null) {
            Image(bitmap, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else if (art.url != null) {
            val held = LocalCardCovers.current
            AsyncImage(
                model = art.url,
                contentDescription = null,
                placeholder = held?.get(art.url),
                onSuccess = { held?.put(art.url, it.painter) },
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        (anniversary(memory, deck) ?: if (memory.isSingle) stringResource(R.string.memory_decks_single) else null)?.let { label ->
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
private fun CardTitle(memory: MemoryCard, colors: CardColors, size: Float, maxLines: Int) {
    Text(
        text = memory.headline,
        // every title in the sans, written or not (owner 2026-12-18: the serif is for the listener's words only);
        // balanced lines (no lone last character: 小城女孩的 / 笨拙勇气, not 小城女孩的笨拙勇 / 气)
        style = style(GoogleSansFlex, FontWeight.SemiBold, size, 1.22f, -0.2f).copy(lineBreak = LineBreak.Heading),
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
private fun AlbumLine(memory: MemoryCard, colors: CardColors, size: Float, maxLines: Int, dropArtist: Boolean = false) {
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
private fun ColumnScope.CardFoot(memory: MemoryCard, colors: CardColors, deck: MemoryCardSet, spec: CardSpec) {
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
    deck: MemoryCardSet,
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
        // the stored note drawn as the other note surfaces draw it: an @mention is its pill, never its raw link.
        // Not interactive: a tap on the card opens the card.
        NoteMarkupBody(
            text = excerpt.text,
            style = style(deck.serif, FontWeight.Normal, body, 1.62f),
            color = { colors.body },
            mentionColor = colors.ink,
            maxLines = lines,
            overflow = TextOverflow.Clip,
            interactive = false,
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
