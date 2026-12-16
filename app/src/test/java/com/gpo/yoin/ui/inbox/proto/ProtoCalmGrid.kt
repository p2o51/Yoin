package com.gpo.yoin.ui.inbox.proto

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.YoinExtendedFloatingActionButton
import com.gpo.yoin.ui.experience.LayoutMode
import com.gpo.yoin.ui.experience.LocalYoinWindowInfo
import com.gpo.yoin.ui.library.floatingBottomGroupContentPadding

/*
 * Variant C, the calm grid (Pixel Screenshots, Google Keep): one card style, no tilt, mixed heights. The mess is in
 * what's on the cards, not in how they sit. A row of kinds on top, the clipboard offered as a card, and the songs
 * found across everything gathered into one strip.
 */

private val CardShape = RoundedCornerShape(18.dp)

@Composable
internal fun CalmGridPane(modifier: Modifier = Modifier) {
    val wide = LocalYoinWindowInfo.current.layoutMode != LayoutMode.Compact
    val bottom = floatingBottomGroupContentPadding()
    Box(modifier) {
        LazyVerticalStaggeredGrid(
            columns = if (wide) StaggeredGridCells.Adaptive(180.dp) else StaggeredGridCells.Fixed(2),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = bottom + 88.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalItemSpacing = 8.dp,
            modifier = Modifier.fillMaxSize(),
        ) {
            item(key = "kinds", span = StaggeredGridItemSpan.FullLine) { KindRow() }
            item(key = "clip", span = StaggeredGridItemSpan.FullLine) { ClipboardCard() }
            item(key = "found", span = StaggeredGridItemSpan.FullLine) { FoundStrip() }
            items(ProtoContent.wall, key = { it.id }) { CalmCard(it) }
        }
        YoinExtendedFloatingActionButton(
            text = { Text("添加") },
            icon = { Icon(YoinSymbols.Add, contentDescription = null) },
            onClick = {},
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = bottom),
        )
    }
}

@Composable
private fun KindRow() {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        listOf("全部", "截图", "照片", "文字", "链接", "音频", "歌曲").forEachIndexed { i, label ->
            val on = i == 0
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .protoPress(0.94f)
                    .clip(CircleShape)
                    .background(if (on) scheme.secondaryContainer else scheme.surfaceContainer)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            ) {
                if (on) {
                    Icon(YoinSymbols.Check, contentDescription = null, tint = scheme.onSecondaryContainer, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                }
                Text(label, style = MaterialTheme.typography.labelLarge, color = if (on) scheme.onSecondaryContainer else scheme.onSurfaceVariant)
            }
        }
    }
}

/** The clipboard, offered once: one tap and it's in. */
@Composable
private fun ClipboardCard() {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().protoPress(0.98f).clip(CardShape).background(scheme.surfaceContainerHigh).padding(start = 16.dp, end = 10.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(YoinSymbols.Copy, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("剪贴板里有一段文字", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
            Text("周末去听羊文学的《more than words》", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        SmallPill(YoinSymbols.Add, "放进来", container = scheme.primary, content = scheme.onPrimary)
    }
}

/** Every song read off the screenshots and the text, in one place. */
@Composable
private fun FoundStrip() {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().protoPress(0.98f).clip(CardShape).background(scheme.primaryContainer).padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(88.dp).height(40.dp)) {
            listOf(ProtoContent.song, ProtoContent.song2, ProtoContent.song.copy(id = "s3", seed = 11)).forEachIndexed { i, s ->
                SongCover(s, Modifier.offset(x = (i * 24).dp).size(40.dp))
            }
        }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text("认出了 11 首歌", style = MaterialTheme.typography.titleSmall, color = scheme.onPrimaryContainer)
            Text("来自 2 张截图和 3 段文字", style = MaterialTheme.typography.labelSmall, color = scheme.onPrimaryContainer.copy(alpha = 0.75f))
        }
        Icon(YoinSymbols.ChevronRight, contentDescription = null, tint = scheme.onPrimaryContainer)
    }
}

@Composable
private fun CalmCard(item: ProtoItem) {
    val scheme = MaterialTheme.colorScheme
    val card = Modifier.fillMaxWidth().protoPress().clip(CardShape).background(scheme.surfaceContainer)
    when (item) {
        is ProtoItem.Shot -> Column(card) {
            Box {
                ScaledShot(item.shot, highlight = ocrHighlight(), cropAspect = 1.3f, modifier = Modifier.fillMaxWidth())
                LensPill(full = false, onImage = true, modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp))
            }
            Column(Modifier.padding(start = 10.dp, end = 10.dp, top = 10.dp, bottom = 12.dp)) {
                ChipFlow(item.chips, max = 2)
                VGap(8.dp)
                SourceLine(YoinSymbols.Smartphone, item.source, item.time)
            }
        }
        is ProtoItem.Photo -> Box(card) {
            RecordPhoto(item.seed, Modifier.fillMaxWidth().aspectRatio(0.85f))
            Column(Modifier.align(Alignment.BottomStart).padding(10.dp)) {
                Text("没认出文字", style = MaterialTheme.typography.labelSmall, color = Color.White, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
                LensPill(full = true, onImage = true)
            }
        }
        is ProtoItem.Link -> Column(card.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LinkFavicon(item.domain)
                Spacer(Modifier.width(8.dp))
                Text(item.domain, style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
            }
            VGap(8.dp)
            Text(item.title, style = MaterialTheme.typography.titleSmall, color = scheme.onSurface, maxLines = 3, overflow = TextOverflow.Ellipsis)
            VGap(10.dp)
            ChipFlow(item.chips, max = 2)
        }
        is ProtoItem.Note -> Column(card.padding(14.dp)) {
            Text(item.body, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurface)
            VGap(10.dp)
            ChipFlow(item.chips, max = 2)
            VGap(8.dp)
            SourceLine(YoinSymbols.Note, "粘贴的文字", item.time)
        }
        is ProtoItem.Audio -> Column(card.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RoundIcon(YoinSymbols.PlayFilled, size = 36.dp, container = scheme.secondaryContainer, content = scheme.onSecondaryContainer)
                Spacer(Modifier.width(10.dp))
                Waveform(7, scheme.onSurfaceVariant.copy(alpha = 0.5f), Modifier.weight(1f).height(26.dp), bars = 22)
            }
            VGap(10.dp)
            Text(item.name, style = MaterialTheme.typography.titleSmall, color = scheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(item.length, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
            VGap(10.dp)
            SmallPill(YoinSymbols.Mic, "听歌识曲")
        }
        is ProtoItem.Song -> Column(card.padding(12.dp)) {
            SongCover(item, Modifier.fillMaxWidth().aspectRatio(1f))
            VGap(10.dp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(item.title, style = MaterialTheme.typography.titleSmall, color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(item.artist, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1)
                }
                RoundIcon(YoinSymbols.LibraryAdd, size = 36.dp)
            }
            VGap(6.dp)
            SourceLine(YoinSymbols.Sparkle, item.from, item.time)
        }
    }
}
