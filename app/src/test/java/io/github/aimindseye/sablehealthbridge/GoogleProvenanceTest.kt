package io.github.aimindseye.sablehealthbridge

import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GoogleProvenanceTest {
    private val now = Instant.parse("2026-11-30T12:00:00Z")

    @Test
    fun routesAndRedaction() {
        val original = provenanceUrl(ProvenanceRoute.ORIGINAL, now, "")
        assertFalse(original.contains("dataSourceFamily"))
        assertFalse(original.contains(":reconcile"))
        for (route in ProvenanceRoute.entries.drop(1)) {
            val url = provenanceUrl(route, now, "a+b")
            assertTrue(url.contains(":reconcile"))
            assertTrue(url.contains(requireNotNull(route.family)))
            assertTrue(url.contains("a%2Bb"))
        }
        val point =
            JSONObject(
                """
                {
                    "dataSource":{
                        "platform":"HEALTH_CONNECT",
                        "application":{"packageName":"com.sec.android.app.shealth"},
                        "device":{"manufacturer":"Samsung","displayName":"Galaxy Watch Ultra","formFactor":"WATCH"},
                        "recordingMethod":"PASSIVELY_MEASURED"
                    },
                    "name":"PRIVATE"
                }
                """.trimIndent(),
            )
        val label = provenanceLabel(point)
        assertTrue(label.contains("Galaxy Watch Ultra"))
        assertTrue(label.contains("Samsung Health"))
        assertFalse(label.contains("PRIVATE"))
        assertTrue(provenanceLabel(JSONObject()).contains("device=MISSING"))
    }

    @Test
    fun paginationAndFailure() {
        val result = provenanceRouteReport(ProvenanceRoute.ORIGINAL, now) { JSONObject("{}") }
        assertTrue(result.contains("COMPLETE"))
        assertTrue(result.contains("NO_RECORDS"))
        var index = 0
        val partial =
            provenanceRouteReport(ProvenanceRoute.ORIGINAL, now) {
                JSONObject().put("nextPageToken", (++index).toString())
            }
        assertTrue(partial.contains("PARTIAL"))
        val failed = googleProvenance(now) { JSONObject().put("nextPageToken", "REPEATED_SECRET") }
        assertTrue(failed.contains("READ_ERROR"))
        assertFalse(failed.contains("REPEATED_SECRET"))
    }
}
