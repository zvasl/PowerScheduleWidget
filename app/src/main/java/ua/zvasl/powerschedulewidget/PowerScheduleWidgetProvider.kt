package ua.zvasl.powerschedulewidget

import android.appwidget.AppWidgetManager
import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.pm.PackageManager
import android.os.Build
import androidx.work.workDataOf
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit
import java.time.Duration
import java.time.LocalTime
import java.time.format.DateTimeFormatter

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

                    // Негайно показуємо вибрану вкладку з кешу, не чекаючи мережі.
                    val manager = AppWidgetManager.getInstance(context)
                    val cached = ScheduleRepository.cached(context)
                    WidgetUpdater.renderOne(
                        context,
                        manager,
                        id,
                        cached,
                        if (cached == null) "Завантажуємо перші дані…" else null
                    )
                    // Паралельно запускаємо отримання свіжих даних із Lapka API.
                    ScheduleRefreshWorker.runNow(context)
                }
            }
            WidgetUpdater.ACTION_REFRESH -> {
                val id = intent.getIntExtra(
                    AppWidgetManager.EXTRA_APPWIDGET_ID,
                    AppWidgetManager.INVALID_APPWIDGET_ID
                )
                if (id != AppWidgetManager.INVALID_APPWIDGET_ID) {
                    // Reset the list immediately from cache; the worker will replace it with fresh API data.
                    val cached = ScheduleRepository.cached(context)
                    WidgetUpdater.renderOne(
                        context,
                        AppWidgetManager.getInstance(context),
                        id,
                        cached,
                        if (cached == null) "Завантажуємо перші дані…" else null
                    )
                }
                ScheduleRefreshWorker.runNow(context)
            }
        }
    }

    override fun onEnabled(context: Context) {
        ScheduleRefreshWorker.enqueue(context)
        ScheduleRefreshWorker.runNow(context)
    }

    override fun onDisabled(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork("power_schedule_refresh")
        WorkManager.getInstance(context).cancelUniqueWork("power_schedule_boundary_refresh")
    }
}

class WidgetScrollWorker(
    context: Context,
    params: androidx.work.WorkerParameters
) : androidx.work.Worker(context, params) {
    override fun doWork(): Result {
        val id = inputData.getInt("app_widget_id", AppWidgetManager.INVALID_APPWIDGET_ID)
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) return Result.success()

        val manager = AppWidgetManager.getInstance(applicationContext)
        val data = ScheduleRepository.cached(applicationContext) ?: return Result.success()
        if (SecureStore.prefs(applicationContext).getBoolean("widget_${id}_tomorrow", false)) {
            return Result.success()
        }

        val options = manager.getAppWidgetOptions(id)
        val minWidthDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
        val compact = minWidthDp in 1 until 260
        val design2 = (SecureStore.prefs(applicationContext).getString("widget_design", "design1") ?: "design1") == "design2"
        val layout = when {
            design2 && compact -> R.layout.widget_schedule_compact_design2
            design2 -> R.layout.widget_schedule_design2
            compact -> R.layout.widget_schedule_compact
            else -> R.layout.widget_schedule
        }

        if (data.todayIntervals.isEmpty()) return Result.success()
        val position = IntervalFilter.firstActiveIndex(data.todayIntervals)
        val scrollUpdate = android.widget.RemoteViews(applicationContext.packageName, layout).apply {
            setScrollPosition(R.id.widget_interval_list, position)
        }
        manager.partiallyUpdateAppWidget(id, scrollUpdate)
        return Result.success()
    }
}

class ScheduleRefreshWorker(
    context: Context,
    params: androidx.work.WorkerParameters
) : androidx.work.CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        val previous = ScheduleRepository.cached(applicationContext)
        val data = ScheduleRepository.fetch(applicationContext)
        if (inputData.getBoolean("automatic_update", false) &&
            SecureStore.prefs(applicationContext).getBoolean("notifications_enabled", true) &&
            previous != null && scheduleChanged(previous, data)
        ) {
            notifyScheduleChanged(data)
        }
        WidgetUpdater.render(applicationContext, data)
        scheduleNextBoundary(applicationContext, data)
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

    private fun scheduleNextBoundary(context: Context, data: ScheduleData) {
        val now = LocalTime.now()
        val pattern = Regex("""(\d{2}:\d{2})\s*[–—-]\s*(\d{2}:\d{2})""")
        val nextDelay = data.todayIntervals.flatMap { interval ->
            val match = pattern.find(interval) ?: return@flatMap emptyList()
            listOf(match.groupValues[1], match.groupValues[2]).mapNotNull { value ->
                try {
                    val boundary = LocalTime.parse(value, DateTimeFormatter.ofPattern("HH:mm"))
                    Duration.between(now, boundary).toMillis().takeIf { it > 0L }
                } catch (_: Exception) {
                    null
                }
            }
        }.minOrNull()

        val workManager = WorkManager.getInstance(context)
        if (nextDelay == null) {
            workManager.cancelUniqueWork("power_schedule_boundary_refresh")
        } else {
            val request = androidx.work.OneTimeWorkRequestBuilder<ScheduleRefreshWorker>()
                .setInitialDelay(maxOf(nextDelay, 1000L), TimeUnit.MILLISECONDS)
                .setInputData(workDataOf("automatic_update" to false))
                .build()
            workManager.enqueueUniqueWork(
                "power_schedule_boundary_refresh",
                ExistingWorkPolicy.REPLACE,
                request
            )
        }
    }

    private fun scheduleChanged(old: ScheduleData, fresh: ScheduleData): Boolean {
        return old.todayIntervals.sorted() != fresh.todayIntervals.sorted() ||
            old.tomorrowIntervals.sorted() != fresh.tomorrowIntervals.sorted() ||
            old.tomorrowPublished != fresh.tomorrowPublished
    }

    private fun notifyScheduleChanged(data: ScheduleData) {
        val context = applicationContext
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!manager.areNotificationsEnabled()) return

        val channelId = "schedule_changes"
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(
                channelId,
                "Зміни графіка відключень",
                NotificationManager.IMPORTANCE_HIGH
            ).apply { description = "Сповіщення про зміни годин відключень для вашої черги" }
            manager.createNotificationChannel(channel)
        }

        val message = "Увага! Є зміни в графіку відключення світла для черги ${data.queue}."
        val openApp = PendingIntent.getActivity(
            context, 5101,
            android.content.Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = android.app.Notification.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("PowerScheduleWidget")
            .setContentText(message)
            .setStyle(android.app.Notification.BigTextStyle().bigText(message))
            .setPriority(android.app.Notification.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openApp)
            .build()
        manager.notify(5101, notification)
    }

    companion object {
        fun enqueue(context: Context) {
            val minutes = SecureStore.prefs(context).getInt("refresh_minutes", 30).coerceIn(15, 120)
            val request = PeriodicWorkRequestBuilder<ScheduleRefreshWorker>(minutes.toLong(), TimeUnit.MINUTES)
                .setInputData(workDataOf("automatic_update" to true))
                .build()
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