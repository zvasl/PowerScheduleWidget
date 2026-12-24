package ua.zvasl.powerschedulewidget

import android.content.Context
import java.time.LocalDateTime
import java.time.Duration
import java.time.format.DateTimeFormatter

object UpdateHistory {
    private const val KEY = "update_history_v1"
    private const val LIMIT = 200
    private val lock = Any()
    private val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    fun record(
        context: Context,
        automatic: Boolean,
        success: Boolean,
        detail: String,
        source: String = ScheduleRepository.source(context),
        queue: String = ""
    ) {
        val cleanDetail = detail.replace('\n', ' ').replace('\r', ' ').trim().take(1600)
        val type = if (automatic) "АВТОМАТИЧНЕ" else "РУЧНЕ / СИСТЕМНЕ"
        val result = if (success) "УСПІХ" else "ПОМИЛКА"
        val queuePart = if (queue.isBlank()) "" else " | черга=$queue"
        val line = "${LocalDateTime.now().format(formatter)} | $type | $result | джерело=$source$queuePart | $cleanDetail"
        synchronized(lock) {
            val prefs = SecureStore.prefs(context)
            val old = prefs.getString(KEY, "").orEmpty()
            val previous = old.lineSequence().filter { it.isNotBlank() }.lastOrNull()
            if (previous != null) {
                val sameEvent = previous.substringAfter(" | ") == line.substringAfter(" | ")
                val previousTime = runCatching { LocalDateTime.parse(previous.substringBefore(" | "), formatter) }.getOrNull()
                val currentTime = runCatching { LocalDateTime.parse(line.substringBefore(" | "), formatter) }.getOrNull()
                val withinTwoSeconds = previousTime != null && currentTime != null &&
                    kotlin.math.abs(Duration.between(previousTime, currentTime).seconds) <= 2
                if (sameEvent && withinTwoSeconds) return
            }
            val lines = (old.lineSequence().filter { it.isNotBlank() } + sequenceOf(line))
                .toList().takeLast(LIMIT)
            prefs.edit().putString(KEY, lines.joinToString("\n")).commit()
        }
    }


    fun diagnostic(context: Context, detail: String) {
        val cleanDetail = detail.replace('\\n', ' ').replace('\\r', ' ').trim().take(1200)
        val line = "${LocalDateTime.now().format(formatter)} | ДІАГНОСТИКА | $cleanDetail"
        synchronized(lock) {
            val prefs = SecureStore.prefs(context)
            val old = prefs.getString(KEY, "").orEmpty()
            val lines = (old.lineSequence().filter { it.isNotBlank() } + sequenceOf(line))
                .toList().takeLast(LIMIT)
            prefs.edit().putString(KEY, lines.joinToString("\\n")).commit()
        }
    }

    fun entries(context: Context): List<String> =
        SecureStore.prefs(context).getString(KEY, "").orEmpty()
            .lineSequence().filter { it.isNotBlank() }.toList().asReversed()

    fun errorText(error: Throwable): String {
        val parts = mutableListOf<String>()
        var current: Throwable? = error
        var depth = 0
        while (current != null && depth < 5) {
            val message = current.message?.takeIf { it.isNotBlank() }
            parts += if (message == null) current.javaClass.simpleName
                else "${current.javaClass.simpleName}: $message"
            current = current.cause
            depth++
        }
        return parts.joinToString(" ← ")
    }
}
