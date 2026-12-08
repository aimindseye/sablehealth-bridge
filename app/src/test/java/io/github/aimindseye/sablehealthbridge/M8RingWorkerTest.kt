package io.github.aimindseye.sablehealthbridge

import android.Manifest
import androidx.health.connect.client.records.Record
import androidx.work.Data
import androidx.work.ListenableWorker
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import androidx.work.workDataOf
import io.github.aimindseye.sablehealthbridge.core.RingBattery
import io.github.aimindseye.sablehealthbridge.core.RingDay
import io.github.aimindseye.sablehealthbridge.core.RingDayPreview
import io.github.aimindseye.sablehealthbridge.core.RingStepSlot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class M8RingWorkerTest {
    private val context = RuntimeEnvironment.getApplication()
    private val state = M8RingState(context)
    private val registration = RegisteredRing("02:00:00:00:00:08", UUID.randomUUID().toString())
    private val now = Instant.parse("2026-12-05T12:00:00Z")

    @Test
    fun guardedWorkerNoConsentStaleConsentAndMissingBluetooth() =
        runBlocking {
            val worker = TestListenableWorkerBuilder<M8RingWorker>(context, inputData = Data.EMPTY).build()
            check(worker.doWork() == ListenableWorker.Result.success())
            val consent = state.enable(registration, ZoneOffset.UTC, false)
            check(worker.doWork() == ListenableWorker.Result.success())
            check(state.cursor() == 1)
            shadowOf(context).denyPermissions(Manifest.permission.BLUETOOTH_CONNECT)
            val active =
                TestListenableWorkerBuilder<M8RingWorker>(
                    context,
                    inputData = workDataOf("generation" to consent.generation),
                ).build()
            check(active.doWork() == ListenableWorker.Result.success())
            check(state.status().startsWith("Held:"))
            check(state.cursor() == 2)
            state.stop()
            check(runCatching { m8RingGuard(context, state, consent) }.isFailure)
        }

    @Test
    fun boundedSchedulingIsUniqueAndStopRevokesConsent() =
        runBlocking {
            WorkManagerTestInitHelper.initializeTestWorkManager(context)
            val manager = WorkManager.getInstance(context)
            try {
                val consent = state.enable(registration, ZoneOffset.UTC, false)
                m8ScheduleRing(context, consent)
                m8ScheduleRing(context, consent)
                val jobs = manager.getWorkInfosForUniqueWork(M8_RING_WORK).get(10, TimeUnit.SECONDS)
                check(jobs.count { !it.state.isFinished } == 1)
                m8StopRing(context)
                check(state.current() == null)
                manager.cancelUniqueWork(M8_RING_WORK).result.get(10, TimeUnit.SECONDS)
                val after = manager.getWorkInfosForUniqueWork(M8_RING_WORK).get(10, TimeUnit.SECONDS)
                check(after.none { !it.state.isFinished })
            } finally {
                manager.cancelAllWork().result.get(10, TimeUnit.SECONDS)
                WorkManagerTestInitHelper.closeWorkDatabase()
            }
        }

    @Test
    fun completeHistoryWritesOnceAndAttemptSurvivesRecreation() =
        runBlocking {
            val consent = state.enable(registration, ZoneOffset.UTC, false)
            val ports = Fixture(registration)
            val result = m8RunRing(state, consent, 1, ports) { now }
            check(result == "Completed day: 1 records verified")
            check(ports.writes == 1 && ports.guards == 3)
            val repeated = m8RunRing(M8RingState(context), consent, 1, ports) { now }
            check(repeated == "Held: previously attempted or ineligible day")
            check(ports.writes == 1 && ports.reads == 1)
        }

    @Test
    fun incompleteEmptyOverlapAndDeniedImportNeverWrite() =
        runBlocking {
            val consent = state.enable(registration, ZoneOffset.UTC, false)
            val ports = Fixture(registration)
            ports.complete = false
            check(m8RunRing(state, consent, 1, ports) { now } == "Held: incomplete ring history")
            ports.complete = true
            ports.empty = true
            val emptyResult = m8RunRing(state, consent, 1, ports) { now }
            check(emptyResult == "No eligible steps or pulse; no records written")
            ports.empty = false
            ports.conflict = true
            check(m8RunRing(state, consent, 1, ports) { now } == "Held: existing Health Connect records")
            ports.conflict = false
            ports.allowed = false
            check(runCatching { m8RunRing(state, consent, 1, ports) { now } }.isFailure)
            check(ports.writes == 0)
        }

    @Test
    fun uncertainWriteHeldAndCancellationPropagates() =
        runBlocking {
            val consent = state.enable(registration, ZoneOffset.UTC, false)
            val ports = Fixture(registration)
            ports.uncertain = true
            check(runCatching { m8RunRing(state, consent, 1, ports) { now } }.isFailure)
            check(ports.writes == 1)
            check(m8RunRing(state, consent, 1, ports) { now } == "Held: previously attempted or ineligible day")
            val factory: (M8RingState, M8RingConsent) -> M8RingPorts =
                { _, _ -> throw CancellationException("fixture") }
            val cancelled = runCatching { executeM8RingWork(state, consent.generation, factory) }.exceptionOrNull()
            check(cancelled is CancellationException)
            check(state.cursor() == 1)
            executeM8RingWork(state, consent.generation) { _, _ -> error("fixture") }
            check(state.status().startsWith("Held:") && state.cursor() == 2)
        }

    @Test
    fun independentReadbackFailureKeepsReservationAndRefusesRetry() =
        runBlocking {
            val consent = state.enable(registration, ZoneOffset.UTC, false)
            val ports = Fixture(registration)
            ports.independentlyVerified = false
            check(runCatching { m8RunRing(state, consent, 1, ports) { now } }.isFailure)
            check(ports.writes == 1)
            check(m8RunRing(state, consent, 1, ports) { now } == "Held: previously attempted or ineligible day")
            check(ports.writes == 1)
        }

    private class Fixture(
        private val registration: RegisteredRing,
    ) : M8RingPorts,
        RingHistoryStore {
        var complete = true
        var empty = false
        var conflict = false
        var allowed = true
        var uncertain = false
        var independentlyVerified = true
        var reads = 0
        var writes = 0
        var guards = 0

        override suspend fun guard(): RegisteredRing {
            guards++
            return registration
        }

        override suspend fun read(
            registration: RegisteredRing,
            day: RingDay,
            now: Instant,
        ): RingReadResult {
            reads++
            val steps = if (empty) emptyList() else listOf(RingStepSlot(0, 100, 10))
            return RingReadResult(
                RingBattery(90, false),
                "Fixture",
                RingDayPreview(day, steps, emptyList()),
                null,
                null,
                complete,
                complete,
            )
        }

        override fun store(): RingHistoryStore = this

        override suspend fun granted(): Boolean = allowed

        override suspend fun overlaps(day: RingDay): Boolean = conflict

        override suspend fun verifyIndependent(
            day: RingDay,
            records: List<Record>,
        ): Boolean = independentlyVerified && records.size == 1

        override suspend fun insert(records: List<Record>) {
            check(records.size == 1)
            writes++
            check(!uncertain)
        }
    }
}
