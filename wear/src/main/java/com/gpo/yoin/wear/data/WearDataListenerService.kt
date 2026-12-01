package com.gpo.yoin.wear.data

import android.os.Handler
import android.os.Looper
import androidx.wear.tiles.TileService
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.WearableListenerService
import com.gpo.yoin.shared.wear.WearJson
import com.gpo.yoin.shared.wear.WearPaths
import com.gpo.yoin.shared.wear.WearProfiles
import com.gpo.yoin.wear.stream.WatchLogins
import com.gpo.yoin.wear.stream.WatchPlayerService
import com.gpo.yoin.wear.tile.ContinueTileService

/**
 * Wakes on the phone's published items (the manifest filters /yoin/) to ask the tile to redraw — the open app
 * has its own listener ([PhoneLink.items]) — and, P2, to apply revocation while the app is closed: an account
 * removed or signed in elsewhere on the phone makes the watch forget its grant and stop playing it.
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
    }

    private companion object {
        val TILE_PATHS = setOf(WearPaths.NOW_PLAYING, WearPaths.LIBRARY)
    }
}
