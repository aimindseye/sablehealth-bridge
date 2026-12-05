package io.github.aimindseye.sablehealthbridge.core

import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

class M7RecoveryRowTest {
    private val now = Instant.parse("2026-01-02T12:00:00Z")
    private val zone = ZoneOffset.UTC
    private val today = now.atZone(zone).toLocalDate()
    private val row = M7RecoveryRow(M7RecoveryMetric.SPO2, today, zone.id, 96.5, now)

    @Test
    fun checksValuesAndFreshness() {
        check(row.fresh(now))
        check(!row.fresh(now.minusSeconds(1)))
        check(!row.fresh(now.plusSeconds(7201)))
        check(runCatching { row.copy(value = Double.NaN) }.isFailure)
        check(runCatching { row.copy(value = 101.0) }.isFailure)
        check(runCatching { row.copy(value = -1.0) }.isFailure)
        check(runCatching { row.copy(zone = "invalid") }.isFailure)
        check(runCatching { row.copy(metric = M7RecoveryMetric.RESTING_HR) }.isFailure)
        check(row.copy(metric = M7RecoveryMetric.RESTING_HR, value = 62.0).value == 62.0)
        check(row.copy(metric = M7RecoveryMetric.SKIN_DELTA, value = -0.2).value == -0.2)
    }

    @Test
    fun rejectsDuplicateConflictingForeignAndOutOfWindowRows() {
        val earlier = row.copy(day = today.minusDays(6))
        check(m7QualifyRows(listOf(row, earlier), row.metric, today, zone) == listOf(earlier, row))
        check(m7QualifyRows(emptyList(), row.metric, today, zone).isEmpty())
        val invalid =
            listOf(
                listOf(row, row),
                List(36) { row },
                listOf(row.copy(day = today.minusDays(7))),
                listOf(row.copy(day = today.plusDays(1))),
                listOf(row.copy(metric = M7RecoveryMetric.HRV)),
                listOf(row.copy(zone = "UTC")),
            )
        invalid.forEach { rows ->
            check(runCatching { m7QualifyRows(rows, row.metric, today, zone) }.isFailure)
        }
    }
}
