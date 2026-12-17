package ua.zvasl.powerschedulewidget

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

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

            // isOffNow is required by the API. Never turn a missing/invalid value
            // into "power is on" by silently defaulting it to false.
            val isOffNow = live.getBoolean("isOffNow")
            val today = intervals(queue.getJSONArray("todayIntervals"))
            val tomorrowPublished =
                queue.has("tomorrowOffMinutes") && !queue.isNull("tomorrowOffMinutes")

            return ScheduleData(
                region.getString("name"),
                queue.getString("id"),
                isOffNow,
                today,
                intervals(queue.optJSONArray("tomorrowIntervals")),
                tomorrowPublished,
                operatorObj.optString("updatedAt", region.optString("updatedAt", "")),
                operatorObj.optString("name", "Lapka.help API")
            )
        } finally {
            connection.disconnect()
        }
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
