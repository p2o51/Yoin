package com.gpo.yoin.ui.library

import android.util.Log
import com.gpo.yoin.data.blend.BlendSummary
import com.gpo.yoin.data.model.Album
import com.gpo.yoin.data.model.Artist
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Playlist
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.repository.LibraryRecents
import com.gpo.yoin.data.repository.LibraryRecentsSource
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.data.source.ServiceFeatureCatalog
import com.gpo.yoin.ui.component.FastScrollSection
import com.gpo.yoin.util.runSuspendCatching
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Off-main-thread sorting, fast-scroll indexing, and Recents integration for Library views.
 *
 * All changes to cached lists, selected sorts, ignored articles, recents, or pins flow through
 * [listInputs], and [observeSortedLists] is the sole writer of sorted Artists, Albums, Playlists,
 * and All results. A newer input cancels any in-flight pass (`collectLatest`), while each view
 * reuses its previous [LibrarySortPass] entry whenever its own [LibraryViewSortKey] is unchanged.
 *
 * What is listed now is decided here alone: while an account's lists land for the first time, All and Albums keep
 * the rows they list in place ([LibraryHeldOrder]) until [listInFull] or [onLibraryShown].
 */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
internal class LibrarySortPipeline(
    private val scope: CoroutineScope,
    private val sortStore: LibrarySortStore,
    private val recentsSource: LibraryRecentsSource,
    private val openStore: LibraryOpenStore,
    private val pinStore: LibraryPinStore,
    private val clock: () -> Long,
    private val sortDispatcher: CoroutineDispatcher,
    private val nameOrder: () -> Comparator<String>,
    private val scrollIndex: () -> LibraryScrollIndex,
    private val currentProfileId: () -> String?,
    private val currentProfileIdFlow: Flow<String?>,
    private val activeProviderIdFlow: Flow<String?>,
    private val currentDataGeneration: () -> Long,
    private val onSorted: (SortedLibraryLists) -> Unit,
) {
    private val listInputs = MutableStateFlow(LibraryListInputs(day = localDay()))

    /** Signal emitted when Library becomes visible so Recents are re-read in one debounced pass. */
    private val libraryShows = MutableSharedFlow<Unit>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    private val _sortedLists = MutableStateFlow<SortedLibraryLists?>(null)
    val sortedLists: StateFlow<SortedLibraryLists?> = _sortedLists.asStateFlow()

    var lastSorted: SortedLibraryLists? = null
        private set

    fun start() {
        observePins()
        observeSortedLists()
        observeRecents()
    }

    fun updateLists(
        generation: Long,
        artists: List<Artist>?,
        albums: List<Album>?,
        playlists: List<Playlist>?,
        allSettled: Boolean,
        landing: LibraryLanding = LibraryLanding(),
    ) {
        listInputs.update {
            it.copy(
                generation = generation,
                artists = artists,
                albums = albums,
                playlists = playlists,
                allSettled = allSettled,
                landing = landing,
            )
        }
    }

    /** A moment the lists may move: what had landed under the rows on screen takes its place among them. */
    fun listInFull() {
        listInputs.update { it.copy(showing = it.showing + 1) }
    }

    /** The listener's Blends, in with the playlists; null while Labs' Blend is off. */
    fun updateBlends(blends: List<BlendSummary>?) {
        listInputs.update { it.copy(blends = blends) }
    }

    /**
     * Resolves the sort options each view offers on [providerId] and the active sort per view:
     * the profile's stored choice when still offered, otherwise the default (Recents).
     */
    fun sortSettings(
        providerId: String?,
        profileId: String?,
        held: Map<LibraryTab, LibrarySort> = emptyMap(),
    ): LibrarySortSettings {
        val features = ServiceFeatureCatalog.forProvider(providerId)
        val options = LibraryTab.entries
            .associateWith { view -> librarySortOptions(view, features) }
            .filterValues { it.isNotEmpty() }
        val sorts = options.mapValues { (view, offered) ->
            val chosen = profileId?.let { sortStore.sortFor(it, view) } ?: held[view]
            chosen?.takeIf { it in offered } ?: offered.first()
        }
        val articles = if (features.sortIgnoresArticles) LibraryIgnoredArticles else emptyList()
        return LibrarySortSettings(options = options, sorts = sorts, ignoredArticles = articles)
    }

    fun applySortSettings(settings: LibrarySortSettings, capabilities: Set<Capability>) {
        listInputs.update {
            it.copy(
                sorts = settings.sorts,
                ignoredArticles = settings.ignoredArticles,
                allHoldsPlaylists = Capability.PLAYLISTS_READ in capabilities,
            )
        }
    }

    /**
     * Persists and applies [sort] for [view] if it is offered and differs from the active sort.
     * [onBeforeApply] runs synchronously before the sort pass is enqueued so UI state has the choice
     * before its order lands.
     */
    fun selectSort(
        view: LibraryTab,
        sort: LibrarySort,
        currentSorts: Map<LibraryTab, LibrarySort>,
        sortOptions: Map<LibraryTab, List<LibrarySort>>,
        onBeforeApply: (Map<LibraryTab, LibrarySort>) -> Unit,
    ) {
        if (sort !in sortOptions[view].orEmpty() || currentSorts[view] == sort) return
        currentProfileId()?.let { profileId -> sortStore.setSort(profileId, view, sort) }
        val sorts = currentSorts + (view to sort)
        onBeforeApply(sorts)
        listInputs.update { it.copy(sorts = sorts) }
    }

    /** Lists in full, refreshes the calendar-day cut for Recents sections and schedules a debounced Recents read. */
    fun onLibraryShown() {
        listInputs.update { it.copy(day = localDay(), showing = it.showing + 1) }
        libraryShows.tryEmit(Unit)
    }

    /**
     * Records an item opened from Library so Recents promotes it under the ID Library lists it by.
     * Search results outside [LibrarySearchScope.CurrentLibrary] are ignored.
     */
    fun recordOpened(
        kind: LibraryOpenKind,
        id: String,
        fromSearch: Boolean,
        searchScope: LibrarySearchScope?,
    ) {
        if (fromSearch && searchScope != LibrarySearchScope.CurrentLibrary) return
        val mediaId = MediaId.parseOrNull(id) ?: return
        val profileId = currentProfileId() ?: return
        val at = clock()
        scope.launch {
            runSuspendCatching {
                openStore.recordOpened(profileId, mediaId.provider, kind, mediaId.rawId, at)
            }
        }
    }

    /** Records a Blend opened, for the account in use: it has no provider id of its own to file it under. */
    fun recordBlendOpened(blendId: String) {
        val profileId = currentProfileId() ?: return
        val at = clock()
        scope.launch {
            runSuspendCatching {
                val provider = activeProviderIdFlow.first() ?: return@launch
                openStore.recordOpened(profileId, provider, LibraryOpenKind.Blend, blendId, at)
            }
        }
    }

    fun lastSortedFor(generation: Long): SortedLibraryLists? =
        lastSorted?.takeIf { it.generation == generation }

    suspend fun sortSongsByTitle(songs: List<Track>, ignoredArticles: List<String>): List<Track> =
        withContext(sortDispatcher) { librarySongsByTitle(songs, nameOrder(), ignoredArticles) }

    private fun observeSortedLists() {
        scope.launch {
            var previous: LibrarySortPass? = null
            var prepared = false
            listInputs.collectLatest { inputs ->
                // Another account's visits and pins would order these lists only to shuffle them a moment later.
                if (!inputs.orderedFor(currentProfileId())) delay(ORDER_WAIT_MS)
                val last = previous
                val pass = withContext(sortDispatcher) { sortLists(inputs, last) }
                previous = pass
                if (inputs.generation != currentDataGeneration()) return@collectLatest
                lastSorted = pass.lists
                _sortedLists.value = pass.lists
                onSorted(pass.lists)
                // Once there is a list to sort: the first A–Z then only sorts.
                if (!prepared && (inputs.artists != null || inputs.albums != null || inputs.playlists != null)) {
                    prepared = true
                    scope.launch(sortDispatcher) {
                        runSuspendCatching { scrollIndex().prepare() }
                            .onFailure { Log.w(TAG, "The alphabet couldn't be made ready", it) }
                    }
                }
            }
        }
    }

    /** The account's pins, live: a pin or an unpin moves its item at once, whatever the order. */
    private fun observePins() {
        scope.launch {
            currentProfileIdFlow
                .distinctUntilChanged()
                .flatMapLatest { profileId -> pinStore.observe(profileId).map { profileId to it } }
                .collect { (profileId, pins) -> listInputs.update { it.copy(pins = pins, pinsOf = profileId) } }
        }
    }

    /**
     * Reads Yoin's visit/play recents merged with Library open records once per profile activation
     * and again only when Library comes back into view (debounced). Between appearances no query
     * runs so visible lists never re-sort unexpectedly.
     */
    private fun observeRecents() {
        scope.launch {
            combine(currentProfileIdFlow, activeProviderIdFlow) { profileId, providerId ->
                profileId to providerId
            }
                .distinctUntilChanged()
                .flatMapLatest { (profileId, providerId) ->
                    if (profileId.isNullOrBlank() || providerId == null) {
                        flowOf<Pair<String?, LibraryRecents?>>(profileId to LibraryRecents.None)
                    } else {
                        libraryShows
                            .debounce(RECENTS_SHOW_DEBOUNCE_MS)
                            .onStart { emit(Unit) }
                            .transformLatest {
                                val recents = runSuspendCatching {
                                    recentsSource.observe(profileId, providerId).first()
                                        .latestWith(openStore.observe(profileId, providerId).first())
                                }.getOrElse { error ->
                                    Log.w(TAG, "Library recents couldn't be read", error)
                                    null
                                }
                                emit(profileId to recents)
                            }
                    }
                }
                .distinctUntilChanged()
                .collect { (profileId, recents) ->
                    listInputs.update {
                        // Read again for the same account: Library was just shown ([onLibraryShown]).
                        val showing = if (it.recentsOf == profileId) it.showing + 1 else it.showing
                        it.copy(recents = recents ?: it.recents, recentsOf = profileId, showing = showing)
                    }
                }
        }
    }

    /**
     * Sorts and indexes each view only when its [LibraryViewSortKey] changed. Recents and day
     * only participate in keys for views sorted by [LibrarySort.Recents], so other orders reuse
     * their cached [LibrarySortPass] entries untouched.
     */
    internal fun sortLists(inputs: LibraryListInputs, previous: LibrarySortPass? = null): LibrarySortPass {
        val sorter by lazy { LibrarySorter(nameOrder(), inputs.recents, inputs.ignoredArticles) }
        val indexer by lazy { LibraryScrollIndexer(scrollIndex(), inputs.ignoredArticles, inputs.recents, clock()) }
        fun sortOf(view: LibraryTab) = inputs.sorts[view] ?: LibrarySort.Recents
        val artistPins = inputs.pins.ofKind("artist:")
        val albumPins = inputs.pins.ofKind("album:")
        val playlistPins = inputs.pins.ofKind("playlist:", LibraryPinKey.BLEND_PREFIX)
        val blendPins = inputs.pins.ofKind(LibraryPinKey.BLEND_PREFIX)
        fun keyOf(view: LibraryTab, pins: LibraryPins, vararg made: Any?): LibraryViewSortKey {
            val sort = sortOf(view)
            val byRecents = sort == LibrarySort.Recents
            return LibraryViewSortKey(
                made = made.toList(),
                sort = sort,
                pins = pins,
                ignoredArticles = inputs.ignoredArticles,
                recents = inputs.recents.takeIf { byRecents },
                day = inputs.day.takeIf { byRecents },
            )
        }
        fun <T> view(
            key: LibraryViewSortKey,
            last: LibrarySortedView<T>?,
            sort: () -> LibraryIndex.Sorted<T>?,
        ): LibrarySortedView<T> = last?.takeIf { it.key == key } ?: LibrarySortedView(key, sort())

        /** [view] for a view whose rows keep their places while it is [landing]. */
        fun <T> heldView(
            key: LibraryViewSortKey,
            last: LibrarySortedView<T>?,
            landing: Boolean,
            itemKey: (T) -> String,
            sort: () -> List<T>?,
            index: (List<T>) -> LibraryIndex.Sorted<T>,
        ): LibrarySortedView<T> {
            val turn = LibraryHeldOrder.Turn(inputs.landing.load, inputs.showing, key.sort)
            val before = last?.held
            val stands = if (before == null) !landing else before.turn == turn && before.landing == landing
            if (last != null && last.key == key && stands) return last
            val list = sort() ?: return LibrarySortedView(key, null)
            val byKey = list.associateByTo(LinkedHashMap(), itemKey)
            val held = LibraryHeldOrder.next(byKey.keys.toList(), turn, landing, inputs.landing.made, key.pins, before)
            val sorted = if (held == null || held.inFull) {
                key.pins.pinnedFirst(list, itemKey) { rest -> indexedOrPlain(rest, index) }
            } else {
                // In two parts, no section would say where its rows are: the handle alone.
                LibraryPins(key.pins.keys - held.latePins)
                    .pinnedFirst(held.keys.map(byKey::getValue), itemKey) { rest -> LibraryIndex.Sorted(rest, emptyList()) }
            }
            return LibrarySortedView(key, sorted, held)
        }

        val artists = view(keyOf(LibraryTab.Artists, artistPins, inputs.artists), previous?.artists) {
            val sort = sortOf(LibraryTab.Artists)
            inputs.artists?.let { list ->
                artistPins.pinnedFirst(sorter.artists(list, sort), { LibraryItem.ArtistItem(it).key }) { rest ->
                    indexedOrPlain(rest) { indexer.artists(it, sort) }
                }
            }
        }
        val albumsSort = sortOf(LibraryTab.Albums)
        val albums = heldView(
            key = keyOf(LibraryTab.Albums, albumPins, inputs.albums),
            last = previous?.albums,
            landing = inputs.landing.albums,
            itemKey = { LibraryItem.AlbumItem(it).key },
            sort = { inputs.albums?.let { sorter.albums(it, albumsSort) } },
            index = { indexer.albums(it, albumsSort) },
        )
        // The name the listener's playlists carry, for Blends to stand with them by creator.
        val owner = inputs.playlists?.firstOrNull { it.ownedByMe == true }?.owner
        val blendItems = inputs.blends?.map { LibraryItem.BlendItem(it, owner) }
        val playlists = view(keyOf(LibraryTab.Playlists, playlistPins, inputs.playlists, blendItems), previous?.playlists) {
            val sort = sortOf(LibraryTab.Playlists)
            inputs.playlists?.let { list ->
                val sorted = sorter.playlistItems(list, blendItems.orEmpty(), sort)
                playlistPins.pinnedFirst(sorted, LibraryItem::key) { rest ->
                    indexedOrPlain(rest) { indexer.playlistItems(it, sort) }
                }
            }
        }
        val blends = view(keyOf(LibraryTab.Blends, blendPins, blendItems), previous?.blends) {
            val sort = sortOf(LibraryTab.Blends)
            blendItems?.let { list ->
                blendPins.pinnedFirst(sorter.blends(list, sort), LibraryItem::key) { rest ->
                    indexedOrPlain(rest) { indexer.playlistItems(it, sort) }
                }
            }
        }
        val allPlaylists = inputs.playlists.takeIf { inputs.allHoldsPlaylists }
        val allSort = sortOf(LibraryTab.All)
        val allMade = arrayOf(
            inputs.artists, inputs.albums, allPlaylists, blendItems, inputs.allSettled, inputs.landing.allWaits,
        )
        val all = heldView(
            key = keyOf(LibraryTab.All, inputs.pins, *allMade),
            last = previous?.all,
            landing = inputs.landing.lists || inputs.landing.albums,
            itemKey = LibraryItem::key,
            sort = { allOf(sorter, inputs, blendItems.orEmpty(), allSort) },
            index = { indexer.all(it, allSort, albums = inputs.albums.orEmpty()) },
        )
        val sections = buildMap {
            artists.sorted?.let { put(LibraryTab.Artists, it.sections) }
            albums.sorted?.let { put(LibraryTab.Albums, it.sections) }
            all.sorted?.let { put(LibraryTab.All, it.sections) }
        }
        return LibrarySortPass(
            artists = artists,
            albums = albums,
            playlists = playlists,
            blends = blends,
            all = all,
            lists = SortedLibraryLists(
                generation = inputs.generation,
                artists = artists.sorted?.items,
                albums = albums.sorted?.items,
                playlists = playlists.sorted?.items?.mapNotNull { (it as? LibraryItem.PlaylistItem)?.playlist },
                playlistItems = playlists.sorted?.items,
                blends = blends.sorted?.items?.mapNotNull { (it as? LibraryItem.BlendItem)?.blend },
                all = all.sorted?.items,
                sections = sections,
                playlistsMixed = inputs.playlists?.hasMixedOwnership() == true,
                pins = inputs.pins,
            ),
        )
    }

    /**
     * Runs [index] over [sorted], falling back to the plain sorted list with no sections when
     * ICU indexing is unavailable or fails.
     */
    private fun <T> indexedOrPlain(
        sorted: List<T>,
        index: (List<T>) -> LibraryIndex.Sorted<T>,
    ): LibraryIndex.Sorted<T> = try {
        index(sorted)
    } catch (e: RuntimeException) {
        if (e is CancellationException) throw e
        Log.w(TAG, "Library fast-scroller index failed; showing the sorted list without sections", e)
        LibraryIndex.Sorted(sorted, emptyList())
    }

    /**
     * Builds the All view from whichever lists have loaded (never songs). Returns `null` while nothing
     * has loaded or All still waits for the rest ([LibraryLanding.allWaits]), and an empty list only
     * once all participating lists have settled. [blends],
     * read from this device in no time, wait for the first of the others instead of standing alone.
     */
    private fun allOf(
        sorter: LibrarySorter,
        inputs: LibraryListInputs,
        blends: List<LibraryItem.BlendItem>,
        sort: LibrarySort,
    ): List<LibraryItem>? {
        val playlists = if (inputs.allHoldsPlaylists) inputs.playlists.orEmpty() else emptyList()
        val loaded = listOf(inputs.artists.orEmpty(), inputs.albums.orEmpty(), playlists).any { it.isNotEmpty() }
        if (!inputs.allSettled && (!loaded || inputs.landing.allWaits)) return null
        return sorter.all(
            artists = inputs.artists.orEmpty(),
            albums = inputs.albums.orEmpty(),
            playlists = playlists,
            sort = sort,
            blends = blends,
        )
    }

    private fun localDay(): Long =
        Instant.ofEpochMilli(clock()).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()

    companion object {
        private const val TAG = "LibrarySortPipeline"

        /** Coalesces rapid back-to-back visibility signals (composition + resume) into one read. */
        internal const val RECENTS_SHOW_DEBOUNCE_MS = 150L

        /** How long lists wait at most for their own account's visits and pins before they are sorted without. */
        private const val ORDER_WAIT_MS = 300L
    }
}

/** Snapshot of inputs consumed by [LibrarySortPipeline.sortLists]. */
internal data class LibraryListInputs(
    val generation: Long = 0L,
    val artists: List<Artist>? = null,
    val albums: List<Album>? = null,
    val playlists: List<Playlist>? = null,
    val blends: List<BlendSummary>? = null,
    val allSettled: Boolean = false,
    val landing: LibraryLanding = LibraryLanding(),
    /** Counts the moments the lists may move ([LibrarySortPipeline.listInFull]). */
    val showing: Int = 0,
    val allHoldsPlaylists: Boolean = false,
    val sorts: Map<LibraryTab, LibrarySort> = emptyMap(),
    val recents: LibraryRecents = LibraryRecents.None,
    val pins: LibraryPins = LibraryPins.None,
    val ignoredArticles: List<String> = emptyList(),
    /** Local epoch day when Library last became visible, used to cut Recents sections. */
    val day: Long = 0L,
    /** Whose [recents] and [pins] these are. */
    val recentsOf: String? = null,
    val pinsOf: String? = null,
) {
    /** Whether what is listed, if anything is, can be put in the order it will keep. */
    fun orderedFor(profileId: String?): Boolean =
        (artists == null && albums == null && playlists == null) || (recentsOf == profileId && pinsOf == profileId)
}

/** Memoization key for a single view in [LibrarySortPipeline.sortLists]. */
internal data class LibraryViewSortKey(
    val made: List<Any?>,
    val sort: LibrarySort,
    val pins: LibraryPins,
    val ignoredArticles: List<String>,
    val recents: LibraryRecents?,
    val day: Long?,
)

/** One sorted and indexed view paired with the [LibraryViewSortKey] that produced it, and the order [held] on screen. */
internal class LibrarySortedView<T>(
    val key: LibraryViewSortKey,
    val sorted: LibraryIndex.Sorted<T>?,
    val held: LibraryHeldOrder? = null,
)

/** Result of one sort pass: per-view memoized outputs and the flat [SortedLibraryLists] payload. */
internal class LibrarySortPass(
    val artists: LibrarySortedView<Artist>,
    val albums: LibrarySortedView<Album>,
    val playlists: LibrarySortedView<LibraryItem>,
    val blends: LibrarySortedView<LibraryItem>,
    val all: LibrarySortedView<LibraryItem>,
    val lists: SortedLibraryLists,
)

internal class SortedLibraryLists(
    val generation: Long,
    val artists: List<Artist>?,
    val albums: List<Album>?,
    val playlists: List<Playlist>?,
    /** [playlists] with the listener's Blends among them. */
    val playlistItems: List<LibraryItem>?,
    val blends: List<BlendSummary>?,
    val all: List<LibraryItem>?,
    /** Fast-scroller sections for Artists, Albums, and All in sorted order. */
    val sections: Map<LibraryTab, List<FastScrollSection>>,
    /** True when Playlists contains both user-owned and third-party playlists. */
    val playlistsMixed: Boolean,
    /** What the lists were pinned by: the marks and the order land together. */
    val pins: LibraryPins = LibraryPins.None,
)

internal class LibrarySortSettings(
    val options: Map<LibraryTab, List<LibrarySort>>,
    val sorts: Map<LibraryTab, LibrarySort>,
    val ignoredArticles: List<String>,
)
