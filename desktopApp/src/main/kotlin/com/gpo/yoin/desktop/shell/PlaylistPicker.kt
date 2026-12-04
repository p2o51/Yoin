package com.gpo.yoin.desktop.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.LibraryItem
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.image.CoverImage
import com.gpo.yoin.desktop.ported.theme.YoinArtworkShapes
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.done
import com.gpo.yoin.desktop.res.playlist_cancel
import com.gpo.yoin.desktop.res.playlist_create
import com.gpo.yoin.desktop.res.playlist_create_row
import com.gpo.yoin.desktop.res.playlist_load_failed
import com.gpo.yoin.desktop.res.playlist_loading
import com.gpo.yoin.desktop.res.playlist_name_label
import com.gpo.yoin.desktop.res.playlist_none
import com.gpo.yoin.desktop.res.playlist_sheet_title
import com.gpo.yoin.desktop.res.playlist_song_count
import com.gpo.yoin.symbols.YoinSymbols
import org.jetbrains.compose.resources.stringResource

/** Test tags for the playlist picker. */
object PlaylistPickerTags {
    const val SHEET = "playlists.sheet"
    const val CREATE = "playlists.create"
    const val NAME = "playlists.name"
    const val CONFIRM = "playlists.confirm"
    fun row(id: String) = "playlists.row.$id"
}

/**
 * Add a song to a playlist (Android `AddToPlaylistSheet`, opened by the heart's long press): the song on top,
 * "Create new playlist…" (a name field in place of Android's dialog), then the playlists the user may add to,
 * fetched fresh each time. A click adds and closes; the snackbar tells how it went.
 */
@Composable
fun PlaylistPickerSheet(app: YoinApp, item: TrackItem) {
    val (load, retry) = rememberLoad(item.key) { app.writablePlaylists(item) }
    var creating by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    Surface(
        shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainer, shadowElevation = 12.dp,
        modifier = Modifier.width(440.dp).testTag(PlaylistPickerTags.SHEET),
    ) {
        Column(Modifier.padding(top = 20.dp, bottom = 12.dp)) {
            Row(Modifier.padding(start = 24.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(Res.string.playlist_sheet_title), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleLarge)
                    Text(
                        "${item.track.title} · ${item.track.artist}", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                RoundKey(YoinSymbols.Close, stringResource(Res.string.done), { app.overlay = null }, keys = "Esc")
            }
            Spacer(Modifier.padding(top = 8.dp))
            if (creating) {
                val focus = remember { FocusRequester() }
                val submit = { if (name.isNotBlank()) app.createPlaylistWith(item, name) }
                Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp)) {
                    OutlinedTextField(
                        name, { name = it },
                        label = { Text(stringResource(Res.string.playlist_name_label)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag(PlaylistPickerTags.NAME).focusRequester(focus)
                            .onFocusChanged { app.typing = it.isFocused }
                            .onPreviewKeyEvent { e ->
                                when {
                                    e.type != KeyEventType.KeyDown -> false
                                    e.key == Key.Enter -> { submit(); true }
                                    e.key == Key.Escape -> { creating = false; name = ""; true }
                                    else -> false
                                }
                            },
                    )
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                        TextButton({ creating = false; name = "" }, Modifier.pointerHoverIcon(PointerIcon.Hand)) {
                            Text(stringResource(Res.string.playlist_cancel))
                        }
                        TextButton(
                            submit, enabled = name.isNotBlank(),
                            modifier = Modifier.testTag(PlaylistPickerTags.CONFIRM).pointerHoverIcon(if (name.isNotBlank()) PointerIcon.Hand else PointerIcon.Default),
                        ) { Text(stringResource(Res.string.playlist_create)) }
                    }
                }
                LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
                DisposableEffect(Unit) { onDispose { app.typing = false } }
            } else {
                PickerRow(
                    Modifier.testTag(PlaylistPickerTags.CREATE),
                    onClick = { creating = true },
                    leading = {
                        Box(Modifier.size(44.dp).clip(YoinArtworkShapes.Thumb).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
                            Icon(YoinSymbols.Add, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                        }
                    },
                ) {
                    Text(stringResource(Res.string.playlist_create_row), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
                }
            }
            when (load) {
                Load.Loading -> Hint(stringResource(Res.string.playlist_loading))
                is Load.Failed -> Column(Modifier.padding(horizontal = 24.dp, vertical = 12.dp)) {
                    Text(stringResource(Res.string.playlist_load_failed), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                    TextButton(retry, Modifier.pointerHoverIcon(PointerIcon.Hand)) { Text("↻") }
                }
                is Load.Ready -> if (load.value.isEmpty()) {
                    Hint(stringResource(Res.string.playlist_none))
                } else {
                    LazyColumn(Modifier.heightIn(max = 420.dp)) {
                        items(load.value, key = { it.key }) { p -> PlaylistRow(p) { app.addToPlaylist(item, p) } }
                    }
                }
            }
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp))
}

@Composable
private fun PlaylistRow(p: LibraryItem, onClick: () -> Unit) {
    PickerRow(
        Modifier.testTag(PlaylistPickerTags.row(p.id)),
        onClick = onClick,
        leading = { CoverImage(p.coverUrl, Modifier.size(44.dp), YoinArtworkShapes.Thumb, requestSize = 88.dp, fallbackIcon = YoinSymbols.Playlist) },
    ) {
        Column {
            Text(p.title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            p.songCount?.let {
                Text(stringResource(Res.string.playlist_song_count, it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun PickerRow(modifier: Modifier, onClick: () -> Unit, leading: @Composable () -> Unit, content: @Composable () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    Row(
        modifier.fillMaxWidth().padding(horizontal = 12.dp).clip(RoundedCornerShape(14.dp))
            .background(if (hovered) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f) else Color.Transparent)
            .hoverable(source).pointerHoverIcon(PointerIcon.Hand).clickable(source, null, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading()
        Box(Modifier.weight(1f).padding(start = 14.dp)) { content() }
    }
}
