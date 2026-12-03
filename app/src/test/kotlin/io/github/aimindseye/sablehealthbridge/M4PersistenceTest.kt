package io.github.aimindseye.sablehealthbridge

import android.content.Context
import io.github.aimindseye.sablehealthbridge.core.M4Journal
import io.github.aimindseye.sablehealthbridge.core.M4Metric
import io.github.aimindseye.sablehealthbridge.core.M4Observation
import io.github.aimindseye.sablehealthbridge.core.M4Summary
import io.github.aimindseye.sablehealthbridge.core.entry
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class M4PersistenceTest {
    private val context = RuntimeEnvironment.getApplication()
    private val state = M4State(context)
    private val binding = "a".repeat(64)
    private val time = Instant.parse("2026-01-02T01:00:00Z")
    private val day = LocalDate.parse("2026-01-01")
    private val summary = M4Summary(day, "UTC", 12L, time)
    private val prefs = context.getSharedPreferences("sbr_m4_sync", Context.MODE_PRIVATE)

    @Before
    fun initializeAccountSalt() {
        state.salt()
    }

    @Test
    fun staleConsentAndCorruptCacheNeverLeakPreviousRows() {
        val consent = state.enable(binding, false, false)
        state.cacheStore.save(consent, listOf(summary))
        check(state.cacheStore.cached().size == 1)
        check(runCatching { state.cacheStore.save(consent, listOf(summary, summary)) }.isFailure)
        check(runCatching { state.cacheStore.save(consent, emptyList()) }.isFailure)
        val raw = requireNotNull(prefs.getString("cache", null))
        val corrupt = listOf("not-json", raw.replace(binding, "b".repeat(64)), raw.replace(consent.generation, "wrong"))
        for (value in corrupt) {
            check(prefs.edit().putString("cache", value).commit())
            check(state.cacheStore.cached().isEmpty())
        }
        state.stop()
        check(runCatching { state.cacheStore.save(consent, listOf(summary)) }.isFailure)
        val next = state.enable(binding, false, false)
        check(!state.isCurrent(consent) && state.isCurrent(next))
        state.report(consent, M4Report(M4Status.COMPLETE, 100, 1, 0, 0, 0, 0))
        check(state.report().status == M4Status.READY)
    }

    @Test
    fun historyBoundedAndCorruptHistoryFailsClosed() {
        val consent = state.enable(binding, false, false)
        for (index in 1L..12L) {
            state.report(consent, M4Report(M4Status.COMPLETE, index, 0, 0, 0, 0, 0))
        }
        check(state.history().size == 10 && state.history().first().finished == 12L)
        check(prefs.edit().putString("history", "invalid").commit())
        check(state.history().isEmpty())
    }

    @Test
    fun journalRejectsDuplicateAndMalformedIdentities() {
        val consent = state.enable(binding, true, false)
        val point = M4Observation(M4Metric.OXYGEN, time, time, ZoneOffset.UTC, ZoneOffset.UTC, 96.0)
        val entry = point.entry(binding, M4Journal.RESERVED)
        check(runCatching { state.journalStore.record(consent, listOf(entry, entry)) }.isFailure)
        check(runCatching { state.journalStore.record(consent, listOf(entry.copy(key = entry.key.drop(1)))) }.isFailure)
        check(state.journalStore.journal(entry.key) == null)
        state.journalStore.record(consent, listOf(entry))
        val changed = entry.copy(fingerprint = "b".repeat(64), state = M4Journal.CONFIRMED)
        check(runCatching { state.journalStore.record(consent, listOf(changed)) }.isFailure)
        check(state.journalStore.journal(entry.key) == entry)
    }
}
