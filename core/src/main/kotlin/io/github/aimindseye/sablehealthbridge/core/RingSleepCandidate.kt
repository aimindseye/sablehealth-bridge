package io.github.aimindseye.sablehealthbridge.core

import java.time.LocalDateTime

private const val AWAKE_STAGE = 5

/** Candidate civil times only. The ring's date anchor is not independently qualified. */
data class RingSleepCandidate(
    val start: LocalDateTime,
    val end: LocalDateTime,
    val asleepMinutes: Int,
    val awakeMinutes: Int,
)

fun ringSleepCandidate(
    records: List<RingSleepDay>?,
    daysAgo: Int,
    day: RingDay,
): RingSleepCandidate? {
    if (assessRingSleep(records, daysAgo) != RingWireAssessment.STRUCTURALLY_CONSISTENT) return null
    val night = requireNotNull(records).single { it.daysAgo == daysAgo }
    val midnight = day.date.atStartOfDay()
    val start = midnight.plusMinutes(normalizedRingSleepStart(night).toLong())
    val end = midnight.plusMinutes(night.endMinute.toLong())
    val awake = night.phases.filter { it.type == AWAKE_STAGE }.sumOf { it.minutes }
    val asleep = night.phases.sumOf { it.minutes } - awake
    return if (unambiguousSleepClock(day, start, end)) {
        RingSleepCandidate(start, end, asleep, awake)
    } else {
        null
    }
}

private fun unambiguousSleepClock(
    day: RingDay,
    start: LocalDateTime,
    end: LocalDateTime,
): Boolean {
    val rules = day.zone.rules
    val startOffset = rules.getValidOffsets(start).singleOrNull()
    val endOffset = rules.getValidOffsets(end).singleOrNull()
    if (startOffset == null || startOffset != endOffset) return false
    val first = start.toInstant(startOffset)
    val last = end.toInstant(startOffset)
    val transition = rules.nextTransition(first.minusNanos(1))
    return transition == null || transition.instant > last
}
