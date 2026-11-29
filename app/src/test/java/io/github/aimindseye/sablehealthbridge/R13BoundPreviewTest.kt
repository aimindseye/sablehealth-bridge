package io.github.aimindseye.sablehealthbridge

import io.github.aimindseye.sablehealthbridge.core.SLEEP_SCOPE
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class R13BoundPreviewTest {
    private val settings = SyncSettings(syncPreferences(RuntimeEnvironment.getApplication()))
    private val fixture = syncConsent()
    private val grant = ProbeAuthorization(false, setOf(SLEEP_SCOPE), "synthetic")
    private val batch = SleepBatch(listOf(testSleep()))

    @Test
    fun noConsentDoesNotContactGoogleAndValidConsentReadsOnly() =
        runBlocking {
            val absent =
                readBoundPreview(
                    settings,
                    { error("No consent") },
                    { _, _ -> error("No identity") },
                    { error("No read") },
                )
            check(absent == null)
            check(androidBoundPreview(RuntimeEnvironment.getApplication()) { error("No read") } == null)
            val consent = settings.enable(fixture.salt, fixture.binding, fixture.minutes)
            var reads = 0
            val result =
                readBoundPreview(
                    settings,
                    { grant },
                    { _, salt ->
                        check(salt == consent.salt)
                        consent.binding
                    },
                ) { token ->
                    check(token == "synthetic")
                    reads++
                    batch
                }
            check(result == batch && reads == 1 && settings.current() == consent)
            check(settings.history().isEmpty())
        }

    @Test
    fun accountMismatchResolutionScopeFailureAndCancellationDoNotRead() =
        runBlocking {
            val consent = settings.enable(fixture.salt, fixture.binding, fixture.minutes)
            val rejected =
                listOf(
                    ProbeAuthorization(true, setOf(SLEEP_SCOPE), "synthetic"),
                    ProbeAuthorization(false, setOf("wrong"), "synthetic"),
                    ProbeAuthorization(false, setOf(SLEEP_SCOPE), null),
                )
            for (candidate in rejected) {
                val result =
                    runCatching {
                        readBoundPreview(settings, { candidate }, { _, _ -> error("Unexpected identity") }) {
                            error("Unexpected read")
                        }
                    }
                check(result.exceptionOrNull() is Hold)
            }
            val mismatch =
                runCatching {
                    readBoundPreview(settings, { grant }, { _, _ -> "wrong" }) { error("Unexpected read") }
                }
            check(mismatch.exceptionOrNull() is Hold && settings.current() == consent)
            val cancelled =
                runCatching {
                    readBoundPreview(settings, { throw CancellationException() }, { _, _ -> consent.binding }) { batch }
                }
            check(cancelled.exceptionOrNull() is CancellationException)
        }

    @Test
    fun consentRevokedAtEveryBoundaryDiscardsRead() =
        runBlocking {
            for (stage in 0..2) {
                val consent = settings.enable(fixture.salt, fixture.binding, fixture.minutes)
                var reads = 0
                val result =
                    runCatching {
                        readBoundPreview(
                            settings,
                            {
                                if (stage == 0) settings.stop()
                                grant
                            },
                            { _, _ ->
                                if (stage == 1) settings.stop()
                                consent.binding
                            },
                        ) {
                            reads++
                            if (stage == 2) settings.stop()
                            batch
                        }
                    }
                check(result.exceptionOrNull() is Hold && settings.current() == null)
                check(reads == if (stage == 2) 1 else 0)
            }
        }
}
