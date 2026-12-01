package com.gpo.yoin.wear.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.gpo.yoin.shared.wear.WearContinue
import com.gpo.yoin.shared.wear.WearEntity
import com.gpo.yoin.shared.wear.WearJson
import com.gpo.yoin.shared.wear.WearLibrary
import com.gpo.yoin.shared.wear.WearLoginRules
import com.gpo.yoin.shared.wear.WearPaths
import com.gpo.yoin.shared.wear.WearProfile
import com.gpo.yoin.shared.wear.WearProfiles
import com.gpo.yoin.shared.wear.WearSubsonicLogin
import com.gpo.yoin.shared.wear.WearWrite
import com.gpo.yoin.wear.stream.WatchLogins
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

/**
 * Debug builds only (docs/wear.md, "End-to-end on an emulator"): stands in for the phone on an emulator that
 * has none paired. It files the grant the phone would send — a token + salt the host computed for a throwaway
 * test account on a local mock server — and publishes, on the watch itself, the account list and recents the
 * phone would publish, so the real screens and player run end to end. Not in release builds.
 *
 * adb shell am broadcast -a com.gpo.yoin.wear.debug.STREAM_LOGIN -n com.gpo.yoin/.wear.debug.DebugStreamReceiver \
 *   --es server http://10.0.2.2:4533 --es user test --es token <md5(pw+salt)> --es salt <salt> \
 *   --esa albums 'al-1|Mock Album|Mock Artist,pl-1|Mock Playlist|test|playlist'
 * adb shell am broadcast -a com.gpo.yoin.wear.debug.STREAM_LOGIN -n com.gpo.yoin/.wear.debug.DebugStreamReceiver \
 *   --ez revoke true      (the account removed on the phone: the watch forgets the grant and stops)
 */
class DebugStreamReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.getBooleanExtra("revoke", false)) {
            revoke(context.applicationContext)
            return
        }
        if (intent.getBooleanExtra("inbox", false)) {
            dumpInbox(context.applicationContext)
            return
        }
        val server = intent.getStringExtra("server") ?: return
        val user = intent.getStringExtra("user") ?: return
        val token = intent.getStringExtra("token") ?: return
        val salt = intent.getStringExtra("salt") ?: return
        val profileId = intent.getStringExtra("profileId") ?: "debug-subsonic"
        val albums = intent.getStringArrayExtra("albums").orEmpty()
        val pending = goAsync()
        val app = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val stamp = WearLoginRules.stamp(server, user)
                WatchLogins.get(app).put(
                    WearSubsonicLogin(profileId, WearLoginRules.normalizeServerUrl(server), user, token, salt, stamp),
                )
                val profiles = WearProfiles(
                    listOf(
                        WearProfile(
                            id = profileId,
                            title = user,
                            subtitle = Uri.parse(server).host,
                            provider = "subsonic",
                            active = true,
                            watchPlayable = true,
                            loginStamp = stamp,
                        ),
                    ),
                )
                val recents = albums.mapNotNull { spec ->
                    val parts = spec.split('|')
                    if (parts.size < 2) return@mapNotNull null
                    val entity = if (parts.getOrNull(3) == "playlist") WearEntity.PLAYLIST else WearEntity.ALBUM
                    WearContinue(entity, "subsonic:${parts[0]}", parts[1], parts.getOrNull(2))
                }
                val data = Wearable.getDataClient(app)
                put(data, WearPaths.PROFILES, WearJson.encodeToString(WearProfiles.serializer(), profiles))
                put(
                    data,
                    WearPaths.LIBRARY,
                    WearJson.encodeToString(WearLibrary.serializer(), WearLibrary(recents, System.currentTimeMillis())),
                )
                Log.i(TAG, "Debug sign-in filed for $profileId at ${Uri.parse(server).host}; ${recents.size} recents")
            } catch (error: Exception) {
                Log.w(TAG, "Debug sign-in failed", error)
            } finally {
                pending.finish()
            }
        }
    }

    /** `--ez revoke true`: the phone removed the account — an empty account list, as the phone would publish. */
    private fun revoke(app: Context) {
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                put(Wearable.getDataClient(app), WearPaths.PROFILES, WearJson.encodeToString(WearProfiles.serializer(), WearProfiles()))
                Log.i(TAG, "Debug revocation published")
            } finally {
                pending.finish()
            }
        }
    }

    /** `--ez inbox true`: logs what waits for the phone (kind and song only — never a token). */
    private fun dumpInbox(app: Context) {
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val buffer = Wearable.getDataClient(app)
                    .getDataItems(Uri.parse("wear://*" + WearPaths.INBOX_PREFIX), DataClient.FILTER_PREFIX).await()
                val writes = try {
                    buffer.map { item ->
                        val json = DataMapItem.fromDataItem(item).dataMap.getString(WearPaths.KEY_JSON).orEmpty()
                        WearJson.decodeFromString(WearWrite.serializer(), json)
                    }
                } finally {
                    buffer.release()
                }
                Log.i(TAG, "Inbox waiting for the phone: ${writes.size}")
                writes.sortedBy { it.atMs }.forEach { write ->
                    Log.i(TAG, "  ${write.trackId} ${write.change}")
                }
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun put(data: DataClient, path: String, json: String) {
        val request = PutDataMapRequest.create(path).apply { dataMap.putString(WearPaths.KEY_JSON, json) }
        data.putDataItem(request.asPutDataRequest().setUrgent()).await()
    }

    private companion object {
        const val TAG = "YoinDebugStream"
    }
}
