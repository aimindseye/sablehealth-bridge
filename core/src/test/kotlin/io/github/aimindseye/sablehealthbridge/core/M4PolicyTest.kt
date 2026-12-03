package io.github.aimindseye.sablehealthbridge.core

import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

class M4PolicyTest {
    private val now = Instant.parse("2026-12-02T18:00:00Z")
    private val zone = ZoneId.of("America/New_York")
    private val point =
        M4Observation(
            M4Metric.OXYGEN,
            now.minusSeconds(120),
            now.minusSeconds(120),
            ZoneOffset.UTC,
            ZoneOffset.UTC,
            96.2,
        )
    private val energy =
        M4Observation(
            M4Metric.ENERGY,
            now.minusSeconds(120),
            now.minusSeconds(60),
            ZoneOffset.UTC,
            ZoneOffset.UTC,
            2.0,
        )
    private val binding = "synthetic-binding"

    @Test fun authorization() {
        check(m4ScopeAccepted(m4Scopes, "token"))
        check(!m4ScopeAccepted(m4Scopes + SLEEP_SCOPE, "token"))
        check(!scopeAccepted(m4Scopes + SLEEP_SCOPE, "token"))
        check(scopeAccepted(setOf(SLEEP_SCOPE), "token"))
        check(!scopeAccepted(m4Scopes, "token"))
        check(!m4ScopeAccepted(setOf(SLEEP_SCOPE), "token"))
        check(!m4ScopeAccepted(m4Scopes, "invalid token"))
        check(!m4ScopeAccepted(setOf(M4_METRICS_SCOPE), "token"))
        check(!m4ScopeAccepted(m4Scopes + "write", "token"))
        check(!m4ScopeAccepted(m4Scopes, null))
        check(!m4ScopeAccepted(m4Scopes, " "))
    }

    @Test fun times() {
        check(m4Offset("-18000s") == ZoneOffset.ofHours(-5))
        check(m4Offset("0s") == ZoneOffset.UTC)
        check(runCatching { m4Offset("99999s") }.isFailure)
        check(runCatching { m4Offset("-05:00") }.isFailure)
        check(point.within(m4Window(now, zone)))
        check(!point.within(M4Window(now, now.plusSeconds(1))))
        check(!point.copy(start = now, end = now).within(m4Window(now, zone)))
        check(runCatching { m4Window(now, zone, 0) }.isFailure)
        check(runCatching { M4Window(now, now) }.isFailure)
        check(runCatching { M4Window(now, now.plusSeconds(16 * 86400L)) }.isFailure)
        check(m4Window(Instant.parse("2026-11-01T20:00:00Z"), zone, 2).start == Instant.parse("2026-10-31T04:00:00Z"))
    }

    @Test fun values() {
        check(runCatching { point.copy(value = Double.NaN) }.isFailure)
        check(runCatching { point.copy(value = 101.0) }.isFailure)
        check(runCatching { point.copy(end = now) }.isFailure)
        check(runCatching { point.copy(endOffset = ZoneOffset.ofHours(1)) }.isFailure)
        check(runCatching { energy.copy(value = -1.0) }.isFailure)
        check(runCatching { energy.copy(end = energy.start) }.isFailure)
        check(runCatching { energy.copy(end = energy.start.plusSeconds(90000)) }.isFailure)
        check(m4FitbitSource("FITBIT", "Fitbit Air", "PASSIVELY_MEASURED"))
        check(!m4FitbitSource("HEALTH_CONNECT", "Fitbit Air", "PASSIVELY_MEASURED"))
        check(!m4FitbitSource("FITBIT", null, "PASSIVELY_MEASURED"))
        check(!m4FitbitSource("FITBIT", "Fitbit Air", "UNKNOWN"))
    }

    @Test fun uniqueAndIdentity() {
        check(point.key(binding) == point.copy(value = 91.0).key(binding))
        check(point.fingerprint(binding) != point.copy(value = 91.0).fingerprint(binding))
        check(point.key(binding) != point.key("other"))
        check(m4Hash("a", "bc") != m4Hash("ab", "c"))
        check(m4Unique(listOf(point, point, energy)) == listOf(point, energy))
        check(m4Unique(listOf(point, point.copy(value = 91.0))).isEmpty())
        check(m4Unique(listOf(energy, energy.copy(start = energy.start.plusSeconds(1)))).isEmpty())
        check(m4Unique(listOf(energy, energy.copy(start = energy.end, end = now))).size == 2)
        check(!energy.overlaps(point))
    }

    @Test fun pages() {
        val pages = m4Pages { token -> if (token == null) M4Page(listOf(1), "next") else M4Page(listOf(2), null) }
        check(pages == listOf(1, 2))
        check(m4Pages<Int> { M4Page(emptyList(), null) }.isEmpty())
        check(runCatching { m4Pages { M4Page(listOf(1), "repeat") } }.isFailure)
        check(runCatching { m4Pages { M4Page(listOf(1), "") } }.isFailure)
        check(runCatching { m4Pages { M4Page(listOf(1), "x".repeat(8193)) } }.isFailure)
        check(runCatching { m4Pages { M4Page(List(50001) { 1 }, null) } }.isFailure)
        var next = 0
        check(runCatching { m4Pages { M4Page(listOf(1), (++next).toString()) } }.isFailure)
        check(runCatching { m4Pages<Int> { error("network") } }.isFailure)
    }

    @Test fun decisions() {
        fun decide(
            p: M4Observation = point,
            l: List<M4Local> = emptyList(),
            j: M4Journal = M4Journal.ABSENT,
            equal: Boolean = true,
            qualified: Boolean = false,
        ) = m4Decision(p, l, M4DecisionContext(binding, j, equal, qualified))
        check(decide() == M4Decision.INSERT)
        check(decide(energy) == M4Decision.HOLD_UNQUALIFIED)
        check(decide(energy, qualified = true) == M4Decision.INSERT)
        check(decide(l = listOf(M4Local(point, null))) == M4Decision.EXISTING)
        check(decide(l = listOf(M4Local(point, point.key(binding))), j = M4Journal.RESERVED) == M4Decision.EXISTING)
        check(decide(l = listOf(M4Local(point, "wrong"))) == M4Decision.HOLD_CONFLICT)
        check(decide(l = listOf(M4Local(point.copy(value = 91.0), null))) == M4Decision.HOLD_CONFLICT)
        check(decide(j = M4Journal.RESERVED) == M4Decision.HOLD_UNCERTAIN)
        check(decide(j = M4Journal.CONFIRMED, equal = false) == M4Decision.HOLD_CHANGED)
        check(decide(j = M4Journal.CONFIRMED) == M4Decision.HOLD_UNCERTAIN)
    }

    @Test fun cache() {
        val s = M4Summary(LocalDate.parse("2026-12-02"), zone.id, 0, now)
        check(s.freshness(now) == M4Freshness.FRESH)
        check(s.copy(steps = null).freshness(now) == M4Freshness.EMPTY)
        check(s.freshness(now.plusSeconds(7300)) == M4Freshness.STALE)
        check(s.freshness(now.minusSeconds(1)) == M4Freshness.ERROR)
        check(runCatching { s.copy(steps = -1) }.isFailure)
        check(runCatching { s.copy(zone = "wrong") }.isFailure)
    }
}
