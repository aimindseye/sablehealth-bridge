package io.github.aimindseye.sablehealthbridge.core

private const val DAY_MINUTES = 1440
private const val HOURS = 24
private const val MAX_PERCENT = 100
private const val FIRST_KNOWN_STAGE = 2
private const val LAST_KNOWN_STAGE = 5

/** Structural checks only: the device calendar and physiological meaning remain unqualified. */
enum class RingWireAssessment {
    ABSENT,
    UNVERIFIED,
    INCONSISTENT,
    UNIFORM_FULL_DAY,
    STRUCTURALLY_CONSISTENT,
}

fun assessRingSleep(
    records: List<RingSleepDay>?,
    daysAgo: Int,
): RingWireAssessment =
    if (records == null) {
        RingWireAssessment.UNVERIFIED
    } else {
        val selected = records.filter { it.daysAgo == daysAgo }
        when {
            selected.isEmpty() -> RingWireAssessment.ABSENT
            selected.size == 1 && validSleep(selected.single()) -> RingWireAssessment.STRUCTURALLY_CONSISTENT
            else -> RingWireAssessment.INCONSISTENT
        }
    }

private fun validSleep(night: RingSleepDay): Boolean {
    val duration = night.endMinute.toLong() - normalizedRingSleepStart(night)
    val bounds = night.startMinute in -DAY_MINUTES until DAY_MINUTES && night.endMinute in 0..DAY_MINUTES
    val stages = night.phases.all { it.type in FIRST_KNOWN_STAGE..LAST_KNOWN_STAGE && it.minutes > 0 }
    val total = night.phases.sumOf { it.minutes.toLong() }
    return bounds && stages && duration in 1L..DAY_MINUTES.toLong() && total == duration
}

fun assessRingOxygen(
    records: List<RingOxygenHour>?,
    daysAgo: Int,
): RingWireAssessment =
    if (records == null) {
        RingWireAssessment.UNVERIFIED
    } else {
        val selected = records.filter { it.daysAgo == daysAgo }
        when {
            selected.isEmpty() -> RingWireAssessment.ABSENT
            !validOxygen(selected) -> RingWireAssessment.INCONSISTENT
            selected.size == HOURS && selected.map { it.min to it.max }.distinct().size == 1 ->
                RingWireAssessment.UNIFORM_FULL_DAY
            else -> RingWireAssessment.STRUCTURALLY_CONSISTENT
        }
    }

private fun validOxygen(selected: List<RingOxygenHour>): Boolean =
    selected.all { it.hour in 0 until HOURS && it.min in 1..it.max && it.max <= MAX_PERCENT } &&
        selected.map { it.hour }.distinct().size == selected.size

/** End-date interpretation for preview only; the physical date anchor remains unqualified. */
internal fun normalizedRingSleepStart(night: RingSleepDay): Int =
    if (night.startMinute in 0 until DAY_MINUTES && night.endMinute in 0 until night.startMinute) {
        night.startMinute - DAY_MINUTES
    } else {
        night.startMinute
    }
