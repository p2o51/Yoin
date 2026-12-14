package com.gpo.yoin.ui.inbox

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.gpo.yoin.R
import com.gpo.yoin.data.inbox.InboxPlaylistProgressSink
import com.gpo.yoin.data.transfer.ReviewStatus
import com.gpo.yoin.ui.settings.backup.PlaylistBackupActivity
import com.gpo.yoin.ui.settings.backup.RestoreLiveUpdate

/**
 * Android 16 Live Update for background auto-matching of shared Inbox playlists:
 * mirrors [RestoreLiveUpdate] with the Yoin mascot tracker, coloured per-song progress
 * segments, and status-bar chip ("32/64") while matching, then transitions to a brief
 * dismissible summary once finished. Nothing posts without POST_NOTIFICATIONS permission.
 */
internal class InboxPlaylistLiveUpdate(context: Context) : InboxPlaylistProgressSink {
    private val app = context.applicationContext
    private val manager = app.getSystemService(NotificationManager::class.java)

    override fun matching(
        entryId: String,
        playlistName: String,
        profileName: String,
        done: Int,
        total: Int,
        outcomes: List<ReviewStatus>,
    ) {
        post(
            entryId = entryId,
            title = app.getString(R.string.inbox_playlist_live_matching, profileName),
            text = playlistName,
            done = done,
            total = total,
            chip = app.getString(R.string.inbox_playlist_progress, done, total),
            ongoing = true,
            outcomes = outcomes,
        )
    }

    override fun finished(
        entryId: String,
        playlistName: String,
        profileName: String,
        found: Int,
        total: Int,
    ) {
        if (total <= 0) {
            clear()
            return
        }
        post(
            entryId = entryId,
            title = app.getString(R.string.inbox_playlist_live_done, profileName),
            text = app.getString(R.string.inbox_playlist_live_done_body, playlistName, found, total),
            done = found,
            total = total,
            chip = null,
            ongoing = false,
            outcomes = emptyList(),
        )
    }

    override fun clear() {
        manager?.cancel(NOTIFICATION_ID)
    }

    private fun post(
        entryId: String,
        title: String,
        text: String,
        done: Int,
        total: Int,
        chip: String?,
        ongoing: Boolean,
        outcomes: List<ReviewStatus>,
    ) {
        val manager = manager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(app, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        ensureChannel(manager)
        val open = PendingIntent.getActivity(
            app,
            entryId.hashCode(),
            PlaylistBackupActivity.inboxPlaylistIntent(app, entryId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            val style = Notification.ProgressStyle()
                .setStyledByProgress(true)
                .setProgressTrackerIcon(Icon.createWithResource(app, R.drawable.ic_live_yoin_mascot))
            if (total > 0) {
                if (outcomes.isNotEmpty()) {
                    style.setProgressSegments(
                        RestoreLiveUpdate.liveSegments(outcomes, total).map { run ->
                            Notification.ProgressStyle.Segment(run.length).apply { run.color?.let(::setColor) }
                        },
                    )
                }
                style.setProgress(done.coerceIn(0, total))
            }
            Notification.Builder(app, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_yoin)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(open)
                .setOngoing(ongoing)
                .setAutoCancel(!ongoing)
                .setOnlyAlertOnce(true)
                .setStyle(style)
                .apply {
                    if (ongoing) setTimeoutAfter(RestoreLiveUpdate.ONGOING_TIMEOUT_MS)
                    if (chip != null) setShortCriticalText(chip)
                    if (ongoing) extras.putBoolean(RestoreLiveUpdate.EXTRA_REQUEST_PROMOTED_ONGOING, true)
                }
                .build()
        } else {
            NotificationCompat.Builder(app, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_yoin)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(open)
                .setOngoing(ongoing)
                .setAutoCancel(!ongoing)
                .setOnlyAlertOnce(true)
                .setProgress(if (ongoing) total else 0, if (ongoing) done else 0, ongoing && done == 0)
                .apply { if (ongoing) setTimeoutAfter(RestoreLiveUpdate.ONGOING_TIMEOUT_MS) }
                .build()
        }
        manager.notify(NOTIFICATION_ID, notification)
    }

    private fun ensureChannel(manager: NotificationManager) {
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                app.getString(R.string.playlist_restore_channel),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply { setSound(null, null) },
        )
    }

    internal companion object {
        const val CHANNEL_ID = RestoreLiveUpdate.CHANNEL_ID
        const val NOTIFICATION_ID = 0x69_6e_62
    }
}
