package com.gpo.yoin.desktop.offline

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gpo.yoin.desktop.app.YoinApp
import com.gpo.yoin.desktop.data.LibraryItem
import com.gpo.yoin.desktop.data.TrackItem
import com.gpo.yoin.desktop.image.CoverImage
import com.gpo.yoin.desktop.ported.theme.YoinArtworkShapes
import com.gpo.yoin.desktop.res.Res
import com.gpo.yoin.desktop.res.dialog_cancel
import com.gpo.yoin.desktop.res.downloads_empty_body
import com.gpo.yoin.desktop.res.downloads_empty_body_win
import com.gpo.yoin.desktop.res.downloads_empty_title
import com.gpo.yoin.desktop.res.downloads_kind_song
import com.gpo.yoin.desktop.res.downloads_on_computer
import com.gpo.yoin.desktop.res.downloads_open
import com.gpo.yoin.desktop.res.downloads_play
import com.gpo.yoin.desktop.res.downloads_waiting
import com.gpo.yoin.desktop.res.kind_album
import com.gpo.yoin.desktop.res.kind_playlist
import com.gpo.yoin.desktop.res.n_tracks
import com.gpo.yoin.desktop.res.offline_cancel
import com.gpo.yoin.desktop.res.offline_download
import com.gpo.yoin.desktop.res.offline_downloaded
import com.gpo.yoin.desktop.res.offline_downloading
import com.gpo.yoin.desktop.res.offline_failed
import com.gpo.yoin.desktop.res.offline_key_downloading
import com.gpo.yoin.desktop.res.offline_remove
import com.gpo.yoin.desktop.res.offline_retry
import com.gpo.yoin.desktop.res.settings_cache
import com.gpo.yoin.desktop.res.settings_cache_clear
import com.gpo.yoin.desktop.res.settings_cache_cleared
import com.gpo.yoin.desktop.res.settings_cache_note
import com.gpo.yoin.desktop.res.settings_cache_size
import com.gpo.yoin.desktop.res.settings_cache_used
import com.gpo.yoin.desktop.res.settings_download_quality
import com.gpo.yoin.desktop.res.settings_download_quality_note
import com.gpo.yoin.desktop.res.settings_downloads
import com.gpo.yoin.desktop.res.settings_downloads_none
import com.gpo.yoin.desktop.res.settings_downloads_remove_all
import com.gpo.yoin.desktop.res.settings_downloads_remove_all_body
import com.gpo.yoin.desktop.res.settings_downloads_remove_all_confirm
import com.gpo.yoin.desktop.res.settings_downloads_remove_all_title
import com.gpo.yoin.desktop.res.settings_downloads_removed_all
import com.gpo.yoin.desktop.res.settings_downloads_where
import com.gpo.yoin.desktop.res.settings_storage
import com.gpo.yoin.desktop.res.settings_stream_quality_kbps
import com.gpo.yoin.desktop.res.settings_stream_quality_original
import com.gpo.yoin.desktop.res.size_gb
import com.gpo.yoin.desktop.res.size_mb
import com.gpo.yoin.desktop.res.store_show_file
import com.gpo.yoin.desktop.res.store_show_file_win
import com.gpo.yoin.desktop.shell.Chip
import com.gpo.yoin.desktop.shell.MenuAction
import com.gpo.yoin.desktop.shell.MenuHeader
import com.gpo.yoin.desktop.shell.MenuSpec
import com.gpo.yoin.desktop.shell.PageScrollbar
import com.gpo.yoin.desktop.shell.RoundKey
import com.gpo.yoin.desktop.shell.SectionTitle
import com.gpo.yoin.desktop.shell.YoinOutlinedButton
import com.gpo.yoin.desktop.shell.contextMenu
import com.gpo.yoin.desktop.shell.desktopClickable
import com.gpo.yoin.desktop.shell.handCursor
import com.gpo.yoin.desktop.shell.menuTargetRing
import com.gpo.yoin.desktop.shell.osRes
import com.gpo.yoin.symbols.YoinSymbols
import java.util.Locale
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/** Test tags of the download surfaces. */
object DownloadTags {
    const val KEY = "download.key"
    const val PANE = "downloads.pane"
    const val EMPTY = "downloads.empty"
    const val SETTINGS = "settings.storage"
    const val REMOVE_ALL = "settings.storage.removeAll"
    const val CLEAR_CACHE = "settings.storage.clearCache"
    fun row(key: String) = "downloads.row.$key"
    fun mark(i: Int) = "download.mark.$i"
    fun quality(key: String) = "settings.downloadQuality.$key"
    fun cacheSize(mb: Int) = "settings.cacheSize.$mb"
}

/** The menus' download rows, read once in composition (menus are built in pointer handlers). */
class DownloadLabels(
    val download: String = "Download",
    val remove: String = "Remove download",
    val cancel: String = "Cancel download",
    val retry: String = "Retry download",
)

@Composable
fun readDownloadLabels() = DownloadLabels(
    stringResource(Res.string.offline_download), stringResource(Res.string.offline_remove),
    stringResource(Res.string.offline_cancel), stringResource(Res.string.offline_retry),
)

suspend fun downloadLabelsNow() = DownloadLabels(
    getString(Res.string.offline_download), getString(Res.string.offline_remove),
    getString(Res.string.offline_cancel), getString(Res.string.offline_retry),
)

private fun actionFor(status: OfflineStatus, l: DownloadLabels, onClick: () -> Unit): MenuAction = when (status) {
    OfflineStatus.None -> MenuAction(YoinSymbols.Download, l.download, onClick = onClick)
    is OfflineStatus.Downloading -> MenuAction(YoinSymbols.Close, l.cancel, onClick = onClick)
    OfflineStatus.Downloaded -> MenuAction(YoinSymbols.DownloadDone, l.remove, onClick = onClick)
    is OfflineStatus.Failed -> MenuAction(YoinSymbols.Refresh, l.retry, onClick = onClick)
}

/** An album's or playlist's menu row: Download / Cancel download / Remove download / Retry download; null where it can't. */
fun downloadAction(app: YoinApp, l: DownloadLabels, item: LibraryItem): MenuAction? {
    val collection = offlineCollectionOf(item) ?: return null
    if (!app.canDownload(item.source)) return null
    return actionFor(app.offlineStatus(collection), l) { app.toggleDownload(item) }
}

/**
 * A song's menu row (Android's song sheet): the song on its own. A song kept as part of a downloaded album or playlist
 * has no row: that page's own Download says it, and removes it.
 */
fun downloadAction(app: YoinApp, l: DownloadLabels, item: TrackItem): MenuAction? {
    if (!app.canDownload(item.track.source)) return null
    val collection = offlineCollectionOf(item)
    val status = app.offlineStatus(collection)
    if (status == OfflineStatus.None && app.downloads.downloadedFile(item.track) != null) return null
    return actionFor(status, l) { app.toggleDownload(collection) { listOf(item) } }
}

/**
 * The album / playlist page's download key, by Play: the arrow; a ring filling round it while the songs come down (a
 * click cancels); the filled tick once all are here (a click removes them); Retry when some failed. Not there for a
 * service that can't download. [tracks]: the page's songs ([pending]: not read yet, so they're read on the click).
 * [onlyWithStatus] (the album page since D8): nothing until a download has started — Download itself is in ⋯ — so the
 * key shows only the ring, the tick or Retry; [trailingGap] follows it when it shows.
 */
@Composable
fun DownloadKey(
    app: YoinApp,
    head: LibraryItem,
    tracks: List<TrackItem>,
    pending: Boolean,
    onlyWithStatus: Boolean = false,
    trailingGap: androidx.compose.ui.unit.Dp = 0.dp,
) {
    val collection = remember(head.kind, head.id, head.title) { offlineCollectionOf(head) } ?: return
    val lib by app.library.collectAsState()
    if (lib == null || !app.canDownload(head.source)) return
    val idx by app.downloads.index.collectAsState()
    val progress by app.downloads.progress.collectAsState()
    val account = app.downloadAccount()
    val status = remember(idx, progress, account, collection.key) { app.downloads.libraryOf(account, idx, progress).statusOf(collection.key) }
    if (onlyWithStatus && status == OfflineStatus.None) return
    val label = when (status) {
        OfflineStatus.None -> stringResource(Res.string.offline_download)
        is OfflineStatus.Downloading -> stringResource(Res.string.offline_key_downloading, status.done, status.total)
        OfflineStatus.Downloaded -> stringResource(Res.string.offline_remove)
        is OfflineStatus.Failed -> stringResource(Res.string.offline_retry)
    }
    val icon = when (status) {
        OfflineStatus.None -> YoinSymbols.Download
        is OfflineStatus.Downloading -> YoinSymbols.Close
        OfflineStatus.Downloaded -> YoinSymbols.DownloadDone
        is OfflineStatus.Failed -> YoinSymbols.Refresh
    }
    Box(Modifier.size(44.dp).testTag(DownloadTags.KEY), contentAlignment = Alignment.Center) {
        if (status is OfflineStatus.Downloading) {
            CircularProgressIndicator(
                progress = { status.fraction.coerceAtLeast(0.02f) },
                modifier = Modifier.size(42.dp),
                strokeWidth = 3.dp,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                strokeCap = StrokeCap.Round,
            )
        }
        RoundKey(
            icon, label,
            { app.toggleDownload(collection) { if (pending) app.tracksFor(head) else tracks } },
            size = if (status is OfflineStatus.Downloading) 34.dp else 40.dp,
            iconSize = if (status is OfflineStatus.Downloading) 18.dp else 22.dp,
            selected = status == OfflineStatus.Downloaded,
            tint = when (status) {
                OfflineStatus.Downloaded -> MaterialTheme.colorScheme.primary
                is OfflineStatus.Failed -> MaterialTheme.colorScheme.error
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
    if (trailingGap > 0.dp) androidx.compose.foundation.layout.Spacer(Modifier.width(trailingGap))
}

/** A song row's small tick when the song is on this computer (Spotify's green arrow). */
@Composable
fun DownloadedMark(app: YoinApp, item: TrackItem, modifier: Modifier = Modifier) {
    val done by app.downloads.doneKeys.collectAsState()
    if (done.isEmpty()) return
    val key = remember(item.track.streamUrl) { item.track.streamUrl?.let(StreamKeys::song) } ?: return
    if (key !in done) return
    Icon(
        YoinSymbols.DownloadDone, stringResource(Res.string.offline_downloaded),
        tint = MaterialTheme.colorScheme.primary, modifier = modifier.padding(start = 6.dp).size(14.dp),
    )
}

/** "1.2 GB", "340 MB" (Android's `formatBytes`, without the tiny units: a song is never a few KB). */
@Composable
fun sizeLabel(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1024) {
        stringResource(Res.string.size_gb, String.format(Locale.ROOT, "%.1f", mb / 1024.0))
    } else {
        stringResource(Res.string.size_mb, if (mb >= 10 || mb == 0.0) mb.toLong().toString() else String.format(Locale.ROOT, "%.1f", mb))
    }
}

/**
 * Library › Downloaded (Android lists them in Settings › Downloads; the desktop has room for a view): what the active
 * account downloaded, newest first — the cover, the title, what it is and by whom, and how far it is or what it takes on
 * disk. A click opens its page, a double-click (or the play key) plays it from disk, right-click has Play, Open and
 * Remove download.
 */
@Composable
fun DownloadsPane(app: YoinApp) {
    val idx by app.downloads.index.collectAsState()
    val progress by app.downloads.progress.collectAsState()
    val lib by app.library.collectAsState()
    val account = app.downloadAccount()
    val library = remember(idx, progress, account, lib) { app.downloads.libraryOf(account, idx, progress) }
    val entries = library.entries
    Column(Modifier.fillMaxSize().padding(horizontal = 32.dp).testTag(DownloadTags.PANE)) {
        if (entries.isEmpty()) {
            Column(
                Modifier.fillMaxSize().testTag(DownloadTags.EMPTY),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(YoinSymbols.Download, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                Text(stringResource(Res.string.downloads_empty_title), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(com.gpo.yoin.desktop.shell.osRes(Res.string.downloads_empty_body, Res.string.downloads_empty_body_win)), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.widthIn(max = 420.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
            return@Column
        }
        Text(
            stringResource(Res.string.downloads_on_computer, sizeLabel(library.bytes)),
            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 8.dp),
        )
        val state = rememberLazyListState()
        Box(Modifier.weight(1f)) {
            LazyColumn(Modifier.fillMaxSize(), state = state, contentPadding = PaddingValues(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(entries, key = { it.collection.key }) { e -> DownloadRow(app, e) }
            }
            PageScrollbar(state)
        }
    }
}

@Composable
private fun DownloadRow(app: YoinApp, e: OfflineEntry) {
    val c = e.collection
    val lib by app.library.collectAsState()
    val cover = remember(c.coverRef, lib) { lib?.coverUrl(c.coverRef) }
    val kind = when (c.kind) {
        OfflineCollection.Kind.ALBUM -> stringResource(Res.string.kind_album)
        OfflineCollection.Kind.PLAYLIST -> stringResource(Res.string.kind_playlist)
        OfflineCollection.Kind.SONG -> stringResource(Res.string.downloads_kind_song)
    }
    val playLabel = stringResource(Res.string.downloads_play)
    val openLabel = stringResource(Res.string.downloads_open)
    val labels = readDownloadLabels()
    val shape = RoundedCornerShape(14.dp)
    val open: () -> Unit = { app.itemOf(e)?.let(app::open) ?: app.playDownloaded(e) }
    Row(
        Modifier.fillMaxWidth().height(72.dp).clip(shape).testTag(DownloadTags.row(c.key))
            .menuTargetRing(app, "download:${c.key}", shape)
            .contextMenu({ app.openMenu(it) }) { at ->
                val status = app.offlineStatus(c)
                MenuSpec(
                    at,
                    MenuHeader(cover, c.title, listOfNotNull(kind, c.subtitle).joinToString(" · ")),
                    listOf(
                        listOfNotNull(
                            MenuAction(YoinSymbols.PlayFilled, playLabel) { app.playDownloaded(e) },
                            app.itemOf(e)?.let { item -> MenuAction(YoinSymbols.OpenInFull, openLabel) { app.open(item) } },
                        ),
                        listOf(
                            if (status is OfflineStatus.Failed) {
                                MenuAction(YoinSymbols.Refresh, labels.retry) { app.toggleDownload(c) { app.downloadedTracks(c) } }
                            } else {
                                MenuAction(YoinSymbols.Delete, if (status is OfflineStatus.Downloading) labels.cancel else labels.remove, destructive = true) {
                                    app.removeDownload(c)
                                }
                            },
                        ),
                    ),
                    target = "download:${c.key}",
                )
            }
            .desktopClickable(interactionSource = remember { MutableInteractionSource() }, onDoubleClick = { app.playDownloaded(e) }, onClick = open)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoverImage(cover, Modifier.size(52.dp), if (c.kind == OfflineCollection.Kind.SONG) androidx.compose.foundation.shape.CircleShape else YoinArtworkShapes.Thumb, requestSize = 104.dp)
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(c.title, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium), color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(kind, c.subtitle?.takeIf(String::isNotBlank)).joinToString("  ·  "),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            when (val s = e.status) {
                is OfflineStatus.Downloading -> Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    LinearProgressIndicator(
                        progress = { s.fraction }, modifier = Modifier.width(140.dp).height(4.dp),
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest, strokeCap = StrokeCap.Round,
                    )
                    Text(
                        if (s.fraction <= 0f && s.done == 0 && app.downloads.progress.value.isEmpty()) stringResource(Res.string.downloads_waiting)
                        else stringResource(Res.string.offline_downloading, s.done, s.total),
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 10.dp),
                    )
                }
                is OfflineStatus.Failed -> Text(stringResource(Res.string.offline_failed), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
                else -> Text(
                    stringResource(Res.string.n_tracks, e.total) + "  ·  " + sizeLabel(e.bytes),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (e.status is OfflineStatus.Failed) {
            RoundKey(YoinSymbols.Refresh, labels.retry, { app.toggleDownload(c) { app.downloadedTracks(c) } }, size = 36.dp, iconSize = 20.dp, tint = MaterialTheme.colorScheme.error)
        }
        if (e.done > 0) RoundKey(YoinSymbols.PlayFilled, playLabel, { app.playDownloaded(e) }, size = 36.dp, iconSize = 20.dp)
        RoundKey(
            YoinSymbols.Close, if (e.status is OfflineStatus.Downloading) labels.cancel else labels.remove,
            { app.removeDownload(c) }, size = 36.dp, iconSize = 18.dp,
        )
    }
}

/** A collection's songs as downloaded (to try the failed ones again with no page at hand). */
internal fun YoinApp.downloadedTracks(c: OfflineCollection): List<TrackItem> {
    val account = downloadAccount() ?: return emptyList()
    return downloads.libraryOf(account).songsOf(c.key).map { trackOf(it) }
}

/**
 * Settings › Downloads and storage (Android Settings › Storage › Downloads and Playback cache): the download quality
 * (320 kbps by default), what the downloads take and where they are (Show in Finder), Remove all downloads (asks
 * first), and the audio cache — what it holds, its size, Clear cache.
 */
@Composable
fun StorageSettings(app: YoinApp) {
    if (!app.downloads.available && app.downloads.cacheDir == null) return
    val idx by app.downloads.index.collectAsState()
    val progress by app.downloads.progress.collectAsState()
    val cacheBytes by app.downloads.cacheBytes.collectAsState()
    val downloadBytes = remember(idx) { app.downloads.downloadBytes(idx) }
    Column(Modifier.testTag(DownloadTags.SETTINGS), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(stringResource(Res.string.settings_storage))
        if (app.downloads.available) {
            Text(stringResource(Res.string.settings_download_quality), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                com.gpo.yoin.desktop.player.MacStreams.choices.forEach { q ->
                    val label = q.maxBitRateKbps?.let { stringResource(Res.string.settings_stream_quality_kbps, it) }
                        ?: stringResource(Res.string.settings_stream_quality_original)
                    Box(Modifier.testTag(DownloadTags.quality(q.key))) {
                        Chip(label, idx.settings.downloadQuality == q) { app.downloads.setQuality(q) }
                    }
                }
            }
            Text(
                stringResource(Res.string.settings_download_quality_note), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.widthIn(max = 560.dp),
            )
            Spacer(Modifier.height(4.dp))
            val downloading = idx.songs.count { it.state == DownloadState.QUEUED || it.state == DownloadState.DOWNLOADING }
            StorageRow(
                icon = YoinSymbols.Download,
                title = stringResource(Res.string.settings_downloads),
                value = when {
                    downloading > 0 -> stringResource(Res.string.offline_downloading, idx.songs.count { it.state == DownloadState.DONE }, idx.songs.count { it.state != DownloadState.FAILED })
                    idx.songs.isEmpty() -> stringResource(Res.string.settings_downloads_none)
                    else -> sizeLabel(downloadBytes)
                },
                where = app.downloads.downloadsDir,
                app = app,
                progress = if (downloading > 0) progressOf(idx, progress) else null,
            ) {
                val removeAll = stringResource(Res.string.settings_downloads_remove_all)
                val title = stringResource(Res.string.settings_downloads_remove_all_title)
                val body = stringResource(Res.string.settings_downloads_remove_all_body)
                val confirm = stringResource(Res.string.settings_downloads_remove_all_confirm)
                val cancel = stringResource(Res.string.dialog_cancel)
                YoinOutlinedButton(
                    onClick = {
                        app.dialog = com.gpo.yoin.desktop.app.ConfirmSpec(title, body, confirm, cancel, icon = YoinSymbols.DeleteSweep) {
                            app.downloads.removeAll()
                            app.launch { app.showSnack(getString(Res.string.settings_downloads_removed_all)) }
                        }
                    },
                    enabled = idx.songs.isNotEmpty(),
                    modifier = Modifier.handCursor().testTag(DownloadTags.REMOVE_ALL),
                ) { Text(removeAll) }
            }
        }
        if (app.downloads.cacheDir != null) {
            Spacer(Modifier.height(4.dp))
            val limit = idx.settings.cacheLimitMb
            StorageRow(
                icon = YoinSymbols.Storage,
                title = stringResource(Res.string.settings_cache),
                value = stringResource(Res.string.settings_cache_used, sizeLabel(cacheBytes), sizeLabel(limit * 1024L * 1024L)),
                where = app.downloads.cacheDir,
                app = app,
            ) {
                YoinOutlinedButton(
                    onClick = {
                        app.downloads.clearCache()
                        app.launch { app.showSnack(getString(Res.string.settings_cache_cleared)) }
                    },
                    enabled = cacheBytes > 0,
                    modifier = Modifier.handCursor().testTag(DownloadTags.CLEAR_CACHE),
                ) { Text(stringResource(Res.string.settings_cache_clear)) }
            }
            Text(stringResource(Res.string.settings_cache_size), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(top = 4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DownloadSettings.CACHE_CHOICES_MB.forEach { mb ->
                    Box(Modifier.testTag(DownloadTags.cacheSize(mb))) {
                        Chip(sizeLabel(mb * 1024L * 1024L), limit == mb) { app.downloads.setCacheLimit(mb) }
                    }
                }
            }
            Text(
                stringResource(Res.string.settings_cache_note), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.widthIn(max = 560.dp),
            )
        }
    }
}

/** All downloads under way, 0…1 (the songs still to come counted as nothing). */
private fun progressOf(idx: OfflineIndex, progress: Map<String, Float>): Float {
    val todo = idx.songs.filter { it.state != DownloadState.FAILED }
    if (todo.isEmpty()) return 0f
    val done = todo.count { it.state == DownloadState.DONE } + todo.sumOf { (progress[it.key] ?: 0f).toDouble() }
    return (done / todo.size).toFloat().coerceIn(0f, 1f)
}

/** One storage row: an icon, what it is and what it takes, where it is on disk (Show in Finder), and its action. */
@Composable
private fun StorageRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    value: String,
    where: java.nio.file.Path?,
    app: YoinApp,
    progress: Float? = null,
    action: @Composable () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().widthIn(max = 720.dp).clip(com.gpo.yoin.desktop.ported.theme.YoinContainerShapes.Card)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f).padding(start = 14.dp, end = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 10.dp))
            }
            if (progress != null) {
                LinearProgressIndicator(
                    progress = { progress }, modifier = Modifier.padding(top = 6.dp).width(220.dp).height(4.dp),
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest, strokeCap = StrokeCap.Round,
                )
            }
            if (where != null) {
                val show = stringResource(osRes(Res.string.store_show_file, Res.string.store_show_file_win))
                Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(Res.string.settings_downloads_where, where.toString()), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                    )
                    Text(
                        show, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium), color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 10.dp).clip(RoundedCornerShape(6.dp))
                            .desktopClickable(fire = com.gpo.yoin.desktop.shell.ClickFire.Release) {
                                runCatching { java.nio.file.Files.createDirectories(where) }
                                app.reveal(where)
                            }
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                    )
                }
            }
        }
        action()
    }
}
