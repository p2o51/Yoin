package com.gpo.yoin.wear

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.google.android.gms.wearable.Asset
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.CapabilityInfo
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.gpo.yoin.AppContainer
import com.gpo.yoin.data.model.MediaId
import com.gpo.yoin.data.model.Track
import com.gpo.yoin.data.profile.ProfileCredentials
import com.gpo.yoin.data.profile.ProviderKind
import com.gpo.yoin.data.source.Capability
import com.gpo.yoin.shared.wear.WearContinue
import com.gpo.yoin.shared.wear.WearEntity
import com.gpo.yoin.shared.wear.WearJson
import com.gpo.yoin.shared.wear.WearLoginRules
import com.gpo.yoin.shared.wear.WearLibrary
import com.gpo.yoin.shared.wear.WearMemories
import com.gpo.yoin.shared.wear.WearMemory
import com.gpo.yoin.shared.wear.WearNowPlaying
import com.gpo.yoin.shared.wear.WearPaths
import com.gpo.yoin.shared.wear.WearProfiles
import com.gpo.yoin.ui.settings.profileCardsFlow
import com.gpo.yoin.ui.theme.CoverSeedExtractor
import com.gpo.yoin.widget.WidgetArt
import com.gpo.yoin.widget.WidgetData
import com.gpo.yoin.widget.WidgetEntity
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The phone's side of Yoin on Wear OS (docs/wear.md): publishes what plays, Continue playing and the
 * memories to the watch as Data Layer items, and only while a watch with Yoin is around (CapabilityClient) —
 * a phone without one does no work at all. Nothing is sent per position tick: Now Playing goes out when the
 * track, play / pause, the rating, the heart or the output changes, or the position jumps; the watch runs
 * the clock itself. Commands and writes from the watch come in through [WearListenerService].
 */
internal object WearBridge {
    // A bridge that fails just stops (logged): it must never take the app down, and in Robolectric — which
    // builds a fresh Application per test — a late failure must not leak into the next test.
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, error ->
            Log.w(TAG, "Wear bridge stopped", error)
        },
    )
    private var job: Job? = null
    private val publishes = Mutex()
    private val refreshRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    @Volatile
    private var lastNowPlaying: WearNowPlaying? = null

    /** One cover per track: decoded, seeded and encoded once, re-attached as the same asset afterwards. */
    @Volatile
    private var cover: CoverArt? = null

    private class CoverArt(val trackId: MediaId, val key: String?, val jpeg: ByteArray?, val seedArgb: Int?)

    fun start(context: Context, container: AppContainer) {
        val app = context.applicationContext
        job?.cancel()
        job = scope.launch {
            // Off the cold-start path, like the widgets' refresher.
            delay(START_DELAY_MS)
            WearInbox.sweep(app, container)
            watchPresent(app).distinctUntilChanged().collectLatest { present ->
                if (present) publishWhileWatched(app, container)
            }
        }
    }

    /** Publish everything again now (the watch app opened and asked, [WearCommandHandler]). */
    fun requestRefresh() {
        lastNowPlaying = null
        refreshRequests.tryEmit(Unit)
    }

    private suspend fun publishWhileWatched(context: Context, container: AppContainer) = coroutineScope {
        val dataClient = Wearable.getDataClient(context)
        val audio = PhoneAudio(context)
        lastNowPlaying = null
        launch { publishNowPlaying(context, container, dataClient, audio) }
        launch { publishGlance(context, container, dataClient) }
        launch { publishProfiles(container, dataClient) }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun publishNowPlaying(
        context: Context,
        container: AppContainer,
        dataClient: DataClient,
        audio: PhoneAudio,
    ) {
        val playback = container.playbackManager
        val repository = container.repository
        val extras: Flow<TrackExtras?> = playback.playbackState
            .map { WearSnapshots.shownTrack(it) }
            .distinctUntilChanged { a, b -> a?.id == b?.id }
            .flatMapLatest { track -> if (track == null) flowOf(null) else extrasOf(context, container, track) }
        combine(playback.playbackState, extras, refreshRequests.onStart { emit(Unit) }) { state, trackExtras, _ ->
            state to trackExtras
        }
            .conflate()
            .collect { (state, trackExtras) ->
                // MediaController and the audio service are read on the main thread.
                val next = withContext(Dispatchers.Main.immediate) {
                    WearSnapshots.nowPlaying(
                        state = state,
                        profileId = repository.currentProfileId(),
                        extras = trackExtras,
                        output = audio.output(state),
                        volume = audio.volume(),
                        positionMs = playback.livePositionMs(),
                        nowMs = System.currentTimeMillis(),
                    )
                }
                if (!WearSnapshots.shouldPublish(lastNowPlaying, next)) return@collect
                val art = cover?.takeIf { it.key == next.coverKey }?.jpeg
                if (put(
                        dataClient,
                        WearPaths.NOW_PLAYING,
                        WearJson.encodeToString(WearNowPlaying.serializer(), next),
                        art
                    )
                ) {
                    lastNowPlaying = next
                }
                // Bursts (a track change is several state updates) go out as one.
                delay(PUBLISH_SPACING_MS)
            }
    }

    private fun extrasOf(context: Context, container: AppContainer, track: Track): Flow<TrackExtras> {
        val repository = container.repository
        val art = flow {
            emit(cover?.takeIf { it.trackId == track.id })
            emit(loadCover(context, container, track))
        }.distinctUntilChanged()
        return combine(
            repository.getRating(track.id),
            repository.observeFavoriteState(track),
            repository.capabilities,
            art,
            repository.observeNotes(track.id),
        ) { rating, favorite, capabilities, coverArt, notes ->
            TrackExtras(
                trackId = track.id,
                rating = rating?.rating,
                favorite = favorite.isStarred,
                canFavorite = Capability.FAVORITES in capabilities,
                seedArgb = coverArt?.seedArgb,
                coverKey = coverArt?.key,
                notes = WearSnapshots.notes(notes),
                noteCount = notes.size,
            )
        }.distinctUntilChanged()
    }

    private suspend fun loadCover(context: Context, container: AppContainer, track: Track): CoverArt {
        cover?.takeIf { it.trackId == track.id }?.let { return it }
        val url = container.repository.resolveCoverUrl(track.coverArt, NOW_PLAYING_COVER_PX)
        val bitmap = withTimeoutOrNull(COVER_TIMEOUT_MS) { WidgetArt.load(context, url, NOW_PLAYING_COVER_PX) }
        val art = CoverArt(
            trackId = track.id,
            key = bitmap?.let { "${track.id}#${url.hashCode()}" },
            jpeg = bitmap?.toJpeg(),
            seedArgb = runCatching { CoverSeedExtractor.extractSeedArgb(bitmap) }.getOrNull(),
        )
        cover = art
        return art
    }

    @OptIn(FlowPreview::class)
    private suspend fun publishGlance(context: Context, container: AppContainer, dataClient: DataClient) {
        val repository = container.repository
        merge(
            repository.getRecentActivities(6)
                .map { events -> events.map { it.entityId to it.timestamp } }
                .distinctUntilChanged()
                .map { },
            repository.observeMemorySignalStamp().distinctUntilChanged().map { },
            container.musicConfigurationRevision.map { },
            refreshRequests,
        )
            .debounce(GLANCE_DEBOUNCE_MS)
            .collectLatest {
                publishLibrary(context, dataClient)
                publishMemories(context, dataClient)
            }
    }

    /** The phone's accounts for the watch's switcher: the same cards Home's account switcher shows. */
    private suspend fun publishProfiles(container: AppContainer, dataClient: DataClient) {
        profileCardsFlow(container)
            .map { cards ->
                // P2: the Subsonic accounts the watch may stream itself, by which sign-in (revocation: an account
                // gone or signed in elsewhere changes this list, and the watch forgets its grant).
                val stamps = cards.filter { it.provider == ProviderKind.SUBSONIC }.mapNotNull { card ->
                    val credentials = container.profileManager.credentialsFor(card.id) as? ProfileCredentials.Subsonic
                    credentials?.let { card.id to WearLoginRules.stamp(it.serverUrl, it.username) }
                }.toMap()
                WearSnapshots.profiles(cards, stamps)
            }
            .distinctUntilChanged()
            .collectLatest { profiles ->
                put(dataClient, WearPaths.PROFILES, WearJson.encodeToString(WearProfiles.serializer(), profiles), null)
            }
    }

    private suspend fun publishLibrary(context: Context, dataClient: DataClient) {
        val items = WidgetData.playItems(context, limit = LIBRARY_COUNT + 2)
            .filter { it.entity != WidgetEntity.ARTIST }
            .take(LIBRARY_COUNT)
        // The first (Continue playing) gets the big cover; the list rows need only a small one.
        val bitmaps = items.mapIndexed { index, item -> item to if (index == 0) GLANCE_COVER_PX else LIBRARY_COVER_PX }
            .let { pairs ->
                coroutineScope {
                    pairs.map { (item, px) ->
                        async { withTimeoutOrNull(COVER_TIMEOUT_MS) { WidgetArt.load(context, item.coverUrl, px) } }
                    }.awaitAll()
                }
            }
        val library = WearLibrary(
            recents = items.mapIndexed { index, item ->
                WearContinue(
                    entity = if (item.entity == WidgetEntity.PLAYLIST) WearEntity.PLAYLIST else WearEntity.ALBUM,
                    id = item.id.toString(),
                    title = item.title,
                    subtitle = item.subtitle.takeIf { it.isNotBlank() },
                    seedArgb = runCatching { CoverSeedExtractor.extractSeedArgb(bitmaps[index]) }.getOrNull(),
                )
            },
            publishedAtMs = System.currentTimeMillis(),
        )
        val request = PutDataMapRequest.create(WearPaths.LIBRARY).apply {
            dataMap.putString(WearPaths.KEY_JSON, WearJson.encodeToString(WearLibrary.serializer(), library))
            bitmaps.forEachIndexed { index, bitmap ->
                bitmap?.toJpeg()?.let { dataMap.putAsset(WearPaths.coverKey(index), Asset.createFromBytes(it)) }
            }
        }
        putRequest(dataClient, request)
    }

    private suspend fun publishMemories(context: Context, dataClient: DataClient) {
        val items = WidgetData.memoryItems(context, limit = MEMORY_COUNT)
        val bitmaps = WidgetArt.loadAll(context, items.map { it.coverUrl }, MEMORY_COVER_PX)
        val memories = WearMemories(
            items = items.mapIndexed { index, item ->
                WearMemory(
                    sessionId = item.sessionId,
                    albumId = item.albumId.toString(),
                    albumName = item.albumName,
                    artistName = item.artistName,
                    title = item.generatedTitle,
                    score = item.score,
                    lastHeardAtMs = item.lastHeardAt,
                    seedArgb = runCatching { CoverSeedExtractor.extractSeedArgb(bitmaps[index]) }.getOrNull(),
                )
            },
            publishedAtMs = System.currentTimeMillis(),
        )
        val request = PutDataMapRequest.create(WearPaths.MEMORIES).apply {
            dataMap.putString(WearPaths.KEY_JSON, WearJson.encodeToString(WearMemories.serializer(), memories))
            bitmaps.forEachIndexed { index, bitmap ->
                bitmap?.toJpeg()?.let { dataMap.putAsset(WearPaths.coverKey(index), Asset.createFromBytes(it)) }
            }
        }
        putRequest(dataClient, request)
    }

    private suspend fun put(dataClient: DataClient, path: String, json: String, cover: ByteArray?): Boolean {
        val request = PutDataMapRequest.create(path).apply {
            dataMap.putString(WearPaths.KEY_JSON, json)
            cover?.let { dataMap.putAsset(WearPaths.KEY_COVER, Asset.createFromBytes(it)) }
        }
        return putRequest(dataClient, request)
    }

    private suspend fun putRequest(dataClient: DataClient, request: PutDataMapRequest): Boolean = publishes.withLock {
        try {
            // Urgent: the watch app may be on screen; the items only change when something did.
            dataClient.putDataItem(request.asPutDataRequest().setUrgent()).await()
            true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            Log.w(TAG, "Couldn't publish ${request.uri.path}", error)
            false
        }
    }

    /**
     * Whether any watch in the user's Wear OS network has Yoin installed (reachable now or not: items put
     * meanwhile reach it when it is). False — and nothing else runs — on a phone without the Wear OS
     * services.
     */
    private fun watchPresent(context: Context): Flow<Boolean> = callbackFlow {
        val client = Wearable.getCapabilityClient(context)
        val listener = CapabilityClient.OnCapabilityChangedListener { info: CapabilityInfo ->
            trySend(info.nodes.isNotEmpty())
        }
        val initial = try {
            client.getCapability(WearPaths.CAPABILITY_WEAR, CapabilityClient.FILTER_ALL).await().nodes.isNotEmpty()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            Log.i(TAG, "No Wear OS services on this phone: ${error.message}")
            send(false)
            close()
            return@callbackFlow
        }
        send(initial)
        runCatching { client.addListener(listener, WearPaths.CAPABILITY_WEAR) }
        awaitClose { runCatching { client.removeListener(listener) } }
    }

    private fun Bitmap.toJpeg(): ByteArray = ByteArrayOutputStream().use { out ->
        compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
        out.toByteArray()
    }

    private const val TAG = "WearBridge"
    private const val START_DELAY_MS = 3_000L
    private const val PUBLISH_SPACING_MS = 250L
    private const val GLANCE_DEBOUNCE_MS = 2_000L
    private const val COVER_TIMEOUT_MS = 3_000L

    /** The watch's largest cover is ~120 dp at 2× (454 px screens). */
    private const val NOW_PLAYING_COVER_PX = 256
    private const val GLANCE_COVER_PX = 256
    private const val MEMORY_COVER_PX = 192
    private const val MEMORY_COUNT = 6
    private const val LIBRARY_COUNT = 8
    private const val LIBRARY_COVER_PX = 96
    private const val JPEG_QUALITY = 82
}
