package com.gpo.yoin.desktop.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.SongAboutKey
import com.gpo.yoin.desktop.data.SongAboutRecord
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.data.forSong
import com.gpo.yoin.shared.nowplaying.YoinAboutLink
import com.gpo.yoin.shared.nowplaying.YoinAboutLinks
import com.gpo.yoin.ui.theme.YoinShapeTokens
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.about_composer
import com.gpo.yoin.desktop.res.about_lyricist
import com.gpo.yoin.desktop.res.about_producer
import com.gpo.yoin.desktop.res.share_about_creation_location
import com.gpo.yoin.desktop.res.share_about_creation_time
import com.gpo.yoin.desktop.share.shareBold
import com.gpo.yoin.shared.share.YoinShareCards
import com.gpo.yoin.symbols.YoinSymbols
import org.jetbrains.compose.resources.stringResource

object PhoneSongAboutTags {
    const val SECTION = "about.phone"
    fun link(site: String) = "about.phone.$site"
}

/**
 * The phone's About for [item] under its receipt (cloud sync's `song_about`, read only): the AI's credits it found,
 * its review (ending in the song's links to other sites, YOI-154, YOI-169), the questions asked and their answers, and your own entries.
 * Nothing when the phone wrote none.
 */
@Composable
fun PhoneSongAbout(app: YoinApp, item: TrackItem, modifier: Modifier = Modifier) {
    val store by app.store.data.collectAsState()
    val t = item.track
    val rows = remember(store.songAbouts, t.title, t.artist, t.album) {
        store.songAbouts.forSong(SongAboutKey.of(t.title, t.artist, t.album))
    }
    if (rows.isEmpty()) return
    val labels = mapOf(
        YoinShareCards.CANON_LYRICIST to stringResource(Res.string.about_lyricist),
        YoinShareCards.CANON_COMPOSER to stringResource(Res.string.about_composer),
        YoinShareCards.CANON_PRODUCER to stringResource(Res.string.about_producer),
        YoinShareCards.CANON_CREATION_TIME to stringResource(Res.string.share_about_creation_time),
        YoinShareCards.CANON_CREATION_LOCATION to stringResource(Res.string.share_about_creation_location),
    )
    val canonical = rows.filter { it.kind == YoinShareCards.KIND_CANONICAL }
    val facts = canonical.filter { it.entryKey in labels }.sortedBy { labels.keys.indexOf(it.entryKey) }
    val review = canonical.firstOrNull { it.entryKey == YoinShareCards.CANON_REVIEW }
    val asks = rows.filter { it.kind == YoinShareCards.KIND_ASK || it.kind == YoinShareCards.KIND_OWN }.sortedBy { it.createdAt }
    val c = MaterialTheme.colorScheme
    Column(
        modifier.fillMaxWidth().padding(top = 16.dp).clip(RoundedCornerShape(16.dp)).background(c.tertiaryContainer.copy(alpha = 0.45f))
            .padding(16.dp).testTag(PhoneSongAboutTags.SECTION),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        facts.forEach { r ->
            Row {
                Text(labels.getValue(r.entryKey), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, modifier = Modifier.width(96.dp))
                Text(shareBold(r.answerText.trim()), style = MaterialTheme.typography.bodySmall, color = c.onSurface, modifier = Modifier.weight(1f))
            }
        }
        review?.let { r ->
            val language = Locale.current.language
            val links = remember(t.title, t.artist, language) { YoinAboutLinks.forSong(t.title, t.artist, language) }
            Column {
                Entry("", r)
                if (links.isNotEmpty()) {
                    FlowRow(
                        Modifier.padding(top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) { links.forEach { link -> AboutLinkText(link) { app.openWebPage(link.url) } } }
                }
            }
        }
        asks.forEach { Entry(it.titleText?.takeIf(String::isNotBlank) ?: it.promptText.orEmpty(), it) }
    }
}

/**
 * One of Android's links under the 关于 paragraph (AboutParagraphSection): labelLarge in the primary, the pointer's wash rounded.
 * Its ↗ is drawn from the symbols: as text, macOS shows that character as an emoji tile.
 */
@Composable
private fun AboutLinkText(link: YoinAboutLink, onOpen: () -> Unit) {
    val ink = MaterialTheme.colorScheme.primary
    Row(
        Modifier.clip(YoinShapeTokens.Small)
            .desktopClickable(fire = ClickFire.Release, focusShape = YoinShapeTokens.Small, onClick = onOpen)
            .testTag(PhoneSongAboutTags.link(link.id)),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(link.name, style = MaterialTheme.typography.labelLarge, color = ink)
        Icon(YoinSymbols.NorthWest, contentDescription = null, tint = ink, modifier = Modifier.size(16.dp).graphicsLayer { scaleX = -1f })
    }
}

@Composable
private fun Entry(heading: String, row: SongAboutRecord) {
    Column {
        if (heading.isNotBlank()) {
            Text(heading, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurface)
        }
        Text(
            shareBold(row.answerText.trim()),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = if (heading.isNotBlank()) Modifier.padding(top = 2.dp) else Modifier,
        )
    }
}
