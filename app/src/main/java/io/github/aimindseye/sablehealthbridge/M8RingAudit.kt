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
    val status: M8AuditStatus = M8AuditStatus.COMPLETE,
)

internal enum class M8AuditStatus {
    COMPLETE,
    READ_PERMISSION_MISSING,
    READ_PERMISSION_LOST,
    PAGE_OVERSIZED,
    PAGE_TOKEN_INVALID,
    PAGE_LIMIT_REACHED,
    TIMEOUT,
    ACCESS_DENIED,
    READ_FAILED,
    NATIVE_PREVIEW_INCOMPLETE,
    PREPARATION_FAILED,
}

private class M8AuditHaltException(
    val reason: M8AuditStatus,
) : Exception()

internal fun unavailableRingAudit(reason: M8AuditStatus): M8RingAudit = M8RingAudit(0, 0, 0, 0, reason)

internal suspend fun readM8RingAudit(
    clientProvider: () -> HealthConnectClient,
    day: RingDay,
    expected: List<Record>,
    timeoutMs: Long = AUDIT_TIMEOUT_MS,
): M8RingAudit =
    withTimeoutOrNull(minOf(timeoutMs, AUDIT_TIMEOUT_MS)) {
        readM8RingAuditInternal(clientProvider, day, expected)
    } ?: unavailableRingAudit(M8AuditStatus.TIMEOUT)

private suspend fun readM8RingAuditInternal(
    clientProvider: () -> HealthConnectClient,
    day: RingDay,
    expected: List<Record>,
): M8RingAudit =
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
                unavailableRingAudit(M8AuditStatus.READ_PERMISSION_LOST)
            }
        } else {
            unavailableRingAudit(M8AuditStatus.READ_PERMISSION_MISSING)
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (halt: M8AuditHaltException) {
        unavailableRingAudit(halt.reason)
    } catch (_: SecurityException) {
        unavailableRingAudit(M8AuditStatus.ACCESS_DENIED)
    } catch (_: Exception) {
        unavailableRingAudit(M8AuditStatus.READ_FAILED)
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
        validateAuditPageSize(page.records.size)
        found += page.records.filter { record -> interval(record).let { day.overlaps(it.first, it.second) } }
        val next = page.pageToken ?: return found
        if (next.isBlank() || !seen.add(next)) throw M8AuditHaltException(M8AuditStatus.PAGE_TOKEN_INVALID)
        cursor = next
    }
    throw M8AuditHaltException(M8AuditStatus.PAGE_LIMIT_REACHED)
}

private fun validateAuditPageSize(size: Int) {
    if (size > PAGE_SIZE) throw M8AuditHaltException(M8AuditStatus.PAGE_OVERSIZED)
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
