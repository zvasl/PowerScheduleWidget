package ua.zvasl.powerschedulewidget

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.LocalTime
import java.time.format.DateTimeFormatter

class StaleScheduleRequestException : Exception("Налаштування області або черги змінилися під час оновлення.")

data class ScheduleData(
    val region: String,
    val queue: String,
    val isOffNow: Boolean,
    val todayIntervals: List<String>,
    val tomorrowIntervals: List<String>,
    val tomorrowPublished: Boolean,
    val updatedAt: String,
    val source: String,
    val todayRawCount: Int = todayIntervals.size,
    val todaySkippedIndexes: List<Int> = emptyList()
)

object ScheduleRepository {
    private const val BASE = "https://api.lapka.help"

    fun fetch(context: Context): ScheduleData {
        val key = SecureStore.apiKey(context)
            ?: throw IllegalStateException("Додайте власний API-ключ Lapka у налаштуваннях.")
        val prefs = SecureStore.prefs(context)
        val regionSlug = prefs.getString("region_slug", "ternopil") ?: "ternopil"
        val queueId = prefs.getString("queue_id", "3.1") ?: "3.1"
        val operator = prefs.getString("operator_key", "") ?: ""
        val path = "$BASE/v1/regions/${enc(regionSlug)}/queues/${enc(queueId)}" +
            if (operator.isBlank()) "" else "?operator=${enc(operator)}"

        val connection = (URL(path).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15000
            readTimeout = 15000
            setRequestProperty("Authorization", "Bearer $key")
            setRequestProperty("Accept", "application/json")
        }

        try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val message = try {
                    JSONObject(body).optJSONObject("error")?.optString("message")
                } catch (_: Exception) {
                    null
                }
                throw IllegalStateException(
                    message?.takeIf { it.isNotBlank() } ?: "Помилка API: HTTP $code"
                )
            }

            val root = JSONObject(body)
            val live = root.getJSONObject("liveStatus")
            val queue = root.getJSONObject("queue")
            val region = root.getJSONObject("region")
            val operatorObj = root.optJSONObject("operator") ?: JSONObject()

            val isOffNow = live.getBoolean("isOffNow")
            val todayArray = queue.getJSONArray("todayIntervals")
            val todayParse = parseIntervals(todayArray)
            val today = todayParse.intervals
            val tomorrowPublished =
                queue.has("tomorrowOffMinutes") && !queue.isNull("tomorrowOffMinutes")

            // Record the successful fetch time on this phone, not the schedule publication time.
            val fetchedAt = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))

            val data = ScheduleData(
                region.getString("name"),
                queue.getString("id"),
                isOffNow,
                today,
                intervals(queue.optJSONArray("tomorrowIntervals")),
                tomorrowPublished,
                fetchedAt,
                operatorObj.optString("name", "Lapka.help API"),
                todayArray.length(),
                todayParse.skippedIndexes
            )
            // Не дозволяємо запиту зі старими параметрами перезаписати кеш після зміни налаштувань.
            if ((prefs.getString("region_slug", "ternopil") ?: "ternopil") != regionSlug ||
                (prefs.getString("queue_id", "3.1") ?: "3.1") != queueId
            ) {
                throw StaleScheduleRequestException()
            }
            saveCached(context, data, regionSlug, queueId)
            return data
        } finally {
            connection.disconnect()
        }
    }

    fun cached(context: Context): ScheduleData? {
        return try {
            val prefs = SecureStore.prefs(context)
            val raw = prefs.getString("schedule_cache", null) ?: return null
            val root = JSONObject(raw)
            val regionSlug = prefs.getString("region_slug", "ternopil") ?: "ternopil"
            val queueId = prefs.getString("queue_id", "3.1") ?: "3.1"
            if (root.optString("regionSlug") != regionSlug || root.optString("queueId") != queueId) return null
            fun readList(name: String): List<String> {
                val array = root.optJSONArray(name) ?: return emptyList()
                return (0 until array.length()).map { array.getString(it) }
            }
            val todayList = readList("todayIntervals")
            val skipped = root.optJSONArray("todaySkippedIndexes")?.let { a -> (0 until a.length()).map { a.getInt(it) } }.orEmpty()
            ScheduleData(root.getString("region"), root.getString("queue"), root.getBoolean("isOffNow"), todayList, readList("tomorrowIntervals"), root.getBoolean("tomorrowPublished"), root.optString("updatedAt"), root.optString("source", "Lapka.help API"), root.optInt("todayRawCount", todayList.size), skipped)
        } catch (_: Exception) { null }
    }

    fun isCurrentData(context: Context, data: ScheduleData): Boolean {
        val cached = cached(context) ?: return false
        return cached.region == data.region &&
            cached.queue == data.queue &&
            cached.updatedAt == data.updatedAt &&
            cached.todayIntervals == data.todayIntervals &&
            cached.tomorrowIntervals == data.tomorrowIntervals
    }

    private fun saveCached(context: Context, data: ScheduleData, regionSlug: String, queueId: String) {
        val root = JSONObject().put("regionSlug", regionSlug).put("queueId", queueId)
            .put("region", data.region).put("queue", data.queue).put("isOffNow", data.isOffNow)
            .put("todayIntervals", org.json.JSONArray(data.todayIntervals))
            .put("tomorrowIntervals", org.json.JSONArray(data.tomorrowIntervals))
            .put("tomorrowPublished", data.tomorrowPublished).put("updatedAt", data.updatedAt).put("source", data.source)
            .put("todayRawCount", data.todayRawCount)
            .put("todaySkippedIndexes", org.json.JSONArray(data.todaySkippedIndexes))
        SecureStore.prefs(context).edit().putString("schedule_cache", root.toString()).apply()
    }

    private data class IntervalParseResult(val intervals: List<String>, val skippedIndexes: List<Int>)

    private fun parseIntervals(array: org.json.JSONArray): IntervalParseResult {
        val parsed = mutableListOf<String>()
        val skipped = mutableListOf<Int>()
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i)
            if (item == null) {
                skipped += i + 1
                continue
            }
            val start = item.optString("start").trim()
            val end = item.optString("end").trim()
            if (start.isBlank() || end.isBlank()) {
                skipped += i + 1
                continue
            }
            parsed += "$start – $end"
        }
        return IntervalParseResult(parsed, skipped)
    }

    private fun intervals(array: org.json.JSONArray?): List<String> {
        if (array == null) return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            array.optJSONObject(i)?.let {
                val start = it.optString("start").trim()
                val end = it.optString("end").trim()
                if (start.isBlank() || end.isBlank()) null else "$start – $end"
            }
        }
    }

    private fun enc(value: String) = URLEncoder.encode(value, "UTF-8")
}
