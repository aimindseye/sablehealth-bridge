package io.github.aimindseye.sablehealthbridge

import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import io.github.aimindseye.sablehealthbridge.core.RingDay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration
import java.time.Instant
import kotlin.reflect.KClass

private const val PAGE_LIMIT = 30
private const val PAGE_SIZE = 100
private const val LOOKBACK_DAYS = 7L
private const val AUDIT_TIMEOUT_MS = 30_000L

/** Counts only; never expose writer IDs or raw samples and never authorize an import. */
internal data class M8RingAudit(
    val expected: Int,
    val exactColmi: Int,
    val duplicateCandidates: Int,
    val overlapping: Int,
)

internal suspend fun readM8RingAudit(
    clientProvider: () -> HealthConnectClient,
    day: RingDay,
    expected: List<Record>,
): M8RingAudit? =
    withTimeoutOrNull(AUDIT_TIMEOUT_MS) {
        readM8RingAuditInternal(clientProvider, day, expected)
    }

private suspend fun readM8RingAuditInternal(
    clientProvider: () -> HealthConnectClient,
    day: RingDay,
    expected: List<Record>,
): M8RingAudit? =
    try {
        val client = clientProvider()
        val permissions =
            setOf(
                HealthPermission.getReadPermission(StepsRecord::class),
                HealthPermission.getReadPermission(HeartRateRecord::class),
            )
        if (client.permissionController.getGrantedPermissions().containsAll(permissions)) {
            val steps = readAuditRecords(client, StepsRecord::class, day) { it.startTime to it.endTime }
            val pulse = readAuditRecords(client, HeartRateRecord::class, day) { it.startTime to it.endTime }
            if (client.permissionController.getGrantedPermissions().containsAll(permissions)) {
                val records: List<Record> = steps
                compareM8RingAudit(expected, records + pulse)
            } else {
                null
            }
        } else {
            null
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

private suspend fun <T : Record> readAuditRecords(
    client: HealthConnectClient,
    type: KClass<T>,
    day: RingDay,
    interval: (T) -> Pair<Instant, Instant>,
): List<T> {
    val range = TimeRangeFilter.between(day.start.minus(Duration.ofDays(LOOKBACK_DAYS)), day.end)
    val seen = mutableSetOf<String>()
    val found = mutableListOf<T>()
    var cursor: String? = null
    repeat(PAGE_LIMIT) {
        val page = client.readRecords(ReadRecordsRequest(type, range, pageSize = PAGE_SIZE, pageToken = cursor))
        check(page.records.size <= PAGE_SIZE)
        found += page.records.filter { record -> interval(record).let { day.overlaps(it.first, it.second) } }
        val next = page.pageToken ?: return found
        check(next.isNotBlank() && seen.add(next))
        cursor = next
    }
    error("Incomplete audit")
}

internal fun compareM8RingAudit(
    expected: List<Record>,
    actual: List<Record>,
): M8RingAudit {
    val matches = expected.map { item -> actual.count { sameColmiRecord(item, it) } }
    return M8RingAudit(expected.size, matches.count { it == 1 }, matches.count { it > 1 }, actual.size)
}

private fun sameColmiRecord(
    expected: Record,
    actual: Record,
): Boolean {
    val device = actual.metadata.device
    return when {
        device == null || device.manufacturer != "COLMI" || device.model != "R02" || device.type != Device.TYPE_RING ->
            false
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
}
