package com.gpo.yoin.wear.data

import androidx.wear.tiles.TileService
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.WearableListenerService
import com.gpo.yoin.shared.wear.WearPaths
import com.gpo.yoin.wear.tile.ContinueTileService

/**
 * Wakes on the phone's published items (the manifest filters /yoin/) only to ask the tile to redraw; the
 * open app has its own listener ([PhoneLink.items]). Items change only when something did on the phone.
 */
class WearDataListenerService : WearableListenerService() {
    override fun onDataChanged(events: DataEventBuffer) {
        val touchesTile = events.any { event ->
            event.dataItem.uri.path in TILE_PATHS
        }
        if (touchesTile) TileService.getUpdater(this).requestUpdate(ContinueTileService::class.java)
    }

    private companion object {
        val TILE_PATHS = setOf(WearPaths.NOW_PLAYING, WearPaths.CONTINUE)
    }
}
