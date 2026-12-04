package io.github.aimindseye.sablehealthbridge

import io.github.aimindseye.sablehealthbridge.core.M6Metric
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class M6ActivityApiTest {
    private val now = Instant.parse("2026-12-04T12:00:00Z")
    private val day = LocalDate.parse("2026-12-04")
    private val zone = ZoneOffset.UTC

    private fun point(
        key: String,
        value: JSONObject,
    ): JSONObject =
        JSONObject()
            .put("civilStartTime", m4Civil(day))
            .put("civilEndTime", m4Civil(day.plusDays(1)))
            .put(key, value)

    private fun session(): JSONObject =
        JSONObject(
            """{"exercise":{"interval":{"startTime":"2026-12-04T10:00:00Z","endTime":"2026-12-04T10:30:00Z",""" +
                """"startUtcOffset":"0s","endUtcOffset":"0s"}}}""",
        )

    private fun rollup(point: JSONObject): JSONObject = JSONObject().put("rollupDataPoints", JSONArray().put(point))

    @Test
    fun readsAllMetricsThroughFixedEndpointsAndNoWrites() {
        val calls = mutableListOf<String>()
        val api =
            M6ActivityApi { url, body ->
                calls.add(url)
                when {
                    url.contains("/distance/") ->
                        rollup(point("distance", JSONObject().put("millimetersSum", "1250000")))
                    url.contains("/active-energy-burned/") ->
                        rollup(point("activeEnergyBurned", JSONObject().put("kcalSum", 95.5)))
                    url.contains("/total-calories/") ->
                        rollup(point("totalCalories", JSONObject().put("kcalSum", 512.25)))
                    else -> {
                        check(body == null && url.contains("/exercise/dataPoints:reconcile?"))
                        JSONObject().put("dataPoints", JSONArray().put(session()))
                    }
                }
            }
        val rows = api.read(day, zone, now)
        check(calls.size == 4 && calls.all { it.startsWith("https://health.googleapis.com/v4/users/me/") })
        val today = rows.filter { it.day == day }.associate { it.metric to it.value }
        check(today[M6Metric.DISTANCE] == 1.25)
        check(today[M6Metric.ACTIVE_CALORIES] == 95.5 && today[M6Metric.TOTAL_CALORIES] == 512.25)
        check(today[M6Metric.EXERCISE_SESSIONS] == 1.0 && today[M6Metric.EXERCISE_DURATION] == 30.0)
    }

    @Test
    fun invalidMetricsFailIndependentlyAndContinuationIsBounded() {
        val api =
            M6ActivityApi { url, _ ->
                when {
                    url.contains("/distance/") -> rollup(point("distance", JSONObject().put("millimetersSum", -1)))
                    url.contains("/active-energy-burned/") -> throw Hold("M4 API HTTP 429")
                    url.contains("/total-calories/") -> rollup(point("totalCalories", JSONObject().put("kcalSum", 512)))
                    else -> JSONObject().put("dataPoints", JSONArray().put(session())).put("nextPageToken", "repeat")
                }
            }
        check(api.read(day, zone, now).single().metric == M6Metric.TOTAL_CALORIES)
        check(m6ExerciseUrl(day, "a+b").contains("pageToken=a%2Bb"))
    }

    @Test
    fun authorizationAndCancellationPropagate() {
        check(runCatching { m6Optional { throw Hold("M4 API HTTP 401") } }.exceptionOrNull() is Hold)
        check(runCatching { m6Optional { throw CancellationException() } }.exceptionOrNull() is CancellationException)
    }

    @Test
    fun malformedOptionalResultIsNotPublished() {
        check(m6Optional { throw IllegalArgumentException() }.isEmpty())
    }

    @Test
    fun wrongDayDuplicatePageAndInvalidUnitsAreRejected() {
        val valid = point("distance", JSONObject().put("millimetersSum", "0"))
        check(m6DailyRow(M6Metric.DISTANCE, valid, zone, now).value == 0.0)
        val invalid = point("totalCalories", JSONObject().put("kcalSum", "7"))
        check(runCatching { m6DailyRow(M6Metric.TOTAL_CALORIES, invalid, zone, now) }.isFailure)
        check(runCatching { m6DailyRow(M6Metric.EXERCISE_SESSIONS, valid, zone, now) }.isFailure)
        val wrong = JSONObject(valid.toString()).put("civilEndTime", m4Civil(day))
        check(runCatching { m6DailyRow(M6Metric.DISTANCE, wrong, zone, now) }.isFailure)
        val duplicate = JSONObject().put("rollupDataPoints", JSONArray().put(valid).put(valid))
        val api = M6ActivityApi { _, _ -> duplicate }
        check(runCatching { api.daily(M6Metric.DISTANCE, day, zone, now) }.isFailure)
        val continuation = M6ActivityApi { _, _ -> rollup(valid).put("nextPageToken", "more") }
        check(runCatching { continuation.daily(M6Metric.DISTANCE, day, zone, now) }.isFailure)
        check(runCatching { m6Exercise(session(), ZoneOffset.ofHours(1)) }.isFailure)
        val empty = M6ActivityApi { _, _ -> JSONObject() }
        check(empty.daily(M6Metric.DISTANCE, day, zone, now).isEmpty())
    }
}
