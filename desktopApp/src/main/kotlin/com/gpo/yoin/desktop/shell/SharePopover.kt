package com.gpo.yoin.desktop.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.Anchors
import com.gpo.yoin.desktop.app.PopKey
import com.gpo.yoin.desktop.app.Popover
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.ItemKind
import com.gpo.yoin.desktop.data.TrackCollection
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.data.albumTideCode
import com.gpo.yoin.desktop.data.shareSong
import com.gpo.yoin.desktop.pages.linkedCopies
import com.gpo.yoin.desktop.image.CoverImages
import com.gpo.yoin.desktop.ported.component.albumCreditLabels
import com.gpo.yoin.desktop.share.LocalShareTideCode
import com.gpo.yoin.desktop.theme.LocalYoinDark
import com.gpo.yoin.ui.component.shareTideCode
import com.gpo.yoin.ui.theme.YoinShapeTokens
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.about_arranger
import com.gpo.yoin.desktop.res.about_composer
import com.gpo.yoin.desktop.res.about_lyricist
import com.gpo.yoin.desktop.res.about_producer
import com.gpo.yoin.desktop.res.about_year
import com.gpo.yoin.desktop.res.album_about_service_apple
import com.gpo.yoin.desktop.res.link_copied
import com.gpo.yoin.desktop.res.share_about_creation_location
import com.gpo.yoin.desktop.res.share_about_creation_time
import com.gpo.yoin.desktop.res.share_about_review
import com.gpo.yoin.desktop.res.share_copy_album_link
import com.gpo.yoin.desktop.res.share_copy_image
import com.gpo.yoin.desktop.res.share_copy_link
import com.gpo.yoin.desktop.res.share_copy_song_link
import com.gpo.yoin.desktop.res.share_format_card
import com.gpo.yoin.desktop.res.share_format_story
import com.gpo.yoin.desktop.res.share_image_copied
import com.gpo.yoin.desktop.res.share_image_failed
import com.gpo.yoin.desktop.res.share_image_saved
import com.gpo.yoin.desktop.res.share_save_image
import com.gpo.yoin.desktop.res.share_tab_about
import com.gpo.yoin.desktop.res.share_tab_note
import com.gpo.yoin.desktop.res.share_tab_review
import com.gpo.yoin.desktop.res.share_title
import com.gpo.yoin.desktop.res.share_tone_deep
import com.gpo.yoin.desktop.res.share_tone_mist
import com.gpo.yoin.desktop.res.share_tone_paper
import com.gpo.yoin.desktop.res.share_tone_soft
import com.gpo.yoin.desktop.res.share_tone_vivid
import com.gpo.yoin.desktop.share.AlbumShareContent
import com.gpo.yoin.desktop.share.ShareCardExport
import com.gpo.yoin.desktop.share.ShareCardTheme
import com.gpo.yoin.desktop.share.ShareDefaultSeed
import com.gpo.yoin.desktop.share.ShareImage
import com.gpo.yoin.desktop.share.ShareImageKind
import com.gpo.yoin.desktop.share.SongLinks
import com.gpo.yoin.desktop.share.SongShareContent
import com.gpo.yoin.desktop.share.ShareSubject
import com.gpo.yoin.desktop.share.albumShareContent
import com.gpo.yoin.desktop.share.colors
import com.gpo.yoin.desktop.share.kinds
import com.gpo.yoin.desktop.share.songShareContent
import com.gpo.yoin.shared.share.ShareAboutLabels
import com.gpo.yoin.shared.share.ShareFormat
import com.gpo.yoin.shared.share.ShareRole
import com.gpo.yoin.shared.share.ShareTone
import com.gpo.yoin.shared.share.YoinShareCards
import com.gpo.yoin.symbols.YoinSymbols
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import kotlin.math.min
import kotlin.math.roundToInt

/*
 * Share (Android's share sheet, on the desktop as a popover): Copy link, the song.link / album.link page that opens in
 * any service, and the song's or album's images (About, note, review) as Card or Story in the phone's tones, copied
 * to the clipboard or saved as a PNG. Opened from a song's or an album's menu (Share…).
 */

object ShareTags {
    const val SURFACE = "share.popover"
    const val COPY_LINK = "share.copyLink"
    const val SONG_LINK = "share.songLink"
    const val PREVIEW = "share.preview"
    const val COPY_IMAGE = "share.copyImage"
    const val SAVE_IMAGE = "share.saveImage"
    fun kind(k: ShareImageKind) = "share.kind.${k.name}"
    fun tone(t: ShareTone) = "share.tone.${t.name}"
    fun format(f: ShareFormat) = "share.format.${f.name}"
}

/** Opens Share for [subject] at [at] (a menu's pointer), or under [anchor]. */
fun YoinApp.requestShare(subject: ShareSubject, at: Offset? = null, anchor: String = Anchors.MENU_POINT) {
    if (at != null) anchors[anchor] = Rect(at, Size(1f, 1f))
    menu = null
    popover = Popover.Share(subject, anchor)
}

/** Images keep rendering and saving after the popover closes (the save dialog closes it). */
private val shareWork = CoroutineScope(SupervisorJob() + Dispatchers.Default)

/** What the popover has to share, read when it opens: a song's or an album's image content and its cover's seed. */
private data class Loaded(val song: SongShareContent?, val album: AlbumShareContent?, val seed: Int) {
    val kinds: List<ShareImageKind> get() = song?.kinds() ?: album?.kinds().orEmpty()
}

@Composable
fun SharePopover(app: YoinApp, p: Popover.Share, anchor: Rect, visible: Boolean, onGone: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val subject = p.subject
    fun close() {
        if (app.popover == p) app.popover = null
    }
    KeyLayerEffect(app, enabled = visible) { k -> if (k.key == PopKey.ESCAPE) { close(); true } else false }

    val labels = ShareAboutLabels(
        lyricist = stringResource(Res.string.about_lyricist),
        composer = stringResource(Res.string.about_composer),
        arranger = stringResource(Res.string.about_arranger),
        producer = stringResource(Res.string.about_producer),
        creationTime = stringResource(Res.string.share_about_creation_time),
        creationLocation = stringResource(Res.string.share_about_creation_location),
        year = stringResource(Res.string.about_year),
        review = stringResource(Res.string.share_about_review),
    )
    val creditLabels = albumCreditLabels()
    val appleName = stringResource(Res.string.album_about_service_apple)
    val dark = LocalYoinDark.current

    val songLink by produceState<String?>(null, subject) {
        value = SongLinks.pageUrlFor(app.webUrlOf(subject.kind, subject.id, subject.source), subject.kind)
    }
    val loaded by produceState<Loaded?>(null, subject) {
        val store = app.store.data.value
        val url = subject.coverUrl
        val cover: ImageBitmap? = url?.let { runCatching { CoverImages.load(it, 512) }.getOrNull() }
        val seed = url?.let { runCatching { CoverImages.seed(it) }.getOrNull() } ?: ShareDefaultSeed
        value = when (subject) {
            is ShareSubject.Song -> {
                val item = subject.item
                val lyrics = app.lyrics.value?.takeIf { it.first == item.key }?.second?.lyrics
                val position = if (app.playback.value.current?.id == item.track.id) app.positionNow() else -1L
                Loaded(songShareContent(item, store, lyrics, labels, cover, position), null, seed)
            }
            is ShareSubject.Album -> {
                val detail = runCatching { app.loadDetail<TrackCollection>(ItemKind.ALBUM, subject.id).await() }.getOrNull()
                    ?: TrackCollection(subject.item, emptyList())
                val tracks = detail.tracks
                // As the album page shows it: a linked copy's score, review and About where this one has none.
                val shown = com.gpo.yoin.desktop.data.AlbumLinkData.view(store, detail.head, tracks, app.linkedCopies(detail.head, store))
                val average = com.gpo.yoin.desktop.pages.albumScore(tracks, shown.ratings)
                val rated = tracks.count { shown.ratings[it.key] != null }
                Loaded(null, albumShareContent(detail, shown, creditLabels, appleName, average, rated, cover), seed)
            }
        }
    }

    AnchoredSurface(
        anchor = anchor, side = PopSide.BELOW, visible = visible, align = PopAlign.START,
        onGone = { app.returnFocus(p.anchor); onGone() },
        shape = YoinShapeTokens.LargeIncreased, width = 400.dp,
        onOutside = { close() },
        modifier = Modifier.testTag(ShareTags.SURFACE),
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            PopoverHeader(stringResource(Res.string.share_title), subject.title)
            if (app.canCopyLink(subject.kind, subject.id, subject.source)) {
                ShareRow(YoinSymbols.Link, stringResource(Res.string.share_copy_link), null, Modifier.testTag(ShareTags.COPY_LINK)) {
                    val title = when (subject) {
                        is ShareSubject.Song -> "${subject.item.track.title} — ${subject.item.track.artist}"
                        is ShareSubject.Album -> shareTitle(subject.item)
                    }
                    app.copyLink(subject.kind, subject.id, subject.source, title)
                    close()
                }
            }
            songLink?.let { link ->
                val label = if (subject.kind == ItemKind.SONG) Res.string.share_copy_song_link else Res.string.share_copy_album_link
                val copied = stringResource(Res.string.link_copied)
                ShareRow(YoinSymbols.Share, stringResource(label), null, Modifier.testTag(ShareTags.SONG_LINK)) {
                    com.gpo.yoin.desktop.app.copyToClipboard(link)
                    app.showSnack(copied)
                    close()
                }
            }
            val l = loaded
            if (l == null || l.kinds.isNotEmpty()) {
                HorizontalDivider(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), color = c.outlineVariant)
                if (l == null) {
                    Box(Modifier.fillMaxWidth().height(120.dp))
                } else {
                    ShareImagePicker(app, subject, l, dark) { close() }
                }
            }
        }
    }
}

@Composable
private fun ShareImagePicker(app: YoinApp, subject: ShareSubject, l: Loaded, dark: Boolean, close: () -> Unit) {
    val c = MaterialTheme.colorScheme
    var kind by remember(l) { mutableStateOf(l.kinds.first()) }
    var format by remember(l) { mutableStateOf(ShareFormat.Card) }
    // The tone the listener picked (kept across kinds, as Android's sheet); else each kind's role default.
    var picked by remember(l) { mutableStateOf<ShareTone?>(null) }
    val tone = picked?.takeIf { it in kind.role.tones() } ?: kind.role.defaultTone
    val copied = stringResource(Res.string.share_image_copied)
    val saved = stringResource(Res.string.share_image_saved)
    val failed = stringResource(Res.string.share_image_failed)
    val code = when (subject) {
        is ShareSubject.Song -> songTideCode(app, subject.item) { true }
        is ShareSubject.Album -> albumTideCode(subject.item)
    }

    if (l.kinds.size > 1) {
        Row(Modifier.padding(horizontal = 20.dp).padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            l.kinds.forEach { k ->
                Chip(kindLabel(k), selected = k == kind, Modifier.testTag(ShareTags.kind(k))) { kind = k }
            }
        }
    }
    ShareStyleRow(l.seed, dark, kind.role, tone, { picked = it }, format, { format = it })
    Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp).testTag(ShareTags.PREVIEW), contentAlignment = Alignment.Center) {
        ShareFitPreview(maxHeight = 400.dp) {
            ShareCardTheme(l.seed, dark) {
                CompositionLocalProvider(LocalShareTideCode provides code) {
                    Box(Modifier.clip(YoinShapeTokens.Medium)) { ShareImage(kind, format, tone, l.song, l.album) }
                }
            }
        }
    }
    fun render(then: suspend (com.gpo.yoin.desktop.share.ShareCardPng) -> Unit) {
        val k = kind
        val f = format
        val t = tone
        close()
        shareWork.launch {
            val png = runCatching { ShareCardExport.render(f, l.seed, dark, code) { ShareImage(k, f, t, l.song, l.album) } }.getOrNull()
            if (png == null) app.showSnack(failed) else then(png)
        }
    }
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
        val saveTitle = stringResource(Res.string.share_save_image)
        PopFilledButton(saveTitle, Modifier.testTag(ShareTags.SAVE_IMAGE), container = c.secondaryContainer, content = c.onSecondaryContainer) {
            render { png ->
                val name = YoinShareCards.fileName(subject.title, System.currentTimeMillis())
                val file = ShareCardExport.save(png, name, saveTitle.trimEnd('…', '.'))
                if (file != null) app.showSnack(saved)
            }
        }
        PopFilledButton(stringResource(Res.string.share_copy_image), Modifier.testTag(ShareTags.COPY_IMAGE)) {
            render { png -> app.showSnack(if (ShareCardExport.copy(png)) copied else failed) }
        }
    }
}

/** The code [item]'s image prints, once it is known; it comes in only while [free] ([shareTideCode]). */
@Composable
internal fun songTideCode(app: YoinApp, item: TrackItem, free: () -> Boolean): Long? {
    val song = remember(app, item) {
        app.knowItems(listOf(item))
        item.shareSong()
    }
    return shareTideCode(app.shareTideCodes, song, free)
}

@Composable
private fun kindLabel(k: ShareImageKind) = stringResource(
    when (k) {
        ShareImageKind.SongAbout, ShareImageKind.AlbumAbout -> Res.string.share_tab_about
        ShareImageKind.SongNote -> Res.string.share_tab_note
        ShareImageKind.AlbumReview -> Res.string.share_tab_review
    },
)

/**
 * The image's style: [role]'s tones as swatches in [seed]'s scheme ([tone] ringed), then Card / Story. Shared by the
 * share popover and the lyrics card.
 */
@Composable
internal fun ShareStyleRow(
    seed: Int,
    dark: Boolean,
    role: ShareRole,
    tone: ShareTone,
    onTone: (ShareTone) -> Unit,
    format: ShareFormat,
    onFormat: (ShareFormat) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        ShareCardTheme(seed, dark) {
            val scheme = MaterialTheme.colorScheme
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                role.tones().forEach { t ->
                    val sw = t.colors(scheme, role)
                    val label = toneLabel(t)
                    Tip(label) {
                        Box(
                            Modifier.size(28.dp).clip(CircleShape).background(sw.card)
                                .border(if (t == tone) 2.dp else 1.dp, if (t == tone) c.primary else c.outlineVariant, CircleShape)
                                .pointerHoverIcon(PointerIcon.Hand).clickable { onTone(t) }
                                .testTag(ShareTags.tone(t)),
                            contentAlignment = Alignment.Center,
                        ) { Box(Modifier.size(10.dp).clip(CircleShape).background(sw.content)) }
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Chip(stringResource(Res.string.share_format_card), format == ShareFormat.Card, Modifier.testTag(ShareTags.format(ShareFormat.Card))) { onFormat(ShareFormat.Card) }
            Chip(stringResource(Res.string.share_format_story), format == ShareFormat.Story, Modifier.testTag(ShareTags.format(ShareFormat.Story))) { onFormat(ShareFormat.Story) }
        }
    }
}

@Composable
private fun toneLabel(t: ShareTone) = stringResource(
    when (t) {
        ShareTone.Soft -> Res.string.share_tone_soft
        ShareTone.Deep -> Res.string.share_tone_deep
        ShareTone.Vivid -> Res.string.share_tone_vivid
        ShareTone.Mist -> Res.string.share_tone_mist
        ShareTone.Paper -> Res.string.share_tone_paper
    },
)

/** One action row: its icon, label and an optional quiet line under it. */
@Composable
private fun ShareRow(icon: ImageVector, label: String, sub: String?, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(YoinShapeTokens.Medium)
            .pointerHoverIcon(PointerIcon.Hand).clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = c.onSurfaceVariant, modifier = Modifier.size(20.dp))
        Column(Modifier.padding(start = 14.dp).weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = c.onSurface)
            sub?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

@Composable
private fun Chip(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Box(
        modifier.clip(YoinShapeTokens.Full)
            .background(if (selected) c.secondaryContainer else c.surfaceContainerHighest)
            .pointerHoverIcon(PointerIcon.Hand).clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            label, style = MaterialTheme.typography.labelLarge.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium),
            color = if (selected) c.onSecondaryContainer else c.onSurfaceVariant,
        )
    }
}

/** The image at its own width, scaled down (never up) to fit [maxHeight] and the width there is. */
@Composable
internal fun ShareFitPreview(maxHeight: Dp, content: @Composable () -> Unit) {
    Layout(content, Modifier.clipToBounds()) { measurables, constraints ->
        val placeable = measurables.first().measure(Constraints(maxHeight = Constraints.Infinity))
        val s = min(1f, min(maxHeight.toPx() / placeable.height.coerceAtLeast(1), constraints.maxWidth.toFloat() / placeable.width.coerceAtLeast(1)))
        val w = (placeable.width * s).roundToInt()
        val h = (placeable.height * s).roundToInt()
        layout(w, h) {
            placeable.placeWithLayer(0, 0) {
                scaleX = s
                scaleY = s
                transformOrigin = TransformOrigin(0f, 0f)
            }
        }
    }
}
