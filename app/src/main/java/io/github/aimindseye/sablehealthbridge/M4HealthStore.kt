package io.github.aimindseye.sablehealthbridge

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.OxygenSaturationRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Percentage
import io.github.aimindseye.sablehealthbridge.core.M4Entry
import io.github.aimindseye.sablehealthbridge.core.M4ImportPorts
import io.github.aimindseye.sablehealthbridge.core.M4Local
import io.github.aimindseye.sablehealthbridge.core.M4Metric
import io.github.aimindseye.sablehealthbridge.core.M4Observation
import io.github.aimindseye.sablehealthbridge.core.key
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

internal val m4OxygenPermissions =
    setOf(
        HealthPermission.getReadPermission(OxygenSaturationRecord::class),
        HealthPermission.getWritePermission(OxygenSaturationRecord::class),
        "android.permission.health.READ_HEALTH_DATA_IN_BACKGROUND",
    )
internal val m4EnergyPermissions =
    setOf(
        HealthPermission.getReadPermission(ActiveCaloriesBurnedRecord::class),
        HealthPermission.getWritePermission(ActiveCaloriesBurnedRecord::class),
        "android.permission.health.READ_HEALTH_DATA_IN_BACKGROUND",
    )
private const val M4_LOCAL_PAGES = 128
private const val M4_LOCAL_PAGE_SIZE = 500
private const val M4_LOCAL_LIMIT = 50000
private const val M4_LOCAL_CURSOR_LIMIT = 8192

internal class M4HealthStore(
    private val context: Context,
    private val state: M4State,
    private val consent: M4Consent,
    private val metric: M4Metric,
    private val checkAccount: suspend () -> Unit,
) : M4ImportPorts {
    private val client by lazy { HealthConnectClient.getOrCreate(context) }

    override suspend fun guard() {
        currentCoroutineContext().ensureActive()
        check(state.isCurrent(consent))
        check(if (metric == M4Metric.OXYGEN) consent.oxygen else consent.energy)
        checkAccount()
        val required = if (metric == M4Metric.OXYGEN) m4OxygenPermissions else m4EnergyPermissions
        if (!client.permissionController.getGrantedPermissions().containsAll(required)) throw SecurityException("M4 permission required")
        check(state.isCurrent(consent))
    }

    override suspend fun read(points: List<M4Observation>): List<M4Local> {
        require(points.isNotEmpty() && points.all { it.metric == metric })
        // Include intervals starting before this chunk; longer unsupported intervals hold the batch.
        val lo = points.minOf { it.start }.minus(Duration.ofDays(1))
        val hi = points.maxOf { it.end }.plusSeconds(1)
        return if (metric == M4Metric.OXYGEN) oxygen(lo, hi) else energy(lo, hi)
    }

    private suspend fun oxygen(
        lo: Instant,
        hi: Instant,
    ): List<M4Local> =
        readAll { token ->
            val response =
                client.readRecords(
                    ReadRecordsRequest(
                        OxygenSaturationRecord::class,
                        TimeRangeFilter.between(lo, hi),
                        pageSize = M4_LOCAL_PAGE_SIZE,
                        pageToken = token,
                    ),
                )
            response.records.map { r ->
                val offset = r.zoneOffset ?: ZoneOffset.UTC
                M4Local(
                    M4Observation(metric, r.time, r.time, offset, offset, r.percentage.value),
                    ownKey(r.metadata),
                    r.zoneOffset != null,
                )
            } to response.pageToken
        }

    private suspend fun energy(
        lo: Instant,
        hi: Instant,
    ): List<M4Local> =
        readAll { token ->
            val response =
                client.readRecords(
                    ReadRecordsRequest(
                        ActiveCaloriesBurnedRecord::class,
                        TimeRangeFilter.between(lo, hi),
                        pageSize = M4_LOCAL_PAGE_SIZE,
                        pageToken = token,
                    ),
                )
            response.records.map { r ->
                M4Local(
                    M4Observation(
                        metric,
                        r.startTime,
                        r.endTime,
                        r.startZoneOffset ?: ZoneOffset.UTC,
                        r.endZoneOffset ?: ZoneOffset.UTC,
                        r.energy.inKilocalories,
                    ),
                    ownKey(r.metadata),
                    r.startZoneOffset != null && r.endZoneOffset != null,
                )
            } to response.pageToken
        }

    private suspend fun readAll(fetch: suspend (String?) -> Pair<List<M4Local>, String?>): List<M4Local> {
        val found = mutableListOf<M4Local>()
        val seen = mutableSetOf<String>()
        var token: String? = null
        repeat(M4_LOCAL_PAGES) {
            currentCoroutineContext().ensureActive()
            check(state.isCurrent(consent))
            val (rows, next) = fetch(token)
            check(rows.size <= M4_LOCAL_LIMIT - found.size)
            found.addAll(rows)
            if (next == null) return found
            check(next.isNotBlank() && next.length <= M4_LOCAL_CURSOR_LIMIT && seen.add(next))
            token = next
        }
        error("Incomplete local inventory")
    }

    private fun ownKey(metadata: Metadata): String? =
        if (metadata.dataOrigin.packageName == context.packageName) metadata.clientRecordId ?: "unknown-own-record" else null

    override fun journal(key: String): M4Entry? = state.journalStore.journal(key)

    override fun reserve(entries: List<M4Entry>) = state.journalStore.record(consent, entries)

    override fun confirm(entries: List<M4Entry>) = state.journalStore.record(consent, entries)

    override suspend fun insert(points: List<M4Observation>) {
        guard()
        val records: List<Record> = points.map { m4HealthRecord(it, consent.binding) }
        currentCoroutineContext().ensureActive()
        check(state.isCurrent(consent))
        client.insertRecords(records)
    }
}

internal fun m4HealthRecord(
    point: M4Observation,
    binding: String,
): Record {
    val metadata =
        Metadata.autoRecorded(
            device = Device(manufacturer = "Fitbit", model = "Fitbit Air", type = Device.TYPE_FITNESS_BAND),
            clientRecordId = point.key(binding),
            clientRecordVersion = 1L,
        )
    return when (point.metric) {
        M4Metric.OXYGEN ->
            OxygenSaturationRecord(
                time = point.start,
                zoneOffset = point.startOffset,
                metadata = metadata,
                percentage = Percentage(point.value),
            )
        M4Metric.ENERGY ->
            ActiveCaloriesBurnedRecord(
                startTime = point.start,
                startZoneOffset = point.startOffset,
                endTime = point.end,
                endZoneOffset = point.endOffset,
                metadata = metadata,
                energy = Energy.kilocalories(point.value),
            )
    }
}

/** Before any energy write, live decoded intervals must survive the native unit/offset conversion. */
internal fun m4EnergyRoundTrip(
    points: List<M4Observation>,
    binding: String,
): Boolean =
    points.isNotEmpty() &&
        points.all { point ->
            if (point.metric != M4Metric.ENERGY) {
                false
            } else {
                val record = m4HealthRecord(point, binding) as ActiveCaloriesBurnedRecord
                record.startTime == point.start &&
                    record.endTime == point.end &&
                    record.startZoneOffset == point.startOffset &&
                    record.endZoneOffset == point.endOffset &&
                    record.energy.inKilocalories == point.value &&
                    record.metadata.clientRecordId == point.key(binding)
            }
        }
