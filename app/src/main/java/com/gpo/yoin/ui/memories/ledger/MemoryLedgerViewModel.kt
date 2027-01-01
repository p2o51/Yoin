package com.gpo.yoin.ui.memories.ledger

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.gpo.yoin.AppContainer
import com.gpo.yoin.data.local.MemoryLedgerDao
import com.gpo.yoin.data.memory.LedgerAlbumLookup
import com.gpo.yoin.data.memory.MemoryGrid
import com.gpo.yoin.data.memory.MemoryLedgerRows
import com.gpo.yoin.data.memory.MemoryLedgerStats
import com.gpo.yoin.data.memory.buildMemoryGrid
import com.gpo.yoin.data.memory.linkedLedgerKeys
import com.gpo.yoin.data.memory.memoryLedgerStats
import com.gpo.yoin.data.memory.readMemoryLedger
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.CoverRef
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.profile.AccountCovers
import com.gpo.yoin.data.profile.ProfileManager
import com.gpo.yoin.data.profile.ProviderKind
import com.gpo.yoin.data.profile.accountCovers
import com.gpo.yoin.data.repository.YoinRepository
import com.gpo.yoin.shared.memory.MemoryLedgerAlbum
import com.gpo.yoin.shared.memory.MemoryLedgerEntry
import com.gpo.yoin.shared.memory.MemoryLedgerKind
import com.gpo.yoin.ui.memories.otherProfileCoverUrl
import com.gpo.yoin.ui.settings.ProfileCard
import com.gpo.yoin.ui.settings.profileCardsFlow
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.WeekFields
import java.util.Locale

/** An account the ledger has memories from: what its filter chip and an entry's "from" line show. */
@Immutable
data class LedgerProfile(
    val id: String,
    val name: String,
    val shape: Int,
    val kind: ProviderKind,
    val isActive: Boolean,
)

/** Everything Home's Memories grid and the All Memories page show. */
@Immutable
data class MemoryLedgerState(
    /** Every account's, newest first; an original whose copy in another account stands for it isn't in it. */
    val entries: List<MemoryLedgerEntry>,
    val stats: MemoryLedgerStats,
    val grid: MemoryGrid,
    /** Album key ([MemoryLedgerAlbum.key]) → its cover URL, for the albums that have one. */
    val coverUrls: Map<String, String>,
    /** The accounts with any memory, the one in use first. */
    val profiles: List<LedgerProfile>,
    val activeProfileId: String?,
    val today: LocalDate,
    val zone: ZoneId,
    /**
     * All Memories' cards only (empty for Home): album key → its songs' ids in album order, for the albums whose
     * detail is cached (a card's coverage and groove rings), and → Yoin's own title for an album, where it has one.
     */
    val albumTracks: Map<String, List<String>> = emptyMap(),
    val yoinTitles: Map<String, String> = emptyMap(),
    /** All of the account in use's own, copied ones too: for what shows that account alone. */
    val ownEntries: List<MemoryLedgerEntry> = entries.filter { it.profileId == activeProfileId },
) {
    val isEmpty: Boolean get() = entries.isEmpty()

    fun profile(id: String): LedgerProfile? = profiles.firstOrNull { it.id == id }
}

/**
 * The memory ledger, kept fresh: every write to a note, review, score or title reloads it (Room re-runs
 * [MemoryLedgerDao.changes]), as does an account coming or going. Reads are local; nothing here writes.
 */
class MemoryLedgerViewModel internal constructor(
    private val dao: MemoryLedgerDao,
    private val profiles: ProfileManager,
    profileCards: Flow<List<ProfileCard>>,
    private val repository: YoinRepository,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    private val today: () -> LocalDate = { LocalDate.now(zone()) },
    // Returns once the album link enricher is between passes: it asks a streaming service the same songs.
    serviceFree: suspend () -> Unit = {},
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    /** The size covers are read at: Home's thumbnails, or All Memories' cards (their covers run edge to edge). */
    private val coverSize: Int = CoverSize,
    /** All Memories' cards: Yoin's own title for an album of the account in use (null: none, or not asked). */
    private val yoinTitle: (suspend (MemoryLedgerAlbum) -> String?)? = null,
) : ViewModel() {

    private val tracks = LedgerTrackResolver(profiles, serviceFree = serviceFree)

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<MemoryLedgerState?> = combine(dao.changes().distinctUntilChanged(), profileCards) { _, cards ->
        cards
    }
        .transformLatest { cards ->
            // What's on the device first; then, for songs nothing here names the album of, their services.
            var shown = load(cards)
            emit(shown)
            val providers = cards.associate { it.id to it.provider.key }
            // A pass asks a streaming service for a few songs only: passes go on while they bring answers
            // (each answered song leaves the pending ones, so this ends), and what a pass named shows at once.
            while (true) {
                val pass = tracks.resolve(tracks.pending(shown.entries, providers))
                if (pass.found) {
                    shown = load(cards)
                    emit(shown)
                }
                if (pass.answered == 0) break
            }
        }
        .flowOn(ioDispatcher)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private suspend fun load(cards: List<ProfileCard>): MemoryLedgerState {
        val rows = MemoryLedgerRows(
            albumNotes = dao.albumNotes(),
            songNotes = dao.songNotes(),
            albumRatings = dao.albumRatings(),
            trackRatings = dao.trackRatings(),
            titles = dao.titles(),
            albumFacts = dao.albumFacts(),
        )
        // Each album's cached detail, read once a pass: names, covers and a scored song's title.
        val cached = HashMap<String, Album?>()
        suspend fun cachedAlbum(profileId: String, provider: String, albumId: String): Album? {
            val key = "$profileId|$provider|$albumId"
            if (key !in cached) cached[key] = repository.getCachedAlbumFor(profileId, MediaId(provider, albumId))
            return cached[key]
        }
        // Only accounts that still exist: a removed account's rows aren't anyone's memories now.
        val read = readMemoryLedger(
            rows = rows,
            profileIds = cards.mapTo(HashSet()) { it.id },
            trackTitle = { album, songId ->
                cachedAlbum(album.profileId, album.provider, album.albumId)
                    ?.tracks
                    ?.firstOrNull { it.id.rawId == songId }
                    ?.title
            },
            lookup = LedgerAlbumLookup { profileId, provider, albumId ->
                cachedAlbum(profileId, provider, albumId)?.let { album ->
                    MemoryLedgerAlbum(
                        profileId = profileId,
                        provider = provider,
                        albumId = albumId,
                        name = album.name,
                        artist = album.artist.orEmpty(),
                        coverKey = CoverRef.toStorageKey(album.coverArt),
                    )
                }
            },
            knownTrack = tracks::known,
        )
        val entries = read.together
        val activeId = cards.firstOrNull { it.isActive }?.id
        val ownEntries = read.all.filter { it.profileId == activeId }
        val withMemories = entries.mapTo(HashSet()) { it.profileId }
        val ledgerProfiles = cards
            .filter { it.id in withMemories }
            .sortedByDescending { it.isActive }
            .map { card -> LedgerProfile(card.id, card.title, card.avatarShape, card.provider, card.isActive) }
        val zone = zone()
        val today = today()
        val albums = entries.mapNotNull { it.album }.distinctBy { it.key }
        val titled = entries.filter { it.kind == MemoryLedgerKind.Title }.mapNotNullTo(HashSet()) { it.album?.key }
        return MemoryLedgerState(
            entries = entries,
            stats = linkedLedgerKeys(dao.albumLinks()).let { linked ->
                memoryLedgerStats(entries) { album -> linked[album.key] ?: album.key }
            },
            grid = buildMemoryGrid(
                entries = entries,
                today = today,
                zone = zone,
                firstDayOfWeek = WeekFields.of(Locale.getDefault()).firstDayOfWeek,
            ),
            coverUrls = coverUrls(entries + ownEntries, cards),
            profiles = ledgerProfiles,
            activeProfileId = activeId,
            today = today,
            zone = zone,
            albumTracks = if (yoinTitle == null) {
                emptyMap()
            } else {
                albums.mapNotNull { album ->
                    cachedAlbum(album.profileId, album.provider, album.albumId)?.tracks
                        ?.takeIf { it.isNotEmpty() }
                        ?.let { tracks -> album.key to tracks.map { it.id.rawId } }
                }.toMap()
            },
            // Yoin's titles follow the account in use (as the Memories deck's do); a title of the listener's wins
            yoinTitles = yoinTitle?.let { titleOf ->
                albums.filter { it.profileId == activeId && it.key !in titled }
                    .mapNotNull { album -> titleOf(album)?.let { album.key to it } }
                    .toMap()
            }.orEmpty(),
            ownEntries = ownEntries,
        )
    }

    // A URL key is the cover itself; a cover id needs its own account's server (read once a pass).
    private suspend fun coverUrls(entries: List<MemoryLedgerEntry>, cards: List<ProfileCard>): Map<String, String> {
        val withServers = cards.filter { it.provider == ProviderKind.SUBSONIC || it.provider == ProviderKind.PLEX }
            .mapTo(HashSet()) { it.id }
        val servers = HashMap<String, AccountCovers?>()
        val out = HashMap<String, String>()
        entries.mapNotNull { it.album }.distinctBy { it.key }.forEach { album ->
            val ref = CoverRef.fromStorageKey(album.coverKey) ?: return@forEach
            val server = if (ref is CoverRef.SourceRelative && album.profileId in withServers) {
                servers.getOrPut(album.profileId) { profiles.accountCovers(album.profileId) }
            } else {
                null
            }
            otherProfileCoverUrl(ref, coverSize, server)?.let { out[album.key] = it }
        }
        return out
    }

    /** [cards]: for All Memories' cards (large covers, track lists, Yoin's titles); else Home's grid. */
    class Factory(private val container: AppContainer, private val cards: Boolean = false) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = MemoryLedgerViewModel(
            dao = container.database.memoryLedgerDao(),
            profiles = container.profileManager,
            profileCards = profileCardsFlow(container),
            repository = container.repository,
            serviceFree = { container.trackAlbumLinkEnricher.awaitIdle() },
            coverSize = if (cards) CardCoverSize else CoverSize,
            yoinTitle = if (cards) {
                { album ->
                    container.albumMemoryTitleResolver.resolve(MediaId(album.provider, album.albumId)).generatedText
                }
            } else {
                null
            },
        ) as T
    }

    private companion object {
        /** The size covers are read at for their colours and the page's thumbnails. */
        const val CoverSize = 200

        /** All Memories' cards: a cover edge to edge on a tablet's card. */
        const val CardCoverSize = 800
    }
}
