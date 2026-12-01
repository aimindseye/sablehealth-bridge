package io.github.aimindseye.sablehealthbridge

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ProvenanceRouteCoverageTest {
    private val now = Instant.parse("2026-11-30T12:00:00Z")

    @Test
    fun retainsOnlyKnownLabelsAcrossPages() {
        var calls = 0
        val report =
            provenanceRouteReport(ProvenanceRoute.ORIGINAL, now) { url ->
                calls++
                if (calls == 2) check(url.contains("pageToken="))
                val device =
                    JSONObject()
                        .put("manufacturer", "Fitbit")
                        .put("displayName", "Air")
                val point =
                    JSONObject().put(
                        "dataSource",
                        JSONObject().put("device", device),
                    )
                JSONObject()
                    .put("dataPoints", JSONArray().put(point))
                    .apply { if (calls == 1) put("nextPageToken", "fixture-private") }
            }
        check(calls == 2 && report.contains("COMPLETE"))
        check(report.lines().count { it.contains("Fitbit Air") } == 1)
        check(!report.contains("fixture-private"))
    }

    @Test
    fun rejectsMalformedAndOversizedResponses() {
        val malformed =
            listOf(
                JSONObject().put("error", JSONObject()),
                JSONObject().put("dataPoints", "invalid"),
                JSONObject().put("dataPoints", JSONArray(List(26) { JSONObject() })),
                JSONObject().put("nextPageToken", "x".repeat(8193)),
            )
        for (page in malformed) {
            val result = googleProvenance(now) { page }
            check(result.lines().count { it.endsWith("READ_ERROR") } == ProvenanceRoute.entries.size)
        }
    }
}
