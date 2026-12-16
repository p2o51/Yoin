package com.gpo.yoin.desktop.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.Route
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.AlbumLinkData
import com.gpo.yoin.desktop.data.AlbumLinkOption
import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.data.LinkedCopy
import com.gpo.yoin.desktop.data.StoreData
import com.gpo.yoin.desktop.data.TrackCollection
import com.gpo.yoin.desktop.image.CoverImage
import com.gpo.yoin.desktop.ported.component.ScrapbookColors
import com.gpo.yoin.desktop.ported.theme.YoinArtworkShapes
import com.gpo.yoin.desktop.ported.theme.YoinShapeTokens
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.album_link_action
import com.gpo.yoin.desktop.res.album_link_and
import com.gpo.yoin.desktop.res.album_link_dismiss
import com.gpo.yoin.desktop.res.album_link_done
import com.gpo.yoin.desktop.res.album_link_hint
import com.gpo.yoin.desktop.res.album_link_list
import com.gpo.yoin.desktop.res.album_link_menu
import com.gpo.yoin.desktop.res.album_link_notes
import com.gpo.yoin.desktop.res.album_link_picker_body
import com.gpo.yoin.desktop.res.album_link_picker_empty
import com.gpo.yoin.desktop.res.album_link_picker_likely
import com.gpo.yoin.desktop.res.album_link_picker_no_match
import com.gpo.yoin.desktop.res.album_link_picker_others
import com.gpo.yoin.desktop.res.album_link_picker_search
import com.gpo.yoin.desktop.res.album_link_picker_title
import com.gpo.yoin.desktop.res.album_link_plays
import com.gpo.yoin.desktop.res.album_link_rating
import com.gpo.yoin.desktop.res.album_link_ratings
import com.gpo.yoin.desktop.res.album_linked_line
import com.gpo.yoin.desktop.res.album_unlink
import com.gpo.yoin.desktop.res.album_unlink_done
import com.gpo.yoin.shared.albumlink.AlbumLinkMatch
import com.gpo.yoin.shared.albumlink.YoinAlbumLinks
import com.gpo.yoin.symbols.YoinSymbols
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/*
 * Album links on the scrapbook (Android ScrapLinkHint / ScrapLinkedLine / AlbumLinkPickerSheet, owner 2026-11-29):
 * the hint when your records sit on another copy of this album, the line naming the copies linked to it with Unlink,
 * and Link to…, a list of the albums you left records on. Nothing merges: each copy keeps its own records.
 */

object AlbumLinkTags {
    const val HINT = "album.link.hint"
    const val LINK = "album.link.link"
    const val DISMISS = "album.link.dismiss"
    const val LINKED = "album.link.linked"
    const val UNLINK = "album.link.unlink"
    const val OPEN_PICKER = "album.link.open"
    const val PICKER = "album.link.picker"
    fun row(macId: String) = "album.link.row.$macId"
}

/** The songs of the copies [head] is linked to (each read like any album page; a copy that can't be read has none). */
suspend fun YoinApp.linkedCopies(head: com.gpo.yoin.desktop.data.LibraryItem, d: StoreData = store.data.value): List<LinkedCopy> =
    AlbumLinkData.linkedTo(d, head).map { ref ->
        val macId = com.gpo.yoin.desktop.data.macAlbumId(head.source, ref.albumId)
        val tracks = try {
            loadDetail<TrackCollection>(ItemKind.ALBUM, macId).await().tracks
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
        LinkedCopy(head.source, macId, tracks)
    }

/**
 * [stored] as [c]'s page shows it: the linked copies' song scores and notes, album notes, About, score and review laid
 * on ([AlbumLinkData.view], Android's linked scrapbook). [stored] itself until the copies' songs are read.
 */
@Composable
fun rememberLinkedStore(app: YoinApp, c: TrackCollection, stored: StoreData): StoreData {
    val linked = remember(stored.albumLinks, stored.accounts, stored.activeAccountId, c.head) { AlbumLinkData.linkedTo(stored, c.head) }
    val copies by androidx.compose.runtime.produceState(emptyList<LinkedCopy>(), linked, c.head) {
        value = if (linked.isEmpty()) emptyList() else app.linkedCopies(c.head, stored)
    }
    return remember(stored, c, copies) { AlbumLinkData.view(stored, c.head, c.tracks, copies) }
}

/** What the listener left on a copy, as words: "3 notes and a rating" ([list] = false), or "3 notes · a rating". */
@Composable
fun albumLinkRecords(notes: Int, ratings: Int, plays: Int, list: Boolean = false): String {
    val parts = buildList {
        if (notes > 0) add(pluralStringResource(Res.plurals.album_link_notes, notes, notes))
        if (ratings == 1) add(stringResource(Res.string.album_link_rating))
        if (ratings > 1) add(pluralStringResource(Res.plurals.album_link_ratings, ratings, ratings))
        if (plays > 0) add(pluralStringResource(Res.plurals.album_link_plays, plays, plays))
    }
    if (list) return parts.joinToString(" · ")
    return when (parts.size) {
        0 -> ""
        1 -> parts.single()
        else -> {
            var head = parts.first()
            parts.drop(1).dropLast(1).forEach { head = stringResource(Res.string.album_link_list, head, it) }
            stringResource(Res.string.album_link_and, head, parts.last())
        }
    }
}

/** The album's links on its scrapbook: the hint, the linked line with Unlink, and Link to…. Nothing off an album. */
@Composable
fun AlbumLinkPiece(app: YoinApp, c: TrackCollection, colors: ScrapbookColors, modifier: Modifier = Modifier) {
    // The album's own records (not the page's view with the linked copies laid on): the hint asks only on an empty copy.
    val store by app.store.data.collectAsState()
    val head = c.head
    if (head.kind != ItemKind.ALBUM || store.accountFor(head.source) == null) return
    val source = head.source
    val current = remember(head.source, head.id) { AlbumLinkData.refOf(head) }
    val edges = remember(store.albumLinks, store.accounts, store.activeAccountId, source) { AlbumLinkData.edges(store, source) }
    val options = remember(store.plays, store.notes, store.albumNotes, store.albumRatings, store.localRatings, store.accounts, store.activeAccountId, source) {
        AlbumLinkData.options(store, source)
    }
    val copy = remember(c) { AlbumLinkData.copyOf(c) }
    val titles = remember(c.tracks) { c.tracks.map { it.track.title } }
    val linked = remember(edges, current) { YoinAlbumLinks.linkedTo(edges, current) }
    val mine = options.firstOrNull { it.ref == current }
    val hint = remember(options, edges, current, copy, titles, mine) {
        if (linked.isNotEmpty() || (mine != null && !mine.isEmpty)) {
            null
        } else {
            YoinAlbumLinks.suggest(current, copy, titles, options.map { it.candidate }, edges)
                ?.let { pick -> options.firstOrNull { it.ref == pick.candidate.ref } }
        }
    }
    var picking by remember(head.key) { mutableStateOf(false) }
    val linkedDone = stringResource(Res.string.album_link_done)
    val unlinkDone = stringResource(Res.string.album_unlink_done)
    fun link(other: AlbumLinkOption) {
        app.store.update { AlbumLinkData.link(it, source, current, other.ref, System.currentTimeMillis()) }
        app.showSnack(linkedDone)
    }

    Column(modifier.widthIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        hint?.let { other ->
            LinkHint(other, colors, onLink = { link(other) }) {
                app.store.update { AlbumLinkData.dismiss(it, source, current, other.ref, System.currentTimeMillis()) }
            }
        }
        if (linked.isNotEmpty()) {
            val names = linked.map { ref -> options.firstOrNull { it.ref == ref }?.name ?: ref.albumId }
            val separator = if (java.util.Locale.getDefault().language == "zh") "、" else ", "
            val openable = linked.mapNotNull { ref -> options.firstOrNull { it.ref == ref } }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.testTag(AlbumLinkTags.LINKED)) {
                Row(
                    Modifier.weight(1f, fill = false).clip(RoundedCornerShape(8.dp))
                        .then(
                            if (openable.size == 1) {
                                Modifier.pointerHoverIcon(PointerIcon.Hand).clickable { app.nav.go(Route.Album(openable.single().macId, source, scrapbook = true)) }
                            } else {
                                Modifier
                            },
                        )
                        .padding(horizontal = 4.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(YoinSymbols.Link, null, tint = colors.muted, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        stringResource(Res.string.album_linked_line, names.joinToString(separator)),
                        style = MaterialTheme.typography.bodySmall, color = colors.muted, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                    if (openable.size == 1) Icon(YoinSymbols.ChevronRight, null, tint = colors.muted, modifier = Modifier.size(14.dp))
                }
                QuietButton(stringResource(Res.string.album_unlink), colors, Modifier.testTag(AlbumLinkTags.UNLINK)) {
                    app.store.update { AlbumLinkData.unlink(it, source, current, System.currentTimeMillis()) }
                    app.showSnack(unlinkDone)
                }
            }
        }
        if (!picking) {
            QuietButton(stringResource(Res.string.album_link_menu), colors, Modifier.testTag(AlbumLinkTags.OPEN_PICKER), icon = true) { picking = true }
        } else {
            LinkPicker(app, options, current, copy, titles, edges, colors, onPick = { link(it); picking = false }) { picking = false }
        }
    }
}

@Composable
private fun LinkHint(other: AlbumLinkOption, colors: ScrapbookColors, onLink: () -> Unit, onDismiss: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().testTag(AlbumLinkTags.HINT)
            .drawBehind {
                drawRoundRect(
                    colors.outline, cornerRadius = CornerRadius(6.dp.toPx()),
                    style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))),
                )
            }
            .padding(start = 18.dp, end = 12.dp, top = 16.dp, bottom = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Icon(YoinSymbols.Link, null, tint = colors.muted, modifier = Modifier.padding(top = 2.dp).size(18.dp))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(Res.string.album_link_hint, albumLinkRecords(other.notes, other.ratings, other.plays)),
                    style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    listOfNotNull(other.name, other.artist.takeIf(String::isNotBlank)).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = colors.muted, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
            QuietButton(stringResource(Res.string.album_link_dismiss), colors, Modifier.testTag(AlbumLinkTags.DISMISS), onClick = onDismiss)
            Box(
                Modifier.clip(YoinShapeTokens.Full).background(colors.ink).pointerHoverIcon(PointerIcon.Hand).clickable(onClick = onLink)
                    .padding(horizontal = 16.dp, vertical = 8.dp).testTag(AlbumLinkTags.LINK),
            ) {
                Text(stringResource(Res.string.album_link_action), style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold), color = colors.onInk)
            }
        }
    }
}

@Composable
private fun QuietButton(label: String, colors: ScrapbookColors, modifier: Modifier = Modifier, icon: Boolean = false, onClick: () -> Unit) {
    Row(
        modifier.clip(YoinShapeTokens.Full).pointerHoverIcon(PointerIcon.Hand).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon) {
            Icon(YoinSymbols.Link, null, tint = colors.muted, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(label, style = MaterialTheme.typography.labelLarge, color = colors.muted)
    }
}

/** Link to…: the albums you left records on, likely matches first, with a search field (Android's picker sheet). */
@Composable
private fun LinkPicker(
    app: YoinApp,
    options: List<AlbumLinkOption>,
    current: com.gpo.yoin.shared.albumlink.AlbumRef,
    copy: com.gpo.yoin.shared.release.AlbumCopy,
    titles: List<String>,
    edges: List<com.gpo.yoin.shared.albumlink.AlbumLinkEdge>,
    colors: ScrapbookColors,
    onPick: (AlbumLinkOption) -> Unit,
    onClose: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    var query by remember { mutableStateOf("") }
    val rows = remember(options, edges, query, copy, titles) {
        YoinAlbumLinks.pickerRows(current, copy, titles, options.map { it.candidate }, edges, query)
            .mapNotNull { pick -> options.firstOrNull { it.ref == pick.candidate.ref }?.let { it to (pick.match != AlbumLinkMatch.Other) } }
    }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.surfaceContainerHigh).padding(vertical = 12.dp).testTag(AlbumLinkTags.PICKER),
    ) {
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(Res.string.album_link_picker_title), style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = c.onSurface, modifier = Modifier.weight(1f))
            Icon(
                YoinSymbols.Close, null, tint = c.onSurfaceVariant,
                modifier = Modifier.size(28.dp).clip(YoinShapeTokens.Full).pointerHoverIcon(PointerIcon.Hand).clickable(onClick = onClose).padding(5.dp),
            )
        }
        Text(stringResource(Res.string.album_link_picker_body), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        Box(
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().clip(YoinShapeTokens.Full).background(c.surfaceContainerHighest)
                .padding(horizontal = 14.dp, vertical = 8.dp),
        ) {
            if (query.isEmpty()) Text(stringResource(Res.string.album_link_picker_search), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
            BasicTextField(
                query, { query = it }, singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = c.onSurface),
                cursorBrush = SolidColor(c.primary),
                modifier = Modifier.fillMaxWidth().onFocusChanged { app.typing = it.isFocused },
            )
        }
        if (rows.isEmpty()) {
            Text(
                stringResource(if (query.isBlank()) Res.string.album_link_picker_empty else Res.string.album_link_picker_no_match),
                style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant, modifier = Modifier.padding(16.dp),
            )
        } else {
            val likely = rows.filter { it.second }.map { it.first }
            val others = rows.filterNot { it.second }.map { it.first }
            Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                if (likely.isNotEmpty()) {
                    Section(stringResource(Res.string.album_link_picker_likely))
                    likely.forEach { PickerRow(app, it) { onPick(it) } }
                }
                if (others.isNotEmpty()) {
                    Section(stringResource(Res.string.album_link_picker_others))
                    others.forEach { PickerRow(app, it) { onPick(it) } }
                }
            }
        }
    }
}

@Composable
private fun Section(label: String) {
    Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 16.dp, top = 10.dp, bottom = 4.dp))
}

@Composable
private fun PickerRow(app: YoinApp, o: AlbumLinkOption, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val lib = app.library.value?.takeIf { it.source == sourceOf(o) }
    Row(
        Modifier.fillMaxWidth().pointerHoverIcon(PointerIcon.Hand).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 6.dp)
            .testTag(AlbumLinkTags.row(o.macId)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(40.dp).clip(YoinArtworkShapes.Thumb).background(c.surfaceVariant), contentAlignment = Alignment.Center) {
            val url = o.coverRef?.let { lib?.coverUrl(it, 80) }
            if (url != null) CoverImage(url, Modifier.size(40.dp), YoinArtworkShapes.Thumb, requestSize = 80.dp) else Icon(YoinSymbols.Album, null, tint = c.onSurfaceVariant, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            Text(o.name, style = MaterialTheme.typography.bodyMedium, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (o.artist.isNotBlank()) Text(o.artist, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(albumLinkRecords(o.notes, o.ratings, o.plays, list = true), style = MaterialTheme.typography.bodySmall, color = c.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private fun sourceOf(o: AlbumLinkOption) = com.gpo.yoin.desktop.data.sourceOfProvider(o.ref.provider)
