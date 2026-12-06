package io.github.aimindseye.sablehealthbridge

import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import io.github.aimindseye.sablehealthbridge.core.R99Cutover
import io.github.aimindseye.sablehealthbridge.core.R99DeviceKind
import io.github.aimindseye.sablehealthbridge.core.R99Source
import io.github.aimindseye.sablehealthbridge.core.RingDay
import io.github.aimindseye.sablehealthbridge.core.r99Independent
import io.github.aimindseye.sablehealthbridge.core.r99OwnedMatches
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration
import java.time.Instant
import kotlin.reflect.KClass

private const val R99_ORIGIN = "io.github.aimindseye.sablehealthbridge"
private const val R99_PAGE_SIZE = 500
private const val R99_PAGE_LIMIT = 30
private const val R99_LOOKBACK = 7L
private const val R99_TIMEOUT = 30_000L

/** A complete fresh broad read both before submission and after per-ID readback. No foreign writes. */
internal class R99CutoverReview(
    private val client: () -> HealthConnectClient,
    private val cutover: R99Cutover,
) {
    suspend fun permits(
        day: RingDay,
        expected: List<Record>,
        after: Boolean,
        timeout: Long = R99_TIMEOUT,
    ): Boolean {
        if (!cutover.allows(day.start, day.zone) || expected.isEmpty()) return false
        return withTimeoutOrNull(minOf(timeout, R99_TIMEOUT)) {
            val hc = client()
            check(hc.permissionController.getGrantedPermissions().containsAll(RING_HISTORY_PERMISSIONS))
            val steps = read(hc, day, StepsRecord::class) { it.startTime to it.endTime }
            val pulse = read(hc, day, HeartRateRecord::class) { it.startTime to it.endTime }
            check(hc.permissionController.getGrantedPermissions().containsAll(RING_HISTORY_PERMISSIONS))
            val records: List<Record> = steps
            r99ReviewRecords(cutover, expected, records + pulse, after)
        } == true
    }

    private suspend fun <T : Record> read(
        hc: HealthConnectClient,
        day: RingDay,
        type: KClass<T>,
        interval: (T) -> Pair<Instant, Instant>,
    ): List<T> {
        val range =
            TimeRangeFilter.between(day.start.minus(Duration.ofDays(R99_LOOKBACK)), day.end.plus(Duration.ofDays(1)))
        val seen = mutableSetOf<String>()
        val found = mutableListOf<T>()
        var cursor: String? = null
        repeat(R99_PAGE_LIMIT) {
            val page = hc.readRecords(ReadRecordsRequest(type, range, pageSize = R99_PAGE_SIZE, pageToken = cursor))
            check(page.records.size <= R99_PAGE_SIZE)
            found += page.records.filter { record -> interval(record).let { day.overlaps(it.first, it.second) } }
            val next = page.pageToken ?: return found
            check(next.isNotBlank() && seen.add(next))
            cursor = next
        }
        error("Incomplete cutover review")
    }
}

internal fun r99ReviewRecords(
    cutover: R99Cutover,
    expected: List<Record>,
    actual: List<Record>,
    after: Boolean,
): Boolean {
    val (owned, foreign) = actual.partition { it.metadata.dataOrigin.packageName == R99_ORIGIN }
    val exact = countBridgeExpectedRecords(expected, owned)
    if (!r99OwnedMatches(expected.size, owned.size, exact, after)) return false
    return foreign.all { record ->
        r99Independent(cutover, r99Source(record.metadata)) && expected.none { r99SameShape(it, record) }
    }
}

internal fun r99Source(metadata: Metadata): R99Source {
    val device = metadata.device
    val kind =
        when (device?.type) {
            Device.TYPE_WATCH -> R99DeviceKind.WATCH
            Device.TYPE_FITNESS_BAND -> R99DeviceKind.BAND
            else -> R99DeviceKind.OTHER
        }
    return R99Source(
        metadata.dataOrigin.packageName,
        device?.manufacturer,
        device?.model,
        kind,
        metadata.recordingMethod == Metadata.RECORDING_METHOD_AUTOMATICALLY_RECORDED,
    )
}

/** A suspicious identical shape from another writer is held even if declared independent. */
internal fun r99SameShape(
    expected: Record,
    actual: Record,
): Boolean =
    when {
        expected is StepsRecord && actual is StepsRecord ->
            expected.startTime == actual.startTime &&
                expected.endTime == actual.endTime &&
                expected.count == actual.count
        expected is HeartRateRecord && actual is HeartRateRecord ->
            expected.startTime == actual.startTime &&
                expected.endTime == actual.endTime &&
                expected.samples.sortedBy { it.time } == actual.samples.sortedBy { it.time }
        else -> false
    }
