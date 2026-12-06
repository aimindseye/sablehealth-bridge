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
import io.github.aimindseye.sablehealthbridge.core.RingReportedDevice
import io.github.aimindseye.sablehealthbridge.core.ringReportedDevice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import kotlin.reflect.KClass

private const val PAGE_LIMIT = 30
private const val PAGE_SIZE = 500
private const val BRIDGE_ORIGIN = "io.github.aimindseye.sablehealthbridge"
private const val AUDIT_TIMEOUT_MS = 30_000L

/** Counts only; never expose writer IDs or raw samples and never authorize an import. */
internal data class M8RingAudit(
    val expected: Int,
    val exactColmi: Int,
    val duplicateCandidates: Int,
    val overlapping: Int,
    val status: M8AuditStatus = M8AuditStatus.COMPLETE,
    val window: M8AuditWindow? = null,
)

/** Page counts survive a failed query; origin counts are only set on full success. */
internal data class M8AuditWindow(
    val stepsPages: Int = 0,
    val pulsePages: Int = 0,
    val bridgeRecords: Int? = null,
    val otherRecords: Int? = null,
    val unknownRecords: Int? = null,
    val bridgeExpectedRecords: Int? = null,
    val reportedColmi: Int? = null,
    val reportedOther: Int? = null,
    val reportedIncomplete: Int? = null,
)

private class M8AuditProgress {
    var window = M8AuditWindow()

    fun page(type: KClass<out Record>) {
        window =
            if (type == StepsRecord::class) {
                window.copy(stepsPages = window.stepsPages + 1)
            } else {
                window.copy(pulsePages = window.pulsePages + 1)
            }
    }

    fun origins(
        records: List<Record>,
        expected: List<Record>,
    ) {
        val bridge = records.count { it.metadata.dataOrigin.packageName == BRIDGE_ORIGIN }
        val unknown =
            records.count {
                val packageName = it.metadata.dataOrigin.packageName
                packageName.isBlank()
            }
        val devices =
            records
                .groupingBy { record ->
                    val device = record.metadata.device
                    ringReportedDevice(device?.manufacturer, device?.model, device?.type == Device.TYPE_RING)
                }
                .eachCount()
        window =
            window.copy(
                bridgeRecords = bridge,
                otherRecords = records.size - bridge - unknown,
                unknownRecords = unknown,
                bridgeExpectedRecords = countBridgeExpectedRecords(expected, records),
                reportedColmi = devices[RingReportedDevice.COLMI_R02] ?: 0,
                reportedOther = devices[RingReportedDevice.OTHER_MODEL] ?: 0,
                reportedIncomplete = devices[RingReportedDevice.INCOMPLETE] ?: 0,
            )
    }
}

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
): M8RingAudit {
    val progress = M8AuditProgress()
    val audit =
        withTimeoutOrNull(minOf(timeoutMs, AUDIT_TIMEOUT_MS)) {
            readM8RingAuditInternal(clientProvider, day, expected, progress)
        } ?: unavailableRingAudit(M8AuditStatus.TIMEOUT)
    val window =
        if (audit.status == M8AuditStatus.COMPLETE) {
            progress.window
        } else {
            M8AuditWindow(progress.window.stepsPages, progress.window.pulsePages)
        }
    return audit.copy(window = window)
}

private suspend fun readM8RingAuditInternal(
    clientProvider: () -> HealthConnectClient,
    day: RingDay,
    expected: List<Record>,
    progress: M8AuditProgress,
): M8RingAudit =
    try {
        val client = clientProvider()
        val permissions =
            setOf(
                HealthPermission.getReadPermission(StepsRecord::class),
                HealthPermission.getReadPermission(HeartRateRecord::class),
            )
        if (client.permissionController.getGrantedPermissions().containsAll(permissions)) {
            val steps = readAuditRecords(client, StepsRecord::class, day, progress) { it.startTime to it.endTime }
            val pulse = readAuditRecords(client, HeartRateRecord::class, day, progress) { it.startTime to it.endTime }
            if (client.permissionController.getGrantedPermissions().containsAll(permissions)) {
                val records: List<Record> = steps
                val actual = records + pulse
                val audit = compareM8RingAudit(expected, actual)
                progress.origins(actual, expected)
                audit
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
    progress: M8AuditProgress,
    interval: (T) -> Pair<Instant, Instant>,
): List<T> {
    // Comparison within the requested day only; never used for import overlap clearance.
    val range = TimeRangeFilter.between(day.start, day.end)
    val seen = mutableSetOf<String>()
    val found = mutableListOf<T>()
    var cursor: String? = null
    repeat(PAGE_LIMIT) {
        val page = client.readRecords(ReadRecordsRequest(type, range, pageSize = PAGE_SIZE, pageToken = cursor))
        progress.page(type)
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

/** A matching shape is insufficient: verify unique Bridge-origin client identity and metadata. */
private fun countBridgeExpectedRecords(
    expected: List<Record>,
    actual: List<Record>,
): Int {
    val owned = actual.filter { it.metadata.dataOrigin.packageName == BRIDGE_ORIGIN }
    val byId = owned.groupBy { it.metadata.clientRecordId }
    return expected.count { item ->
        val id = item.metadata.clientRecordId
        val candidate = byId[id]?.singleOrNull()
        !id.isNullOrBlank() && candidate != null && sameBridgeExpectedRecord(item, candidate)
    }
}

private fun sameBridgeExpectedRecord(
    expected: Record,
    actual: Record,
): Boolean =
    expected.metadata.clientRecordVersion == actual.metadata.clientRecordVersion &&
        expected.metadata.recordingMethod == actual.metadata.recordingMethod &&
        sameColmiRecord(expected, actual) &&
        sameAuditOffsets(expected, actual)

private fun sameAuditOffsets(
    expected: Record,
    actual: Record,
): Boolean =
    when {
        expected is StepsRecord && actual is StepsRecord ->
            expected.startZoneOffset == actual.startZoneOffset && expected.endZoneOffset == actual.endZoneOffset
        expected is HeartRateRecord && actual is HeartRateRecord ->
            expected.startZoneOffset == actual.startZoneOffset && expected.endZoneOffset == actual.endZoneOffset
        else -> false
    }
