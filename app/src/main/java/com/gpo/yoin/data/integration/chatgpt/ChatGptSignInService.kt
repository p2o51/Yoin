package com.gpo.yoin.data.integration.chatgpt

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.gpo.yoin.R
import com.gpo.yoin.data.remote.chatgpt.KeepAlive

/**
 * Keeps the process running while the browser is in front. Without it Android 14+ freezes the app 10 seconds after it
 * left the screen, so nothing would answer on 127.0.0.1, and Android 15+ takes its network away, so the code
 * couldn't be exchanged.
 *
 * `shortService` is the type for this: no permission of its own, no Play declaration, about 3 minutes. A longer
 * sign-in goes on without it: the listening socket stays, and the browser is answered once Yoin is opened.
 */
class ChatGptSignInService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Always first, even when no longer wanted: the system crashes an app that skips it.
        val notification = notification()
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }
        synchronized(Companion) {
            running = this
            if (!wanted) stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int) = stopSelf()

    override fun onDestroy() {
        synchronized(Companion) { if (running === this) running = null }
        super.onDestroy()
    }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.chatgpt_notification_channel),
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
        // Yoin as it was left, the browser tab on top; the tap starts nothing new.
        val open = packageManager.getLaunchIntentForPackage(packageName)?.let {
            PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE)
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_yoin)
            .setContentTitle(getString(R.string.chatgpt_notification_title))
            .setContentIntent(open)
            .build()
    }

    /** What the connection holds: starts and stops the service, whichever of the two the system gets to first. */
    class Holder(private val context: Context) : KeepAlive {
        override fun start() = synchronized(Companion) {
            wanted = true
            runCatching { context.startForegroundService(Intent(context, ChatGptSignInService::class.java)) }
                .onFailure { wanted = false }
            Unit
        }

        /** A service that hasn't come up yet stops itself in [onStartCommand]. */
        override fun stop() = synchronized(Companion) {
            wanted = false
            running?.stopSelf()
            Unit
        }
    }

    private companion object {
        const val NOTIFICATION_ID = 0x43475054
        const val CHANNEL_ID = "chatgpt_sign_in"
        var wanted = false
        var running: ChatGptSignInService? = null
    }
}
