package io.github.aimindseye.sablehealthbridge.core

import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

class M6ActivityRowTest {
    private val now = Instant.parse("2026-12-04T12:00:00Z")
    private val zone = ZoneOffset.UTC
    private val day = now.atZone(zone).toLocalDate()

    @Test
    fun completedSessionsAreGroupedWithoutOverlap() {
        val first = M6Exercise(now.minusSeconds(3600), now.minusSeconds(1800))
        val second = M6Exercise(now.minusSeconds(1800), now)
        val rows = m6ExerciseRows(listOf(second, first), day, zone, now)
        check(rows.size == 14)
        check(rows.first { it.day == day && it.metric == M6Metric.EXERCISE_SESSIONS }.value == 2.0)
        check(rows.first { it.day == day && it.metric == M6Metric.EXERCISE_DURATION }.value == 60.0)
        check(rows.filter { it.day != day }.all { it.value == 0.0 })
        m6ValidateRows(rows)
        check(runCatching { m6ValidateRows(rows + rows) }.isFailure)
        check(runCatching { m6ValidateRows(listOf(rows.first(), rows.first())) }.isFailure)
        check(runCatching { m6ExerciseRows(listOf(first, first), day, zone, now) }.isFailure)
        val future = M6Exercise(now, now.plusSeconds(1))
        check(runCatching { m6ExerciseRows(listOf(future), day, zone, now) }.isFailure)
        val old = M6Exercise(now.minusSeconds(700000), now.minusSeconds(699900))
        check(runCatching { m6ExerciseRows(listOf(old), day, zone, now) }.isFailure)
        check(runCatching { M6Exercise(now, now) }.isFailure)
        check(runCatching { M6Exercise(now.minusSeconds(90000), now) }.isFailure)
        check(runCatching { m6ExerciseRows(List(101) { first }, day, zone, now) }.isFailure)
    }

    @Test
    fun typedBoundsAndFreshnessAreStrict() {
        val row = M6ActivityRow(M6Metric.DISTANCE, day, zone.id, 1.25, now)
        check(row.fresh(now))
        check(!row.fresh(now.minusSeconds(1)))
        check(!row.fresh(now.plusSeconds(7201)))
        check(runCatching { row.copy(value = Double.NaN) }.isFailure)
        check(runCatching { row.copy(value = -1.0) }.isFailure)
        check(runCatching { row.copy(value = 10001.0) }.isFailure)
        check(runCatching { row.copy(zone = "invalid") }.isFailure)
        check(runCatching { row.copy(metric = M6Metric.EXERCISE_SESSIONS) }.isFailure)
        check(row.copy(metric = M6Metric.EXERCISE_SESSIONS, value = 1.0).value == 1.0)
    }
}
