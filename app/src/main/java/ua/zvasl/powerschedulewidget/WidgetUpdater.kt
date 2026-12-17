package ua.zvasl.powerschedulewidget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.app.PendingIntent
import android.content.Intent
import android.content.Context
import android.widget.RemoteViews

object WidgetUpdater {
    fun render(context: Context, data: ScheduleData?, error: String? = null) {
        val manager = AppWidgetManager.getInstance(context)
        val ids = manager.getAppWidgetIds(ComponentName(context, PowerScheduleWidgetProvider::class.java))
        val prefs = SecureStore.prefs(context)
        val queue = prefs.getString("queue_id", "3.1") ?: "3.1"
        ids.forEach { id ->
            val views = RemoteViews(context.packageName, R.layout.widget_schedule)
            val openIntent = PendingIntent.getActivity(context, id, Intent(context, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            views.setOnClickPendingIntent(R.id.widget_root, openIntent)
            views.setTextViewText(R.id.widget_queue, "Черга $queue · Тернопільська область")
            if (data != null) {
                views.setTextViewText(R.id.widget_status, if (data.isOffNow) "НЕМАЄ СВІТЛА" else "Є СВІТЛО")
                views.setTextColor(R.id.widget_status, if (data.isOffNow) 0xFFFF5B62.toInt() else 0xFF53D58A.toInt())
                views.setTextViewText(R.id.widget_intervals, if (data.todayIntervals.isEmpty()) "Сьогодні відключень за графіком немає" else data.todayIntervals.joinToString("\n"))
                views.setTextViewText(R.id.widget_updated, "Оновлено: ${data.updatedAt.ifBlank { "щойно" }} · ${data.source}")
            } else {
                views.setTextViewText(R.id.widget_status, error ?: "Немає даних")
                views.setTextColor(R.id.widget_status, 0xFFFFD166.toInt())
                views.setTextViewText(R.id.widget_intervals, "Відкрийте застосунок і перевірте налаштування API.")
                views.setTextViewText(R.id.widget_updated, "")
            }
            manager.updateAppWidget(id, views)
        }
    }
}
