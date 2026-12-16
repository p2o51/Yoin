package com.gpo.yoin.ui.inbox.proto

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.elasticPress
import com.gpo.yoin.ui.component.noRippleClickable
import com.gpo.yoin.ui.home.WidgetBackdropArtwork
import com.gpo.yoin.ui.home.WidgetShapeKind
import kotlin.math.roundToInt

/** Cover art for the prototype: fake gradient covers written to the cache by the render test. */
internal object ProtoCovers {
    var cover: (String, Int) -> String = { _, _ -> "" }
}

/** Yoin's press: no ripple, no shadow, a slight shrink (elasticPress). */
@Composable
internal fun Modifier.protoPress(pressedScale: Float = 0.97f): Modifier {
    val source = remember { MutableInteractionSource() }
    return this.elasticPress(source, pressedScale).noRippleClickable(source) {}
}

internal fun ChipKind.icon(): ImageVector = when (this) {
    ChipKind.Song -> YoinSymbols.MusicNote
    ChipKind.Artist -> YoinSymbols.Artist
    ChipKind.Album -> YoinSymbols.Album
}

/** A magic-search chip: a name read off the screenshot or the text. Tap = search it in Yoin. */
@Composable
internal fun MagicChip(chip: ProtoChip, modifier: Modifier = Modifier, onImage: Boolean = false) {
    val container = if (onImage) Color.White.copy(alpha = 0.92f) else MaterialTheme.colorScheme.secondaryContainer
    val content = if (onImage) Color(0xFF1B1B1F) else MaterialTheme.colorScheme.onSecondaryContainer
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .protoPress(0.94f)
            .clip(CircleShape)
            .background(container)
            .padding(start = 8.dp, end = 10.dp, top = 5.dp, bottom = 5.dp),
    ) {
        Icon(chip.kind.icon(), contentDescription = null, tint = content.copy(alpha = 0.8f), modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(4.dp))
        Text(chip.label, style = MaterialTheme.typography.labelMedium, color = content, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The chips under a card, [max] of them and then "+n". The sparkle says they were read automatically. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChipFlow(chips: List<ProtoChip>, modifier: Modifier = Modifier, max: Int = 3, onImage: Boolean = false, sparkle: Boolean = true) {
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        if (sparkle) {
            Icon(
                YoinSymbols.Sparkle,
                contentDescription = null,
                tint = if (onImage) Color.White else MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp),
            )
        }
        chips.take(max).forEach { MagicChip(it, onImage = onImage) }
        if (chips.size > max) {
            val more = chips.size - max
            Text(
                "+$more",
                style = MaterialTheme.typography.labelMedium,
                color = if (onImage) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }
}

/** 用 Google Lens 看: hands the image to the Lens app. [full] spells it out; else the short "Lens". */
@Composable
internal fun LensPill(modifier: Modifier = Modifier, full: Boolean = true, onImage: Boolean = false, big: Boolean = false) {
    val container = if (onImage) Color.Black.copy(alpha = 0.58f) else MaterialTheme.colorScheme.primaryContainer
    val content = if (onImage) Color.White else MaterialTheme.colorScheme.onPrimaryContainer
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .protoPress(0.94f)
            .clip(CircleShape)
            .background(container)
            .padding(
                start = if (big) 16.dp else 10.dp,
                end = if (big) 20.dp else 12.dp,
                top = if (big) 12.dp else 6.dp,
                bottom = if (big) 12.dp else 6.dp,
            ),
    ) {
        Icon(YoinSymbols.Camera, contentDescription = null, tint = content, modifier = Modifier.size(if (big) 20.dp else 16.dp))
        Spacer(Modifier.width(6.dp))
        Text(
            if (full) "用 Google Lens 看" else "Lens",
            style = if (big) MaterialTheme.typography.labelLarge else MaterialTheme.typography.labelMedium,
            color = content,
            maxLines = 1,
        )
    }
}

/** A plain action pill for the detail page's row. */
@Composable
internal fun ActionPill(icon: ImageVector, label: String, modifier: Modifier = Modifier, strong: Boolean = false) {
    val container = if (strong) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest
    val content = if (strong) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .protoPress(0.95f)
            .clip(CircleShape)
            .background(container)
            .padding(start = 16.dp, end = 20.dp, top = 12.dp, bottom = 12.dp),
    ) {
        Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, color = content, maxLines = 1)
    }
}

/** The tiny line under a thing: how it came in, and when. */
@Composable
internal fun SourceLine(icon: ImageVector, text: String, time: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(13.dp))
        Spacer(Modifier.width(4.dp))
        Text(text, style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        Spacer(Modifier.width(8.dp))
        Text(time, style = MaterialTheme.typography.labelSmall, color = color.copy(alpha = 0.72f), maxLines = 1)
    }
}

/** A song cover in Yoin's own backdrop shape (a song's circle behind its square). */
@Composable
internal fun SongCover(item: ProtoItem.Song, modifier: Modifier = Modifier) {
    WidgetBackdropArtwork(
        model = ProtoCovers.cover("proto-${item.id}", item.seed),
        kind = WidgetShapeKind.Song,
        contentDescription = item.title,
        extractBackdropColors = true,
        requestSizePx = 256,
        pressMorph = false,
        modifier = modifier,
    )
}

/** An audio file's waveform: fixed bars from [seed]. */
@Composable
internal fun Waveform(seed: Int, color: Color, modifier: Modifier = Modifier, bars: Int = 36) {
    val heights = remember(seed, bars) {
        var x = seed * 7919 + 13
        List(bars) {
            x = (x * 1103515245 + 12345) and 0x7fffffff
            val base = 0.25f + (x % 1000) / 1000f * 0.75f
            val env = 0.55f + 0.45f * kotlin.math.sin(it / bars.toFloat() * 3.14f)
            (base * env).coerceIn(0.12f, 1f)
        }
    }
    Canvas(modifier) {
        val step = size.width / bars
        val w = step * 0.55f
        heights.forEachIndexed { i, h ->
            val bh = size.height * h
            drawRoundRect(
                color = color,
                topLeft = Offset(i * step + (step - w) / 2f, (size.height - bh) / 2f),
                size = Size(w, bh),
                cornerRadius = CornerRadius(w / 2f),
            )
        }
    }
}

/**
 * A screenshot drawn at a phone's width ([designWidth]) and scaled down to the width it is given, cropped to
 * [cropAspect] (height / width) when set. The screenshot is a picture: its colours don't follow the theme.
 */
@Composable
internal fun ScaledShot(
    kind: ShotKind,
    modifier: Modifier = Modifier,
    highlight: Color? = null,
    cropAspect: Float? = null,
    designWidth: Dp = 360.dp,
) {
    Layout(
        content = {
            when (kind) {
                ShotKind.Weibo -> WeiboShot(highlight)
                ShotKind.Xhs -> XhsShot(highlight)
            }
        },
        modifier = modifier.clipToBounds(),
    ) { measurables, constraints ->
        val designPx = designWidth.roundToPx()
        val placeable = measurables.first().measure(Constraints.fixedWidth(designPx))
        val width = constraints.maxWidth
        val scale = width / designPx.toFloat()
        val full = (placeable.height * scale).roundToInt()
        val height = cropAspect?.let { (width * it).roundToInt().coerceAtMost(full) } ?: full
        layout(width, height) {
            placeable.placeWithLayer(0, 0) {
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(0f, 0f)
            }
        }
    }
}

/**
 * A photo of a record sleeve on a wooden table, the vinyl peeking out: art and no words, so text recognition
 * finds nothing and Google Lens is the way to name it.
 */
@Composable
internal fun RecordPhoto(seed: Int, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        drawRect(Brush.linearGradient(listOf(Color(0xFF8A5A3B), Color(0xFF5E3A24), Color(0xFF7B4E31))))
        // Wood grain.
        for (i in 0 until 14) {
            val y = size.height * (i / 14f) + (i % 3) * 3f
            drawLine(Color(0x22000000), Offset(0f, y), Offset(size.width, y + size.height * 0.04f), strokeWidth = 2f)
        }
        val s = size.minDimension * 0.62f
        val cx = size.width * 0.46f
        val cy = size.height * 0.52f
        rotate(-8f, Offset(cx, cy)) {
            // The vinyl, half out of the sleeve.
            drawCircle(Color(0xFF151515), radius = s * 0.47f, center = Offset(cx + s * 0.36f, cy))
            for (r in 1..6) {
                drawCircle(Color(0x33FFFFFF), radius = s * (0.18f + r * 0.045f), center = Offset(cx + s * 0.36f, cy), style = Stroke(1f))
            }
            drawCircle(Color(0xFFE2B33C), radius = s * 0.1f, center = Offset(cx + s * 0.36f, cy))
            // The sleeve: sky, sun, sea. No words.
            val tl = Offset(cx - s / 2f, cy - s / 2f)
            val hue = (seed * 37f) % 360f
            val sky = Color.hsv(hue, 0.35f, 0.95f)
            val sea = Color.hsv((hue + 30f) % 360f, 0.6f, 0.55f)
            drawRect(Brush.verticalGradient(listOf(sky, Color(0xFFF6E7C8)), startY = tl.y, endY = tl.y + s * 0.62f), topLeft = tl, size = Size(s, s * 0.62f))
            drawRect(sea, topLeft = Offset(tl.x, tl.y + s * 0.62f), size = Size(s, s * 0.38f))
            drawCircle(Color(0xFFF2724B), radius = s * 0.16f, center = Offset(tl.x + s * 0.62f, tl.y + s * 0.5f))
            for (k in 0 until 4) {
                val y = tl.y + s * (0.7f + k * 0.07f)
                drawLine(Color(0x66FFFFFF), Offset(tl.x + s * 0.12f, y), Offset(tl.x + s * (0.8f - k * 0.1f), y), strokeWidth = 3f)
            }
        }
        // Window light.
        drawRect(Brush.radialGradient(listOf(Color(0x33FFF3D6), Color.Transparent), center = Offset(size.width * 0.2f, size.height * 0.1f), radius = size.maxDimension * 0.8f))
    }
}

/** A thin "tape" strip for the scrapbook. */
@Composable
internal fun Tape(color: Color, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(width = 56.dp, height = 18.dp)
            .background(color.copy(alpha = 0.72f), RoundedCornerShape(2.dp)),
    )
}

/** A small section label used by the scrapbook and the detail page. */
@Composable
internal fun ProtoLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}

/** The leading glyph for each kind of thing. */
internal fun ProtoItem.glyph(): ImageVector = when (this) {
    is ProtoItem.Shot -> YoinSymbols.Smartphone
    is ProtoItem.Photo -> YoinSymbols.Image
    is ProtoItem.Link -> YoinSymbols.Link
    is ProtoItem.Note -> YoinSymbols.Note
    is ProtoItem.Audio -> YoinSymbols.Waves
    is ProtoItem.Song -> YoinSymbols.MusicNote
}

@Composable
internal fun LinkFavicon(domain: String, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(28.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xFF00A1D6)),
        contentAlignment = Alignment.Center,
    ) {
        Text(domain.take(1).uppercase(), style = MaterialTheme.typography.labelLarge, color = Color.White)
    }
}

/** A gap of [h]. */
@Composable
internal fun VGap(h: Dp) = Spacer(Modifier.height(h))

@Composable
internal fun FullWidthColumn(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(modifier.fillMaxWidth()) { content() }
}

/** A round tonal icon button without a ripple: the press shrinks it. */
@Composable
internal fun RoundIcon(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    container: Color = MaterialTheme.colorScheme.secondaryContainer,
    content: Color = MaterialTheme.colorScheme.onSecondaryContainer,
) {
    Box(
        modifier.protoPress(0.9f).size(size).clip(CircleShape).background(container),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(size * 0.5f))
    }
}

/** A small pill with an icon and a label, the cards' secondary action ("听歌识曲"). */
@Composable
internal fun SmallPill(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    container: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    content: Color = MaterialTheme.colorScheme.onSurface,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.protoPress(0.94f).clip(CircleShape).background(container).padding(start = 10.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
    ) {
        Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = content, maxLines = 1)
    }
}
