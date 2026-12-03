package io.github.aimindseye.sablehealthbridge

import io.github.aimindseye.sablehealthbridge.core.M4Metric
import io.github.aimindseye.sablehealthbridge.core.M4Window
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class M4CloudApiTest {
    private val window = M4Window(Instant.parse("2026-01-01T00:00:00Z"), Instant.parse("2026-01-02T00:00:00Z"))

    private fun oxygen() =
        JSONObject(
            """{"dataSource":{"platform":"FITBIT","device":{"displayName":"Fitbit Air"},""" +
                """"recordingMethod":"PASSIVELY_MEASURED"},"oxygenSaturation":{"percentage":96.1,""" +
                """"sampleTime":{"physicalTime":"2026-01-01T05:00:00Z","utcOffset":"-18000s",""" +
                """"civilTime":{"date":{"year":2026,"month":1,"day":1},"time":{}}}}}""",
        )

    @Test fun envelope() {
        check(m4Envelope(JSONObject("{}"), "dataPoints").points.isEmpty())
        check(m4Envelope(JSONObject("""{"dataPoints":[{}],"nextPageToken":"next"}"""), "dataPoints").next == "next")
        val emptyContinuation = JSONObject("""{"dataPoints":[],"nextPageToken":"next"}""")
        check(runCatching { m4Envelope(emptyContinuation, "dataPoints") }.isFailure)
        check(runCatching { m4Envelope(JSONObject("""{"dataPoints":null}"""), "dataPoints") }.isFailure)
        check(runCatching { m4Envelope(JSONObject("""{"unknown":[]}"""), "dataPoints") }.isFailure)
        check(runCatching { m4Envelope(JSONObject("""{"error":{}}"""), "dataPoints") }.isFailure)
        check(runCatching { m4Envelope(JSONObject("""{"nextPageToken":9}"""), "dataPoints") }.isFailure)
    }

    @Test fun oxygenSourceAndTime() {
        val valid = oxygen()
        check(m4Decode(M4Metric.OXYGEN, window, listOf(valid)).records.single().value == 96.1)
        val other = oxygen().apply { getJSONObject("dataSource").put("platform", "HEALTH_CONNECT") }
        check(m4Decode(M4Metric.OXYGEN, window, listOf(other)).other == 1)
        val wrong =
            oxygen().apply {
                getJSONObject("oxygenSaturation").getJSONObject("sampleTime").put("utcOffset", "0s")
            }
        check(m4Decode(M4Metric.OXYGEN, window, listOf(wrong)).held == 1)
        check(m4Decode(M4Metric.OXYGEN, window, listOf(valid, valid)).records.size == 1)
        val conflict = oxygen().apply { getJSONObject("oxygenSaturation").put("percentage", 91.0) }
        check(m4Decode(M4Metric.OXYGEN, window, listOf(valid, conflict)).records.isEmpty())
    }

    @Test fun intervalAndRollup() {
        val energy =
            JSONObject(
                """{"activeEnergyBurned":{"kcal":1.25,"interval":{"startTime":"2026-01-01T05:00:00Z",""" +
                    """"endTime":"2026-01-01T05:01:00Z","startUtcOffset":"-18000s",""" +
                    """"endUtcOffset":"-18000s"}}}""",
            )
        check(m4Observation(M4Metric.ENERGY, energy).value == 1.25)
        check(m4ListUrl(M4Metric.ENERGY, window, "a+b", java.time.ZoneOffset.UTC).contains("pageToken=a%2Bb"))
        val oxygenUrl = m4ListUrl(M4Metric.OXYGEN, window, null, java.time.ZoneOffset.UTC)
        check(oxygenUrl.contains("oxygen_saturation.sample_time.physical_time"))
        val day = LocalDate.parse("2026-01-01")
        val point =
            JSONObject(
                """{"civilStartTime":{"date":{"year":2026,"month":1,"day":1}},""" +
                    """"civilEndTime":{"date":{"year":2026,"month":1,"day":2}},"steps":{"countSum":"0"}}""",
            )
        check(m4StepCount(point, day) == 0L)
        point.remove("steps")
        check(m4StepCount(point, day) == null)
        check(runCatching { m4StepCount(point, day.plusDays(1)) }.isFailure)
    }

    @Test
    fun envelopesRejectOversizeAndWrongSchema() {
        val large = org.json.JSONArray()
        repeat(1001) { large.put(JSONObject()) }
        val envelope = JSONObject().put("dataPoints", large)
        check(runCatching { m4Envelope(envelope, "dataPoints") }.isFailure)
        check(runCatching { m4Envelope(JSONObject(), "unknownType") }.isFailure)
        val noContinuation = JSONObject().put("nextPageToken", "")
        check(m4Envelope(noContinuation, "dataPoints").next == null)
    }

    @Test
    fun outOfWindowForeignAndNonNumericSamplesAreHeld() {
        val outside = M4Window(window.end, window.end.plusSeconds(86400))
        val batch = m4Decode(M4Metric.OXYGEN, outside, listOf(oxygen()))
        check(batch.records.isEmpty() && batch.held == 1)
        val samsung =
            oxygen().apply {
                getJSONObject("dataSource")
                    .put("platform", "HEALTH_CONNECT")
                    .put("application", JSONObject().put("packageName", "com.sec.android.app.shealth"))
            }
        val wrongType = oxygen().apply { getJSONObject("oxygenSaturation").put("percentage", "96.1") }
        val held = m4Decode(M4Metric.OXYGEN, window, listOf(samsung, wrongType))
        check(held.records.isEmpty() && held.samsung == 1 && held.invalid == 1)
    }
}
