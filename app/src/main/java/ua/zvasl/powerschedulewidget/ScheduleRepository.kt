package ua.zvasl.powerschedulewidget

import android.content.Context
import android.util.Base64
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

class StaleScheduleRequestException : Exception("Налаштування джерела або черги змінилися під час оновлення.")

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
    val todaySkippedIndexes: List<Int> = emptyList(),
    val sourceId: String = "lapka",
    val todayPublished: Boolean = true,
    val designId: String = "design1"
)

object ScheduleRepository {
    private const val BASE = "https://api.lapka.help"
    private const val POWERON_BASE = "https://api-poweron.toe.com.ua/api/a_gpv_g"
    private data class PowerOnProfile(val cityId: String, val streetId: String, val house: String)
    private fun powerOnProfile(queue: String): PowerOnProfile = when (queue) {
        "1.1" -> PowerOnProfile("22163", "41577", "1")
        "1.2" -> PowerOnProfile("21752", "38399", "15")
        "2.1" -> PowerOnProfile("21142", "33748", "6")
        "2.2" -> PowerOnProfile("383", "3766", "10")
        "3.1" -> PowerOnProfile("21529", "36558", "31")
        "3.2" -> PowerOnProfile("1032", "42036", "45")
        "4.1" -> PowerOnProfile("1032", "47891", "23")
        "4.2" -> PowerOnProfile("20991", "32883", "4")
        "5.1" -> PowerOnProfile("22014", "40171", "2")
        "5.2" -> PowerOnProfile("21973", "39702", "20")
        "6.1" -> PowerOnProfile("22097", "41450", "5")
        "6.2" -> PowerOnProfile("514", "31361", "11")
        else -> throw IllegalStateException("Для черги $queue не налаштовано адресу PowerOn.")
    }
    private val zone = ZoneId.of("Europe/Kyiv")

    fun activeDesign(context: Context): String =
        (SecureStore.prefs(context).getString("widget_design", "design1") ?: "design1").let { if (it == "design2") "design2" else "design1" }

    fun source(context: Context, design: String = activeDesign(context)): String {
        val prefs = SecureStore.prefs(context)
        return prefs.getString("schedule_source_$design", prefs.getString("schedule_source", "lapka")) ?: "lapka"
    }

    fun fetch(context: Context, queueOverride: String? = null, design: String = activeDesign(context)): ScheduleData =
        if (source(context, design) == "poweron") fetchPowerOn(context, queueOverride, design) else fetchLapka(context, queueOverride, design)

    private fun fetchLapka(context: Context, queueOverride: String? = null, design: String): ScheduleData {
        val key = SecureStore.apiKey(context) ?: throw IllegalStateException("Додайте власний API-ключ Lapka у налаштуваннях.")
        val prefs = SecureStore.prefs(context)
        val regionSlug = prefs.getString("region_slug", "ternopil") ?: "ternopil"
        val queueId = queueOverride ?: (prefs.getString("queue_id", "3.1") ?: "3.1")
        val operator = prefs.getString("operator_key", "") ?: ""
        val path = "$BASE/v1/regions/${enc(regionSlug)}/queues/${enc(queueId)}" + if (operator.isBlank()) "" else "?operator=${enc(operator)}"
        val connection = (URL(path).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"; connectTimeout = 15000; readTimeout = 15000
            setRequestProperty("Authorization", "Bearer $key")
            setRequestProperty("Accept", "application/json")
        }
        try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val message = try { JSONObject(body).optJSONObject("error")?.optString("message") } catch (_: Exception) { null }
                throw IllegalStateException(message?.takeIf { it.isNotBlank() } ?: "Помилка API: HTTP $code")
            }
            val root = JSONObject(body)
            val live = root.getJSONObject("liveStatus")
            val queue = root.getJSONObject("queue")
            val region = root.getJSONObject("region")
            val todayArray = queue.getJSONArray("todayIntervals")
            val parsed = parseIntervals(todayArray)
            val data = ScheduleData(
                region.getString("name"), queue.getString("id"), live.getBoolean("isOffNow"),
                parsed.intervals, intervals(queue.optJSONArray("tomorrowIntervals")),
                queue.has("tomorrowOffMinutes") && !queue.isNull("tomorrowOffMinutes"),
                LocalTime.now(zone).format(DateTimeFormatter.ofPattern("HH:mm")),
                (root.optJSONObject("operator") ?: JSONObject()).optString("name", "Lapka.help API"),
                todayArray.length(), parsed.skippedIndexes, "lapka", true, design
            )
            if (source(context, design) != "lapka" || activeDesign(context) != design ||
                (prefs.getString("region_slug", "ternopil") ?: "ternopil") != regionSlug ||
                (queueOverride == null && (prefs.getString("queue_id", "3.1") ?: "3.1") != queueId) ||
                (queueOverride != null && !prefs.getBoolean("per_widget_queue_enabled", false))) throw StaleScheduleRequestException()
            saveCached(context, data, regionSlug, queueId, design)
            return data
        } finally { connection.disconnect() }
    }

    private fun fetchPowerOn(context: Context, queueOverride: String? = null, design: String): ScheduleData {
        val prefs = SecureStore.prefs(context)
        val group = queueOverride ?: (prefs.getString("poweron_queue_id", "3.1") ?: "3.1")
        val profile = powerOnProfile(group)
        val cityId = profile.cityId
        val streetId = profile.streetId
        val house = profile.house
        val now = ZonedDateTime.now(zone)
        val after = now.toLocalDate().minusDays(1).atTime(12, 0).atZone(ZoneOffset.UTC)
        val before = now.toLocalDate().plusDays(1).atStartOfDay(ZoneOffset.UTC)
        val query = "before=${enc(before.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME))}" +
            "&after=${enc(after.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME))}" +
            "&group%5B%5D=${enc(group)}&time=$cityId$streetId$house"
        // PowerOn expects the debug key to include the house number as well as city and street IDs.
        val debug = Base64.encodeToString("$cityId/$streetId/$house".toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        val connection = (URL("$POWERON_BASE?$query").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"; connectTimeout = 15000; readTimeout = 15000
            setRequestProperty("Accept", "application/ld+json, application/json, text/plain, */*")
            setRequestProperty("Origin", "https://poweron.toe.com.ua")
            setRequestProperty("Referer", "https://poweron.toe.com.ua/")
            setRequestProperty("X-debug-key", debug)
        }
        try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw IllegalStateException("PowerOn: помилка API HTTP $code")
            val root = try {
                JSONObject(body)
            } catch (e: Exception) {
                throw IllegalStateException("PowerOn повернув не JSON: ${body.take(180).replace("\\n", " ")}")
            }
            // PowerOn повертає hydra:member=null, коли графік ще не опубліковано.
            // Це штатна відсутність даних, а не помилка формату.
            val memberValue = root.opt("hydra:member")
            val members = when (memberValue) {
                null, org.json.JSONObject.NULL -> org.json.JSONArray()
                is org.json.JSONArray -> memberValue
                else -> throw IllegalStateException(
                    "PowerOn: неочікуваний тип hydra:member (${memberValue.javaClass.simpleName})."
                )
            }
            val today = now.toLocalDate()
            val tomorrow = today.plusDays(1)
            var todayTimes: JSONObject? = null
            var tomorrowTimes: JSONObject? = null
            for (i in 0 until members.length()) {
                val item = members.optJSONObject(i) ?: continue
                val date = item.optString("dateGraph").take(10)
                val times = item.optJSONObject("dataJson")?.optJSONObject(group)?.optJSONObject("times") ?: continue
                if (date == today.toString()) todayTimes = times
                if (date == tomorrow.toString()) tomorrowTimes = times
            }
            val todayGraphPublished = todayTimes != null
            val times = todayTimes ?: JSONObject()
            val formatter = DateTimeFormatter.ofPattern("HH:mm")
            val currentSlot = now.toLocalTime().withMinute(if (now.minute < 30) 0 else 30).withSecond(0).withNano(0)
            val currentCode = times.optString(currentSlot.format(formatter), "0")
            val data = ScheduleData(
                "Тернопільська обл.", group, currentCode == "1", powerOnIntervals(times),
                tomorrowTimes?.let { powerOnIntervals(it) }.orEmpty(), tomorrowTimes != null,
                LocalTime.now(zone).format(formatter), "PowerOn · Тернопільобленерго",
                times.length(), emptyList(), "poweron", todayGraphPublished, design
            )
            if (source(context, design) != "poweron" || activeDesign(context) != design ||
                (queueOverride == null && (prefs.getString("poweron_queue_id", "3.1") ?: "3.1") != group) ||
                (queueOverride != null && !prefs.getBoolean("per_widget_queue_enabled", false))) throw StaleScheduleRequestException()
            saveCached(context, data, "poweron", group, design)
            return data
        } finally { connection.disconnect() }
    }

    private fun powerOnIntervals(times: JSONObject): List<String> {
        val fmt = DateTimeFormatter.ofPattern("HH:mm")
        val slots = times.keys().asSequence().filter { times.optString(it) == "1" }
            .mapNotNull { try { LocalTime.parse(it, fmt) } catch (_: Exception) { null } }.sorted().toList()
        if (slots.isEmpty()) return emptyList()
        val result = mutableListOf<String>()
        var start = slots.first()
        var end = start.plusMinutes(30)
        for (slot in slots.drop(1)) {
            if (slot == end) end = end.plusMinutes(30)
            else { result += "${start.format(fmt)} – ${end.format(fmt)}"; start = slot; end = slot.plusMinutes(30) }
        }
        result += "${start.format(fmt)} – ${end.format(fmt)}"
        return result
    }

    fun cached(context: Context, queueOverride: String? = null, design: String = activeDesign(context)): ScheduleData? {
        return try {
        val prefs = SecureStore.prefs(context)
        val active = source(context, design)
        val queueId = queueOverride ?: if (active == "lapka") prefs.getString("queue_id", "3.1") ?: "3.1"
            else prefs.getString("poweron_queue_id", "3.1") ?: "3.1"
        val legacyQueueCache = if (active == "poweron") "schedule_cache_poweron_$queueId" else "schedule_cache_lapka_$queueId"
        val raw = (prefs.getString(cacheKey(design, active, queueId), null)
            ?: prefs.getString(legacyQueueCache, null)
            ?: if (design == activeDesign(context)) {
                if (active == "lapka") prefs.getString("schedule_cache", null)
                else if (queueId == "3.1") prefs.getString("schedule_cache_poweron", null) else null
            } else null) ?: return null
        val root = JSONObject(raw)
        val regionSlug = if (active == "lapka") prefs.getString("region_slug", "ternopil") ?: "ternopil" else "poweron"
        if (root.optString("regionSlug") != regionSlug || root.optString("queueId") != queueId) return null
        fun readList(name: String): List<String> {
            val a = root.optJSONArray(name) ?: return emptyList()
            return (0 until a.length()).map { a.getString(it) }
        }
        val today = readList("todayIntervals")
        val skipped = root.optJSONArray("todaySkippedIndexes")?.let { a -> (0 until a.length()).map { a.getInt(it) } }.orEmpty()
        ScheduleData(root.getString("region"), root.getString("queue"), root.getBoolean("isOffNow"),
            today, readList("tomorrowIntervals"), root.getBoolean("tomorrowPublished"), root.optString("updatedAt"),
            root.optString("source", "Lapka.help API"), root.optInt("todayRawCount", today.size), skipped,
            root.optString("sourceId", active), root.optBoolean("todayPublished", true), design)
        } catch (_: Exception) { null }
    }

    fun isCurrentData(context: Context, data: ScheduleData): Boolean {
        if (activeDesign(context) != data.designId || source(context, data.designId) != data.sourceId) return false
        val cached = cached(context, design = data.designId) ?: return false
        return cached.sourceId == data.sourceId && cached.region == data.region && cached.queue == data.queue &&
            cached.updatedAt == data.updatedAt && cached.todayIntervals == data.todayIntervals &&
            cached.tomorrowIntervals == data.tomorrowIntervals
    }

    private fun cacheKey(design: String, source: String, queueId: String) = "schedule_cache_${design}_${source}_$queueId"
    private fun saveCached(context: Context, data: ScheduleData, regionSlug: String, queueId: String, design: String) {
        val root = JSONObject().put("regionSlug", regionSlug).put("queueId", queueId)
            .put("region", data.region).put("queue", data.queue).put("isOffNow", data.isOffNow)
            .put("todayIntervals", org.json.JSONArray(data.todayIntervals))
            .put("tomorrowIntervals", org.json.JSONArray(data.tomorrowIntervals))
            .put("tomorrowPublished", data.tomorrowPublished).put("updatedAt", data.updatedAt)
            .put("source", data.source).put("sourceId", data.sourceId)
            .put("todayRawCount", data.todayRawCount).put("todaySkippedIndexes", org.json.JSONArray(data.todaySkippedIndexes))
            .put("todayPublished", data.todayPublished).put("designId", design)
        val prefs = SecureStore.prefs(context)
        prefs.edit().putString(cacheKey(design, data.sourceId, queueId), root.toString()).apply()
        if (design == activeDesign(context)) {
            if (data.sourceId == "lapka" && queueId == (prefs.getString("queue_id", "3.1") ?: "3.1")) prefs.edit().putString("schedule_cache", root.toString()).apply()
            if (data.sourceId == "poweron" && queueId == "3.1") prefs.edit().putString("schedule_cache_poweron", root.toString()).apply()
        }
    }

    private data class IntervalParseResult(val intervals: List<String>, val skippedIndexes: List<Int>)
    private fun parseIntervals(array: org.json.JSONArray): IntervalParseResult {
        val parsed = mutableListOf<String>(); val skipped = mutableListOf<Int>()
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i)
            if (item == null) { skipped += i + 1; continue }
            val start = item.optString("start").trim(); val end = item.optString("end").trim()
            if (start.isBlank() || end.isBlank()) skipped += i + 1 else parsed += "$start – $end"
        }
        return IntervalParseResult(parsed, skipped)
    }
    private fun intervals(array: org.json.JSONArray?): List<String> {
        if (array == null) return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            array.optJSONObject(i)?.let {
                val start = it.optString("start").trim(); val end = it.optString("end").trim()
                if (start.isBlank() || end.isBlank()) null else "$start – $end"
            }
        }
    }
    private fun enc(value: String) = URLEncoder.encode(value, "UTF-8")
}