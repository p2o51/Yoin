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
import org.jetbrains.compose.resources.stringResource

object InboxTags {
    const val FIELD = "inbox.field"
    const val RESULTS = "inbox.results"
    const val LIST = "inbox.list"
    fun add(key: String) = "inbox.add.$key"
    fun row(id: String) = "inbox.row.$id"
    fun library(id: String) = "inbox.library.$id"
    fun archive(id: String) = "inbox.archive.$id"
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

/**
 * The Inbox (Mac 0.8 WP17; Android `InboxPane`): Add to Inbox as a search field at the top (the account in use's songs and
 * albums; each hit adds with Undo, "In your Inbox" once listed — Android's "+" sheet, without the barcode scan), the count
 * against the free Inbox's ten, then the entries, newest first: the cover on its shape (song circle, album bun), the title,
 * the byline, "Searched · 12 min ago", and Add to Library where the account in use has it (Android's swipe left), else a
 * search again; hover shows Archive (Android's swipe right). A click opens the album or plays the song; right-click has both.
 */
@Composable
fun InboxPane(app: YoinApp) {
    val store by app.store.data.collectAsState()
    var query by remember { mutableStateOf("") }
    val lib = app.library.value
    val hits by produceState<SearchHits?>(null, query, lib) {
        value = null
        val q = query.trim()
        if (q.length < 2 || lib == null) return@produceState
        delay(250)
        value = runCatching { lib.search(q) }.getOrNull() ?: SearchHits()
    }
    val entries = remember(store.inbox) { InboxEntries.listed(store.inbox) }
    // Entries never looked for in the account in use are looked for once (Android `matchMissing`).
    LaunchedEffect(entries.map { it.id }, store.activeAccount?.id) {
        entries.filter { app.inboxMatch(it) == null }.forEach { app.inboxFind(it) }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 32.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.width(420.dp).height(44.dp).clip(YoinShapeTokens.Full).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(YoinSymbols.Add, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Box(Modifier.padding(start = 10.dp).weight(1f)) {
                    if (query.isEmpty()) Text(stringResource(Res.string.inbox_sheet_search_hint), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    BasicTextField(
                        query, { query = it }, singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier.fillMaxWidth().testTag(InboxTags.FIELD).onFocusChanged { app.typing = it.isFocused },
                    )
                }
                if (query.isNotEmpty()) RoundKey(YoinSymbols.Close, stringResource(Res.string.queue_clear), { query = "" }, size = 28.dp, iconSize = 16.dp)
            }
            Spacer(Modifier.weight(1f))
            val countCd = stringResource(Res.string.inbox_footnote_count_cd, entries.size, InboxEntries.FREE_LIMIT)
            Text(
                stringResource(Res.string.inbox_footnote_count, entries.size, InboxEntries.FREE_LIMIT),
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp).semantics { contentDescription = countCd },
            )
        }
        AnimatedVisibility(query.trim().length >= 2, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            InboxResults(app, hits)
        }
        Spacer(Modifier.height(16.dp))
        if (entries.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(stringResource(Res.string.inbox_empty), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            return@Column
        }
        val pageGrid = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
        Box(Modifier.weight(1f, fill = false)) {
        LazyVerticalGrid(GridCells.Adaptive(340.dp), Modifier.testTag(InboxTags.LIST), state = pageGrid, contentPadding = PaddingValues(bottom = 32.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(entries, key = { it.id }) { e -> InboxRow(app, e, itemPlacement()) }
        }
        FittedScrollbar(pageGrid)
        }
        if (entries.size >= InboxEntries.FREE_LIMIT) {
            Text(stringResource(Res.string.inbox_full_body, InboxEntries.FREE_LIMIT), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 16.dp))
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun InboxRow(app: YoinApp, e: InboxEntryRecord, modifier: Modifier) {
    val c = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val match = app.inboxMatch(e)
    val found = match?.mediaId != null
    val searching = e.id in app.inboxSearchingIds
    val lib = app.library.value
    val cover = when {
        e.coverRef == null -> null
        e.coverAccountId == app.store.data.value.activeAccount?.id && lib != null -> lib.coverUrl(e.coverRef, 160)
        else -> com.gpo.yoin.desktop.image.ArtworkUrls.asUrl(e.coverRef, 160)
    }
    val canAdd = found && app.inboxCanAddToLibrary(e) && match?.inLibrary != true
    val addLabel = stringResource(Res.string.inbox_add_to_library)
    val archiveLabel = stringResource(Res.string.inbox_archive)
    Row(
        modifier.fillMaxWidth().testTag(InboxTags.row(e.id)).clip(RoundedCornerShape(18.dp)).hoverable(source)
            .background(if (hovered) c.onSurface.copy(alpha = 0.05f) else androidx.compose.ui.graphics.Color.Transparent)
            .contextMenu({ app.openMenu(it) }) { at ->
                MenuSpec(
                    at, MenuHeader(cover, e.title, e.artist),
                    listOf(
                        listOfNotNull(MenuAction(YoinSymbols.LibraryAdd, addLabel) { app.inboxAddToLibrary(e) }.takeIf { canAdd }),
                        listOf(MenuAction(YoinSymbols.Check, archiveLabel) { app.inboxArchive(e.id) }),
                    ).filter { it.isNotEmpty() },
                )
            }
            // YOI-61: one action, on the press (the click and the double-click did the same thing).
            .then(if (found) Modifier.desktopClickable(indication = null) { app.inboxOpen(e) } else Modifier)
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BackdropArtwork(cover, if (e.isAlbum) ItemKind.ALBUM else ItemKind.SONG, size = 64.dp)
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(e.title, style = MaterialTheme.typography.titleMedium, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row {
                val first = if (e.isAlbum) stringResource(Res.string.inbox_kind_album) else e.artist
                val second = if (e.isAlbum) e.artist else e.album
                Text(first, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1)
                second?.takeIf(String::isNotBlank)?.let { Text(" · $it", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant.copy(alpha = 0.72f), maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(YoinSymbols.Search, null, Modifier.size(13.dp), tint = c.onSurfaceVariant)
                Text(
                    "  " + stringResource(Res.string.inbox_source_searched) + " · " + inboxAge(e.listedAt, app.clock()) + when {
                        searching -> " · " + stringResource(Res.string.inbox_match_searching)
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
            canAdd -> Box(Modifier.clip(CircleShape).background(c.secondaryContainer)) {
                RoundKey(YoinSymbols.LibraryAdd, addLabel, { app.inboxAddToLibrary(e) }, Modifier.testTag(InboxTags.library(e.id)), size = 40.dp, iconSize = 20.dp, tint = c.onSecondaryContainer)
            }
            match?.inLibrary == true -> Icon(YoinSymbols.LibraryAdded, stringResource(Res.string.inbox_match_in_library), Modifier.padding(horizontal = 10.dp).size(20.dp), tint = c.primary)
            match != null && !found -> RoundKey(YoinSymbols.Refresh, stringResource(Res.string.inbox_match_not_found), { scope.launchFind(app, e) }, size = 40.dp, iconSize = 20.dp)
        }
    }
}

private fun kotlinx.coroutines.CoroutineScope.launchFind(app: YoinApp, e: InboxEntryRecord) {
    launch { app.inboxFind(e) }
}
