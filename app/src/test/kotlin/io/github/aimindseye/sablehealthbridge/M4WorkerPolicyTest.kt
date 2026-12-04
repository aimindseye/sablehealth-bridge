package io.github.aimindseye.sablehealthbridge

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class M4WorkerPolicyTest {
    private val state = M4State(RuntimeEnvironment.getApplication())
    private val binding = "a".repeat(64)
    private val finished = M4Report(M4Status.COMPLETE, 0, 1, 2, 3, 4, 5)

    @Before
    fun initializeAccountSalt() {
        state.salt()
    }

    @Test
    fun completedRunRetainsActualCounters() =
        runBlocking {
            val consent = state.enable(binding, true, false)
            m4RunWorker(state, consent, { "synthetic-access" }) { _, progress ->
                progress(finished.copy(status = M4Status.RUNNING))
                finished
            }
            check(state.report().status == M4Status.COMPLETE && state.report().inserted == 1)
            check(state.lastSuccess() > 0 && state.history().size == 1)
        }

    @Test
    fun absentAuthorizationPreventsExecution() =
        runBlocking {
            val consent = state.enable(binding, false, false)
            m4RunWorker(state, consent, { null }) { _, _ -> error("unexpected execution") }
            check(state.report().status == M4Status.AUTH_REQUIRED && state.current() == null)
        }

    @Test
    fun pausesAndErrorsAreClassifiedWithoutLosingCounters() =
        runBlocking {
            val cases =
                listOf(
                    M4Pause(M4Status.UNCERTAIN) to M4Status.UNCERTAIN,
                    SecurityException() to M4Status.PERMISSION_REQUIRED,
                    Hold("M4 API HTTP 401") to M4Status.AUTH_REQUIRED,
                    Hold("M4 API HTTP 403") to M4Status.AUTH_REQUIRED,
                    Hold("M4 API HTTP 429") to M4Status.INCOMPLETE,
                    IllegalStateException() to M4Status.INCOMPLETE,
                )
            for ((failure, expected) in cases) {
                state.stop()
                val consent = state.enable(binding, false, false)
                m4RunWorker(state, consent, { "synthetic-access" }) { _, progress ->
                    progress(finished.copy(status = M4Status.RUNNING))
                    throw failure
                }
                check(state.report().status == expected && state.report().inserted == 1)
            }
        }

    @Test
    fun cancellationDoesNotRecordCompletedRun() =
        runBlocking {
            val consent = state.enable(binding, false, false)
            val result =
                runCatching {
                    m4RunWorker(state, consent, { "synthetic-access" }) { _, _ -> throw CancellationException() }
                }
            check(result.exceptionOrNull() is CancellationException)
            check(state.report().status == M4Status.RUNNING && state.history().isEmpty())
        }
}
