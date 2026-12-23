package com.gpo.yoin.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.ReorderColumn
import com.gpo.yoin.ui.component.ReorderSegment
import com.gpo.yoin.ui.component.seamDissolve
import com.gpo.yoin.ui.component.seamFade
import com.gpo.yoin.ui.nowplaying.toLyricsProviderLabel
import com.gpo.yoin.ui.theme.YoinTheme

/**
 * Settings › Smart assist › Lyrics › Lyrics source order: the sources the automatic lookup asks, first to last,
 * dragged into order ([ReorderColumn]). A new order goes to [onReorder] at the drop and applies at once. [sources]
 * are lyrics provider ids; the ones only the manual search asks (Huawei Music) aren't listed, as their place
 * here would promise a lookup that never happens.
 */
@Composable
internal fun LyricsSourceOrderGroup(
    sources: List<String>,
    onReorder: (List<String>) -> Unit,
    modifier: Modifier = Modifier,
) {
    var shown by remember(sources) { mutableStateOf(sources) }
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingsGroupLabel(title = stringResource(R.string.assist_lyrics_source_order))
        ReorderColumn(
            keys = shown,
            onMove = { from, to -> shown = shown.toMutableList().apply { add(to, removeAt(from)) } },
            onReordered = { onReorder(shown) },
        ) { index, lifted, rowModifier, handleModifier ->
            val position = stringResource(R.string.assist_lyrics_source_position, index + 1, shown.size)
            ReorderSegment(
                first = index == 0,
                last = index == shown.lastIndex,
                lifted = lifted,
                modifier = rowModifier
                    .semantics(mergeDescendants = true) { stateDescription = position }
                    .seamDissolve(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = SettingsRowMinHeight)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(SettingsRowIconGap),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // In the icon column, as the page's other rows. The row's own actions move it for TalkBack.
                    Box(modifier = handleModifier.size(40.dp), contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = YoinSymbols.DragHandle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                    Text(
                        text = shown[index].toLyricsProviderLabel(LocalContext.current.resources),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f).seamFade(),
                    )
                }
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun LyricsSourceOrderGroupPreview() {
    YoinTheme {
        LyricsSourceOrderGroup(
            sources = listOf("qq", "netease", "lrclib"),
            onReorder = {},
            modifier = Modifier.padding(16.dp),
        )
    }
}
