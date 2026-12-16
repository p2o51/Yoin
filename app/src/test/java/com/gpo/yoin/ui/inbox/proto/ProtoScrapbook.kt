package com.gpo.yoin.ui.inbox.proto

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.dashedOutline
import com.gpo.yoin.ui.experience.LayoutMode
import com.gpo.yoin.ui.experience.LocalYoinWindowInfo
import com.gpo.yoin.ui.library.floatingBottomGroupContentPadding
import com.gpo.yoin.ui.theme.YoinContainerShapes
import kotlin.math.max
import kotlin.math.roundToInt

/*
 * Variant B, the scrapbook: each day is a loose collage. Things overlap a little, are taped down, and a song found
 * in a screenshot is stuck onto that screenshot's corner like a sticker. The way in is a drop area at the top of
 * today's page.
 */

/** Where a piece goes in its day's collage: [x] and [w] as parts of the width, [dy] after what's above it. */
private data class Piece(val item: ProtoItem, val x: Float, val w: Float, val tilt: Float, val dy: Int = 0, val tape: Boolean = false)

private fun days(wide: Boolean): List<Pair<String, List<Piece>>> = with(ProtoContent) {
    if (!wide) {
        listOf(
            "今天" to listOf(
                Piece(weibo, 0f, 0.58f, -2f, dy = 10, tape = true),
                Piece(song, 0.53f, 0.45f, 4f, dy = 0),
                Piece(link, 0.57f, 0.43f, 2f, dy = 2),
                Piece(photo, 0f, 0.54f, 1.5f, dy = -14, tape = true),
            ),
            "昨天" to listOf(
                Piece(note, 0.02f, 0.5f, -3f, dy = 14, tape = true),
                Piece(xhs, 0.5f, 0.48f, 2f, tape = true),
                Piece(audio, 0f, 0.54f, 1.5f, dy = -6),
            ),
            "12 月 14 日" to listOf(
                Piece(note2, 0f, 0.58f, -1.5f, dy = 6, tape = true),
                Piece(song2, 0.56f, 0.42f, 4f, dy = 20),
            ),
        )
    } else {
        listOf(
            "今天" to listOf(
                Piece(weibo, 0f, 0.36f, -2f, dy = 10, tape = true),
                Piece(song, 0.33f, 0.22f, 4f, dy = 0),
                Piece(photo, 0.6f, 0.3f, 2.5f, dy = 16, tape = true),
                Piece(link, 0.34f, 0.27f, 1f, dy = -10),
            ),
            "昨天" to listOf(
                Piece(note, 0.01f, 0.3f, -3f, dy = 14, tape = true),
                Piece(xhs, 0.33f, 0.3f, 2f, tape = true),
                Piece(audio, 0.66f, 0.32f, 1.5f, dy = 30),
            ),
            "12 月 14 日" to listOf(
                Piece(note2, 0.02f, 0.36f, -1.5f, dy = 6, tape = true),
                Piece(song2, 0.42f, 0.22f, 4f, dy = 20),
            ),
        )
    }
}

@Composable
internal fun ScrapbookPane(modifier: Modifier = Modifier) {
    val wide = LocalYoinWindowInfo.current.layoutMode != LayoutMode.Compact
    val bottom = floatingBottomGroupContentPadding()
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottom + 24.dp),
    ) {
        item(key = "drop") { DropArea(wide) }
        days(wide).forEach { (day, pieces) ->
            item(key = "h-$day") {
                Row(Modifier.padding(top = 26.dp, bottom = 10.dp), verticalAlignment = Alignment.Bottom) {
                    Text(day, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurface)
                    Spacer(Modifier.width(10.dp))
                    Text("${pieces.size} 样", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 3.dp))
                }
            }
            item(key = "c-$day") { Collage(pieces) }
        }
    }
}

/** Anything can go in: the drop area names the kinds once, then gets out of the way. */
@Composable
private fun DropArea(wide: Boolean) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .dashedOutline(YoinContainerShapes.Panel, color = { scheme.outline }, width = 1.5.dp, dash = 8.dp, gap = 6.dp)
            .padding(horizontal = 18.dp, vertical = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("什么都可以丢进来", style = MaterialTheme.typography.titleMedium, color = scheme.onSurface)
                Text(
                    "截图、照片、文字、链接、录音。截图里的歌名会自动认出来。",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            SmallPill(YoinSymbols.Copy, "粘贴", container = scheme.primary, content = scheme.onPrimary)
            SmallPill(YoinSymbols.Image, "选图片")
            SmallPill(YoinSymbols.Mic, "听歌识曲")
            if (wide) SmallPill(YoinSymbols.Qr, "扫条码")
            if (wide) SmallPill(YoinSymbols.Link, "粘贴链接")
        }
    }
}

/** Skyline packing: each piece sits just under whatever it overlaps by more than a quarter of its width, then moves by its dy. */
@Composable
private fun Collage(pieces: List<Piece>) {
    Layout(
        content = { pieces.forEach { ScrapPiece(it) } },
        modifier = Modifier.fillMaxWidth(),
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val placed = mutableListOf<Triple<Int, Int, IntArray>>()
        val positions = measurables.mapIndexed { i, m ->
            val piece = pieces[i]
            val w = (width * piece.w).roundToInt()
            val p = m.measure(Constraints.fixedWidth(w))
            val x = (width * piece.x).roundToInt()
            // Only a real overlap pushes a piece down; a corner over the next piece is the collage.
            val floor = placed.filter { (px, pw, _) -> minOf(px + pw, x + w) - maxOf(px, x) > w / 4 }.maxOfOrNull { it.third[0] } ?: 0
            val y = max(0, floor + piece.dy.dp.roundToPx())
            placed += Triple(x, w, intArrayOf(y + p.height))
            Triple(p, x, y)
        }
        val height = positions.maxOf { it.third + it.first.height } + 12.dp.roundToPx()
        layout(width, height) { positions.forEach { (p, x, y) -> p.place(x, y) } }
    }
}

@Composable
private fun ScrapPiece(piece: Piece) {
    val scheme = MaterialTheme.colorScheme
    val tapes = listOf(scheme.tertiaryContainer, scheme.primaryContainer, scheme.secondaryContainer)
    val tape = tapes[(piece.item.id.hashCode() and 0x7fffffff) % tapes.size]
    Box(Modifier.padding(6.dp).graphicsLayer { rotationZ = piece.tilt }) {
        when (val item = piece.item) {
            is ProtoItem.Shot -> Column(Modifier.protoPress().background(scheme.surfaceContainerLowest, RoundedCornerShape(4.dp)).padding(7.dp)) {
                ScaledShot(item.shot, highlight = ocrHighlight(), cropAspect = 1.25f, modifier = Modifier.fillMaxWidth())
                VGap(8.dp)
                ChipFlow(item.chips, max = 3)
                VGap(6.dp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SourceLine(YoinSymbols.Smartphone, item.source, item.time, Modifier.weight(1f))
                    LensPill(full = false)
                }
            }
            is ProtoItem.Photo -> Column(Modifier.protoPress().background(scheme.surfaceContainerLowest, RoundedCornerShape(4.dp)).padding(7.dp)) {
                Box {
                    RecordPhoto(item.seed, Modifier.fillMaxWidth().aspectRatio(0.9f))
                    LensPill(full = true, onImage = true, modifier = Modifier.align(Alignment.BottomStart).padding(8.dp))
                }
                VGap(6.dp)
                Text("没认出文字，交给 Lens 看看", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
            }
            is ProtoItem.Link -> Column(Modifier.protoPress().clip(RoundedCornerShape(14.dp)).background(scheme.surfaceContainerHigh).padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LinkFavicon(item.domain)
                    Spacer(Modifier.width(8.dp))
                    Text(item.domain, style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Text(item.time, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                }
                VGap(8.dp)
                Text(item.title, style = MaterialTheme.typography.titleSmall, color = scheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                VGap(8.dp)
                ChipFlow(item.chips, max = 2)
            }
            is ProtoItem.Note -> Column(Modifier.protoPress().background(scheme.tertiaryContainer, RoundedCornerShape(2.dp)).padding(start = 14.dp, end = 14.dp, top = 18.dp, bottom = 12.dp)) {
                Text(item.body, style = MaterialTheme.typography.bodyLarge, color = scheme.onTertiaryContainer)
                VGap(10.dp)
                ChipFlow(item.chips, max = 2)
                VGap(8.dp)
                SourceLine(YoinSymbols.Note, "粘贴的文字", item.time, color = scheme.onTertiaryContainer.copy(alpha = 0.75f))
            }
            is ProtoItem.Audio -> Column(Modifier.protoPress().clip(RoundedCornerShape(18.dp)).background(scheme.secondaryContainer).padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RoundIcon(YoinSymbols.PlayFilled, size = 34.dp, container = scheme.secondary, content = scheme.onSecondary)
                    Spacer(Modifier.width(10.dp))
                    Waveform(5, scheme.onSecondaryContainer.copy(alpha = 0.55f), Modifier.weight(1f).height(26.dp), bars = 24)
                }
                VGap(8.dp)
                Text(item.name, style = MaterialTheme.typography.titleSmall, color = scheme.onSecondaryContainer, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${item.length}  来自${item.source}", style = MaterialTheme.typography.labelSmall, color = scheme.onSecondaryContainer.copy(alpha = 0.7f))
                VGap(8.dp)
                SmallPill(YoinSymbols.Mic, "听歌识曲", container = scheme.surface.copy(alpha = 0.6f))
            }
            is ProtoItem.Song -> Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth().protoPress()) {
                // A sticker: the cover in its own shape, no card behind it.
                SongCover(item, Modifier.fillMaxWidth(0.86f).aspectRatio(1f))
                VGap(6.dp)
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(scheme.surfaceContainerHighest).padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Text(item.title, style = MaterialTheme.typography.titleSmall, color = scheme.onSurface, maxLines = 1)
                    Text(item.artist, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant, maxLines = 1)
                    VGap(6.dp)
                    SmallPill(YoinSymbols.LibraryAdd, "加入资料库", container = scheme.primaryContainer, content = scheme.onPrimaryContainer)
                }
                VGap(4.dp)
                Text(item.from, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
            }
        }
        if (piece.tape) {
            Tape(tape, Modifier.align(Alignment.TopCenter).offset(y = (-10).dp).graphicsLayer { rotationZ = -piece.tilt * 2f - 4f })
        }
    }
}
