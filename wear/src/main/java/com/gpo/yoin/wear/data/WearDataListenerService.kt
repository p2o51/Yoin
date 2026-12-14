package com.gpo.yoin.wear.data

import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.wear.tiles.TileService
import com.google.android.gms.wearable.CapabilityInfo
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.WearableListenerService
import com.gpo.yoin.shared.wear.WearJson
import com.gpo.yoin.shared.wear.WearNowPlaying
import com.gpo.yoin.shared.wear.WearPaths
import com.gpo.yoin.shared.wear.WearProfiles
import com.gpo.yoin.wear.ongoing.PhoneChip
import com.gpo.yoin.wear.stream.WatchLogins
import com.gpo.yoin.wear.stream.WatchPlayerService
import com.gpo.yoin.wear.tile.ContinueTileService
import kotlinx.coroutines.runBlocking

/**
 * Wakes on the phone's published items (the manifest filters /yoin/) to ask the tile to redraw — the open app
 * has its own listener ([PhoneLink.items]) — and, P2, to apply revocation while the app is closed: an account
 * removed or signed in elsewhere on the phone makes the watch forget its grant and stop playing it. It also
 * keeps the Yoin chip on the watch face ([PhoneChip]) in step with the phone's Now Playing and reachability.
 */
class WearDataListenerService : WearableListenerService() {
    override fun onDataChanged(events: DataEventBuffer) {
        val touchesTile = events.any { event ->
            event.dataItem.uri.path in TILE_PATHS
        }
        if (touchesTile) TileService.getUpdater(this).requestUpdate(ContinueTileService::class.java)
        events.firstOrNull { it.type == DataEvent.TYPE_CHANGED && it.dataItem.uri.path == WearPaths.PROFILES }
            ?.let { event ->
                val json = runCatching { DataMapItem.fromDataItem(event.dataItem).dataMap.getString(WearPaths.KEY_JSON) }
                    .getOrNull() ?: return@let
                val profiles = runCatching { WearJson.decodeFromString(WearProfiles.serializer(), json).items }
                    .getOrNull() ?: return@let
                val forgotten = WatchLogins.get(this).retain(profiles, listKnown = true)
                if (forgotten.isNotEmpty()) {
                    Handler(Looper.getMainLooper()).post { WatchPlayerService.current?.revoked(forgotten) }
                }
            }
        // The Yoin chip on the watch face follows the phone's Now Playing (docs/wear.md, PhoneChip). The newest
        // event wins; a deleted item is "nothing loaded".
        events.lastOrNull { it.dataItem.uri.path == WearPaths.NOW_PLAYING }?.let { event ->
            val nowPlaying = if (event.type == DataEvent.TYPE_DELETED) {
                null
            } else {
                runCatching {
                    DataMapItem.fromDataItem(event.dataItem).dataMap.getString(WearPaths.KEY_JSON)
                        ?.takeIf { it.isNotBlank() }
                        ?.let { WearJson.decodeFromString(WearNowPlaying.serializer(), it) }
                }.getOrNull()
            }
            // This callback runs on the listener's own worker thread; the service may go once it returns.
            chip { PhoneChip.onPhoneNowPlaying(this@WearDataListenerService, nowPlaying) }
        }
    }

    /** The phone with Yoin came or went (manifest: CAPABILITY_CHANGED for yoin_phone_app): the chip follows. */
    override fun onCapabilityChanged(capabilityInfo: CapabilityInfo) {
        if (capabilityInfo.name != WearPaths.CAPABILITY_PHONE) return
        if (capabilityInfo.nodes.isEmpty()) {
            PhoneChip.cancel(this)
        } else {
            chip { PhoneChip.refresh(this@WearDataListenerService) }
        }
    }

    /** The chip is a nicety: whatever goes wrong with it is logged, never lets the listener fail. */
    private fun chip(block: suspend () -> Unit) {
        try {
            runBlocking { block() }
        } catch (error: Exception) {
            Log.w(TAG, "Yoin chip not updated", error)
        }
    }

    private companion object {
        const val TAG = "WearDataListener"
        val TILE_PATHS = setOf(WearPaths.NOW_PLAYING, WearPaths.LIBRARY)
    }
}
