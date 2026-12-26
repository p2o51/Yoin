package com.gpo.yoin.ui.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.res.stringResource
import com.gpo.yoin.R
import com.gpo.yoin.data.inbox.InboxKind
import com.gpo.yoin.ui.component.ReleaseKindFilter
import com.gpo.yoin.ui.component.releaseKindFilterLabel
import com.gpo.yoin.ui.inbox.InboxLanding

/**
 * The views' sub-views for the chip row's split pills (YOI-92): Playlists' All | By You (while the playlists are
 * mixed), Albums' kinds (while the shelf holds two or more), Favorites' groups (while it holds two or more). The
 * Inbox's kinds are its slot's ([inboxTabParts]). Each picks into the state it is handed, kept for the session by
 * LibraryContent; part 0 is always All, which the ✕ goes back to.
 */
@Composable
internal fun rememberLibraryTabParts(
    state: LibraryUiState.Content,
    kindFilter: MutableState<ReleaseKindFilter>,
    favoritesSection: MutableState<LibraryFavoritesSection?>,
    onPlaylistsByYouChange: (Boolean) -> Unit,
): (LibraryTab) -> LibraryTabParts? {
    val all = stringResource(R.string.library_part_all)
    val byYou = stringResource(R.string.library_filter_by_you)
    val kinds = remember(state.albums) {
        state.albums?.let { albums -> ReleaseKindFilter.offeredFor(albums.map { it.releaseType }) }.orEmpty()
    }
    val kindLabels = kinds.map { releaseKindFilterLabel(it) }
    val sections = remember(state.favorites) { favoritesSectionsOffered(state.favorites) }
    val sectionLabels = sections.map { stringResource(it.labelRes()) }
    val byYouOffered = state.playlistsByYou.available
    val byYouOn = state.playlistsByYou.selected
    return { tab ->
        when (tab) {
            LibraryTab.Playlists -> if (byYouOffered) {
                LibraryTabParts(
                    labels = listOf(all, byYou),
                    selected = if (byYouOn) 1 else 0,
                    onSelect = { onPlaylistsByYouChange(it == 1) },
                    tag = "libraryTabPart-Playlists",
                )
            } else {
                null
            }
            LibraryTab.Albums -> if (kinds.isNotEmpty()) {
                LibraryTabParts(
                    labels = kindLabels,
                    selected = kinds.indexOf(kindFilter.value).coerceAtLeast(0),
                    onSelect = { kindFilter.value = kinds[it] },
                    tag = "libraryTabPart-Albums",
                )
            } else {
                null
            }
            LibraryTab.Favorites -> if (sections.isNotEmpty()) {
                LibraryTabParts(
                    labels = listOf(all) + sectionLabels,
                    selected = favoritesSection.value?.let { sections.indexOf(it) + 1 }?.takeIf { it > 0 } ?: 0,
                    onSelect = { favoritesSection.value = if (it == 0) null else sections[it - 1] },
                    tag = "libraryTabPart-Favorites",
                )
            } else {
                null
            }
            else -> null
        }
    }
}

/** The Inbox's kinds its split pill offers: those its entries (listed or archived) are, while two or more. */
internal fun inboxKindsOffered(kinds: Collection<InboxKind>): List<InboxKind> {
    val held = InboxKind.entries.filter { it in kinds }
    return if (held.size >= 2) held else emptyList()
}

/**
 * The kind picked in the Inbox chip's split pill (YOI-92), kept for the session; null is every kind. What was just added
 * ([landing]) being of another kind takes it back to every kind, or the new piece would land nowhere.
 */
@Composable
internal fun rememberInboxKind(landing: InboxLanding?): MutableState<InboxKind?> {
    val kind = rememberSaveable { mutableStateOf<InboxKind?>(null) }
    LaunchedEffect(landing?.entryId) { if (landing != null && landing.hit.kind != kind.value) kind.value = null }
    return kind
}

/** The Inbox chip's split pill: All, then each kind [offered] ([inboxKindsOffered]); [kind] the one picked. */
@Composable
internal fun inboxTabParts(offered: List<InboxKind>, kind: InboxKind?, onKind: (InboxKind?) -> Unit): LibraryTabParts? {
    if (offered.isEmpty()) return null
    val labels = listOf(stringResource(R.string.library_part_all)) + offered.map { stringResource(it.labelRes()) }
    return LibraryTabParts(
        labels = labels,
        selected = kind?.let { offered.indexOf(it) + 1 }?.takeIf { it > 0 } ?: 0,
        onSelect = { onKind(if (it == 0) null else offered[it - 1]) },
        tag = "libraryTabPart-Inbox",
    )
}

private fun LibraryFavoritesSection.labelRes(): Int = when (this) {
    LibraryFavoritesSection.Artists -> R.string.library_favorites_section_artists
    LibraryFavoritesSection.Albums -> R.string.library_favorites_section_albums
    LibraryFavoritesSection.Songs -> R.string.library_favorites_section_songs
}

private fun InboxKind.labelRes(): Int = when (this) {
    InboxKind.Song -> R.string.library_part_songs
    InboxKind.Album -> R.string.library_part_albums
    InboxKind.Playlist -> R.string.library_part_playlists
    InboxKind.Artist -> R.string.library_part_artists
    InboxKind.Image -> R.string.library_part_images
}
