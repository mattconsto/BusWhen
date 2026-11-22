package info.travelwest.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.PowerManager
import android.os.SystemClock
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.View
import android.widget.RemoteViews
import info.travelwest.MainActivity
import info.travelwest.R
import info.travelwest.data.api.formatRelativeTime
import info.travelwest.data.repository.AppGraph
import info.travelwest.data.repository.TravelRepository
import info.travelwest.worker.WidgetRefreshWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.util.Locale

class TravelWestWidgetReceiver : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        super.onUpdate(context, manager, appWidgetIds)
        scheduleTicks(context)
        WidgetUpdateScope.launch {
            WidgetRenderer.update(context, appWidgetIds)
            syncSecondTicks(context)
        }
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

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        runBlocking {
            val preferences = AppGraph.widgetPreferences(context)
            appWidgetIds.forEach { preferences.clearWidget(it) }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val action = intent.action ?: return
        if (action == ACTION_TICK) {
            onTick(context)
            return
        }
        if (action == ACTION_TICK_SECONDS) {
            // Non-wakeup alarms pause while the screen sleeps; also guard here so a
            // widget that is not on screen never triggers redraw work.
            val power = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            if (power != null && !power.isInteractive) return
            val ids = AppWidgetManager.getInstance(context).getAppWidgetIds(
                ComponentName(context, TravelWestWidgetReceiver::class.java),
            )
            if (ids.isEmpty()) {
                cancelTicks(context)
            } else {
                WidgetUpdateScope.launch {
                    WidgetRenderer.update(context, ids)
                    // Keep the per-second chain going only while data is still fresh.
                    syncSecondTicks(context)
                }
            }
            return
        }
        if (action == ACTION_REFRESH) {
            onManualRefresh(context, intent)
            return
        }
        if (action == Intent.ACTION_BOOT_COMPLETED) {
            scheduleTicks(context)
            return
        }
        if (action != ACTION_NEXT && action != ACTION_PREVIOUS) return
        val appWidgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return
        WidgetUpdateScope.launch {
            val preferences = AppGraph.widgetPreferences(context)
            val stops = preferences.getStopIds(appWidgetId)
            if (stops.isEmpty()) return@launch
            val current = preferences.getCurrentIndex(appWidgetId)
            val step = if (action == ACTION_NEXT) 1 else -1
            val next = ((current + step) % stops.size + stops.size) % stops.size
            preferences.setCurrentIndex(appWidgetId, next)
            WidgetRenderer.update(context, intArrayOf(appWidgetId))
        }
    }

    private fun onTick(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        val ids = manager.getAppWidgetIds(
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
            // Redraw from cache: recomputes countdowns and "x s ago".
            WidgetRenderer.update(context, ids)
            syncSecondTicks(context)

            val prefs = AppGraph.appPreferences(context)
            val intervalMinutes = prefs.getArrivalRefreshMinutesOnce()
            if (intervalMinutes == 0) return@launch
            val last = prefs.getLastWidgetDataRefreshOnce()
            val due = last == null || System.currentTimeMillis() - last >= intervalMinutes * 60_000L
            if (due) WidgetRefreshWorker.enqueueNow(context)
        }
    }

    private fun onManualRefresh(context: Context, intent: Intent) {
        val appWidgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return
        WidgetUpdateScope.launch {
            val preferences = AppGraph.widgetPreferences(context)
            val stops = preferences.getStopIds(appWidgetId)
            val currentCode = stops.getOrNull(preferences.getCurrentIndex(appWidgetId))
            val age = currentCode?.let { AppGraph.repository(context).cachedBoard(it).fetchedAt }
                ?.let { System.currentTimeMillis() - it }
            // Only request fresh data when it is more than a minute old.
            if (age == null || age > 60_000L) WidgetRefreshWorker.enqueueNow(context)
            WidgetRenderer.update(context, intArrayOf(appWidgetId))
        }
    }

    companion object {
        const val ACTION_NEXT = "info.travelwest.widget.NEXT_STOP"
        const val ACTION_PREVIOUS = "info.travelwest.widget.PREVIOUS_STOP"
        const val ACTION_TICK = "info.travelwest.widget.TICK"
        const val ACTION_TICK_SECONDS = "info.travelwest.widget.TICK_SECONDS"
        const val ACTION_REFRESH = "info.travelwest.widget.REFRESH_DATA"
        private const val TICK_REQUEST_CODE = 9001
        private const val SECOND_TICK_REQUEST_CODE = 9002
        private const val TICK_INTERVAL_MS = 60_000L
        private const val SECOND_TICK_INTERVAL_MS = 1_000L

        fun scheduleTicks(context: Context) {
            val alarm = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val intent = Intent(context, TravelWestWidgetReceiver::class.java).apply { action = ACTION_TICK }
            val pending = PendingIntent.getBroadcast(
                context,
                TICK_REQUEST_CODE,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            // Non-wakeup: ticks only while the device is awake (i.e. widget potentially visible).
            alarm.setInexactRepeating(
                AlarmManager.ELAPSED_REALTIME,
                SystemClock.elapsedRealtime() + TICK_INTERVAL_MS,
                TICK_INTERVAL_MS,
                pending,
            )
        }

        fun cancelTicks(context: Context) {
            val alarm = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val intent = Intent(context, TravelWestWidgetReceiver::class.java).apply { action = ACTION_TICK }
            val pending = PendingIntent.getBroadcast(
                context,
                TICK_REQUEST_CODE,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            alarm.cancel(pending)
            cancelSecondTicks(context)
        }

        private fun secondTickPending(context: Context): PendingIntent {
            val intent = Intent(context, TravelWestWidgetReceiver::class.java).apply {
                action = ACTION_TICK_SECONDS
            }
            return PendingIntent.getBroadcast(
                context,
                SECOND_TICK_REQUEST_CODE,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        /**
         * Android clamps setInexactRepeating() intervals below one minute, so use a
         * short-window one-shot alarm and reschedule it from each tick instead.
         * setWindow() is inexact (no SCHEDULE_EXACT_ALARM permission needed) but the
         * small window makes it fire close to every second.
         */
        private fun scheduleNextSecondTick(context: Context) {
            val alarm = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            alarm.setWindow(
                AlarmManager.ELAPSED_REALTIME,
                SystemClock.elapsedRealtime() + SECOND_TICK_INTERVAL_MS,
                250L,
                secondTickPending(context),
            )
        }

        fun cancelSecondTicks(context: Context) {
            val alarm = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            alarm.cancel(secondTickPending(context))
        }

        /** Keeps the 1-second redraw alive only while any widget's data is under a minute old. */
        suspend fun syncSecondTicks(context: Context) {
            val repository = AppGraph.repository(context)
            val preferences = AppGraph.widgetPreferences(context)
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, TravelWestWidgetReceiver::class.java))
            val hasFreshData = ids.any { id ->
                val code = preferences.getStopIds(id).getOrNull(preferences.getCurrentIndex(id))
                code != null && System.currentTimeMillis() - repository.cachedBoard(code).fetchedAt < 60_000L
            }
            if (hasFreshData) scheduleNextSecondTick(context) else cancelSecondTicks(context)
        }
    }
}

/** Entry point used by the app and worker when cached arrivals change. */
object TravelWestWidgetUpdater {
    suspend fun updateAll(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        val ids = manager.getAppWidgetIds(ComponentName(context, TravelWestWidgetReceiver::class.java))
        WidgetRenderer.update(context, ids)
        TravelWestWidgetReceiver.syncSecondTicks(context)
    }

    suspend fun update(context: Context, appWidgetId: Int) {
        WidgetRenderer.update(context, intArrayOf(appWidgetId))
        TravelWestWidgetReceiver.syncSecondTicks(context)
    }
}

private object WidgetUpdateScope : CoroutineScope by CoroutineScope(Dispatchers.IO)

private object WidgetRenderer {
    suspend fun update(context: Context, ids: IntArray) {
        if (ids.isEmpty()) return
        val manager = AppWidgetManager.getInstance(context)
        val repository = AppGraph.repository(context)
        val preferences = AppGraph.widgetPreferences(context)
        val showCancelled = AppGraph.appPreferences(context).getShowCancelledBusesOnce()
        ids.forEach { id ->
            val stops = preferences.getStopIds(id)
            val index = preferences.getCurrentIndex(id).coerceIn(0, (stops.size - 1).coerceAtLeast(0))
            val currentCode = stops.getOrNull(index)
            val board = currentCode?.let { repository.cachedBoard(it) }?.let { raw ->
                if (showCancelled) raw else raw.copy(arrivals = raw.arrivals.filterNot { it.isCancelled })
            }
            val colorMode = preferences.getColorMode(id)
            val opacity = preferences.getOpacity(id)
            manager.updateAppWidget(
                id,
                build(context, id, currentCode, board, colorMode, opacity, stops.size > 1),
            )
        }
    }

    private fun build(
        context: Context,
        appWidgetId: Int,
        stopCode: String?,
        board: info.travelwest.data.model.StopArrivals?,
        colorMode: String,
        opacity: Int,
        hasMultipleStops: Boolean,
    ): RemoteViews {
        val isDark = when (colorMode.lowercase(Locale.ROOT)) {
            "dark" -> true
            "light" -> false
            else -> {
                val flags = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
                flags == Configuration.UI_MODE_NIGHT_YES
            }
        }
        val alpha = when (opacity) {
            0 -> 0
            50 -> 128
            100 -> 254
            else -> ((opacity.coerceIn(0, 100) / 100f) * 254).toInt()
        }
        val rgb = if (isDark) 0x0B1F52 else 0xF0F5FC
        val backgroundColor = (alpha shl 24) or (rgb and 0x00FFFFFF)
        val titleColor = if (isDark) Color.WHITE else Color.parseColor("#0B1F52")
        val subtitleColor = if (isDark) Color.parseColor("#C2D8FC") else Color.parseColor("#3B5B88")

        return RemoteViews(context.packageName, R.layout.widget_layout).apply {
            setInt(android.R.id.background, "setBackgroundColor", backgroundColor)

            setTextViewText(R.id.widget_title, board?.stopName ?: stopCode ?: context.getString(R.string.app_name))
            setTextColor(R.id.widget_title, titleColor)
            setCharSequence(R.id.widget_metrics, "setText", metrics(board))
            setTextColor(R.id.widget_metrics, subtitleColor)
            setTextViewText(
                R.id.widget_updated,
                board?.fetchedAt?.let { formatRelativeTime(it) } ?: "No data yet",
            )
            setTextColor(R.id.widget_updated, subtitleColor)

            setViewVisibility(
                R.id.widget_arrow_left,
                if (hasMultipleStops) View.VISIBLE else View.GONE,
            )
            setViewVisibility(
                R.id.widget_arrow_right,
                if (hasMultipleStops) View.VISIBLE else View.GONE,
            )
            if (hasMultipleStops) {
                setOnClickPendingIntent(
                    R.id.widget_arrow_left,
                    navigationIntent(context, appWidgetId, TravelWestWidgetReceiver.ACTION_PREVIOUS),
                )
                setOnClickPendingIntent(
                    R.id.widget_arrow_right,
                    navigationIntent(context, appWidgetId, TravelWestWidgetReceiver.ACTION_NEXT),
                )
            }
            setOnClickPendingIntent(R.id.widget_refresh, refreshIntent(context, appWidgetId))

            val openIntent = stopCode?.let { openStopIntent(context, appWidgetId, it) }
                ?: openAppIntent(context, appWidgetId)
            setOnClickPendingIntent(android.R.id.background, openIntent)
        }
    }

    private fun metrics(board: info.travelwest.data.model.StopArrivals?): CharSequence {
        val arrivals = board?.arrivals.orEmpty()
        if (arrivals.isEmpty()) return "No arrivals reported"
        val maxLines = 4
        val text = StringBuilder()
        arrivals.take(maxLines).forEachIndexed { index, arrival ->
            if (index > 0) text.append('\n')
            text.append(arrival.widgetLabel)
        }
        val spanned = SpannableString(text.toString())
        var offset = 0
        arrivals.take(maxLines).forEachIndexed { index, arrival ->
            val label = arrival.widgetLabel
            if (arrival.isLate) {
                val end = offset + label.length
                spanned.setSpan(ForegroundColorSpan(Color.parseColor("#FF5252")), offset, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                spanned.setSpan(StyleSpan(Typeface.BOLD), offset, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            offset += label.length + if (index < arrivals.take(maxLines).lastIndex) 1 else 0
        }
        return spanned
    }

    private fun navigationIntent(context: Context, id: Int, action: String): PendingIntent {
        val intent = Intent(context, TravelWestWidgetReceiver::class.java).apply {
            this.action = action
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        }
        val requestCode = id * 2 + if (action == TravelWestWidgetReceiver.ACTION_NEXT) 1 else 0
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun refreshIntent(context: Context, id: Int): PendingIntent {
        val intent = Intent(context, TravelWestWidgetReceiver::class.java).apply {
            action = TravelWestWidgetReceiver.ACTION_REFRESH
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        }
        return PendingIntent.getBroadcast(
            context,
            id * 3 + 2,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun openStopIntent(context: Context, id: Int, stopCode: String): PendingIntent =
        PendingIntent.getActivity(
            context,
            id,
            Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_STOP_CODE, stopCode),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun openAppIntent(context: Context, id: Int): PendingIntent =
        PendingIntent.getActivity(
            context,
            id,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
}
