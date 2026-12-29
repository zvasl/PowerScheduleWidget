package ua.zvasl.powerschedulewidget

import android.content.Intent
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import android.text.SpannableString
import android.text.Spanned
import android.text.style.TypefaceSpan
import java.time.LocalTime
import java.time.format.DateTimeFormatter

object IntervalFilter {
    private val rangePattern = Regex("""(\d{2}:\d{2})\s*[–—-]\s*(\d{2}:\d{2})""")

    fun activeToday(intervals: List<String>, now: LocalTime = LocalTime.now()): List<String> {
        return intervals.filter { interval ->
            val match = rangePattern.find(interval) ?: return@filter true
            val end = try {
                LocalTime.parse(match.groupValues[2], DateTimeFormatter.ofPattern("HH:mm"))
            } catch (_: Exception) {
                return@filter true
            }
            end.isAfter(now)
        }
    }

    fun firstActiveIndex(intervals: List<String>, now: LocalTime = LocalTime.now()): Int {
        if (intervals.isEmpty()) return 0
        val formatter = DateTimeFormatter.ofPattern("HH:mm")
        val firstUpcoming = intervals.indexOfFirst { interval ->
            val match = rangePattern.find(interval) ?: return@indexOfFirst true
            val end = try {
                LocalTime.parse(match.groupValues[2], formatter)
            } catch (_: Exception) {
                return@indexOfFirst true
            }
            end.isAfter(now)
        }
        // Keep the final two scheduled intervals visible as the automatic-scroll limit.
        val lastAllowedStart = (intervals.size - 2).coerceAtLeast(0)
        val target = if (firstUpcoming >= 0) firstUpcoming else lastAllowedStart
        return target.coerceAtMost(lastAllowedStart)
    }
}

class ScheduleIntervalService : RemoteViewsService() {
    override fun onCreate() {
        super.onCreate()
        WidgetTrace.log(applicationContext, "REMOTE_SERVICE_CREATE", "service=ScheduleIntervalService")
    }

    override fun onGetViewFactory(intent: Intent): RemoteViewsService.RemoteViewsFactory {
        val id = intent.getIntExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID, -1)
        WidgetTrace.log(applicationContext, "REMOTE_FACTORY_REQUEST", "widget=$id; uri=${intent.data}")
        return ScheduleIntervalFactory(applicationContext, intent)
    }

    override fun onDestroy() {
        WidgetTrace.log(applicationContext, "REMOTE_SERVICE_DESTROY", "service=ScheduleIntervalService")
        super.onDestroy()
    }
}

private class ScheduleIntervalFactory(
    private val context: android.content.Context,
    private val intent: Intent
) : RemoteViewsService.RemoteViewsFactory {
    private val appWidgetId = intent.getIntExtra(
        android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID,
        android.appwidget.AppWidgetManager.INVALID_APPWIDGET_ID
    )
    private var intervals: List<String> = emptyList()
    private var design2 = false
    private var compact = false
    private var scale = 1f

    override fun onCreate() = WidgetTrace.log(context, "REMOTE_FACTORY_CREATE", "widget=$appWidgetId")

    override fun onDataSetChanged() {
        val traceStarted = android.os.SystemClock.elapsedRealtime()
        WidgetTrace.log(context, "REMOTE_DATASET_BEGIN", "widget=$appWidgetId")
        // The adapter intent is intentionally stable, so read the latest state from
        // local preferences/cache whenever Android asks the factory to refresh.
        val prefs = SecureStore.prefs(context)
        val tomorrow = prefs.getBoolean("widget_${appWidgetId}_tomorrow", false)
        // In per-widget mode each widget must read intervals from its own queue cache.
        // Using the global cache here leaves the previous queue's rows visible after switching.
        val perWidget = prefs.getBoolean("per_widget_queue_enabled", false)
        val data = if (perWidget) {
            ScheduleRepository.cached(context, WidgetUpdater.widgetQueue(context, appWidgetId))
        } else {
            ScheduleRepository.cached(context)
        }
        intervals = when {
            data == null -> emptyList()
            tomorrow && !data.tomorrowPublished -> emptyList()
            tomorrow -> data.tomorrowIntervals
            else -> data.todayIntervals
        }

        val design = prefs.getString("widget_design", "design1") ?: "design1"
        design2 = design == "design2"
        val options = android.appwidget.AppWidgetManager.getInstance(context).getAppWidgetOptions(appWidgetId)
        val minWidthDp = options.getInt(android.appwidget.AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
        compact = minWidthDp in 1 until 260
        val sourceId = data?.sourceId ?: ScheduleRepository.source(context)
        scale = prefs.getInt("${design}_scale_intervals", 100).coerceIn(25, 200) / 100f
        WidgetTrace.log(context, "REMOTE_DATASET_DONE", "widget=$appWidgetId; rows=${intervals.size}; elapsed_ms=${android.os.SystemClock.elapsedRealtime() - traceStarted}")
    }

    override fun onDestroy() {
        WidgetTrace.log(context, "REMOTE_FACTORY_DESTROY", "widget=$appWidgetId")
        intervals = emptyList()
    }

    override fun getCount(): Int = intervals.size

    override fun getViewAt(position: Int): RemoteViews? {
        val traceStarted = android.os.SystemClock.elapsedRealtime()
        val interval = intervals.getOrNull(position) ?: return null
        val layout = if (design2) R.layout.widget_interval_item_design2 else R.layout.widget_interval_item
        val row = RemoteViews(context.packageName, layout)
        val baseSize = if (design2) {
            if (compact) 15f else 18f
        } else {
            13f
        }
        val prefix = "${position + 1}."
        val numberedInterval = SpannableString("$prefix $interval").apply {
            setSpan(TypefaceSpan("monospace"), 0, prefix.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        row.setTextViewText(R.id.widget_interval_text, numberedInterval)
        row.setTextViewTextSize(R.id.widget_interval_text, android.util.TypedValue.COMPLEX_UNIT_SP, baseSize * scale)
        WidgetTrace.log(context, "REMOTE_GET_VIEW", "widget=$appWidgetId; position=$position; elapsed_ms=${android.os.SystemClock.elapsedRealtime() - traceStarted}")
        return row
    }

    override fun getLoadingView(): RemoteViews? = null
    override fun getViewTypeCount(): Int = 1
    override fun getItemId(position: Int): Long = position.toLong()
    override fun hasStableIds(): Boolean = true
}
