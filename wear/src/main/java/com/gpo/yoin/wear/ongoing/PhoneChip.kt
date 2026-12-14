package com.gpo.yoin.wear.ongoing

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.wear.ongoing.OngoingActivity
import androidx.wear.ongoing.Status
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.Wearable
import com.gpo.yoin.shared.wear.WearJson
import com.gpo.yoin.shared.wear.WearNowPlaying
import com.gpo.yoin.shared.wear.WearPaths
import com.gpo.yoin.wear.R
import com.gpo.yoin.wear.WearActivity
import com.gpo.yoin.wear.stream.WatchPlayerService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/**
 * The watch's own Yoin chip while Yoin plays on the phone (docs/wear.md, "表盘上的 Yoin 入口"): an ongoing
 * notification with an [OngoingActivity], so the watch face and the launcher's Recents show a Yoin icon whose
 * tap opens Yoin's player — not Google's Media Controls, which the system's chip for the phone's media session
 * opens before Wear OS 7.1.
 *
 * Driven by the phone's Now Playing item ([com.gpo.yoin.wear.data.WearDataListenerService], also with the app
 * closed) and taken down when the phone stops, stays paused ([PhoneChipRules.PAUSE_GRACE_MS]), goes out of
 * reach, or the watch plays itself. Not a media notification: Wear's guidance is to post none on the watch for
 * media playing on the phone. Needs POST_NOTIFICATIONS (API 33+); without it there is simply no chip.
 */
object PhoneChip {
    /** Opens WearActivity on the player page (the chip's tap). */
    const val ACTION_OPEN_PLAYER = "com.gpo.yoin.wear.action.OPEN_PLAYER"

    /**
     * Wear OS 7.1: the system opens this (WearActivity declares it) for the phone's bridged Yoin session instead
     * of its own media controls.
     */
    const val ACTION_REMOTE_MEDIA = "com.google.wear.services.media.action.REMOTE_MEDIA_ACTIVITY"

    private const val CHANNEL_ID = "phone_playing"
    private const val NOTIFICATION_ID = 0x50_43 // "PC"
    private const val TAG = "PhoneChip"
    private const val PREFS = "phone_chip"
    private const val KEY_ASKED = "notifications_asked"

    /** Wear OS 7.1 = API 37.2 (`Build.VERSION_CODES_FULL.CINNAMON_BUN_2`; compileSdk is 37.1, so spelt out). */
    private const val WEAR_OS_7_1_SDK_FULL = 3_700_002

    /** How long the listener waits for the system to bridge a session that just started (Wear OS 7.1+). */
    private const val BRIDGE_WAIT_MS = 2_000L
    private const val BRIDGE_POLL_MS = 400L

    /** Applies the phone's Now Playing [nowPlaying] (null: none) as the listener received it. */
    suspend fun onPhoneNowPlaying(context: Context, nowPlaying: WearNowPlaying?, phoneReachable: Boolean = true) {
        val app = context.applicationContext
        val shown = isShown(app)
        var opensYoin = systemOpensYoin(app)
        // A phone that just started: the Data Layer item may beat the session's bridging to the watch. Give the
        // system a moment before posting a chip it would duplicate.
        if (!opensYoin && !shown && nowPlaying?.playing == true && bridgesSessions()) {
            var waited = 0L
            while (!opensYoin && waited < BRIDGE_WAIT_MS) {
                delay(BRIDGE_POLL_MS)
                waited += BRIDGE_POLL_MS
                opensYoin = systemOpensYoin(app)
            }
        }
        val action = PhoneChipRules.decide(
            nowPlaying = nowPlaying,
            phoneReachable = phoneReachable,
            watchPlaying = WatchPlayerService.playingNow,
            systemOpensYoin = opensYoin,
            shown = shown,
            nowMs = System.currentTimeMillis(),
        )
        apply(app, action)
    }

    /**
     * Reads the phone's stored Now Playing and whether the phone is reachable, then applies them: the phone came
     * back or went away, or the app was just allowed to post notifications.
     */
    suspend fun refresh(context: Context) {
        val app = context.applicationContext
        val (nowPlaying, reachable) = withContext(Dispatchers.IO) {
            try {
                val reachable = Wearable.getCapabilityClient(app)
                    .getCapability(WearPaths.CAPABILITY_PHONE, CapabilityClient.FILTER_REACHABLE)
                    .await().nodes.isNotEmpty()
                storedNowPlaying(app) to reachable
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                Log.i(TAG, "Couldn't read the phone's Now Playing: ${error.javaClass.simpleName}")
                null to false
            }
        }
        onPhoneNowPlaying(app, nowPlaying, reachable)
    }

    /** Takes the chip down (the watch started playing itself: its media notification is the chip now). */
    fun cancel(context: Context) {
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
    }

    /** Whether the chip could be posted now (POST_NOTIFICATIONS granted and notifications on for Yoin). */
    fun canPost(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    /**
     * Whether the app should ask for POST_NOTIFICATIONS so the chip can show: API 33+, not granted, and the
     * system doesn't already open Yoin for the phone's session (Wear OS 7.1, nothing to post then).
     */
    fun needsPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED &&
            !systemOpensYoin(context)

    /** True the first time only (then remembered): the app asks for POST_NOTIFICATIONS once, never nags. */
    fun firstAsk(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_ASKED, false)) return false
        prefs.edit { putBoolean(KEY_ASKED, true) }
        return true
    }

    private fun apply(context: Context, action: PhoneChipAction) {
        when (action) {
            PhoneChipAction.Hide -> cancel(context)
            is PhoneChipAction.Show -> if (canPost(context)) post(context, action)
        }
    }

    private fun post(context: Context, show: PhoneChipAction.Show) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.wear_chip_channel),
                    NotificationManager.IMPORTANCE_LOW,
                ).apply { setShowBadge(false) },
            )
        }
        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, WearActivity::class.java)
                .setAction(ACTION_OPEN_PLAYER)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val title = show.title.ifBlank { context.getString(R.string.wear_app_name) }
        val where = context.getString(if (show.playing) R.string.wear_chip_playing else R.string.wear_chip_paused)
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_yoin)
            .setContentTitle(title)
            .setContentText(listOfNotNull(show.artist, where).joinToString(" · "))
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(open)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setLocalOnly(true)
            .setShowWhen(false)
            .setTimeoutAfter(show.timeoutMs)
        // The launcher's Recents line: the song while it plays, "Paused on your phone" once it doesn't.
        val status = Status.Builder()
            .addTemplate("#text#")
            .addPart("text", Status.TextPart(if (show.playing) title else where))
            .build()
        OngoingActivity.Builder(context, NOTIFICATION_ID, builder)
            .setStaticIcon(R.drawable.ic_stat_yoin)
            .setTouchIntent(open)
            .setStatus(status)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .build()
            .apply(context)
        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, builder.build())
        } catch (denied: SecurityException) {
            Log.i(TAG, "Not allowed to post the chip")
        }
    }

    private fun isShown(context: Context): Boolean =
        context.getSystemService(NotificationManager::class.java).activeNotifications.any { it.id == NOTIFICATION_ID }

    private suspend fun storedNowPlaying(context: Context): WearNowPlaying? {
        val buffer = Wearable.getDataClient(context).getDataItems(Uri.parse("wear://*${WearPaths.NOW_PLAYING}")).await()
        val json = try {
            buffer.firstOrNull()?.let { DataMapItem.fromDataItem(it).dataMap.getString(WearPaths.KEY_JSON) }
        } finally {
            buffer.release()
        }
        return json?.takeIf { it.isNotBlank() }
            ?.let { runCatching { WearJson.decodeFromString(WearNowPlaying.serializer(), it) }.getOrNull() }
    }

    /** Wear OS 7.1+ bridges the phone's media sessions to the same app on the watch. */
    private fun bridgesSessions(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN && Build.VERSION.SDK_INT_FULL >= WEAR_OS_7_1_SDK_FULL

    /**
     * Wear OS 7.1+ with the phone's Yoin session bridged here: the system's media chip opens WearActivity
     * ([ACTION_REMOTE_MEDIA]) by itself. A bridged phone session is a remote one; the watch's own player is local.
     */
    fun systemOpensYoin(context: Context): Boolean = bridgesSessions() && hasBridgedSession(context)

    @RequiresApi(Build.VERSION_CODES.CINNAMON_BUN)
    private fun hasBridgedSession(context: Context): Boolean = try {
        val sessions = context.getSystemService(MediaSessionManager::class.java)
            .getActiveSessionsForPackage(context.packageName)
        sessions.any { token ->
            val controller = MediaController(context, token)
            controller.playbackInfo.playbackType == MediaController.PlaybackInfo.PLAYBACK_TYPE_REMOTE &&
                controller.playbackState?.state != PlaybackState.STATE_NONE
        }
    } catch (error: RuntimeException) {
        Log.i(TAG, "Couldn't read the bridged sessions: ${error.javaClass.simpleName}")
        false
    }
}
