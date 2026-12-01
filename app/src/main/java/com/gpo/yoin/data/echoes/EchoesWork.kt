package com.gpo.yoin.data.echoes

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.gpo.yoin.YoinApplication
import java.time.Duration
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException

/**
 * 回响 / Echoes' background work (docs/design.md › 回响):
 *
 * - **Midnight** ([EchoesMidnightWorker]): a minute past local midnight the day's echoes are computed again and
 *   kept ([EchoesSnapshotStore]); each run books the next. Booked again each time the app starts, so a changed
 *   time zone turns the day at its own midnight from then on.
 * - **Release dates** ([LibraryAlbumDateWorker]): once a day, on an unmetered network with the battery not low,
 *   the account in use's library dates are read again ([LibraryAlbumDateBackfill]); the first run fills them.
 */
object EchoesWork {
    private const val MIDNIGHT = "echoes-midnight"
    private const val DATES = "echoes-library-dates"

    /** The app came up: book both jobs. */
    fun start(context: Context) {
        runCatching {
            scheduleMidnight(context)
            scheduleLibraryDates(context)
        }.onFailure { Log.w(TAG, "Echoes work not booked", it) }
    }

    /** How long from [now] until a minute past the next local midnight. */
    fun untilNextDay(now: ZonedDateTime): Duration {
        val next = now.toLocalDate().plusDays(1).atStartOfDay(now.zone).plusMinutes(1)
        return Duration.between(now, next)
    }

    fun scheduleMidnight(context: Context, now: ZonedDateTime = ZonedDateTime.now()) {
        val request = OneTimeWorkRequestBuilder<EchoesMidnightWorker>()
            .setInitialDelay(untilNextDay(now).toMillis(), TimeUnit.MILLISECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(MIDNIGHT, ExistingWorkPolicy.REPLACE, request)
    }

    fun scheduleLibraryDates(context: Context) {
        val request = PeriodicWorkRequestBuilder<LibraryAlbumDateWorker>(1, TimeUnit.DAYS)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.UNMETERED)
                    .setRequiresBatteryNotLow(true)
                    .build(),
            )
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(DATES, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    internal const val TAG = "EchoesWork"
}

/** A minute past midnight: today's echoes computed and kept, tomorrow's run booked. */
class EchoesMidnightWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as YoinApplication).container
        try {
            container.echoesSnapshots.refresh()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            Log.w(EchoesWork.TAG, "Echoes precompute failed", error)
        }
        EchoesWork.scheduleMidnight(applicationContext)
        return Result.success()
    }
}

/** The account in use's library release dates read again (the first run fills them). */
class LibraryAlbumDateWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as YoinApplication).container
        val source = container.repository.awaitActiveSource(SOURCE_WAIT_MS) ?: return Result.success()
        val profileId = container.profileManager.activeProfileId.value ?: return Result.success()
        return try {
            val outcome = container.libraryAlbumDateBackfill.fill(profileId, source)
            Log.i(EchoesWork.TAG, "Library dates for $profileId: $outcome")
            Result.success()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            Log.w(EchoesWork.TAG, "Library dates stopped", error)
            if (runAttemptCount < MAX_RETRIES) Result.retry() else Result.success()
        }
    }

    private companion object {
        const val SOURCE_WAIT_MS = 15_000L
        const val MAX_RETRIES = 2
    }
}
