package io.github.aimindseye.sablehealthbridge

import io.github.aimindseye.sablehealthbridge.core.M7RecoveryMetric
import io.github.aimindseye.sablehealthbridge.core.M7RecoveryRow
import io.github.aimindseye.sablehealthbridge.core.M7_RECOVERY_DAYS
import io.github.aimindseye.sablehealthbridge.core.m7QualifyRows
import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

private const val RECOVERY_ROOT = "https://health.googleapis.com/v4/users/me/dataTypes/"
private const val PAGE_SIZE = 25
private const val MAX_PAGES = 4
private const val MAX_CURSOR = 8192
private const val MAX_SKIN_TEMP = 60.0

internal class M7RecoveryApi(
    private val request: (String, JSONObject?) -> JSONObject,
) {
    fun read(
        today: LocalDate,
        zone: ZoneId,
        now: Instant,
    ): List<M7RecoveryRow> =
        M7RecoveryMetric.entries.flatMap { metric ->
            m7Optional { daily(metric, today, zone, now) }
        }

    fun daily(
        metric: M7RecoveryMetric,
        today: LocalDate,
        zone: ZoneId,
        now: Instant,
    ): List<M7RecoveryRow> {
        val points = pages(metric, today)
        val first = today.minusDays(M7_RECOVERY_DAYS - 1)
        val dates = points.map { m7Day(metric, it) }
        require(dates.distinct().size == dates.size && dates.all { it in first..today })
        val rows = points.mapNotNull { m7DecodeRow(metric, it, zone, now) }
        return m7QualifyRows(rows, metric, today, zone)
    }

    private fun pages(
        metric: M7RecoveryMetric,
        today: LocalDate,
    ): List<JSONObject> {
        val points = mutableListOf<JSONObject>()
        val seen = mutableSetOf<String>()
        var token: String? = null
        repeat(MAX_PAGES) {
            val page = m4Envelope(request(m7RecoveryUrl(metric, today, token), null), "dataPoints")
            require(page.points.size <= PAGE_SIZE)
            points.addAll(page.points)
            val next = page.next ?: return points
            require(next.length <= MAX_CURSOR && seen.add(next))
            token = next
        }
        error("Recovery continuation limit")
    }
}

/** Per-stream denial must not discard already qualified M6 summaries. A rejected token still pauses the run. */
internal fun m7Optional(read: () -> List<M7RecoveryRow>): List<M7RecoveryRow> =
    try {
        read()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Hold) {
        if (failure.label == "M4 API HTTP 401") throw failure
        emptyList()
    } catch (_: Exception) {
        emptyList()
    }

internal fun m7RecoveryUrl(
    metric: M7RecoveryMetric,
    today: LocalDate,
    token: String?,
): String {
    val field = "${metric.wire.replace('-', '_')}.date"
    val first = today.minusDays(M7_RECOVERY_DAYS - 1)
    val filter = "$field >= \"$first\" AND $field < \"${today.plusDays(1)}\""
    val query = "filter=${URLEncoder.encode(filter, "UTF-8")}&pageSize=$PAGE_SIZE"
    val cursor = token?.let { "&pageToken=${URLEncoder.encode(it, "UTF-8")}" }.orEmpty()
    return "$RECOVERY_ROOT${metric.wire}/dataPoints:reconcile?$query$cursor"
}

internal fun m7DecodeRow(
    metric: M7RecoveryMetric,
    point: JSONObject,
    zone: ZoneId,
    now: Instant,
): M7RecoveryRow? {
    val payload = point.getJSONObject(m7Payload(metric))
    val day = m7Day(metric, point)
    val value = m7Value(metric, payload) ?: return null
    return M7RecoveryRow(metric, day, zone.id, value, now)
}

private fun m7Day(
    metric: M7RecoveryMetric,
    point: JSONObject,
): LocalDate = m4Date(point.getJSONObject(m7Payload(metric)).getJSONObject("date"))

private fun m7Payload(metric: M7RecoveryMetric): String =
    when (metric) {
        M7RecoveryMetric.RESTING_HR -> "dailyRestingHeartRate"
        M7RecoveryMetric.HRV -> "dailyHeartRateVariability"
        M7RecoveryMetric.SPO2 -> "dailyOxygenSaturation"
        M7RecoveryMetric.RESPIRATORY_RATE -> "dailyRespiratoryRate"
        M7RecoveryMetric.SKIN_DELTA -> "dailySleepTemperatureDerivations"
    }

private fun m7Value(
    metric: M7RecoveryMetric,
    payload: JSONObject,
): Double? =
    when (metric) {
        M7RecoveryMetric.RESTING_HR -> {
            val raw = payload.get("beatsPerMinute")
            require(raw is String && raw.matches(Regex("[0-9]+")))
            raw.toLong().toDouble()
        }
        M7RecoveryMetric.HRV -> m7OptionalNumber(payload, "averageHeartRateVariabilityMilliseconds")
        M7RecoveryMetric.SPO2 -> m7Number(payload, "averagePercentage")
        M7RecoveryMetric.RESPIRATORY_RATE -> m7Number(payload, "breathsPerMinute")
        M7RecoveryMetric.SKIN_DELTA -> m7SkinDelta(payload)
    }

private fun m7Number(
    payload: JSONObject,
    key: String,
): Double {
    val number = payload.get(key) as? Number ?: error("Numeric recovery field required")
    return number.toDouble().also { require(it.isFinite()) }
}

private fun m7OptionalNumber(
    payload: JSONObject,
    key: String,
): Double? = if (payload.has(key)) m7Number(payload, key) else null

private fun m7SkinDelta(payload: JSONObject): Double? {
    val nightly = m7Number(payload, "nightlyTemperatureCelsius")
    val baseline = m7OptionalNumber(payload, "baselineTemperatureCelsius") ?: return null
    require(nightly in 0.0..MAX_SKIN_TEMP && baseline in 0.0..MAX_SKIN_TEMP)
    return nightly - baseline
}
