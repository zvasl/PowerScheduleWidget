package ua.zvasl.powerschedulewidget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.os.Bundle

/**
 * Handles widget taps through a direct Activity PendingIntent.
 * This avoids relying on custom broadcast delivery from the launcher.
 */
class WidgetActionActivity : Activity() {
    companion object {
        const val EXTRA_ACTION = "ua.zvasl.powerschedulewidget.WIDGET_ACTION"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            val widgetId = intent.getIntExtra(
                AppWidgetManager.EXTRA_APPWIDGET_ID,
                AppWidgetManager.INVALID_APPWIDGET_ID
            )
            if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return

            val action = intent.getStringExtra(EXTRA_ACTION) ?: return
            UpdateHistory.diagnostic(this, "WIDGET ACTION: Activity отримала натискання; widget=$widgetId; action=$action")
            val prefs = SecureStore.prefs(this)
            when (action) {
                WidgetUpdater.ACTION_TODAY ->
                    prefs.edit().putBoolean("widget_${widgetId}_tomorrow", false).apply()
                WidgetUpdater.ACTION_TOMORROW ->
                    prefs.edit().putBoolean("widget_${widgetId}_tomorrow", true).apply()
            }

            val manager = AppWidgetManager.getInstance(this)
            val perWidget = prefs.getBoolean("per_widget_queue_enabled", false)
            val cached = if (perWidget) {
                ScheduleRepository.cached(this, WidgetUpdater.widgetQueue(this, widgetId))
            } else {
                ScheduleRepository.cached(this)
            }
            WidgetUpdater.renderOne(
                this, manager, widgetId, cached,
                if (cached == null) "Завантажуємо перші дані…" else null
            )

            if (action == WidgetUpdater.ACTION_REFRESH &&
                prefs.getBoolean("manual_refresh_enabled", true)
            ) {
                ScheduleRefreshWorker.runNow(this, "widget_action_refresh")
            }
        } finally {
            finish()
        }
    }
}
