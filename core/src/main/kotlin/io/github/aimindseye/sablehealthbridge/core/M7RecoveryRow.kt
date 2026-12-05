package io.github.aimindseye.sablehealthbridge.core

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

const val M7_RECOVERY_DAYS = 7L
const val M7_RECOVERY_MAX_ROWS = 35
const val M7_RECOVERY_POLICY = "GOOGLE_DEFAULT_RECONCILED"
private const val FRESH_MINUTES = 120L
private const val MAX_RHR = 300.0
private const val MAX_HRV = 2000.0
private const val MAX_PERCENT = 100.0
private const val MAX_RESPIRATION = 120.0
private const val MAX_DELTA = 50.0

enum class M7RecoveryMetric(
    val wire: String,
    val unit: String,
    val bounds: ClosedFloatingPointRange<Double>,
) {
    RESTING_HR("daily-resting-heart-rate", "bpm", 1.0..MAX_RHR),
    HRV("daily-heart-rate-variability", "ms", 0.0..MAX_HRV),
    SPO2("daily-oxygen-saturation", "percent", 0.0..MAX_PERCENT),
    RESPIRATORY_RATE("daily-respiratory-rate", "breaths/min", 0.0..MAX_RESPIRATION),
    SKIN_DELTA("daily-sleep-temperature-derivations", "celsius-delta", -MAX_DELTA..MAX_DELTA),
}

data class M7RecoveryRow(
    val metric: M7RecoveryMetric,
    val day: LocalDate,
    val zone: String,
    val value: Double,
    val retrieved: Instant,
) {
    init {
        ZoneId.of(zone)
        require(value.isFinite() && value in metric.bounds)
        require(metric != M7RecoveryMetric.RESTING_HR || value == value.toLong().toDouble())
    }

    fun fresh(now: Instant): Boolean {
        val age = Duration.between(retrieved, now)
        return retrieved <= now && age <= Duration.ofMinutes(FRESH_MINUTES)
    }
}

fun m7ValidateRows(rows: List<M7RecoveryRow>) {
    require(rows.size <= M7_RECOVERY_MAX_ROWS)
    require(rows.map { it.metric to it.day }.distinct().size == rows.size)
}

/** Only a complete, bounded, single-series response may enter the recovery cache. */
fun m7QualifyRows(
    rows: List<M7RecoveryRow>,
    metric: M7RecoveryMetric,
    today: LocalDate,
    zone: ZoneId,
): List<M7RecoveryRow> {
    m7ValidateRows(rows)
    val first = today.minusDays(M7_RECOVERY_DAYS - 1)
    require(rows.all { it.metric == metric && it.day in first..today && it.zone == zone.id })
    return rows.sortedBy { it.day }
}
