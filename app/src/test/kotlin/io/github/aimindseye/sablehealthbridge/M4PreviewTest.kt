package io.github.aimindseye.sablehealthbridge

import io.github.aimindseye.sablehealthbridge.core.M4Metric
import io.github.aimindseye.sablehealthbridge.core.M4Observation
import io.github.aimindseye.sablehealthbridge.core.M4Summary
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class M4PreviewTest {
    private val time = Instant.parse("2026-01-02T01:00:00Z")
    private val day = LocalDate.parse("2026-01-01")
    private val binding = "a".repeat(64)
    private val oxygen = M4Observation(M4Metric.OXYGEN, time, time, ZoneOffset.UTC, ZoneOffset.UTC, 96.0)
    private val energy = oxygen.copy(metric = M4Metric.ENERGY, end = time.plusSeconds(60), value = 1.5)
    private val preview =
        M4Preview(
            M4Batch(listOf(oxygen), 2, 0, 3),
            M4Batch(listOf(energy), 4, 0, 5),
            M4Summary(day, "UTC", 100L, time),
            6 to 7,
        )

    @Test
    fun qualifiedPreviewRetainsCountsAndNoWritesMessage() {
        val outcome = m4PreviewOutcome(preview, binding)
        check(outcome.ready && outcome.energyReady)
        check(outcome.details.contains("held 2") && outcome.details.contains("held 4"))
        check(outcome.details.contains("Other sources held: 8") && outcome.details.contains("Previous day steps: 100"))
        check(outcome.message.contains("No writes yet"))
    }

    @Test
    fun incompleteAndEmptyAreDistinct() {
        val malformed = m4PreviewOutcome(preview.copy(oxygen = preview.oxygen.copy(invalid = 1)), binding)
        check(!malformed.ready && !malformed.energyReady && malformed.message.contains("not enabled"))
        val empty =
            preview.copy(
                energy = preview.energy.copy(records = emptyList()),
                summary = preview.summary.copy(steps = null),
            )
        val outcome = m4PreviewOutcome(empty, binding)
        check(outcome.ready && !outcome.energyReady && outcome.details.contains("no data"))
    }
}
