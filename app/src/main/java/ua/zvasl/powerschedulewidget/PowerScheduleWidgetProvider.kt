package ua.zvasl.powerschedulewidget

import android.appwidget.AppWidgetManager
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.pm.PackageManager
import androidx.work.workDataOf
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import android.appwidget.AppWidgetProvider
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
        val perWidget = SecureStore.prefs(context).getBoolean("per_widget_queue_enabled", false)
        ids.forEach { id ->
            val cached = if (perWidget) ScheduleRepository.cached(context, WidgetUpdater.widgetQueue(context, id))
                else ScheduleRepository.cached(context)
            WidgetUpdater.renderOne(context, manager, id, cached, if (cached == null) "Завантажуємо перші дані…" else null)
        }
        // onUpdate may be called repeatedly by the launcher. Only render cached data here;
        // first-widget initialization is handled once by onEnabled(), while explicit user
        // refreshes and the AlarmManager timer own subsequent network requests.
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        manager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        super.onAppWidgetOptionsChanged(context, manager, appWidgetId, newOptions)
        val perWidget = SecureStore.prefs(context).getBoolean("per_widget_queue_enabled", false)
        val cached = if (perWidget) ScheduleRepository.cached(context, WidgetUpdater.widgetQueue(context, appWidgetId))
            else ScheduleRepository.cached(context)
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
                    val perWidget = SecureStore.prefs(context).getBoolean("per_widget_queue_enabled", false)
                    val cached = if (perWidget) ScheduleRepository.cached(context, WidgetUpdater.widgetQueue(context, id))
                        else ScheduleRepository.cached(context)
                    WidgetUpdater.renderOne(
                        context,
                        manager,
                        id,
                        cached,
                        if (cached == null) "Завантажуємо перші дані…" else null
                    )
                    // Перемикання дня не запускає мережеве оновлення.
                }
            }
            WidgetUpdater.ACTION_REFRESH -> {
                val id = intent.getIntExtra(
                    AppWidgetManager.EXTRA_APPWIDGET_ID,
                    AppWidgetManager.INVALID_APPWIDGET_ID
                )
                if (id != AppWidgetManager.INVALID_APPWIDGET_ID) {
                    // Reset the list immediately from cache; the worker will replace it with fresh API data.
                    val perWidget = SecureStore.prefs(context).getBoolean("per_widget_queue_enabled", false)
                    val cached = if (perWidget) ScheduleRepository.cached(context, WidgetUpdater.widgetQueue(context, id))
                        else ScheduleRepository.cached(context)
                    WidgetUpdater.renderOne(
                        context,
                        AppWidgetManager.getInstance(context),
                        id,
                        cached,
                        if (cached == null) "Завантажуємо перші дані…" else null
                    )
                }
                val manualEnabled = SecureStore.prefs(context).getBoolean("manual_refresh_enabled", true)
                UpdateHistory.diagnostic(context, "ACTION_REFRESH отримано; widget=$id; manual_enabled=$manualEnabled")
                if (manualEnabled) {
                    ScheduleRefreshWorker.runNow(context, "widget_action_refresh")
                }
            }
        }
    }

    override fun onEnabled(context: Context) {
        UpdateHistory.diagnostic(context, "WIDGET: onEnabled; перший віджет додано")
        ScheduleRefreshWorker.enqueue(context)
        ScheduleRefreshWorker.runNow(context, "widget_on_enabled")
    }

    override fun onDisabled(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork("power_schedule_refresh")
        WorkManager.getInstance(context).cancelUniqueWork("power_schedule_refresh_timer")
        WorkManager.getInstance(context).cancelUniqueWork("power_schedule_refresh_execution")
        WorkManager.getInstance(context).cancelUniqueWork("power_schedule_boundary_refresh")
    }
}

object ScheduleChangeNotification {
    const val EXTRA_SHOW_DIALOG = "ua.zvasl.powerschedulewidget.SHOW_SCHEDULE_CHANGED_DIALOG"

    fun show(
        context: Context,
        notificationId: Int = 5101,
        tomorrowSchedule: Boolean = false,
        tomorrowHasOutages: Boolean = false
    ): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!manager.areNotificationsEnabled()) return false

        // Android 8+ keeps sound behavior on the notification channel.
        // Use a separate, permanently silent channel during the configured quiet hours.
        val quietHours = NotificationSoundSettings.isQuietNow(context)
        val channelId = if (quietHours) "schedule_changes_silent_v2" else "schedule_changes_custom_v2"
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(
                channelId,
                if (quietHours) "Зміни графіка (тихі години)" else "Зміни графіка відключень",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = if (quietHours) {
                    "Сповіщення надходять без звуку в задані тихі години"
                } else {
                    "Сповіщення про зміни годин відключень для вашої черги"
                }
                // Playback is handled by NotificationSpeechWorker so the app can
                // honor its own voice choice and volume. Never play Android's default tone.
                setSound(null, null)
                enableVibration(false)
            }
            manager.createNotificationChannel(channel)
        }

        val openDialog = Intent(context, NotificationDialogActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val contentIntent = PendingIntent.getActivity(
            context, notificationId, openDialog,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val tomorrowDate = java.time.LocalDate.now().plusDays(1)
            .format(java.time.format.DateTimeFormatter.ofPattern("d MMMM", java.util.Locale("uk")))
        val message = if (tomorrowSchedule) {
            if (tomorrowHasOutages) {
                "Увага! З'явився графік відключень світла на $tomorrowDate. Переглянь години відключень."
            } else {
                "Увага! З'явився графік відключень світла на $tomorrowDate. Відключень на завтра немає."
            }
        } else {
            "Графік відключень світла для твого регіону змінився! Знайди віджет «Графік світла», щоб побачити зміни в оновленому графіку."
        }
        val notification = android.app.Notification.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Графік світла")
            .setContentText(message)
            .setStyle(android.app.Notification.BigTextStyle().bigText(message))
            .setPriority(android.app.Notification.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .build()
        manager.notify(notificationId, notification)
        if (!quietHours) {
            val playback = OneTimeWorkRequestBuilder<NotificationSpeechWorker>()
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .setInputData(workDataOf(
                    "tomorrow_schedule" to tomorrowSchedule,
                    "tomorrow_has_outages" to tomorrowHasOutages
                ))
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                "schedule_change_audio_$notificationId",
                ExistingWorkPolicy.REPLACE,
                playback
            )
        }
        return true
    }
}


/**
 * Owns the single pending five-minute timer. The timer Worker only launches the
 * actual refresh Worker, allowing every completed refresh to replace this timer.
 */
object RefreshTimer {
    private const val ACTION_REFRESH_ALARM = "ua.zvasl.powerschedulewidget.ACTION_REFRESH_ALARM"
    private const val REQUEST_CODE = 7331

    private fun pendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, RefreshAlarmReceiver::class.java).setAction(ACTION_REFRESH_ALARM)
        return PendingIntent.getBroadcast(
            context, REQUEST_CODE, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun cancel(context: Context) {
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarm.cancel(pendingIntent(context))
        WorkManager.getInstance(context).cancelUniqueWork("power_schedule_refresh_timer")
        UpdateHistory.diagnostic(context, "ТАЙМЕР: скасовано")
    }

    /**
     * Re-arm only when exact-alarm access changes. Returning from Android settings
     * must promote an already pending inexact alarm without resetting it on every resume.
     */
    fun refreshIfExactAlarmPermissionChanged(context: Context) {
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val allowed = Build.VERSION.SDK_INT < 31 || alarm.canScheduleExactAlarms()
        val prefs = SecureStore.prefs(context)
        val key = "exact_alarm_allowed_last_seen"
        if (!prefs.contains(key)) {
            // First observation is initialization, not a permission transition.
            prefs.edit().putBoolean(key, allowed).apply()
            schedule(context)
            return
        }
        val previous = prefs.getBoolean(key, allowed)
        if (previous != allowed) {
            prefs.edit().putBoolean(key, allowed).apply()
            UpdateHistory.diagnostic(context, "ТАЙМЕР: дозвіл точних будильників змінився; exact=$allowed; перепланування")
            schedule(context)
        }
    }

    fun schedule(context: Context, appendIfRunning: Boolean = false) {
        val prefs = SecureStore.prefs(context)
        val source = ScheduleRepository.source(context)
        val minutes = prefs.getInt("${source}_refresh_minutes", prefs.getInt("refresh_minutes", 15))
        if (!prefs.getBoolean("automatic_refresh_enabled", true) || minutes <= 0) {
            cancel(context)
            return
        }
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val triggerAt = System.currentTimeMillis() + TimeUnit.MINUTES.toMillis(minutes.toLong())
        val operation = pendingIntent(context)
        val exactAllowed = Build.VERSION.SDK_INT < 31 || alarm.canScheduleExactAlarms()
        try {
            if (exactAllowed) {
                alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, operation)
            } else {
                alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, operation)
            }
        } catch (_: SecurityException) {
            alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, operation)
        }
        UpdateHistory.diagnostic(
            context,
            "ТАЙМЕР: AlarmManager заплановано на ~${java.time.LocalDateTime.now().plusMinutes(minutes.toLong())}; інтервал=${minutes}хв; exact=${exactAllowed}"
        )
    }

    fun onAlarm(context: Context) {
        if (!SecureStore.prefs(context).getBoolean("automatic_refresh_enabled", true)) return
        // Arm the next wake-up immediately, so a killed process cannot break the chain.
        schedule(context)
        ScheduleRefreshWorker.runAutomatic(context)
    }
}

class RefreshAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == "ua.zvasl.powerschedulewidget.ACTION_REFRESH_ALARM") {
            UpdateHistory.diagnostic(context, "ТАЙМЕР: AlarmManager спрацював")
            RefreshTimer.onAlarm(context)
        }
    }
}

class RefreshBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == Intent.ACTION_BOOT_COMPLETED ||
            intent?.action == "android.intent.action.MY_PACKAGE_REPLACED") {
            RefreshTimer.schedule(context)
        }
    }
}

class ScheduleRefreshWorker(
    context: Context,
    params: androidx.work.WorkerParameters
) : androidx.work.CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val context = applicationContext
        if (inputData.getBoolean("timer_trigger", false)) return Result.success()
        val prefs = SecureStore.prefs(context)
        if (inputData.getBoolean("automatic_update", false) && !prefs.getBoolean("automatic_refresh_enabled", true)) return Result.success()
        UpdateHistory.diagnostic(context, "WORKER: початок виконання; id=$id; source=${inputData.getString("refresh_source") ?: if (inputData.getBoolean("automatic_update", false)) "alarm_timer" else "unspecified"}; automatic=${inputData.getBoolean("automatic_update", false)}; boundary=${inputData.getBoolean("boundary_update", false)}")
        val manager = AppWidgetManager.getInstance(context)
        val ids = manager.getAppWidgetIds(android.content.ComponentName(context, PowerScheduleWidgetProvider::class.java))
        val perWidget = prefs.getBoolean("per_widget_queue_enabled", false)
        val design = ScheduleRepository.activeDesign(context)
        return try {
            if (perWidget && ids.isNotEmpty()) {
                var retryNeeded = false
                var lastFailure: Exception? = null
                ids.forEach { id ->
                    val queue = WidgetUpdater.widgetQueue(context, id)
                    try {
                        val previous = ScheduleRepository.cached(context, queue, design)
                        UpdateHistory.diagnostic(context, "API: початок запиту; worker=$id; віджет=$id; черга=$queue")
                        val data = ScheduleRepository.fetch(context, queue, design)
                        UpdateHistory.diagnostic(context, "API: запит успішний; worker=$id; віджет=$id; черга=$queue")
                        if (prefs.getBoolean("per_widget_queue_enabled", false) &&
                            ScheduleRepository.activeDesign(context) == design &&
                            WidgetUpdater.widgetQueue(context, id) == queue) {
                            if (inputData.getBoolean("automatic_update", false) &&
                                prefs.getBoolean("notifications_enabled", true) &&
                                previous != null) {
                                val newTomorrowSchedule = !previous.tomorrowPublished && data.tomorrowPublished
                                if (newTomorrowSchedule) {
                                    ScheduleChangeNotification.show(
                                        context,
                                        5101 + id,
                                        tomorrowSchedule = true,
                                        tomorrowHasOutages = data.tomorrowIntervals.isNotEmpty()
                                    )
                                } else if (scheduleChanged(previous, data)) {
                                    notifyScheduleChanged(data, 5101 + id)
                                }
                            }
                            WidgetUpdater.renderOne(context, manager, id, data)
                            scheduleNextBoundary(context, data, "widget_$id")
                        }
                    } catch (_: StaleScheduleRequestException) {
                        // A queue was changed while this request was running.
                    } catch (e: Exception) {
                        lastFailure = e
                        UpdateHistory.record(
                            context,
                            inputData.getBoolean("automatic_update", false),
                            false,
                            UpdateHistory.errorText(e),
                            queue = queue
                        )
                        if (ScheduleRepository.activeDesign(context) == design &&
                            WidgetUpdater.widgetQueue(context, id) == queue) {
                            val cached = ScheduleRepository.cached(context, queue, design)
                            WidgetUpdater.renderOne(context, manager, id, cached, "${e.message ?: e.javaClass.simpleName}")
                        }
                        retryNeeded = true
                    }
                }
                if (!inputData.getBoolean("boundary_update", false)) RefreshTimer.schedule(context)
                if (retryNeeded && inputData.getBoolean("automatic_update", false)) {
                    scheduleDnsRetry(context, inputData.getInt("dns_retry_attempt", 0), lastFailure)
                }
                if (!retryNeeded) {
                    UpdateHistory.record(
                        context,
                        inputData.getBoolean("automatic_update", false),
                        true,
                        "Дані графіка успішно отримано"
                    )
                }
                // A failed automatic attempt must not terminate the five-minute chain.
                // Keep the last cached schedule visible and let the next scheduled attempt retry.
                if (retryNeeded && !inputData.getBoolean("automatic_update", false)) Result.retry()
                else Result.success()
            } else {
                val previous = ScheduleRepository.cached(context, design = design)
                UpdateHistory.diagnostic(context, "API: початок запиту; id=$id")
                val data = ScheduleRepository.fetch(context, design = design)
                UpdateHistory.diagnostic(context, "API: запит успішний; id=$id")
                if (!ScheduleRepository.isCurrentData(context, data)) {
                    UpdateHistory.diagnostic(context, "WORKER: застаріла відповідь відкинута; таймер буде переплановано")
                    if (!inputData.getBoolean("boundary_update", false)) RefreshTimer.schedule(context)
                    Result.success()
                } else {
                    if (inputData.getBoolean("automatic_update", false) &&
                        prefs.getBoolean("notifications_enabled", true) &&
                        previous != null
                    ) {
                        val newTomorrowSchedule = !previous.tomorrowPublished && data.tomorrowPublished
                        if (newTomorrowSchedule) {
                            ScheduleChangeNotification.show(
                                context,
                                5101,
                                tomorrowSchedule = true,
                                tomorrowHasOutages = data.tomorrowIntervals.isNotEmpty()
                            )
                        } else if (scheduleChanged(previous, data)) {
                            notifyScheduleChanged(data, 5101)
                        }
                    }
                    WidgetUpdater.render(context, data)
                    scheduleNextBoundary(context, data)
                    UpdateHistory.record(
                        context,
                        inputData.getBoolean("automatic_update", false),
                        true,
                        "Дані графіка успішно отримано"
                    )
                    if (!inputData.getBoolean("boundary_update", false)) RefreshTimer.schedule(context)
                    Result.success()
                }
            }
        } catch (_: StaleScheduleRequestException) {
            if (!inputData.getBoolean("boundary_update", false)) RefreshTimer.schedule(context)
            Result.success()
        } catch (e: Exception) {
            UpdateHistory.record(
                context,
                inputData.getBoolean("automatic_update", false),
                false,
                UpdateHistory.errorText(e)
            )
            val detail = (e.message ?: e.javaClass.simpleName).take(180)
            val cached = ScheduleRepository.cached(context)
            if (cached != null) {
                WidgetUpdater.render(context, cached, detail)
            } else {
                WidgetUpdater.render(context, null, detail.ifBlank { "Не вдалося оновити графік" })
            }
            // Restart the five-minute timer after every completed attempt, including errors.
            if (!inputData.getBoolean("boundary_update", false)) RefreshTimer.schedule(context)
            if (inputData.getBoolean("automatic_update", false)) {
                scheduleDnsRetry(context, inputData.getInt("dns_retry_attempt", 0), e)
                Result.success()
            } else Result.retry()
        }
    }

    private fun scheduleDnsRetry(context: Context, attempt: Int, error: Throwable?) {
        var current = error
        var isDnsFailure = false
        val visited = HashSet<Throwable>()
        while (current != null && visited.add(current)) {
            if (current is java.net.UnknownHostException) {
                isDnsFailure = true
                break
            }
            current = current.cause
        }
        if (!isDnsFailure || attempt >= 2) return
        val delaySeconds = if (attempt == 0) 30L else 60L
        val request = androidx.work.OneTimeWorkRequestBuilder<ScheduleRefreshWorker>()
            .setInitialDelay(delaySeconds, TimeUnit.SECONDS)
            .setInputData(workDataOf(
                "automatic_update" to true,
                "dns_retry_attempt" to (attempt + 1),
                "refresh_source" to "dns_retry_${attempt + 1}"
            ))
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            "power_schedule_dns_retry_${attempt + 1}",
            ExistingWorkPolicy.KEEP,
            request
        )
        UpdateHistory.diagnostic(
            context,
            "DNS: заплановано повторний запит №${attempt + 1} через ${delaySeconds}с"
        )
    }

    private fun scheduleNextBoundary(context: Context, data: ScheduleData, suffix: String = "") {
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
            workManager.cancelUniqueWork("power_schedule_boundary_refresh$suffix")
        } else {
            val request = androidx.work.OneTimeWorkRequestBuilder<ScheduleRefreshWorker>()
                .setInitialDelay(maxOf(nextDelay, 1000L), TimeUnit.MILLISECONDS)
                // A schedule-boundary check is separate from the five-minute polling cycle.
                // It must not reset the regular automatic timer.
                .setInputData(workDataOf("automatic_update" to false, "boundary_update" to true))
                .build()
            workManager.enqueueUniqueWork(
                "power_schedule_boundary_refresh$suffix",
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

    private fun notifyScheduleChanged(data: ScheduleData, notificationId: Int) {
        ScheduleChangeNotification.show(applicationContext, notificationId)
    }

    companion object {
        fun enqueue(context: Context) {
            val prefs = SecureStore.prefs(context)
            val source = ScheduleRepository.source(context)
            val minutes = prefs.getInt("${source}_refresh_minutes", prefs.getInt("refresh_minutes", 15))
            val workManager = WorkManager.getInstance(context)
            workManager.cancelUniqueWork("power_schedule_refresh")
            if (!prefs.getBoolean("automatic_refresh_enabled", true) || minutes <= 0) {
                RefreshTimer.cancel(context)
            } else {
                RefreshTimer.schedule(context)
            }
        }

        fun runNow(context: Context, source: String = "unspecified") {
            UpdateHistory.diagnostic(context, "WORKER: запит runNow; source=$source")
            val request = androidx.work.OneTimeWorkRequestBuilder<ScheduleRefreshWorker>()
                .setInputData(workDataOf("refresh_source" to source))
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                "power_schedule_refresh_execution",
                ExistingWorkPolicy.KEEP,
                request
            )
        }

        fun runAutomatic(context: Context) {
            val request = androidx.work.OneTimeWorkRequestBuilder<ScheduleRefreshWorker>()
                .setInputData(workDataOf("automatic_update" to true))
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                "power_schedule_refresh_execution",
                ExistingWorkPolicy.KEEP,
                request
            )
        }
    }
}