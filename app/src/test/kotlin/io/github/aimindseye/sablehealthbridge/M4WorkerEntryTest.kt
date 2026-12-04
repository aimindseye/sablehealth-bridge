package io.github.aimindseye.sablehealthbridge

import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.workDataOf
import io.github.aimindseye.sablehealthbridge.core.M4Metric
import io.github.aimindseye.sablehealthbridge.core.m4Scopes
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class M4WorkerEntryTest {
    private val context = RuntimeEnvironment.getApplication()
    private val state = M4State(context)

    @Test
    fun actualWorkerIgnoresMissingAndStaleConsent() =
        runBlocking {
            val stopped = TestListenableWorkerBuilder<M4Worker>(context).build()
            check(stopped.doWork() == ListenableWorker.Result.success())
            state.salt()
            val consent = state.enable("a".repeat(64), false, false)
            val stale =
                TestListenableWorkerBuilder<M4Worker>(context)
                    .setInputData(workDataOf("generation" to "expired-generation"))
                    .build()
            check(stale.doWork() == ListenableWorker.Result.success())
            check(state.current() == consent && state.lastSuccess() == 0L)
            check(state.history().isEmpty())
        }

    @Test
    fun productionRequestIsRestrictedToDocumentedReadScopes() {
        val request = m4Request()
        check(request.requestedScopes.map { it.scopeUri }.toSet() == m4Scopes.toSet())
    }

    @Test
    fun actualRunPortsBuildLocalStoreWithoutNetworkOrPermissionGrant() =
        runBlocking {
            state.salt()
            val consent = state.enable("a".repeat(64), true, false)
            val before = Instant.now()
            val ports = AndroidM4RunPorts(context, state, consent, "synthetic-access")
            check(!ports.now().isBefore(before))
            check(ports.zone() == ZoneId.systemDefault() && ports.elapsed() >= 0)
            val store = ports.store(M4Metric.OXYGEN) { error("account no longer current") }
            check(runCatching { store.guard() }.isFailure)
        }
}
