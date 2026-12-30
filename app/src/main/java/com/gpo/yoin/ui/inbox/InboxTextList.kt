@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.inbox

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.inbox.image.CopiedLine
import com.gpo.yoin.data.inbox.image.CopiedText
import com.gpo.yoin.shared.inbox.image.WordTiles
import com.gpo.yoin.shared.openin.YoinTextSongRule
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.CookieTick
import com.gpo.yoin.ui.component.ExpressiveSegmentedTabs
import com.gpo.yoin.ui.component.YoinButton
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.theme.YoinMotion
import com.gpo.yoin.ui.theme.YoinMotionRole
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/*
 * A text split into songs, line by line, and put right by hand. Two ways lead here: pasted or shared text that is a song
 * list (Inbox phase 1, #yoin:#120: it gets a name and is kept as one playlist entry the Inbox matches in each account like
 * a shared NetEase / QQ Music playlist), and the sign of a text that came back to an opened picture (YOI-226: its songs are
 * on the list already, and follow what is changed here).
 */

/** What the page does. */
@Immutable
data class InboxTextListActions(
    /** The text as it is now: a line left out, turned round, joined or cut, or all of it split another way. */
    val change: (CopiedText) -> Unit = {},
    /** Keep the ticked songs: the list's name and its row's artist line. */
    val save: (name: String, artistLine: String) -> Unit = { _, _ -> },
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun InboxTextListContent(
    draft: InboxTextListDraft,
    actions: InboxTextListActions,
    modifier: Modifier = Modifier,
    /** The line that is open when the page comes up; for renders. */
    opened: Int = NONE,
) {
    val fallbackName = stringResource(
        R.string.inbox_text_list_default_name,
        LocalDate.now().format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)),
    )
    val text = draft.text
    val onPicture = draft.id != null
    var name by rememberSaveable(draft.name) { mutableStateOf(draft.name.orEmpty()) }
    val artistLine = textListArtistLine(draft.songs.mapNotNull { it.artist })
    var open by rememberSaveable(draft.id) { mutableIntStateOf(opened) }
    Column(modifier.fillMaxWidth()) {
        Text(
            text = stringResource(if (onPicture) R.string.inbox_image_text else R.string.inbox_text_list_title),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 12.dp),
        )
        if (!onPicture) {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                label = { Text(stringResource(R.string.inbox_text_list_name)) },
                placeholder = { Text(fallbackName) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 12.dp),
            )
        }
        RuleTabs(text.splitBy) { rule ->
            open = NONE
            actions.change(text.by(rule))
        }
        // With large letters the key goes under the count.
        FlowRow(
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 24.dp, end = 12.dp, top = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.inbox_text_list_picked, draft.picked, text.lines.count { it.title != null }),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 4.dp),
            )
            if (text.lines.any { it.artist != null }) {
                TextButton(onClick = { actions.change(text.swapped()) }, modifier = Modifier.handPointer()) {
                    Text(stringResource(R.string.inbox_text_list_swap_all))
                }
            }
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) {
            itemsIndexed(text.lines, key = { i, line -> line.text + "#" + text.lines.take(i).count { it.text == line.text } }) { index, line ->
                TextLineRow(
                    line = line,
                    open = index == open,
                    last = index == text.lines.lastIndex,
                    onOpen = { open = if (open == index) NONE else index },
                    onToggle = { actions.change(text.toggled(index)) },
                    onSwap = { actions.change(text.swapped(index)) },
                    onJoin = { actions.change(text.joined(index)) },
                    onCut = { at ->
                        open = NONE
                        actions.change(text.cut(index, at))
                    },
                    modifier = Modifier.animateItem(
                        fadeInSpec = YoinMotion.effectsSpring(),
                        placementSpec = YoinMotion.spatialSpring(),
                        fadeOutSpec = YoinMotion.effectsSpring(),
                    ),
                )
            }
        }
        YoinButton(
            onClick = { actions.save(name.trim().ifEmpty { fallbackName }, artistLine) },
            // On a picture none is an answer too: the text goes.
            enabled = onPicture || draft.picked > 0,
            modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 12.dp).handPointer(),
        ) {
            Text(
                when {
                    !onPicture -> pluralStringResource(R.plurals.inbox_text_list_save, draft.picked, draft.picked)
                    draft.picked == 0 -> stringResource(R.string.inbox_image_done)
                    else -> pluralStringResource(R.plurals.inbox_image_done_with, draft.picked, draft.picked)
                },
            )
        }
    }
}

/** How the lines are read. */
@Composable
private fun RuleTabs(now: YoinTextSongRule, onChoose: (YoinTextSongRule) -> Unit) {
    val labels = mapOf(
        YoinTextSongRule.Auto to stringResource(R.string.inbox_text_list_rule_auto),
        YoinTextSongRule.TitleFirst to stringResource(R.string.inbox_text_list_rule_title),
        YoinTextSongRule.ArtistFirst to stringResource(R.string.inbox_text_list_rule_artist),
        YoinTextSongRule.WholeLine to stringResource(R.string.inbox_text_list_rule_line),
    )
    ExpressiveSegmentedTabs(
        items = YoinTextSongRule.entries,
        selectedItem = now,
        label = { labels.getValue(it) },
        onSelectedChange = onChoose,
        contentPadding = PaddingValues(horizontal = 24.dp),
    )
}

/**
 * One line as it was copied, over what it was taken for. A tap opens it: it can go with the next one, or be cut in two at
 * one of its words.
 */
@Composable
private fun TextLineRow(
    line: CopiedLine,
    open: Boolean,
    last: Boolean,
    onOpen: () -> Unit,
    onToggle: () -> Unit,
    onSwap: () -> Unit,
    onJoin: () -> Unit,
    onCut: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val faded by animateFloatAsState(if (line.isSong) 1f else 0.5f, YoinMotion.effectsSpring(), label = "textLineFaded")
    Column(modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            CookieTick(checked = line.isSong, onCheckedChange = { onToggle() }, modifier = Modifier.semantics { contentDescription = line.title ?: line.text })
            Column(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(16.dp))
                    .handPointer()
                    .clickable(onClickLabel = stringResource(R.string.inbox_text_list_edit), role = Role.Button, onClick = onOpen)
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 4.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                if (line.title == null || line.text.trim() != line.title) {
                    Text(
                        text = line.text,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = if (open) 6 else 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (line.title != null) {
                    Text(
                        text = line.title,
                        style = MaterialTheme.typography.bodyLarge,
                        color = scheme.onSurface.copy(alpha = faded),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = line.artist ?: stringResource(R.string.inbox_text_list_no_artist),
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant.copy(alpha = faded),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (line.artist != null) {
                IconButton(onClick = onSwap, modifier = Modifier.handPointer()) {
                    Icon(
                        YoinSymbols.UnfoldMore,
                        contentDescription = stringResource(R.string.inbox_text_list_swap),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
        AnimatedVisibility(
            visible = open,
            enter = YoinMotion.fadeIn(YoinMotionRole.Standard) + YoinMotion.expandVertically(YoinMotionRole.Standard),
            exit = YoinMotion.fadeOut(YoinMotionRole.Standard) + YoinMotion.shrinkVertically(YoinMotionRole.Standard),
        ) { LineTools(line, last, onJoin, onCut) }
    }
}

/** An open line's: the words it can be cut before, and the way to join the next one to it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LineTools(line: CopiedLine, last: Boolean, onJoin: () -> Unit, onCut: (Int) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val words = remember(line.text) { WordTiles.words(line.text) }
    val cut = stringResource(R.string.inbox_text_list_cut)
    Column(
        Modifier.fillMaxWidth().padding(start = 64.dp, end = 24.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (words.size > 1) {
            Text(cut, style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                words.drop(1).forEach { word ->
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .handPointer()
                            .clickable(role = Role.Button) { onCut(word.start) }
                            .semantics { contentDescription = cut + " " + word.text }
                            .heightIn(min = 48.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Surface(shape = RoundedCornerShape(12.dp), color = scheme.surfaceContainerHighest) {
                            Text(
                                word.text,
                                style = MaterialTheme.typography.bodyMedium,
                                color = scheme.onSurface,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
            }
        }
        if (!last) {
            TextButton(onClick = onJoin, contentPadding = PaddingValues(horizontal = 4.dp), modifier = Modifier.handPointer()) { Text(stringResource(R.string.inbox_text_list_join)) }
        }
    }
}

private const val NONE = -1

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
