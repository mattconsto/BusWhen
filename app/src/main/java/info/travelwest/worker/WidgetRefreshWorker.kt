package info.travelwest.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import info.travelwest.AppConstants
import info.travelwest.data.repository.AppGraph
import info.travelwest.widget.TravelWestWidgetReceiver
import info.travelwest.widget.TravelWestWidgetUpdater
import java.util.concurrent.TimeUnit

/** Periodically refreshes RTI for stops used by widgets, then redraws them from cache. */
class WidgetRefreshWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result =
        runCatching {
            val repository = AppGraph.repository(applicationContext)
            val preferences = AppGraph.widgetPreferences(applicationContext)
            val manager = android.appwidget.AppWidgetManager.getInstance(applicationContext)
            val ids =
                manager.getAppWidgetIds(
                    android.content.ComponentName(applicationContext, TravelWestWidgetReceiver::class.java),
                )
            val stopCodes = ids.flatMap { preferences.getStopIds(it) }.distinct()
            if (stopCodes.isEmpty()) {
                TravelWestWidgetReceiver.cancelTicks(applicationContext)
                return@runCatching Result.success()
            }
            // Departure data only; live bus positions and timetables are never fetched here.
            // cachedBoard() ignores persisted timetable rows from past days, so the widget
            // rolls over at midnight without any extra API request.
            repository.refreshWidgetStops(stopCodes)
            AppGraph.appPreferences(applicationContext).setLastWidgetDataRefresh(System.currentTimeMillis())
            TravelWestWidgetUpdater.updateAll(applicationContext)
            Result.success()
        }.getOrElse { Result.retry() }

    companion object {
        private const val WORK_NAME = "widget_arrivals_refresh"

        /** One-off refresh requested by the widget's minute tick. */
        fun enqueueNow(context: Context) {
            val request = OneTimeWorkRequestBuilder<WidgetRefreshWorker>().build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                "widget_refresh_now",
                ExistingWorkPolicy.KEEP,
                request,
            )
        }

        fun ensureScheduled(context: Context) {
            val request =
                PeriodicWorkRequestBuilder<WidgetRefreshWorker>(
                    AppConstants.WIDGET_REFRESH_MINUTES,
                    TimeUnit.MINUTES,
                )
                    .setConstraints(
                        Constraints.Builder()
                            .setRequiredNetworkType(NetworkType.CONNECTED)
                            .build(),
                    )
                    .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request,
            )
        }
    }
}
