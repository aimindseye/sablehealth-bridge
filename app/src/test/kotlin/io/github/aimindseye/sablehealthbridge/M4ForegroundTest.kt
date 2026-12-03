package io.github.aimindseye.sablehealthbridge

import io.github.aimindseye.sablehealthbridge.core.M4Metric
import io.github.aimindseye.sablehealthbridge.core.M4Observation
import io.github.aimindseye.sablehealthbridge.core.M4Summary
import io.github.aimindseye.sablehealthbridge.core.m4Scopes
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
class M4ForegroundTest {
    private val state = M4State(RuntimeEnvironment.getApplication())
    private val ports = Ports()
    private val screen = M4Foreground(state, CoroutineScope(Dispatchers.Unconfined), ports)

    private fun connect() {
        screen.connect()
        screen.accept(ports.generation, m4Scopes, "synthetic-access")
        check(screen.connected && !screen.busy)
    }

    private fun preview() {
        connect()
        screen.preview()
        check(screen.ready && screen.energyReady && !screen.busy)
    }

    @Test
    fun authorizationIsExplicitAndRejectsStaleOrWrongScope() {
        screen.refresh()
        screen.preview()
        screen.enable(false, false)
        screen.requestImports(false)
        screen.syncNow()
        check(screen.message == "Sync is off" && ports.scheduled.isEmpty())
        screen.connect()
        screen.connect()
        check(ports.generation == 1L && screen.busy)
        screen.accept(0, m4Scopes, "synthetic-access")
        check(!screen.connected)
        screen.accept(ports.generation, emptyList(), "synthetic-access")
        check(!screen.connected && !screen.busy)
        screen.connect()
        screen.authorizationFailure(ports.generation - 1, "stale")
        check(screen.busy)
        screen.authorizationFailure(ports.generation, "cancelled")
        check(!screen.busy && screen.message == "cancelled")
        ports.fail = "authorize"
        screen.connect()
        check(!screen.busy && !screen.connected)
    }

    @Test
    fun summaryConsentAndStop() {
        preview()
        screen.enable(false, false)
        check(screen.enabled && !screen.connected && ports.scheduled.size == 1)
        check(!ports.scheduled.single().oxygen && !ports.scheduled.single().energy)
        screen.connect()
        screen.syncNow()
        check(ports.scheduled.size == 2 && screen.message == "Sync requested")
        ports.fail = "schedule"
        screen.syncNow()
        check(screen.message == "Scheduling failed")
        ports.fail = null
        screen.disconnect()
        check(!screen.enabled && state.current() == null && ports.cancels == 1)
        check(screen.message.contains("Google grant unchanged"))
    }

    @Test
    fun importPermissionsDeniedAndGranted() {
        preview()
        screen.requestImports(false)
        screen.requestImports(false)
        check(ports.requested.single() == m4OxygenPermissions)
        screen.permissionsResult(ports.generation, emptySet())
        check(!screen.ready && state.current() == null)
        preview()
        screen.requestImports(true)
        check(ports.requested.last() == m4OxygenPermissions + m4EnergyPermissions)
        screen.permissionsResult(ports.generation, m4OxygenPermissions + m4EnergyPermissions)
        check(screen.enabled && state.current()?.energy == true)
    }

    @Test
    fun accountChangeAndSchedulingFailureFailClosed() {
        preview()
        ports.binding = "b".repeat(64)
        screen.enable(false, false)
        check(state.current() == null && !screen.ready && !screen.busy)
        screen.connect()
        screen.accept(ports.generation, m4Scopes, "synthetic-access")
        check(!screen.connected)
        ports.binding = "a".repeat(64)
        preview()
        ports.fail = "schedule"
        screen.enable(false, false)
        check(state.current() == null && !screen.enabled && !screen.ready)
    }

    @Test
    fun previewAndPermissionLaunchFailures() {
        connect()
        ports.fail = "preview"
        screen.preview()
        check(!screen.ready && !screen.connected && screen.message.contains("incomplete"))
        ports.fail = null
        preview()
        ports.fail = "permissions"
        screen.requestImports(true)
        check(!screen.busy && !screen.ready && state.current() == null)
        ports.fail = "cancel"
        screen.disconnect()
        check(screen.message.contains("could not be confirmed"))
    }

    @Test
    fun lateResultAfterDisconnectCannotEnable() {
        screen.connect()
        val generation = ports.generation
        ports.pending = CompletableDeferred()
        screen.accept(generation, m4Scopes, "synthetic-access")
        check(screen.busy)
        screen.disconnect()
        ports.pending?.complete(Unit)
        screen.accept(generation, m4Scopes, "synthetic-access")
        check(!screen.connected && state.current() == null)
        screen.close()
        check(!screen.authorizationCurrent(generation))
    }

    @Test
    fun missingEnergyCannotEnableEnergyImport() {
        ports.emptyEnergy = true
        connect()
        screen.preview()
        check(screen.ready && !screen.energyReady)
        screen.requestImports(true)
        screen.enable(true, true)
        check(ports.requested.isEmpty() && state.current() == null)
        screen.requestImports(false)
        screen.permissionsResult(ports.generation, m4OxygenPermissions)
        check(state.current()?.oxygen == true && state.current()?.energy == false)
    }

    @Test
    fun currentStatusUsesCachedSummaryAndCompletedRun() {
        preview()
        screen.enable(false, false)
        val consent = requireNotNull(state.current())
        val now = Instant.now()
        val summary = M4Summary(LocalDate.parse("2026-01-01"), "UTC", 42L, now)
        state.cacheStore.save(consent, listOf(summary))
        state.report(consent, M4Report(M4Status.COMPLETE, now.toEpochMilli(), 1, 2, 3, 0, 0))
        screen.refresh()
        check(screen.status.contains("Provider steps") && screen.status.contains("42"))
        check(screen.history.contains("COMPLETE") && screen.history.contains("1 inserted"))
        screen.disconnect()
        screen.refresh()
        check(screen.status.contains("No available summary"))
    }

    private class Ports : M4ForegroundPorts {
        var generation = 0L
        var binding = "a".repeat(64)
        var fail: String? = null
        var pending: CompletableDeferred<Unit>? = null
        var emptyEnergy = false
        var cancels = 0
        val requested = mutableListOf<Set<String>>()
        val scheduled = mutableListOf<M4Consent>()

        override fun authorize(generation: Long) {
            check(fail != "authorize")
            this.generation = generation
        }

        override suspend fun account(
            token: String,
            salt: String,
        ): String {
            pending?.await()
            return binding
        }

        override suspend fun preview(
            token: String,
            binding: String,
            salt: String,
        ): M4Preview {
            check(fail != "preview")
            val time = Instant.parse("2026-01-02T01:00:00Z")
            val oxygen = M4Observation(M4Metric.OXYGEN, time, time, ZoneOffset.UTC, ZoneOffset.UTC, 96.0)
            val energy = oxygen.copy(metric = M4Metric.ENERGY, end = time.plusSeconds(60), value = 1.5)
            return M4Preview(
                M4Batch(listOf(oxygen), 0, 0, 0),
                M4Batch(if (emptyEnergy) emptyList() else listOf(energy), 0, 0, 0),
                M4Summary(LocalDate.parse("2026-01-01"), "UTC", 42L, time),
                0 to 0,
            )
        }

        override fun permissions(
            generation: Long,
            requested: Set<String>,
        ) {
            check(generation == this.generation)
            check(fail != "permissions")
            this.requested.add(requested)
        }

        override fun schedule(consent: M4Consent) {
            check(fail != "schedule")
            scheduled.add(consent)
        }

        override fun cancel() {
            check(fail != "cancel")
            cancels++
        }
    }
}
