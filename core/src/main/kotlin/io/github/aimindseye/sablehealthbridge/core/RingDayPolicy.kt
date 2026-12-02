package io.github.aimindseye.sablehealthbridge.core

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

private const val MAX_LOOKBACK_DAYS = 8L
private const val MAX_UNSIGNED_WORD = 65535

/** The wire calendar is not presumed to be the phone calendar. */
data class RingDay(
    val date: LocalDate,
    val zone: ZoneId,
) {
    val start: Instant get() = date.atStartOfDay(zone).toInstant()
    val end: Instant get() = date.plusDays(1).atStartOfDay(zone).toInstant()

    fun eligible(now: Instant): Boolean =
        end <= now &&
            start >= now.minus(Duration.ofDays(MAX_LOOKBACK_DAYS)) &&
            Duration.between(start, end) == Duration.ofDays(1)

    fun overlaps(
        from: Instant,
        until: Instant,
    ): Boolean = from < end && until > start
}

data class RingDayPreview(
    val day: RingDay,
    val steps: List<RingStepSlot>,
    val pulse: List<RingPulseSlot>,
) {
    init {
        require(steps.map { it.slot }.distinct().size == steps.size)
        require(pulse.map { it.slot }.distinct().size == pulse.size)
        require(steps.all { it.slot in 0..RING_MAX_STEP_SLOT && it.steps in 0..MAX_UNSIGNED_WORD })
        require(steps.all { it.meters in 0..MAX_UNSIGNED_WORD })
        require(pulse.all { it.slot in 0..RING_MAX_PULSE_SLOT && it.bpm in RING_MIN_PULSE..RING_MAX_PULSE })
    }

    fun count(): Int = steps.count { it.steps > 0 } + if (pulse.isEmpty()) 0 else 1
}

/** Insert-only migration: no second writer for a day already represented in Health Connect. */
fun canImportRingDay(
    preview: RingDayPreview,
    now: Instant,
    conflict: Boolean,
    confirmed: Boolean,
): Boolean = confirmed && !conflict && preview.day.eligible(now) && preview.count() > 0
