package io.github.aimindseye.sablehealthbridge.core

import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

class RingRolloverTest {
    private val day = RingDay(LocalDate.of(2026, 12, 5), ZoneOffset.UTC)

    // Observed offsets and total duration; individual stages are synthetic.
    private val overnight =
        RingSleepDay(1, 1350, 435, listOf(RingSleepPhase(2, 250), RingSleepPhase(4, 255), RingSleepPhase(5, 20)))

    @Test
    fun positiveRolloverMatchesEquivalentSignedOffset() {
        check(assessRingSleep(listOf(overnight), 1) == RingWireAssessment.STRUCTURALLY_CONSISTENT)
        val candidate = checkNotNull(ringSleepCandidate(listOf(overnight), 1, day))
        check(candidate.start == day.date.atStartOfDay().minusMinutes(90))
        check(candidate.end == day.date.atStartOfDay().plusMinutes(435))
        check(candidate.asleepMinutes == 505 && candidate.awakeMinutes == 20)
        val timeline = checkNotNull(ringSleepTimeline(listOf(overnight), 1, day))
        check(timeline.first().start == candidate.start && timeline.last().end == candidate.end)
        check(timeline.zipWithNext().all { (a, b) -> a.end == b.start })
        check(timeline == ringSleepTimeline(listOf(overnight.copy(startMinute = -90)), 1, day))
    }

    @Test
    fun rejectsDurationBoundsAndDuplicates() {
        val invalid =
            listOf(
                overnight.copy(endMinute = 434),
                overnight.copy(startMinute = 1440),
                overnight.copy(endMinute = -1),
                overnight.copy(startMinute = 435),
                overnight.copy(phases = listOf(RingSleepPhase(2, 524))),
                overnight.copy(phases = listOf(RingSleepPhase(1, 525))),
            )
        invalid.forEach { check(ringSleepCandidate(listOf(it), 1, day) == null) }
        check(ringSleepCandidate(listOf(overnight, overnight), 1, day) == null)
        check(ringSleepTimeline(listOf(overnight.copy(phases = listOf(RingSleepPhase(5, 525)))), 1, day) == null)
    }

    @Test
    fun rejectsCrossMidnightDstTransitions() {
        val zone = ZoneId.of("America/New_York")
        val spring = RingDay(LocalDate.of(2026, 3, 8), zone)
        val fall = RingDay(LocalDate.of(2026, 11, 1), zone)
        check(ringSleepTimeline(listOf(overnight), 1, spring) == null)
        check(ringSleepTimeline(listOf(overnight), 1, fall) == null)
        check(ringSleepTimeline(listOf(overnight), 1, RingDay(day.date, zone)) != null)
    }
}
