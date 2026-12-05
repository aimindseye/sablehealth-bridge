package io.github.aimindseye.sablehealthbridge.core

import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

class RingRepeatAssessmentTest {
    private val day = RingDay(LocalDate.of(2026, 12, 4), ZoneOffset.UTC)
    private val preview =
        RingDayPreview(
            day,
            listOf(RingStepSlot(0, 10, 5), RingStepSlot(1, 20, 10)),
            listOf(RingPulseSlot(0, 70), RingPulseSlot(1, 71)),
        )

    @Test
    fun exactDecodedValuesMayArriveInDifferentOrder() {
        val reordered = preview.copy(steps = preview.steps.reversed(), pulse = preview.pulse.reversed())
        check(assessRingRepeat(preview, reordered, true) == RingRepeatAssessment.EXACT_DECODED_STEPS_AND_PULSE_MATCH)
        check(assessRingRepeat(null, preview, true) == RingRepeatAssessment.FIRST_READ)
        check(assessRingRepeat(preview, preview, false) == RingRepeatAssessment.INCOMPLETE)
    }

    @Test
    fun changedSlotValuesOrClockCannotPassEvenWhenTotalsMatch() {
        val changedSteps = preview.copy(steps = listOf(RingStepSlot(0, 20, 5), RingStepSlot(1, 10, 10)))
        val changedDistance = preview.copy(steps = listOf(RingStepSlot(0, 10, 6), RingStepSlot(1, 20, 10)))
        val changedPulse = preview.copy(pulse = listOf(RingPulseSlot(0, 71), RingPulseSlot(1, 70)))
        for (changed in listOf(changedSteps, changedDistance, changedPulse)) {
            check(assessRingRepeat(preview, changed, true) == RingRepeatAssessment.VALUES_CHANGED)
        }
        val changedDay = preview.copy(day = day.copy(date = day.date.plusDays(1)))
        val changedZone = preview.copy(day = day.copy(zone = ZoneId.of("America/New_York")))
        check(assessRingRepeat(preview, changedDay, true) == RingRepeatAssessment.DAY_OR_CLOCK_CHANGED)
        check(assessRingRepeat(preview, changedZone, true) == RingRepeatAssessment.DAY_OR_CLOCK_CHANGED)
    }
}
