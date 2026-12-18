package ua.zvasl.powerschedulewidget

import android.content.Intent
import android.view.View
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
        val lastAllowedStart = (intervals.size - 2).coerceAtLeast(0)
        val target = if (firstUpcoming >= 0) firstUpcoming else lastAllowedStart
        return target.coerceAtMost(lastAllowedStart)
    }
}

class ScheduleIntervalService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsService.RemoteViewsFactory =
        ScheduleIntervalFactory(applicationContext, intent)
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

    override fun onCreate() = Unit

    override fun onDataSetChanged() {
        val prefs = SecureStore.prefs(context)
        val tomorrow = prefs.getBoolean("widget_${appWidgetId}_tomorrow", false)
        val data = ScheduleRepository.cached(context)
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
        scale = prefs.getInt("${design}_scale_intervals", 100).coerceIn(25, 150) / 100f
    }

    override fun onDestroy() { intervals = emptyList() }

    // Pages overlap by one interval: [1,2], [2,3], [3,4]...
    // This lets automatic advancement move exactly one interval at a time.
    override fun getCount(): Int = if (intervals.isEmpty()) 0 else maxOf(1, intervals.size - 1)

    override fun getViewAt(position: Int): RemoteViews? {
        if (position !in 0 until getCount()) return null
        val layout = if (design2) R.layout.widget_interval_page_design2 else R.layout.widget_interval_page
        val page = RemoteViews(context.packageName, layout)
        val baseSize = if (design2) { if (compact) 15f else 18f } else 13f
        for (slot in 0..1) {
            val intervalIndex = position + slot
            val textId = if (slot == 0) R.id.widget_interval_text_1 else R.id.widget_interval_text_2
            val interval = intervals.getOrNull(intervalIndex)
            if (interval == null) {
                page.setViewVisibility(textId, View.GONE)
            } else {
                val prefix = "${intervalIndex + 1}."
                val numbered = SpannableString("$prefix $interval").apply {
                    setSpan(TypefaceSpan("monospace"), 0, prefix.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                page.setTextViewText(textId, numbered)
                page.setTextViewTextSize(textId, android.util.TypedValue.COMPLEX_UNIT_SP, baseSize * scale)
                page.setViewVisibility(textId, View.VISIBLE)
            }
        }
        return page
    }

    override fun getLoadingView(): RemoteViews? = null
    override fun getViewTypeCount(): Int = 1
    override fun getItemId(position: Int): Long = position.toLong()
    override fun hasStableIds(): Boolean = true
}