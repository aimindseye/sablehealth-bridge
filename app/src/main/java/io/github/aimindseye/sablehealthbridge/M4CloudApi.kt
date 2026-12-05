package io.github.aimindseye.sablehealthbridge

import io.github.aimindseye.sablehealthbridge.core.M4Metric
import io.github.aimindseye.sablehealthbridge.core.M4Observation
import io.github.aimindseye.sablehealthbridge.core.M4Page
import io.github.aimindseye.sablehealthbridge.core.M4Summary
import io.github.aimindseye.sablehealthbridge.core.M4Window
import io.github.aimindseye.sablehealthbridge.core.M6ActivityRow
import io.github.aimindseye.sablehealthbridge.core.M7RecoveryRow
import io.github.aimindseye.sablehealthbridge.core.m4FitbitSource
import io.github.aimindseye.sablehealthbridge.core.m4Offset
import io.github.aimindseye.sablehealthbridge.core.m4Pages
import io.github.aimindseye.sablehealthbridge.core.m4Unique
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

private const val M4_ROOT = "https://health.googleapis.com/v4/users/me/dataTypes/"
private const val M4_PAGE_SIZE = 1000
private const val M4_TIMEOUT = 30000

internal data class M4Batch(
    val records: List<M4Observation>,
    val held: Int,
    val samsung: Int,
    val other: Int,
    val invalid: Int = 0,
)

/** Fixed read-only RPC allowlist. Callers never supply an arbitrary URL. */
internal class M4CloudApi(
    private val access: String,
    private val open: (String) -> HttpURLConnection = { URI.create(it).toURL().openConnection() as HttpURLConnection },
) {
    fun batch(
        metric: M4Metric,
        window: M4Window,
        zone: ZoneId,
    ): M4Batch {
        val points = m4Pages { token -> m4Envelope(request(m4ListUrl(metric, window, token, zone)), "dataPoints") }
        return m4Decode(metric, window, points)
    }

    fun steps(
        day: LocalDate,
        zone: ZoneId,
        now: Instant,
    ): M4Summary {
        val end = day.plusDays(1)
        val body =
            JSONObject()
                .put("range", JSONObject().put("start", m4Civil(day)).put("end", m4Civil(end)))
                .put("windowSizeDays", 1)
        val page = m4Envelope(request("${M4_ROOT}steps/dataPoints:dailyRollUp", body), "rollupDataPoints")
        require(page.next == null && page.points.size <= 1) { "M4 unexpected rollup" }
        val point = page.points.singleOrNull()
        val steps = if (point == null) null else m4StepCount(point, day)
        return M4Summary(day, zone.id, steps, now)
    }

    fun activity(
        today: LocalDate,
        zone: ZoneId,
        now: Instant,
    ): List<M6ActivityRow> = M6ActivityApi(::request).read(today, zone, now)

    fun recovery(
        today: LocalDate,
        zone: ZoneId,
        now: Instant,
    ): List<M7RecoveryRow> = M7RecoveryApi(::request).read(today, zone, now)

    /** Cross-device preview only: source-attributed raw steps and daily oxygen, not an import. */
    fun samsungPresence(
        window: M4Window,
        zone: ZoneId,
    ): Pair<Int, Int> {
        val from = window.start.atZone(zone).toLocalDate()
        val until =
            window.end
                .atZone(zone)
                .toLocalDate()
                .plusDays(1)
        val steps =
            samsungCount(
                "steps",
                "steps.interval.civil_start_time",
                "${from}T00:00:00",
                "${until}T00:00:00",
                "steps",
            )
        val oxygen =
            samsungCount(
                "daily-oxygen-saturation",
                "daily_oxygen_saturation.date",
                from.toString(),
                until.toString(),
                "dailyOxygenSaturation",
            )
        return steps to oxygen
    }

    private fun samsungCount(
        type: String,
        field: String,
        from: String,
        until: String,
        payload: String,
    ): Int {
        require(type in setOf("steps", "daily-oxygen-saturation"))
        val points =
            m4Pages { token ->
                val filter = "$field >= \"$from\" AND $field < \"$until\""
                val params = linkedMapOf("filter" to filter, "pageSize" to M4_PAGE_SIZE.toString())
                if (token != null) params["pageToken"] = token
                val query =
                    params.entries.joinToString("&") { (key, value) ->
                        "$key=${URLEncoder.encode(value, "UTF-8")}"
                    }
                m4Envelope(request("$M4_ROOT$type/dataPoints?$query"), "dataPoints")
            }
        return points.count { point ->
            require(point.optJSONObject(payload) != null)
            val source = point.optJSONObject("dataSource")
            source?.optString("platform") == "HEALTH_CONNECT" &&
                source.optJSONObject("application")?.optString("packageName") == "com.sec.android.app.shealth"
        }
    }

    private fun request(
        url: String,
        body: JSONObject? = null,
    ): JSONObject {
        val connection = open(url)
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = M4_TIMEOUT
            connection.readTimeout = M4_TIMEOUT
            connection.useCaches = false
            connection.requestMethod = if (body == null) "GET" else "POST"
            connection.setRequestProperty("Authorization", "Bearer $access")
            connection.setRequestProperty("Accept", "application/json")
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val status = connection.responseCode
            if (status != HttpURLConnection.HTTP_OK) throw Hold("M4 API HTTP $status")
            val bytes = connection.inputStream.use(::m4ReadBounded)
            return JSONObject(bytes.toString(Charsets.UTF_8))
        } finally {
            connection.disconnect()
        }
    }
}

internal fun m4ListUrl(
    metric: M4Metric,
    window: M4Window,
    token: String?,
    zone: ZoneId,
): String {
    val field =
        when (metric) {
            M4Metric.OXYGEN -> "oxygen_saturation.sample_time.physical_time"
            M4Metric.ENERGY -> "active_energy_burned.interval.civil_start_time"
        }
    val start = if (metric == M4Metric.ENERGY) m4CivilFilterTime(window.start, zone) else window.start.toString()
    val end = if (metric == M4Metric.ENERGY) m4CivilFilterTime(window.end, zone) else window.end.toString()
    val filter = "$field >= \"$start\" AND $field < \"$end\""
    val params = linkedMapOf("filter" to filter, "pageSize" to M4_PAGE_SIZE.toString())
    if (token != null) params["pageToken"] = token
    return "$M4_ROOT${metric.wire}/dataPoints?" +
        params.entries.joinToString("&") { (key, value) ->
            "$key=${URLEncoder.encode(value, "UTF-8")}"
        }
}

internal fun m4Envelope(
    json: JSONObject,
    key: String,
): M4Page<JSONObject> {
    require(key == "dataPoints" || key == "rollupDataPoints")
    require(!json.has("error")) { "M4 response error" }
    require(json.keys().asSequence().all { it == key || it == "nextPageToken" }) { "M4 unknown envelope" }
    val records = if (json.has(key)) json.getJSONArray(key) else null
    require(records == null || records.length() <= M4_PAGE_SIZE) { "M4 page too large" }
    val points = if (records == null) emptyList() else List(records.length()) { records.getJSONObject(it) }
    val token =
        if (json.has("nextPageToken")) {
            json.get("nextPageToken") as? String ?: error("M4 invalid token")
        } else {
            null
        }
    require(points.isNotEmpty() || token.isNullOrEmpty()) { "M4 empty page with continuation" }
    return M4Page(points, token?.takeIf { it.isNotEmpty() })
}

internal fun m4Civil(day: LocalDate): JSONObject =
    JSONObject()
        .put(
            "date",
            JSONObject()
                .put("year", day.year)
                .put("month", day.monthValue)
                .put("day", day.dayOfMonth),
        ).put("time", JSONObject())

internal fun m4Date(json: JSONObject): LocalDate {
    val year = json.getInt("year")
    return LocalDate.of(year, json.getInt("month"), json.getInt("day"))
}

internal fun m4CheckCivil(
    value: JSONObject,
    name: String,
    instant: Instant,
    offset: ZoneOffset,
) {
    if (!value.has(name)) return
    val civil = value.getJSONObject(name)
    val time = civil.getJSONObject("time")
    val local =
        LocalDateTime.of(
            m4Date(civil.getJSONObject("date")),
            java.time.LocalTime.of(
                time.optInt("hours"),
                time.optInt("minutes"),
                time.optInt("seconds"),
                time.optInt("nanos"),
            ),
        )
    require(local == instant.atOffset(offset).toLocalDateTime()) { "M4 inconsistent civil timestamp" }
}

internal fun m4StepCount(
    point: JSONObject,
    day: LocalDate,
): Long? {
    require(m4Date(point.getJSONObject("civilStartTime").getJSONObject("date")) == day)
    require(m4Date(point.getJSONObject("civilEndTime").getJSONObject("date")) == day.plusDays(1))
    if (!point.has("steps")) return null
    val count = point.getJSONObject("steps").get("countSum")
    require(count is String && count.matches(Regex("[0-9]+")))
    return count.toLong()
}

internal fun m4Decode(
    metric: M4Metric,
    window: M4Window,
    points: List<JSONObject>,
): M4Batch {
    val eligible = mutableListOf<M4Observation>()
    var samsung = 0
    var other = 0
    var invalid = 0
    var outside = 0
    points.forEach { point ->
        val source = point.optJSONObject("dataSource")
        val platform = source?.optString("platform")
        val writer = source?.optJSONObject("application")?.optString("packageName")
        val displayName = source?.optJSONObject("device")?.optString("displayName")
        val method = source?.optString("recordingMethod")
        if (!m4FitbitSource(platform, displayName, method)) {
            if (platform == "HEALTH_CONNECT" && writer == "com.sec.android.app.shealth") samsung++ else other++
        } else {
            val parsed = runCatching { m4Observation(metric, point) }.getOrNull()
            when {
                parsed == null -> invalid++
                !parsed.within(window) -> outside++
                else -> eligible.add(parsed)
            }
        }
    }
    val unique = m4Unique(eligible)
    return M4Batch(unique, invalid + outside + eligible.size - unique.size, samsung, other, invalid)
}

internal fun m4Observation(
    metric: M4Metric,
    point: JSONObject,
): M4Observation =
    when (metric) {
        M4Metric.OXYGEN -> {
            val payload = point.getJSONObject("oxygenSaturation")
            val sample = payload.getJSONObject("sampleTime")
            val time = Instant.parse(sample.getString("physicalTime"))
            val offset = m4Offset(sample.getString("utcOffset"))
            m4CheckCivil(sample, "civilTime", time, offset)
            M4Observation(metric, time, time, offset, offset, m4Number(payload, "percentage"))
        }
        M4Metric.ENERGY -> {
            val payload = point.getJSONObject("activeEnergyBurned")
            val interval = payload.getJSONObject("interval")
            val start = Instant.parse(interval.getString("startTime"))
            val end = Instant.parse(interval.getString("endTime"))
            val startOffset = m4Offset(interval.getString("startUtcOffset"))
            val endOffset = m4Offset(interval.getString("endUtcOffset"))
            m4CheckCivil(interval, "civilStartTime", start, startOffset)
            m4CheckCivil(interval, "civilEndTime", end, endOffset)
            M4Observation(metric, start, end, startOffset, endOffset, m4Number(payload, "kcal"))
        }
    }

private fun m4Number(
    payload: JSONObject,
    key: String,
): Double = (payload.get(key) as? Number ?: error("M4 numeric field required")).toDouble()
