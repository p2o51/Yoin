@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@file:Suppress("ktlint:standard:function-naming") // Composables are PascalCase

package com.gpo.yoin.ui.blend

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import com.gpo.yoin.YoinApplication
import com.gpo.yoin.data.profile.ProviderKind
import com.gpo.yoin.ui.component.SongListItem
import com.gpo.yoin.ui.component.doodle.EmptyDoodle
import com.gpo.yoin.ui.library.EmptyState
import com.gpo.yoin.ui.library.LibrarySearchChipRow
import com.gpo.yoin.ui.library.LibrarySearchFilter
import com.gpo.yoin.ui.library.LibrarySearchPickerBar
import com.gpo.yoin.ui.library.LibrarySearchScope
import com.gpo.yoin.ui.library.PlaylistListItem
import com.gpo.yoin.ui.settings.ProfileCard
import com.gpo.yoin.ui.settings.profileCardsFlow
import kotlinx.coroutines.flow.flowOf
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.gpo.yoin.R
import com.gpo.yoin.data.blend.BlendAddResult
import com.gpo.yoin.data.local.Profile
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.profile.ProfileManager
import com.gpo.yoin.symbols.YoinSymbols
import com.gpo.yoin.ui.component.YoinLoadingIndicator
import com.gpo.yoin.ui.component.YoinModalBottomSheet
import com.gpo.yoin.ui.component.handPointer
import com.gpo.yoin.ui.component.leaving
import com.gpo.yoin.ui.component.rememberListStateFor
import com.gpo.yoin.ui.component.withoutShortWaits
import com.gpo.yoin.ui.experience.rememberYoinHaptics

/**
 * Cross-source modal picker letting the user choose any supported account from
 * [ProfileManager.profiles], browse/search its Playlists or Songs via `withSourceFor`
 * (without switching `activeProfileId`), and tap to add into the current Blend.
 * Search's own top and rows (YOI-146): its pill, the account avatar at its end (its card lists
 * the accounts Blend can add from; Spotify's, which it can't, are left out with a line saying so),
 * its chip row, Library's playlist and song rows.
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
    // The sheet waits for the accounts (a frame or two), so it never opens on "no accounts" first.
    val profiles by remember(profileManager) { profileManager.profiles }.collectAsState(initial = null)
    if (state.accounts.isEmpty() && profiles?.let(::buildPickerAccounts)?.isEmpty() != true) return
    // The accounts Blend can add from, as Search's avatar draws them (their cards: name, picture, shape).
    val container = (LocalContext.current.applicationContext as? YoinApplication)?.container
    val cards by remember(container) { container?.let(::profileCardsFlow) ?: flowOf(emptyList()) }
        .collectAsState(initial = emptyList())
    val accountCards = state.accounts.filter { it.isSupported }.map { account ->
        cards.firstOrNull { it.id == account.profile.id } ?: ProfileCard(
            id = account.profile.id,
            displayName = account.profile.displayName.ifBlank { providerLabel(account.profile.provider) },
            subtitle = null,
            provider = ProviderKind.fromKeyOrSubsonic(account.profile.provider),
            isActive = false,
        )
    }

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
            accountCards = accountCards,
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
internal fun BlendPickerSheetBody(
    state: BlendPickerUiState,
    accountCards: List<ProfileCard>,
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

        // Search's own top (YOI-146): its pill, the account avatar at its end, its chip row.
        val field = rememberTextFieldState(state.query)
        val currentQuery by rememberUpdatedState(state.query)
        val currentOnQueryChange by rememberUpdatedState(onQueryChange)
        LaunchedEffect(field) {
            snapshotFlow { field.text.toString() }.collect { typed ->
                if (typed != currentQuery) currentOnQueryChange(typed)
            }
        }
        LibrarySearchPickerBar(
            field = field,
            placeholder = stringResource(
                if (state.selectedTab == BlendPickerTab.PLAYLISTS) {
                    R.string.blend_picker_search_playlists
                } else {
                    R.string.blend_picker_search_songs
                },
            ),
            searching = state.isLoading && state.selectedTab == BlendPickerTab.SONGS && state.query.isNotBlank(),
            accounts = accountCards,
            selectedAccount = state.selectedProfileId,
            onSelectAccount = onSelectAccount,
            modifier = Modifier.padding(top = 4.dp),
        )

        if (state.selectedProfileId != null) {
            LibrarySearchChipRow(
                catalogScope = null,
                selectedScope = LibrarySearchScope.CurrentLibrary,
                onScopeSelected = {},
                filters = BlendPickerFilters,
                selectedFilter = when (state.selectedTab) {
                    BlendPickerTab.PLAYLISTS -> LibrarySearchFilter.Playlists
                    BlendPickerTab.SONGS -> LibrarySearchFilter.Songs
                },
                onFilterSelected = { filter ->
                    when (filter) {
                        LibrarySearchFilter.Playlists -> onSelectTab(BlendPickerTab.PLAYLISTS)
                        LibrarySearchFilter.Songs -> onSelectTab(BlendPickerTab.SONGS)
                        else -> Unit
                    }
                },
                extra = null,
                onExtraSelected = {},
                fillCanvas = false,
                clearable = false,
                modifier = Modifier.padding(vertical = 8.dp),
            )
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

        // Search's rows: Library's playlist row and song row, an add button at their end.
        // Those of the tab or search before stay until the next ones are there, or the wait is worth a spinner.
        val body = withoutShortWaits(state, waiting = state.phase == BlendPickerPhase.Loading)
        val outdated = body !== state
        AnimatedContent(
            targetState = body,
            // The rows of one phase change in place; only the phases trade places.
            contentKey = { it.phase },
            transitionSpec = { blendSwap() },
            label = "blendPicker",
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) { shown ->
            Box(modifier = Modifier.fillMaxSize().leaving(isLeaving || outdated)) {
                BlendPickerPhaseBody(
                    state = shown,
                    onRetry = onRetry,
                    onAddPlaylist = onAddPlaylist,
                    onAddTrack = onAddTrack,
                )
            }
        }
    }
}

/** What the picker's body shows. */
internal enum class BlendPickerPhase { NoAccounts, Loading, Error, NoPlaylists, Playlists, NoSongs, Songs }

internal val BlendPickerUiState.phase: BlendPickerPhase
    get() = when {
        selectedProfileId == null -> BlendPickerPhase.NoAccounts
        isLoading -> BlendPickerPhase.Loading
        loadError -> BlendPickerPhase.Error
        selectedTab == BlendPickerTab.PLAYLISTS ->
            if (filteredPlaylists.isEmpty()) BlendPickerPhase.NoPlaylists else BlendPickerPhase.Playlists
        songs.isEmpty() -> BlendPickerPhase.NoSongs
        else -> BlendPickerPhase.Songs
    }

@Composable
private fun BlendPickerPhaseBody(
    state: BlendPickerUiState,
    onRetry: () -> Unit,
    onAddPlaylist: (Playlist) -> Unit,
    onAddTrack: (Track) -> Unit,
) {
    val haptics = rememberYoinHaptics()
    when (state.phase) {
        BlendPickerPhase.NoAccounts -> Box(
            modifier = Modifier
                .fillMaxSize()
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

        BlendPickerPhase.Loading -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            YoinLoadingIndicator()
        }

        // Scrolls, so Retry is in reach when the sheet is short (a phone on its side).
        BlendPickerPhase.Error -> Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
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

        BlendPickerPhase.NoPlaylists -> EmptyState(
            message = stringResource(R.string.blend_picker_empty_playlists),
            doodle = EmptyDoodle.NoResults,
        )

        BlendPickerPhase.NoSongs -> EmptyState(
            message = stringResource(R.string.blend_picker_empty_songs),
            doodle = EmptyDoodle.NoResults,
        )

        BlendPickerPhase.Playlists -> LazyColumn(
            state = rememberListStateFor(state.selectedProfileId, state.playlists, state.query),
            contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
        ) {
            items(items = state.filteredPlaylists, key = { it.playlist.id.toString() }) { item ->
                val key = playlistPickerKey(state.selectedProfileId.orEmpty(), item.playlist.id)
                val adding = key in state.addingKeys
                val add = {
                    haptics.performContextClick()
                    onAddPlaylist(item.playlist)
                }
                PlaylistListItem(
                    playlist = item.playlist,
                    onClick = add,
                    coverArtUrl = item.coverUrl,
                    enabled = !adding,
                    trailingContent = {
                        PickerAddButton(adding, isAdded = key in state.addedKeys, onAdd = add)
                    },
                )
            }
        }

        BlendPickerPhase.Songs -> LazyColumn(
            state = rememberListStateFor(state.selectedProfileId, state.songs),
            contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
        ) {
            items(items = state.songs, key = { it.track.id.toString() }) { item ->
                val key = trackPickerKey(state.selectedProfileId.orEmpty(), item.track.id)
                val adding = key in state.addingKeys
                val add = {
                    if (!adding) {
                        haptics.performContextClick()
                        onAddTrack(item.track)
                    }
                }
                SongListItem(
                    title = item.track.title.orEmpty(),
                    artist = item.track.artist.orEmpty()
                        .ifBlank { stringResource(R.string.blend_unknown_artist) },
                    album = item.track.album.orEmpty(),
                    durationSeconds = item.track.durationSec,
                    coverArtUrl = item.coverUrl,
                    onClick = add,
                    extractBackdropColors = false,
                    isExplicit = item.track.isExplicit,
                    trailingContent = {
                        PickerAddButton(adding, isAdded = key in state.addedKeys, onAdd = add)
                    },
                )
            }
        }
    }
}

/** The picker's types: Search's Playlists and Songs chips. */
private val BlendPickerFilters = listOf(LibrarySearchFilter.Playlists, LibrarySearchFilter.Songs)

/** A row's add: + until it is in the Blend (✓), a spinner while it goes in. Search's library button's size. */
@Composable
internal fun PickerAddButton(isAdding: Boolean, isAdded: Boolean, onAdd: () -> Unit) {
    // The plus's own colour: the button dims the moment it is off, while the plus is still fading out.
    val plusTint = IconButtonDefaults.iconButtonColors().contentColor
    IconButton(
        onClick = onAdd,
        enabled = !isAdding && !isAdded,
        modifier = Modifier.handPointer(enabled = !isAdding && !isAdded),
    ) {
        val face = when {
            isAdding -> PickerAddFace.Adding
            isAdded -> PickerAddFace.Added
            else -> PickerAddFace.Add
        }
        AnimatedContent(
            // Added at once: the plus turns straight into the tick.
            targetState = withoutShortWaits(face, waiting = isAdding),
            transitionSpec = {
                if (initialState == PickerAddFace.Add && targetState == PickerAddFace.Added) blendTick() else blendSwap()
            },
            contentAlignment = Alignment.Center,
            label = "pickerAdd",
        ) { shown ->
            when (shown) {
                PickerAddFace.Adding -> CircularProgressIndicator(
                    modifier = Modifier.silentWhile(isLeaving).size(22.dp),
                    strokeWidth = 2.dp,
                )
                PickerAddFace.Added -> Icon(
                    imageVector = YoinSymbols.Check,
                    contentDescription = stringResource(R.string.blend_picker_added_cd),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.silentWhile(isLeaving),
                )
                PickerAddFace.Add -> Icon(
                    imageVector = YoinSymbols.Add,
                    contentDescription = stringResource(R.string.blend_picker_add_cd),
                    tint = plusTint,
                    modifier = Modifier.silentWhile(isLeaving),
                )
            }
        }
    }
}

private enum class PickerAddFace { Add, Adding, Added }
