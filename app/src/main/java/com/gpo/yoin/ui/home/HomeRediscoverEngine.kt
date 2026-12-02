package com.gpo.yoin.ui.home

import com.gpo.yoin.R
import com.gpo.yoin.data.local.PlayHistory
import com.gpo.yoin.data.local.PlayHistoryDao
import com.gpo.yoin.data.local.SongMemoryAggregate
import com.gpo.yoin.data.local.SongNote
import com.gpo.yoin.data.memory.AlbumMemoryCandidate
import com.gpo.yoin.data.memory.AlbumMemoryTitleSource
import com.gpo.yoin.data.memory.REDISCOVER_AWAY_MS
import com.gpo.yoin.data.memory.RediscoverPick
import com.gpo.yoin.data.memory.RediscoverSongPick
import com.gpo.yoin.data.memory.RediscoverSongSource
import com.gpo.yoin.data.memory.memoryEligible
import com.gpo.yoin.data.memory.mixRediscoverShelf
import com.gpo.yoin.data.memory.selectRediscover
import com.gpo.yoin.data.memory.selectRediscoverNotes
import com.gpo.yoin.data.memory.selectRediscoverShelf
import com.gpo.yoin.data.memory.selectRediscoverSongs
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.shared.notes.NoteMarkup
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.ui.component.albumDisplayName
import com.gpo.yoin.ui.memories.MemoryEntityType
import com.gpo.yoin.ui.memories.MemoryScoreKind
import com.gpo.yoin.ui.memories.ResolvedMemoryTitle
import com.gpo.yoin.util.runSuspendCatching
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal const val MEMORY_CANDIDATE_LIMIT = 48
internal const val REDISCOVER_SONG_QUERY_LIMIT = 64
internal const val JBI_NOTE_READ_LIMIT = 12

private val MemoryDateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d", Locale.US)

/** Room-backed [RediscoverSongSource] querying eligible songs from [PlayHistoryDao]. */
internal class RoomRediscoverSongSource(
    private val playHistoryDao: PlayHistoryDao,
) : RediscoverSongSource {
    override suspend fun load(
        provider: String,
        profileId: String,
        playedBefore: Long,
        limit: Int,
    ): List<SongMemoryAggregate> = playHistoryDao.getRediscoverSongs(
        profileId = profileId,
        provider = provider,
        playedBefore = playedBefore,
        limit = limit,
    )
}

/**
 * Shared memory-signal snapshot feeding the header pill, Jump Back In memory cards, cover memory
 * marks, and the Rediscover shelf.
 */
internal data class MemorySignals(
    val pill: HomeMemoryPill,
    val memoryCard: Pair<HomeWidgetCard, MediaId?>?,
    val extraMemoryCards: List<Pair<HomeWidgetCard, MediaId?>> = emptyList(),
    val pool: List<AlbumMemoryCandidate> = emptyList(),
    val songs: List<SongMemoryAggregate> = emptyList(),
    val stamp: Long? = null,
) {
    /** Raw album id to cover memory mark map derived from [pool]. */
    val albumMarks: Map<String, HomeAlbumMemoryMark> = homeAlbumMemoryMarks(pool)
}

/** Primary and overflow noted-track wide cards for Jump Back In. */
internal data class NotedCards(
    val primary: Pair<HomeWidgetCard, MediaId>?,
    val extras: List<Pair<HomeWidgetCard, MediaId>>,
)

/** Recently added library items split into track and album halves. */
internal data class RecentlyAdded(
    val tracks: List<Track> = emptyList(),
    val albums: List<Album> = emptyList(),
)

internal fun HomeUiState.Content.recentlyAdded(): RecentlyAdded =
    RecentlyAdded(tracks = recentlyAddedTracks, albums = recentlyAddedAlbums)

/**
 * Builds Home memory signals, noted-track wide cards, and Rediscover shelf items while tracking
 * live play-history removals so played albums and tracks stay off Rediscover for the session.
 */
internal class HomeRediscoverEngine(
    private val scope: CoroutineScope,
    private val repository: YoinRepository,
    private val activeProfileId: () -> String?,
    private val nowMillis: () -> Long,
    private val rediscoverSongs: RediscoverSongSource,
    private val memoryTitle: suspend (AlbumMemoryCandidate) -> ResolvedMemoryTitle?,
    private val jbiMemoryTurn: () -> Long,
    private val jbiHiddenStore: JbiHiddenStore,
    private val matchesCurrentScope: (providerId: String?, profileId: String?) -> Boolean,
) {
    private val scopeSignals = mutableMapOf<String, MemorySignals>()
    private val playedRediscoverRawIds = mutableMapOf<String, MutableSet<String>>()
    private val playedRediscoverSongRawIds = mutableMapOf<String, MutableSet<String>>()

    private val signalStamps = mutableMapOf<String, Long>()
    private var signalTickCount = 0
    private var lastSignalTick: Pair<String, Long>? = null
    private val signalTickReplays = MutableStateFlow(0)

    fun signalsForScope(scopeKey: String): MemorySignals? = scopeSignals[scopeKey]

    fun recordScopeSignals(scopeKey: String, signals: MemorySignals) {
        scopeSignals[scopeKey] = signals
    }

    fun currentSignalTickCount(): Int = signalTickCount

    /** Records the published signal stamp for [scopeKey] and replays any newer tick missed during load. */
    fun onSignalsSettled(scopeKey: String, stamp: Long?, ticksBeforeLoad: Int) {
        if (stamp != null) signalStamps[scopeKey] = stamp else signalStamps.remove(scopeKey)
        replaySignalTickMissedByLoad(scopeKey, stamp, ticksBeforeLoad)
    }

    /** Replays any signal tick deferred by a load that failed before publishing its signals. */
    fun onLoadFailedBeforeSignals(scopeKey: String, ticksBeforeLoad: Int) {
        replaySignalTickMissedByLoad(scopeKey, signalStamps[scopeKey], ticksBeforeLoad)
    }

    private fun replaySignalTickMissedByLoad(scopeKey: String, publishedStamp: Long?, ticksBeforeLoad: Int) {
        if (signalTickCount == ticksBeforeLoad) return
        val (tickScopeKey, tickStamp) = lastSignalTick ?: return
        if (tickScopeKey == scopeKey && tickStamp != publishedStamp) signalTickReplays.update { it + 1 }
    }

    /**
     * Observes memory-table change stamps and JBI turn advances, rebuilding wide signal cards,
     * header pill, cover memory marks, and Rediscover in place without reshuffling plain cards.
     */
    @OptIn(FlowPreview::class)
    suspend fun observeMemorySignals(
        debounceMs: Long,
        jbiMemoryTurnFlow: StateFlow<Long>,
        currentContentForScope: (scopeKey: String) -> HomeUiState.Content?,
        activeLoadSignalsPending: () -> String?,
        repackGrid: (
            current: List<HomeWidgetCard>,
            memory: Pair<HomeWidgetCard, MediaId?>?,
            note: Pair<HomeWidgetCard, MediaId>?,
            extras: List<Pair<HomeWidgetCard, MediaId?>>,
        ) -> List<HomeWidgetCard>,
        onFreshSignals: (scopeKey: String) -> Unit,
        onContentUpdated: (
            scopeKey: String,
            providerId: String?,
            profileId: String?,
            content: HomeUiState.Content,
        ) -> Unit,
    ) {
        var builtTurn = jbiMemoryTurnFlow.value
        combine(
            repository.observeMemorySignalStamp().debounce(debounceMs),
            signalTickReplays,
            jbiMemoryTurnFlow,
        ) { stamp, _, _ -> stamp }
            .collectLatest { stamp ->
                val newTurn = jbiMemoryTurnFlow.value != builtTurn
                val providerId = repository.currentProviderId()
                val profileId = activeProfileId()
                val scopeKey = homeScopeKey(providerId, profileId)
                signalTickCount++
                lastSignalTick = scopeKey to stamp
                val currentContent = currentContentForScope(scopeKey) ?: return@collectLatest
                if (activeLoadSignalsPending() == scopeKey) return@collectLatest
                if (!newTurn && signalStamps[scopeKey] == stamp) return@collectLatest
                val shownMemoryAlbum = currentContent.widgetGrid
                    .firstOrNull { it.target is HomeWidgetTarget.MemoryFocus }
                    ?.let(::memoryCardAlbumId)
                    ?.takeUnless { newTurn }
                builtTurn = jbiMemoryTurnFlow.value
                val signals = loadMemorySignals(preferJbiRawAlbumId = shownMemoryAlbum?.rawId)
                val refreshedGrid = refreshWidgetGridSignalCards(currentContent.widgetGrid, signals, repackGrid)
                if (!matchesCurrentScope(providerId, profileId)) return@collectLatest
                val latest = currentContentForScope(scopeKey) ?: return@collectLatest
                val refreshedPill = signals?.pill ?: latest.memoryPill
                val nextGrid = if (latest.widgetGrid == currentContent.widgetGrid) refreshedGrid else latest.widgetGrid
                val refreshedRediscover = rediscoverFor(
                    signals = signals,
                    grid = nextGrid,
                    pill = refreshedPill,
                    recentlyAdded = latest.recentlyAdded(),
                    fallback = latest.rediscover,
                )
                val refreshedMarks = signals?.albumMarks ?: latest.albumMemoryMarks
                signals?.stamp?.let { built -> signalStamps[scopeKey] = built }
                signals?.let { built -> recordScopeSignals(scopeKey, built) }
                if (signals != null) onFreshSignals(scopeKey)
                if (
                    nextGrid == latest.widgetGrid &&
                    refreshedPill == latest.memoryPill &&
                    refreshedRediscover == latest.rediscover &&
                    refreshedMarks == latest.albumMemoryMarks
                ) {
                    return@collectLatest
                }
                val nextContent = latest.copy(
                    widgetGrid = nextGrid,
                    memoryPill = refreshedPill,
                    rediscover = refreshedRediscover,
                    albumMemoryMarks = refreshedMarks,
                )
                onContentUpdated(scopeKey, providerId, profileId, nextContent)
            }
    }

    /**
     * Watches live plays observed from subscription onward, recording played albums/songs and
     * pruning matching cards off the active Rediscover shelf immediately.
     */
    suspend fun observeRediscoverRemovals(
        currentContentForScope: (scopeKey: String) -> HomeUiState.Content?,
        onContentUpdated: (
            scopeKey: String,
            providerId: String?,
            profileId: String?,
            content: HomeUiState.Content,
        ) -> Unit,
    ) {
        val observedSince = nowMillis()
        repository.observeMostRecentPlay()
            .filterNotNull()
            .filter { play -> play.playedAt >= observedSince }
            .collect { play ->
                val (rawAlbumId, rawSongId) = recordPlay(play)
                val scopeKey = homeScopeKey(play.provider, play.profileId)
                val latest = currentContentForScope(scopeKey) ?: return@collect
                val remaining = prunePlayed(latest.rediscover, rawAlbumId, rawSongId) ?: return@collect
                onContentUpdated(scopeKey, play.provider, play.profileId, latest.copy(rediscover = remaining))
            }
    }

    private suspend fun refreshWidgetGridSignalCards(
        current: List<HomeWidgetCard>,
        signals: MemorySignals?,
        repackGrid: (
            current: List<HomeWidgetCard>,
            memory: Pair<HomeWidgetCard, MediaId?>?,
            note: Pair<HomeWidgetCard, MediaId>?,
            extras: List<Pair<HomeWidgetCard, MediaId?>>,
        ) -> List<HomeWidgetCard>,
    ): List<HomeWidgetCard> {
        val memory = if (signals != null) signals.memoryCard else current.memoryCard()
        val memoryExtras = if (signals != null) signals.extraMemoryCards else current.extraMemoryCards()
        val notes = loadNotedTrackCards().getOrNull()
        val note = if (notes != null) notes.primary else current.notedTrackCard()
        val noteExtras = notes?.extras ?: current.extraNoteCards()
        return repackGrid(current, memory, note, interleaveSignals(memoryExtras, noteExtras))
    }

    /**
     * Records a play observed during this session and returns the normalized `(rawAlbumId, rawSongId)`
     * pair so callers can prune matching cards from the currently displayed Rediscover shelf.
     */
    fun recordPlay(play: PlayHistory): Pair<String?, String?> {
        val scopeKey = homeScopeKey(play.provider, play.profileId)
        val rawAlbumId = play.albumId.takeIf(String::isNotBlank)
            ?.let { albumId -> MediaId.storedRawId(play.provider, albumId) }
        val rawSongId = play.songId.takeIf(String::isNotBlank)
            ?.let { songId -> MediaId.storedRawId(play.provider, songId) }
        rawAlbumId?.let { playedRediscoverRawIds.getOrPut(scopeKey) { mutableSetOf() } += it }
        rawSongId?.let { playedRediscoverSongRawIds.getOrPut(scopeKey) { mutableSetOf() } += it }
        return rawAlbumId to rawSongId
    }

    /**
     * Removes any item from [rediscover] matching [rawAlbumId] or [rawSongId]. Returns null when
     * no item is affected.
     */
    fun prunePlayed(
        rediscover: List<HomeRediscoverItem>,
        rawAlbumId: String?,
        rawSongId: String?,
    ): List<HomeRediscoverItem>? {
        val albums = setOfNotNull(rawAlbumId)
        val songs = setOfNotNull(rawSongId)
        if (rediscover.none { it.playedBy(albums, songs) }) return null
        return rediscover.filterNot { it.playedBy(albums, songs) }
    }

    /**
     * Loads the unified memory candidate pool, header pill, Jump Back In memory wide cards, and
     * eligible Rediscover songs for the active scope. Returns null when unscoped, failed, or when
     * the active scope moves mid-build.
     */
    suspend fun loadMemorySignals(preferJbiRawAlbumId: String? = null): MemorySignals? {
        val providerId = repository.currentProviderId() ?: return null
        val profileId = activeProfileId()?.takeIf { it.isNotBlank() } ?: return null
        val scopeKey = homeScopeKey(providerId, profileId)
        // Snapshot the stamp before reading candidates so concurrent writes trigger a subsequent tick.
        val stamp = runSuspendCatching { repository.observeMemorySignalStamp().firstOrNull() }.getOrNull()
        val pool = runSuspendCatching {
            repository.getAlbumMemoryCandidates(limit = MEMORY_CANDIDATE_LIMIT, includeIneligible = true)
        }.getOrElse { return null }
        val candidates = pool.memoryEligible(MEMORY_CANDIDATE_LIMIT)
        val noteCount = runSuspendCatching { repository.countNotes() }.getOrNull() ?: return null
        val songs = runSuspendCatching {
            rediscoverSongs.load(
                provider = providerId,
                profileId = profileId,
                playedBefore = nowMillis() - REDISCOVER_AWAY_MS,
                limit = REDISCOVER_SONG_QUERY_LIMIT,
            )
        }.getOrElse { scopeSignals[scopeKey]?.songs.orEmpty() }
        if (!matchesCurrentScope(providerId, profileId)) return null
        val pill = buildHomeMemoryPill(candidates, noteCount, scope = scopeKey)
            .withMemoryTitle(candidates)
        val hidden = jbiHiddenStore.hidden(scopeKey, nowMillis())
        val memoryPicks = pickJbiMemoryCandidates(
            candidates = candidates.filterNot { candidate ->
                val albumId = MediaId(candidate.provider, MediaId.storedRawId(candidate.provider, candidate.albumId))
                jbiAlbumHideKey(albumId.toString()) in hidden
            },
            avoidRawAlbumId = pill.latest?.albumId?.rawId,
            preferRawAlbumId = preferJbiRawAlbumId,
            count = 1 + JBI_EXTRA_MEMORY_CARDS,
            turn = jbiMemoryTurn(),
            recentlyPlayedBefore = nowMillis() - JBI_RECENT_PLAY_MS,
        ).map { candidate -> toMemoryCard(candidate) }
        return MemorySignals(
            pill = pill,
            memoryCard = memoryPicks.firstOrNull(),
            extraMemoryCards = memoryPicks.drop(1),
            pool = pool,
            songs = songs,
            stamp = stamp,
        )
    }

    /**
     * Loads the most recently touched song notes (one per track, excluding hidden Jump Back In
     * keys) enriched with local rating and recent play metadata.
     */
    suspend fun loadNotedTrackCards(): Result<NotedCards> {
        val notes = runSuspendCatching { repository.getRecentSongNotes(limit = JBI_NOTE_READ_LIMIT) }
            .getOrElse { return Result.failure(it) }
        val hidden = currentHiddenKeys()
        val picked = notes
            .distinctBy { note -> note.provider to note.trackId }
            .filterNot { note -> jbiSongHideKey(MediaId(note.provider, note.trackId)) in hidden }
            .take(1 + JBI_EXTRA_NOTE_CARDS)
        val cards = picked.map { note -> notedTrackCard(note) }
        return Result.success(NotedCards(primary = cards.firstOrNull(), extras = cards.drop(1)))
    }

    /**
     * Selects Rediscover shelf cards from [signals], deduplicating against the published [grid],
     * header [pill], [recentlyAdded], and items played this session. When [signals] is null,
     * preserves [fallback] minus newly played or recently added items.
     */
    fun rediscoverFor(
        signals: MemorySignals?,
        grid: List<HomeWidgetCard>,
        pill: HomeMemoryPill?,
        recentlyAdded: RecentlyAdded,
        fallback: List<HomeRediscoverItem>,
    ): List<HomeRediscoverItem> {
        val scopeKey = homeScopeKey(repository.currentProviderId(), activeProfileId())
        val playedAlbums = playedRediscoverRawIds[scopeKey].orEmpty()
        val playedSongs = playedRediscoverSongRawIds[scopeKey].orEmpty()
        val addedAlbums = recentlyAdded.albums.mapTo(HashSet()) { album -> album.id.rawId }
        val addedTracks = recentlyAdded.tracks.mapTo(HashSet()) { track -> track.id.rawId }
        if (signals == null) {
            return fallback.filterNot { item ->
                item.playedBy(playedAlbums, playedSongs) || item.shownIn(addedAlbums, addedTracks)
            }
        }
        val exclude = buildSet {
            grid.firstOrNull { it.target is HomeWidgetTarget.MemoryFocus }
                ?.let(::memoryCardAlbumId)
                ?.let { add(it.rawId) }
            pill?.latest?.albumId?.rawId?.let(::add)
            addAll(addedAlbums)
            addAll(playedAlbums)
        }
        val notedSong = grid.firstNotNullOfOrNull { card ->
            (card.target as? HomeWidgetTarget.PlaySong)?.song?.id?.rawId?.takeIf { card.expanded }
        }
        val now = nowMillis()
        val albums = selectRediscover(signals.pool, now, exclude, limit = Int.MAX_VALUE)
        val songs = selectRediscoverSongs(
            songs = signals.songs,
            nowMillis = now,
            excludeRawSongIds = playedSongs + addedTracks + listOfNotNull(notedSong),
            excludeRawAlbumIds = playedAlbums + addedAlbums,
        )
        val notes = selectRediscoverNotes(signals.pool, now, exclude)
        return mixRediscoverShelf(selectRediscoverShelf(albums, songs), notes).mapNotNull { entry ->
            when (entry) {
                is RediscoverPick -> toRediscoverItem(entry)
                is RediscoverSongPick -> toRediscoverSongItem(entry)
            }
        }
    }

    internal fun toRediscoverSongItem(pick: RediscoverSongPick): HomeRediscoverItem? {
        val song = pick.song
        if (song.songId.isBlank() || song.provider.isBlank()) return null
        val track = song.toTrack()
        val (coverArtUrl, coverKey) = resolveCardCover(
            resolveCoverUrl = { ref, size -> repository.resolveCoverUrl(ref, size = size) },
            ref = track.coverArt,
            subsonicFallback = track.albumId,
        )
        return HomeRediscoverItem(
            albumId = track.albumId ?: track.id,
            albumName = albumDisplayName(song.album, track.id.provider),
            artistName = song.artist.takeIf(String::isNotBlank),
            coverArtUrl = coverArtUrl,
            score = pick.score,
            scoreText = pick.score?.let(::rediscoverScoreText),
            scoreKind = if (pick.score == null) MemoryScoreKind.NONE else MemoryScoreKind.ALBUM_RATING,
            lastPlayedAt = pick.lastPlayedAt,
            firstPlayedAt = song.firstPlayedAt,
            playCount = song.playCount,
            noteCount = song.noteCount,
            song = track,
            noteSnippet = rediscoverNoteSnippet(song.latestNote),
            coverKey = coverKey,
        )
    }

    private suspend fun HomeMemoryPill.withMemoryTitle(candidates: List<AlbumMemoryCandidate>): HomeMemoryPill {
        suspend fun HomeMemoryPill.Latest.titled(): HomeMemoryPill.Latest {
            val candidate = candidates.firstOrNull { it.sessionId == sessionId } ?: return this
            val resolved = runSuspendCatching { memoryTitle(candidate) }.getOrNull()
                ?.takeIf { it.source != AlbumMemoryTitleSource.ALBUM }
                ?: return this
            return copy(memoryTitle = resolved.text)
        }
        return copy(latest = latest?.titled(), recall = recall.map { it.titled() })
    }

    private suspend fun toMemoryCard(candidate: AlbumMemoryCandidate): Pair<HomeWidgetCard, MediaId> {
        val rawAlbumId = MediaId.storedRawId(candidate.provider, candidate.albumId)
        val albumId = MediaId(candidate.provider, rawAlbumId)
        val hasReview = candidate.hasAlbumReview
        val resolvedTitle = runSuspendCatching { memoryTitle(candidate) }.getOrNull()
        val manualRating = candidate.albumRating?.takeIf { it > 0f }
        val rating = manualRating ?: candidate.averageSongRating
        val score = rating?.let(::formatMemoryScore)
        val notesOnly = rating == null && !hasReview && candidate.noteCount > 0
        val (basisDate, trackBasis) = memoryCardBasis(
            hasReview = hasReview,
            hasManualRating = manualRating != null,
            ratedTrackCount = candidate.ratedTrackCount,
            totalTracks = candidate.totalTracks,
            lastTouchedAt = candidate.lastPlayedAt ?: candidate.firstPlayedAt,
        )
        val basis = when {
            basisDate != null -> formatMemoryDate(basisDate)
            trackBasis -> "Based on ${candidate.ratedTrackCount}/${candidate.totalTracks} tracks"
            else -> null
        }
        val (subtitle, subtitleText) = homeCardSubtitle(candidate.artistName)
        val card = HomeWidgetCard(
            stableId = "$MEMORY_CARD_PREFIX${candidate.provider}:$rawAlbumId",
            entityType = MemoryEntityType.ALBUM,
            title = albumDisplayName(candidate.albumName, candidate.provider),
            subtitle = subtitle,
            subtitleText = subtitleText,
            coverArtUrl = candidate.coverArtUrl,
            coverKey = candidate.coverArtKey,
            ratingText = score,
            ratingUnavailable = false,
            ratingBasis = basis,
            ratingBasisText = when {
                trackBasis -> UiText.Res(
                    R.string.home_widget_basis_tracks,
                    listOf(candidate.ratedTrackCount, candidate.totalTracks),
                )
                notesOnly -> UiText.Plural(
                    R.plurals.home_rediscover_notes,
                    candidate.noteCount,
                    listOf(candidate.noteCount),
                )
                else -> null
            },
            ratingBasisDateMillis = basisDate.takeUnless { notesOnly },
            comment = resolvedTitle?.takeIf { it.source != AlbumMemoryTitleSource.ALBUM }?.text,
            commentIsHeadline = true,
            commentSerif = resolvedTitle?.isSerif ?: false,
            expanded = true,
            target = HomeWidgetTarget.MemoryFocus(candidate.sessionId, MediaId(candidate.provider, rawAlbumId)),
        )
        return card to albumId
    }

    private suspend fun notedTrackCard(note: SongNote): Pair<HomeWidgetCard, MediaId> {
        val trackId = MediaId(note.provider, note.trackId)
        val rating = runSuspendCatching { repository.getRating(trackId).first()?.rating }.getOrNull()
        val recentPlay = runSuspendCatching { repository.getMostRecentPlay(trackId) }.getOrNull()
        val coverRef = CoverRef.fromStorageKey(recentPlay?.coverArtId)
            ?: runSuspendCatching { repository.coverForTrack(trackId) }.getOrNull()
                .also { found -> if (found == null) warmTrackCover(trackId) }
        val song = Track(
            id = trackId,
            title = note.title,
            artist = note.artist.takeIf { it.isNotBlank() },
            artistId = null,
            album = recentPlay?.album?.takeIf { it.isNotBlank() },
            albumId = recentPlay?.albumId?.takeIf { it.isNotBlank() }
                ?.let { MediaId(note.provider, it) },
            coverArt = coverRef,
            durationSec = recentPlay?.durationMs?.takeIf { it > 0L }?.let { (it / 1000L).toInt() },
            trackNumber = null,
            year = null,
            genre = null,
            userRating = null,
        )
        val score = formatMemoryScore(rating)
        val (subtitle, subtitleText) = homeCardSubtitle(note.artist)
        val (coverArtUrl, coverKey) = resolveCardCover(
            resolveCoverUrl = { ref, size -> repository.resolveCoverUrl(ref, size = size) },
            ref = coverRef,
            subsonicFallback = trackId,
        )
        val card = HomeWidgetCard(
            stableId = "grid-note:${note.id}",
            entityType = MemoryEntityType.SONG,
            title = note.title,
            subtitle = subtitle,
            subtitleText = subtitleText,
            coverArtUrl = coverArtUrl,
            coverKey = coverKey,
            ratingText = score,
            ratingUnavailable = score == "N/A",
            ratingBasis = formatMemoryDate(note.updatedAt),
            ratingBasisDateMillis = note.updatedAt,
            comment = NoteMarkup.plainText(note.content),
            expanded = true,
            target = HomeWidgetTarget.PlaySong(song),
        )
        return card to trackId
    }

    private fun warmTrackCover(trackId: MediaId) {
        scope.launch {
            runSuspendCatching { repository.coverForTrack(trackId, allowNetwork = true) }
        }
    }

    private fun currentHiddenKeys(): Set<String> {
        val providerId = repository.currentProviderId() ?: return emptySet()
        val profileId = activeProfileId()?.takeIf { it.isNotBlank() } ?: return emptySet()
        return jbiHiddenStore.hidden(homeScopeKey(providerId, profileId), nowMillis())
    }
}

internal fun formatMemoryScore(rating: Float?): String =
    if (rating != null) String.format(Locale.US, "%.1f", rating) else "N/A"

internal fun formatMemoryDate(epochMillis: Long): String =
    Instant.ofEpochMilli(epochMillis)
        .atZone(ZoneId.systemDefault())
        .format(MemoryDateFormatter)

internal fun HomeRediscoverItem.playedBy(playedAlbums: Set<String>, playedSongs: Set<String>): Boolean {
    val track = song ?: return albumId.rawId in playedAlbums
    return track.id.rawId in playedSongs || track.albumId?.rawId?.let { it in playedAlbums } == true
}

internal fun HomeRediscoverItem.shownIn(albums: Set<String>, tracks: Set<String>): Boolean {
    val track = song ?: return albumId.rawId in albums
    return track.id.rawId in tracks || track.albumId?.rawId?.let { it in albums } == true
}

internal fun SongMemoryAggregate.toTrack(): Track = Track(
    id = MediaId(provider, MediaId.storedRawId(provider, songId)),
    title = title,
    artist = artist.takeIf(String::isNotBlank),
    artistId = null,
    album = album.takeIf(String::isNotBlank),
    albumId = albumId.takeIf(String::isNotBlank)?.let { MediaId(provider, MediaId.storedRawId(provider, it)) },
    coverArt = CoverRef.fromStorageKey(coverArtId),
    durationSec = durationMs.takeIf { it > 0L }?.let { (it / 1000L).toInt() },
    trackNumber = null,
    year = null,
    genre = null,
    userRating = null,
)

/** Converts an album [RediscoverPick] to a Home shelf card, or null if its id is blank. */
internal fun toRediscoverItem(pick: RediscoverPick): HomeRediscoverItem? {
    val candidate = pick.candidate
    val rawAlbumId = MediaId.storedRawId(candidate.provider, candidate.albumId)
    if (rawAlbumId.isBlank() || candidate.provider.isBlank()) return null
    return HomeRediscoverItem(
        albumId = MediaId(candidate.provider, rawAlbumId),
        albumName = albumDisplayName(candidate.albumName, candidate.provider),
        artistName = candidate.artistName?.takeIf { it.isNotBlank() },
        coverArtUrl = candidate.coverArtUrl,
        coverKey = candidate.coverArtKey,
        score = pick.score,
        scoreText = pick.score?.let(::rediscoverScoreText),
        scoreKind = when {
            pick.score == null -> MemoryScoreKind.NONE
            (candidate.albumRating ?: 0f) > 0f -> MemoryScoreKind.ALBUM_RATING
            else -> MemoryScoreKind.AVERAGE_TRACK_RATING
        },
        lastPlayedAt = pick.lastPlayedAt,
        firstPlayedAt = candidate.firstPlayedFromHistoryAt,
        playCount = candidate.playCountFromHistory,
        hasReview = candidate.hasAlbumReview,
        noteCount = candidate.noteCount,
        ratedTrackCount = candidate.ratedTrackCount,
        fromNotes = pick.fromNotes,
    )
}

/**
 * Determines whether a memory card displays a last-touched date (manual rating or review) or a
 * rated-tracks basis (auto-averaged score only).
 */
internal fun memoryCardBasis(
    hasReview: Boolean,
    hasManualRating: Boolean,
    ratedTrackCount: Int,
    totalTracks: Int,
    lastTouchedAt: Long?,
): Pair<Long?, Boolean> {
    val basisDate = if (hasReview || hasManualRating) lastTouchedAt else null
    val trackBasis = !hasReview && !hasManualRating && ratedTrackCount > 0 && totalTracks > 0
    return basisDate to trackBasis
}

/** Plain-text projection of a Rediscover song note without Markdown or raw mention markup. */
internal fun rediscoverNoteSnippet(note: String?): String? =
    note?.takeIf(String::isNotBlank)?.let(NoteMarkup::plainText)?.takeIf(String::isNotBlank)
