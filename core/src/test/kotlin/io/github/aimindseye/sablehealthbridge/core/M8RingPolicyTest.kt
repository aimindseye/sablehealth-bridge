package io.github.aimindseye.sablehealthbridge.core

import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

class M8RingPolicyTest {
    @Test
    fun completedDayRotation() {
        val now = Instant.parse("2026-12-05T15:00:00Z")
        val days = (1..M8_RING_DAYS).map { m8RingDay(now, ZoneOffset.UTC, it) }
        check(days.first().date.toString() == "2026-12-04")
        check(days.last().date.toString() == "2026-11-28")
        check((1..M8_RING_DAYS).map(::m8NextDay) == listOf(2, 3, 4, 5, 6, 7, 1))
        for (invalid in listOf(0, 8)) {
            check(runCatching { m8RingDay(now, ZoneOffset.UTC, invalid) }.isFailure)
            check(runCatching { m8NextDay(invalid) }.isFailure)
        }
        check(m8RingDecision(days.first(), now, false) == M8RingDecision.READ)
        check(m8RingDecision(days.first(), now, true) == M8RingDecision.ALREADY_ATTEMPTED)
        check(m8RingDecision(days.first(), days.first().start, false) == M8RingDecision.INELIGIBLE)
    }

    @Test
    fun daylightSavingDayIsNotInvented() {
        val now = Instant.parse("2026-11-02T12:00:00Z")
        val day = m8RingDay(now, ZoneId.of("America/New_York"), 1)
        check(m8RingDecision(day, now, false) == M8RingDecision.INELIGIBLE)
    }
}
