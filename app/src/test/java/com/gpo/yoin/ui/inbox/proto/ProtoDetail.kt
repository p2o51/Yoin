package com.gpo.yoin.ui.inbox.proto

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.experience.LayoutMode
import com.gpo.yoin.ui.experience.LocalYoinWindowInfo

/*
 * The opened screenshot: the picture with what was read marked on it, the actions in one row right under it, and
 * the names found, each one tap from being searched or saved.
 */

private data class Found(val title: String, val line: String, val kind: ChipKind, val song: ProtoItem.Song?)

private val found = listOf(
    Found("さよーならまたいつか！", "米津玄師", ChipKind.Song, ProtoItem.Song("d1", 0, "", "さよーならまたいつか！", "米津玄師", "", 2, "")),
    Found("アイドル", "YOASOBI", ChipKind.Song, ProtoItem.Song("d2", 0, "", "アイドル", "YOASOBI", "", 13, "")),
    Found("米津玄師", "艺术家", ChipKind.Artist, null),
    Found("YOASOBI", "艺术家", ChipKind.Artist, null),
)

@Composable
internal fun ShotDetail(modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val wide = LocalYoinWindowInfo.current.layoutMode != LayoutMode.Compact
    Column(modifier.fillMaxSize().background(scheme.surface).windowInsetsPadding(WindowInsets.statusBars)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundIcon(YoinSymbols.Back, size = 44.dp, container = scheme.surfaceContainerHigh, content = scheme.onSurface)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("微博截图", style = MaterialTheme.typography.titleLarge, color = scheme.onSurface)
                Text("今天 21:08 放进收件箱", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
            }
            RoundIcon(YoinSymbols.MoreVertical, size = 44.dp, container = scheme.surfaceContainerHigh, content = scheme.onSurface)
        }
        if (wide) {
            Row(Modifier.fillMaxSize().padding(start = 24.dp, end = 24.dp, top = 8.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Box(Modifier.weight(0.46f).fillMaxHeight()) {
                    ScaledShot(ShotKind.Weibo, highlight = ocrHighlight(), modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)))
                }
                Column(Modifier.weight(0.54f).verticalScroll(rememberScrollState())) {
                    Actions()
                    VGap(24.dp)
                    FoundList()
                    VGap(16.dp)
                    Privacy()
                }
            }
        } else {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                VGap(4.dp)
                ScaledShot(ShotKind.Weibo, highlight = ocrHighlight(), cropAspect = 0.98f, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)))
                VGap(14.dp)
                Actions()
                VGap(22.dp)
                FoundList()
                VGap(16.dp)
                Privacy()
                VGap(32.dp)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Actions() {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LensPill(full = true, big = true)
        ActionPill(YoinSymbols.Copy, "复制文字")
        ActionPill(YoinSymbols.Share, "分享")
        ActionPill(YoinSymbols.Delete, "删除")
    }
}

@Composable
private fun FoundList() {
    val scheme = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(YoinSymbols.Sparkle, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text("截图里认出的", style = MaterialTheme.typography.titleMedium, color = scheme.onSurface)
    }
    VGap(4.dp)
    Text("点一下在 Yoin 里搜", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
    VGap(12.dp)
    Column(Modifier.clip(RoundedCornerShape(24.dp)).background(scheme.surfaceContainer), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        found.forEach { f ->
            Row(
                Modifier.fillMaxWidth().protoPress(0.98f).padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (f.song != null) {
                    SongCover(f.song, Modifier.size(52.dp))
                } else {
                    RoundIcon(f.kind.icon(), size = 52.dp, container = scheme.tertiaryContainer, content = scheme.onTertiaryContainer)
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(f.title, style = MaterialTheme.typography.titleMedium, color = scheme.onSurface, maxLines = 1)
                    Text(
                        if (f.song != null) "${f.line}   Spotify 里有" else f.line,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                if (f.song != null) {
                    RoundIcon(YoinSymbols.LibraryAdd, size = 40.dp)
                } else {
                    Icon(YoinSymbols.Search, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.padding(end = 8.dp).size(22.dp))
                }
            }
        }
    }
}

@Composable
private fun Privacy() {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
        Icon(YoinSymbols.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(6.dp))
        Text(
            "文字是在这台设备上认出来的，截图不会上传。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    Spacer(Modifier.height(1.dp))
}
