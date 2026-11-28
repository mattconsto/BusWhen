package uk.consto.buswhen.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import uk.consto.buswhen.data.local.NaptanInterval
import uk.consto.buswhen.data.repository.AppGraph
import java.util.concurrent.TimeUnit

/** Imports bundled stops on first run, then checks the configured interval for changes. */
class NaptanSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result =
        runCatching {
            val repository = AppGraph.repository(applicationContext)
            repository.initialize()
            repository.syncNaptanFromNetwork()
            Result.success()
        }.getOrElse { Result.retry() }

    companion object {
        private const val WORK_NAME = "naptan_weekly_sync"

        suspend fun ensureScheduled(context: Context) {
            val manager = WorkManager.getInstance(context)
            val interval = AppGraph.appPreferences(context).getNaptanIntervalOnce()
            if (interval == NaptanInterval.NEVER) {
                manager.cancelUniqueWork(WORK_NAME)
                return
            }
            val request =
                PeriodicWorkRequestBuilder<NaptanSyncWorker>(
                    interval.days,
                    TimeUnit.DAYS,
                )
                    .setConstraints(
                        Constraints.Builder()
                            .setRequiredNetworkType(NetworkType.CONNECTED)
                            .build(),
                    )
                    .build()
            manager.enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request,
            )
        }
    }
}
