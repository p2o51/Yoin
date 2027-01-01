package com.gpo.yoin.ui.settings.sync

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.content.res.Resources
import android.graphics.drawable.Icon
import android.os.Build
import android.os.IBinder
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalResources
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.gpo.yoin.R
import com.gpo.yoin.shared.portability.memories.MemoryTransfers
import com.gpo.yoin.shared.portability.memories.PauseReason
import com.gpo.yoin.shared.portability.memories.TransferPhase
import com.gpo.yoin.shared.portability.memories.TransferRecord
import com.gpo.yoin.shared.portability.memories.TransferRunState
import com.gpo.yoin.ui.settings.backup.LiveSegment
import com.gpo.yoin.ui.settings.backup.RestoreLiveUpdate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Keeps a 转移 Memories run going with its page closed, the app away or the screen locked, and shows it as a Live
 * Update (YOI-248). The run itself is [MemoryTransfers]'; this only lives as long as it does.
 */
class MemoryTransferService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var following: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val live = MemoryTransferLiveUpdate(this, page)
        val transfers = running
        // Always first, even with nothing left to follow: the system crashes an app that skips it.
        runCatching {
            val notification = live.running(transfers?.state?.value)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(MemoryTransferLiveUpdate.LIVE_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(MemoryTransferLiveUpdate.LIVE_ID, notification)
            }
        }
        live.clearResult()
        following?.cancel()
        if (transfers == null) {
            stopSelf()
        } else {
            following = scope.launch { follow(transfers, live) }
        }
        return START_NOT_STICKY
    }

    private suspend fun follow(transfers: MemoryTransfers, live: MemoryTransferLiveUpdate) {
        transfers.state.collect { state ->
            if (state?.running == true) {
                live.show(state)
                // The system drops updates that come faster.
                delay(UPDATE_MS)
            } else {
                stopForeground(STOP_FOREGROUND_REMOVE)
                if (state != null && !MemoriesTransferActivity.inFront) live.finished(state.record)
                stopSelf()
            }
        }
    }

    /** Android 15+: the day's six hours are used up. The run goes on with Yoin in front. */
    override fun onTimeout(startId: Int, fgsType: Int) = stopSelf()

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val UPDATE_MS = 400L
        private var running: MemoryTransfers? = null
        private var page: Intent? = null

        /** Follows [transfers]' run until it ends. Only with the app in front; refused, the run goes on without. */
        fun start(context: Context, transfers: MemoryTransfers, page: Intent = MemoriesTransferActivity.intent(context)) {
            running = transfers
            this.page = page
            runCatching { context.startForegroundService(Intent(context, MemoryTransferService::class.java)) }
        }
    }
}

/**
 * A 转移 Memories run as notifications, in the look of [RestoreLiveUpdate]: one Live Update while it runs (the
 * mascot on the bar, "x/y" in the chip, the done part in the colours of what came of it), then one that says what
 * was transferred and opens the page.
 */
internal class MemoryTransferLiveUpdate(context: Context, private val page: Intent?) {
    private val app = context.applicationContext
    private val manager = app.getSystemService(NotificationManager::class.java)

    fun running(state: TransferRunState?): Notification {
        val record = state?.record
        val title = app.getString(R.string.settings_xfer_running, record?.target?.name.orEmpty())
        val text = state?.waiting?.let { waitingText(app.resources, it, record?.target?.name.orEmpty()) }
            ?: record?.let { app.getString(R.string.settings_xfer_from, it.source.name) }.orEmpty()
        val total = record?.total ?: 0
        val done = record?.done ?: 0
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) {
            return NotificationCompat.Builder(app, channel())
                .setSmallIcon(R.drawable.ic_stat_yoin)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(open())
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .setProgress(total, done, total == 0)
                .build()
        }
        val style = Notification.ProgressStyle()
            .setStyledByProgress(true)
            .setProgressTrackerIcon(Icon.createWithResource(app, R.drawable.ic_live_yoin_mascot))
        if (record != null && total > 0) {
            style.setProgressSegments(
                segments(record).map { run -> Notification.ProgressStyle.Segment(run.length).apply { run.color?.let(::setColor) } },
            )
            style.setProgress(done.coerceIn(0, total))
        } else {
            style.setProgressIndeterminate(true)
        }
        return Notification.Builder(app, channel())
            .setSmallIcon(R.drawable.ic_stat_yoin)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .setStyle(style)
            .apply {
                chip(done, total)?.let(::setShortCriticalText)
                extras.putBoolean(RestoreLiveUpdate.EXTRA_REQUEST_PROMOTED_ONGOING, true)
            }
            .build()
    }

    fun show(state: TransferRunState) = post(LIVE_ID, running(state))

    /** Done, or stopped for a reason the person should know; a stop of their own needs no notification. */
    fun finished(record: TransferRecord) {
        val (title, text) = when {
            record.phase == TransferPhase.Done -> doneTitle(app.resources, record) to doneBody(app.resources, record)
            record.stoppedBy != null ->
                app.getString(R.string.settings_xfer_stopped) to stoppedText(app.resources, record)
            else -> return
        }
        post(
            RESULT_ID,
            NotificationCompat.Builder(app, channel())
                .setSmallIcon(R.drawable.ic_stat_yoin)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(open())
                .setAutoCancel(true)
                .build(),
        )
    }

    fun clearResult() {
        manager?.cancel(RESULT_ID)
    }

    private fun post(id: Int, notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(app, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        manager?.notify(id, notification)
    }

    private fun open(): PendingIntent = PendingIntent.getActivity(
        app,
        LIVE_ID,
        (page ?: MemoriesTransferActivity.intent(app)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun channel(): String {
        manager?.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, app.getString(R.string.settings_xfer_title), NotificationManager.IMPORTANCE_DEFAULT)
                .apply { setSound(null, null) },
        )
        return CHANNEL_ID
    }

    companion object {
        const val CHANNEL_ID = "memories_transfer"
        const val LIVE_ID = 0x78_66_72
        const val RESULT_ID = 0x78_66_73

        /** What the status bar's chip has room for. */
        private const val CHIP_LENGTH = 7

        /** "12/45"; thousands don't fit the chip, which then says how much is done. */
        fun chip(done: Int, total: Int): String? = when {
            total <= 0 -> null
            "$done/$total".length <= CHIP_LENGTH -> "$done/$total"
            else -> "${done * 100L / total}%"
        }

        /** The bar: transferred, to check and not found in the restore's colours, then what is still to come. */
        fun segments(record: TransferRecord): List<LiveSegment> = listOf(
            LiveSegment(record.moved, RestoreLiveUpdate.COLOR_MATCHED),
            LiveSegment(record.unsure, RestoreLiveUpdate.COLOR_TO_CHECK),
            LiveSegment(record.notFound, RestoreLiveUpdate.COLOR_NOT_FOUND),
            LiveSegment(record.total - record.done, null),
        ).filter { it.length > 0 }
    }
}

// What the page and the notifications say alike.

internal fun waitingText(resources: Resources, reason: PauseReason, targetName: String): String = when (reason) {
    PauseReason.Limited -> resources.getString(R.string.settings_xfer_waiting_limited, targetName)
    PauseReason.Offline, PauseReason.SignedOut -> resources.getString(R.string.settings_xfer_waiting_offline)
}

internal fun stoppedText(resources: Resources, record: TransferRecord): String = when (record.stoppedBy) {
    PauseReason.Limited -> resources.getString(R.string.settings_xfer_stopped_limited, record.target.name)
    PauseReason.Offline -> resources.getString(R.string.settings_xfer_stopped_offline)
    PauseReason.SignedOut -> resources.getString(R.string.settings_xfer_stopped_signed_out, record.target.name)
    null -> resources.getString(R.string.settings_xfer_stopped_kept)
}

internal fun doneTitle(resources: Resources, record: TransferRecord): String =
    if (record.total == 0) {
        resources.getString(R.string.settings_xfer_nothing_new)
    } else {
        resources.getQuantityString(R.plurals.settings_xfer_moved, record.moved, formatCount(record.moved))
    }

internal fun doneBody(resources: Resources, record: TransferRecord): String = when {
    record.stays > 0 ->
        resources.getQuantityString(R.plurals.settings_xfer_left, record.stays, formatCount(record.stays), record.source.name)
    else -> resources.getString(R.string.settings_xfer_done_kept, record.source.name)
}

@Composable
internal fun waitingText(reason: PauseReason, targetName: String): String = waitingText(LocalResources.current, reason, targetName)

@Composable
internal fun stoppedText(record: TransferRecord): String = stoppedText(LocalResources.current, record)

@Composable
internal fun doneTitle(record: TransferRecord): String = doneTitle(LocalResources.current, record)

@Composable
internal fun doneBody(record: TransferRecord): String = doneBody(LocalResources.current, record)
