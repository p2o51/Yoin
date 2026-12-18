@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.blend

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.blend.BlendAddResult
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.profile.ProfileManager
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.ExpressiveMediaArtwork
import com.gpo.yoin.ui.component.ExpressiveSegmentChip
import com.gpo.yoin.ui.component.ExpressiveSegmentRow
import com.gpo.yoin.ui.component.YoinLoadingIndicator
import com.gpo.yoin.ui.component.YoinModalBottomSheet
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.experience.rememberYoinHaptics
import com.gpo.yoin.ui.theme.YoinArtworkShapes
import com.gpo.yoin.ui.theme.YoinContainerShapes

/**
 * Cross-source modal picker letting the user choose any supported account from
 * [ProfileManager.profiles], browse/search its Playlists or Songs via `withSourceFor`
 * (without switching `activeProfileId`), and tap to add into the current Blend.
 * Spotify accounts are displayed grayed out / disabled with an explicit explanation.
 */
@Composable
internal fun BlendPickerSheet(
    profileManager: ProfileManager,
    onAddTrack: suspend (Track, Profile) -> BlendAddResult,
    onAddPlaylist: suspend (Playlist, Profile) -> BlendAddResult,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val controller = remember(profileManager) {
        BlendPickerController(
            scope = scope,
            profileManager = profileManager,
            onAddTrack = onAddTrack,
            onAddPlaylist = onAddPlaylist,
        )
    }
    val state by controller.state.collectAsState()

    YoinModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentWindowInsets = {
            BottomSheetDefaults.modalWindowInsets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
        },
    ) {
        BlendPickerSheetBody(
            state = state,
            onSelectAccount = controller::selectAccount,
            onSelectTab = controller::selectTab,
            onQueryChange = controller::updateQuery,
            onRetry = controller::retry,
            onAddPlaylist = controller::addPlaylist,
            onAddTrack = controller::addTrack,
            onClose = onDismiss,
        )
    }
}

@Composable
private fun BlendPickerSheetBody(
    state: BlendPickerUiState,
    onSelectAccount: (String) -> Unit,
    onSelectTab: (BlendPickerTab) -> Unit,
    onQueryChange: (String) -> Unit,
    onRetry: () -> Unit,
    onAddPlaylist: (Playlist) -> Unit,
    onAddTrack: (Track) -> Unit,
    onClose: () -> Unit,
) {
    val haptics = rememberYoinHaptics()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight(0.86f)
            .padding(bottom = navBottom),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(R.string.blend_picker_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            IconButton(
                onClick = {
                    haptics.performTick()
                    onClose()
                },
                modifier = Modifier.handPointer(),
            ) {
                Icon(
                    imageVector = YoinSymbols.Close,
                    contentDescription = stringResource(R.string.blend_cancel),
                )
            }
        }

        if (state.accounts.isNotEmpty()) {
            ExpressiveSegmentRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp)
                    .selectableGroup(),
            ) {
                state.accounts.forEach { account ->
                    val selected = account.profile.id == state.selectedProfileId
                    val label = account.profile.displayName.ifBlank { providerLabel(account.profile.provider) }
                    FilterChip(
                        selected = selected,
                        onClick = {
                            if (account.isSupported) {
                                haptics.performTick()
                                onSelectAccount(account.profile.id)
                            }
                        },
                        enabled = account.isSupported,
                        label = {
                            Text(
                                text = label,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = providerGlyph(account.profile.provider),
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                        elevation = null,
                        border = null,
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.5f),
                            disabledLabelColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                            disabledLeadingIconColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                        ),
                        modifier = Modifier
                            .alpha(if (account.isSupported) 1f else 0.58f)
                            .handPointer(enabled = account.isSupported),
                    )
                }
            }
        }

        if (state.hasUnsupportedSpotify) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = YoinSymbols.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = stringResource(R.string.blend_picker_spotify_unsupported),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (state.selectedProfileId == null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 32.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.blend_picker_no_accounts),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            return
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ExpressiveSegmentChip(
                label = stringResource(R.string.blend_picker_tab_playlists),
                selected = state.selectedTab == BlendPickerTab.PLAYLISTS,
                onClick = {
                    haptics.performTick()
                    onSelectTab(BlendPickerTab.PLAYLISTS)
                },
            )
            ExpressiveSegmentChip(
                label = stringResource(R.string.blend_picker_tab_songs),
                selected = state.selectedTab == BlendPickerTab.SONGS,
                onClick = {
                    haptics.performTick()
                    onSelectTab(BlendPickerTab.SONGS)
                },
            )
        }

        OutlinedTextField(
            value = state.query,
            onValueChange = onQueryChange,
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            leadingIcon = { Icon(YoinSymbols.Search, contentDescription = null) },
            trailingIcon = if (state.query.isNotEmpty()) {
                {
                    IconButton(
                        onClick = { onQueryChange("") },
                        modifier = Modifier.handPointer(),
                    ) {
                        Icon(YoinSymbols.Close, contentDescription = stringResource(R.string.blend_cancel))
                    }
                }
            } else {
                null
            },
            placeholder = {
                Text(
                    text = stringResource(
                        if (state.selectedTab == BlendPickerTab.PLAYLISTS) {
                            R.string.blend_picker_search_playlists
                        } else {
                            R.string.blend_picker_search_songs
                        },
                    ),
                )
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
        )

        Spacer(modifier = Modifier.height(6.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            when {
                state.isLoading -> {
                    Box(modifier = Modifier.fillMaxWidth().padding(top = 48.dp), contentAlignment = Alignment.Center) {
                        YoinLoadingIndicator()
                    }
                }

                state.loadError -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 32.dp, vertical = 40.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.blend_picker_load_error),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        TextButton(onClick = onRetry, modifier = Modifier.handPointer()) {
                            Text(stringResource(R.string.blend_picker_retry))
                        }
                    }
                }

                state.selectedTab == BlendPickerTab.PLAYLISTS -> {
                    val items = state.filteredPlaylists
                    if (items.isEmpty()) {
                        PickerEmptyNote(stringResource(R.string.blend_picker_empty_playlists))
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            items(items = items, key = { it.playlist.id.toString() }) { item ->
                                val key = playlistPickerKey(state.selectedProfileId, item.playlist.id)
                                val songCount = item.playlist.songCount ?: 0
                                val subtitle = if (songCount > 0) {
                                    pluralStringResource(R.plurals.blend_track_count, songCount, songCount)
                                } else {
                                    item.playlist.owner.orEmpty()
                                }
                                PickerItemRow(
                                    title = item.playlist.name,
                                    subtitle = subtitle,
                                    coverUrl = item.coverUrl,
                                    fallbackIcon = YoinSymbols.Playlist,
                                    isAdding = key in state.addingKeys,
                                    isAdded = key in state.addedKeys,
                                    onAdd = {
                                        haptics.performContextClick()
                                        onAddPlaylist(item.playlist)
                                    },
                                )
                            }
                        }
                    }
                }

                else -> {
                    if (state.songs.isEmpty()) {
                        PickerEmptyNote(stringResource(R.string.blend_picker_empty_songs))
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            items(items = state.songs, key = { it.track.id.toString() }) { item ->
                                val key = trackPickerKey(state.selectedProfileId, item.track.id)
                                PickerItemRow(
                                    title = item.track.title.orEmpty(),
                                    subtitle = item.track.artist.orEmpty()
                                        .ifBlank { stringResource(R.string.blend_unknown_artist) },
                                    coverUrl = item.coverUrl,
                                    fallbackIcon = YoinSymbols.MusicNote,
                                    isAdding = key in state.addingKeys,
                                    isAdded = key in state.addedKeys,
                                    onAdd = {
                                        haptics.performContextClick()
                                        onAddTrack(item.track)
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PickerEmptyNote(text: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 40.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun PickerItemRow(
    title: String,
    subtitle: String,
    coverUrl: String?,
    fallbackIcon: androidx.compose.ui.graphics.vector.ImageVector,
    isAdding: Boolean,
    isAdded: Boolean,
    onAdd: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(YoinContainerShapes.ListRow)
            .clickable(enabled = !isAdding, onClick = onAdd)
            .handPointer(enabled = !isAdding)
            .padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExpressiveMediaArtwork(
            model = coverUrl,
            contentDescription = null,
            modifier = Modifier.size(48.dp),
            shape = YoinArtworkShapes.Thumb,
            fallbackIcon = fallbackIcon,
            tonalElevation = 0.dp,
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        Surface(
            shape = RoundedCornerShape(percent = 50),
            color = if (isAdded) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            },
            contentColor = if (isAdded) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.size(34.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                when {
                    isAdding -> CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                    isAdded -> Icon(
                        imageVector = YoinSymbols.Check,
                        contentDescription = stringResource(R.string.blend_picker_added_cd),
                        modifier = Modifier.size(18.dp),
                    )
                    else -> Icon(
                        imageVector = YoinSymbols.Add,
                        contentDescription = stringResource(R.string.blend_picker_add_cd),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}
