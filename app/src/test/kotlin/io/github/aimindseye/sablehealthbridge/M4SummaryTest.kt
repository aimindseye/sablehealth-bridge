package io.github.aimindseye.sablehealthbridge

import android.net.Uri
import io.github.aimindseye.sablehealthbridge.core.M4Summary
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class M4SummaryTest {
    private val state = M4State(RuntimeEnvironment.getApplication())
    private val now = Instant.parse("2026-01-02T12:00:00Z")
    private val day = LocalDate.parse("2026-01-01")

    @Before
    fun initializeAccountSalt() {
        state.salt()
    }

    @Test
    fun cursorPreservesNullAndFreshness() {
        val consent = state.enable("a".repeat(64), false, false)
        val summaries = listOf(M4Summary(day, "UTC", 123L, now), M4Summary(day.minusDays(1), "UTC", null, now))
        state.cacheStore.save(consent, summaries)
        state.report(consent, M4Report(M4Status.COMPLETE, now.toEpochMilli(), 0, 0, 0, 0, 0))
        m4SummaryCursor(state, now).use { cursor ->
            check(cursor.count == 2 && cursor.moveToFirst())
            check(cursor.getString(cursor.getColumnIndexOrThrow("civil_date")) == day.toString())
            check(cursor.getLong(cursor.getColumnIndexOrThrow("value")) == 123L)
            check(cursor.getString(cursor.getColumnIndexOrThrow("freshness")) == "FRESH")
            check(cursor.moveToNext() && cursor.isNull(cursor.getColumnIndexOrThrow("value")))
            check(cursor.getString(cursor.getColumnIndexOrThrow("freshness")) == "EMPTY")
        }
        state.report(consent, M4Report(M4Status.INCOMPLETE, now.toEpochMilli() + 1, 0, 0, 0, 0, 0))
        m4SummaryCursor(state, now).use { cursor ->
            check(cursor.moveToFirst() && cursor.getString(cursor.getColumnIndexOrThrow("freshness")) == "STALE")
        }
        state.stop()
        m4SummaryCursor(state, now).use { check(it.count == 0) }
    }

    @Test
    fun callerRequiresAllThreeIndependentChecks() {
        val combinations = (0..7).map { bits -> Triple(bits and 1 != 0, bits and 2 != 0, bits and 4 != 0) }
        for ((expectedPackage, signed, permission) in combinations) {
            val result = runCatching { m4RequireSummaryCaller(expectedPackage, signed, permission) }
            val allowed = expectedPackage && signed && permission
            check(result.isSuccess == allowed)
            if (!allowed) check(result.exceptionOrNull() is SecurityException)
        }
    }

    @Test
    fun providerMutationsAlwaysFail() {
        val provider = M4SummaryProvider()
        val uri = Uri.parse("content://$M4_SUMMARY_AUTHORITY/v1/steps")
        check(provider.onCreate())
        check(runCatching { provider.insert(uri, null) }.exceptionOrNull() is UnsupportedOperationException)
        check(runCatching { provider.update(uri, null, null, null) }.exceptionOrNull() is UnsupportedOperationException)
        check(runCatching { provider.delete(uri, null, null) }.exceptionOrNull() is UnsupportedOperationException)
    }
}
