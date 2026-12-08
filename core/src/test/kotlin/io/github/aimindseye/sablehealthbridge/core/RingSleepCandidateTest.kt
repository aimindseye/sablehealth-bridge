package io.github.aimindseye.sablehealthbridge.core

import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

class RingSleepCandidateTest {
    private val date = LocalDate.of(2026, 12, 4)
    private val day = RingDay(date, ZoneOffset.UTC)
    private val night = RingSleepDay(1, -60, 60, listOf(RingSleepPhase(2, 117), RingSleepPhase(5, 3)))

    @Test
    fun separatesAwakeAndAsleepAcrossMidnight() {
        val result = checkNotNull(ringSleepCandidate(listOf(night), 1, day))
        check(result.start == LocalDateTime.of(2026, 12, 3, 23, 0))
        check(result.end == LocalDateTime.of(2026, 12, 4, 1, 0))
        check(result.asleepMinutes == 117 && result.awakeMinutes == 3)
        val allAwake = night.copy(phases = listOf(RingSleepPhase(5, 120)))
        check(ringSleepCandidate(listOf(allAwake), 1, day)?.asleepMinutes == 0)
    }

    @Test
    fun rejectsIncompleteOrAmbiguousRecords() {
        check(ringSleepCandidate(null, 1, day) == null)
        check(ringSleepCandidate(listOf(night), 2, day) == null)
        check(ringSleepCandidate(listOf(night, night), 1, day) == null)
        check(ringSleepCandidate(listOf(night.copy(endMinute = 61)), 1, day) == null)
    }

    @Test
    fun refusesClockTransitionsAndAcceptsStableLocalClock() {
        val zone = ZoneId.of("America/New_York")
        val normal = RingDay(date, zone)
        check(ringSleepCandidate(listOf(night), 1, normal) != null)
        val spring = RingDay(LocalDate.of(2026, 3, 8), zone)
        val fall = RingDay(LocalDate.of(2026, 11, 1), zone)
        val crossing = RingSleepDay(1, 0, 240, listOf(RingSleepPhase(2, 240)))
        val gap = RingSleepDay(1, 120, 240, listOf(RingSleepPhase(2, 120)))
        val fold = RingSleepDay(1, 0, 90, listOf(RingSleepPhase(2, 90)))
        check(ringSleepCandidate(listOf(crossing), 1, spring) == null)
        check(ringSleepCandidate(listOf(gap), 1, spring) == null)
        check(ringSleepCandidate(listOf(fold), 1, fall) == null)
    }
}
