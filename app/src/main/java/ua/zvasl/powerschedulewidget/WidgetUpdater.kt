package ua.zvasl.powerschedulewidget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.app.PendingIntent
import android.content.Intent
import android.content.Context
import android.widget.RemoteViews

object WidgetUpdater {
    const val ACTION_TODAY = "ua.zvasl.powerschedulewidget.SHOW_TODAY"
    const val ACTION_TOMORROW = "ua.zvasl.powerschedulewidget.SHOW_TOMORROW"

    fun render(context: Context, data: ScheduleData?, error: String? = null) {
        val manager = AppWidgetManager.getInstance(context)
        val ids = manager.getAppWidgetIds(ComponentName(context, PowerScheduleWidgetProvider::class.java))
        ids.forEach { id -> renderOne(context, manager, id, data, error) }
    }

    fun renderOne(context: Context, manager: AppWidgetManager, id: Int, data: ScheduleData?, error: String? = null) {
        val prefs = SecureStore.prefs(context)
        val tomorrow = prefs.getBoolean("widget_${id}_tomorrow", false)
        val views = RemoteViews(context.packageName, R.layout.widget_schedule)
        val openIntent = PendingIntent.getActivity(
            context, id, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_root, openIntent)
        views.setOnClickPendingIntent(R.id.widget_today, actionIntent(context, id, ACTION_TODAY))
        views.setOnClickPendingIntent(R.id.widget_tomorrow, actionIntent(context, id, ACTION_TOMORROW))

        if (data != null) {
            views.setTextViewText(R.id.widget_queue, "${data.region.uppercase()} · ЧЕРГА ${data.queue}")
            if (tomorrow) {
                views.setTextViewText(R.id.widget_status, if (data.tomorrowPublished) "ГРАФІК НА ЗАВТРА" else "ЩЕ НЕ ОПУБЛІКОВАНО")
                views.setTextColor(R.id.widget_status, 0xFFFFD166.toInt())
                val list = data.tomorrowIntervals
                views.setTextViewText(
                    R.id.widget_intervals,
                    if (!data.tomorrowPublished) "Графік на завтра ще не опублікований."
                    else if (list.isEmpty()) "За опублікованим графіком відключень немає."
                    else list.joinToString("\n") { "•  $it" }
                )
                views.setTextColor(R.id.widget_today, 0xFF9EA3AD.toInt())
                views.setTextColor(R.id.widget_tomorrow, 0xFFFFFFFF.toInt())
                views.setInt(R.id.widget_today, "setBackgroundColor", 0xFF191C22.toInt())
                views.setInt(R.id.widget_tomorrow, "setBackgroundColor", 0xFF343943.toInt())
            } else {
                views.setTextViewText(R.id.widget_status, if (data.isOffNow) "НЕМАЄ СВІТЛА" else "Є СВІТЛО")
                views.setTextColor(R.id.widget_status, if (data.isOffNow) 0xFFFF5B62.toInt() else 0xFF53D58A.toInt())
                views.setTextViewText(
                    R.id.widget_intervals,
                    if (data.todayIntervals.isEmpty()) "Сьогодні відключень за графіком немає."
                    else data.todayIntervals.joinToString("\n") { "•  $it" }
                )
                views.setTextColor(R.id.widget_today, 0xFFFFFFFF.toInt())
                views.setTextColor(R.id.widget_tomorrow, 0xFF9EA3AD.toInt())
                views.setInt(R.id.widget_today, "setBackgroundColor", 0xFF343943.toInt())
                views.setInt(R.id.widget_tomorrow, "setBackgroundColor", 0xFF191C22.toInt())
            }
            views.setTextViewText(R.id.widget_updated, "Оновлено: ${data.updatedAt.ifBlank { "час не вказано" }} · ${data.source}")
        } else {
            views.setTextViewText(R.id.widget_queue, "ГРАФІК ВІДКЛЮЧЕНЬ")
            views.setTextViewText(R.id.widget_status, error ?: "НЕМАЄ ДАНИХ")
            views.setTextColor(R.id.widget_status, 0xFFFFD166.toInt())
            views.setTextViewText(R.id.widget_intervals, "Відкрийте застосунок і перевірте ключ та інтернет.")
            views.setTextViewText(R.id.widget_updated, "")
        }
        manager.updateAppWidget(id, views)
    }

    private fun actionIntent(context: Context, id: Int, action: String): PendingIntent {
        val intent = Intent(context, PowerScheduleWidgetProvider::class.java).apply {
            this.action = action
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        }
        return PendingIntent.getBroadcast(
            context, id * 31 + if (action == ACTION_TODAY) 1 else 2, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}