package ua.zvasl.powerschedulewidget

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.util.Log
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Records app/process lifecycle boundaries without changing widget behavior.
 * Wall-clock time correlates with the user's journal; elapsedRealtime measures
 * durations reliably even if the device clock changes.
 */
class ProcessTraceApplication : Application(), Application.ActivityLifecycleCallbacks {
    private val logger = Executors.newSingleThreadExecutor()
    private val startedActivities = AtomicInteger(0)
    private val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")

    override fun onCreate() {
        super.onCreate()
        trace("PROCESS_CREATE", "application created")
        registerActivityLifecycleCallbacks(this)
    }

    private fun trace(event: String, detail: String) {
        WidgetTrace.log(applicationContext, "LIFECYCLE_$event", "active_activities=${startedActivities.get()}; $detail")
    }

    override fun onActivityCreated(activity: Activity, state: Bundle?) =
        trace("ACTIVITY_CREATED", "activity=${activity.javaClass.simpleName}")

    override fun onActivityStarted(activity: Activity) {
        val count = startedActivities.incrementAndGet()
        trace("ACTIVITY_STARTED", "activity=${activity.javaClass.simpleName}; started_count=$count")
    }

    override fun onActivityResumed(activity: Activity) =
        trace("ACTIVITY_RESUMED", "activity=${activity.javaClass.simpleName}")

    override fun onActivityPaused(activity: Activity) =
        trace("ACTIVITY_PAUSED", "activity=${activity.javaClass.simpleName}")

    override fun onActivityStopped(activity: Activity) {
        val count = startedActivities.updateAndGet { (it - 1).coerceAtLeast(0) }
        trace("ACTIVITY_STOPPED", "activity=${activity.javaClass.simpleName}; started_count=$count")
    }

    override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) =
        trace("ACTIVITY_SAVE_STATE", "activity=${activity.javaClass.simpleName}")

    override fun onActivityDestroyed(activity: Activity) =
        trace("ACTIVITY_DESTROYED", "activity=${activity.javaClass.simpleName}")

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        trace("PROCESS_TRIM_MEMORY", "level=$level")
    }

    override fun onLowMemory() {
        super.onLowMemory()
        trace("PROCESS_LOW_MEMORY", "system reported low memory")
    }
}


/** Shared asynchronous timestamp logger for process and widget-host boundary tracing. */
object WidgetTrace {
    private val writer = Executors.newSingleThreadExecutor()
    private val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")

    fun log(context: android.content.Context, event: String, detail: String) {
        val wall = LocalDateTime.now().format(formatter)
        val elapsed = SystemClock.elapsedRealtime()
        val line = "TRACE $event; wall=$wall; elapsed_ms=$elapsed; pid=${Process.myPid()}; thread=${Thread.currentThread().name}; $detail"
        Log.i("PowerScheduleTrace", line)
        writer.execute { runCatching { UpdateHistory.diagnostic(context.applicationContext, line) } }
    }
}
