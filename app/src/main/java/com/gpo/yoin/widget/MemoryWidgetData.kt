package com.gpo.yoin.widget

import android.content.Context
import com.gpo.yoin.data.local.LocalRating
import com.gpo.yoin.data.memory.AlbumMemoryCandidate
import com.gpo.yoin.data.memory.AlbumMemoryTitleSource
import com.gpo.yoin.data.memory.memoryEligible
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.shared.memory.ledgerAlbumKey
import com.gpo.yoin.ui.component.ScoreEmblemKind
import com.gpo.yoin.ui.component.albumDisplayName
import com.gpo.yoin.ui.memories.MemoryProfileSource
import com.gpo.yoin.ui.memories.OtherMemoryProfiles
import com.gpo.yoin.ui.memories.albumMemoryAiTitle
import com.gpo.yoin.ui.memories.composeAlbumMemoryCopy
import com.gpo.yoin.ui.memories.containerOtherMemoryProfiles
import com.gpo.yoin.ui.memories.copy.MemoryExcerpt
import com.gpo.yoin.ui.memories.copy.MemoryProseLanguage
import com.gpo.yoin.ui.memories.copy.MemorySentences
import com.gpo.yoin.ui.memories.loadAlbumMemoryFacts
import com.gpo.yoin.ui.memories.memoryAlbumId
import com.gpo.yoin.ui.memories.memoryBasis
import com.gpo.yoin.util.runSuspendCatching
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/** The one memory the Memories widget shows, with what its larger sizes add. */
internal data class MemoryCard(
    val sessionId: Long,
    val albumId: MediaId,
    /** The proposed (AI or the user's own) title; the album name when there is none. */
    val title: String,
    /** True when [title] is a written title, not the album name standing in (the album line then names the album). */
    val titled: Boolean,
    val albumName: String,
    val artistName: String?,
    val coverUrl: String?,
    val score: Float?,
    val scoreKind: ScoreEmblemKind,
    /** One flag per track, album order: the emblem's rings. */
    val trackRated: List<Boolean>,
    val lastHeardAt: Long?,
    /**
     * The excerpt's candidates, best first (MemoryExcerpt's teaser: whole sentences from the review, else a song
     * note, then the shortest note); empty when the user wrote nothing. A size shows the first that fits
     * ([excerptFor]) — never an ellipsis.
     */
    val excerpts: List<String>,
    /**
     * Its album's key in All Memories' ledger (`profileId|provider|albumId`, [ledgerAlbumKey]): a tap opens All
     * Memories with this album's deck open at its card. Null (the previews) opens Home's Memories instead.
     */
    val ledgerKey: String? = null,
) {
    /**
     * The first excerpt that fits [lines] lines of [widthDp] at [fontSp] (a Han character counts one em, a Latin
     * one half, MemorySentences' weighting, with 15% to spare); null when none does.
     */
    fun excerptFor(widthDp: Float, fontSp: Float, lines: Int): String? {
        if (lines <= 0) return null
        val budget = widthDp / fontSp * lines * EXCERPT_FILL
        return excerpts.firstOrNull { MemorySentences.weightedLength(it) <= budget }
    }

    val provider: String get() = albumId.provider

    /** Spotify's artwork rules: nothing over the cover ([widgetCoverTakesOverlay]). */
    val coverTakesOverlay: Boolean get() = widgetCoverTakesOverlay(provider)
}

private const val EXCERPT_FILL = 0.85

/** A memory on the 4×4 timeline. */
internal data class MemoryTimelineItem(
    val sessionId: Long,
    val albumName: String,
    val coverUrl: String?,
    val lastHeardAt: Long?,
    /** Its place in the day's order: a tap shows it ([MemoryWidgetPick.offsetFor]). */
    val orderIndex: Int,
)

/** Everything the Memories widget draws for one offset. */
internal data class MemoryWidgetUi(
    val card: MemoryCard,
    val timeline: List<MemoryTimelineItem>,
    val count: Int,
    val epochDay: Long,
    val offset: Int,
) {
    val pickedIndex: Int get() = MemoryWidgetPick.index(count, epochDay, offset)
}

/**
 * The pool, read once per update, and the card for any offset (Shuffle changes the offset while the widget's
 * session lives, so the card is loaded per offset).
 */
internal class MemoryWidgetPool(
    private val context: Context,
    private val order: List<AlbumMemoryCandidate>,
    private val epochDay: Long,
) {
    val count: Int get() = order.size

    /** Up to [TIMELINE_LIMIT] memories, most recently heard first. */
    private val timeline: List<MemoryTimelineItem> = order.withIndex()
        .sortedByDescending { (_, c) -> c.lastPlayedFromHistoryAt ?: c.lastPlayedAt ?: c.firstPlayedAt ?: 0L }
        .take(TIMELINE_LIMIT)
        .map { (index, c) ->
            MemoryTimelineItem(c.sessionId, albumDisplayName(c.albumName, c.provider), c.coverArtUrl, c.lastPlayedFromHistoryAt, index)
        }

    suspend fun ui(offset: Int): MemoryWidgetUi? {
        val index = MemoryWidgetPick.index(order.size, epochDay, offset)
        if (index < 0) return null
        val card = card(order[index])
        return MemoryWidgetUi(card, timeline, order.size, epochDay, offset)
    }

    private suspend fun card(candidate: AlbumMemoryCandidate): MemoryCard {
        val container = context.yoinContainer
        val repository = container.repository
        val albumId = memoryAlbumId(MediaId(candidate.provider, candidate.albumId))
        // Another account's memory reads that account's rows and cached album, never the source in use.
        val owner = candidate.profileId.takeIf { it != repository.currentProfileId() }
        val facts = runSuspendCatching { loadAlbumMemoryFacts(repository, albumId, owner) }.getOrNull()
        val title = if (owner == null) {
            runSuspendCatching { container.albumMemoryTitleResolver.resolve(candidate) }
                .getOrNull()
                ?.takeIf { it.source != AlbumMemoryTitleSource.ALBUM }
                ?.text
        } else {
            // As the deck titles another account's memory: that account's own title, else its cached AI title.
            runSuspendCatching { container.albumMemoryTitleStore.getTitleFor(owner, albumId) }.getOrNull()
                ?.takeIf(String::isNotBlank)
                ?: facts?.let { f ->
                    runSuspendCatching { albumMemoryAiTitle(repository, f, generate = false, profileId = owner) }.getOrNull()
                }
        }
        val trackRated = facts?.songs?.map { song -> facts.ratings[song.id]?.rating != null }
            ?: List(candidate.totalTracks.coerceAtLeast(0)) { it < candidate.ratedTrackCount }
        val average = facts?.rated?.mapNotNull(LocalRating::rating)?.takeIf { it.isNotEmpty() }?.average()?.toFloat()
            ?: candidate.averageSongRating
        val albumRating = candidate.albumRating?.takeIf { it > 0f }
        val (score, kind) = when {
            albumRating != null -> albumRating to ScoreEmblemKind.Album
            average != null -> average to ScoreEmblemKind.Average
            else -> null to ScoreEmblemKind.Unrated
        }
        val excerpts = facts?.let {
            runSuspendCatching {
                val copy = composeAlbumMemoryCopy(
                    facts = it,
                    basis = candidate.memoryBasis(),
                    aiTitle = title,
                    now = System.currentTimeMillis(),
                    zone = ZoneId.systemDefault(),
                    appLanguage = MemoryProseLanguage.EN,
                )
                MemoryExcerpt.candidates(copy.input, capped = true, today = copy.today).mapNotNull { c -> c.text }.distinct()
            }.getOrNull()
        }.orEmpty()
        // An Apple Music album without its " - EP" / " - Single" (albumDisplayName), as Memories names it.
        val albumName = albumDisplayName(
            name = facts?.album?.name ?: candidate.albumName,
            provider = candidate.provider,
            type = facts?.album?.releaseType,
        )
        return MemoryCard(
            sessionId = candidate.sessionId,
            albumId = albumId,
            title = title ?: albumName,
            titled = title != null,
            albumName = albumName,
            artistName = (facts?.album?.artist ?: candidate.artistName)?.takeIf(String::isNotBlank),
            coverUrl = candidate.coverArtUrl,
            score = score,
            scoreKind = kind,
            trackRated = trackRated,
            lastHeardAt = candidate.lastPlayedFromHistoryAt,
            excerpts = excerpts,
            ledgerKey = ledgerAlbumKey(candidate.profileId, albumId.provider, albumId.rawId),
        )
    }

    companion object {
        const val TIMELINE_LIMIT = 6

        /**
         * The Memory pool — the same memories as the Memories deck: the account in use's memory-eligible albums
         * (AlbumMemoryCandidateBuilder) and every other usable account's (Memories shows every account's
         * memories, owner 2026-11-08). Empty ([count] 0) when there are none; null when the account in use could
         * not be read (no source yet, a failed read), which the widget does not take for "no memories".
         */
        suspend fun load(context: Context, today: LocalDate = LocalDate.now()): MemoryWidgetPool? {
            val container = context.yoinContainer
            if (container.repository.awaitActiveSource(SOURCE_TIMEOUT_MS) == null) return null
            val pool = memoryWidgetCandidates(
                // The eligible candidates only: includeIneligible would also build Rediscover's extra seeds,
                // never memories, and the first read on a cold album cache must not spend its time on them.
                own = { container.repository.getAlbumMemoryCandidates(limit = POOL_LIMIT).memoryEligible(POOL_LIMIT) },
                others = containerOtherMemoryProfiles(container),
                // Local rows and disk-cached albums only (no network), as the deck reads them.
                otherCandidates = { source ->
                    container.repository.getOtherProfileAlbumMemoryCandidates(
                        profileId = source.profile.id,
                        provider = source.provider,
                        resolveCoverUrl = { ref, size -> source.resolveCoverUrl(ref, size) },
                    )
                },
            ) ?: return null
            return MemoryWidgetPool(context, MemoryWidgetPick.dailyOrder(pool) { it.sessionId }, today.toEpochDay())
        }

        private const val POOL_LIMIT = 48
        private const val SOURCE_TIMEOUT_MS = 8_000L
    }
}

/**
 * The widget's pool, as the Memories deck builds its own (MemoriesDeckCoordinator.ensureCandidates): [own] (the
 * account in use) then every account [others] lists. Null when [own] could not be read; another account that
 * fails adds nothing, so one unreachable account never hides the rest.
 */
internal suspend fun memoryWidgetCandidates(
    own: suspend () -> List<AlbumMemoryCandidate>,
    others: OtherMemoryProfiles,
    otherCandidates: suspend (MemoryProfileSource) -> List<AlbumMemoryCandidate>,
): List<AlbumMemoryCandidate>? {
    val mine = runSuspendCatching { own() }.getOrNull() ?: return null
    val sources = runSuspendCatching { others.list() }.getOrDefault(emptyList())
    val theirs = coroutineScope {
        sources
            .map { source -> async { runSuspendCatching { otherCandidates(source) }.getOrDefault(emptyList()) } }
            .awaitAll()
            .flatten()
    }
    return (mine + theirs).distinctBy(AlbumMemoryCandidate::sessionId)
}
