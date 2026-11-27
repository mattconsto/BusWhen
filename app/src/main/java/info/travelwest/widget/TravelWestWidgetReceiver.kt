package info.travelwest.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import info.travelwest.AppConstants
import info.travelwest.MainActivity
import info.travelwest.R
import info.travelwest.data.repository.AppGraph
import info.travelwest.ui.util.fitWidgetText
import info.travelwest.worker.WidgetRefreshWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.util.Locale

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
                        AppGraph.repository(context).refreshArrivals(currentCode)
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

private val widgetTimeFormat =
    java.time.format.DateTimeFormatter.ofPattern(AppConstants.TIME_FORMAT)
        .withZone(java.time.ZoneId.systemDefault())

private const val WIDGET_PADDING_DP = 10
private const val WIDGET_ARROW_DP = 24
private const val WIDGET_TIME_COLUMN_DP = 56
private const val WIDGET_LINE_COLUMN_DP = 12
private const val WIDGET_MAX_ROWS = 21
private const val WIDGET_ROW_HEIGHT_DP = 20
private const val WIDGET_CHROME_DP = 68
private const val MIN_TEXT_WIDTH_DP = 40

private object WidgetUpdateScope : CoroutineScope by CoroutineScope(Dispatchers.IO)

private object WidgetRenderer {
    suspend fun update(
        context: Context,
        ids: IntArray,
    ) {
        if (ids.isEmpty()) return
        val manager = AppWidgetManager.getInstance(context)
        val repository = AppGraph.repository(context)
        val preferences = AppGraph.widgetPreferences(context)
        val appPreferences = AppGraph.appPreferences(context)
        val showCancelled = appPreferences.getShowCancelledBusesOnce()
        val showTerminating = appPreferences.getShowTerminatingBusesOnce()
        ids.forEach { id ->
            val widgetOptions = runCatching { manager.getAppWidgetOptions(id) }.getOrDefault(Bundle.EMPTY)
            val widgetWidthDp = widgetOptions.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
            val widgetHeightDp = widgetOptions.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
            val stops = preferences.getStopIds(id)
            val index = preferences.getCurrentIndex(id).coerceIn(0, (stops.size - 1).coerceAtLeast(0))
            val currentCode = stops.getOrNull(index)
            val board =
                currentCode?.let { repository.cachedBoard(it, todayOnly = true) }?.let { raw ->
                    raw.copy(
                        arrivals =
                            raw.arrivals.filter { arrival ->
                                (showCancelled || !arrival.isCancelled) &&
                                    (showTerminating || !arrival.terminatesHere)
                            },
                    )
                }
            val colorMode = preferences.getColorMode(id)
            val opacity = preferences.getOpacity(id)
            val loop = preferences.getLoopForWidget(id)
            val canGoPrev = stops.size > 1 && (loop || index > 0)
            val canGoNext = stops.size > 1 && (loop || index < stops.lastIndex)
            manager.updateAppWidget(
                id,
                build(
                    context,
                    WidgetRenderRequest(
                        appWidgetId = id,
                        stopCode = currentCode,
                        board = board,
                        options =
                            WidgetRenderOptions(
                                colorMode = colorMode,
                                opacity = opacity,
                                canGoPrev = canGoPrev,
                                canGoNext = canGoNext,
                                widthDp = widgetWidthDp,
                                heightDp = widgetHeightDp,
                            ),
                    ),
                ),
            )
        }
    }

    private data class WidgetRenderOptions(
        val colorMode: String,
        val opacity: Int,
        val canGoPrev: Boolean,
        val canGoNext: Boolean,
        val widthDp: Int,
        val heightDp: Int,
    )

    private data class WidgetRenderRequest(
        val appWidgetId: Int,
        val stopCode: String?,
        val board: info.travelwest.data.model.StopArrivals?,
        val options: WidgetRenderOptions,
    )

    /** All derived styling for one render, computed once from the host size and preferences. */
    private class WidgetRenderStyle(
        context: Context,
        options: WidgetRenderOptions,
    ) {
        val canGoPrev = options.canGoPrev
        val canGoNext = options.canGoNext
        private val colorMode = options.colorMode
        private val opacity = options.opacity
        private val widthDp = options.widthDp
        private val heightDp = options.heightDp

        // A single cell row is ~54dp tall — the header and footer alone don't fit.
        val short = heightDp in 1..70
        val compact = widthDp > 0 && widthDp <= 150
        private val density = context.resources.displayMetrics.density
        val titleSp = if (compact) 11f else 13f
        val rowSp = if (compact) 9f else 11f
        private val footerSp = if (compact) 7f else 9f
        private val backgroundColor: Int
        private val titleColor: Int
        private val subtitleColor: Int
        private val titleWidthPx: Float
        private val labelWidthPx: Float
        private val updatedWidthPx: Float
        private val titleMeasure: (String) -> Float
        private val labelMeasure: (String) -> Float
        private val footerMeasure: (String) -> Float
        val maxRows: Int

        init {
            val isDark =
                when (colorMode.lowercase(Locale.ROOT)) {
                    "dark" -> true
                    "light" -> false
                    else -> {
                        val flags = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
                        flags == Configuration.UI_MODE_NIGHT_YES
                    }
                }
            // 0% draws no background at all; otherwise keep One UI's blur-friendly 1..254.
            val alpha =
                when (opacity) {
                    0 -> 0
                    100 -> 254
                    else -> ((opacity.coerceIn(0, 100) / 100f) * 254).toInt().coerceIn(1, 254)
                }
            val rgb = if (isDark) 0x0B1F52 else 0xF0F5FC
            backgroundColor = (alpha shl 24) or (rgb and 0x00FFFFFF)
            titleColor = if (isDark) Color.WHITE else Color.parseColor("#0B1F52")
            subtitleColor = if (isDark) Color.parseColor("#C2D8FC") else Color.parseColor("#3B5B88")

            titleMeasure = measureAt(context, titleSp)
            labelMeasure = measureAt(context, rowSp)
            footerMeasure = measureAt(context, footerSp)

            // If the launcher gives us no size, keep full text rather than guessing small.
            val knownWidth = widthDp > 0
            // The title shares its row with whichever arrows are visible.
            val visibleArrows = (if (canGoPrev) 1 else 0) + (if (canGoNext) 1 else 0)
            titleWidthPx =
                if (knownWidth) {
                    (widthDp - WIDGET_PADDING_DP * 2 - visibleArrows * WIDGET_ARROW_DP)
                        .coerceAtLeast(MIN_TEXT_WIDTH_DP) * density
                } else {
                    Float.MAX_VALUE
                }
            // Destination sits between the line number and the right-aligned time.
            labelWidthPx =
                if (knownWidth) {
                    (widthDp - WIDGET_PADDING_DP * 2 - WIDGET_TIME_COLUMN_DP - WIDGET_LINE_COLUMN_DP)
                        .coerceAtLeast(MIN_TEXT_WIDTH_DP) * density
                } else {
                    Float.MAX_VALUE
                }
            updatedWidthPx =
                if (knownWidth) {
                    (widthDp - WIDGET_PADDING_DP * 2 - 24).coerceAtLeast(MIN_TEXT_WIDTH_DP) * density
                } else {
                    Float.MAX_VALUE
                }
            val roomForRows = if (heightDp > 0) heightDp - WIDGET_CHROME_DP else Int.MAX_VALUE
            maxRows = (roomForRows / WIDGET_ROW_HEIGHT_DP).coerceIn(1, WIDGET_MAX_ROWS)
        }

        private fun measureAt(
            context: Context,
            textSizeSp: Float,
        ): (String) -> Float {
            val paint =
                Paint().apply {
                    textSize =
                        TypedValue.applyDimension(
                            TypedValue.COMPLEX_UNIT_SP,
                            textSizeSp,
                            context.resources.displayMetrics,
                        )
                }
            return { text -> paint.measureText(text) }
        }

        fun applyTheme(views: RemoteViews) {
            views.setInt(android.R.id.background, "setBackgroundColor", backgroundColor)
            if (compact) {
                views.setTextViewTextSize(R.id.widget_title, TypedValue.COMPLEX_UNIT_SP, titleSp)
                views.setTextViewTextSize(R.id.widget_no_arrivals, TypedValue.COMPLEX_UNIT_SP, rowSp)
                views.setTextViewTextSize(R.id.widget_updated, TypedValue.COMPLEX_UNIT_SP, footerSp)
            }
        }

        fun applyTitle(
            views: RemoteViews,
            context: Context,
            board: info.travelwest.data.model.StopArrivals?,
            stopCode: String?,
        ) {
            views.setTextViewText(
                R.id.widget_title,
                fitWidgetText(
                    board?.stopName ?: stopCode ?: context.getString(R.string.app_name),
                    titleWidthPx,
                    titleMeasure,
                ),
            )
            views.setTextColor(R.id.widget_title, titleColor)
        }

        fun applyArrivals(
            views: RemoteViews,
            context: Context,
            board: info.travelwest.data.model.StopArrivals?,
        ) {
            val arrivals = board?.arrivals.orEmpty().take(maxRows)
            views.setViewVisibility(
                R.id.widget_no_arrivals,
                if (arrivals.isEmpty()) View.VISIBLE else View.GONE,
            )
            views.setTextColor(R.id.widget_no_arrivals, subtitleColor)
            views.setViewVisibility(
                R.id.widget_arrivals,
                if (arrivals.isEmpty()) View.GONE else View.VISIBLE,
            )
            views.setViewVisibility(
                R.id.widget_spacer,
                if (arrivals.isEmpty()) View.GONE else View.VISIBLE,
            )
            if (short) {
                applyShortArrival(views, arrivals.firstOrNull())
            } else {
                applyArrivalRows(views, context, arrivals)
            }
        }

        private fun applyShortArrival(
            views: RemoteViews,
            arrival: info.travelwest.data.model.ArrivalInfo?,
        ) {
            // Match the three arrival columns' fixed 9sp exactly.
            views.setTextViewTextSize(R.id.widget_no_arrivals, TypedValue.COMPLEX_UNIT_SP, 9f)
            val color = if (arrival?.isLate == true) Color.parseColor("#FF5252") else subtitleColor
            val headsign =
                arrival?.headsign?.ifBlank { if (arrival.isTimetabled) "Timetabled" else "" }.orEmpty()
            val time = arrivalTime(arrival)
            views.setTextViewText(R.id.widget_short_line, arrival?.lineName ?: "")
            views.setTextViewText(R.id.widget_short_dest, fitWidgetText(headsign, labelWidthPx, labelMeasure))
            views.setTextViewText(R.id.widget_short_time, time)
            listOf(R.id.widget_short_line, R.id.widget_short_dest, R.id.widget_short_time)
                .forEach { views.setTextColor(it, color) }
            views.setViewVisibility(
                R.id.widget_short_row,
                if (arrival == null) View.GONE else View.VISIBLE,
            )
        }

        private fun applyArrivalRows(
            views: RemoteViews,
            context: Context,
            arrivals: List<info.travelwest.data.model.ArrivalInfo>,
        ) {
            fun ids(prefix: String) =
                (0 until WIDGET_MAX_ROWS).map {
                    context.resources.getIdentifier("widget_arrival_${prefix}_$it", "id", context.packageName)
                }.toIntArray()
            val rowIds = ids("row")
            val lineIds = ids("line")
            val destIds = ids("dest")
            val timeIds = ids("time")
            // Apply the same size to every slot, including hidden ones, so rows never
            // inherit different sizes from the layout when the widget grows.
            listOf(lineIds, destIds, timeIds).forEach { group ->
                group.forEach { views.setTextViewTextSize(it, TypedValue.COMPLEX_UNIT_SP, rowSp) }
            }
            rowIds.forEachIndexed { index, rowId ->
                if (index < arrivals.size) {
                    val arrival = arrivals[index]
                    val headsign =
                        arrival.headsign.ifBlank { if (arrival.isTimetabled) "Timetabled" else "" }
                    val destination = fitWidgetText(headsign, labelWidthPx, labelMeasure)
                    val color = if (arrival.isLate) Color.parseColor("#FF5252") else subtitleColor
                    views.setViewVisibility(rowId, View.VISIBLE)
                    views.setTextViewText(lineIds[index], arrival.lineName.ifBlank { "?" })
                    views.setTextViewText(destIds[index], destination)
                    views.setTextViewText(timeIds[index], arrivalTime(arrival))
                    views.setTextColor(lineIds[index], color)
                    views.setTextColor(destIds[index], color)
                    views.setTextColor(timeIds[index], color)
                } else {
                    views.setViewVisibility(rowId, View.GONE)
                }
            }
        }

        private fun arrivalTime(arrival: info.travelwest.data.model.ArrivalInfo?): String =
            if (arrival?.isCancelled == true) {
                "Cancelled"
            } else {
                arrival?.countdownTargetEpochMs?.let {
                    widgetTimeFormat.format(java.time.Instant.ofEpochMilli(it))
                } ?: "—"
            }

        fun applyFooter(
            views: RemoteViews,
            board: info.travelwest.data.model.StopArrivals?,
        ) {
            val fetchedTime =
                board?.fetchedAt?.let { widgetTimeFormat.format(java.time.Instant.ofEpochMilli(it)) }
            val updatedText =
                when {
                    fetchedTime == null -> "No data yet"
                    else -> {
                        val full = "Updated $fetchedTime"
                        if (footerMeasure(full) + 8 * density <= updatedWidthPx) full else fetchedTime
                    }
                }
            views.setTextViewText(R.id.widget_updated, updatedText)
            views.setTextColor(R.id.widget_updated, subtitleColor)
        }
    }

    private fun build(
        context: Context,
        request: WidgetRenderRequest,
    ): RemoteViews {
        val options = request.options
        val style = WidgetRenderStyle(context, options)
        return RemoteViews(
            context.packageName,
            if (style.short) R.layout.widget_layout_short else R.layout.widget_layout,
        ).apply {
            style.applyTheme(this)
            style.applyTitle(this, context, request.board, request.stopCode)
            style.applyArrivals(this, context, request.board)
            style.applyFooter(this, request.board)
            applyIntents(this, context, request.appWidgetId, request.stopCode, style)
        }
    }

    private fun applyIntents(
        views: RemoteViews,
        context: Context,
        appWidgetId: Int,
        stopCode: String?,
        style: WidgetRenderStyle,
    ) {
        views.setViewVisibility(
            R.id.widget_arrow_left,
            if (style.canGoPrev) View.VISIBLE else View.GONE,
        )
        views.setViewVisibility(
            R.id.widget_arrow_right,
            if (style.canGoNext) View.VISIBLE else View.GONE,
        )
        if (style.canGoPrev) {
            views.setOnClickPendingIntent(
                R.id.widget_arrow_left,
                navigationIntent(context, appWidgetId, TravelWestWidgetReceiver.ACTION_PREVIOUS),
            )
        }
        if (style.canGoNext) {
            views.setOnClickPendingIntent(
                R.id.widget_arrow_right,
                navigationIntent(context, appWidgetId, TravelWestWidgetReceiver.ACTION_NEXT),
            )
        }
        views.setOnClickPendingIntent(R.id.widget_refresh, refreshIntent(context, appWidgetId))
        val openIntent =
            stopCode?.let { openStopIntent(context, appWidgetId, it) }
                ?: openAppIntent(context, appWidgetId)
        views.setOnClickPendingIntent(android.R.id.background, openIntent)
    }

    private fun navigationIntent(
        context: Context,
        id: Int,
        action: String,
    ): PendingIntent {
        val intent =
            TravelWestWidgetReceiver.tokenize(
                context,
                Intent(context, TravelWestWidgetReceiver::class.java).apply {
                    this.action = action
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                },
            )
        val requestCode = id * 2 + if (action == TravelWestWidgetReceiver.ACTION_NEXT) 1 else 0
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun refreshIntent(
        context: Context,
        id: Int,
    ): PendingIntent {
        val intent =
            TravelWestWidgetReceiver.tokenize(
                context,
                Intent(context, TravelWestWidgetReceiver::class.java).apply {
                    action = TravelWestWidgetReceiver.ACTION_REFRESH
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                },
            )
        return PendingIntent.getBroadcast(
            context,
            id * 3 + 2,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun openStopIntent(
        context: Context,
        id: Int,
        stopCode: String,
    ): PendingIntent =
        PendingIntent.getActivity(
            context,
            id,
            Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_STOP_CODE, stopCode),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun openAppIntent(
        context: Context,
        id: Int,
    ): PendingIntent =
        PendingIntent.getActivity(
            context,
            id,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
}
