package io.github.aimindseye.sablehealthbridge

import io.github.aimindseye.sablehealthbridge.core.RingBattery
import io.github.aimindseye.sablehealthbridge.core.RingDay
import io.github.aimindseye.sablehealthbridge.core.RingDayPreview
import io.github.aimindseye.sablehealthbridge.core.RingPulseSlot
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class RingPulseSummaryTest {
    @Test
    fun observedRangeAndMissingAreDistinct() {
        val day = RingDay(LocalDate.of(2026, 11, 30), ZoneOffset.UTC)
        val result =
            RingReadResult(RingBattery(90, false), "Fixture", RingDayPreview(day, emptyList(), emptyList()), null, null)
        check(ringPulseSummary(result) == "0 stored samples")
        val populated = result.copy(day = result.day.copy(pulse = listOf(RingPulseSlot(0, 80), RingPulseSlot(1, 60))))
        check(ringPulseSummary(populated) == "2 stored samples · 60–80 bpm")
        check(ringPulseSummary(populated.copy(pulseComplete = false)) == "Unverified")
    }
}
