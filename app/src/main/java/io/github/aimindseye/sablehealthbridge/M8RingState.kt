package io.github.aimindseye.sablehealthbridge

import android.content.Context
import android.content.SharedPreferences
import io.github.aimindseye.sablehealthbridge.core.M8_RING_DAYS
import io.github.aimindseye.sablehealthbridge.core.R99Cutover
import io.github.aimindseye.sablehealthbridge.core.m8NextDay
import java.time.ZoneId
import java.util.UUID

internal const val M8_RING_PREFS = "sbr_m8_ring"
internal const val M8_RING_JOURNAL = "sbr_m8_ring_journal"
internal val m8RingLock = Any()
private const val MAX_ATTEMPTS = 5000
private const val DAY_SECONDS = 86_400L

internal data class M8RingConsent(
    val generation: String,
    val registration: String,
    val zone: String,
    val local: Boolean,
    val cutover: R99Cutover? = null,
)

internal class M8RingState(
    private val prefs: SharedPreferences,
    private val journal: SharedPreferences,
) {
    constructor(context: Context) : this(
        context.getSharedPreferences(M8_RING_PREFS, Context.MODE_PRIVATE),
        context.getSharedPreferences(M8_RING_JOURNAL, Context.MODE_PRIVATE),
    )

    fun current(): M8RingConsent? =
        synchronized(m8RingLock) {
            val generation = prefs.getString("generation", null) ?: return@synchronized null
            val registration = prefs.getString("registration", null) ?: return@synchronized null
            val zone = prefs.getString("zone", null) ?: return@synchronized null
            val cutover = prefs.getString("r99_cutover", null)?.let { R99Cutover.decode(it) }
            check(cutover == null || cutover.zone == zone)
            M8RingConsent(generation, registration, zone, prefs.getBoolean("local", true), cutover)
        }

    fun enable(
        registration: RegisteredRing,
        zone: ZoneId,
        local: Boolean,
        cutover: R99Cutover? = null,
    ): M8RingConsent =
        synchronized(m8RingLock) {
            check(current() == null)
            require(cutover == null || cutover.zone == zone.id)
            val consent = M8RingConsent(UUID.randomUUID().toString(), registration.id, zone.id, local, cutover)
            check(
                prefs
                    .edit()
                    .putString("generation", consent.generation)
                    .putString("registration", registration.id)
                    .putString("zone", zone.id)
                    .putBoolean("local", local)
                    .putString("r99_cutover", cutover?.encode())
                    .putInt("cursor", 1)
                    .remove("last_attempt_ms")
                    .remove("last_attempt_day")
                    .putString("status", "Scheduled; no completed run yet")
                    .commit(),
            )
            consent
        }

    fun stop() =
        synchronized(m8RingLock) {
            check(
                prefs
                    .edit()
                    .remove("generation")
                    .remove("r99_cutover")
                    .remove("last_attempt_ms")
                    .remove("last_attempt_day")
                    .putString("status", "Stopped")
                    .commit(),
            )
        }

    fun cursor(): Int = prefs.getInt("cursor", 1).takeIf { it in 1..M8_RING_DAYS } ?: 1

    fun status(): String = prefs.getString("status", "Off").orEmpty()

    fun report(
        consent: M8RingConsent,
        status: String,
        day: Int,
    ) = synchronized(m8RingLock) {
        if (current() == consent) {
            check(
                prefs
                    .edit()
                    .putString("status", status)
                    .putLong("last_attempt_ms", System.currentTimeMillis())
                    .putInt("last_attempt_day", day)
                    .putInt("cursor", m8NextDay(day))
                    .commit(),
            )
        }
    }

    fun attempted(key: String): Boolean =
        synchronized(m8RingLock) {
            val start = key.removePrefix("day_").toLong()
            journal.all.keys.any { previous ->
                check(previous.startsWith("day_"))
                val previousStart = previous.removePrefix("day_").toLong()
                start < previousStart + DAY_SECONDS && previousStart < start + DAY_SECONDS
            }
        }

    fun reserve(
        consent: M8RingConsent,
        key: String,
    ) = synchronized(m8RingLock) {
        check(current() == consent)
        reserveM8Day(journal, key, attempted(key))
    }

    fun reserveManual(key: String) =
        synchronized(m8RingLock) {
            check(current() == null)
            reserveM8Day(journal, key, attempted(key))
        }

    fun confirm(key: String) =
        synchronized(m8RingLock) {
            check(journal.getString(key, null) == "RESERVED")
            check(journal.edit().putString(key, "CONFIRMED").commit())
        }
}

private fun reserveM8Day(
    journal: SharedPreferences,
    dayId: String,
    attempted: Boolean,
) {
    require(dayId.matches(Regex("day_-?[0-9]{1,12}")))
    check(!attempted && journal.all.size < MAX_ATTEMPTS)
    check(journal.edit().putString(dayId, "RESERVED").commit())
}
