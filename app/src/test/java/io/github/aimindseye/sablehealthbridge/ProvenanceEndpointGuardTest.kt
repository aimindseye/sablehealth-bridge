package io.github.aimindseye.sablehealthbridge

import org.junit.Test
import java.util.UUID

class ProvenanceEndpointGuardTest {
    @Test
    fun rejectsNonGoogleAndOtherGooglePathsBeforeNetwork() {
        val access = UUID.randomUUID().toString()
        val invalid =
            listOf(
                "https://example.invalid/v4/users/me/dataTypes/sleep/dataPoints?filter=fixture",
                "https://health.googleapis.com/v4/users/me/dataTypes/steps/dataPoints?filter=fixture",
                "http://health.googleapis.com/v4/users/me/dataTypes/sleep/dataPoints?filter=fixture",
                "https://health.googleapis.com/v4/users/me/dataTypes/sleep/dataPoints",
                "https://health.googleapis.com/v4/users/me/dataTypes/sleep/dataPoints:reconcile",
            )
        invalid.forEach { url ->
            check(runCatching { fetchProvenancePage(url, access) }.exceptionOrNull() is IllegalArgumentException)
        }
    }
}
