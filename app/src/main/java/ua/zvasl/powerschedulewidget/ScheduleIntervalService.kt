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
    override fun onGetViewFactory(intent: Intent): RemoteViewsService.RemoteViewsFactory {
        return ScheduleIntervalFactory(applicationContext, intent)
    }
}

private class ScheduleIntervalFactory(
    private val context: android.content.Context,
    private val intent: Intent
) : RemoteViewsService.RemoteViewsFactory {
    private var intervals: List<String> = emptyList()
    private val tomorrow = intent.getBooleanExtra("tomorrow", false)
    private val design2 = intent.getBooleanExtra("design2", false)
    private val compact = intent.getBooleanExtra("compact", false)
    private val scale = intent.getFloatExtra("interval_scale", 1f)

    override fun onCreate() = Unit

    override fun onDataSetChanged() {
        intervals = intent.getStringArrayListExtra("intervals").orEmpty()
    }

    override fun onDestroy() {
        intervals = emptyList()
    }

    override fun getCount(): Int = intervals.size

    override fun getViewAt(position: Int): RemoteViews? {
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
        return row
    }

    override fun getLoadingView(): RemoteViews? = null
    override fun getViewTypeCount(): Int = 1
    override fun getItemId(position: Int): Long = position.toLong()
    override fun hasStableIds(): Boolean = true
}
