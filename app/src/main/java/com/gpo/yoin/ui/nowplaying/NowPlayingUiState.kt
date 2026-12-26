package com.gpo.yoin.ui.nowplaying


import com.gpo.yoin.data.repository.ActivityContext
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.data.model.LibraryMembership
import com.gpo.yoin.data.model.LyricCredits
import com.gpo.yoin.data.source.ServiceFeatureCatalog
import com.gpo.yoin.data.source.ServiceFeatures
import com.gpo.yoin.player.PlayMode
import com.gpo.yoin.player.QueueEdit
import com.gpo.yoin.player.SpatialPlayback

sealed interface NowPlayingUiState {

    data object Idle : NowPlayingUiState

    /**
     * User tapped a track on a provider whose playback backend is still
     * coming up (e.g. Spotify App Remote negotiating the connection).
     * Display the target track's title/cover as "about to play" but do NOT
     * render controls as active, do NOT advance progress. A successful
     * first PlayerState transitions to [Playing]; a failure transitions to
     * [ConnectError].
     */
    data class Launching(
        val songTitle: String,
        val artist: String,
        val albumName: String,
        val coverArtUrl: String?,
        val durationMs: Long,
        val hint: UiText,
    ) : NowPlayingUiState

    /**
     * Backend refused / lost the connection while trying to play the
     * target track. Surface a dedicated error state so UI can render a
     * clear message instead of faking a playing-but-stuck screen.
     */
    data class ConnectError(
        val songTitle: String,
        val artist: String,
        val coverArtUrl: String?,
        val message: UiText,
        /** Spotify here didn't answer: the page offers to open it. */
        val opensSpotify: Boolean = false,
    ) : NowPlayingUiState

    /**
     * NOTE: deliberately does NOT carry the playhead position or buffered
     * position — those tick 4×/s and would defeat data-class equality
     * dedup, recomposing the whole Now Playing tree per tick. Consumers
     * read [com.gpo.yoin.ui.nowplaying.NowPlayingViewModel.positionMs] /
     * [com.gpo.yoin.ui.nowplaying.NowPlayingViewModel.bufferedMs] instead.
     */
    data class Playing(
        val songTitle: String,
        val artist: String,
        val albumName: String,
        val coverArtUrl: String?,
        /**
         * The player means to play ([com.gpo.yoin.player.PlaybackState.playWhenReady]):
         * held through a seek's or skip's buffering dip, so the PLAY/PAUSE
         * label, the hero stretch, the wave and the background's pulse key
         * don't flicker while Media3 re-buffers.
         */
        val isPlaying: Boolean,
        val durationMs: Long,
        val songId: String,
        /** The track's score, 0.0–10.0; null when it was never rated (the bar is empty, no number). */
        val rating: Float?,
        val isStarred: Boolean,
        /**
         * Spotify's answers that came in late and flipped [isStarred]: each
         * crossfades the heart quietly instead of beating
         * ([com.gpo.yoin.ui.component.FavoriteGlyph]); any other change
         * animates it as ever.
         */
        val favoriteQuietFlips: Int = 0,
        val lyrics: List<LyricLine>,
        /** Credits the lyrics source wrote into the lyrics, moved to About (owner 2026-11-05). */
        val lyricCredits: LyricCredits? = null,
        val showLyricsTranslation: Boolean,
        val lyricsActionInFlight: LyricsAction?,
        /**
         * True while the lyrics fetch is in flight (cache miss → provider
         * fallback). UI renders a loading affordance instead of the
         * "No lyrics available" empty state.
         */
        val lyricsLoading: Boolean,
        val queue: List<QueueItem>,
        val currentQueueIndex: Int,
        /** [queue] indices still to play, in play order (the queue sheet's lists). */
        val upcomingQueue: List<Int> = emptyList(),
        /** What the queue sheet may change here (Spotify: nothing). */
        val queueEdit: QueueEdit = QueueEdit.None,
        val playMode: PlayMode,
        val albumId: String?,
        val artistId: String?,
        val activityContext: ActivityContext,
        val serviceFeatures: ServiceFeatures = ServiceFeatureCatalog.subsonic,
        val libraryMembership: LibraryMembership = LibraryMembership.Unknown,
        val libraryActionInFlight: Boolean = false,
        /** What a Subsonic server says about the song (format, quality, its own rating…), for the spine. */
        val spineFacts: SpineSourceFacts? = null,
        /**
         * The other Spotify Connect device (a speaker, a computer) the song plays on, which the
         * controls drive; the Devices pill shows its name. Null on this phone.
         */
        val playingOn: String? = null,
        /** The format tags of what is playing ("FLAC 24/96", "5.1"); empty where nothing is known. */
        val formatTags: List<String> = emptyList(),
        /** The file's codec tag while a transcode of it plays; null otherwise. */
        val transcodedFrom: String? = null,
        /** Whether the system spatializes what plays, for the "Spatial" tag. */
        val spatialPlayback: SpatialPlayback = SpatialPlayback.NotMultichannel,
        /** The next song's timed lyrics, fetched ahead for the outro hand-over. */
        val upNextLyrics: UpNextLyrics? = null,
        /** The service marks the song explicit: the title wears the "E" badge. */
        val isExplicit: Boolean = false,
        /**
         * An Inbox entry's own audio plays (Inbox phase 2, [com.gpo.yoin.data.model.Track.isTemporary]): the 收件箱
         * badge, 收进资料库 for the heart, the rating and notes locked. Null for every account's songs.
         */
        val temporary: NowPlayingTemporaryUi? = null,
        /** A song, not a podcast episode or another non-music item Spotify plays: About links to Genius only then. */
        val isSong: Boolean = true,
    ) : NowPlayingUiState
}

/**
 * The song that plays next, with its timed lyrics, prefetched during the
 * current song so the lyrics view can reveal it in the outro and hand over
 * without a loading state.
 */
data class UpNextLyrics(
    val songId: String,
    val title: String,
    val artist: String,
    val lines: List<LyricLine>,
    val credits: LyricCredits? = null,
    val providerName: String? = null,
    val providerSongId: String? = null,
)

data class LyricLine(
    val startMs: Long?,
    val text: String,
    val translation: String? = null,
)

enum class LyricsAction {
    Search,
    Translate,
    Apply,
}

data class LyricsSearchState(
    val isOpen: Boolean = false,
    val query: String = "",
    val loading: Boolean = false,
    val applyingCandidateKey: String? = null,
    val providers: List<LyricsSearchProviderUi> = emptyList(),
    /** The words [providers]' results were found for; [query] runs ahead of it until the next answer. Null: no results. */
    val resultsQuery: String? = null,
    val errorMessage: UiText? = null,
    /** [errorMessage] is the search's own, which can be tried again. */
    val searchFailed: Boolean = false,
    /** The lyrics on screen are the user's own pick, so the list offers the way back to the original. */
    val canRestoreOriginal: Boolean = false,
    /** Where the lyrics on screen come from; not always one of [providers] (a server's own lyrics). */
    val providerInUse: String? = null,
) {
    val restoringOriginal: Boolean
        get() = applyingCandidateKey == RESTORE_ORIGINAL_KEY

    companion object {
        /** [applyingCandidateKey] while the original is being restored; a result's key always has a colon. */
        const val RESTORE_ORIGINAL_KEY = "original"
    }
}

data class LyricsSearchProviderUi(
    val providerName: String,
    val results: List<LyricsSearchResultUi> = emptyList(),
    val errorMessage: UiText? = null,
)

data class LyricsSearchResultUi(
    val providerName: String,
    val songId: String,
    val title: String,
    val artist: String,
) {
    val stableKey: String
        get() = "$providerName:$songId"
}

data class LyricsTranslationSwitchOfferUi(
    val providerName: String,
)

data class QueueItem(
    val songId: String,
    val title: String,
    val artist: String,
    val coverArtUrl: String?,
    /** Stable through moves (the player's own entry id); defaults to the song id. */
    val entryId: String = songId,
    /** Added by the user (Play next / Add to queue): Spotify's "Next in queue". */
    val userQueued: Boolean = false,
)
