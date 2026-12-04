package io.github.aimindseye.sablehealthbridge

import android.content.Context
import android.content.pm.ProviderInfo
import android.net.Uri
import io.github.aimindseye.sablehealthbridge.core.M4Summary
import io.github.aimindseye.sablehealthbridge.core.M7RecoveryMetric
import io.github.aimindseye.sablehealthbridge.core.M7RecoveryRow
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class M7RecoveryCacheTest {
    private val context = RuntimeEnvironment.getApplication()
    private val state = M4State(context)
    private val now = Instant.parse("2026-01-02T12:00:00Z")
    private val day = LocalDate.parse("2026-01-02")
    private val row = M7RecoveryRow(M7RecoveryMetric.HRV, day, "UTC", 42.5, now)
    private val step = M4Summary(day, "UTC", 42L, now)

    @Test
    fun publishesOnlyCurrentFreshSummaryConsentAndPreservesOldRoutes() {
        state.salt()
        val consent = state.enable("a".repeat(64), false, false)
        state.cacheStore.save(consent, listOf(step), recovery = listOf(row))
        check(state.cacheStore.recovery().isEmpty())
        state.report(consent, M4Report(M4Status.COMPLETE, now.toEpochMilli(), 0, 0, 0, 0, 0))
        check(state.cacheStore.recovery() == listOf(row))
        m7RecoveryCursor(state, now).use { cursor ->
            check(cursor.count == 1 && cursor.moveToFirst())
            check(cursor.getInt(0) == 3 && cursor.getString(1) == row.metric.wire)
            check(cursor.getDouble(7) == row.value && cursor.getString(5) == "ms")
        }
        m6ActivityCursor(state, now).use { check(it.count == 0) }
        m4SummaryCursor(state, now).use { check(it.count == 1) }
        m7RecoveryCursor(state, now.plusSeconds(7201)).use { check(it.count == 0) }
        val prefs = context.getSharedPreferences("sbr_m4_sync", Context.MODE_PRIVATE)
        val raw = requireNotNull(prefs.getString("cache", null))
        check(m7CachedRecovery(raw, consent.copy(oxygen = true), M4Status.COMPLETE).isEmpty())
        check(m7CachedRecovery(raw, consent.copy(energy = true), M4Status.COMPLETE).isEmpty())
        check(m7CachedRecovery(raw, consent.copy(binding = "b".repeat(64)), M4Status.COMPLETE).isEmpty())
        check(m7CachedRecovery(raw, consent.copy(generation = "wrong"), M4Status.COMPLETE).isEmpty())
        check(m7CachedRecovery(null, consent, M4Status.COMPLETE).isEmpty())
        check(m7CachedRecovery("invalid", consent, M4Status.COMPLETE).isEmpty())
        val legacy = JSONObject(raw).apply { remove("recovery") }.toString()
        check(m7CachedRecovery(legacy, consent, M4Status.COMPLETE).isEmpty())
        state.stop()
        m7RecoveryCursor(state, now).use { check(it.count == 0) }
    }

    @Test
    fun unauthorizedCallerCannotReadRecoveryRoute() {
        val provider = M4SummaryProvider()
        provider.attachInfo(context, ProviderInfo().apply { authority = M4_SUMMARY_AUTHORITY })
        val uri = Uri.parse("content://$M4_SUMMARY_AUTHORITY/v3/recovery")
        check(runCatching { provider.query(uri, null, null, null, null) }.exceptionOrNull() is SecurityException)
        check(runCatching { provider.getType(uri) }.exceptionOrNull() is SecurityException)
        check(runCatching { provider.insert(uri, null) }.exceptionOrNull() is UnsupportedOperationException)
    }
}
