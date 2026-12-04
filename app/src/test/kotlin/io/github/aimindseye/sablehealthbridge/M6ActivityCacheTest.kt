package io.github.aimindseye.sablehealthbridge

import android.content.Context
import android.content.pm.ProviderInfo
import android.net.Uri
import io.github.aimindseye.sablehealthbridge.core.M4Summary
import io.github.aimindseye.sablehealthbridge.core.M6ActivityRow
import io.github.aimindseye.sablehealthbridge.core.M6Metric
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
class M6ActivityCacheTest {
    private val context = RuntimeEnvironment.getApplication()
    private val state = M4State(context)
    private val now = Instant.parse("2026-12-04T12:00:00Z")
    private val day = LocalDate.parse("2026-12-04")
    private val row = M6ActivityRow(M6Metric.DISTANCE, day, "UTC", 1.25, now)
    private val step = M4Summary(day, "UTC", 42L, now)

    @Test
    fun oldAndNewProviderContractsRemainSeparateAndBoundToConsent() {
        state.salt()
        val consent = state.enable("a".repeat(64), false, false)
        state.cacheStore.save(consent, listOf(step))
        check(state.cacheStore.activity().isEmpty())
        state.cacheStore.save(consent, listOf(step), listOf(row))
        check(state.cacheStore.activity().isEmpty())
        state.report(consent, M4Report(M4Status.COMPLETE, now.toEpochMilli(), 0, 0, 0, 0, 0))
        check(state.cacheStore.activity() == listOf(row))
        m6ActivityCursor(state, now).use { cursor ->
            check(cursor.count == 1 && cursor.moveToFirst())
            check(cursor.getInt(0) == 2 && cursor.getString(1) == "distance")
            check(cursor.getDouble(cursor.getColumnIndexOrThrow("value")) == 1.25)
        }
        m4SummaryCursor(state, now).use { cursor ->
            check(cursor.moveToFirst() && cursor.getInt(0) == 1 && cursor.getLong(7) == 42L)
        }
        m6ActivityCursor(state, now.plusSeconds(7201)).use { check(it.count == 0) }
        m6ActivityCursor(state, now.minusSeconds(1)).use { check(it.count == 0) }
        val prefs = context.getSharedPreferences("sbr_m4_sync", Context.MODE_PRIVATE)
        val raw = requireNotNull(prefs.getString("cache", null))
        check(m6CachedActivity(raw, consent.copy(oxygen = true), M4Status.COMPLETE).isEmpty())
        check(m6CachedActivity(raw, consent.copy(energy = true), M4Status.COMPLETE).isEmpty())
        check(m6CachedActivity(raw, consent.copy(binding = "b".repeat(64)), M4Status.COMPLETE).isEmpty())
        check(m6CachedActivity(raw, consent.copy(generation = "wrong"), M4Status.COMPLETE).isEmpty())
        check(m6CachedActivity("invalid", consent, M4Status.COMPLETE).isEmpty())
        val legacy = JSONObject(raw).apply { remove("activity") }.toString()
        check(m6CachedActivity(legacy, consent, M4Status.COMPLETE).isEmpty())
        check(m6CachedActivity(null, consent, M4Status.COMPLETE).isEmpty())
        state.stop()
        m6ActivityCursor(state, now).use { check(it.count == 0) }
    }

    @Test
    fun untrustedCallerCannotReadExpandedProvider() {
        val provider = M4SummaryProvider()
        provider.attachInfo(context, ProviderInfo().apply { authority = M4_SUMMARY_AUTHORITY })
        val uri = Uri.parse("content://$M4_SUMMARY_AUTHORITY/v2/activity")
        check(runCatching { provider.query(uri, null, null, null, null) }.exceptionOrNull() is SecurityException)
        check(runCatching { provider.getType(uri) }.exceptionOrNull() is SecurityException)
    }
}
