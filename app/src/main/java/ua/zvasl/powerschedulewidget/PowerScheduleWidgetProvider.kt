package ua.zvasl.powerschedulewidget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

class PowerScheduleWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val cached = ScheduleRepository.cached(context)
        ids.forEach { WidgetUpdater.renderOne(context, manager, it, cached, if (cached == null) "Завантажуємо перші дані…" else null) }
        ScheduleRefreshWorker.enqueue(context)
        ScheduleRefreshWorker.runNow(context)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        manager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        super.onAppWidgetOptionsChanged(context, manager, appWidgetId, newOptions)
        val cached = ScheduleRepository.cached(context)
        WidgetUpdater.renderOne(
            context,
            manager,
            appWidgetId,
            cached,
            if (cached == null) "Завантажуємо перші дані…" else null
        )
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            WidgetUpdater.ACTION_TODAY, WidgetUpdater.ACTION_TOMORROW -> {
                val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
                if (id != AppWidgetManager.INVALID_APPWIDGET_ID) {
                    SecureStore.prefs(context).edit()
                        .putBoolean("widget_${id}_tomorrow", intent.action == WidgetUpdater.ACTION_TOMORROW)
                        .apply()
                    ScheduleRefreshWorker.runNow(context)
                }
            }
            WidgetUpdater.ACTION_REFRESH -> ScheduleRefreshWorker.runNow(context)
        }
    }

    override fun onEnabled(context: Context) {
        ScheduleRefreshWorker.enqueue(context)
        ScheduleRefreshWorker.runNow(context)
    }

    override fun onDisabled(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork("power_schedule_refresh")
    }
}

class ScheduleRefreshWorker(
    context: Context,
    params: androidx.work.WorkerParameters
) : androidx.work.CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        val data = ScheduleRepository.fetch(applicationContext)
        WidgetUpdater.render(applicationContext, data)
        Result.success()
    } catch (e: Exception) {
        val cached = ScheduleRepository.cached(applicationContext)
        if (cached != null) {
            WidgetUpdater.render(applicationContext, cached)
        } else {
            WidgetUpdater.render(applicationContext, null, e.message ?: "Не вдалося оновити графік")
        }
        Result.retry()
    }

    companion object {
        fun enqueue(context: Context) {
            val minutes = SecureStore.prefs(context).getInt("refresh_minutes", 30).coerceIn(15, 120)
            val request = PeriodicWorkRequestBuilder<ScheduleRefreshWorker>(minutes.toLong(), TimeUnit.MINUTES).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "power_schedule_refresh", ExistingPeriodicWorkPolicy.UPDATE, request
            )
        }

        fun runNow(context: Context) {
            val request = androidx.work.OneTimeWorkRequestBuilder<ScheduleRefreshWorker>().build()
            WorkManager.getInstance(context).enqueue(request)
        }
    }
}