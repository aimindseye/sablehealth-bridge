package io.github.aimindseye.sablehealthbridge

import android.content.pm.ProviderInfo
import android.net.Uri
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class M4ProviderBoundaryTest {
    @Test
    fun untrustedLocalCallerCannotReadProvider() {
        val context = RuntimeEnvironment.getApplication()
        val provider = M4SummaryProvider()
        val info = ProviderInfo().apply { authority = M4_SUMMARY_AUTHORITY }
        provider.attachInfo(context, info)
        val uri = Uri.parse("content://$M4_SUMMARY_AUTHORITY/v1/steps")
        check(runCatching { provider.query(uri, null, null, null, null) }.exceptionOrNull() is SecurityException)
        check(runCatching { provider.getType(uri) }.exceptionOrNull() is SecurityException)
        val wrong = Uri.parse("content://$M4_SUMMARY_AUTHORITY/v1/raw")
        check(runCatching { provider.getType(wrong) }.exceptionOrNull() is IllegalArgumentException)
    }

    @Test
    fun writeOperationsRemainUnsupported() {
        val provider = M4SummaryProvider()
        val uri = Uri.parse("content://$M4_SUMMARY_AUTHORITY/v1/steps")
        check(runCatching { provider.insert(uri, null) }.exceptionOrNull() is UnsupportedOperationException)
        check(runCatching { provider.update(uri, null, null, null) }.exceptionOrNull() is UnsupportedOperationException)
        check(runCatching { provider.delete(uri, null, null) }.exceptionOrNull() is UnsupportedOperationException)
    }

    @Test
    fun fixedQueryContractRejectsSelectionAndUnexpectedProjection() {
        val context = RuntimeEnvironment.getApplication()
        val state = M4State(context)
        val columns = m4SummaryCursor(state, java.time.Instant.EPOCH).use { it.columnNames }
        m4ValidateSummaryQuery(null, null, null, null)
        m4ValidateSummaryQuery(columns, null, null, null)
        check(runCatching { m4ValidateSummaryQuery(arrayOf("value"), null, null, null) }.isFailure)
        check(runCatching { m4ValidateSummaryQuery(columns.reversedArray(), null, null, null) }.isFailure)
        check(runCatching { m4ValidateSummaryQuery(null, "value > 0", null, null) }.isFailure)
        check(runCatching { m4ValidateSummaryQuery(null, null, arrayOf("1"), null) }.isFailure)
        check(runCatching { m4ValidateSummaryQuery(null, null, null, "value") }.isFailure)
    }
}
