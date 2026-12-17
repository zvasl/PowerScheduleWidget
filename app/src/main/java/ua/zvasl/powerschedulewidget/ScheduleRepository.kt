package ua.zvasl.powerschedulewidget

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.LocalTime
import java.time.format.DateTimeFormatter

data class ScheduleData(
    val region: String,
    val queue: String,
    val isOffNow: Boolean,
    val todayIntervals: List<String>,
    val tomorrowIntervals: List<String>,
    val tomorrowPublished: Boolean,
    val updatedAt: String,
    val source: String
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
            val today = intervals(queue.getJSONArray("todayIntervals"))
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
                operatorObj.optString("name", "Lapka.help API")
            )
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
            ScheduleData(root.getString("region"), root.getString("queue"), root.getBoolean("isOffNow"), readList("todayIntervals"), readList("tomorrowIntervals"), root.getBoolean("tomorrowPublished"), root.optString("updatedAt"), root.optString("source", "Lapka.help API"))
        } catch (_: Exception) { null }
    }

    private fun saveCached(context: Context, data: ScheduleData, regionSlug: String, queueId: String) {
        val root = JSONObject().put("regionSlug", regionSlug).put("queueId", queueId)
            .put("region", data.region).put("queue", data.queue).put("isOffNow", data.isOffNow)
            .put("todayIntervals", org.json.JSONArray(data.todayIntervals))
            .put("tomorrowIntervals", org.json.JSONArray(data.tomorrowIntervals))
            .put("tomorrowPublished", data.tomorrowPublished).put("updatedAt", data.updatedAt).put("source", data.source)
        SecureStore.prefs(context).edit().putString("schedule_cache", root.toString()).apply()
    }

    private fun intervals(array: org.json.JSONArray?): List<String> {
        if (array == null) return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            array.optJSONObject(i)?.let {
                "${it.optString("start")} – ${it.optString("end")}"
            }
        }
    }

    private fun enc(value: String) = URLEncoder.encode(value, "UTF-8")
}
