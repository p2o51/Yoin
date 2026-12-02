package com.gpo.yoin.ui.memories

import com.gpo.yoin.data.local.LocalRating
import com.gpo.yoin.data.memory.AlbumMemoryCandidate
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.CoverSizes
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.ui.memories.copy.MemoryExcerpt
import com.gpo.yoin.ui.memories.copy.MemoryProseLanguage
import com.gpo.yoin.ui.memories.copy.MemoryVoice
import java.time.ZoneId
import kotlinx.coroutines.CancellationException

/**
 * Resolves an [AlbumMemoryCandidate] into a fully populated [MemoryEntry], combining local
 * facts, ratings, diary notes, cover URLs, optional AI title, and optional Gemini narration.
 */
internal class MemoryEntryResolver(
    private val repository: YoinRepository,
    private val clock: () -> Long,
    private val zone: () -> ZoneId,
    private val appLanguage: () -> MemoryProseLanguage,
    private val narrationSourceProvider: () -> MemoryNarrationSource?,
) {
    suspend fun resolveAlbumMemory(
        candidate: AlbumMemoryCandidate,
        otherSources: Map<String, MemoryProfileSource>,
    ): MemoryEntry {
        val albumId = candidate.memoryAlbumId()
        val rawAlbumId = albumId.rawId
        val other = otherSources[candidate.profileId]?.takeIf { candidate.profileId != repository.currentProfileId() }
        val otherId = other?.profile?.id
        val coverUrl: (CoverRef, Int?) -> String? = other?.resolveCoverUrl
            ?: { ref, size -> repository.resolveCoverUrl(ref, size) }

        val facts = loadAlbumMemoryFacts(repository, albumId, otherId)
        val album = facts.album
        val songs = facts.songs
        val rated = facts.rated
        val averageRating = rated
            .mapNotNull(LocalRating::rating)
            .takeIf(List<Float>::isNotEmpty)
            ?.average()
            ?.toFloat()
            ?: candidate.averageSongRating
        val scoreKind = when {
            candidate.albumRating != null -> MemoryScoreKind.ALBUM_RATING
            averageRating != null -> MemoryScoreKind.AVERAGE_TRACK_RATING
            else -> MemoryScoreKind.NONE
        }
        val score = when (scoreKind) {
            MemoryScoreKind.ALBUM_RATING -> candidate.albumRating
            MemoryScoreKind.AVERAGE_TRACK_RATING -> averageRating
            MemoryScoreKind.NONE -> null
        }

        val review = facts.review
        val writings = facts.writings
        val neoDbState = when {
            candidate.neoDbSynced -> MemoryNeoDbState.SYNCED
            review != null && candidate.albumRating != null -> MemoryNeoDbState.READY
            candidate.albumRating != null -> MemoryNeoDbState.NEEDS_REVIEW
            review != null -> MemoryNeoDbState.NEEDS_RATING
            else -> MemoryNeoDbState.UNAVAILABLE
        }

        val basis = candidate.memoryBasis()
        val copy = composeAlbumMemoryCopy(
            facts = facts,
            basis = basis,
            aiTitle = albumMemoryAiTitle(repository, facts, generate = true, profileId = otherId),
            now = clock(),
            zone = zone(),
            appLanguage = appLanguage(),
        )
        val tracks = copy.tracks
        val history = basis.history
        val today = copy.today
        val copyInput = copy.input
        val voice = copy.voice

        // Gemini narration runs only for the active account's unreviewed albums; other accounts keep local templates.
        val gemini = MemoryVoice.narrationBrief(copyInput, voice, today)?.let { brief ->
            narrationSourceProvider()?.takeIf { other == null }?.let { source ->
                try {
                    source.narrate(albumId, brief)
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (_: Exception) {
                    null
                }
            }
        }
        val narration = gemini?.narration ?: voice.narration
        val question = gemini?.question ?: voice.question
        val artistName = (album?.artist ?: candidate.artistName)?.takeIf(String::isNotBlank)
        val yearText = (album?.year ?: candidate.year)?.toString()

        return MemoryEntry(
            stableId = "album:${candidate.profileId}:${candidate.provider}:$rawAlbumId",
            sourceActivityId = candidate.sessionId,
            entityType = MemoryEntityType.ALBUM,
            entityId = rawAlbumId,
            entityProvider = candidate.provider,
            title = album?.name ?: candidate.albumName,
            supportingText = artistName ?: if (yearText == null) MemoryAlbumFallback else "",
            supportingYear = yearText,
            metaText = null,
            coverArtUrl = album?.coverArt?.let { coverUrl(it, 480) }
                ?: candidate.coverArtUrl
                ?: album?.id?.takeIf { it.provider == MediaId.PROVIDER_SUBSONIC }
                    ?.rawId?.let { raw -> coverUrl(CoverRef.SourceRelative(raw), 480) },
            paletteCoverUrl = album?.coverArt?.let { cover -> coverUrl(cover, CoverSizes.heroPx) },
            timestamp = candidate.lastPlayedAt ?: candidate.firstPlayedAt ?: 0L,
            scoreText = score.formatScore(),
            scoreKind = scoreKind,
            scoreSupportingText = scoreKind.label,
            footerText = buildCollectionFooter(
                songCount = album?.songCount ?: candidate.totalTracks.takeIf { count -> count > 0 },
                durationSeconds = album?.durationSec ?: candidate.durationSeconds,
            ),
            hasAlbumReview = candidate.hasAlbumReview,
            noteCount = candidate.noteCount,
            askAiCount = candidate.askAiCount,
            ratedTrackCount = candidate.ratedTrackCount,
            totalTrackCount = candidate.totalTracks,
            ratingCoverage = candidate.ratingCoverage,
            playCount = candidate.playCount,
            firstPlayedAt = candidate.firstPlayedAt,
            lastPlayedAt = candidate.lastPlayedAt,
            neoDbSynced = candidate.neoDbSynced,
            neoDbState = neoDbState,
            memoryTitle = voice.title,
            review = review,
            writings = writings,
            reasonChips = buildAlbumReasonChips(candidate),
            narrativeCopy = narration,
            playbackSongs = songs,
            tracks = tracks,
            playsInYoin = history?.plays,
            firstHeardAt = history?.firstHeardAt,
            lastHeardAt = history?.lastHeardAt,
            memoryTitleKind = voice.titleKind,
            generatedMemoryTitle = copy.yoinTitle?.text,
            generatedMemoryTitleKind = copy.yoinTitle?.kind,
            proseLanguage = voice.language,
            yoinNarration = narration,
            yoinQuestion = question,
            excerptCandidates = MemoryExcerpt.candidates(copyInput, capped = false, today = today),
            excerptCandidatesMedium = MemoryExcerpt.candidates(copyInput, capped = true, today = today),
            diaryAlbumNotes = diaryAlbumNotes(writings),
            diaryTracks = diaryTracks(tracks, writings),
            otherProfile = other?.profile,
        )
    }
}
