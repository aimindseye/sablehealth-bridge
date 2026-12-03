package io.github.aimindseye.sablehealthbridge

import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.OxygenSaturationRecord
import io.github.aimindseye.sablehealthbridge.core.M4Journal
import io.github.aimindseye.sablehealthbridge.core.M4Metric
import io.github.aimindseye.sablehealthbridge.core.M4Observation
import io.github.aimindseye.sablehealthbridge.core.M4Summary
import io.github.aimindseye.sablehealthbridge.core.entry
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
class M4StateTest {
    private val binding = "a".repeat(64)
    private val time = Instant.parse("2026-01-02T01:00:00Z")
    private val point = M4Observation(M4Metric.OXYGEN, time, time, ZoneOffset.UTC, ZoneOffset.UTC, 96.0)

    @Test fun consentAndJournal() {
        val ctx = RuntimeEnvironment.getApplication()
        val state = M4State(ctx)
        check(state.current() == null)
        val salt = state.salt()
        check(salt == state.salt())
        state.bind(binding)
        check(runCatching { state.bind("b".repeat(64)) }.isFailure)
        val consent = state.enable(binding, true, false)
        check(consent.oxygen && !consent.energy && consent.initial)
        val entry = point.entry(binding, M4Journal.RESERVED)
        state.journalStore.record(consent, listOf(entry))
        check(M4State(ctx).journalStore.journal(entry.key) == entry)
        check(runCatching { state.journalStore.record(consent, listOf(entry)) }.isFailure)
        state.journalStore.record(consent, listOf(entry.copy(state = M4Journal.CONFIRMED)))
        state.cacheStore.save(consent, listOf(M4Summary(LocalDate.parse("2026-01-02"), "UTC", 100L, time)))
        check(
            state.cacheStore
                .cached()
                .single()
                .summary.steps == 100L,
        )
        state.report(consent, M4Report(M4Status.COMPLETE, 100, 1, 0, 0, 0, 0))
        check(!requireNotNull(state.current()).initial && state.lastSuccess() == 100L)
        state.stop()
        check(state.current() == null && state.cacheStore.cached().isEmpty())
        check(M4State(ctx).journalStore.journal(entry.key)?.state == M4Journal.CONFIRMED)
        check(runCatching { state.journalStore.record(consent, listOf(entry)) }.isFailure)
    }

    @Test fun recordConversion() {
        val oxygen = m4HealthRecord(point, binding) as OxygenSaturationRecord
        check(oxygen.time == point.start && oxygen.percentage.value == point.value)
        val energy = point.copy(metric = M4Metric.ENERGY, end = time.plusSeconds(60), value = 1.5)
        check((m4HealthRecord(energy, binding) as ActiveCaloriesBurnedRecord).energy.inKilocalories == 1.5)
        check(m4EnergyRoundTrip(listOf(energy), binding))
        check(!m4EnergyRoundTrip(emptyList(), binding))
        check(!m4EnergyRoundTrip(listOf(point), binding))
    }
}
