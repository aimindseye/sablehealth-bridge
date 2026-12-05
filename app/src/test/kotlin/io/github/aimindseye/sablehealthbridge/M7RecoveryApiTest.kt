package io.github.aimindseye.sablehealthbridge

import io.github.aimindseye.sablehealthbridge.core.M7RecoveryMetric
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
class M7RecoveryApiTest {
    private val now = Instant.parse("2026-01-02T12:00:00Z")
    private val today = LocalDate.parse("2026-01-02")
    private val zone = ZoneOffset.UTC

    private fun point(
        name: String,
        fields: JSONObject,
        day: LocalDate = today,
    ): JSONObject = JSONObject().put(name, fields.put("date", m4Civil(day).getJSONObject("date")))

    private fun page(vararg points: JSONObject): JSONObject =
        JSONObject().put("dataPoints", JSONArray().apply { points.forEach { put(it) } })

    private fun oxygen(value: Double = 96.5): JSONObject {
        val fields = JSONObject().put("averagePercentage", value)
        return point("dailyOxygenSaturation", fields)
    }

    @Test
    fun fiveReadOnlyReconciledDailyQueriesUseProviderValues() {
        val calls = mutableListOf<String>()
        val api =
            M7RecoveryApi { url, body ->
                check(body == null)
                calls.add(url)
                when {
                    url.contains("/daily-resting-heart-rate/") ->
                        page(point("dailyRestingHeartRate", JSONObject().put("beatsPerMinute", "62")))
                    url.contains("/daily-heart-rate-variability/") ->
                        page(
                            point(
                                "dailyHeartRateVariability",
                                JSONObject().put("averageHeartRateVariabilityMilliseconds", 42.5),
                            ),
                        )
                    url.contains("/daily-oxygen-saturation/") -> page(oxygen())
                    url.contains("/daily-respiratory-rate/") ->
                        page(point("dailyRespiratoryRate", JSONObject().put("breathsPerMinute", 14.5)))
                    else ->
                        page(
                            point(
                                "dailySleepTemperatureDerivations",
                                JSONObject()
                                    .put("nightlyTemperatureCelsius", 31.5)
                                    .put("baselineTemperatureCelsius", 32.0),
                            ),
                        )
                }
            }
        val values = api.read(today, zone, now).associate { it.metric to it.value }
        check(values.size == 5 && calls.size == 5)
        check(calls.all { it.contains("/dataPoints:reconcile?") && it.contains("pageSize=25") })
        check(values[M7RecoveryMetric.RESTING_HR] == 62.0)
        check(values[M7RecoveryMetric.HRV] == 42.5)
        check(values[M7RecoveryMetric.SPO2] == 96.5)
        check(values[M7RecoveryMetric.RESPIRATORY_RATE] == 14.5)
        check(values[M7RecoveryMetric.SKIN_DELTA] == -0.5)
    }

    @Test
    fun missingOptionalFieldsNeverBecomeZeros() {
        val hrv = point("dailyHeartRateVariability", JSONObject().put("entropy", 5.0))
        val temperature = point("dailySleepTemperatureDerivations", JSONObject().put("nightlyTemperatureCelsius", 31.5))
        check(m7DecodeRow(M7RecoveryMetric.HRV, hrv, zone, now) == null)
        check(m7DecodeRow(M7RecoveryMetric.SKIN_DELTA, temperature, zone, now) == null)
        val wrong = point("dailyRestingHeartRate", JSONObject().put("beatsPerMinute", 62))
        check(runCatching { m7DecodeRow(M7RecoveryMetric.RESTING_HR, wrong, zone, now) }.isFailure)
        val stringOxygen = point("dailyOxygenSaturation", JSONObject().put("averagePercentage", "96"))
        check(runCatching { m7DecodeRow(M7RecoveryMetric.SPO2, stringOxygen, zone, now) }.isFailure)
        val invalid = oxygen(101.0)
        check(runCatching { m7DecodeRow(M7RecoveryMetric.SPO2, invalid, zone, now) }.isFailure)
        val skin = JSONObject().put("nightlyTemperatureCelsius", 70.0).put("baselineTemperatureCelsius", 32.0)
        val badTemperature = point("dailySleepTemperatureDerivations", skin)
        check(runCatching { m7DecodeRow(M7RecoveryMetric.SKIN_DELTA, badTemperature, zone, now) }.isFailure)
    }

    @Test
    fun authorizationAndCancellationKeepEstablishedRunBoundary() {
        check(runCatching { m7Optional { throw Hold("M4 API HTTP 401") } }.exceptionOrNull() is Hold)
        check(runCatching { m7Optional { throw CancellationException() } }.exceptionOrNull() is CancellationException)
    }

    @Test
    fun deniedOrUnavailableRecoveryDoesNotEraseOtherMetrics() {
        check(m7Optional { throw Hold("M4 API HTTP 403") }.isEmpty())
        check(m7Optional { throw Hold("M4 API HTTP 429") }.isEmpty())
        check(m7Optional { emptyList() }.isEmpty())
    }

    @Test
    fun completePaginationOnlyAndIsolatedInvalidSeries() {
        val metric = M7RecoveryMetric.SPO2
        val api =
            M7RecoveryApi { url, _ ->
                if (url.contains("pageToken=")) {
                    val older =
                        point("dailyOxygenSaturation", JSONObject().put("averagePercentage", 95.0), today.minusDays(1))
                    page(older)
                } else {
                    page(oxygen()).put("nextPageToken", "a+b")
                }
            }
        check(api.daily(metric, today, zone, now).map { it.value } == listOf(95.0, 96.5))
        check(m7RecoveryUrl(metric, today, "a+b").contains("pageToken=a%2Bb"))
        val loop = M7RecoveryApi { _, _ -> page(oxygen()).put("nextPageToken", "repeat") }
        check(runCatching { loop.daily(metric, today, zone, now) }.isFailure)
        val duplicate = M7RecoveryApi { _, _ -> page(oxygen(), oxygen()) }
        check(runCatching { duplicate.daily(metric, today, zone, now) }.isFailure)
        val outOfWindow =
            M7RecoveryApi { _, _ ->
                page(point("dailyOxygenSaturation", JSONObject().put("averagePercentage", 95.0), today.plusDays(1)))
            }
        check(runCatching { outOfWindow.daily(metric, today, zone, now) }.isFailure)
        val oversize = M7RecoveryApi { _, _ -> page(*Array(26) { oxygen() }) }
        check(runCatching { oversize.daily(metric, today, zone, now) }.isFailure)
        val mixed =
            M7RecoveryApi { url, _ ->
                if (url.contains("/daily-oxygen-saturation/")) page(oxygen()) else page(JSONObject())
            }
        check(mixed.read(today, zone, now).single().metric == metric)
    }
}
