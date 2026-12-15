package com.gpo.yoin.ui.desktop

import com.gpo.yoin.data.local.ActivityEntityType
import com.gpo.yoin.data.local.ActivityEvent
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.ui.component.albumDisplayName
import com.gpo.yoin.ui.home.activityEntityRawId
import com.gpo.yoin.ui.home.buildActivityCoverArtUrl
import com.gpo.yoin.ui.home.selectHomeActivities

/**
 * The rail's covers: the albums, artists and playlists the listener went
 * back to (Home's Activities, newest first), then the library's playlists
 * not already among them. Each key is the page's MediaId, so the page open
 * in the stage and the album playing find their cover.
 */
internal fun desktopRailItems(
    activities: List<ActivityEvent>,
    playlists: List<Playlist>,
    buildCoverArtUrl: (String) -> String,
    limit: Int = DesktopRailLimit,
): List<DesktopRailItem> {
    val recent = selectHomeActivities(activities).mapNotNull { activity ->
        val kind = when (activity.entityType) {
            ActivityEntityType.ALBUM.name -> DesktopRailItem.Kind.Album
            ActivityEntityType.ARTIST.name -> DesktopRailItem.Kind.Artist
            ActivityEntityType.PLAYLIST.name -> DesktopRailItem.Kind.Playlist
            else -> return@mapNotNull null
        }
        DesktopRailItem(
            key = "${activity.provider}:${activityEntityRawId(activity, activity.entityId)}",
            kind = kind,
            title = if (kind == DesktopRailItem.Kind.Album) {
                albumDisplayName(activity.title, activity.provider)
            } else {
                activity.title
            },
            subtitle = activity.subtitle,
            coverUrl = buildActivityCoverArtUrl(activity, buildCoverArtUrl),
        )
    }
    val seen = recent.mapTo(HashSet()) { it.key }
    val library = playlists.mapNotNull { playlist ->
        val key = playlist.id.toString()
        if (!seen.add(key)) return@mapNotNull null
        DesktopRailItem(
            key = key,
            kind = DesktopRailItem.Kind.Playlist,
            title = playlist.name,
            subtitle = playlist.owner.orEmpty(),
            coverUrl = when (val cover = playlist.coverArt) {
                is CoverRef.Url -> cover.url
                is CoverRef.SourceRelative -> buildCoverArtUrl(cover.coverArtId).takeIf { it.isNotBlank() }
                null -> null
            },
        )
    }
    return (recent + library).take(limit)
}

/** The rail holds this many covers at most (about two screens of a 900dp window). */
internal const val DesktopRailLimit = 40
