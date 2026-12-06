package io.github.aimindseye.sablehealthbridge

import android.content.Context
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.StepsRecord
import io.github.aimindseye.sablehealthbridge.core.RingDay
import io.github.aimindseye.sablehealthbridge.core.RingDayPreview
import io.github.aimindseye.sablehealthbridge.core.RingHistoryProtocol
import io.github.aimindseye.sablehealthbridge.core.RingPulseSlot
import io.github.aimindseye.sablehealthbridge.core.RingStepSlot
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RingHistoryPolicyTest {
    private val day = RingDay(LocalDate.of(2026, 11, 30), ZoneOffset.UTC)
    private val now = Instant.parse("2026-12-01T12:00:00Z")
    private val preview =
        RingDayPreview(
            day,
            listOf(RingStepSlot(1, 100, 50), RingStepSlot(2, 0, 0)),
            listOf(RingPulseSlot(7, 72)),
        )
    private val registration = UUID.randomUUID().toString()

    @Test
    fun onlyReadCommandsAllowed() {
        check(allowedRingCommand(RingHistoryProtocol.batteryRequest()))
        check(allowedRingCommand(RingHistoryProtocol.stepsRequest(1)))
        check(allowedRingCommand(RingHistoryProtocol.pulseRequest(day.start.epochSecond)))
        for (command in listOf(1, 8, 16, 22, 0x69, 0x6a, 0xbc)) {
            val frame = ByteArray(16)
            frame[0] = command.toByte()
            frame[15] = command.toByte()
            check(!allowedRingCommand(frame))
        }
        check(!allowedRingCommand(byteArrayOf()))
        val invalid = RingHistoryProtocol.batteryRequest()
        invalid[1] = 1
        invalid[15] = 4
        check(!allowedRingCommand(invalid))
    }

    @Test
    fun insertOnceAndNeverWriteWhenDeniedOrConflicted() =
        runBlocking {
            val store = Fixture()
            check(importRingDay(store, preview, registration, true, now) == 2)
            val steps = store.records.filterIsInstance<StepsRecord>().single()
            val pulse = store.records.filterIsInstance<HeartRateRecord>().single()
            check(steps.count == 100L && steps.startTime == day.start.plusSeconds(900))
            check(pulse.samples.single().beatsPerMinute == 72L)
            check(steps.metadata.device?.manufacturer == "COLMI" && pulse.metadata.device?.model == "R02")
            check(steps.metadata.clientRecordId == ringRecords(preview, registration).first().metadata.clientRecordId)
            check(runCatching { importRingDay(store, preview, registration, true, now) }.isFailure)
            store.records = emptyList()
            check(runCatching { importRingDay(store, preview, registration, false, now) }.isFailure)
            store.permission = false
            check(runCatching { importRingDay(store, preview, registration, true, now) }.isFailure)
            check(store.writes == 1)
        }

    @Test
    fun localRegistrationIsStableAndCannotSilentlyChangeRing() {
        val context = RuntimeEnvironment.getApplication()
        val preferences = context.getSharedPreferences("sbr_ring_registry", Context.MODE_PRIVATE)
        check(preferences.edit().clear().commit())
        val registry = RingRegistry(context)
        check(registry.get() == null)
        val first = "02:00:00:00:00:01"
        registry.register(first)
        val expected = requireNotNull(registry.get())
        registry.register(first)
        check(registry.get() == expected)
        check(runCatching { registry.register("02:00:00:00:00:02") }.isFailure)
        check(runCatching { registry.register("invalid") }.isFailure)
        registry.forget()
        check(registry.get() == null)
    }

    @Test
    fun emptyAndMalformedImportsAreRefused() =
        runBlocking {
            val store = Fixture()
            val empty = preview.copy(steps = emptyList(), pulse = emptyList())
            check(runCatching { importRingDay(store, empty, registration, true, now) }.isFailure)
            check(runCatching { ringRecords(preview, "invalid") }.isFailure)
            check(ringRecords(preview.copy(pulse = emptyList()), registration).size == 1)
            check(ringRecords(preview.copy(steps = emptyList()), registration).size == 1)
            check(store.writes == 0)
            store.revokeAfterRead = true
            check(runCatching { importRingDay(store, preview, registration, true, now) }.isFailure)
            check(store.writes == 0)
        }

    @Test
    fun uncertainIndependentReadbackCannotReturnSuccess() =
        runBlocking {
            val store = Fixture()
            store.independentlyVerified = false
            check(runCatching { importRingDay(store, preview, registration, true, now) }.isFailure)
            check(store.writes == 1)
            check(runCatching { importRingDay(store, preview, registration, true, now) }.isFailure)
            check(store.writes == 1)
        }

    private class Fixture : RingHistoryStore {
        var independentlyVerified = true
        var revokeAfterRead = false
        var permission = true
        var writes = 0
        var records = emptyList<Record>()

        override suspend fun granted(): Boolean = permission

        override suspend fun overlaps(day: RingDay): Boolean {
            if (revokeAfterRead) permission = false
            return records.isNotEmpty()
        }

        override suspend fun verifyIndependent(
            day: RingDay,
            records: List<Record>,
        ): Boolean = independentlyVerified && this.records == records

        override suspend fun insert(records: List<Record>) {
            writes++
            this.records = records
        }
    }
}
