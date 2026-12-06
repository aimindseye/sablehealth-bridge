package io.github.aimindseye.sablehealthbridge.core

import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

class RingSleepTimelineTest {
    private val day = RingDay(LocalDate.of(2026, 12, 4), ZoneOffset.UTC)
    private val night =
        RingSleepDay(1, 15, 35, listOf(RingSleepPhase(2, 10), RingSleepPhase(5, 3), RingSleepPhase(4, 7)))

    @Test
    fun contiguousSameDayStages() {
        val stages = checkNotNull(ringSleepTimeline(listOf(night), 1, day))
        check(stages.map { it.type } == listOf(2, 5, 4))
        check(stages.first().start == day.date.atStartOfDay().plusMinutes(15))
        check(stages.last().end == day.date.atStartOfDay().plusMinutes(35))
        check(stages.zipWithNext().all { (a, b) -> a.end == b.start })
    }

    @Test
    fun rejectsUnqualifiedSessions() {
        check(ringSleepTimeline(null, 1, day) == null)
        check(ringSleepTimeline(listOf(night), 2, day) == null)
        val overnight = checkNotNull(ringSleepTimeline(listOf(night.copy(startMinute = -5, endMinute = 15)), 1, day))
        check(overnight.first().start == day.date.atStartOfDay().minusMinutes(5))
        check(overnight.last().end == day.date.atStartOfDay().plusMinutes(15))
        val awake = night.copy(phases = listOf(RingSleepPhase(5, 20)))
        check(ringSleepTimeline(listOf(awake), 1, day) == null)
        val dst = RingDay(LocalDate.of(2026, 3, 8), ZoneId.of("America/New_York"))
        val crossing = night.copy(startMinute = 110, endMinute = 130)
        check(ringSleepTimeline(listOf(crossing), 1, dst) == null)
    }
}
