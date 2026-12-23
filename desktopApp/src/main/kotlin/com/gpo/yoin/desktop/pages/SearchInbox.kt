package com.gpo.yoin.desktop.pages

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.app.revealInInbox
import com.gpo.yoin.desktop.data.InboxEntries
import com.gpo.yoin.desktop.data.InboxEntryRecord
import com.gpo.yoin.desktop.image.CoverImage
import com.gpo.yoin.desktop.ported.theme.YoinArtworkShapes
import com.gpo.yoin.desktop.shell.desktopClickable
import com.gpo.yoin.shared.search.SearchFragment
import com.gpo.yoin.symbols.YoinSymbols

/*
 * The Inbox in Search (YOI-97, Android's Inbox section of All): the Inbox has no search of its own, so what it keeps is
 * found here with everything else — by title, artist, album, where it came from, the songs on a picture, or the words
 * read in a picture (:shared `InboxWords`, the same reading as Android's full-text index), the line they were on lit.
 * A hit opens where it is kept ([revealInInbox]): the Library full screen on its Inbox, the entry opened there.
 */

/** What [query] finds in the Inbox: listed entries first, then (where the Inbox keeps them, [archive]) archived ones. */
internal fun inboxSearchHits(all: List<InboxEntryRecord>, query: String, archive: Boolean = InboxEntries.unlimited): List<InboxEntryRecord> {
    if (query.isBlank()) return emptyList()
    val listed = InboxEntries.search(all, query)
    val archived = if (archive) InboxEntries.searchArchived(all, query) else emptyList()
    return (listed + archived).distinctBy { it.id }
}

/** How many Inbox hits All shows before Show all (as notes and memories). */
const val SEARCH_ALL_INBOX = 6

/** The Inbox's hits, one row each as Search's song rows are: a picture or cover, the name, and the line of its words that holds [query] or its byline. */
@Composable
internal fun InboxHitRows(app: YoinApp, hits: List<InboxEntryRecord>, query: String, modifier: Modifier = Modifier) {
    Column(modifier.testTag(SearchTags.INBOX)) {
        hits.forEach { e -> InboxHitRow(app, e, query) }
    }
}

@Composable
private fun InboxHitRow(app: YoinApp, e: InboxEntryRecord, query: String) {
    val c = MaterialTheme.colorScheme
    val image = e.image
    val name = if (image != null && e.title.isBlank()) imageName(image) else displayTitle(e)
    val snippet = remember(e, query) { InboxEntries.snippet(e, query) }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).testTag(SearchTags.inboxHit(e.id))
            .desktopClickable(onClickLabel = name) { app.revealInInbox(e.id) }
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (image != null) {
            InboxPicture(image.fileUrl, name, Modifier.size(44.dp).clip(YoinArtworkShapes.Thumb))
        } else {
            CoverImage(inboxCover(app, e), Modifier.size(44.dp), YoinArtworkShapes.Thumb, requestSize = 88.dp, fallbackIcon = YoinSymbols.MusicNote, letterName = inboxLetterName(e))
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(
                highlight(name, query), color = c.onSurface, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (snippet != null) {
                InboxWordsLine(snippet)
            } else {
                val (first, second) = inboxByline(e)
                Text(
                    listOfNotNull(first.ifBlank { null }, second?.ifBlank { null }).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** The line of a picture's words that holds the query, the hit lit as Search lights a note's words; two lines at most. */
@Composable
private fun InboxWordsLine(snippet: SearchFragment) {
    val c = MaterialTheme.colorScheme
    val text = remember(snippet, c) {
        buildAnnotatedString {
            append(snippet.text)
            val hit = snippet.highlight
            if (!hit.isEmpty() && hit.last < snippet.text.length) {
                addStyle(SpanStyle(color = c.onTertiaryContainer, background = c.tertiaryContainer, fontWeight = FontWeight.SemiBold), hit.first, hit.last + 1)
            }
        }
    }
    Text(text, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
}
