package com.gpo.yoin.ui.home

import com.gpo.yoin.data.memory.AlbumMemoryCandidate
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.ui.common.UiText
import com.gpo.yoin.ui.component.albumDisplayName
import com.gpo.yoin.ui.memories.MemoryEntityType
import com.gpo.yoin.util.runSuspendCatching
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

internal const val GRID_MAX_COMPACTS = 28
internal const val GRID_ALBUM_REQUEST_SIZE = 24
internal const val GRID_TRACK_REQUEST_SIZE = 16
internal const val GRID_POOL_ALBUMS = 14
internal const val GRID_POOL_TRACKS = 10
internal const val GRID_POOL_PLAYLISTS = 10
internal const val GRID_POOLS_TTL_MS = 6L * 60L * 60L * 1000L
internal const val JBI_RECENT_PLAY_MS = 2 * 60 * 60 * 1000L
internal const val JBI_EXTRA_MEMORY_CARDS = 2
internal const val JBI_EXTRA_NOTE_CARDS = 2

internal fun playlistScopeKey(profileId: String?, id: MediaId): String = "${profileId.orEmpty()}|$id"

/**
 * Resolves a card's cover URL together with the storage key persisted in disk snapshots.
 * Falls back to a Subsonic entity id when [ref] cannot be resolved.
 */
internal fun resolveCardCover(
    resolveCoverUrl: (CoverRef?, Int) -> String?,
    ref: CoverRef?,
    subsonicFallback: MediaId? = null,
): Pair<String?, String?> {
    val fallback = subsonicFallback
        ?.takeIf { id -> id.provider == MediaId.PROVIDER_SUBSONIC }
        ?.let { id -> CoverRef.SourceRelative(id.rawId) }
    resolveCoverUrl(ref, HOME_COVER_SIZE)?.let { url -> return url to CoverRef.toStorageKey(ref) }
    fallback?.let { cover ->
        resolveCoverUrl(cover, HOME_COVER_SIZE)?.let { url ->
            return url to CoverRef.toStorageKey(cover)
        }
    }
    return null to CoverRef.toStorageKey(ref ?: fallback)
}

internal fun homeCardSubtitle(artist: String?): Pair<String, UiText> {
    val name = artist?.takeIf { it.isNotBlank() }
    return if (name != null) name to UiText.Raw(name) else "" to UiText.Raw("")
}

/** Excludes the provider placeholder owner `"Playlist"` when building playlist subtitles. */
internal fun playlistSubtitle(owner: String?): Pair<String, UiText> {
    val name = owner?.takeIf { it.isNotBlank() && it != "Playlist" }
    return if (name != null) name to UiText.Raw(name) else "" to UiText.Raw("")
}

/**
 * Fetches, persists, and composes the Jump Back In widget grid from candidate pools, wide
 * memory/note signal cards, and per-account hidden-card state.
 */
internal class HomeWidgetGridBuilder(
    private val currentProviderId: () -> String?,
    private val currentCapabilities: () -> Set<Capability>,
    private val activeProfileId: () -> String?,
    private val resolveCoverUrl: (CoverRef?, Int) -> String?,
    private val loadRandomAlbums: suspend (size: Int) -> List<Album>,
    private val loadRandomSongs: suspend (size: Int) -> List<Track>,
    private val loadStarredTracks: suspend () -> List<Track>,
    private val persistPools: suspend (List<Album>, List<Track>, List<Playlist>) -> Unit,
    private val jbiHiddenStore: JbiHiddenStore,
    private val nowMillis: () -> Long,
    private val renamedPlaylistName: (profileId: String?, id: MediaId) -> String?,
    private val isPlaylistDeleted: (profileId: String?, id: MediaId) -> Boolean,
) {
    constructor(
        repository: YoinRepository,
        activeProfileId: () -> String?,
        jbiHiddenStore: JbiHiddenStore,
        nowMillis: () -> Long,
        renamedPlaylistName: (profileId: String?, id: MediaId) -> String?,
        isPlaylistDeleted: (profileId: String?, id: MediaId) -> Boolean,
    ) : this(
        currentProviderId = repository::currentProviderId,
        currentCapabilities = repository::currentCapabilities,
        activeProfileId = activeProfileId,
        resolveCoverUrl = { ref, size -> repository.resolveCoverUrl(ref, size = size) },
        loadRandomAlbums = { size -> repository.getAlbumList("random", size = size) },
        loadRandomSongs = { size -> repository.getRandomSongs(size = size) },
        loadStarredTracks = { repository.getStarred().tracks },
        persistPools = { albums, tracks, playlists ->
            repository.replaceHomeGridPools(albums = albums, tracks = tracks, playlists = playlists)
        },
        jbiHiddenStore = jbiHiddenStore,
        nowMillis = nowMillis,
        renamedPlaylistName = renamedPlaylistName,
        isPlaylistDeleted = isPlaylistDeleted,
    )

    /**
     * Fans out one network batch of recommendation pools, pre-shuffles them into display order,
     * and persists them for [GRID_POOLS_TTL_MS]. Returns null when any read fails and no read
     * produces items, preserving whatever persisted pools are already on screen.
     */
    suspend fun fetchAndPersistGridPools(
        playlistsRead: Deferred<Result<List<Playlist>>>,
    ): YoinRepository.HomeGridPoolSnapshot? = coroutineScope {
        val albumsDeferred = async { runSuspendCatching { loadRandomAlbums(GRID_ALBUM_REQUEST_SIZE) } }
        val tracksDeferred = async { runSuspendCatching { loadGridTracks() } }
        val albums = albumsDeferred.await()
        val tracks = tracksDeferred.await()
        val playlists = playlistsRead.await()
        val reads = listOf(albums, tracks, playlists)
        if (reads.any { it.isFailure } && reads.none { it.getOrNull().orEmpty().isNotEmpty() }) {
            return@coroutineScope null
        }
        val snapshot = YoinRepository.HomeGridPoolSnapshot(
            albums = albums.getOrDefault(emptyList())
                .distinctBy { album -> album.id }
                .shuffled()
                .take(GRID_POOL_ALBUMS),
            tracks = tracks.getOrDefault(emptyList())
                .distinctBy { track -> track.id }
                .take(GRID_POOL_TRACKS),
            playlists = playlists.getOrDefault(emptyList())
                .distinctBy { playlist -> playlist.id }
                .shuffled()
                .sortedBy { playlist -> playlist.coverArt == null }
                .take(GRID_POOL_PLAYLISTS),
            cachedAt = nowMillis(),
        )
        runSuspendCatching { persistPools(snapshot.albums, snapshot.tracks, snapshot.playlists) }
        snapshot
    }

    /**
     * Composes the deterministic Jump Back In card list from persisted [pools], primary wide
     * [memory] and [note] cards, and [extras] for wider layouts. Prioritizes items with artwork
     * while preserving pool order within each group and filtering hidden or deleted entries.
     */
    fun buildWidgetGrid(
        pools: YoinRepository.HomeGridPoolSnapshot?,
        memory: Pair<HomeWidgetCard, MediaId?>?,
        note: Pair<HomeWidgetCard, MediaId>?,
        extras: List<Pair<HomeWidgetCard, MediaId?>> = emptyList(),
    ): List<HomeWidgetCard> {
        val hidden = jbiHiddenKeys()
        val wideIds = buildSet {
            memory?.second?.let(::add)
            note?.second?.let(::add)
            extras.forEach { (_, id) -> id?.let(::add) }
        }
        val albumPool = pools?.albums.orEmpty()
            .filterNot { album -> album.id in wideIds }
            .map { album -> album.toWidgetCard() }
            .filterNot { card -> card.jbiHideKey() in hidden }
            .sortedBy { card -> card.coverArtUrl == null }
        val trackPool = pools?.tracks.orEmpty()
            .filterNot { track -> track.id in wideIds }
            .map { track -> track.toWidgetCard() }
            .filterNot { card -> card.jbiHideKey() in hidden }
            .sortedBy { card -> card.coverArtUrl == null }
        val playlistPool = pools?.playlists.orEmpty()
            .filterNot { playlist -> isPlaylistDeleted(activeProfileId(), playlist.id) }
            .map { playlist -> playlist.toWidgetCard() }
            .filterNot { card -> card.jbiHideKey() in hidden }
            .sortedBy { card -> card.coverArtUrl == null }

        val wideCards = (listOfNotNull(memory?.first, note?.first) + extras.map { it.first })
            .filterNot { card -> card.jbiHideKey() in hidden }
        val primary = interleaveCards(
            albumPool.take(3),
            trackPool.take(2),
            playlistPool.take(3),
        )
        val overflow = interleaveCards(
            albumPool.drop(3),
            trackPool.drop(2),
            playlistPool.drop(3),
        )
        return wideCards + (primary + overflow)
            .sortedBy { card -> card.coverArtUrl == null }
            .take(GRID_MAX_COMPACTS)
    }

    /**
     * Re-packs [current]'s existing compact cards behind refreshed [memory], [note], and [extras]
     * wide cards, deduplicating compacts covered by wide cards and omitting hidden entries.
     */
    fun repackWidgetGrid(
        current: List<HomeWidgetCard>,
        memory: Pair<HomeWidgetCard, MediaId?>?,
        note: Pair<HomeWidgetCard, MediaId>?,
        extras: List<Pair<HomeWidgetCard, MediaId?>> = emptyList(),
    ): List<HomeWidgetCard> {
        val hidden = jbiHiddenKeys()
        val wideCards = (listOfNotNull(memory?.first, note?.first) + extras.map { it.first })
            .filterNot { it.jbiHideKey() in hidden }
        if (wideCards.isEmpty() && current.none { it.expanded } && hidden.isEmpty()) return current
        val coveredIds = buildSet {
            memory?.second?.let { add(it.toString()) }
            note?.second?.let { add(it.toString()) }
            extras.forEach { (_, id) -> id?.let { add(it.toString()) } }
        }
        val compacts = current
            .filterNot { it.expanded }
            .filterNot { it.jbiHideKey() in hidden }
            .filterNot { card ->
                when (val target = card.target) {
                    is HomeWidgetTarget.AlbumDetail -> target.albumId in coveredIds
                    is HomeWidgetTarget.PlaySong -> target.song.id.toString() in coveredIds
                    else -> false
                }
            }
        return wideCards + compacts.take(GRID_MAX_COMPACTS)
    }

    /** Returns the active account's currently hidden Jump Back In keys, or empty when unscoped. */
    fun jbiHiddenKeys(): Set<String> {
        val providerId = currentProviderId() ?: return emptySet()
        val profileId = activeProfileId()?.takeIf { it.isNotBlank() } ?: return emptySet()
        return jbiHiddenStore.hidden(homeScopeKey(providerId, profileId), nowMillis())
    }

    /** Persists [card] as hidden in [scopeKey] for [span] and returns its hide key. */
    fun hideCard(scopeKey: String, card: HomeWidgetCard, span: JbiHideSpan): String {
        val key = card.jbiHideKey()
        jbiHiddenStore.hide(scopeKey, key, nowMillis() + span.millis)
        return key
    }

    internal fun Album.toWidgetCard(): HomeWidgetCard {
        val (subtitle, subtitleText) = homeCardSubtitle(artist)
        val (coverArtUrl, coverKey) = resolveCardCover(resolveCoverUrl, coverArt, subsonicFallback = id)
        return HomeWidgetCard(
            stableId = "grid-album:$id",
            entityType = MemoryEntityType.ALBUM,
            title = albumDisplayName(name, id.provider, releaseType),
            subtitle = subtitle,
            subtitleText = subtitleText,
            coverArtUrl = coverArtUrl,
            target = HomeWidgetTarget.AlbumDetail(id.toString()),
            coverKey = coverKey,
            version = version,
            explicit = isExplicit,
        )
    }

    internal fun Track.toWidgetCard(): HomeWidgetCard {
        val (subtitle, subtitleText) = homeCardSubtitle(artist)
        val (coverArtUrl, coverKey) = resolveCardCover(resolveCoverUrl, coverArt, subsonicFallback = albumId)
        return HomeWidgetCard(
            stableId = "grid-song:$id",
            entityType = MemoryEntityType.SONG,
            title = title.orEmpty(),
            subtitle = subtitle,
            subtitleText = subtitleText,
            coverArtUrl = coverArtUrl,
            target = HomeWidgetTarget.PlaySong(this),
            coverKey = coverKey,
            explicit = isExplicit,
        )
    }

    internal fun Playlist.toWidgetCard(): HomeWidgetCard {
        val (subtitle, subtitleText) = playlistSubtitle(owner)
        val (coverArtUrl, coverKey) = resolveCardCover(resolveCoverUrl, coverArt)
        return HomeWidgetCard(
            stableId = "grid-playlist:$id",
            entityType = MemoryEntityType.PLAYLIST,
            title = renamedPlaylistName(activeProfileId(), id) ?: name,
            subtitle = subtitle,
            subtitleText = subtitleText,
            coverArtUrl = coverArtUrl,
            target = HomeWidgetTarget.PlaylistDetail(id.toString()),
            coverKey = coverKey,
        )
    }

    private suspend fun loadGridTracks(): List<Track> =
        if (Capability.RANDOM_SONGS in currentCapabilities()) {
            loadRandomSongs(GRID_TRACK_REQUEST_SIZE)
        } else {
            loadStarredTracks().shuffled()
        }
}

/** Round-robins across [groups] so compact cards mix entity types evenly. */
internal fun interleaveCards(vararg groups: List<HomeWidgetCard>): List<HomeWidgetCard> {
    val iterators = groups.map { it.iterator() }
    val result = mutableListOf<HomeWidgetCard>()
    var appended = true
    while (appended) {
        appended = false
        for (iterator in iterators) {
            if (iterator.hasNext()) {
                result += iterator.next()
                appended = true
            }
        }
    }
    return result
}

/** Alternates extra wide signal cards in rank order: memory, note, memory, ... */
internal fun interleaveSignals(
    memories: List<Pair<HomeWidgetCard, MediaId?>>,
    notes: List<Pair<HomeWidgetCard, MediaId>>,
): List<Pair<HomeWidgetCard, MediaId?>> = buildList {
    for (i in 0 until maxOf(memories.size, notes.size)) {
        memories.getOrNull(i)?.let(::add)
        notes.getOrNull(i)?.let(::add)
    }
}

internal fun memoryCardAlbumId(card: HomeWidgetCard): MediaId? = memoryCardAlbum(card.stableId)

internal fun List<HomeWidgetCard>.memoryCard(): Pair<HomeWidgetCard, MediaId?>? =
    firstOrNull { it.target is HomeWidgetTarget.MemoryFocus }?.let { card -> card to memoryCardAlbumId(card) }

internal fun HomeUiState.Content.memoryCard(): Pair<HomeWidgetCard, MediaId?>? = widgetGrid.memoryCard()

internal fun List<HomeWidgetCard>.notedTrackCard(): Pair<HomeWidgetCard, MediaId>? = firstNotNullOfOrNull { card ->
    (card.target as? HomeWidgetTarget.PlaySong)?.song?.id?.takeIf { card.expanded }?.let { card to it }
}

internal fun HomeUiState.Content.notedTrackCard(): Pair<HomeWidgetCard, MediaId>? = widgetGrid.notedTrackCard()

internal fun List<HomeWidgetCard>.extraMemoryCards(): List<Pair<HomeWidgetCard, MediaId?>> =
    filter { it.target is HomeWidgetTarget.MemoryFocus }.drop(1).map { card -> card to memoryCardAlbumId(card) }

internal fun List<HomeWidgetCard>.extraNoteCards(): List<Pair<HomeWidgetCard, MediaId>> =
    mapNotNull { card ->
        (card.target as? HomeWidgetTarget.PlaySong)?.song?.id?.takeIf { card.expanded }?.let { card to it }
    }.drop(1)

internal fun List<HomeWidgetCard>.extraSignalCards(): List<Pair<HomeWidgetCard, MediaId?>> =
    interleaveSignals(extraMemoryCards(), extraNoteCards())

internal fun YoinRepository.HomeGridPoolSnapshot?.isNullOrEmpty(): Boolean =
    this == null || (albums.isEmpty() && tracks.isEmpty() && playlists.isEmpty())

/**
 * Selects up to [count] memory candidates for Jump Back In's wide slots using a deterministic
 * per-round shuffled deck indexed by [turn]. Avoids [avoidRawAlbumId] and albums played since
 * [recentlyPlayedBefore] when alternatives exist, while keeping [preferRawAlbumId] first during
 * live updates so editing a memory does not reshuffle the grid.
 */
internal fun pickJbiMemoryCandidates(
    candidates: List<AlbumMemoryCandidate>,
    avoidRawAlbumId: String?,
    preferRawAlbumId: String? = null,
    count: Int = 1,
    turn: Long = 0L,
    recentlyPlayedBefore: Long? = null,
): List<AlbumMemoryCandidate> {
    fun AlbumMemoryCandidate.rawAlbumId(): String = MediaId.storedRawId(provider, albumId)
    val all = candidates.distinctBy { it.rawAlbumId() }.sortedBy { it.rawAlbumId() }
    if (all.isEmpty() || count <= 0) return emptyList()
    val fresh = all.filterNot { candidate ->
        candidate.rawAlbumId() == avoidRawAlbumId ||
            (recentlyPlayedBefore != null && (candidate.lastPlayedAt ?: Long.MIN_VALUE) >= recentlyPlayedBefore)
    }
    val pool = fresh.ifEmpty { all.filterNot { it.rawAlbumId() == avoidRawAlbumId }.ifEmpty { all } }
    val deck = jbiDeck(pool, turn)
    val start = Math.floorMod(turn, pool.size.toLong()).toInt()
    val dealt = List(minOf(count, pool.size)) { i -> deck[(start + i) % deck.size] }
    val kept = preferRawAlbumId?.let { id -> all.firstOrNull { it.rawAlbumId() == id } } ?: return dealt
    return (listOf(kept) + dealt.filterNot { it.rawAlbumId() == preferRawAlbumId }).take(count)
}

/** Returns the primary memory candidate from [pickJbiMemoryCandidates]. */
internal fun pickJbiMemoryCandidate(
    candidates: List<AlbumMemoryCandidate>,
    avoidRawAlbumId: String?,
    preferRawAlbumId: String? = null,
    turn: Long = 0L,
    recentlyPlayedBefore: Long? = null,
): AlbumMemoryCandidate? =
    pickJbiMemoryCandidates(candidates, avoidRawAlbumId, preferRawAlbumId, 1, turn, recentlyPlayedBefore).firstOrNull()

/** Deterministically shuffles [pool] per deck round via seeded Fisher-Yates over album ids. */
private fun jbiDeck(pool: List<AlbumMemoryCandidate>, turn: Long): List<AlbumMemoryCandidate> {
    val round = Math.floorDiv(turn, pool.size.toLong())
    var seed = round * 6364136223846793005L + 1442695040888963407L
    pool.forEach { candidate -> candidate.albumId.forEach { c -> seed = seed * 31 + c.code } }
    val deck = pool.toMutableList()
    for (i in deck.lastIndex downTo 1) {
        seed = seed * 6364136223846793005L + 1442695040888963407L
        val j = Math.floorMod(seed ushr 33, (i + 1).toLong()).toInt()
        val tmp = deck[i]
        deck[i] = deck[j]
        deck[j] = tmp
    }
    return deck
}
