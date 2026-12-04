package io.github.aimindseye.sablehealthbridge

import io.github.aimindseye.sablehealthbridge.core.M6ActivityRow
import io.github.aimindseye.sablehealthbridge.core.M6Exercise
import io.github.aimindseye.sablehealthbridge.core.M6Metric
import io.github.aimindseye.sablehealthbridge.core.M6_ACTIVITY_DAYS
import io.github.aimindseye.sablehealthbridge.core.m4Offset
import io.github.aimindseye.sablehealthbridge.core.m6ExerciseRows
import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

private const val ACTIVITY_ROOT = "https://health.googleapis.com/v4/users/me/dataTypes/"
private const val EXERCISE_PAGE_SIZE = 25
private const val MAX_EXERCISE_PAGES = 4
private const val MILLIMETERS_PER_KM = 1_000_000.0

/** Uses only fixed read-only RPC paths, with the existing authenticated bounded transport. */
internal class M6ActivityApi(
    private val request: (String, JSONObject?) -> JSONObject,
) {
    fun read(
        today: LocalDate,
        zone: ZoneId,
        now: Instant,
    ): List<M6ActivityRow> {
        val daily =
            listOf(M6Metric.DISTANCE, M6Metric.ACTIVE_CALORIES, M6Metric.TOTAL_CALORIES).flatMap { metric ->
                m6Optional { daily(metric, today, zone, now) }
            }
        return daily + m6Optional { exercise(today, zone, now) }
    }

    fun daily(
        metric: M6Metric,
        today: LocalDate,
        zone: ZoneId,
        now: Instant,
    ): List<M6ActivityRow> {
        val first = today.minusDays(M6_ACTIVITY_DAYS - 1)
        val range = JSONObject().put("start", m4Civil(first)).put("end", m4Civil(today.plusDays(1)))
        val body = JSONObject().put("range", range).put("windowSizeDays", 1).put("pageSize", M6_ACTIVITY_DAYS)
        val page = m4Envelope(request("$ACTIVITY_ROOT${metric.wire}/dataPoints:dailyRollUp", body), "rollupDataPoints")
        require(page.next == null && page.points.size <= M6_ACTIVITY_DAYS)
        val rows = page.points.map { m6DailyRow(metric, it, zone, now) }
        require(rows.map { it.day }.distinct().size == rows.size && rows.all { it.day in first..today })
        return rows
    }

    private fun exercise(
        today: LocalDate,
        zone: ZoneId,
        now: Instant,
    ): List<M6ActivityRow> {
        val points = mutableListOf<JSONObject>()
        val seen = mutableSetOf<String>()
        var token: String? = null
        repeat(MAX_EXERCISE_PAGES) {
            val page = m4Envelope(request(m6ExerciseUrl(today, token), null), "dataPoints")
            require(page.points.size <= EXERCISE_PAGE_SIZE)
            points.addAll(page.points)
            val next = page.next ?: return m6ExerciseRows(points.map { m6Exercise(it, zone) }, today, zone, now)
            require(seen.add(next) && next.length <= M6_CURSOR_LIMIT)
            token = next
        }
        error("Exercise continuation limit")
    }
}

private const val M6_CURSOR_LIMIT = 8192

internal fun m6Optional(read: () -> List<M6ActivityRow>): List<M6ActivityRow> =
    try {
        read()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Hold) {
        if (m4FailureStatus(failure.label) == M4Status.AUTH_REQUIRED) throw failure
        emptyList()
    } catch (_: Exception) {
        emptyList()
    }

internal fun m6ExerciseUrl(
    today: LocalDate,
    token: String?,
): String {
    val field = "exercise.interval.civil_start_time"
    val first = today.minusDays(M6_ACTIVITY_DAYS - 1)
    val filter = "$field >= \"$first\" AND $field < \"${today.plusDays(1)}\""
    val query = "filter=${URLEncoder.encode(filter, "UTF-8")}&pageSize=$EXERCISE_PAGE_SIZE"
    val continuation = token?.let { "&pageToken=${URLEncoder.encode(it, "UTF-8")}" }.orEmpty()
    return "${ACTIVITY_ROOT}exercise/dataPoints:reconcile?$query$continuation"
}

internal fun m6DailyRow(
    metric: M6Metric,
    point: JSONObject,
    zone: ZoneId,
    now: Instant,
): M6ActivityRow {
    val day = m4Date(point.getJSONObject("civilStartTime").getJSONObject("date"))
    require(m4Date(point.getJSONObject("civilEndTime").getJSONObject("date")) == day.plusDays(1))
    val value =
        when (metric) {
            M6Metric.DISTANCE -> {
                val raw = point.getJSONObject("distance").get("millimetersSum")
                require(raw is String && raw.matches(Regex("[0-9]+")))
                raw.toLong() / MILLIMETERS_PER_KM
            }
            M6Metric.ACTIVE_CALORIES -> m6Kcal(point, "activeEnergyBurned")
            M6Metric.TOTAL_CALORIES -> m6Kcal(point, "totalCalories")
            else -> error("Not a daily rollup")
        }
    return M6ActivityRow(metric, day, zone.id, value, now)
}

private fun m6Kcal(
    point: JSONObject,
    payload: String,
): Double = (point.getJSONObject(payload).get("kcalSum") as? Number ?: error("Numeric kcal required")).toDouble()

internal fun m6Exercise(
    point: JSONObject,
    zone: ZoneId,
): M6Exercise {
    val interval = point.getJSONObject("exercise").getJSONObject("interval")
    val start = Instant.parse(interval.getString("startTime"))
    val end = Instant.parse(interval.getString("endTime"))
    val startOffset = m4Offset(interval.getString("startUtcOffset"))
    val endOffset = m4Offset(interval.getString("endUtcOffset"))
    require(zone.rules.getOffset(start) == startOffset && zone.rules.getOffset(end) == endOffset)
    m4CheckCivil(interval, "civilStartTime", start, startOffset)
    m4CheckCivil(interval, "civilEndTime", end, endOffset)
    return M6Exercise(start, end)
}
