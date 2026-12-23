@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.inbox

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.inbox.InboxOriginal
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.YoinButton
import com.gpo.yoin.ui.component.YoinLoadingIndicator
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.theme.YoinContainerShapes
import com.gpo.yoin.ui.theme.YoinShapeTokens

/*
 * Inbox phase 2: the row of an entry that carries audio of its own (a Navidrome share, a file shared in), one card
 * grammar for every source. Closed, the cover plays and its third line says where the audio is from; opened, the
 * original comes first (▶ 播原件, and for a file 改名), then the libraries it can go to (only real ones: an account
 * that found it; a tap plays that version), then 归档 and 打开原链接.
 */

/** Where an entry's own audio came from ("Navidrome 分享", "微信文件", "本地文件"). */
@Composable
internal fun originalSourceLabel(original: InboxOriginalUi): String = when (original.type) {
    InboxOriginal.Type.NavidromeShare -> stringResource(R.string.inbox_original_share)
    InboxOriginal.Type.File -> original.from?.let { stringResource(R.string.inbox_original_file_from, it) }
        ?: stringResource(R.string.inbox_original_file)
}

/** What can be done with it now: "可直接播", "已失效", or a file's format ("FLAC"). */
@Composable
internal fun originalStateLabel(original: InboxOriginalUi): String = when {
    original.expired -> stringResource(R.string.inbox_original_expired)
    original.type == InboxOriginal.Type.File && original.format != null -> original.format
    else -> stringResource(R.string.inbox_original_plays)
}

internal fun originalIcon(original: InboxOriginalUi): ImageVector = when (original.type) {
    InboxOriginal.Type.NavidromeShare -> YoinSymbols.Share
    InboxOriginal.Type.File -> YoinSymbols.MusicNote
}

/** The playing or paused mark over a row's cover while it is what plays. */
@Composable
internal fun InboxCoverPlayMark(state: InboxPlayState, modifier: Modifier = Modifier) {
    if (state == InboxPlayState.Idle) return
    Box(modifier, contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(32.dp)
                .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.55f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (state == InboxPlayState.Playing) YoinSymbols.PauseFilled else YoinSymbols.PlayFilled,
                contentDescription = stringResource(if (state == InboxPlayState.Playing) R.string.inbox_pause else R.string.inbox_play),
                tint = MaterialTheme.colorScheme.inverseOnSurface,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/**
 * The opened row of an entry with its own audio: the original's capsule, the libraries it can go to, and the
 * bottom row, across the row's full width ([startInset]: the row's own margin; YOI-97).
 */
@Composable
internal fun InboxOriginalPanel(
    row: InboxRowUi,
    original: InboxOriginalUi,
    startInset: Dp,
    onPlayOriginal: () -> Unit,
    onRename: (title: String, artist: String) -> Unit,
    onDownload: () -> Unit,
    onPlayOn: (profileId: String) -> Unit,
    onAdd: (InboxAccountUi) -> Unit,
    onPlayPlaylist: (profileId: String) -> Unit,
    onArchive: (() -> Unit)?,
    onOpenLink: (() -> Unit)?,
    onOpenTracks: (() -> Unit)?,
    // 识别 (YOI-146): a file's audio matched to its song; null offers none.
    onRecognize: (() -> Unit)? = null,
    recognition: InboxFileRecognition? = null,
    endInset: Dp = 16.dp,
) {
    var renaming by rememberSaveable(row.id) { mutableStateOf(false) }
    Surface(
        shape = YoinContainerShapes.Card,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth().padding(start = startInset, end = endInset, bottom = 8.dp),
    ) {
        Column(Modifier.padding(vertical = 6.dp)) {
            OriginalCapsule(
                original = original,
                hasDestination = row.hasDestination,
                onPlay = onPlayOriginal,
                onRename = { renaming = true },
                onDownload = onDownload,
                onOpenTracks = onOpenTracks,
                onRecognize = onRecognize,
                recognition = recognition,
            )
            Destinations(row, onPlayOn = onPlayOn, onAdd = onAdd, onPlayPlaylist = onPlayPlaylist)
            Row(Modifier.padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (onArchive != null) {
                    TextButton(onClick = onArchive, modifier = Modifier.handPointer()) {
                        Icon(YoinSymbols.Folder, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.inbox_archive))
                    }
                }
                if (onOpenLink != null) {
                    TextButton(onClick = onOpenLink, modifier = Modifier.handPointer()) {
                        Icon(YoinSymbols.Launch, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.inbox_original_open_link))
                    }
                }
            }
        }
    }
    if (renaming) {
        InboxRenameDialog(
            title = row.title,
            artist = row.artist,
            onDismiss = { renaming = false },
            onSave = { title, artist ->
                renaming = false
                onRename(title, artist)
            },
        )
    }
}

/** The original, first: where it is from, ▶ 播原件, and 改名 (a file) or 下载到手机文件 / 仅此分享可播 (a share). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OriginalCapsule(
    original: InboxOriginalUi,
    hasDestination: Boolean,
    onPlay: () -> Unit,
    onRename: () -> Unit,
    onDownload: () -> Unit,
    onOpenTracks: (() -> Unit)?,
    onRecognize: (() -> Unit)?,
    recognition: InboxFileRecognition?,
) {
    val haptics = rememberYoinHaptics()
    val share = original.type == InboxOriginal.Type.NavidromeShare
    Surface(
        shape = YoinContainerShapes.Card,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Column(Modifier.padding(start = 14.dp, end = 8.dp, top = 12.dp, bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(originalIcon(original), contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = if (share) stringResource(R.string.inbox_original_share_from) else originalSourceLabel(original),
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        val second = when {
                            share && original.expired -> stringResource(R.string.inbox_original_expired)
                            share -> stringResource(R.string.inbox_original_share_direct)
                            else -> original.format
                        }
                        listOfNotNull(original.from.takeIf { share }, second).forEach { part ->
                            Text(
                                text = part,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.78f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            // Wraps on a narrow column: 播原件, 歌曲 and 下载到手机文件 side by side don't always fit.
            FlowRow(itemVerticalAlignment = Alignment.CenterVertically) {
                // Filled: the capsule is the tonal colour already.
                YoinButton(
                    onClick = {
                        haptics.performConfirm()
                        onPlay()
                    },
                    enabled = original.playable,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                    modifier = Modifier.height(36.dp).handPointer(),
                ) {
                    Icon(YoinSymbols.PlayFilled, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.inbox_original_play), style = MaterialTheme.typography.labelLarge)
                }
                if (onOpenTracks != null) {
                    TextButton(onClick = onOpenTracks, modifier = Modifier.handPointer()) {
                        Icon(YoinSymbols.Playlist, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.inbox_open_tracks))
                    }
                }
                if (!share) {
                    if (onRecognize != null) RecognizeFileButton(recognition, onRecognize)
                    TextButton(onClick = onRename, modifier = Modifier.handPointer()) {
                        Icon(YoinSymbols.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.inbox_original_rename))
                    }
                } else if (original.downloadable && !original.expired) {
                    TextButton(onClick = onDownload, modifier = Modifier.handPointer()) {
                        Icon(YoinSymbols.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.inbox_original_download), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                } else if (!original.expired && !hasDestination) {
                    // Only when no account has it: with a library to keep it in, a missing download says nothing.
                    Text(
                        text = stringResource(R.string.inbox_original_share_only),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 12.dp).align(Alignment.CenterVertically),
                    )
                }
            }
        }
    }
}

/**
 * 识别 on the file (YOI-146): its audio matched to a song, the entry then named for it and looked for again in every
 * account. Working, it says so; what went wrong is said in its place (a tap tries again); found, a quiet tick.
 */
@Composable
private fun RecognizeFileButton(recognition: InboxFileRecognition?, onRecognize: () -> Unit) {
    val haptics = rememberYoinHaptics()
    val working = recognition == InboxFileRecognition.Working
    val label = when (recognition) {
        null -> R.string.inbox_file_identify
        InboxFileRecognition.Working -> R.string.inbox_file_identifying
        InboxFileRecognition.Matched -> R.string.inbox_file_identified
        InboxFileRecognition.NoMatch -> R.string.inbox_file_no_match
        InboxFileRecognition.Offline -> R.string.inbox_file_offline
        InboxFileRecognition.Failed -> R.string.inbox_file_failed
    }
    TextButton(
        onClick = {
            haptics.performClick()
            onRecognize()
        },
        enabled = !working && recognition != InboxFileRecognition.Matched,
        modifier = Modifier.handPointer().semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        if (working) {
            YoinLoadingIndicator(size = 16.dp)
        } else {
            Icon(
                if (recognition == InboxFileRecognition.Matched) YoinSymbols.Check else YoinSymbols.Waves,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
        }
        Spacer(Modifier.width(6.dp))
        Text(stringResource(label), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * 收到我的资料库: only accounts that found it (a tap plays that version, 加入 adds it), or a line saying the accounts
 * are still being looked in, or don't have it.
 */
@Composable
private fun Destinations(
    row: InboxRowUi,
    onPlayOn: (profileId: String) -> Unit,
    onAdd: (InboxAccountUi) -> Unit,
    onPlayPlaylist: (profileId: String) -> Unit,
) {
    val found = row.accounts.filter { it.state is InboxAccountState.Found }
    val foundPlaylists = row.playlistAccounts.filter { it.foundCount > 0 }
    Text(
        text = stringResource(R.string.inbox_original_destinations),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 14.dp, top = 10.dp, bottom = 2.dp),
    )
    found.forEach { account ->
        DestinationRow(
            name = account.name,
            provider = account.provider,
            detail = (account.state as InboxAccountState.Found).title,
            inLibrary = (account.state as InboxAccountState.Found).inLibrary,
            onPlay = { onPlayOn(account.profileId) },
            onAdd = { onAdd(account) },
        )
    }
    foundPlaylists.forEach { account ->
        DestinationRow(
            name = account.name,
            provider = account.provider,
            detail = stringResource(R.string.inbox_playlist_found_count, account.foundCount, account.totalCount),
            inLibrary = false,
            onPlay = { onPlayPlaylist(account.profileId) },
            onAdd = null,
        )
    }
    if (found.isEmpty() && foundPlaylists.isEmpty()) {
        val searching = row.accounts.any { it.state == InboxAccountState.Searching } ||
            row.playlistAccounts.any { it.isMatching || it.isQueued }
        Text(
            text = stringResource(
                if (searching) R.string.inbox_original_destinations_searching else R.string.inbox_original_destinations_none,
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
            modifier = Modifier.padding(start = 14.dp, top = 6.dp, bottom = 8.dp),
        )
    }
}

@Composable
private fun DestinationRow(
    name: String,
    provider: String,
    detail: String?,
    inLibrary: Boolean,
    onPlay: () -> Unit,
    onAdd: (() -> Unit)?,
) {
    val haptics = rememberYoinHaptics()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(role = Role.Button) {
                haptics.performConfirm()
                onPlay()
            }
            .handPointer()
            .padding(start = 14.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(providerGlyph(provider), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!detail.isNullOrBlank()) {
                Text(
                    detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Icon(
            YoinSymbols.PlayFilled,
            contentDescription = stringResource(R.string.inbox_original_play_on, name),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp).size(18.dp),
        )
        when {
            inLibrary -> Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 10.dp)) {
                Icon(YoinSymbols.LibraryAdded, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.inbox_match_in_library), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
            onAdd != null -> Surface(
                onClick = onAdd,
                shape = YoinShapeTokens.Full,
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.padding(end = 4.dp).handPointer(),
            ) {
                Row(Modifier.padding(start = 10.dp, end = 12.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(YoinSymbols.LibraryAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.inbox_match_add), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

/** 改名: the title and the artist, as a file shared in with no tags (or wrong ones) should read. */
@Composable
internal fun InboxRenameDialog(
    title: String,
    artist: String,
    onDismiss: () -> Unit,
    onSave: (title: String, artist: String) -> Unit,
) {
    var newTitle by rememberSaveable { mutableStateOf(title) }
    var newArtist by rememberSaveable { mutableStateOf(artist) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.inbox_rename_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = newTitle,
                    onValueChange = { newTitle = it },
                    label = { Text(stringResource(R.string.inbox_rename_song)) },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = newArtist,
                    onValueChange = { newArtist = it },
                    label = { Text(stringResource(R.string.inbox_rename_artist)) },
                    singleLine = true,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(newTitle.trim(), newArtist.trim()) },
                enabled = newTitle.isNotBlank(),
                modifier = Modifier.handPointer(),
            ) { Text(stringResource(R.string.inbox_rename_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.handPointer()) {
                Text(stringResource(R.string.inbox_rename_cancel))
            }
        },
    )
}
