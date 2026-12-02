package io.github.aimindseye.sablehealthbridge

import org.junit.Test

class GoogleProvenanceCardsTest {
    @Test
    fun allFourRoutesHaveIndependentStatus() {
        val report =
            "ORIGINAL: COMPLETE\nNO_RECORDS\n\n" +
                "GOOGLE_WEARABLES: PARTIAL\nfixture\n\nGOOGLE_SOURCES: READ_ERROR"
        val cards = provenanceCards(report)
        check(cards.map { it.status } == listOf("Complete", "Partial · page limit", "Read error", "Not observed"))
        check(cards.first().details == "NO_RECORDS" && cards[1].details == "fixture")
        check(cards.last().details.isEmpty())
    }
}
