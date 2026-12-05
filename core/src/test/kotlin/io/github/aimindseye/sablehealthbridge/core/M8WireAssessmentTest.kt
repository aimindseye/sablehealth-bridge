package io.github.aimindseye.sablehealthbridge.core

import org.junit.Test

class M8WireAssessmentTest {
    @Test
    fun sleepRequiresCompleteKnownStagesAndBoundedOffsets() {
        val night = RingSleepDay(1, -60, 60, listOf(RingSleepPhase(2, 60), RingSleepPhase(3, 60)))
        check(assessRingSleep(null, 1) == RingWireAssessment.UNVERIFIED)
        check(assessRingSleep(listOf(night), 2) == RingWireAssessment.ABSENT)
        check(assessRingSleep(listOf(night), 1) == RingWireAssessment.STRUCTURALLY_CONSISTENT)
        val invalid =
            listOf(
                night.copy(startMinute = -1441),
                night.copy(endMinute = 1441),
                night.copy(startMinute = 60),
                night.copy(endMinute = -1),
                night.copy(startMinute = -1440, endMinute = 60),
                night.copy(phases = listOf(RingSleepPhase(0, 120))),
                night.copy(phases = listOf(RingSleepPhase(6, 120))),
                night.copy(phases = listOf(RingSleepPhase(2, -1))),
                night.copy(phases = listOf(RingSleepPhase(2, 119))),
            )
        invalid.forEach { check(assessRingSleep(listOf(it), 1) == RingWireAssessment.INCONSISTENT) }
        check(assessRingSleep(listOf(night, night), 1) == RingWireAssessment.INCONSISTENT)
    }

    @Test
    fun oxygenSeparatesUniformFullDayFromObservedRanges() {
        val uniform = List(24) { RingOxygenHour(1, it, 99, 99) }
        check(assessRingOxygen(null, 1) == RingWireAssessment.UNVERIFIED)
        check(assessRingOxygen(uniform, 2) == RingWireAssessment.ABSENT)
        check(assessRingOxygen(uniform, 1) == RingWireAssessment.UNIFORM_FULL_DAY)
        check(assessRingOxygen(uniform.dropLast(1), 1) == RingWireAssessment.STRUCTURALLY_CONSISTENT)
        val variable = uniform.dropLast(1) + RingOxygenHour(1, 23, 95, 99)
        check(assessRingOxygen(variable, 1) == RingWireAssessment.STRUCTURALLY_CONSISTENT)
        val invalid =
            listOf(
                RingOxygenHour(1, 24, 99, 99),
                RingOxygenHour(1, -1, 99, 99),
                RingOxygenHour(1, 0, 0, 99),
                RingOxygenHour(1, 0, 99, 98),
                RingOxygenHour(1, 0, 99, 101),
            )
        invalid.forEach { check(assessRingOxygen(listOf(it), 1) == RingWireAssessment.INCONSISTENT) }
        check(assessRingOxygen(uniform + uniform.first(), 1) == RingWireAssessment.INCONSISTENT)
    }
}
