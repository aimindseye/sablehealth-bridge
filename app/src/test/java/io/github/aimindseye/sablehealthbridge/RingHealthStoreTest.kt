package io.github.aimindseye.sablehealthbridge

import android.annotation.SuppressLint
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.response.InsertRecordsResponse
import androidx.health.connect.client.response.ReadRecordResponse
import androidx.health.connect.client.response.ReadRecordsResponse
import androidx.health.connect.client.time.TimeRangeFilter
import io.github.aimindseye.sablehealthbridge.core.RingDay
import io.github.aimindseye.sablehealthbridge.core.RingDayPreview
import io.github.aimindseye.sablehealthbridge.core.RingPulseSlot
import io.github.aimindseye.sablehealthbridge.core.RingStepSlot
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy
import java.time.LocalDate
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@SuppressLint("RestrictedApi") // Construct synthetic Health Connect responses in tests only.
class RingHealthStoreTest {
    private val day = RingDay(LocalDate.of(2026, 11, 30), ZoneOffset.UTC)
    private val records =
        ringRecords(
            RingDayPreview(day, listOf(RingStepSlot(0, 100, 20)), listOf(RingPulseSlot(1, 72))),
            "00000000-0000-0000-0000-000000000001",
        )
    private val fixture = StoreFixture()
    private val store = AndroidRingHistoryStore({ fixture.client }, { fixture.available })

    @Test
    fun permissionsAndEveryWriterOverlap() =
        runBlocking {
            check(store.granted())
            fixture.available = false
            check(!store.granted())
            fixture.available = true
            fixture.granted = emptySet()
            check(!store.granted())
            fixture.granted = RING_HISTORY_PERMISSIONS
            check(!store.overlaps(day))
            val steps = records.filterIsInstance<StepsRecord>()
            val pulse = records.filterIsInstance<HeartRateRecord>()
            fixture.pages = { request ->
                if (request.recordType == StepsRecord::class) {
                    if (request.pageToken == null) {
                        ReadRecordsResponse(emptyList<Record>(), "next")
                    } else {
                        ReadRecordsResponse(steps, null)
                    }
                } else {
                    error("Step overlap must short circuit")
                }
            }
            check(store.overlaps(day))
            fixture.pages = { request ->
                if (request.recordType == HeartRateRecord::class) {
                    ReadRecordsResponse(pulse, null)
                } else {
                    ReadRecordsResponse(emptyList<Record>(), null)
                }
            }
            check(store.overlaps(day))
        }

    @Test
    fun incompleteOversizedAndRepeatedPaginationCannotAuthorizeAnImport() =
        runBlocking {
            val steps = records.filterIsInstance<StepsRecord>().single()
            val earlier =
                StepsRecord(
                    startTime = day.start.minusSeconds(1800),
                    startZoneOffset = ZoneOffset.UTC,
                    endTime = day.start,
                    endZoneOffset = ZoneOffset.UTC,
                    count = 10,
                    metadata = steps.metadata,
                )
            fixture.pages = { request ->
                if (request.recordType == StepsRecord::class) {
                    ReadRecordsResponse(listOf(earlier), null)
                } else {
                    ReadRecordsResponse(emptyList<Record>(), null)
                }
            }
            check(!store.overlaps(day))
            fixture.pages = { ReadRecordsResponse(emptyList<Record>(), "repeat") }
            check(runCatching { store.overlaps(day) }.isFailure)
            fixture.pages = { ReadRecordsResponse(emptyList<Record>(), "") }
            check(runCatching { store.overlaps(day) }.isFailure)
            fixture.pages = { ReadRecordsResponse(List(501) { earlier }, null) }
            check(runCatching { store.overlaps(day) }.isFailure)
            var cursor = 0
            fixture.pages = { ReadRecordsResponse(emptyList<Record>(), (++cursor).toString()) }
            check(runCatching { store.overlaps(day) }.isFailure)
            check(cursor == 30 && fixture.inserts == 0)
        }

    @Test
    fun readbackMustMatchUniqueIdsAndDeviceAttribution() =
        runBlocking {
            fixture.readback = records
            store.insert(records)
            check(fixture.inserts == 1)
            fixture.ids = listOf("one")
            check(runCatching { store.insert(records) }.isFailure)
            fixture.ids = listOf("one", "one")
            check(runCatching { store.insert(records) }.isFailure)
            fixture.ids = listOf("one", "two")
            fixture.readback = records.reversed()
            check(runCatching { store.insert(records) }.isFailure)
            val expected = records.first() as StepsRecord
            for ((manufacturer, model) in listOf("Other" to "R02", "COLMI" to "Other")) {
                val altered =
                    StepsRecord(
                        startTime = expected.startTime,
                        startZoneOffset = expected.startZoneOffset,
                        endTime = expected.endTime,
                        endZoneOffset = expected.endZoneOffset,
                        count = expected.count,
                        metadata =
                            Metadata.autoRecorded(
                                device = Device(manufacturer = manufacturer, model = model, type = Device.TYPE_RING),
                                clientRecordId = requireNotNull(expected.metadata.clientRecordId),
                                clientRecordVersion = 1,
                            ),
                    )
                fixture.readback = listOf(altered, records.last())
                check(runCatching { store.insert(records) }.isFailure)
            }
            check(fixture.inserts == 6)
        }

    @Test
    fun changedStepValueCannotPassReadback() =
        runBlocking {
            val expected = records.first() as StepsRecord
            val altered =
                StepsRecord(
                    startTime = expected.startTime,
                    startZoneOffset = expected.startZoneOffset,
                    endTime = expected.endTime,
                    endZoneOffset = expected.endZoneOffset,
                    count = expected.count + 1,
                    metadata = expected.metadata,
                )
            fixture.readback = listOf(altered, records.last())
            check(runCatching { store.insert(records) }.isFailure)
        }

    @Test
    fun independentAuditReadsBothTypesAndRejectsIncompletePages() =
        runBlocking {
            val steps = records.filterIsInstance<StepsRecord>()
            val pulse = records.filterIsInstance<HeartRateRecord>()
            fixture.pages = { request ->
                if (request.recordType == StepsRecord::class) {
                    if (request.pageToken == null) {
                        ReadRecordsResponse(steps, "next")
                    } else {
                        ReadRecordsResponse(steps, null)
                    }
                } else {
                    ReadRecordsResponse(pulse, null)
                }
            }
            val audit = readM8RingAudit({ fixture.client }, day, records)
            check(audit.copy(window = null) == M8RingAudit(2, 1, 1, 3))
            val window = requireNotNull(audit.window)
            check(window.stepsPages == 2 && window.pulsePages == 1)
            val origins = listOf(window.bridgeRecords, window.otherRecords, window.unknownRecords)
            check(origins.sumOf { requireNotNull(it) } == 3)
            check(requireNotNull(window.bridgeExpectedRecords) in 0..audit.expected)
            fixture.granted = emptySet()
            check(readM8RingAudit({ fixture.client }, day, records).status == M8AuditStatus.READ_PERMISSION_MISSING)
            fixture.granted = RING_HISTORY_PERMISSIONS
            fixture.pages = {
                fixture.granted = emptySet()
                ReadRecordsResponse(emptyList<Record>(), null)
            }
            check(readM8RingAudit({ fixture.client }, day, records).status == M8AuditStatus.READ_PERMISSION_LOST)
            fixture.granted = RING_HISTORY_PERMISSIONS
            fixture.pages = { ReadRecordsResponse(emptyList<Record>(), "repeat") }
            check(readM8RingAudit({ fixture.client }, day, records).status == M8AuditStatus.PAGE_TOKEN_INVALID)
            fixture.pages = { ReadRecordsResponse(List(501) { records.first() }, null) }
            check(readM8RingAudit({ fixture.client }, day, records).status == M8AuditStatus.PAGE_OVERSIZED)
            var cursor = 0
            fixture.pages = { ReadRecordsResponse(emptyList<Record>(), (++cursor).toString()) }
            val limited = readM8RingAudit({ fixture.client }, day, records)
            check(limited.status == M8AuditStatus.PAGE_LIMIT_REACHED)
            check(limited.window == M8AuditWindow(stepsPages = 30))
            check(cursor == 30)
            check(readM8RingAudit({ error("Unavailable") }, day, records).status == M8AuditStatus.READ_FAILED)
            check(readM8RingAudit({ throw SecurityException() }, day, records).status == M8AuditStatus.ACCESS_DENIED)
            check(readM8RingAudit({ fixture.client }, day, records, timeoutMs = 0).status == M8AuditStatus.TIMEOUT)
            val cancelled =
                runCatching {
                    readM8RingAudit({ throw kotlinx.coroutines.CancellationException() }, day, records)
                }.exceptionOrNull()
            check(cancelled is kotlinx.coroutines.CancellationException)
            check(fixture.inserts == 0)
        }

    @Test
    fun selectedDayAuditConsumesDensePagesAndReportsBothTypes() =
        runBlocking {
            val steps = records.filterIsInstance<StepsRecord>()
            val pulse = records.filterIsInstance<HeartRateRecord>()
            var pages = 0
            fixture.pages = { request ->
                val expectedRequest =
                    ReadRecordsRequest(
                        request.recordType,
                        TimeRangeFilter.between(day.start, day.end),
                        pageSize = 500,
                        pageToken = request.pageToken,
                    )
                check(request == expectedRequest)
                if (request.recordType == StepsRecord::class) {
                    pages++
                    val next = if (pages < 7) pages.toString() else null
                    ReadRecordsResponse(List(500) { steps.single() }, next)
                } else {
                    ReadRecordsResponse(pulse, null)
                }
            }
            val audit = readM8RingAudit({ fixture.client }, day, records)
            check(audit.status == M8AuditStatus.COMPLETE)
            check(audit.exactColmi == 1 && audit.duplicateCandidates == 1 && audit.overlapping == 3501)
            val window = requireNotNull(audit.window)
            check(window.stepsPages == 7 && window.pulsePages == 1)
            val origins = listOf(window.bridgeRecords, window.otherRecords, window.unknownRecords)
            check(origins.sumOf { requireNotNull(it) } == 3501)
            check(requireNotNull(window.bridgeExpectedRecords) in 0..audit.expected)
            fixture.pages = { request ->
                if (request.recordType == StepsRecord::class) {
                    ReadRecordsResponse(steps, null)
                } else {
                    ReadRecordsResponse(emptyList<Record>(), "repeat")
                }
            }
            val incomplete = readM8RingAudit({ fixture.client }, day, records)
            check(incomplete.status == M8AuditStatus.PAGE_TOKEN_INVALID)
            check(incomplete.window == M8AuditWindow(stepsPages = 1, pulsePages = 2))
            check(incomplete.exactColmi == 0 && incomplete.overlapping == 0 && fixture.inserts == 0)
        }

    @Test
    fun independentVerificationRefusesMissingForeignAndIncompleteReadback() =
        runBlocking {
            check(!store.verifyIndependent(day, records))
            fixture.pages = { request ->
                if (request.recordType == StepsRecord::class) {
                    ReadRecordsResponse(records.filterIsInstance<StepsRecord>(), null)
                } else {
                    ReadRecordsResponse(records.filterIsInstance<HeartRateRecord>(), null)
                }
            }
            check(!store.verifyIndependent(day, records))
            fixture.pages = { ReadRecordsResponse(emptyList<Record>(), "repeat") }
            check(!store.verifyIndependent(day, records))
            fixture.granted = emptySet()
            check(!store.verifyIndependent(day, records))
            check(fixture.inserts == 0)
        }

    private class StoreFixture {
        var available = true
        var granted = RING_HISTORY_PERMISSIONS
        var ids = listOf("one", "two")
        var readback = emptyList<Record>()
        var inserts = 0
        var pages: (ReadRecordsRequest<*>) -> ReadRecordsResponse<out Record> = {
            ReadRecordsResponse(emptyList<Record>(), null)
        }
        private val permissions =
            Proxy.newProxyInstance(
                PermissionController::class.java.classLoader,
                arrayOf(PermissionController::class.java),
            ) { _, method, _ ->
                check(method.name == "getGrantedPermissions")
                granted
            } as PermissionController
        val client =
            Proxy.newProxyInstance(
                HealthConnectClient::class.java.classLoader,
                arrayOf(HealthConnectClient::class.java),
            ) { _, method, args ->
                when (method.name) {
                    "getPermissionController" -> permissions
                    "readRecords" -> pages(requireNotNull(args)[0] as ReadRecordsRequest<*>)
                    "insertRecords" -> {
                        inserts++
                        InsertRecordsResponse(ids)
                    }
                    "readRecord" -> ReadRecordResponse(readback[ids.indexOf(requireNotNull(args)[1] as String)])
                    else -> error("Unexpected Health Connect operation: ${method.name}")
                }
            } as HealthConnectClient
    }
}
