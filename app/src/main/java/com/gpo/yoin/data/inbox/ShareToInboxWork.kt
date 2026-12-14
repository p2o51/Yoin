package com.gpo.yoin.data.inbox

import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.gpo.yoin.YoinApplication
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException

/**
 * Share to Yoin's read in the background (YOI-46): links kept in the Inbox but not read yet (the share came in
 * offline, or the process went before the read ended) are read once the network is there. Booked with each
 * share, a little after it, so the read the share starts at once usually has it done by then and this finds
 * nothing left.
 */
object ShareToInboxWork {
    private const val NAME = "inbox-shared-links"
    private const val TAG = "ShareToInboxWork"
    private const val DELAY_SECONDS = 20L

    /** Books the read; never throws (no WorkManager in a test, say). */
    fun schedule(context: Context) {
        runCatching {
            val request = OneTimeWorkRequestBuilder<ShareToInboxWorker>()
                .setInitialDelay(DELAY_SECONDS, TimeUnit.SECONDS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(NAME, ExistingWorkPolicy.REPLACE, request)
        }.onFailure { Log.w(TAG, "Shared-link read not booked", it) }
    }

    internal fun log(message: String, error: Throwable? = null) {
        if (error == null) Log.i(TAG, message) else Log.w(TAG, message, error)
    }
}

/** Reads the Inbox's shared links still without a title; tries a few times while some stay unread. */
class ShareToInboxWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as YoinApplication).container
        return try {
            val left = container.shareToInbox.enrichPendingNow(force = true)
            ShareToInboxWork.log("Shared links read; $left still unread")
            if (left > 0 && runAttemptCount < MAX_RETRIES) Result.retry() else Result.success()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            ShareToInboxWork.log("Shared-link read stopped", error)
            if (runAttemptCount < MAX_RETRIES) Result.retry() else Result.success()
        }
    }

    private companion object {
        const val MAX_RETRIES = 3
    }
}
