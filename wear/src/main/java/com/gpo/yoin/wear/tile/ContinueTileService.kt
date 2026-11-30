package com.gpo.yoin.wear.tile

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.concurrent.futures.SuspendToFutureAdapter
import androidx.wear.protolayout.ActionBuilders.launchAction
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.protolayout.material3.Typography
import androidx.wear.protolayout.material3.materialScope
import androidx.wear.protolayout.material3.primaryLayout
import androidx.wear.protolayout.material3.text
import androidx.wear.protolayout.material3.textEdgeButton
import androidx.wear.protolayout.modifiers.clickable
import androidx.wear.protolayout.types.layoutString
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.Wearable
import com.google.common.util.concurrent.ListenableFuture
import com.gpo.yoin.shared.wear.WearJson
import com.gpo.yoin.shared.wear.WearLibrary
import com.gpo.yoin.shared.wear.WearNowPlaying
import com.gpo.yoin.shared.wear.WearPaths
import com.gpo.yoin.wear.R
import com.gpo.yoin.wear.WearActivity
import kotlinx.coroutines.tasks.await

/**
 * The Continue playing tile: what Yoin on the phone has loaded (else the album or playlist it would resume)
 * and Open. Text only in P1, from the watch's copy of the phone's items; redrawn when they change
 * ([com.gpo.yoin.wear.data.WearDataListenerService]). No transport keys: a tile can take ~20 s to update
 * (Wear OS media guidance), so play / pause lives in the app.
 */
class ContinueTileService : TileService() {

    override fun onTileRequest(requestParams: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> =
        SuspendToFutureAdapter.launchFuture {
            val title = currentTitle(this@ContinueTileService)
            val layout = materialScope(this@ContinueTileService, requestParams.deviceConfiguration) {
                primaryLayout(
                    titleSlot = { text(getString(R.string.wear_tile_continue_label).layoutString) },
                    mainSlot = {
                        text(
                            text = (title ?: getString(R.string.wear_empty_title)).layoutString,
                            typography = Typography.TITLE_MEDIUM,
                            maxLines = 2,
                        )
                    },
                    bottomSlot = {
                        textEdgeButton(
                            onClick = clickable(
                                action = launchAction(
                                    ComponentName(this@ContinueTileService, WearActivity::class.java)
                                ),
                                id = "open",
                            ),
                        ) { text(getString(R.string.wear_tile_open).layoutString) }
                    },
                )
            }
            TileBuilders.Tile.Builder()
                .setResourcesVersion(RESOURCES_VERSION)
                .setTileTimeline(TimelineBuilders.Timeline.fromLayoutElement(layout))
                .build()
        }

    override fun onTileResourcesRequest(
        requestParams: RequestBuilders.ResourcesRequest,
    ): ListenableFuture<ResourceBuilders.Resources> = SuspendToFutureAdapter.launchFuture {
        ResourceBuilders.Resources.Builder().setVersion(RESOURCES_VERSION).build()
    }

    private suspend fun currentTitle(context: Context): String? {
        val client = Wearable.getDataClient(context)
        suspend fun json(path: String): String? = runCatching {
            val buffer = client.getDataItems(Uri.parse("wear://*$path")).await()
            try {
                buffer.firstOrNull()?.let { DataMapItem.fromDataItem(it).dataMap.getString(WearPaths.KEY_JSON) }
            } finally {
                buffer.release()
            }
        }.getOrNull()?.takeIf { it.isNotBlank() }
        val nowPlaying = json(WearPaths.NOW_PLAYING)
            ?.let { runCatching { WearJson.decodeFromString(WearNowPlaying.serializer(), it) }.getOrNull() }
            ?.takeIf { it.trackId != null }
        if (nowPlaying != null) return nowPlaying.title
        return json(WearPaths.LIBRARY)
            ?.let { runCatching { WearJson.decodeFromString(WearLibrary.serializer(), it) }.getOrNull() }
            ?.recents?.firstOrNull()?.title
    }

    private companion object {
        const val RESOURCES_VERSION = "1"
    }
}
