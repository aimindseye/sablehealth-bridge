package io.github.aimindseye.sablehealthbridge

import io.github.aimindseye.sablehealthbridge.core.M4Summary
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

class M5SummaryPreviewTest {
    @Test
    fun summaryPreviewDoesNotClaimMeasurementAvailability() {
        val empty = M4Batch(emptyList(), 0, 0, 0)
        val day = LocalDate.parse("2026-12-03")
        val summary = M4Summary(day, "UTC", 100L, Instant.parse("2026-12-04T00:00:00Z"))
        val preview = M4Preview(empty, empty, summary, 0 to 0, summaryOnly = true)
        val outcome = m4PreviewOutcome(preview, "a".repeat(64))
        check(outcome.ready && !outcome.energyReady)
        check(outcome.details.contains("100") && !outcome.details.contains("SpO₂"))
        check(outcome.message.contains("Enable summaries"))
        val missing = m4PreviewOutcome(preview.copy(summary = summary.copy(steps = null)), "a".repeat(64))
        check(missing.ready && missing.details.contains("no data"))
    }
}
