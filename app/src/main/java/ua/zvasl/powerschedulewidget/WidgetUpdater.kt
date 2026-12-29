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
import android.net.Uri
import android.os.Handler
import android.os.Looper
import java.util.concurrent.ConcurrentHashMap

object WidgetUpdater {
    private val scrollHandler = Handler(Looper.getMainLooper())
    private val pendingScrolls = ConcurrentHashMap<Int, Runnable>()

    const val ACTION_TODAY = "ua.zvasl.powerschedulewidget.SHOW_TODAY"
    const val ACTION_TOMORROW = "ua.zvasl.powerschedulewidget.SHOW_TOMORROW"
    const val ACTION_REFRESH = "ua.zvasl.powerschedulewidget.REFRESH"
    const val ACTION_SELECT_QUEUE = "ua.zvasl.powerschedulewidget.SELECT_QUEUE"

    fun render(context: Context, data: ScheduleData?, error: String? = null) {
        val manager = AppWidgetManager.getInstance(context)
        val ids = manager.getAppWidgetIds(ComponentName(context, PowerScheduleWidgetProvider::class.java))
        val prefs = SecureStore.prefs(context)
        val perWidget = prefs.getBoolean("per_widget_queue_enabled", false)
        ids.forEach { id ->
            if (perWidget) {
                val queue = widgetQueue(context, id)
                renderOne(context, manager, id, ScheduleRepository.cached(context, queue), error)
            } else {
                renderOne(context, manager, id, data, error)
            }
        }
    }

    fun widgetQueue(context: Context, id: Int): String {
        val prefs = SecureStore.prefs(context)
        val source = ScheduleRepository.source(context)
        val global = if (source == "poweron") prefs.getString("poweron_queue_id", "3.1")
            else prefs.getString("queue_id", "3.1")
        return prefs.getString("widget_${id}_queue", global ?: "3.1") ?: (global ?: "3.1")
    }

    fun renderOne(
        context: Context,
        manager: AppWidgetManager,
        id: Int,
        dataInput: ScheduleData?,
        error: String? = null,
        fastTabSwitch: Boolean = false
    ) {
        val traceStarted = android.os.SystemClock.elapsedRealtime()
        WidgetTrace.log(context, "WIDGET_RENDER_BEGIN", "widget=$id; fast_tab=$fastTabSwitch")
        val prefs = SecureStore.prefs(context)
        val perWidget = prefs.getBoolean("per_widget_queue_enabled", false)
        val selectedWidgetQueue = if (perWidget) widgetQueue(context, id) else null
        val data = if (perWidget) {
            ScheduleRepository.cached(context, selectedWidgetQueue) ?: dataInput?.takeIf { it.queue == selectedWidgetQueue }
        } else dataInput
        val tomorrow = prefs.getBoolean("widget_${id}_tomorrow", false)
        val widgetOptions = manager.getAppWidgetOptions(id)
        val minWidthDp = widgetOptions.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
        val scalePrefs = prefs
        val design = scalePrefs.getString("widget_design", "design1") ?: "design1"
        val design2 = design == "design2"
        val sourceId = data?.sourceId ?: ScheduleRepository.source(context)
        val scalePrefix = design
        val compact = minWidthDp in 1 until 260
        val widgetLayout = when {
            design2 && compact -> R.layout.widget_schedule_compact_design2
            design2 -> R.layout.widget_schedule_design2
            compact -> R.layout.widget_schedule_compact
            else -> R.layout.widget_schedule
        }
        val views = RemoteViews(context.packageName, widgetLayout)
        val adapterIntervals = when {
            data == null -> emptyList()
            tomorrow && !data.tomorrowPublished -> emptyList()
            tomorrow -> data.tomorrowIntervals
            else -> data.todayIntervals
        }
        val adapterIntent = Intent(context, ScheduleIntervalService::class.java).apply {
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            putExtra("tomorrow", tomorrow)
            putExtra("design2", design2)
            putExtra("compact", compact)
            putExtra("interval_scale", scalePrefs.getInt("${scalePrefix}_scale_intervals", 100).coerceIn(25, 200) / 100f)
            // Stable adapter identity: refresh data through the service factory, not a new adapter instance.
            this.data = Uri.parse("powerschedule://intervals/$id/${if (tomorrow) 1 else 0}")
        }
        views.setRemoteAdapter(R.id.widget_interval_list, adapterIntent)
        views.setViewVisibility(R.id.widget_scroll_arrow, if (adapterIntervals.size >= 3) View.VISIBLE else View.GONE)
        val scrollTarget = if (!tomorrow && adapterIntervals.isNotEmpty()) {
            IntervalFilter.firstActiveIndex(adapterIntervals)
        } else null
        pendingScrolls.remove(id)?.let(scrollHandler::removeCallbacks)
        fun scale(key: String): Float = scalePrefs.getInt("${scalePrefix}_${key}", 100).coerceIn(25, 200) / 100f
        val titleBase = if (design2) { if (compact) 20f else 23f } else 16f
        val tabsBase = if (design2) { if (compact) 15f else 17f } else 11f
        val dateBase = if (design2) { if (compact) 15f else 17f } else 12f
        val statusBase = if (design2) { if (compact) 19f else 28f } else 14f
        val subtitleBase = if (design2) { if (compact) 12f else 15f } else 9f
        val regionBase = if (design2) { if (compact) 10f else 12f } else 9f
        val queueBase = if (design2) { if (compact) 10f else 12f } else 9f
        val intervalsBase = if (design2) { if (compact) 12f else 15f } else 9f
        val updatedBase = if (design2) { if (compact) 10f else 12f } else 8f
        val disclaimerBase = if (design2) { if (compact) 10f else 12f } else 8f
        val totalCountBase = if (design2) { if (compact) 10f else 11f } else 12f
        val pillBase = if (design2) { if (compact) 15f else 18f } else 13f
        val activeTabDrawable = if (design2) R.drawable.widget_tab_active_design2 else R.drawable.widget_tab_active
        val tabsBackgroundDrawable = if (design2) R.drawable.widget_tabs_bg_design2 else R.drawable.widget_tabs_bg
        val statusCircleDrawable = if (design2) R.drawable.widget_status_circle_design2 else R.drawable.widget_status_circle
        val statusCircleRedDrawable = if (design2) R.drawable.widget_status_circle_red_design2 else R.drawable.widget_status_circle_red
        val statusCircleYellowDrawable = if (design2) R.drawable.widget_status_circle_yellow_design2 else R.drawable.widget_status_circle_yellow

        views.setTextViewTextSize(R.id.widget_title, android.util.TypedValue.COMPLEX_UNIT_SP, titleBase * scale("scale_title"))
        views.setTextViewTextSize(R.id.widget_today, android.util.TypedValue.COMPLEX_UNIT_SP, tabsBase * scale("scale_tabs"))
        views.setTextViewTextSize(R.id.widget_tomorrow, android.util.TypedValue.COMPLEX_UNIT_SP, tabsBase * scale("scale_tabs"))
        views.setTextViewTextSize(R.id.widget_day_title, android.util.TypedValue.COMPLEX_UNIT_SP, dateBase * scale("scale_date"))
        views.setTextViewTextSize(R.id.widget_status, android.util.TypedValue.COMPLEX_UNIT_SP, statusBase * scale("scale_status"))
        // The status icon has its own independent scale control.
        views.setFloat(R.id.widget_status_icon, "setScaleX", scale("scale_status_icon"))
        views.setFloat(R.id.widget_status_icon, "setScaleY", scale("scale_status_icon"))
        views.setTextViewTextSize(R.id.widget_status_subtitle, android.util.TypedValue.COMPLEX_UNIT_SP, subtitleBase * scale("scale_status_subtitle"))
        views.setTextViewTextSize(R.id.widget_region, android.util.TypedValue.COMPLEX_UNIT_SP, regionBase * scale("scale_region"))
        views.setTextViewTextSize(R.id.widget_queue, android.util.TypedValue.COMPLEX_UNIT_SP, queueBase * scale("scale_queue"))
        val showUnpublishedMessage = tomorrow && data != null && !data.tomorrowPublished
        val showNoOutagesMessage = !tomorrow && sourceId == "poweron" && data != null && !data.todayPublished && !data.isOffNow && data.todayIntervals.isEmpty()
        val showPlanNoOutagesMessage = !tomorrow && sourceId == "poweron" && data != null && data.todayPublished && !data.isOffNow && data.todayIntervals.isEmpty()
        val showSpecialMessage = showUnpublishedMessage || showNoOutagesMessage || showPlanNoOutagesMessage
        val specialMessageBase = if (design2) { if (compact) 21f else 27f } else { if (compact) 16f else 21f }
        val specialMessageScale = when {
            showUnpublishedMessage -> scale("scale_unpublished")
            showNoOutagesMessage || showPlanNoOutagesMessage -> scale("scale_no_outages")
            else -> 1f
        }
        views.setTextViewTextSize(R.id.widget_intervals, android.util.TypedValue.COMPLEX_UNIT_SP, intervalsBase * scale("scale_intervals"))
        views.setTextViewTextSize(R.id.widget_special_message, android.util.TypedValue.COMPLEX_UNIT_SP, specialMessageBase * specialMessageScale)
        views.setViewVisibility(R.id.widget_main_content, View.VISIBLE)
        views.setViewVisibility(R.id.widget_interval_list, if (showSpecialMessage) View.GONE else View.VISIBLE)
        views.setViewVisibility(R.id.widget_interval_list_container, if (showSpecialMessage) View.GONE else View.VISIBLE)
        views.setViewVisibility(R.id.widget_more_intervals, if (data != null) View.VISIBLE else View.GONE)
        views.setViewVisibility(R.id.widget_intervals, if (showSpecialMessage) View.GONE else View.VISIBLE)
        views.setViewVisibility(R.id.widget_special_message, if (showSpecialMessage) View.VISIBLE else View.GONE)
        if (showSpecialMessage) {
            val specialText = when {
                showNoOutagesMessage -> "Сьогодні без вимкнень"
                showPlanNoOutagesMessage -> "Планових відключень немає"
                else -> "На завтра графік ще не опубліковано"
            }
            views.setTextViewText(R.id.widget_special_message, specialText)
            views.setTextColor(R.id.widget_special_message, 0xFFFFFFFF.toInt())
        }
        views.setTextViewTextSize(R.id.widget_more_intervals, android.util.TypedValue.COMPLEX_UNIT_SP, totalCountBase * scale("scale_total_count"))
        views.setFloat(R.id.widget_scroll_arrow, "setScaleX", scale("scale_scroll_arrow"))
        views.setFloat(R.id.widget_scroll_arrow, "setScaleY", scale("scale_scroll_arrow"))
        views.setTextViewTextSize(R.id.widget_updated, android.util.TypedValue.COMPLEX_UNIT_SP, updatedBase * scale("scale_updated"))
        views.setTextViewTextSize(R.id.widget_disclaimer, android.util.TypedValue.COMPLEX_UNIT_SP, disclaimerBase * scale("scale_disclaimer"))
        views.setFloat(R.id.widget_refresh_button, "setScaleX", scale("scale_refresh_button"))
        views.setFloat(R.id.widget_refresh_button, "setScaleY", scale("scale_refresh_button"))
        views.setFloat(R.id.widget_refresh_icon, "setScaleX", scale("scale_refresh_icon"))
        views.setFloat(R.id.widget_refresh_icon, "setScaleY", scale("scale_refresh_icon"))
        views.setFloat(R.id.widget_settings_button, "setScaleX", scale("scale_settings_icon"))
        views.setFloat(R.id.widget_settings_button, "setScaleY", scale("scale_settings_icon"))
        val openIntent = PendingIntent.getActivity(
            context, id, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_settings_button, openIntent)
        if (perWidget) {
            val chooseQueueIntent = Intent(context, QueuePickerActivity::class.java).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            val chooseQueuePending = PendingIntent.getActivity(
                context, id * 37 + 11, chooseQueueIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_queue, chooseQueuePending)
        } else {
            views.setOnClickPendingIntent(R.id.widget_queue, null)
        }
        views.setOnClickPendingIntent(R.id.widget_today, actionIntent(context, id, ACTION_TODAY))
        views.setOnClickPendingIntent(R.id.widget_tomorrow, actionIntent(context, id, ACTION_TOMORROW))
        val refreshIntent = actionIntent(context, id, ACTION_REFRESH)
        views.setOnClickPendingIntent(R.id.widget_refresh_button, refreshIntent)
        views.setOnClickPendingIntent(R.id.widget_refresh_icon, refreshIntent)
        val minHeightDp = widgetOptions.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)
        val portrait = minHeightDp > minWidthDp
        views.setViewVisibility(R.id.widget_refresh_button, if (portrait) View.GONE else View.VISIBLE)
        views.setViewVisibility(R.id.widget_refresh_icon, if (portrait) View.VISIBLE else View.GONE)

        if (data == null) {
            views.setTextViewText(R.id.widget_region, "Перевірте підключення")
            views.setViewVisibility(R.id.widget_queue, View.VISIBLE)
            val queueText = selectedWidgetQueue ?: if (sourceId == "poweron") prefs.getString("poweron_queue_id", "3.1") ?: "3.1" else prefs.getString("queue_id", "3.1") ?: "3.1"
            views.setTextViewText(R.id.widget_queue, if (sourceId == "poweron" || perWidget) "Черга $queueText" else "Lapka · $queueText")
            views.setTextViewText(R.id.widget_day_title, "Графік відключень")
            views.setTextViewText(R.id.widget_status, "НЕМАЄ ДАНИХ")
            views.setTextColor(R.id.widget_status, 0xFFFFD166.toInt())
            views.setTextViewText(R.id.widget_status_subtitle, error ?: "Відкрийте застосунок для перевірки")
            views.setTextViewText(R.id.widget_status_icon, "!")
            views.setInt(R.id.widget_status_icon, "setBackgroundResource", statusCircleYellowDrawable)
            views.setViewVisibility(R.id.widget_interval_list, View.VISIBLE)
            views.setViewVisibility(R.id.widget_more_intervals, View.GONE)
            views.setViewVisibility(R.id.widget_intervals, View.VISIBLE)
            views.setTextViewText(R.id.widget_intervals, "Оновіть дані в застосунку.")
            views.setTextViewText(R.id.widget_updated, "Оновлення не виконано")
        } else {
            views.setTextViewText(R.id.widget_region, data.region)
            views.setViewVisibility(R.id.widget_queue, View.VISIBLE)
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
                views.setInt(R.id.widget_status_icon, "setBackgroundResource", statusCircleYellowDrawable)
            } else {
                views.setTextViewText(R.id.widget_status, if (data.isOffNow) "НЕМАЄ СВІТЛА" else "Є СВІТЛО")
                views.setTextColor(R.id.widget_status, if (data.isOffNow) 0xFFFF5B62.toInt() else 0xFF53D58A.toInt())
                views.setTextViewText(R.id.widget_status_subtitle, if (data.isOffNow) "Зараз світла немає" else "Зараз світло є")
                views.setTextViewText(R.id.widget_status_icon, if (data.isOffNow) "×" else "✓")
                views.setInt(R.id.widget_status_icon, "setBackgroundResource", if (data.isOffNow) statusCircleRedDrawable else statusCircleDrawable)
            }

            val sourceIntervals = if (tomorrow) data.tomorrowIntervals else data.todayIntervals
            val intervals = adapterIntervals
            val showIntervals = !tomorrow || data.tomorrowPublished
            views.setViewVisibility(R.id.widget_interval_list, if (showSpecialMessage) View.GONE else View.VISIBLE)
            val totalIntervalsText = "Всього ${intervals.size} відключень"
            val hintText = if (intervals.size >= 3) "Свайпни! $totalIntervalsText" else totalIntervalsText
            views.setTextViewText(R.id.widget_more_intervals, hintText)
            views.setViewVisibility(R.id.widget_more_intervals, View.VISIBLE)
            if (!showIntervals) {
                views.setTextViewText(R.id.widget_intervals, "На завтра графік ще не опубліковано")
            } else if (intervals.isEmpty()) {
                val emptyMessage = if (tomorrow) {
                    "Відключень за графіком немає"
                } else if (sourceIntervals.isNotEmpty()) {
                    "Заплановані відключення завершилися"
                } else {
                    "Відключень немає"
                }
                views.setTextViewText(R.id.widget_intervals, emptyMessage)
                views.setViewVisibility(R.id.widget_intervals, if (showSpecialMessage) View.GONE else View.VISIBLE)
            } else {
                views.setViewVisibility(R.id.widget_intervals, View.GONE)

            }
            views.setTextViewText(R.id.widget_updated, "◷ Оновлено: ${data.updatedAt.ifBlank { "час не вказано" }}" + (error?.let { "\nПомилка: $it" } ?: ""))
        }

        if (tomorrow) {
            views.setTextColor(R.id.widget_today, 0xFF9EA3AD.toInt())
            views.setTextColor(R.id.widget_tomorrow, 0xFFFFFFFF.toInt())
            views.setInt(R.id.widget_today, "setBackgroundResource", tabsBackgroundDrawable)
            views.setInt(R.id.widget_tomorrow, "setBackgroundResource", activeTabDrawable)
        } else {
            views.setTextColor(R.id.widget_today, 0xFFFFFFFF.toInt())
            views.setTextColor(R.id.widget_tomorrow, 0xFF9EA3AD.toInt())
            views.setInt(R.id.widget_today, "setBackgroundResource", activeTabDrawable)
            views.setInt(R.id.widget_tomorrow, "setBackgroundResource", tabsBackgroundDrawable)
        }
        // Keep the adapter instance stable. Refresh its data first, then submit the
        // new RemoteViews containing the target position. Recreating the adapter on
        // every refresh loses the ListView's forward/backward scroll state.
        // A day switch changes the adapter URI (today/tomorrow), so Android creates
        // or reuses the matching cached factory. Do not force a synchronous dataset
        // refresh or run the delayed auto-scroll animation on this latency-sensitive path.
        // Normal refreshes still invalidate the adapter after submitting the new RemoteViews.
        manager.updateAppWidget(id, views)
        WidgetTrace.log(context, "WIDGET_REMOTE_VIEWS_SUBMITTED", "widget=$id; fast_tab=$fastTabSwitch; elapsed_ms=${android.os.SystemClock.elapsedRealtime() - traceStarted}")
        if (!fastTabSwitch) {
            manager.notifyAppWidgetViewDataChanged(id, R.id.widget_interval_list)
        }

        // Force a real movement before returning to the desired first-visible row.
        // smoothScrollToPosition(target) alone may do nothing when target is already
        // inside the two-row viewport.
        if (!fastTabSwitch && scrollTarget != null && adapterIntervals.size > 1) {
            val lastPosition = adapterIntervals.lastIndex
            val moveToEnd = Runnable {
                val endViews = RemoteViews(context.packageName, widgetLayout).apply {
                    setScrollPosition(R.id.widget_interval_list, lastPosition)
                }
                manager.partiallyUpdateAppWidget(id, endViews)
                val moveToTarget = object : Runnable {
                    override fun run() {
                        val targetViews = RemoteViews(context.packageName, widgetLayout).apply {
                            setScrollPosition(R.id.widget_interval_list, scrollTarget)
                        }
                        manager.partiallyUpdateAppWidget(id, targetViews)
                        pendingScrolls.remove(id, this)
                    }
                }
                pendingScrolls[id] = moveToTarget
                scrollHandler.postDelayed(moveToTarget, 450L)
            }
            pendingScrolls[id] = moveToEnd
            scrollHandler.postDelayed(moveToEnd, 450L)
        }
    }

    private fun actionIntent(context: Context, id: Int, action: String): PendingIntent {
        // Handle widget taps directly in AppWidgetProvider. Starting a transparent
        // Activity here can be delayed by the launcher and makes day switching feel frozen.
        val intent = Intent(context, PowerScheduleWidgetProvider::class.java).apply {
            this.action = action
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            data = Uri.parse("powerschedule://widget-action/$id/$action")
        }
        val requestCode = id * 31 + when (action) {
            ACTION_TODAY -> 1
            ACTION_TOMORROW -> 2
            else -> 3
        }
        return PendingIntent.getBroadcast(
            context, requestCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
