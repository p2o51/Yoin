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
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.YoinExtendedFloatingActionButton
import com.gpo.yoin.ui.component.YoinFilledTonalButton
import com.gpo.yoin.ui.experience.LayoutMode
import com.gpo.yoin.ui.experience.LocalYoinWindowInfo
import com.gpo.yoin.ui.library.floatingBottomGroupContentPadding

/*
 * Variant A, the pinboard: a masonry wall of mixed things, each pinned at a slight angle. Screenshots and photos
 * are prints, pasted text is a sticky note, a found song is a cover pinned up. No shadows: a pin and the tilt
 * carry the "stuck on a wall" feel.
 */

private val Tilts = listOf(-1.6f, 1.2f, 0.8f, -1.1f, 1.8f, -0.7f, 1.4f, -1.9f, 0.9f)

@Composable
internal fun PinboardPane(modifier: Modifier = Modifier) {
    val wide = LocalYoinWindowInfo.current.layoutMode != LayoutMode.Compact
    val bottom = floatingBottomGroupContentPadding()
    Box(modifier) {
        LazyVerticalStaggeredGrid(
            columns = if (wide) StaggeredGridCells.Adaptive(220.dp) else StaggeredGridCells.Fixed(2),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = bottom + 88.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalItemSpacing = 18.dp,
            modifier = Modifier.fillMaxSize(),
        ) {
            itemsIndexed(ProtoContent.wall, key = { _, it -> it.id }) { i, item -> PinItem(item, Tilts[i % Tilts.size], i) }
        }
        // The way in: paste what's on the clipboard in one tap, or "添加" for everything else.
        Row(
            Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = bottom),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            YoinFilledTonalButton(onClick = {}, contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp)) {
                Icon(YoinSymbols.Copy, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("粘贴")
            }
            YoinExtendedFloatingActionButton(
                text = { Text("添加") },
                icon = { Icon(YoinSymbols.Add, contentDescription = null) },
                onClick = {},
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
    }
}

@Composable
private fun PinCard(
    tilt: Float,
    color: Color,
    shape: Shape,
    pin: Color,
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(12.dp),
    content: @Composable () -> Unit,
) {
    Box(modifier.fillMaxWidth().padding(top = 6.dp).graphicsLayer { rotationZ = tilt }) {
        Column(Modifier.fillMaxWidth().protoPress().clip(shape).background(color).padding(padding)) { content() }
        Box(
            Modifier.align(Alignment.TopCenter).offset(y = (-6).dp).size(14.dp).clip(CircleShape).background(pin),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(5.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.55f)))
        }
    }
}

@Composable
private fun PinItem(item: ProtoItem, tilt: Float, index: Int) {
    val scheme = MaterialTheme.colorScheme
    val pins = listOf(scheme.primary, scheme.tertiary, scheme.secondary)
    val pin = pins[index % pins.size]
    when (item) {
        is ProtoItem.Shot -> PinCard(tilt, scheme.surfaceContainerHighest, RoundedCornerShape(6.dp), pin, padding = PaddingValues(8.dp)) {
            Box {
                ScaledShot(item.shot, highlight = ocrHighlight(), cropAspect = 1.2f, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(3.dp)))
                LensPill(full = false, onImage = true, modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp))
            }
            VGap(8.dp)
            ChipFlow(item.chips, max = 2)
            VGap(8.dp)
            SourceLine(YoinSymbols.Smartphone, item.source, item.time)
        }
        is ProtoItem.Photo -> PinCard(tilt, scheme.surfaceContainerHighest, RoundedCornerShape(6.dp), pin, padding = PaddingValues(8.dp)) {
            RecordPhoto(item.seed, Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(3.dp)))
            VGap(8.dp)
            Text("照片里没认出文字", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            VGap(8.dp)
            LensPill(full = true)
            VGap(8.dp)
            SourceLine(YoinSymbols.Image, "相册", item.time)
        }
        is ProtoItem.Link -> PinCard(tilt, scheme.surfaceContainerHigh, RoundedCornerShape(16.dp), pin, padding = PaddingValues(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LinkFavicon(item.domain)
                Spacer(Modifier.width(8.dp))
                Text(item.domain, style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
            }
            VGap(8.dp)
            Text(item.title, style = MaterialTheme.typography.titleSmall, color = scheme.onSurface, maxLines = 3, overflow = TextOverflow.Ellipsis)
            VGap(10.dp)
            ChipFlow(item.chips, max = 2)
            VGap(8.dp)
            SourceLine(YoinSymbols.Link, "链接", item.time)
        }
        is ProtoItem.Note -> PinCard(tilt, scheme.tertiaryContainer, RoundedCornerShape(4.dp), pin, padding = PaddingValues(14.dp)) {
            Text(item.body, style = MaterialTheme.typography.bodyMedium, color = scheme.onTertiaryContainer)
            VGap(10.dp)
            ChipFlow(item.chips, max = 2)
            VGap(8.dp)
            SourceLine(YoinSymbols.Note, "粘贴的文字", item.time, color = scheme.onTertiaryContainer.copy(alpha = 0.75f))
        }
        is ProtoItem.Audio -> PinCard(tilt, scheme.secondaryContainer, RoundedCornerShape(20.dp), pin, padding = PaddingValues(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RoundIcon(YoinSymbols.PlayFilled, size = 36.dp, container = scheme.secondary, content = scheme.onSecondary)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(item.name, style = MaterialTheme.typography.titleSmall, color = scheme.onSecondaryContainer, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(item.length, style = MaterialTheme.typography.labelSmall, color = scheme.onSecondaryContainer.copy(alpha = 0.7f))
                }
            }
            VGap(10.dp)
            Waveform(3, scheme.onSecondaryContainer.copy(alpha = 0.55f), Modifier.fillMaxWidth().height(28.dp))
            VGap(10.dp)
            SmallPill(YoinSymbols.Mic, "听歌识曲", container = scheme.surface.copy(alpha = 0.6f))
        }
        is ProtoItem.Song -> PinCard(tilt, scheme.surfaceContainerLow, RoundedCornerShape(16.dp), pin, padding = PaddingValues(12.dp)) {
            SongCover(item, Modifier.fillMaxWidth().aspectRatio(1f))
            VGap(10.dp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(item.title, style = MaterialTheme.typography.titleMedium, color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(item.artist, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1)
                }
                RoundIcon(YoinSymbols.LibraryAdd, size = 36.dp)
            }
            VGap(6.dp)
            SourceLine(YoinSymbols.Sparkle, item.from, item.time)
        }
    }
}
