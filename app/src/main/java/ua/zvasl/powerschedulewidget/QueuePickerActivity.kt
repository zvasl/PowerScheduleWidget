package ua.zvasl.powerschedulewidget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class QueuePickerActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val widgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val prefs = SecureStore.prefs(this)
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID ||
            !prefs.getBoolean("per_widget_queue_enabled", false)) {
            finish()
            return
        }

        val powerOn = ScheduleRepository.source(this) == "poweron"
        val queues = if (powerOn) (1..6).flatMap { group -> (1..2).map { sub -> "$group.$sub" } }
            else (1..6).flatMap { group -> (1..3).map { sub -> "$group.$sub" } }
        val globalQueue = if (powerOn) prefs.getString("poweron_queue_id", "3.1")
            else prefs.getString("queue_id", "3.1")
        val selected = prefs.getString("widget_${widgetId}_queue", globalQueue ?: "3.1") ?: (globalQueue ?: "3.1")

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(12))
            setBackgroundColor(Color.rgb(27, 30, 36))
        }
        root.addView(TextView(this).apply {
            text = "Виберіть чергу"
            textSize = 19f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(12))
        })

        val grid = GridLayout(this).apply {
            alignmentMode = GridLayout.ALIGN_BOUNDS
            useDefaultMargins = false
            val widthDp = (resources.displayMetrics.widthPixels / resources.displayMetrics.density).toInt()
            columnCount = if (widthDp >= 390) 3 else 2
            rowCount = (queues.size + columnCount - 1) / columnCount
        }
        queues.forEachIndexed { index, queue ->
            val active = queue == selected
            val button = Button(this).apply {
                text = queue
                textSize = 14f
                isAllCaps = false
                setTextColor(if (active) Color.WHITE else 0xFFE5E7EB.toInt())
                background = GradientDrawable().apply {
                    cornerRadius = dp(10).toFloat()
                    setColor(if (active) 0xFF246B4A.toInt() else 0xFF3A404A.toInt())
                    if (active) setStroke(dp(2), 0xFF62D99A.toInt())
                }
                minHeight = dp(42)
                minimumHeight = dp(42)
                setPadding(dp(4), 0, dp(4), 0)
                setOnClickListener {
                    prefs.edit().putString("widget_${widgetId}_queue", queue).apply()
                    val manager = AppWidgetManager.getInstance(this@QueuePickerActivity)
                    WidgetUpdater.renderOne(
                        this@QueuePickerActivity,
                        manager,
                        widgetId,
                        ScheduleRepository.cached(this@QueuePickerActivity, queue)
                    )
                    ScheduleRefreshWorker.runNow(this@QueuePickerActivity)
                    finish()
                }
            }
            val params = GridLayout.LayoutParams(
                GridLayout.spec(index / grid.columnCount, 1f),
                GridLayout.spec(index % grid.columnCount, 1f)
            ).apply {
                width = 0
                height = dp(42)
                setMargins(dp(4), dp(4), dp(4), dp(4))
            }
            grid.addView(button, params)
        }
        root.addView(grid, LinearLayout.LayoutParams(-1, -2))
        root.addView(Button(this).apply {
            text = "Скасувати"
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(0xFF555B66.toInt())
            }
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(10) })

        setContentView(root)
        window?.setBackgroundDrawableResource(android.R.color.transparent)
        window?.setLayout(
            minOf((resources.displayMetrics.widthPixels - dp(32)), dp(420)),
            WindowManager.LayoutParams.WRAP_CONTENT
        )
        window?.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        window?.attributes = window?.attributes?.apply { dimAmount = 0.45f }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()
}
