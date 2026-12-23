package com.gpo.yoin.ui.nowplaying

import androidx.media3.common.Player
import com.gpo.yoin.R
import com.gpo.yoin.data.model.LyricCredits
import com.gpo.yoin.data.model.Lyrics as SourceLyrics
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.repository.LyricsLoadCoordinator
import com.gpo.yoin.data.repository.LyricsRequest
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.player.PlaybackState
import com.gpo.yoin.ui.common.UiText

internal data class LyricsUiState(
    val lyrics: List<LyricLine>,
    val credits: LyricCredits?,
    val loading: Boolean,
    val showTranslation: Boolean,
    val actionInFlight: LyricsAction?,
    val ownerSongId: String?,
)

internal data class LyricsPreloadState(
    val upNextSongId: String?,
    val lyricsBySongId: Map<String, UpNextLyrics>,
) {
    /**
     * The next song's timed lyrics for the outro handover: they rise during the current song's
     * final line and transition without a loading beat. Untimed lyrics are preloaded as well, but
     * are not choreographed into the outro.
     */
    val upNextTimed: UpNextLyrics?
        get() = upNextSongId?.let(lyricsBySongId::get)
            ?.takeIf { entry -> entry.lines.any { it.startMs != null } }
}

/**
 * Resolves the next track to play. Uses [PlaybackState.nextTrack] when the backend supplies it
 * (Media3); otherwise inspects the ordered queue only when shuffle and repeat-one are off.
 */
internal fun PlaybackState.resolvedNextTrack(): Track? {
    nextTrack?.let { return it }
    if (shuffleEnabled || repeatMode == Player.REPEAT_MODE_ONE) return null
    val current = currentTrack ?: return null
    if (queue.getOrNull(currentIndex)?.id != current.id) return null
    val next = queue.getOrNull(currentIndex + 1)
        ?: queue.firstOrNull().takeIf { repeatMode == Player.REPEAT_MODE_ALL }
    return next?.takeIf { it.id != current.id }
}

/**
 * The queue items whose lyrics are worth fetching before they play, in play order: the resolved
 * next track, then what follows it. Only order the backend actually knows: under shuffle without
 * a backend-resolved next track (Spotify App Remote keeps its shuffle order to itself) only the
 * songs the user queued up are certain, so only those count. Nothing under repeat-one.
 */
internal fun PlaybackState.lyricsPrefetchCandidates(limit: Int = LyricsLoadCoordinator.MAX_PREFETCH): List<Track> {
    if (repeatMode == Player.REPEAT_MODE_ONE) return emptyList()
    val current = currentTrack ?: return emptyList()
    val queueMatches = queue.getOrNull(currentIndex)?.id == current.id
    val ordered = when {
        !queueMatches -> emptyList()
        upcoming.isEmpty() -> emptyList()
        !shuffleEnabled || nextTrack != null -> upcoming
        else -> upcoming.takeWhile { it in userQueued }
    }.mapNotNull(queue::getOrNull)
    return (listOfNotNull(resolvedNextTrack()) + ordered)
        .filter { it.id != current.id }
        .distinctBy { it.id }
        .take(limit)
}

internal fun Track.toLyricsRequest(): LyricsRequest = LyricsRequest(
    trackId = id,
    title = title,
    artist = artist,
    durationMs = durationSec?.times(1_000L),
    album = album,
)

/** What lyrics search starts with for this song. */
internal fun Track.lyricsQuery(): String =
    listOf(title.orEmpty(), artist.orEmpty()).map(String::trim).filter(String::isNotEmpty).joinToString(" ")

internal fun SourceLyrics.toUiLyrics(): List<LyricLine> = when (this) {
    is SourceLyrics.Synced -> lines.map { syncedLine ->
        LyricLine(
            startMs = syncedLine.startMs,
            text = syncedLine.text,
        )
    }
    is SourceLyrics.Unsynced -> text.lineSequence()
        .map(String::trim)
        .filter(String::isNotEmpty)
        .map { line -> LyricLine(startMs = null, text = line) }
        .toList()
}

internal fun YoinRepository.LyricsSearchCandidate.toUi(): LyricsSearchResultUi =
    LyricsSearchResultUi(
        providerName = providerName,
        songId = songId,
        title = title,
        artist = artist,
    )

internal fun YoinRepository.LyricsSearchProviderSection.toUi(): LyricsSearchProviderUi =
    LyricsSearchProviderUi(
        providerName = providerName,
        results = candidates.map { it.toUi() },
        errorMessage = errorMessage?.let { UiText.Res(R.string.np_msg_couldnt_search) },
    )

internal fun lyricsAppliedFrom(providerName: String): UiText = when (providerName) {
    "qq" -> UiText.Res(R.string.np_msg_lyrics_applied_qq)
    "netease" -> UiText.Res(R.string.np_msg_lyrics_applied_netease)
    "huawei" -> UiText.Res(R.string.np_msg_lyrics_applied_huawei)
    "lrclib" -> UiText.Res(R.string.np_msg_lyrics_applied_lrclib)
    else -> UiText.Res(R.string.np_msg_lyrics_applied_from, listOf(providerName))
}

internal fun lyricsTranslatedFrom(providerName: String): UiText = when (providerName) {
    "qq" -> UiText.Res(R.string.np_msg_lyrics_translated_qq)
    "netease" -> UiText.Res(R.string.np_msg_lyrics_translated_netease)
    "huawei" -> UiText.Res(R.string.np_msg_lyrics_translated_huawei)
    "lrclib" -> UiText.Res(R.string.np_msg_lyrics_translated_lrclib)
    else -> UiText.Res(R.string.np_msg_lyrics_translated_from, listOf(providerName))
}
