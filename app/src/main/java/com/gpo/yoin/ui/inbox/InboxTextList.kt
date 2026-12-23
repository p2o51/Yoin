package com.gpo.yoin.ui.inbox

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.YoinButton
import com.gpo.yoin.ui.component.handPointer
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/*
 * Inbox phase 1 (#yoin:#120): the confirm page of a song list split from pasted or shared text — its name, every song
 * with a tick and a swap (title ⇄ artist, for lines that didn't say which is which), 全部互换, and 存入收件箱. Kept, it
 * is one playlist entry the Inbox matches in each account like a shared NetEase / QQ Music playlist.
 */

/** What the confirm page does. */
@Immutable
data class InboxTextListActions(
    val toggle: (Int) -> Unit = {},
    val swap: (Int) -> Unit = {},
    val swapAll: () -> Unit = {},
    /** Keep the ticked songs: the list's name and its row's artist line. */
    val save: (name: String, artistLine: String) -> Unit = { _, _ -> },
)

@Composable
internal fun InboxTextListContent(
    draft: InboxTextListDraft,
    actions: InboxTextListActions,
    modifier: Modifier = Modifier,
) {
    val fallbackName = stringResource(
        R.string.inbox_text_list_default_name,
        LocalDate.now().format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)),
    )
    var name by rememberSaveable(draft.name) { mutableStateOf(draft.name.orEmpty()) }
    val artistLine = textListArtistLine(draft.songs.filter { it.picked }.mapNotNull { it.artist })
    Column(modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.inbox_text_list_title),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 12.dp),
        )
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            singleLine = true,
            label = { Text(stringResource(R.string.inbox_text_list_name)) },
            placeholder = { Text(fallbackName) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, top = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.inbox_text_list_picked, draft.picked, draft.songs.size),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            if (draft.songs.any { it.artist != null }) {
                TextButton(onClick = actions.swapAll, modifier = Modifier.handPointer()) {
                    Text(stringResource(R.string.inbox_text_list_swap_all))
                }
            }
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) {
            itemsIndexed(draft.songs) { index, song ->
                TextSongRow(song, onToggle = { actions.toggle(index) }, onSwap = { actions.swap(index) })
            }
        }
        YoinButton(
            onClick = { actions.save(name.trim().ifEmpty { fallbackName }, artistLine) },
            enabled = draft.picked > 0,
            modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 12.dp).handPointer(),
        ) {
            Text(pluralStringResource(R.plurals.inbox_text_list_save, draft.picked, draft.picked))
        }
    }
}

@Composable
private fun TextSongRow(song: InboxTextSongUi, onToggle: () -> Unit, onSwap: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Checkbox(checked = song.picked, onCheckedChange = { onToggle() })
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text(
                text = song.title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (song.picked) 1f else 0.5f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = song.artist ?: stringResource(R.string.inbox_text_list_no_artist),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (song.picked) 1f else 0.5f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (song.artist != null) {
            IconButton(onClick = onSwap, modifier = Modifier.handPointer()) {
                Icon(
                    YoinSymbols.UnfoldMore,
                    contentDescription = stringResource(R.string.inbox_text_list_swap),
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

/** The row's second line: the first two artists of the list (and "and others" past them); empty with none. */
@Composable
private fun textListArtistLine(artists: List<String>): String {
    val distinct = artists.map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
    return when (distinct.size) {
        0 -> ""
        1 -> distinct[0]
        2 -> stringResource(R.string.inbox_text_list_artists_two, distinct[0], distinct[1])
        else -> stringResource(R.string.inbox_text_list_artists_more, distinct[0], distinct[1])
    }
}
