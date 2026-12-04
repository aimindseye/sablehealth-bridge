package io.github.aimindseye.sablehealthbridge.core

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

const val M6_ACTIVITY_DAYS = 7L
const val M6_ACTIVITY_POLICY = "GOOGLE_DEFAULT_RECONCILED"
private const val DISTANCE_LIMIT_KM = 10_000.0
private const val ENERGY_LIMIT_KCAL = 1_000_000.0
private const val SESSION_LIMIT = 100.0
private const val DURATION_LIMIT_MINUTES = 2_880.0
private const val MAX_SESSION_HOURS = 24L
private const val MILLIS_PER_MINUTE = 60_000.0
private const val FRESH_MINUTES = 120L

enum class M6Metric(
    val wire: String,
    val unit: String,
    val limit: Double,
) {
    DISTANCE("distance", "km", DISTANCE_LIMIT_KM),
    ACTIVE_CALORIES("active-energy-burned", "kcal", ENERGY_LIMIT_KCAL),
    TOTAL_CALORIES("total-calories", "kcal", ENERGY_LIMIT_KCAL),
    EXERCISE_SESSIONS("exercise-sessions", "count", SESSION_LIMIT),
    EXERCISE_DURATION("exercise-duration", "min", DURATION_LIMIT_MINUTES),
}

data class M6ActivityRow(
    val metric: M6Metric,
    val day: LocalDate,
    val zone: String,
    val value: Double,
    val retrieved: Instant,
) {
    init {
        ZoneId.of(zone)
        require(value.isFinite() && value in 0.0..metric.limit)
        require(metric != M6Metric.EXERCISE_SESSIONS || value == value.toLong().toDouble())
    }

    fun fresh(now: Instant): Boolean {
        val age = Duration.between(retrieved, now)
        return retrieved <= now && age <= Duration.ofMinutes(FRESH_MINUTES)
    }
}

data class M6Exercise(
    val start: Instant,
    val end: Instant,
) {
    init {
        require(start < end && Duration.between(start, end) <= Duration.ofHours(MAX_SESSION_HOURS))
    }
}

fun m6ValidateRows(rows: List<M6ActivityRow>) {
    require(rows.size <= M6_ACTIVITY_DAYS * M6Metric.entries.size)
    require(rows.map { it.metric to it.day }.distinct().size == rows.size)
}

/** Completed reconciled sessions, grouped by start day. Never sum competing intervals. */
fun m6ExerciseRows(
    sessions: List<M6Exercise>,
    today: LocalDate,
    zone: ZoneId,
    now: Instant,
): List<M6ActivityRow> {
    require(sessions.size <= SESSION_LIMIT.toInt())
    val first = today.minusDays(M6_ACTIVITY_DAYS - 1)
    val sorted = sessions.sortedBy { it.start }
    require(sorted.all { it.start.atZone(zone).toLocalDate() in first..today && it.end <= now })
    require(sorted.zipWithNext().all { (left, right) -> left.end <= right.start })
    val byDay = sorted.groupBy { it.start.atZone(zone).toLocalDate() }
    return (0L until M6_ACTIVITY_DAYS).flatMap { offset ->
        val day = today.minusDays(offset)
        val records = byDay[day].orEmpty()
        val minutes = records.sumOf { Duration.between(it.start, it.end).toMillis() / MILLIS_PER_MINUTE }
        listOf(
            M6ActivityRow(M6Metric.EXERCISE_SESSIONS, day, zone.id, records.size.toDouble(), now),
            M6ActivityRow(M6Metric.EXERCISE_DURATION, day, zone.id, minutes, now),
        )
    }
}
