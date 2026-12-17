package ua.zvasl.powerschedulewidget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

class PowerScheduleWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        WidgetUpdater.render(context, null, "Оновлюємо графік…")
        ScheduleRefreshWorker.enqueue(context)
        ScheduleRefreshWorker.runNow(context)
    }

    override fun onEnabled(context: Context) {
        ScheduleRefreshWorker.enqueue(context)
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
        WidgetUpdater.render(applicationContext, null, e.message ?: "Не вдалося оновити графік")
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
