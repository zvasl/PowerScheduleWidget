package ua.zvasl.powerschedulewidget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.app.PendingIntent
import android.content.Intent
import android.content.Context
import android.view.View
import android.widget.RemoteViews
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

object WidgetUpdater {
    const val ACTION_TODAY = "ua.zvasl.powerschedulewidget.SHOW_TODAY"
    const val ACTION_TOMORROW = "ua.zvasl.powerschedulewidget.SHOW_TOMORROW"
    const val ACTION_REFRESH = "ua.zvasl.powerschedulewidget.REFRESH"

    fun render(context: Context, data: ScheduleData?, error: String? = null) {
        val manager = AppWidgetManager.getInstance(context)
        val ids = manager.getAppWidgetIds(ComponentName(context, PowerScheduleWidgetProvider::class.java))
        ids.forEach { id -> renderOne(context, manager, id, data, error) }
    }

    fun renderOne(context: Context, manager: AppWidgetManager, id: Int, data: ScheduleData?, error: String? = null) {
        val tomorrow = SecureStore.prefs(context).getBoolean("widget_${id}_tomorrow", false)
        val widgetOptions = manager.getAppWidgetOptions(id)
        val minWidthDp = widgetOptions.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
        val widgetLayout = if (minWidthDp in 1 until 260) {
            R.layout.widget_schedule_compact
        } else {
            R.layout.widget_schedule
        }
        val views = RemoteViews(context.packageName, widgetLayout)
        val openIntent = PendingIntent.getActivity(
            context, id, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_settings_button, openIntent)
        views.setOnClickPendingIntent(R.id.widget_today, actionIntent(context, id, ACTION_TODAY))
        views.setOnClickPendingIntent(R.id.widget_tomorrow, actionIntent(context, id, ACTION_TOMORROW))
        views.setOnClickPendingIntent(R.id.widget_refresh_button, actionIntent(context, id, ACTION_REFRESH))
        val minHeightDp = widgetOptions.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)
        if (minHeightDp > minWidthDp) {
            views.setTextViewText(R.id.widget_refresh_button, "↻")
            views.setTextViewTextSize(R.id.widget_refresh_button, android.util.TypedValue.COMPLEX_UNIT_SP, 24f)
            views.setTextColor(R.id.widget_refresh_button, 0xFFFFE066.toInt())
            views.setInt(R.id.widget_refresh_button, "setBackgroundColor", android.graphics.Color.TRANSPARENT)
            views.setViewPadding(R.id.widget_refresh_button, 0, 0, 0, 0)
        }

        if (data == null) {
            views.setTextViewText(R.id.widget_region, "Перевірте підключення")
            views.setTextViewText(R.id.widget_queue, "Lapka")
            views.setTextViewText(R.id.widget_day_title, "Графік відключень")
            views.setTextViewText(R.id.widget_status, "НЕМАЄ ДАНИХ")
            views.setTextColor(R.id.widget_status, 0xFFFFD166.toInt())
            views.setTextViewText(R.id.widget_status_subtitle, error ?: "Відкрийте застосунок для перевірки")
            views.setTextViewText(R.id.widget_status_icon, "!")
            views.setInt(R.id.widget_status_icon, "setBackgroundResource", R.drawable.widget_status_circle_yellow)
            views.removeAllViews(R.id.widget_interval_container)
            views.setViewVisibility(R.id.widget_interval_container, View.GONE)
            views.setViewVisibility(R.id.widget_intervals, View.VISIBLE)
            views.setTextViewText(R.id.widget_intervals, "Оновіть дані в застосунку.")
            views.setTextViewText(R.id.widget_updated, "Оновлення не виконано")
        } else {
            views.setTextViewText(R.id.widget_region, data.region)
            views.setTextViewText(R.id.widget_queue, "Черга ${data.queue}")
            val date = LocalDate.now().plusDays(if (tomorrow) 1 else 0)
                .format(DateTimeFormatter.ofPattern("d MMMM", Locale("uk")))
            views.setTextViewText(R.id.widget_day_title, (if (tomorrow) "Завтра" else "Сьогодні") + " • " + date)

            if (tomorrow) {
                views.setTextViewText(R.id.widget_status, if (data.tomorrowPublished) "ГРАФІК НА ЗАВТРА" else "НЕ ОПУБЛІКОВАНО")
                views.setTextColor(R.id.widget_status, 0xFFFFD166.toInt())
                views.setTextViewText(R.id.widget_status_subtitle,
                    if (data.tomorrowPublished) "Опублікований графік" else "Очікуємо на графік")
                views.setTextViewText(R.id.widget_status_icon, "↗")
                views.setInt(R.id.widget_status_icon, "setBackgroundResource", R.drawable.widget_status_circle_yellow)
            } else {
                views.setTextViewText(R.id.widget_status, if (data.isOffNow) "НЕМАЄ СВІТЛА" else "Є СВІТЛО")
                views.setTextColor(R.id.widget_status, if (data.isOffNow) 0xFFFF5B62.toInt() else 0xFF53D58A.toInt())
                views.setTextViewText(R.id.widget_status_subtitle, if (data.isOffNow) "Зараз світла немає" else "Зараз світло є")
                views.setTextViewText(R.id.widget_status_icon, if (data.isOffNow) "×" else "✓")
                views.setInt(R.id.widget_status_icon, "setBackgroundResource", if (data.isOffNow) R.drawable.widget_status_circle_red else R.drawable.widget_status_circle)
            }

            val intervals = if (tomorrow) data.tomorrowIntervals else data.todayIntervals
            val showIntervals = !tomorrow || data.tomorrowPublished
            views.removeAllViews(R.id.widget_interval_container)
            if (!showIntervals) {
                views.setViewVisibility(R.id.widget_interval_container, View.GONE)
                views.setViewVisibility(R.id.widget_intervals, View.VISIBLE)
                views.setTextViewText(R.id.widget_intervals, "Графік на завтра ще не опублікований.")
            } else if (intervals.isEmpty()) {
                views.setViewVisibility(R.id.widget_interval_container, View.GONE)
                views.setViewVisibility(R.id.widget_intervals, View.VISIBLE)
                views.setTextViewText(R.id.widget_intervals, "Відключень за графіком немає")
            } else {
                views.setViewVisibility(R.id.widget_intervals, View.GONE)
                views.setViewVisibility(R.id.widget_interval_container, View.VISIBLE)
                intervals.forEach { interval ->
                    val pill = RemoteViews(context.packageName, R.layout.widget_interval_item)
                    pill.setTextViewText(R.id.widget_interval_text, interval)
                    views.addView(R.id.widget_interval_container, pill)
                }
            }
            views.setTextViewText(R.id.widget_updated, "◷ Оновлено: ${data.updatedAt.ifBlank { "час не вказано" }}")
        }

        if (tomorrow) {
            views.setTextColor(R.id.widget_today, 0xFF9EA3AD.toInt())
            views.setTextColor(R.id.widget_tomorrow, 0xFFFFFFFF.toInt())
            views.setInt(R.id.widget_today, "setBackgroundResource", R.drawable.widget_tabs_bg)
            views.setInt(R.id.widget_tomorrow, "setBackgroundResource", R.drawable.widget_tab_active)
        } else {
            views.setTextColor(R.id.widget_today, 0xFFFFFFFF.toInt())
            views.setTextColor(R.id.widget_tomorrow, 0xFF9EA3AD.toInt())
            views.setInt(R.id.widget_today, "setBackgroundResource", R.drawable.widget_tab_active)
            views.setInt(R.id.widget_tomorrow, "setBackgroundResource", R.drawable.widget_tabs_bg)
        }
        manager.updateAppWidget(id, views)
    }

    private fun actionIntent(context: Context, id: Int, action: String): PendingIntent {
        val intent = Intent(context, PowerScheduleWidgetProvider::class.java).apply {
            this.action = action
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        }
        return PendingIntent.getBroadcast(
            context, id * 31 + when (action) {
                ACTION_TODAY -> 1
                ACTION_TOMORROW -> 2
                else -> 3
            }, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}