package io.github.aimindseye.sablehealthbridge.core

import java.time.LocalDateTime

/** Preview-only civil stage intervals; same-day sessions only, no clock ambiguity. */
data class RingSleepStageCandidate(
    val type: Int,
    val start: LocalDateTime,
    val end: LocalDateTime,
)

fun ringSleepTimeline(
    records: List<RingSleepDay>?,
    daysAgo: Int,
    day: RingDay,
): List<RingSleepStageCandidate>? {
    val candidate = ringSleepCandidate(records, daysAgo, day) ?: return null
    val sameDay = candidate.start.toLocalDate() == day.date && candidate.end.toLocalDate() == day.date
    val night = requireNotNull(records).single { it.daysAgo == daysAgo }
    var cursor = candidate.start
    val stages =
        night.phases.map { phase ->
            val next = cursor.plusMinutes(phase.minutes.toLong())
            RingSleepStageCandidate(phase.type, cursor, next).also { cursor = next }
        }
    return stages.takeIf { sameDay && cursor == candidate.end && candidate.asleepMinutes > 0 }
}
