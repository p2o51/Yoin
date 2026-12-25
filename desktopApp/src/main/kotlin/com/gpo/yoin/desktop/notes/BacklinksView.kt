package com.gpo.yoin.desktop.notes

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.TrackCollection
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.data.androidAlbumId
import com.gpo.yoin.desktop.data.androidSongId
import com.gpo.yoin.desktop.data.provider
import com.gpo.yoin.desktop.image.ArtworkUrls
import com.gpo.yoin.desktop.image.CoverImage
import com.gpo.yoin.desktop.pages.shortDate
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.backlink_album_note
import com.gpo.yoin.desktop.res.backlink_review
import com.gpo.yoin.desktop.res.backlink_song_note
import com.gpo.yoin.desktop.res.backlinks_count
import com.gpo.yoin.desktop.res.backlinks_title
import com.gpo.yoin.desktop.res.mention_in_account
import com.gpo.yoin.shared.notes.MentionKind
import com.gpo.yoin.shared.notes.NoteBacklinkKind
import com.gpo.yoin.shared.notes.NoteBacklinkTarget
import com.gpo.yoin.shared.notes.NoteBacklinkTrack
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.formatTrackDurationMs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/*
 * 被提及 / Mentioned in (Android AlbumScrapbookNotes' BacklinksSection): every note, album note and review on this Mac
 * that names the album (or one of its songs) or the song, as clippings — the place's cover and name, what it is, the
 * moment and the day, the words around the mention with the name lit — newest first. A click opens where it was
 * written (another account's after asking to switch).
 */

object BacklinkTags {
    const val SECTION = "backlinks"
    fun row(i: Int) = "backlinks.row.$i"
}

/** The album page's 被提及 target: the album and its songs, by Android's ids. */
fun albumBacklinkTarget(c: TrackCollection): NoteBacklinkTarget.Album {
    val source = c.head.source
    val provider = source.provider()
    return NoteBacklinkTarget.Album(
        provider, androidAlbumId(source, c.head.id), c.head.title, c.head.subtitle,
        c.tracks.map { NoteBacklinkTrack(provider, androidSongId(source, it.track.id), it.track.title, it.track.artist) },
    )
}

/** A song's 被提及 target, by Android's ids. */
fun trackBacklinkTarget(t: TrackItem): NoteBacklinkTarget.Track =
    NoteBacklinkTarget.Track(t.track.source.provider(), androidSongId(t.track.source, t.track.id), t.track.title, t.track.artist, t.track.album)

/**
 * The 被提及 list for [target], read off the UI thread and again whenever the store changes. The target is the
 * account [target]'s service belongs to (the one in use, else the first of its kind).
 */
@Composable
fun rememberBacklinks(app: YoinApp, target: NoteBacklinkTarget): List<DeskBacklink> {
    val store by app.store.data.collectAsState()
    val mentions = app.noteMentions
    val links by produceState(emptyList<DeskBacklink>(), store, target) {
        val source = com.gpo.yoin.desktop.data.sourceOfProvider(target.provider)
        val account = source?.let(store::accountFor)
        val key = account?.let(mentions::keyOf)
        value = withContext(Dispatchers.Default) {
            findDeskBacklinks(store, target, account?.id, key, BacklinkLookup.fromPlays(store))
        }
    }
    return links
}

/**
 * The 被提及 section: the At badge, "Mentioned in" and the count, then a clipping per place. Nothing when [links] is
 * empty. [ink] is the page's accent (the scrapbook's album ink; the panel's primary), [paper] the clippings' fill.
 */
@Composable
fun BacklinksSection(
    app: YoinApp,
    links: List<DeskBacklink>,
    ink: Color,
    paper: Color,
    onPaper: Color,
    modifier: Modifier = Modifier,
) {
    if (links.isEmpty()) return
    Column(modifier.testTag(BacklinkTags.SECTION), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(26.dp).clip(RoundedCornerShape(9.dp)).background(ink), contentAlignment = Alignment.Center) {
                Icon(YoinSymbols.At, null, Modifier.size(16.dp), tint = paper)
            }
            Spacer(Modifier.width(8.dp))
            Text(stringResource(Res.string.backlinks_title), style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = onPaper)
            Spacer(Modifier.width(8.dp))
            Text(pluralStringResource(Res.plurals.backlinks_count, links.size, links.size), style = MaterialTheme.typography.labelMedium, color = onPaper.copy(alpha = 0.6f))
        }
        links.forEachIndexed { i, link -> BacklinkClipping(app, link, ink, paper, onPaper, Modifier.testTag(BacklinkTags.row(i))) }
    }
}

@Composable
private fun BacklinkClipping(app: YoinApp, link: DeskBacklink, ink: Color, paper: Color, onPaper: Color, modifier: Modifier = Modifier) {
    val place = link.writing.payload
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val store by app.store.data.collectAsState()
    val elsewhere = link.writing.elsewhere
    val inUse = !elsewhere && store.activeAccount?.kind?.source() == place.source
    val cover = place.coverRef?.let { ref -> (if (inUse) app.library.value?.coverUrl(ref, 120) else null) ?: ArtworkUrls.asUrl(ref, 120) }
    val kind = stringResource(
        when (link.writing.kind) {
            NoteBacklinkKind.SongNote -> Res.string.backlink_song_note
            NoteBacklinkKind.AlbumNote -> Res.string.backlink_album_note
            NoteBacklinkKind.Review -> Res.string.backlink_review
        },
    )
    val account = if (elsewhere) store.accounts.firstOrNull { it.id == place.accountId }?.label else null
    val meta = listOfNotNull(
        kind,
        place.positionMs?.let { formatTrackDurationMs(it, hours = true) },
        shortDate(link.writing.at),
        account?.let { stringResource(Res.string.mention_in_account, it) },
    ).joinToString(" · ")
    val snippet = remember(link, ink) {
        buildAnnotatedString {
            append(link.snippet)
            link.marks.forEach { r ->
                val end = (r.last + 1).coerceAtMost(link.snippet.length)
                if (r.first in 0 until end) addStyle(SpanStyle(color = ink, fontWeight = FontWeight.SemiBold), r.first, end)
            }
        }
    }
    val songNote = link.writing.kind == NoteBacklinkKind.SongNote
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (hovered) lerp(paper, ink, 0.06f) else paper)
            .hoverable(source).pointerHoverIcon(PointerIcon.Hand)
            .clickable(source, null) { app.noteMentions.openBacklink(link) }
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoverImage(cover, Modifier.size(44.dp), RoundedCornerShape(8.dp), requestSize = 88.dp, fallbackIcon = (if (songNote) MentionKind.Track else MentionKind.Album).symbol())
        Column(Modifier.weight(1f).padding(start = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (place.title.isNotBlank()) {
                Text(place.title, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = onPaper, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(meta, style = MaterialTheme.typography.labelSmall, color = onPaper.copy(alpha = 0.65f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(snippet, style = MaterialTheme.typography.bodySmall, color = onPaper.copy(alpha = 0.9f), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Icon(YoinSymbols.ChevronRight, null, Modifier.size(18.dp), tint = onPaper.copy(alpha = 0.5f))
    }
}

private fun lerp(a: Color, b: Color, t: Float) = androidx.compose.ui.graphics.lerp(a, b, t)

/** A song or album's 被提及 for the Note panel's foot: the section with the panel's colours, under [title]'s notes. */
@Composable
fun TrackBacklinks(app: YoinApp, item: TrackItem, modifier: Modifier = Modifier) {
    val target = remember(item.key) { trackBacklinkTarget(item) }
    val links = rememberBacklinks(app, target)
    val c = MaterialTheme.colorScheme
    BacklinksSection(app, links, c.primary, c.surfaceContainerHigh, c.onSurface, modifier)
}

/** The scrapbook's 被提及, in its colours. */
@Composable
fun AlbumBacklinks(app: YoinApp, c: TrackCollection, ink: Color, paper: Color, onPaper: Color, modifier: Modifier = Modifier) {
    val target = remember(c.head.key, c.tracks.size) { albumBacklinkTarget(c) }
    val links = rememberBacklinks(app, target)
    BacklinksSection(app, links, ink, paper, onPaper, modifier)
}
