package com.gpo.yoin.widget

import android.content.Context
import com.gpo.yoin.R
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.player.continueon.rawContextId
import com.gpo.yoin.ui.component.albumDisplayName
import com.gpo.yoin.ui.component.shownAlbum

/** What Continue playing (继续播放) is showing. */
internal enum class ContinuePlayingMode {
    /** Nothing loaded in the player: the place the user stopped (or, before any, the latest play). */
    Resume,

    /** A song is playing: pause and next. */
    Playing,

    /** A song is loaded but paused: play and next. */
    Paused,
}

/** Where the lead's tap goes. */
internal sealed interface ContinuePlayingOpen {
    data class Detail(val entity: WidgetEntity, val id: MediaId) : ContinuePlayingOpen

    data object NowPlaying : ContinuePlayingOpen

    data object App : ContinuePlayingOpen
}

/** What the play key does when tapped, decided when the widget is drawn (it is redrawn on every change). */
internal sealed interface ContinuePlayingPlay {
    /** Cold: read the queue the user stopped in and play from the song and spot ([WidgetPlayActivity]). */
    data object Resume : ContinuePlayingPlay

    /** No resume point yet (first install of the redesign): play this recent album / playlist from its top. */
    data class Item(val item: PlayItem) : ContinuePlayingPlay

    /** A loaded player: toggle or skip, in the background ([WidgetTransportAction]) or through the host Activity. */
    data class Transport(val inBackground: Boolean) : ContinuePlayingPlay
}

/** One lead as a size draws it: the words and the cover. */
internal data class ContinuePlayingLead(
    /** The song (or, before any resume point, the album / playlist). */
    val title: String,
    /** 「从「专辑」继续播放」 while stopped; "Album · Artist" while a song is loaded. */
    val subtitle: String,
    val coverUrl: String?,
    /** Album or playlist: the 2×2's backing shape (Bun / Ghostish). */
    val entity: WidgetEntity,
)

/** Continue playing's content, built once per update ([ContinuePlayingData.load]) and drawn at every size. */
internal data class ContinuePlayingUi(
    val mode: ContinuePlayingMode,
    /** What the 2×2, 4×2 and 4×4 show: the album or playlist it plays from. */
    val lead: ContinuePlayingLead,
    /**
     * What the 1×2 and 1×4 show (owner, 2026-11-29): albums only — a playlist's shape doesn't join the Bun there,
     * so a playlist gives way to the album of the song.
     */
    val albumLead: ContinuePlayingLead,
    val open: ContinuePlayingOpen,
    val play: ContinuePlayingPlay,
    /** A few recently played, newest first, without the lead. */
    val recents: List<PlayItem>,
) {
    val playing: Boolean get() = mode == ContinuePlayingMode.Playing
    val hasNext: Boolean get() = mode != ContinuePlayingMode.Resume

    // The lead's words and cover, for the sizes that take the album or playlist as it is.
    val title: String get() = lead.title
    val subtitle: String get() = lead.subtitle
    val coverUrl: String? get() = lead.coverUrl
    val entity: WidgetEntity get() = lead.entity
}

internal object ContinuePlayingData {
    suspend fun load(context: Context): ContinuePlayingUi? {
        val container = context.yoinContainer
        val recents = WidgetData.playItems(context, limit = RECENT_LIMIT + 1)
        val repository = container.repository
        val live = WidgetNowPlaying.live
        val point = WidgetResumeStore(context).read(repository.currentProfileId())
        return build(
            from = { name -> context.getString(R.string.widget_continue_from, name) },
            live = live,
            point = point,
            recents = recents,
        ) { key -> repository.resolveCoverUrl(CoverRef.fromStorageKey(key), COVER_PX) }
    }

    /**
     * Pure assembly (tested): the live song first, else the resume point, else the latest play. [from] words the
     * resume line (「从「%s」继续播放」); [coverUrl] resolves a cover storage key.
     */
    fun build(
        from: (String) -> String,
        live: WidgetLiveTrack?,
        point: WidgetResumePoint?,
        recents: List<PlayItem>,
        coverUrl: (String?) -> String?,
    ): ContinuePlayingUi? {
        if (live != null) {
            val track = live.track
            val contextItem = recents.firstOrNull { it.matches(live.activityContext.contextId()) }
            val songCover = coverUrl(CoverRef.toStorageKey(track.coverArt))
            val line = listOf(track.shownAlbum, track.artist.orEmpty()).filter(String::isNotBlank).joinToString(" · ")
            val playlist = contextItem?.entity == WidgetEntity.PLAYLIST
            val albumLead = ContinuePlayingLead(track.title.orEmpty(), line, songCover ?: contextItem?.coverUrl.takeUnless { playlist }, WidgetEntity.ALBUM)
            return ContinuePlayingUi(
                mode = if (live.playing) ContinuePlayingMode.Playing else ContinuePlayingMode.Paused,
                lead = if (playlist) albumLead.copy(coverUrl = contextItem?.coverUrl ?: songCover, entity = WidgetEntity.PLAYLIST) else albumLead,
                albumLead = albumLead,
                open = ContinuePlayingOpen.NowPlaying,
                play = ContinuePlayingPlay.Transport(inBackground = live.controllableInBackground),
                recents = recents.filterNot { it === contextItem }.take(RECENT_LIMIT),
            )
        }
        if (point != null) {
            val contextItem = recents.firstOrNull { it.matches(point.contextId) }
            val playlist = point.context == WidgetResumePoint.Kind.Playlist
            val detailId = point.contextId?.takeIf(String::isNotBlank)
                ?.let { id -> MediaId(point.provider, rawContextId(id, point.provider)) }
                ?.takeIf { point.context == WidgetResumePoint.Kind.Album || playlist }
            val song = point.trackTitle?.takeIf(String::isNotBlank) ?: point.displayTitle
            val songCover = coverUrl(point.coverKey)
            val album = point.albumName?.let { albumDisplayName(it, point.provider) }?.takeIf(String::isNotBlank)
            val albumLead = ContinuePlayingLead(
                title = song,
                subtitle = album?.let(from) ?: point.artistName.orEmpty(),
                coverUrl = songCover ?: contextItem?.coverUrl.takeUnless { playlist },
                entity = WidgetEntity.ALBUM,
            )
            val lead = if (playlist) {
                ContinuePlayingLead(
                    title = song,
                    subtitle = point.contextName?.takeIf(String::isNotBlank)?.let(from) ?: albumLead.subtitle,
                    coverUrl = contextItem?.coverUrl ?: songCover,
                    entity = WidgetEntity.PLAYLIST,
                )
            } else {
                albumLead
            }
            return ContinuePlayingUi(
                mode = ContinuePlayingMode.Resume,
                lead = lead,
                albumLead = albumLead,
                open = detailId?.let { ContinuePlayingOpen.Detail(if (playlist) WidgetEntity.PLAYLIST else WidgetEntity.ALBUM, it) }
                    ?: ContinuePlayingOpen.App,
                play = ContinuePlayingPlay.Resume,
                recents = recents.filterNot { it === contextItem }.take(RECENT_LIMIT),
            )
        }
        // Before any resume point: the latest album (the small sizes show albums only), else playlist, played from
        // its top. Artists can't be played on.
        val first = recents.firstOrNull { it.entity == WidgetEntity.ALBUM }
            ?: recents.firstOrNull { it.entity == WidgetEntity.PLAYLIST }
            ?: return null
        val lead = ContinuePlayingLead(first.title, first.subtitle, first.coverUrl, first.entity)
        return ContinuePlayingUi(
            mode = ContinuePlayingMode.Resume,
            lead = lead,
            albumLead = lead.copy(entity = WidgetEntity.ALBUM),
            open = ContinuePlayingOpen.Detail(first.entity, first.id),
            play = ContinuePlayingPlay.Item(first),
            recents = recents.filterNot { it === first }.take(RECENT_LIMIT),
        )
    }

    private fun PlayItem.matches(contextId: String?): Boolean {
        contextId ?: return false
        return id.toString() == contextId || id.rawId == contextId.removePrefix("${id.provider}:")
    }

    private fun ActivityContext.contextId(): String? = when (this) {
        is ActivityContext.Album -> albumId
        is ActivityContext.Playlist -> playlistId
        is ActivityContext.Artist -> artistId
        else -> null
    }

    const val RECENT_LIMIT = 5
    private const val COVER_PX = 300
}
