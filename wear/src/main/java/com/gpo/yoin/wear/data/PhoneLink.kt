package com.gpo.yoin.wear.data

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.google.android.gms.wearable.Asset
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataItem
import com.google.android.gms.wearable.DataMap
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.gpo.yoin.shared.wear.WearChange
import com.gpo.yoin.shared.wear.WearCommand
import com.gpo.yoin.shared.wear.WearCommandResult
import com.gpo.yoin.shared.wear.WearJson
import com.gpo.yoin.shared.wear.WearLibrary
import com.gpo.yoin.shared.wear.WearLoginGrant
import com.gpo.yoin.shared.wear.WearLoginRequest
import com.gpo.yoin.shared.wear.WearMemories
import com.gpo.yoin.shared.wear.WearNowPlaying
import com.gpo.yoin.shared.wear.WearPaths
import com.gpo.yoin.shared.wear.WearProfile
import com.gpo.yoin.shared.wear.WearProfiles
import com.gpo.yoin.shared.wear.WearTracksAnswer
import com.gpo.yoin.shared.wear.WearTracksRequest
import com.gpo.yoin.shared.wear.WearWrite
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** What the phone published, read from the watch's copy of the data items. */
sealed interface PhoneItem {
    data class NowPlaying(val state: WearNowPlaying?, val cover: ImageBitmap?) : PhoneItem

    data class Library(val cards: List<ContinueCard>) : PhoneItem

    data class Profiles(val items: List<WearProfile>) : PhoneItem

    data class Memories(val cards: List<MemoryCard>) : PhoneItem
}

/**
 * The watch's end of the Data Layer (docs/wear.md, [WearPaths]): reads the items the phone publishes (the
 * watch keeps the last copy, so this works with the phone away), asks the phone with message requests, and
 * files ratings and hearts in the inbox the phone empties. No polling: the item and capability listeners
 * only fire on a change.
 */
class PhoneLink(context: Context) {
    private val app = context.applicationContext
    private val dataClient = Wearable.getDataClient(app)
    private val messageClient = Wearable.getMessageClient(app)
    private val capabilityClient = Wearable.getCapabilityClient(app)
    private val nodeClient = Wearable.getNodeClient(app)
    private val _phoneClockOffsetMs = MutableStateFlow(0L)

    /** How far the phone's clock runs ahead of this watch's ([PhoneClock]), from the commands' round trips. */
    val phoneClockOffsetMs: StateFlow<Long> = _phoneClockOffsetMs.asStateFlow()

    /** The phone's items: the stored copy first, then every change. */
    fun items(): Flow<PhoneItem> = callbackFlow {
        // One reader, in arrival order: a later copy of an item must never be overtaken by an earlier one.
        val batches = Channel<List<DataEvent>>(Channel.UNLIMITED)
        val listener = DataClient.OnDataChangedListener { events ->
            // Frozen: the buffer is released when this call returns.
            batches.trySend(events.map { it.freeze() })
        }
        dataClient.addListener(listener, Uri.parse("wear://*/yoin/"), DataClient.FILTER_PREFIX).await()
        for (path in listOf(WearPaths.NOW_PLAYING, WearPaths.LIBRARY, WearPaths.MEMORIES, WearPaths.PROFILES)) {
            val buffer = dataClient.getDataItems(Uri.parse("wear://*$path")).await()
            val items = try {
                buffer.map { it.freeze() }
            } finally {
                buffer.release()
            }
            items.firstOrNull()?.let { item -> read(item)?.let { send(it) } }
        }
        launch {
            for (batch in batches) {
                batch.forEach { event ->
                    val item = if (event.type == DataEvent.TYPE_DELETED) {
                        event.dataItem.uri.path?.let(::empty)
                    } else {
                        read(event.dataItem)
                    }
                    item?.let { send(it) }
                }
            }
        }
        awaitClose {
            dataClient.removeListener(listener)
            batches.close()
        }
    }.flowOn(Dispatchers.IO)

    private fun empty(path: String): PhoneItem? = when (path) {
        WearPaths.NOW_PLAYING -> PhoneItem.NowPlaying(null, null)
        WearPaths.LIBRARY -> PhoneItem.Library(emptyList())
        WearPaths.PROFILES -> PhoneItem.Profiles(emptyList())
        WearPaths.MEMORIES -> PhoneItem.Memories(emptyList())
        else -> null
    }

    private suspend fun read(item: DataItem): PhoneItem? {
        val path = item.uri.path ?: return null
        val map = runCatching { DataMapItem.fromDataItem(item).dataMap }.getOrNull() ?: return null
        val json = map.getString(WearPaths.KEY_JSON).orEmpty()
        return runCatching {
            when (path) {
                WearPaths.NOW_PLAYING -> {
                    val state = json.takeIf { it.isNotBlank() }
                        ?.let { WearJson.decodeFromString(WearNowPlaying.serializer(), it) }
                    PhoneItem.NowPlaying(state, map.image(WearPaths.KEY_COVER))
                }
                WearPaths.LIBRARY -> {
                    val library = json.takeIf { it.isNotBlank() }
                        ?.let { WearJson.decodeFromString(WearLibrary.serializer(), it) }
                        ?: WearLibrary()
                    PhoneItem.Library(
                        library.recents.mapIndexed { index, item ->
                            ContinueCard(
                                item,
                                map.image(WearPaths.coverKey(index))
                            )
                        },
                    )
                }
                WearPaths.PROFILES -> PhoneItem.Profiles(
                    json.takeIf { it.isNotBlank() }
                        ?.let { WearJson.decodeFromString(WearProfiles.serializer(), it).items }
                        .orEmpty(),
                )
                WearPaths.MEMORIES -> {
                    val memories = json.takeIf { it.isNotBlank() }
                        ?.let { WearJson.decodeFromString(WearMemories.serializer(), it) }
                        ?: WearMemories()
                    PhoneItem.Memories(
                        memories.items.mapIndexed { index, memory ->
                            MemoryCard(memory, map.image(WearPaths.coverKey(index)))
                        },
                    )
                }
                else -> null
            }
        }.onFailure { Log.w(TAG, "Couldn't read $path", it) }.getOrNull()
    }

    private suspend fun DataMap.image(key: String): ImageBitmap? {
        val asset: Asset = getAsset(key) ?: return null
        return try {
            val stream = dataClient.getFdForAsset(asset).await().inputStream
            stream.use { BitmapFactory.decodeStream(it) }?.asImageBitmap()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            null
        }
    }

    /** Whether Yoin on a phone can be reached now; re-emitted when the phone comes or goes. */
    fun status(): Flow<PhoneStatus> = callbackFlow {
        suspend fun check() {
            val status = try {
                val withYoin = capabilityClient
                    .getCapability(WearPaths.CAPABILITY_PHONE, CapabilityClient.FILTER_REACHABLE)
                    .await().nodes
                when {
                    withYoin.isNotEmpty() -> PhoneStatus.CONNECTED
                    nodeClient.connectedNodes.await().isNotEmpty() -> PhoneStatus.NO_PHONE_APP
                    else -> PhoneStatus.DISCONNECTED
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                PhoneStatus.DISCONNECTED
            }
            send(status)
        }
        val listener = CapabilityClient.OnCapabilityChangedListener { launch { check() } }
        check()
        runCatching { capabilityClient.addListener(listener, WearPaths.CAPABILITY_PHONE).await() }
        awaitClose { capabilityClient.removeListener(listener) }
    }.flowOn(Dispatchers.IO)

    /**
     * Sends [command] to Yoin on the phone and waits for its answer; null when no phone with Yoin can be
     * reached (nothing is queued: a transport press must not fire half an hour later).
     */
    suspend fun send(command: WearCommand): WearCommandResult? = withContext(Dispatchers.IO) {
        try {
            val node = phoneNode() ?: return@withContext null
            val payload = WearJson.encodeToString(WearCommand.serializer(), command).encodeToByteArray()
            val timeout = if (command is WearCommand.Start) START_TIMEOUT_MS else COMMAND_TIMEOUT_MS
            val sentAtMs = System.currentTimeMillis()
            // withTimeoutOrNull, not withTimeout: its TimeoutCancellationException is a CancellationException and
            // would be rethrown below as if the caller were cancelled, leaving the caller waiting forever.
            val answer = withTimeoutOrNull(timeout) {
                messageClient.sendRequest(node.id, WearPaths.COMMAND, payload).await()
            } ?: run {
                Log.i(TAG, "Command $command: the phone didn't answer in time")
                return@withContext null
            }
            val receivedAtMs = System.currentTimeMillis()
            WearJson.decodeFromString(WearCommandResult.serializer(), answer.decodeToString()).also { result ->
                PhoneClock.offsetOf(sentAtMs, result.phoneTimeMs, receivedAtMs)?.let { _phoneClockOffsetMs.value = it }
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            Log.i(TAG, "Command $command didn't reach the phone: ${error.message}")
            null
        }
    }

    /**
     * P2: asks Yoin on the phone for a sign-in to the Subsonic account [profileId] (a token + salt made for this
     * watch, never the password). Null when no phone with Yoin answers. The grant is never logged.
     */
    suspend fun requestLogin(profileId: String): WearLoginGrant? = withContext(Dispatchers.IO) {
        try {
            val node = phoneNode() ?: return@withContext null
            val payload = WearJson.encodeToString(WearLoginRequest.serializer(), WearLoginRequest(profileId))
            val answer = withTimeoutOrNull(COMMAND_TIMEOUT_MS) {
                messageClient.sendRequest(node.id, WearPaths.LOGIN, payload.encodeToByteArray()).await()
            } ?: run {
                Log.i(TAG, "Sign-in request: the phone didn't answer in time")
                return@withContext null
            }
            WearJson.decodeFromString(WearLoginGrant.serializer(), answer.decodeToString())
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            Log.i(TAG, "Sign-in request didn't reach the phone: ${error.javaClass.simpleName}")
            null
        }
    }

    /**
     * The songs of an album or playlist, read by Yoin on the phone (any service, with its ratings) for the
     * watch's track list. Null when no phone with Yoin answers in time.
     */
    suspend fun requestTracks(request: WearTracksRequest): WearTracksAnswer? = withContext(Dispatchers.IO) {
        try {
            val node = phoneNode() ?: return@withContext null
            val payload = WearJson.encodeToString(WearTracksRequest.serializer(), request).encodeToByteArray()
            val answer = withTimeoutOrNull(TRACKS_TIMEOUT_MS) {
                messageClient.sendRequest(node.id, WearPaths.TRACKS, payload).await()
            } ?: run {
                Log.i(TAG, "Track list request: the phone didn't answer in time")
                return@withContext null
            }
            WearJson.decodeFromString(WearTracksAnswer.serializer(), answer.decodeToString())
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            Log.i(TAG, "Track list request didn't reach the phone: ${error.javaClass.simpleName}")
            null
        }
    }

    private suspend fun phoneNode() = capabilityClient
        .getCapability(WearPaths.CAPABILITY_PHONE, CapabilityClient.FILTER_REACHABLE)
        .await().nodes
        .let { nodes -> nodes.firstOrNull { it.isNearby } ?: nodes.firstOrNull() }

    /**
     * Files a rating or heart for the phone. Kept on the watch until the phone applies and deletes it, so it
     * survives the phone being away; true once stored here.
     */
    suspend fun write(profileId: String, trackId: String, change: WearChange): Boolean = withContext(Dispatchers.IO) {
        val write = WearWrite(
            id = UUID.randomUUID().toString(),
            profileId = profileId,
            trackId = trackId,
            change = change,
            atMs = System.currentTimeMillis(),
        )
        val request = PutDataMapRequest.create(WearPaths.inboxPath(write.id)).apply {
            dataMap.putString(WearPaths.KEY_JSON, WearJson.encodeToString(WearWrite.serializer(), write))
        }.asPutDataRequest().setUrgent()
        try {
            dataClient.putDataItem(request).await()
            true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            Log.w(TAG, "Couldn't file $change", error)
            false
        }
    }

    private companion object {
        const val TAG = "PhoneLink"
        const val COMMAND_TIMEOUT_MS = 5_000L

        /** A start waits on the phone until the song plays (EntityPlayback, up to ~14 s). */
        const val START_TIMEOUT_MS = 16_000L

        /** The phone may read the list from its service first (a long Apple Music playlist takes a few pages). */
        const val TRACKS_TIMEOUT_MS = 15_000L
    }
}
