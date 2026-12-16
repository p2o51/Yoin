package com.gpo.yoin.desktop.pages

import com.gpo.yoin.desktop.shell.itemPlacement
import com.gpo.yoin.desktop.shell.FittedScrollbar
import com.gpo.yoin.desktop.shell.desktopClickable
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.app.inInbox
import com.gpo.yoin.desktop.app.inboxAdd
import com.gpo.yoin.desktop.app.inboxAddToLibrary
import com.gpo.yoin.desktop.app.inboxArchive
import com.gpo.yoin.desktop.app.inboxCanAddToLibrary
import com.gpo.yoin.desktop.app.inboxEntryOf
import com.gpo.yoin.desktop.app.inboxFind
import com.gpo.yoin.desktop.app.inboxMatch
import com.gpo.yoin.desktop.app.inboxOpen
import com.gpo.yoin.desktop.data.InboxEntries
import com.gpo.yoin.desktop.data.InboxEntryRecord
import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.data.SearchHits
import com.gpo.yoin.desktop.image.CoverImage
import com.gpo.yoin.desktop.ported.component.BackdropArtwork
import com.gpo.yoin.desktop.ported.theme.YoinShapeTokens
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.inbox_add_to_library
import com.gpo.yoin.desktop.res.inbox_archive
import com.gpo.yoin.desktop.res.queue_clear
import com.gpo.yoin.desktop.res.inbox_empty
import com.gpo.yoin.desktop.res.inbox_footnote_count
import com.gpo.yoin.desktop.res.inbox_footnote_count_cd
import com.gpo.yoin.desktop.res.inbox_full_body
import com.gpo.yoin.desktop.res.inbox_kind_album
import com.gpo.yoin.desktop.res.inbox_match_in_library
import com.gpo.yoin.desktop.res.inbox_match_not_found
import com.gpo.yoin.desktop.res.inbox_match_searching
import com.gpo.yoin.desktop.res.inbox_sheet_add
import com.gpo.yoin.desktop.res.inbox_sheet_added
import com.gpo.yoin.desktop.res.inbox_sheet_no_results
import com.gpo.yoin.desktop.res.inbox_sheet_search_hint
import com.gpo.yoin.desktop.res.inbox_source_searched
import com.gpo.yoin.desktop.res.inbox_time_days
import com.gpo.yoin.desktop.res.inbox_time_hours
import com.gpo.yoin.desktop.res.inbox_time_minutes
import com.gpo.yoin.desktop.res.inbox_time_now
import com.gpo.yoin.desktop.res.inbox_time_weeks
import com.gpo.yoin.desktop.res.inbox_time_yesterday
import com.gpo.yoin.desktop.shell.MenuAction
import com.gpo.yoin.desktop.shell.MenuHeader
import com.gpo.yoin.desktop.shell.MenuSpec
import com.gpo.yoin.desktop.shell.RoundKey
import com.gpo.yoin.desktop.shell.contextMenu
import com.gpo.yoin.symbols.YoinSymbols
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.text.input.ImeAction
import com.gpo.yoin.desktop.app.InboxPasteResult
import com.gpo.yoin.desktop.app.inboxAddFile
import com.gpo.yoin.desktop.app.inboxAddToLibraryIn
import com.gpo.yoin.desktop.app.inboxClassify
import com.gpo.yoin.desktop.app.inboxFindAll
import com.gpo.yoin.desktop.app.inboxFindIn
import com.gpo.yoin.desktop.app.inboxKeepTextList
import com.gpo.yoin.desktop.app.inboxPaste
import com.gpo.yoin.desktop.app.inboxPasteClipboard
import com.gpo.yoin.desktop.app.inboxSearchingIn
import com.gpo.yoin.desktop.app.inboxSongsFound
import com.gpo.yoin.desktop.app.inboxUnarchive
import com.gpo.yoin.desktop.data.InboxPaste
import com.gpo.yoin.desktop.data.InboxPasted
import com.gpo.yoin.desktop.res.dialog_cancel
import com.gpo.yoin.desktop.res.inbox_add_file
import com.gpo.yoin.desktop.res.inbox_archived
import com.gpo.yoin.desktop.res.inbox_archived_empty
import com.gpo.yoin.desktop.res.inbox_archived_search
import com.gpo.yoin.desktop.res.inbox_field_hint
import com.gpo.yoin.desktop.res.inbox_footnote_count_unlimited
import com.gpo.yoin.desktop.res.inbox_kind_artist
import com.gpo.yoin.desktop.res.inbox_kind_playlist
import com.gpo.yoin.desktop.res.inbox_link_unread
import com.gpo.yoin.desktop.res.inbox_match_found
import com.gpo.yoin.desktop.res.inbox_match_look
import com.gpo.yoin.desktop.res.inbox_match_not_looked
import com.gpo.yoin.desktop.res.inbox_matches_header
import com.gpo.yoin.desktop.res.inbox_needs_public_share
import com.gpo.yoin.desktop.res.inbox_open_link
import com.gpo.yoin.desktop.res.inbox_own_server
import com.gpo.yoin.desktop.res.inbox_paste
import com.gpo.yoin.desktop.res.inbox_paste_add_link
import com.gpo.yoin.desktop.res.inbox_paste_add_share
import com.gpo.yoin.desktop.res.inbox_paste_no_link
import com.gpo.yoin.desktop.res.inbox_paste_split
import com.gpo.yoin.desktop.res.inbox_play
import com.gpo.yoin.desktop.res.inbox_playlist_found_count
import com.gpo.yoin.desktop.res.inbox_reading
import com.gpo.yoin.desktop.res.inbox_source_added
import com.gpo.yoin.desktop.res.inbox_source_file
import com.gpo.yoin.desktop.res.inbox_source_link
import com.gpo.yoin.desktop.res.inbox_source_shared
import com.gpo.yoin.desktop.res.inbox_source_text
import com.gpo.yoin.desktop.res.inbox_text_list_default_name
import com.gpo.yoin.desktop.res.inbox_text_list_name
import com.gpo.yoin.desktop.res.inbox_text_list_no_artist
import com.gpo.yoin.desktop.res.inbox_text_list_picked
import com.gpo.yoin.desktop.res.inbox_text_list_save
import com.gpo.yoin.desktop.res.inbox_text_list_swap
import com.gpo.yoin.desktop.res.inbox_text_list_swap_all
import com.gpo.yoin.desktop.res.inbox_text_list_title
import com.gpo.yoin.desktop.res.inbox_unarchive
import com.gpo.yoin.shared.openin.YoinTextSong
import com.gpo.yoin.shared.openin.YoinTextSongList
import com.gpo.yoin.shared.openin.swapped
import org.jetbrains.compose.resources.stringResource

object InboxTags {
    const val FIELD = "inbox.field"
    const val RESULTS = "inbox.results"
    const val LIST = "inbox.list"
    const val PASTE = "inbox.paste"
    const val FILE = "inbox.file"
    const val PASTE_OFFER = "inbox.paste.offer"
    const val PASTE_ADD = "inbox.paste.add"
    const val TEXT_LIST = "inbox.textList"
    const val TEXT_LIST_NAME = "inbox.textList.name"
    const val TEXT_LIST_SAVE = "inbox.textList.save"
    const val TEXT_LIST_SWAP_ALL = "inbox.textList.swapAll"
    const val ARCHIVED = "inbox.archived"
    const val ARCHIVED_SEARCH = "inbox.archived.search"
    fun add(key: String) = "inbox.add.$key"
    fun row(id: String) = "inbox.row.$id"
    fun library(id: String) = "inbox.library.$id"
    fun archive(id: String) = "inbox.archive.$id"
    fun play(id: String) = "inbox.play.$id"
    fun expand(id: String) = "inbox.expand.$id"
    fun matches(id: String) = "inbox.matches.$id"
    fun matchLibrary(id: String, account: String) = "inbox.matches.$id.library.$account"
    fun matchLook(id: String, account: String) = "inbox.matches.$id.look.$account"
    fun textSong(i: Int) = "inbox.textList.song.$i"
    fun textSwap(i: Int) = "inbox.textList.swap.$i"
    fun unarchive(id: String) = "inbox.unarchive.$id"
}

/** "12 min ago" (Android's inbox_time_* steps). */
@Composable
private fun inboxAge(at: Long, now: Long): String {
    val min = ((now - at) / 60_000L).coerceAtLeast(0)
    return when {
        min < 1 -> stringResource(Res.string.inbox_time_now)
        min < 60 -> stringResource(Res.string.inbox_time_minutes, min.toInt())
        min < 24 * 60 -> stringResource(Res.string.inbox_time_hours, (min / 60).toInt())
        min < 48 * 60 -> stringResource(Res.string.inbox_time_yesterday)
        min < 7 * 24 * 60 -> stringResource(Res.string.inbox_time_days, (min / (24 * 60)).toInt())
        else -> stringResource(Res.string.inbox_time_weeks, (min / (7 * 24 * 60)).toInt())
    }
}

private fun kindOf(e: InboxEntryRecord): ItemKind = when {
    e.isAlbum -> ItemKind.ALBUM
    e.isPlaylist -> ItemKind.PLAYLIST
    e.isArtist -> ItemKind.ARTIST
    else -> ItemKind.SONG
}

/** The audio files the Add file key picks (the system's file dialog; several at once). */
private fun pickAudioFiles(title: String): List<java.nio.file.Path> {
    val dialog = java.awt.FileDialog(null as java.awt.Frame?, title, java.awt.FileDialog.LOAD)
    dialog.isMultipleMode = true
    dialog.setFilenameFilter { _, name -> com.gpo.yoin.desktop.data.InboxAudioFiles.formatOf(name) != null }
    dialog.isVisible = true
    return dialog.files.orEmpty().map { it.toPath() }
}

/**
 * The Inbox (Mac 0.8 WP17 + Inbox phase 2; Android `InboxPane`): Add to Inbox as a field at the top — a search of the account
 * in use's songs and albums, or a pasted music link, Navidrome public share or song list (Android's "+" sheet and share
 * sheet, without the barcode scan or song recognition) — with Paste link and Add an audio file keys, the count against the
 * free Inbox's ten, then the entries, newest first: the cover on its shape, the title, the byline, where it came from and
 * when, and its action (Add to Library, Play its own audio, Open its link). A row's chevron shows it in every account
 * ("In your accounts": found, not found, In Library, Add there). Hover shows Archive; on the unlimited Inbox the archive
 * is listed below, with a search and Back to Inbox.
 */
@Composable
fun InboxPane(app: YoinApp) {
    val store by app.store.data.collectAsState()
    var query by remember { mutableStateOf("") }
    var draft by remember { mutableStateOf<YoinTextSongList?>(null) }
    val scope = rememberCoroutineScope()
    val lib = app.library.value
    val pasted = remember(query, store.accounts) { if (InboxPaste.looksPasted(query)) app.inboxClassify(query) else null }
    val hits by produceState<SearchHits?>(null, query, lib, pasted) {
        value = null
        val q = query.trim()
        if (q.length < 2 || lib == null || pasted != null) return@produceState
        delay(250)
        value = runCatching { lib.search(q) }.getOrNull() ?: SearchHits()
    }
    val entries = remember(store.inbox) { InboxEntries.listed(store.inbox) }
    val unlimited = InboxEntries.unlimited
    // Entries never looked for in the account in use are looked for once (Android `matchMissing`).
    LaunchedEffect(entries.map { it.id }, store.activeAccount?.id) {
        entries.filter { it.matchable && app.inboxMatch(it) == null }.forEach { app.inboxFind(it) }
    }
    fun onPasted(r: InboxPasteResult) {
        when (r) {
            is InboxPasteResult.TextList -> draft = r.list
            InboxPasteResult.Done -> query = ""
        }
    }
    val fileTitle = stringResource(Res.string.inbox_add_file)
    Column(Modifier.fillMaxSize().padding(horizontal = 32.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.width(460.dp).height(44.dp).clip(YoinShapeTokens.Full).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(YoinSymbols.Add, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Box(Modifier.padding(start = 10.dp).weight(1f)) {
                    if (query.isEmpty()) Text(stringResource(Res.string.inbox_field_hint), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    BasicTextField(
                        query, { query = it }, singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { if (pasted != null) scope.launch { onPasted(app.inboxPaste(query)) } }),
                        modifier = Modifier.fillMaxWidth().testTag(InboxTags.FIELD).onFocusChanged { app.typing = it.isFocused },
                    )
                }
                if (query.isNotEmpty()) RoundKey(YoinSymbols.Close, stringResource(Res.string.queue_clear), { query = "" }, size = 28.dp, iconSize = 16.dp)
            }
            RoundKey(YoinSymbols.Link, stringResource(Res.string.inbox_paste), { scope.launch { onPasted(app.inboxPasteClipboard()) } }, Modifier.padding(start = 8.dp).testTag(InboxTags.PASTE), size = 40.dp, iconSize = 20.dp)
            RoundKey(YoinSymbols.Folder, fileTitle, {
                val files = pickAudioFiles(fileTitle)
                if (files.isNotEmpty()) scope.launch { files.forEach { app.inboxAddFile(it) } }
            }, Modifier.testTag(InboxTags.FILE), size = 40.dp, iconSize = 20.dp)
            Spacer(Modifier.weight(1f))
            if (unlimited) {
                Text(stringResource(Res.string.inbox_footnote_count_unlimited, entries.size), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 16.dp))
            } else {
                val countCd = stringResource(Res.string.inbox_footnote_count_cd, entries.size, InboxEntries.FREE_LIMIT)
                Text(
                    stringResource(Res.string.inbox_footnote_count, entries.size, InboxEntries.FREE_LIMIT),
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 16.dp).semantics { contentDescription = countCd },
                )
            }
        }
        AnimatedVisibility(draft == null && query.trim().length >= 2, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            if (pasted != null) {
                PasteOffer(app, pasted) { scope.launch { onPasted(app.inboxPaste(query)) } }
            } else {
                InboxResults(app, hits)
            }
        }
        AnimatedVisibility(draft != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            draft?.let { list ->
                TextListCard(list, onCancel = { draft = null }) { name, songs ->
                    scope.launch {
                        app.inboxKeepTextList(name, songs)
                        draft = null
                        query = ""
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        val archived = remember(store.inbox, unlimited) { if (unlimited) InboxEntries.archived(store.inbox) else emptyList() }
        if (entries.isEmpty() && archived.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(stringResource(Res.string.inbox_empty), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            return@Column
        }
        var archiveQuery by remember { mutableStateOf("") }
        val archivedShown = remember(archived, archiveQuery) {
            if (archiveQuery.isBlank()) archived else InboxEntries.searchArchived(store.inbox, archiveQuery)
        }
        val pageGrid = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
        Box(Modifier.weight(1f, fill = false)) {
            LazyVerticalGrid(GridCells.Adaptive(340.dp), Modifier.testTag(InboxTags.LIST), state = pageGrid, contentPadding = PaddingValues(bottom = 32.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(entries, key = { it.id }) { e -> InboxRow(app, e, itemPlacement()) }
                if (archived.isNotEmpty()) {
                    item(key = "archived.header", span = { GridItemSpan(maxLineSpan) }) {
                        ArchivedHeader(archiveQuery) { archiveQuery = it }
                    }
                    if (archivedShown.isEmpty()) {
                        item(key = "archived.empty", span = { GridItemSpan(maxLineSpan) }) {
                            Text(stringResource(Res.string.inbox_archived_empty), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(8.dp))
                        }
                    }
                    items(archivedShown, key = { "archived." + it.id }) { e -> ArchivedRow(app, e, itemPlacement()) }
                }
            }
            FittedScrollbar(pageGrid)
        }
        if (!unlimited && entries.size >= InboxEntries.FREE_LIMIT) {
            Text(stringResource(Res.string.inbox_full_body, InboxEntries.FREE_LIMIT), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 16.dp))
        }
    }
}

/** What the field's pasted text would add: a link or a share (Add), a song list (split it), or why it won't. */
@Composable
private fun PasteOffer(app: YoinApp, pasted: InboxPasted, onAdd: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.padding(top = 10.dp).widthIn(max = 560.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.surfaceContainer)
            .testTag(InboxTags.PASTE_OFFER).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val (icon, label, action) = when (pasted) {
            is InboxPasted.Link -> Triple(YoinSymbols.Link, stringResource(Res.string.inbox_paste_add_link), true)
            is InboxPasted.Share -> Triple(YoinSymbols.Share, stringResource(Res.string.inbox_paste_add_share), true)
            is InboxPasted.TextList -> Triple(YoinSymbols.Playlist, stringResource(Res.string.inbox_paste_split), true)
            InboxPasted.OwnServer -> Triple(YoinSymbols.Info, stringResource(Res.string.inbox_own_server), false)
            InboxPasted.NeedsPublicShare -> Triple(YoinSymbols.Lock, stringResource(Res.string.inbox_needs_public_share), false)
            InboxPasted.NoLink -> Triple(YoinSymbols.Info, stringResource(Res.string.inbox_paste_no_link), false)
        }
        Icon(icon, null, Modifier.size(20.dp), tint = c.onSurfaceVariant)
        Text(
            if (app.inboxPasting) stringResource(Res.string.inbox_reading) else label,
            style = MaterialTheme.typography.bodyMedium, color = c.onSurface, modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
        )
        when {
            app.inboxPasting -> androidx.compose.material3.CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            action -> TonalPill(stringResource(Res.string.inbox_sheet_add), YoinSymbols.Add, Modifier.testTag(InboxTags.PASTE_ADD), onClick = onAdd)
        }
    }
}

/**
 * A song list split from pasted text, to confirm (Android's text-list page): its name, each song picked or not, a title and
 * artist swapped where the line didn't say which is which, all of them swapped at once; Save keeps it as a playlist entry.
 */
@Composable
private fun TextListCard(list: YoinTextSongList, onCancel: () -> Unit, onSave: (String, List<YoinTextSong>) -> Unit) {
    val c = MaterialTheme.colorScheme
    val today = remember { java.time.LocalDate.now().format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.SHORT)) }
    val defaultName = stringResource(Res.string.inbox_text_list_default_name, today)
    var name by remember(list) { mutableStateOf(list.title ?: defaultName) }
    val songs = remember(list) { mutableStateListOf(*list.songs.toTypedArray()) }
    val picked = remember(list) { mutableStateListOf(*Array(list.songs.size) { true }) }
    Column(
        Modifier.padding(top = 10.dp).widthIn(max = 560.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.surfaceContainer)
            .testTag(InboxTags.TEXT_LIST).padding(16.dp),
    ) {
        Text(stringResource(Res.string.inbox_text_list_title), style = MaterialTheme.typography.titleMedium, color = c.onSurface)
        Row(
            Modifier.padding(top = 10.dp).fillMaxWidth().height(40.dp).clip(YoinShapeTokens.Full).background(c.surfaceContainerHigh).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(Res.string.inbox_text_list_name), style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
            BasicTextField(
                name, { name = it }, singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = c.onSurface),
                cursorBrush = SolidColor(c.primary),
                modifier = Modifier.padding(start = 12.dp).weight(1f).testTag(InboxTags.TEXT_LIST_NAME),
            )
        }
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(Res.string.inbox_text_list_picked, picked.count { it }, songs.size), style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant, modifier = Modifier.weight(1f))
            if (songs.any { it.artist != null }) {
                RoundKey(YoinSymbols.UnfoldMore, stringResource(Res.string.inbox_text_list_swap_all), { songs.indices.forEach { songs[it] = songs[it].swapped() } }, Modifier.testTag(InboxTags.TEXT_LIST_SWAP_ALL), size = 32.dp, iconSize = 18.dp)
            }
        }
        Column(Modifier.padding(top = 4.dp).heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
            songs.forEachIndexed { i, s ->
                Row(Modifier.fillMaxWidth().testTag(InboxTags.textSong(i)).clip(RoundedCornerShape(12.dp)).desktopClickable(indication = null) { picked[i] = !picked[i] }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Checkbox(picked[i], { picked[i] = it })
                    Column(Modifier.weight(1f)) {
                        Text(s.title, style = MaterialTheme.typography.bodyMedium, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(s.artist ?: stringResource(Res.string.inbox_text_list_no_artist), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (s.artist != null) {
                        RoundKey(YoinSymbols.UnfoldMore, stringResource(Res.string.inbox_text_list_swap), { songs[i] = s.swapped() }, Modifier.testTag(InboxTags.textSwap(i)), size = 32.dp, iconSize = 16.dp, selected = s.ambiguous)
                    }
                }
            }
        }
        Row(Modifier.padding(top = 10.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            TonalPill(stringResource(Res.string.dialog_cancel), null, container = c.surfaceContainerHigh, content = c.onSurface, onClick = onCancel)
            TonalPill(stringResource(Res.string.inbox_text_list_save), YoinSymbols.Check, Modifier.testTag(InboxTags.TEXT_LIST_SAVE)) {
                val chosen = songs.filterIndexed { i, _ -> picked[i] }
                if (chosen.isNotEmpty() && name.isNotBlank()) onSave(name, chosen)
            }
        }
    }
}

/** The search's hits (songs and albums, five each) with Add to Inbox, or "In your Inbox" once listed. */
@Composable
private fun InboxResults(app: YoinApp, hits: SearchHits?) {
    val c = MaterialTheme.colorScheme
    Column(
        Modifier.padding(top = 10.dp).widthIn(max = 560.dp).fillMaxWidth().heightIn(max = 360.dp).clip(RoundedCornerShape(20.dp)).background(c.surfaceContainer)
            .testTag(InboxTags.RESULTS).verticalScroll(rememberScrollState()).padding(8.dp),
    ) {
        when {
            hits == null -> Box(Modifier.fillMaxWidth().height(48.dp), contentAlignment = Alignment.Center) {
                androidx.compose.material3.CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            }
            hits.songs.isEmpty() && hits.albums.isEmpty() -> Text(stringResource(Res.string.inbox_sheet_no_results), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant, modifier = Modifier.padding(12.dp))
            else -> {
                hits.songs.take(5).forEach { s ->
                    app.inboxEntryOf(s)?.let { e -> ResultRow(app, e, s.track.coverUrl, s.track.title, listOfNotNull(s.track.artist, s.track.album).joinToString(" · "), ItemKind.SONG, "song:" + s.key) }
                }
                hits.albums.take(5).forEach { a ->
                    app.inboxEntryOf(a)?.let { e -> ResultRow(app, e, a.coverUrl, a.title, listOfNotNull(stringResource(Res.string.inbox_kind_album), a.subtitle).joinToString(" · "), ItemKind.ALBUM, "album:" + a.key) }
                }
            }
        }
    }
}

@Composable
private fun ResultRow(app: YoinApp, e: InboxEntryRecord, cover: String?, title: String, line: String, kind: ItemKind, key: String) {
    val c = MaterialTheme.colorScheme
    val store by app.store.data.collectAsState()
    val listed = remember(store.inbox, e.dedupeKey) { app.inInbox(e) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        BackdropArtwork(cover, kind, size = 40.dp)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(line, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (listed) {
            Text(stringResource(Res.string.inbox_sheet_added), style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
        } else {
            TonalPill(stringResource(Res.string.inbox_sheet_add), YoinSymbols.Add, Modifier.testTag(InboxTags.add(key))) { app.inboxAdd(e) }
        }
    }
}

/** An entry's cover: its account's (when the account in use is that one), else the public one it came with. */
@Composable
private fun inboxCover(app: YoinApp, e: InboxEntryRecord): String? {
    val lib = app.library.value
    return when {
        e.coverRef != null && e.coverAccountId == app.store.data.value.activeAccount?.id && lib != null -> lib.coverUrl(e.coverRef, 160)
        e.coverRef != null -> com.gpo.yoin.desktop.image.ArtworkUrls.asUrl(e.coverRef, 160) ?: e.artworkUrl
        else -> e.artworkUrl
    }
}

/** The byline: a song's artist and album, else its kind and artist. */
@Composable
private fun inboxByline(e: InboxEntryRecord): Pair<String, String?> = when {
    e.isAlbum -> stringResource(Res.string.inbox_kind_album) to e.artist
    e.isPlaylist -> stringResource(Res.string.inbox_kind_playlist) to e.artist
    e.isArtist -> stringResource(Res.string.inbox_kind_artist) to null
    else -> e.artist to e.album
}

/** Where it came from, as the row says it ("Spotify link", "Shared from Navidrome", "From text"…), and its glyph. */
@Composable
private fun inboxOrigin(e: InboxEntryRecord): Pair<androidx.compose.ui.graphics.vector.ImageVector, String> = when (e.origin) {
    InboxEntries.ORIGIN_LINK -> YoinSymbols.Link to stringResource(Res.string.inbox_source_link, e.originService.orEmpty())
    InboxEntries.ORIGIN_SHARED -> YoinSymbols.Share to stringResource(Res.string.inbox_source_shared, e.originService.orEmpty())
    InboxEntries.ORIGIN_TEXT -> YoinSymbols.Playlist to stringResource(Res.string.inbox_source_text)
    InboxEntries.ORIGIN_FILE -> YoinSymbols.Folder to stringResource(Res.string.inbox_source_file)
    InboxEntries.ORIGIN_ADDED -> YoinSymbols.LibraryAdd to stringResource(Res.string.inbox_source_added)
    else -> YoinSymbols.Search to stringResource(Res.string.inbox_source_searched)
}

/** A link entry's title before its page was read: the link's host. */
private fun displayTitle(e: InboxEntryRecord): String =
    e.title.ifBlank { e.linkUrl?.let { runCatching { java.net.URI(it).host }.getOrNull() } ?: e.linkUrl.orEmpty() }

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun InboxRow(app: YoinApp, e: InboxEntryRecord, modifier: Modifier) {
    val c = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    var expanded by remember(e.id) { mutableStateOf(false) }
    val store by app.store.data.collectAsState()
    val match = app.inboxMatch(e)
    val found = match?.mediaId != null
    val searching = e.id in app.inboxSearchingIds
    val cover = inboxCover(app, e)
    val canAdd = found && app.inboxCanAddToLibrary(e) && match?.inLibrary != true
    val opens = found || e.playsOwnAudio || (e.isPlaylist && e.songs.isNotEmpty()) || e.linkUrl != null
    val showsMatches = e.matchable && store.accounts.size > 1
    val addLabel = stringResource(Res.string.inbox_add_to_library)
    val archiveLabel = stringResource(Res.string.inbox_archive)
    val openLinkLabel = stringResource(Res.string.inbox_open_link)
    val playLabel = stringResource(Res.string.inbox_play)
    val title = displayTitle(e)
    Column(
        modifier.fillMaxWidth().testTag(InboxTags.row(e.id)).clip(RoundedCornerShape(18.dp)).hoverable(source)
            .background(if (hovered || expanded) c.onSurface.copy(alpha = 0.05f) else androidx.compose.ui.graphics.Color.Transparent),
    ) {
        Row(
            Modifier.fillMaxWidth()
                .contextMenu({ app.openMenu(it) }) { at ->
                    MenuSpec(
                        at, MenuHeader(cover, title, e.artist),
                        listOf(
                            listOfNotNull(
                                MenuAction(YoinSymbols.PlayArrow, playLabel) { app.inboxOpen(e) }.takeIf { e.playsOwnAudio },
                                MenuAction(YoinSymbols.LibraryAdd, addLabel) { app.inboxAddToLibrary(e) }.takeIf { canAdd },
                                e.linkUrl?.takeIf { it.startsWith("https://") }?.let { url -> MenuAction(YoinSymbols.Launch, openLinkLabel) { app.openWebPage(url) } },
                            ),
                            listOf(MenuAction(YoinSymbols.Check, archiveLabel) { app.inboxArchive(e.id) }),
                        ).filter { it.isNotEmpty() },
                    )
                }
                // YOI-61: one action, on the press (the click and the double-click did the same thing).
                .then(if (opens) Modifier.desktopClickable(indication = null) { app.inboxOpen(e) } else Modifier)
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BackdropArtwork(cover, kindOf(e), size = 64.dp)
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row {
                    val (first, second) = inboxByline(e)
                    Text(first, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1)
                    second?.takeIf(String::isNotBlank)?.let { Text(" · $it", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant.copy(alpha = 0.72f), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
                Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    val (icon, origin) = inboxOrigin(e)
                    Icon(icon, null, Modifier.size(13.dp), tint = c.onSurfaceVariant)
                    val songsFound = if (e.isPlaylist) inboxSongsFound(e, store.activeAccount?.id) else null
                    Text(
                        "  " + origin + " · " + inboxAge(e.listedAt, app.clock()) + when {
                            searching -> " · " + stringResource(Res.string.inbox_match_searching)
                            e.title.isBlank() -> " · " + stringResource(Res.string.inbox_link_unread)
                            songsFound != null -> " · " + stringResource(Res.string.inbox_playlist_found_count, songsFound.first, songsFound.second)
                            match != null && !found -> " · " + stringResource(Res.string.inbox_match_not_found)
                            match?.inLibrary == true -> " · " + stringResource(Res.string.inbox_match_in_library)
                            else -> ""
                        },
                        style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            AnimatedVisibility(hovered, enter = fadeIn(), exit = fadeOut()) {
                RoundKey(YoinSymbols.Check, archiveLabel, { app.inboxArchive(e.id) }, Modifier.testTag(InboxTags.archive(e.id)), size = 36.dp, iconSize = 18.dp)
            }
            when {
                searching -> androidx.compose.material3.CircularProgressIndicator(Modifier.padding(horizontal = 8.dp).size(20.dp), strokeWidth = 2.dp)
                e.playsOwnAudio || (e.isPlaylist && e.songs.isNotEmpty()) -> Box(Modifier.clip(CircleShape).background(c.secondaryContainer)) {
                    RoundKey(YoinSymbols.PlayArrow, playLabel, { app.inboxOpen(e) }, Modifier.testTag(InboxTags.play(e.id)), size = 40.dp, iconSize = 20.dp, tint = c.onSecondaryContainer)
                }
                canAdd -> Box(Modifier.clip(CircleShape).background(c.secondaryContainer)) {
                    RoundKey(YoinSymbols.LibraryAdd, addLabel, { app.inboxAddToLibrary(e) }, Modifier.testTag(InboxTags.library(e.id)), size = 40.dp, iconSize = 20.dp, tint = c.onSecondaryContainer)
                }
                match?.inLibrary == true -> Icon(YoinSymbols.LibraryAdded, stringResource(Res.string.inbox_match_in_library), Modifier.padding(horizontal = 10.dp).size(20.dp), tint = c.primary)
                match != null && !found && e.matchable -> RoundKey(YoinSymbols.Refresh, stringResource(Res.string.inbox_match_not_found), { scope.launchFind(app, e) }, size = 40.dp, iconSize = 20.dp)
                !found && e.linkUrl != null -> RoundKey(YoinSymbols.Launch, openLinkLabel, { app.openWebPage(e.linkUrl) }, size = 40.dp, iconSize = 20.dp)
            }
            if (showsMatches) {
                RoundKey(
                    if (expanded) YoinSymbols.ChevronUp else YoinSymbols.ChevronDown, stringResource(Res.string.inbox_matches_header),
                    { expanded = !expanded }, Modifier.testTag(InboxTags.expand(e.id)), selected = expanded, size = 36.dp, iconSize = 18.dp,
                )
            }
        }
        AnimatedVisibility(expanded, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            MatchesPanel(app, e)
        }
    }
}

/**
 * Where an entry is in each account (Android's "In your accounts"): opened, it is looked for in every account not looked in
 * yet (another account's library is opened for the search and closed after); each says Found, Not found or In Library, and
 * puts it in that account's library from here.
 */
@Composable
private fun MatchesPanel(app: YoinApp, e: InboxEntryRecord) {
    val c = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val store by app.store.data.collectAsState()
    val entry = store.inbox.firstOrNull { it.id == e.id } ?: e
    LaunchedEffect(e.id) { app.inboxFindAll(entry) }
    Column(Modifier.fillMaxWidth().testTag(InboxTags.matches(e.id)).padding(start = 86.dp, end = 12.dp, bottom = 10.dp)) {
        Text(stringResource(Res.string.inbox_matches_header), style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant, modifier = Modifier.padding(bottom = 4.dp))
        store.accounts.forEach { account ->
            val m = entry.matches[account.id]
            val searching = app.inboxSearchingIn(entry, account.id)
            Row(Modifier.fillMaxWidth().heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(account.label, style = MaterialTheme.typography.bodyMedium, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        when {
                            searching -> stringResource(Res.string.inbox_match_searching)
                            m == null -> stringResource(Res.string.inbox_match_not_looked)
                            m.inLibrary -> stringResource(Res.string.inbox_match_in_library)
                            m.mediaId != null -> stringResource(Res.string.inbox_match_found) + (m.detail?.takeIf(String::isNotBlank)?.let { " · $it" } ?: "")
                            else -> stringResource(Res.string.inbox_match_not_found)
                        },
                        style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                when {
                    searching -> androidx.compose.material3.CircularProgressIndicator(Modifier.padding(horizontal = 8.dp).size(16.dp), strokeWidth = 2.dp)
                    m == null -> TonalPill(stringResource(Res.string.inbox_match_look), YoinSymbols.Search, Modifier.testTag(InboxTags.matchLook(e.id, account.id))) { scope.launch { app.inboxFindIn(entry, account.id) } }
                    m.inLibrary -> Icon(YoinSymbols.LibraryAdded, null, Modifier.padding(horizontal = 10.dp).size(18.dp), tint = c.primary)
                    m.mediaId != null && app.inboxCanAddToLibrary(entry, account.id) ->
                        RoundKey(YoinSymbols.LibraryAdd, stringResource(Res.string.inbox_add_to_library), { app.inboxAddToLibraryIn(entry, account.id) }, Modifier.testTag(InboxTags.matchLibrary(e.id, account.id)), size = 32.dp, iconSize = 18.dp)
                    m.mediaId == null -> RoundKey(YoinSymbols.Refresh, stringResource(Res.string.inbox_match_not_found), { scope.launch { app.inboxFindIn(entry, account.id) } }, size = 32.dp, iconSize = 18.dp)
                }
            }
        }
    }
}

/** The unlimited Inbox's Archived heading, with its search. */
@Composable
private fun ArchivedHeader(query: String, onQuery: (String) -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 4.dp).testTag(InboxTags.ARCHIVED), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(Res.string.inbox_archived), style = MaterialTheme.typography.titleMedium, color = c.onSurface, modifier = Modifier.weight(1f))
        Row(
            Modifier.width(260.dp).height(36.dp).clip(YoinShapeTokens.Full).background(c.surfaceContainerHigh).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(YoinSymbols.Search, null, Modifier.size(16.dp), tint = c.onSurfaceVariant)
            Box(Modifier.padding(start = 8.dp).weight(1f)) {
                if (query.isEmpty()) Text(stringResource(Res.string.inbox_archived_search), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                BasicTextField(
                    query, onQuery, singleLine = true,
                    textStyle = MaterialTheme.typography.bodySmall.copy(color = c.onSurface),
                    cursorBrush = SolidColor(c.primary),
                    modifier = Modifier.fillMaxWidth().testTag(InboxTags.ARCHIVED_SEARCH),
                )
            }
        }
    }
}

@Composable
private fun ArchivedRow(app: YoinApp, e: InboxEntryRecord, modifier: Modifier) {
    val c = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        BackdropArtwork(inboxCover(app, e), kindOf(e), size = 48.dp)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(displayTitle(e), style = MaterialTheme.typography.titleSmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val (first, second) = inboxByline(e)
            Text(listOfNotNull(first, second?.takeIf(String::isNotBlank)).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant.copy(alpha = 0.72f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        TonalPill(stringResource(Res.string.inbox_unarchive), YoinSymbols.Undo, Modifier.testTag(InboxTags.unarchive(e.id)), container = c.surfaceContainerHigh, content = c.onSurface) { app.inboxUnarchive(e.id) }
    }
}

private fun kotlinx.coroutines.CoroutineScope.launchFind(app: YoinApp, e: InboxEntryRecord) {
    launch { app.inboxFind(e) }
}
