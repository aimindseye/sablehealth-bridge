package io.github.aimindseye.sablehealthbridge

import org.junit.Test

class GoogleProvenanceCardsTest {
    @Test
    fun missingIdentityIsDisplayedWithoutInventingMetadata() {
        check(provenanceDetailLabel("") == "No additional metadata")
        check(provenanceDetailLabel("NO_RECORDS") == "No records returned")
        check(
            provenanceDetailLabel("platform=FITBIT app=MISSING device=UNKNOWN type=FITNESS_BAND method=DERIVED") ==
                "Platform: FITBIT · App: Not supplied\nDevice: Unknown · Type: FITNESS_BAND · Method: DERIVED",
        )
    }

    @Test
    fun allFourRoutesHaveIndependentStatus() {
        val report =
            "ORIGINAL: COMPLETE\nNO_RECORDS\n\n" +
                "GOOGLE_WEARABLES: PARTIAL\nfixture\n\nGOOGLE_SOURCES: READ_ERROR"
        val cards = provenanceCards(report)
        check(cards.map { it.status } == listOf("Checked", "Partial · page limit", "Read error", "Not observed"))
        check(cards.first().details == "NO_RECORDS" && cards[1].details == "fixture")
        check(cards.last().details.isEmpty())
    }
}
