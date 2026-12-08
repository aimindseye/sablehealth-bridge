package io.github.aimindseye.sablehealthbridge

import android.annotation.SuppressLint
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.metadata.DataOrigin
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.response.ReadRecordsResponse
import io.github.aimindseye.sablehealthbridge.core.R99Cutover
import io.github.aimindseye.sablehealthbridge.core.R99DeviceKind
import io.github.aimindseye.sablehealthbridge.core.RingDay
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@SuppressLint("RestrictedApi") // Synthetic read response construction, as in RingHealthStoreTest.
class R99CutoverAppTest {
    private val day = RingDay(LocalDate.of(2020, 1, 2), ZoneOffset.UTC)
    private val cutover = R99Cutover(day.start, day.zone.id, true, true)
    private val ring = Device(manufacturer = "COLMI", model = "R02", type = Device.TYPE_RING)
    private val watch = Device(manufacturer = "Samsung", model = "Galaxy Watch7", type = Device.TYPE_WATCH)
    private val band = Device(manufacturer = "Fitbit", model = "Fitbit Air", type = Device.TYPE_FITNESS_BAND)
    private val expected = step("", ring, 100, "synthetic.ring.step")
    private val owned = step("io.github.aimindseye.sablehealthbridge", ring, 100, "synthetic.ring.step")
    private val independent = step("com.sec.android.app.shealth", watch, 150, "synthetic.watch.step")

    @Test
    fun coexistenceRequiresExactOwnedReadbackAndRejectsAmbiguousForeign() {
        val rows = listOf<Record>(expected)
        check(r99ReviewRecords(cutover, rows, emptyList(), false))
        check(r99ReviewRecords(cutover, rows, listOf(independent), false))
        check(r99ReviewRecords(cutover, rows, listOf(independent, owned), true))
        check(!r99ReviewRecords(cutover, rows, listOf(independent, owned), false))
        check(!r99ReviewRecords(cutover, rows, listOf(independent), true))
        check(!r99ReviewRecords(cutover, rows, listOf(owned, owned), true))
        check(!r99ReviewRecords(cutover, rows, listOf(owned, expected), true))
        check(!r99ReviewRecords(cutover.copy(samsung = false), rows, listOf(independent), false))
        check(!r99ReviewRecords(cutover, rows, listOf(step("com.sec.android.app.shealth", watch, 100, "copy")), false))
        check(!r99ReviewRecords(cutover, rows, listOf(step("com.google.fitbit", ring, 150, "roundtrip")), false))
        check(r99ReviewRecords(cutover, rows, listOf(step("com.google.fitbit", band, 150, "band")), false))
    }

    @Test
    fun shapesAndMetadataRemainStrict() {
        val sample = HeartRateRecord.Sample(day.start.plusSeconds(300), 72)
        val pulse =
            HeartRateRecord(day.start, ZoneOffset.UTC, day.end, ZoneOffset.UTC, listOf(sample), expected.metadata)
        val changed =
            HeartRateRecord(
                day.start,
                ZoneOffset.UTC,
                day.end,
                ZoneOffset.UTC,
                listOf(sample.copyFixture()),
                expected.metadata,
            )
        check(r99SameShape(expected, owned))
        check(!r99SameShape(expected, independent))
        check(!r99SameShape(expected, pulse))
        check(r99SameShape(pulse, pulse))
        check(!r99SameShape(pulse, changed))
        check(r99Source(independent.metadata).kind == R99DeviceKind.WATCH)
        check(r99Source(step("com.google.fitbit", band, 1, "fixture").metadata).kind == R99DeviceKind.BAND)
        check(r99Source(expected.metadata).kind == R99DeviceKind.OTHER)
        check(!r99Source(Metadata.manualEntry()).deviceRecorded)
    }

    @Test
    fun broadReviewChecksFreshPagesPermissionsAndCutover() =
        runBlocking {
            val fixture = ReadFixture()
            val store = AndroidRingHistoryStore({ fixture.client }, { true }, cutover)
            val review = R99CutoverReview({ fixture.client }, cutover)
            val rows = listOf<Record>(expected)
            fixture.pages = { request ->
                if (request.recordType == StepsRecord::class) {
                    if (request.pageToken == null) {
                        ReadRecordsResponse(emptyList<Record>(), "next")
                    } else {
                        ReadRecordsResponse(listOf(independent), null)
                    }
                } else {
                    ReadRecordsResponse(emptyList<Record>(), null)
                }
            }
            check(!store.conflicts(day, rows))
            check(fixture.requests == 3)
            check(!review.permits(RingDay(day.date.minusDays(1), day.zone), rows, false))
            check(!review.permits(day, emptyList(), false))
            check(!review.permits(day, rows, false, timeout = 0))
            fixture.pages = { request ->
                if (request.recordType == StepsRecord::class) {
                    ReadRecordsResponse(listOf(owned, independent), null)
                } else {
                    ReadRecordsResponse(emptyList<Record>(), null)
                }
            }
            check(store.verifyIndependent(day, rows))
            check(store.conflicts(day, rows))
            fixture.pages = { ReadRecordsResponse(emptyList<Record>(), "repeat") }
            check(runCatching { store.conflicts(day, rows) }.isFailure)
            fixture.pages = { ReadRecordsResponse(List(501) { expected }, null) }
            check(runCatching { store.conflicts(day, rows) }.isFailure)
            var index = 0
            fixture.pages = { ReadRecordsResponse(emptyList<Record>(), (++index).toString()) }
            check(runCatching { store.conflicts(day, rows) }.isFailure && index == 30)
            fixture.grants = emptySet()
            check(runCatching { store.conflicts(day, rows) }.isFailure)
            fixture.grants = RING_HISTORY_PERMISSIONS
            fixture.pages = {
                fixture.grants = emptySet()
                ReadRecordsResponse(emptyList<Record>(), null)
            }
            check(runCatching { store.conflicts(day, rows) }.isFailure)
        }

    @Test
    fun cutoverIsPersistedOnlyWithConsentAndReenableStartsFresh() {
        val context = RuntimeEnvironment.getApplication()
        val state = M8RingState(context)
        val ringRegistration = RegisteredRing("02:00:00:00:00:01", "00000000-0000-0000-0000-000000000001")
        val wrongZone = cutover.copy(zone = "Etc/UTC")
        check(runCatching { state.enable(ringRegistration, ZoneOffset.UTC, false, wrongZone) }.isFailure)
        val consent = state.enable(ringRegistration, ZoneOffset.UTC, false, cutover)
        check(M8RingState(context).current() == consent)
        state.stop()
        check(M8RingState(context).current() == null)
        check(state.enable(ringRegistration, ZoneOffset.UTC, false).cutover == null)
        state.stop()
    }

    private fun HeartRateRecord.Sample.copyFixture() = HeartRateRecord.Sample(time, beatsPerMinute + 1)

    // The SDK's internal constructor is public on the JVM; test-only synthetic origins. No production reflection.
    private fun step(
        origin: String,
        device: Device,
        count: Long,
        id: String,
    ): StepsRecord {
        val metadata =
            Metadata::class.java
                .getConstructor(
                    Int::class.java,
                    String::class.java,
                    DataOrigin::class.java,
                    Instant::class.java,
                    String::class.java,
                    Long::class.java,
                    Device::class.java,
                ).newInstance(
                    Metadata.RECORDING_METHOD_AUTOMATICALLY_RECORDED,
                    UUID.nameUUIDFromBytes("$origin:$id".toByteArray()).toString(),
                    DataOrigin(origin),
                    Instant.EPOCH,
                    id,
                    1L,
                    device,
                )
        return StepsRecord(day.start, ZoneOffset.UTC, day.start.plusSeconds(900), ZoneOffset.UTC, count, metadata)
    }

    private class ReadFixture {
        var grants = RING_HISTORY_PERMISSIONS
        var requests = 0
        var pages: (ReadRecordsRequest<*>) -> ReadRecordsResponse<out Record> = {
            ReadRecordsResponse(emptyList<Record>(), null)
        }
        private val permissions =
            Proxy.newProxyInstance(
                PermissionController::class.java.classLoader,
                arrayOf(PermissionController::class.java),
            ) { _, method, _ ->
                check(method.name == "getGrantedPermissions")
                grants
            } as PermissionController
        val client =
            Proxy.newProxyInstance(
                HealthConnectClient::class.java.classLoader,
                arrayOf(HealthConnectClient::class.java),
            ) { _, method, args ->
                when (method.name) {
                    "getPermissionController" -> permissions
                    "readRecords" -> {
                        requests++
                        pages(requireNotNull(args)[0] as ReadRecordsRequest<*>)
                    }
                    else -> error("Unexpected operation: ${method.name}")
                }
            } as HealthConnectClient
    }
}
