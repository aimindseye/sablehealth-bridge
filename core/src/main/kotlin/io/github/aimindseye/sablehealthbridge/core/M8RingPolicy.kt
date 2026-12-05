package io.github.aimindseye.sablehealthbridge.core

import java.time.Instant
import java.time.ZoneId

const val M8_RING_DAYS = 7

/** A reservation is permanent until independently reconciled. Never replay an uncertain submission. */
enum class M8RingDecision { READ, ALREADY_ATTEMPTED, INELIGIBLE }

fun m8RingDay(
    now: Instant,
    zone: ZoneId,
    daysAgo: Int,
): RingDay {
    require(daysAgo in 1..M8_RING_DAYS)
    return RingDay(now.atZone(zone).toLocalDate().minusDays(daysAgo.toLong()), zone)
}

fun m8NextDay(daysAgo: Int): Int {
    require(daysAgo in 1..M8_RING_DAYS)
    return if (daysAgo == M8_RING_DAYS) 1 else daysAgo + 1
}

fun m8RingDecision(
    day: RingDay,
    now: Instant,
    attempted: Boolean,
): M8RingDecision =
    when {
        !day.eligible(now) -> M8RingDecision.INELIGIBLE
        attempted -> M8RingDecision.ALREADY_ATTEMPTED
        else -> M8RingDecision.READ
    }
