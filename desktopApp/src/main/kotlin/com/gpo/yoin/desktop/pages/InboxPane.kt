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
import com.gpo.yoin.desktop.app.inboxReadPictures
import com.gpo.yoin.desktop.app.inboxAddFiles
import com.gpo.yoin.desktop.app.inboxDrop
import com.gpo.yoin.desktop.app.inboxOpenImageFile
import com.gpo.yoin.desktop.data.InboxImageFiles
import com.gpo.yoin.desktop.ported.theme.YoinContainerShapes
import com.gpo.yoin.desktop.res.inbox_drop_paste
import com.gpo.yoin.desktop.res.inbox_drop_pick
import com.gpo.yoin.desktop.res.inbox_image_open
import com.gpo.yoin.desktop.res.inbox_image_open_file
import com.gpo.yoin.desktop.res.inbox_piece_fold
import com.gpo.yoin.desktop.res.menu_go_album
import com.gpo.yoin.desktop.res.menu_go_artist
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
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
import com.gpo.yoin.shared.search.SearchFragment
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
import com.gpo.yoin.desktop.res.inbox_search_none
import com.gpo.yoin.desktop.res.inbox_search_none_anywhere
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
    const val SEARCH_NONE = "inbox.search.none"
    const val ARCHIVED_SEARCH = "inbox.archived.search"
    const val DROP = "inbox.drop"
    const val PICK = "inbox.pick"
    fun day(key: Long) = "inbox.day.$key"
    fun pictureMore(id: String) = "inbox.picture.$id.more"
    fun pictureField(id: String) = "inbox.picture.$id.field"
    fun pictureSearch(id: String) = "inbox.picture.$id.search"
    fun pictureGoogle(id: String) = "inbox.picture.$id.google"
    fun pictureLibrary(id: String) = "inbox.picture.$id.library"
    fun pictureStick(id: String, i: Int) = "inbox.picture.$id.stick.$i"
    fun pictureSong(id: String, key: String) = "inbox.picture.$id.song.$key"
    fun picturePlay(id: String, key: String) = "inbox.picture.$id.play.$key"
    fun pictureSave(id: String, key: String) = "inbox.picture.$id.save.$key"
    fun pictureTear(id: String, key: String) = "inbox.picture.$id.tear.$key"
    fun pictureConfirm(id: String, key: String) = "inbox.picture.$id.confirm.$key"
    fun pictureFind(id: String, key: String) = "inbox.picture.$id.find.$key"
    fun pictureWords(id: String) = "inbox.picture.$id.words"
    fun pictureAddAll(id: String) = "inbox.picture.$id.addAll"
    fun pictureStatus(id: String) = "inbox.picture.$id.status"
    fun tile(id: String, i: Int) = "inbox.picture.$id.tile.$i"
    fun tilesCharacters(id: String) = "inbox.picture.$id.tiles.characters"
    fun tilesField(id: String) = "inbox.picture.$id.tiles.field"
    fun tilesSearch(id: String) = "inbox.picture.$id.tiles.search"
    fun go(id: String) = "inbox.go.$id"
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
internal fun inboxAge(at: Long, now: Long): String {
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

internal fun kindOf(e: InboxEntryRecord): ItemKind = when {
    e.isAlbum -> ItemKind.ALBUM
    e.isPlaylist -> ItemKind.PLAYLIST
    e.isArtist -> ItemKind.ARTIST
    else -> ItemKind.SONG
}

/** The files the Add file and Pick pictures keys pick (the system's file dialog; several at once) that [keep] accepts. */
private fun pickFiles(title: String, keep: (String) -> Boolean): List<java.nio.file.Path> {
    val dialog = java.awt.FileDialog(null as java.awt.Frame?, title, java.awt.FileDialog.LOAD)
    dialog.isMultipleMode = true
    dialog.setFilenameFilter { _, name -> keep(name) }
    dialog.isVisible = true
    return dialog.files.orEmpty().map { it.toPath() }
}

/**
 * The Inbox (Mac 0.8 WP17 + Inbox phase 2 + the scrapbook, YOI-97; Android `InboxPane`): the drop area on top — what's
 * dragged onto the Inbox, Paste (a picture, files, else a link, a Navidrome public share or a song list), Pick pictures,
 * Add an audio file, and the field (a search of the account in use's songs and albums, or a pasted link or list) with
 * the count against the free Inbox's ten — then the entries as a scrapbook of days, newest first: songs and albums as
 * stickers, screenshots and photos as prints. A click opens a piece in place (its accounts, or the picture's songs and
 * its search); hover shows Archive; on the unlimited Inbox the archive is listed below, with a search and Back to Inbox.
 */
@OptIn(ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun InboxPane(app: YoinApp) {
    val store by app.store.data.collectAsState()
    var query by remember { mutableStateOf("") }
    var draft by remember { mutableStateOf<YoinTextSongList?>(null) }
    var openedId by remember { mutableStateOf<String?>(null) }
    var dragging by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    // Pictures not read yet (kept while the Inbox was closed, or before this Mac could read them): read now.
    LaunchedEffect(Unit) { app.inboxReadPictures() }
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
    // Anything dragged onto the Inbox goes in (the drop area's 「什么都可以丢进来」): files, a picture, a link.
    val dropTarget = remember(app) {
        object : androidx.compose.ui.draganddrop.DragAndDropTarget {
            override fun onEntered(event: androidx.compose.ui.draganddrop.DragAndDropEvent) { dragging = true }
            override fun onExited(event: androidx.compose.ui.draganddrop.DragAndDropEvent) { dragging = false }
            override fun onEnded(event: androidx.compose.ui.draganddrop.DragAndDropEvent) { dragging = false }
            override fun onDrop(event: androidx.compose.ui.draganddrop.DragAndDropEvent): Boolean {
                dragging = false
                val t = (event.nativeEvent as? java.awt.dnd.DropTargetDropEvent)?.transferable ?: return false
                scope.launch { onPasted(app.inboxDrop(t)) }
                return true
            }
        }
    }
    val fileTitle = stringResource(Res.string.inbox_add_file)
    val pickTitle = stringResource(Res.string.inbox_drop_pick)
    val archived = remember(store.inbox, unlimited) { if (unlimited) InboxEntries.archived(store.inbox) else emptyList() }
    var archiveQuery by remember { mutableStateOf("") }
    val archivedShown = remember(archived, archiveQuery) {
        if (archiveQuery.isBlank()) archived else InboxEntries.searchArchived(store.inbox, archiveQuery)
    }
    // The field finds what is in the Inbox too (YOI-97): the scrapbook narrows to the entries that hold what's typed,
    // a picture by the words read in it, with the line that holds them under it.
    val searched = query.trim().takeIf { it.isNotEmpty() && pasted == null && draft == null }
    val found = remember(store.inbox, searched) { searched?.let { InboxEntries.search(store.inbox, it) } }
    val snippets = remember(found, searched) {
        if (searched == null) emptyMap() else found.orEmpty().mapNotNull { e -> InboxEntries.snippet(e, searched)?.let { e.id to it } }.toMap()
    }
    val shown = found ?: entries
    // One "nothing" line, not the search card's and the Inbox's stacked (YOI-97).
    val libraryNone = hits?.let { it.songs.isEmpty() && it.albums.isEmpty() } == true && query.trim().length >= 2 && pasted == null
    val note = searchNote(libraryNone = libraryNone, inboxNone = searched != null && found.isNullOrEmpty(), hasEntries = entries.isNotEmpty())
    val days = remember(shown, app.zone) { inboxDays(shown, app.zone) }
    if (openedId != null && shown.none { it.id == openedId }) openedId = null
    val listState = rememberLazyListState()
    // An opened piece spans the day below the lanes, which can drop it under the fold: bring it up (Android YOI-97).
    LaunchedEffect(openedId) {
        val id = openedId ?: return@LaunchedEffect
        androidx.compose.runtime.withFrameNanos { }
        val info = listState.layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.key == id }
        val fold = info.viewportEndOffset - (info.viewportEndOffset - info.viewportStartOffset) / 3
        if (item == null || item.offset > fold) {
            val index = scrapItemIndex(days, openedId) ?: return@LaunchedEffect
            listState.animateScrollToItem(index)
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().dragAndDropTarget({ true }, dropTarget)) {
        val width = maxWidth - 64.dp
        val lanes = scrapLaneCount(width)
        val laneWidth = (width - ScrapLaneGap * (lanes - 1)) / lanes
        LazyColumn(Modifier.fillMaxSize().testTag(InboxTags.LIST), state = listState, contentPadding = PaddingValues(start = 32.dp, end = 32.dp, bottom = 32.dp)) {
            item(key = "drop") {
                Column {
                    InboxDropArea(
                        dragging = dragging,
                        field = {
                            Row(
                                Modifier.width(380.dp).height(40.dp).clip(YoinShapeTokens.Full).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(start = 16.dp, end = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(YoinSymbols.Search, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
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
                                if (query.isNotEmpty()) RoundKey(YoinSymbols.Close, stringResource(Res.string.queue_clear), { query = "" }, size = 32.dp, iconSize = 16.dp)
                            }
                        },
                        keys = {
                            TonalPill(stringResource(Res.string.inbox_drop_paste), YoinSymbols.Copy, Modifier.testTag(InboxTags.PASTE), container = MaterialTheme.colorScheme.primary, content = MaterialTheme.colorScheme.onPrimary) {
                                scope.launch { onPasted(app.inboxPasteClipboard()) }
                            }
                            TonalPill(pickTitle, YoinSymbols.Image, Modifier.testTag(InboxTags.PICK)) {
                                val files = pickFiles(pickTitle, InboxImageFiles::isImageName)
                                if (files.isNotEmpty()) scope.launch { app.inboxAddFiles(files, InboxEntries.ORIGIN_PICKED) }
                            }
                            TonalPill(fileTitle, YoinSymbols.Folder, Modifier.testTag(InboxTags.FILE)) {
                                val files = pickFiles(fileTitle) { com.gpo.yoin.desktop.data.InboxAudioFiles.formatOf(it) != null }
                                if (files.isNotEmpty()) scope.launch { files.forEach { app.inboxAddFile(it) } }
                            }
                        },
                        count = {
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
                        },
                    )
                    AnimatedVisibility(draft == null && query.trim().length >= 2 && (pasted != null || !libraryNone || note == SearchNote.Library), enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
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
                }
            }
            if (entries.isEmpty() && archived.isEmpty()) {
                item(key = "empty") {
                    Box(Modifier.fillMaxWidth().padding(vertical = 64.dp), contentAlignment = Alignment.Center) {
                        Text(stringResource(Res.string.inbox_empty), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            days.forEach { day ->
                item(key = "day-${day.key}") {
                    InboxDayHeader(inboxDayLabel(day.key, app.clock(), app.zone), day.entries.size, Modifier.testTag(InboxTags.day(day.key)))
                }
                scrapSegments(day.entries, openedId).forEachIndexed { i, segment ->
                    when (segment) {
                        is ScrapSegment.Lanes -> item(key = "lanes-${day.key}-$i") {
                            ScrapLanesRow(app, segment.entries, lanes, laneWidth, snippets) { id -> openedId = id }
                        }
                        is ScrapSegment.Opened -> item(key = segment.entry.id) {
                            val image = segment.entry.image
                            if (image != null) {
                                InboxPicturePanel(app, segment.entry, image) { openedId = null }
                            } else {
                                InboxOpenedRow(app, segment.entry) { openedId = null }
                            }
                        }
                    }
                }
            }
            if (searched != null && (note == SearchNote.Inbox || note == SearchNote.Both)) {
                item(key = "search.none") {
                    Text(
                        stringResource(if (note == SearchNote.Both) Res.string.inbox_search_none_anywhere else Res.string.inbox_search_none, searched),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 16.dp).testTag(InboxTags.SEARCH_NONE),
                    )
                }
            }
            if (searched == null && !unlimited && entries.size >= InboxEntries.FREE_LIMIT) {
                item(key = "full") {
                    Text(stringResource(Res.string.inbox_full_body, InboxEntries.FREE_LIMIT), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 16.dp))
                }
            }
            if (archived.isNotEmpty()) {
                item(key = "archived.header") { ArchivedHeader(archiveQuery) { archiveQuery = it } }
                if (archivedShown.isEmpty()) {
                    item(key = "archived.empty") {
                        Text(stringResource(Res.string.inbox_archived_empty), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(8.dp))
                    }
                }
                items(archivedShown, key = { "archived." + it.id }) { e -> ArchivedRow(app, e, Modifier.widthIn(max = 560.dp)) }
            }
        }
        FittedScrollbar(listState)
    }
}

/** Where the opened piece [id] is in the list (after the drop area and, per day, its header and segments). */
internal fun scrapItemIndex(days: List<InboxDay>, id: String?): Int? {
    var index = 1
    for (day in days) {
        index += 1
        for (segment in scrapSegments(day.entries, id)) {
            if (segment is ScrapSegment.Opened) return index
            index += 1
        }
    }
    return null
}

/** What the Inbox's field says when a search finds nothing: one line, wherever it found nothing. */
internal enum class SearchNote {
    /** Something was found, or nothing searched. */
    None,

    /** The search card's "No results": songs and albums, nothing (the Inbox is empty, so it has nothing to say). */
    Library,

    /** Under the scrapbook: nothing in the Inbox has it (the card shows what the library has). */
    Inbox,

    /** Nowhere: one line under the field ("Nothing found for …"), the card left out. */
    Both,
}

internal fun searchNote(libraryNone: Boolean, inboxNone: Boolean, hasEntries: Boolean): SearchNote = when {
    !hasEntries -> if (libraryNone) SearchNote.Library else SearchNote.None
    libraryNone && inboxNone -> SearchNote.Both
    inboxNone -> SearchNote.Inbox
    // Else the scrapbook shows what the Inbox has; with the library's nothing, a "No results" card above would contradict it
    // (the card is left out whenever the library found nothing and this isn't Library).
    else -> SearchNote.None
}

/** One stretch of a day in lanes: each piece in the shortest lane so far (a staggered grid's rule). */
@Composable
private fun ScrapLanesRow(
    app: YoinApp,
    entries: List<InboxEntryRecord>,
    lanes: Int,
    laneWidth: androidx.compose.ui.unit.Dp,
    snippets: Map<String, SearchFragment>,
    onOpen: (String) -> Unit,
) {
    val placed = remember(entries, lanes, laneWidth) { scrapLanes(entries.map { scrapHeight(it, laneWidth.value) }, lanes) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ScrapLaneGap), verticalAlignment = Alignment.Top) {
        placed.forEach { lane ->
            Column(Modifier.weight(1f)) {
                lane.forEachIndexed { at, i ->
                    val e = entries[i]
                    // Pieces tuck under the one above, never the first of a lane (it sits under the day's header).
                    val lean = scrapLean(e.id, first = at == 0)
                    val image = e.image
                    val menu = inboxMenu(app, e) { onOpen(e.id) }
                    if (image != null) {
                        InboxImagePiece(app, e, image, lean, { onOpen(e.id) }, menu, snippets[e.id])
                    } else {
                        InboxSongSticker(app, e, lean, { onOpen(e.id) }, menu)
                    }
                }
            }
        }
    }
}

/** A piece's right-click menu: Open, Go to its page, Play, Add to Library, Open link; Archive. */
@Composable
private fun inboxMenu(app: YoinApp, e: InboxEntryRecord, onOpen: () -> Unit): (androidx.compose.ui.geometry.Offset) -> MenuSpec? {
    val cover = inboxCover(app, e)
    val title = e.image?.let { imageName(it) } ?: displayTitle(e)
    val labels = InboxMenuLabels(
        open = stringResource(if (e.image != null) Res.string.inbox_image_open else Res.string.inbox_matches_header),
        play = stringResource(Res.string.inbox_play),
        add = stringResource(Res.string.inbox_add_to_library),
        link = stringResource(Res.string.inbox_open_link),
        archive = stringResource(Res.string.inbox_archive),
        goAlbum = stringResource(Res.string.menu_go_album),
        goArtist = stringResource(Res.string.menu_go_artist),
        openFile = stringResource(Res.string.inbox_image_open_file),
    )
    val match = app.inboxMatch(e)
    val found = match?.mediaId != null
    val canAdd = found && app.inboxCanAddToLibrary(e) && match?.inLibrary != true
    return { at ->
        MenuSpec(
            at, MenuHeader(if (e.image != null) e.image.fileUrl else cover, title, e.artist.takeIf(String::isNotBlank)),
            listOf(
                listOfNotNull(
                    MenuAction(YoinSymbols.OpenInFull, labels.open, onClick = onOpen).takeIf { e.image != null || e.matchable && app.store.data.value.accounts.size > 1 },
                    MenuAction(YoinSymbols.Launch, if (e.isArtist) labels.goArtist else labels.goAlbum) { app.inboxOpen(e) }.takeIf { found && (e.isAlbum || e.isArtist) },
                    MenuAction(YoinSymbols.PlayArrow, labels.play) { app.inboxOpen(e) }.takeIf { inboxPlays(app, e) },
                    MenuAction(YoinSymbols.LibraryAdd, labels.add) { app.inboxAddToLibrary(e) }.takeIf { canAdd },
                    e.linkUrl?.takeIf { it.startsWith("https://") }?.let { url -> MenuAction(YoinSymbols.Launch, labels.link) { app.openWebPage(url) } },
                    MenuAction(YoinSymbols.Launch, labels.openFile) { app.inboxOpenImageFile(e) }.takeIf { e.image != null },
                ),
                listOf(MenuAction(YoinSymbols.Check, labels.archive) { app.inboxArchive(e.id) }),
            ).filter { it.isNotEmpty() },
        )
    }
}

private data class InboxMenuLabels(
    val open: String, val play: String, val add: String, val link: String, val archive: String,
    val goAlbum: String, val goArtist: String, val openFile: String,
)

/** Whether Play plays the entry: its own audio, a song list's songs, or a song found in the account in use. */
private fun inboxPlays(app: YoinApp, e: InboxEntryRecord): Boolean =
    e.playsOwnAudio || (e.isPlaylist && e.songs.isNotEmpty()) || (e.isSong && app.inboxMatch(e)?.mediaId != null)

/** A piece's quiet line: where it came from, when, and how its search went (Searching…, Not found, In Library…). */
@Composable
internal fun InboxMarkLine(app: YoinApp, e: InboxEntryRecord) {
    val c = MaterialTheme.colorScheme
    val store by app.store.data.collectAsState()
    val match = app.inboxMatch(e)
    val found = match?.mediaId != null
    val searching = e.id in app.inboxSearchingIds
    Row(verticalAlignment = Alignment.CenterVertically) {
        val (icon, _) = inboxOrigin(e)
        Icon(icon, null, Modifier.size(12.dp), tint = c.onSurfaceVariant)
        val songsFound = if (e.isPlaylist) inboxSongsFound(e, store.activeAccount?.id) else null
        Text(
            "  " + inboxAge(e.listedAt, app.clock()) + when {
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

/**
 * An entry's one key (Android `InboxRowAction`): Searching…, ▶ for audio of its own or a song list, Add to Library, the
 * In Library mark, search again when not found, or Open link.
 */
@Composable
internal fun InboxPrimaryAction(app: YoinApp, e: InboxEntryRecord, size: androidx.compose.ui.unit.Dp = 40.dp) {
    val c = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val match = app.inboxMatch(e)
    val found = match?.mediaId != null
    val canAdd = found && app.inboxCanAddToLibrary(e) && match?.inLibrary != true
    val icon = size / 2
    when {
        e.id in app.inboxSearchingIds -> CircularProgressIndicator(Modifier.padding(horizontal = 8.dp).size(icon), strokeWidth = 2.dp)
        e.playsOwnAudio || (e.isPlaylist && e.songs.isNotEmpty()) -> Box(Modifier.clip(CircleShape).background(c.secondaryContainer)) {
            RoundKey(YoinSymbols.PlayArrow, stringResource(Res.string.inbox_play), { app.inboxOpen(e) }, Modifier.testTag(InboxTags.play(e.id)), size = size, iconSize = icon, tint = c.onSecondaryContainer)
        }
        canAdd -> Box(Modifier.clip(CircleShape).background(c.secondaryContainer)) {
            RoundKey(YoinSymbols.LibraryAdd, stringResource(Res.string.inbox_add_to_library), { app.inboxAddToLibrary(e) }, Modifier.testTag(InboxTags.library(e.id)), size = size, iconSize = icon, tint = c.onSecondaryContainer)
        }
        match?.inLibrary == true -> Icon(YoinSymbols.LibraryAdded, stringResource(Res.string.inbox_match_in_library), Modifier.padding(horizontal = 10.dp).size(icon), tint = c.primary)
        match != null && !found && e.matchable -> RoundKey(YoinSymbols.Refresh, stringResource(Res.string.inbox_match_not_found), { scope.launch { app.inboxFind(e) } }, size = size, iconSize = icon)
        !found && e.linkUrl != null -> RoundKey(YoinSymbols.Launch, stringResource(Res.string.inbox_open_link), { app.openWebPage(e.linkUrl) }, size = size, iconSize = icon)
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
internal fun inboxCover(app: YoinApp, e: InboxEntryRecord): String? {
    val lib = app.library.value
    return when {
        e.coverRef != null && e.coverAccountId == app.store.data.value.activeAccount?.id && lib != null -> lib.coverUrl(e.coverRef, 160)
        e.coverRef != null -> com.gpo.yoin.desktop.image.ArtworkUrls.asUrl(e.coverRef, 160) ?: e.artworkUrl
        else -> e.artworkUrl
    }
}

/** The byline: a song's artist and album, else its kind and artist. */
@Composable
internal fun inboxByline(e: InboxEntryRecord): Pair<String, String?> = when {
    e.isAlbum -> stringResource(Res.string.inbox_kind_album) to e.artist
    e.isPlaylist -> stringResource(Res.string.inbox_kind_playlist) to e.artist
    e.isArtist -> stringResource(Res.string.inbox_kind_artist) to null
    else -> e.artist to e.album
}

/** Where it came from, as the row says it ("Spotify link", "Shared from Navidrome", "From text"…), and its glyph. */
@Composable
internal fun inboxOrigin(e: InboxEntryRecord): Pair<androidx.compose.ui.graphics.vector.ImageVector, String> = when (e.origin) {
    InboxEntries.ORIGIN_LINK -> YoinSymbols.Link to stringResource(Res.string.inbox_source_link, e.originService.orEmpty())
    InboxEntries.ORIGIN_SHARED -> YoinSymbols.Share to stringResource(Res.string.inbox_source_shared, e.originService.orEmpty())
    InboxEntries.ORIGIN_TEXT -> YoinSymbols.Playlist to stringResource(Res.string.inbox_source_text)
    InboxEntries.ORIGIN_FILE -> YoinSymbols.Folder to stringResource(Res.string.inbox_source_file)
    InboxEntries.ORIGIN_ADDED -> YoinSymbols.LibraryAdd to stringResource(Res.string.inbox_source_added)
    else -> YoinSymbols.Search to stringResource(Res.string.inbox_source_searched)
}

/** A link entry's title before its page was read: the link's host. */
internal fun displayTitle(e: InboxEntryRecord): String =
    e.title.ifBlank { e.linkUrl?.let { runCatching { java.net.URI(it).host }.getOrNull() } ?: e.linkUrl.orEmpty() }

/**
 * An opened song, album, playlist or link (Android's opened row, spanning the day): the cover (an album's or artist's opens
 * its page, #620), the title, the byline, where and when, then Archive, the one key, Play or Go to album, and Fold; under
 * it, where it is in each account ("In your accounts") when there is more than one.
 */
@Composable
private fun InboxOpenedRow(app: YoinApp, e: InboxEntryRecord, onFold: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val store by app.store.data.collectAsState()
    val match = app.inboxMatch(e)
    val found = match?.mediaId != null
    val cover = inboxCover(app, e)
    val showsMatches = e.matchable && store.accounts.size > 1
    val title = displayTitle(e)
    val goesToPage = found && (e.isAlbum || e.isArtist)
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 10.dp).testTag(InboxTags.row(e.id))
            .clip(YoinContainerShapes.Card).background(c.surfaceContainerLow)
            .contextMenu({ app.openMenu(it) }, inboxMenu(app, e, onFold)),
    ) {
        Row(Modifier.fillMaxWidth().desktopClickable(indication = null, onClick = onFold).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(if (goesToPage) Modifier.desktopClickable(indication = null, onClickLabel = title) { app.inboxOpen(e) } else Modifier) {
                BackdropArtwork(cover, kindOf(e), size = 72.dp)
            }
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row {
                    val (first, second) = inboxByline(e)
                    Text(first, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1)
                    second?.takeIf(String::isNotBlank)?.let { Text(" · $it", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant.copy(alpha = 0.72f), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
                Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    val (_, origin) = inboxOrigin(e)
                    Text(origin + " · ", style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant, maxLines = 1)
                    InboxMarkLine(app, e)
                }
            }
            RoundKey(YoinSymbols.Check, stringResource(Res.string.inbox_archive), { app.inboxArchive(e.id) }, Modifier.testTag(InboxTags.archive(e.id)), size = 36.dp, iconSize = 18.dp)
            InboxPrimaryAction(app, e)
            when {
                goesToPage -> RoundKey(
                    YoinSymbols.Launch, stringResource(if (e.isArtist) Res.string.menu_go_artist else Res.string.menu_go_album),
                    { app.inboxOpen(e) }, Modifier.testTag(InboxTags.go(e.id)), size = 40.dp, iconSize = 20.dp,
                )
                e.isSong && found && !e.playsOwnAudio -> RoundKey(YoinSymbols.PlayArrow, stringResource(Res.string.inbox_play), { app.inboxOpen(e) }, Modifier.testTag(InboxTags.go(e.id)), size = 40.dp, iconSize = 20.dp)
            }
            RoundKey(YoinSymbols.ChevronUp, stringResource(Res.string.inbox_piece_fold), onFold, Modifier.testTag(InboxTags.expand(e.id)), selected = true, size = 36.dp, iconSize = 18.dp)
        }
        if (showsMatches) MatchesPanel(app, e)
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
    Column(Modifier.fillMaxWidth().testTag(InboxTags.matches(e.id)).padding(start = 98.dp, end = 12.dp, bottom = 12.dp)) {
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

