package com.gpo.yoin.ui.blend

import com.gpo.yoin.data.blend.BlendBlockDetail
import com.gpo.yoin.data.blend.BlendBlockKind
import com.gpo.yoin.data.blend.BlendDetail
import com.gpo.yoin.data.blend.BlendTrackItem
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track

/** Blends for the tests and the review renders: a song's or a playlist's title is its id. */
internal fun blendContent(
    vararg blocks: BlendBlockDetail,
    reordering: Boolean = false,
    expanded: Set<String> = emptySet(),
) = BlendDetailUiState.Content(
    detail = BlendDetail("blend", "Night drive", blocks.toList(), 0L, 0L, 0L),
    playableEntries = emptyList(),
    playableIndexByEntryId = emptyMap(),
    coverRefs = emptyList(),
    providers = emptySet(),
    isReorderMode = reordering,
    expandedHiddenBlocks = expanded,
)

internal fun blendSong(id: String) = block(id, BlendBlockKind.TRACK, emptyList())

internal fun blendPlaylist(id: String, vararg items: BlendTrackItem) =
    block(id, BlendBlockKind.PLAYLIST, items.toList())

private fun block(id: String, kind: BlendBlockKind, items: List<BlendTrackItem>) = BlendBlockDetail(
    id = id,
    blendId = "blend",
    position = 0,
    kind = kind,
    provider = MediaId.PROVIDER_SUBSONIC,
    accountKey = null,
    localProfileId = "home",
    resolvedProfileId = "home",
    accountDisplayName = "Home",
    sourceId = id,
    title = id,
    subtitle = "Artist",
    coverArt = null,
    durationSec = 180,
    track = blendTrack(id).takeIf { kind == BlendBlockKind.TRACK },
    tracks = items,
    lastSyncedAt = 0L,
    unavailableReason = null,
)

internal fun blendItem(id: String, hidden: Boolean = false) = BlendTrackItem(
    id = id,
    blockId = "p",
    position = 0,
    track = blendTrack(id),
    isHidden = hidden,
    resolvedProfileId = "home",
    provider = MediaId.PROVIDER_SUBSONIC,
    accountDisplayName = "Home",
    unavailableReason = null,
)

internal fun blendTrack(id: String) = Track(
    id = MediaId(MediaId.PROVIDER_SUBSONIC, id),
    title = id,
    artist = "Artist",
    artistId = null,
    album = null,
    albumId = null,
    coverArt = null,
    durationSec = 180,
    trackNumber = null,
    year = null,
    genre = null,
    userRating = null,
)
