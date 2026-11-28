package info.travelwest.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import info.travelwest.AppConstants
import info.travelwest.data.repository.AppGraph
import info.travelwest.worker.WidgetRefreshWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

class TravelWestWidgetReceiver : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        manager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        super.onUpdate(context, manager, appWidgetIds)
        scheduleTicks(context)
        WidgetUpdateScope.launch { WidgetRenderer.update(context, appWidgetIds) }
    }

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        scheduleTicks(context)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        cancelTicks(context)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        manager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        super.onAppWidgetOptionsChanged(context, manager, appWidgetId, newOptions)
        WidgetUpdateScope.launch { WidgetRenderer.update(context, intArrayOf(appWidgetId)) }
    }

    override fun onDeleted(
        context: Context,
        appWidgetIds: IntArray,
    ) {
        super.onDeleted(context, appWidgetIds)
        runBlocking {
            val preferences = AppGraph.widgetPreferences(context)
            appWidgetIds.forEach { preferences.clearWidget(it) }
        }
    }

    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        super.onReceive(context, intent)
        val action = intent.action ?: return
        if (!hasValidToken(context, intent, action)) return
        when (action) {
            ACTION_TICK -> onTick(context)
            ACTION_REFRESH -> onManualRefresh(context, intent)
            Intent.ACTION_BOOT_COMPLETED -> scheduleTicks(context)
            ACTION_NEXT, ACTION_PREVIOUS -> onNavigate(context, intent, action)
        }
    }

    private fun hasValidToken(
        context: Context,
        intent: Intent,
        action: String,
    ): Boolean {
        if (action !in PRIVATE_ACTIONS) return true
        val expected =
            runBlocking {
                AppGraph.appPreferences(context).getOrCreateWidgetActionToken()
            }
        return intent.getStringExtra(EXTRA_TOKEN) == expected
    }

    private fun onNavigate(
        context: Context,
        intent: Intent,
        action: String,
    ) {
        val appWidgetId =
            intent.getIntExtra(
                AppWidgetManager.EXTRA_APPWIDGET_ID,
                AppWidgetManager.INVALID_APPWIDGET_ID,
            )
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return
        WidgetUpdateScope.launch {
            val preferences = AppGraph.widgetPreferences(context)
            val stops = preferences.getStopIds(appWidgetId)
            if (stops.isEmpty()) return@launch
            val current = preferences.getCurrentIndex(appWidgetId)
            val step = if (action == ACTION_NEXT) 1 else -1
            val loop = preferences.getLoopForWidget(appWidgetId)
            val next =
                if (loop) {
                    ((current + step) % stops.size + stops.size) % stops.size
                } else {
                    (current + step).coerceIn(0, stops.lastIndex)
                }
            preferences.setCurrentIndex(appWidgetId, next)
            WidgetRenderer.update(context, intArrayOf(appWidgetId))
        }
    }

    private fun onTick(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        val ids =
            manager.getAppWidgetIds(
                ComponentName(context, TravelWestWidgetReceiver::class.java),
            )
        // Nothing to do when no widget is on the home screen.
        if (ids.isEmpty()) {
            cancelTicks(context)
            return
        }
        val power = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        // No need to redraw or fetch while the screen is off.
        if (power != null && !power.isInteractive) return

        WidgetUpdateScope.launch {
            // Redraw from cache once a minute while the widget is visible.
            WidgetRenderer.update(context, ids)

            val prefs = AppGraph.appPreferences(context)
            val intervalMinutes = prefs.getArrivalRefreshMinutesOnce()
            if (intervalMinutes == 0) return@launch
            val last = prefs.getLastWidgetDataRefreshOnce()
            val due = last == null || System.currentTimeMillis() - last >= intervalMinutes * AppConstants.MINUTE_MS
            if (due) WidgetRefreshWorker.enqueueNow(context)
        }
    }

    private fun onManualRefresh(
        context: Context,
        intent: Intent,
    ) {
        val appWidgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return
        WidgetUpdateScope.launch {
            val preferences = AppGraph.widgetPreferences(context)
            val stops = preferences.getStopIds(appWidgetId)
            val currentCode = stops.getOrNull(preferences.getCurrentIndex(appWidgetId))
            if (currentCode != null) {
                // Fetch live data directly so the tap always triggers a network refresh.
                val refreshed =
                    runCatching {
                        AppGraph.repository(context).refreshArrivals(currentCode, force = true)
                    }.getOrNull()?.isSuccess == true
                if (refreshed) {
                    AppGraph.appPreferences(context).setLastWidgetDataRefresh(System.currentTimeMillis())
                }
            }
            WidgetRenderer.update(context, intArrayOf(appWidgetId))
        }
    }

    companion object {
        const val ACTION_NEXT = "info.travelwest.widget.NEXT_STOP"
        const val ACTION_PREVIOUS = "info.travelwest.widget.PREVIOUS_STOP"
        const val ACTION_TICK = "info.travelwest.widget.TICK"
        const val ACTION_REFRESH = "info.travelwest.widget.REFRESH_DATA"
        const val EXTRA_TOKEN = "info.travelwest.widget.TOKEN"
        private val PRIVATE_ACTIONS =
            setOf(
                ACTION_TICK,
                ACTION_REFRESH,
                ACTION_NEXT,
                ACTION_PREVIOUS,
            )
        private const val TICK_REQUEST_CODE = 9001

        fun scheduleTicks(context: Context) {
            val alarm = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val intent =
                tokenize(
                    context,
                    Intent(context, TravelWestWidgetReceiver::class.java).apply {
                        action = ACTION_TICK
                    },
                )
            val pending =
                PendingIntent.getBroadcast(
                    context,
                    TICK_REQUEST_CODE,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            // Non-wakeup: ticks only while the device is awake (i.e. widget potentially visible).
            alarm.setInexactRepeating(
                AlarmManager.ELAPSED_REALTIME,
                SystemClock.elapsedRealtime() + AppConstants.WIDGET_TICK_INTERVAL_MS,
                AppConstants.WIDGET_TICK_INTERVAL_MS,
                pending,
            )
        }

        fun cancelTicks(context: Context) {
            val alarm = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val intent =
                tokenize(
                    context,
                    Intent(context, TravelWestWidgetReceiver::class.java).apply {
                        action = ACTION_TICK
                    },
                )
            val pending =
                PendingIntent.getBroadcast(
                    context,
                    TICK_REQUEST_CODE,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            alarm.cancel(pending)
        }

        fun tokenize(
            context: Context,
            intent: Intent,
        ): Intent {
            val token = runBlocking { AppGraph.appPreferences(context).getOrCreateWidgetActionToken() }
            return intent.putExtra(EXTRA_TOKEN, token)
        }
    }
}

/** Entry point used by the app and worker when cached arrivals change. */
object TravelWestWidgetUpdater {
    suspend fun updateAll(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        val ids = manager.getAppWidgetIds(ComponentName(context, TravelWestWidgetReceiver::class.java))
        WidgetRenderer.update(context, ids)
    }

    suspend fun update(
        context: Context,
        appWidgetId: Int,
    ) = WidgetRenderer.update(context, intArrayOf(appWidgetId))
}

internal object WidgetUpdateScope : CoroutineScope by CoroutineScope(Dispatchers.IO)
