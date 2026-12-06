package io.github.aimindseye.sablehealthbridge

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import io.github.aimindseye.sablehealthbridge.core.R99Cutover
import io.github.aimindseye.sablehealthbridge.core.RingDay
import io.github.aimindseye.sablehealthbridge.core.RingDayPreview
import io.github.aimindseye.sablehealthbridge.core.canImportRingDay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Duration
import java.time.Instant
import kotlin.reflect.KClass

private const val STEP_SLOT_SECONDS = 900L
private const val PULSE_SLOT_SECONDS = 300L
private const val OVERLAP_LOOKBACK_DAYS = 7L
private const val OVERLAP_PAGE_LIMIT = 30
private const val OVERLAP_PAGE_SIZE = 500

internal val RING_HISTORY_PERMISSIONS =
    setOf(
        HealthPermission.getReadPermission(StepsRecord::class),
        HealthPermission.getWritePermission(StepsRecord::class),
        HealthPermission.getReadPermission(HeartRateRecord::class),
        HealthPermission.getWritePermission(HeartRateRecord::class),
    )

internal interface RingHistoryStore {
    suspend fun granted(): Boolean

    suspend fun overlaps(day: RingDay): Boolean

    suspend fun conflicts(
        day: RingDay,
        records: List<Record>,
    ): Boolean = overlaps(day)

    suspend fun insert(records: List<Record>)

    suspend fun verifyIndependent(
        day: RingDay,
        records: List<Record>,
    ): Boolean
}

private val ringImportLock = Mutex()

/** Explicit, insert-only. On uncertain write the UI instructs review; never retry automatically. */
internal data class RingImportApproval(
    val confirmed: Boolean,
    val now: Instant,
)

internal suspend fun importRingDay(
    store: RingHistoryStore,
    preview: RingDayPreview,
    registration: String,
    confirmed: Boolean,
    now: Instant,
): Int = importRingDay(store, preview, registration, RingImportApproval(confirmed, now))

internal suspend fun importRingDay(
    store: RingHistoryStore,
    preview: RingDayPreview,
    registration: String,
    approval: RingImportApproval,
    beforeInsert: suspend () -> Unit = {},
): Int =
    ringImportLock.withLock {
        check(store.granted())
        val records = ringRecords(preview, registration)
        check(canImportRingDay(preview, approval.now, store.conflicts(preview.day, records), approval.confirmed)) {
            "Existing records or unconfirmed day"
        }
        check(records.isNotEmpty() && store.granted())
        beforeInsert()
        store.insert(records)
        check(store.verifyIndependent(preview.day, records) && store.granted()) {
            "Independent readback not confirmed; do not retry"
        }
        records.size
    }

internal fun ringRecords(
    preview: RingDayPreview,
    registration: String,
): List<Record> {
    require(registration.matches(Regex("[0-9a-f-]{36}")))
    val day = preview.day
    val offset = day.zone.rules.getOffset(day.start)
    val prefix = "sbr.ring.$registration.${day.date}"
    return buildList {
        preview.steps.filter { it.steps > 0 }.forEach { slot ->
            val start = day.start.plusSeconds(slot.slot * STEP_SLOT_SECONDS)
            add(
                StepsRecord(
                    startTime = start,
                    startZoneOffset = offset,
                    endTime = start.plusSeconds(STEP_SLOT_SECONDS),
                    endZoneOffset = offset,
                    count = slot.steps.toLong(),
                    metadata = ringMetadata("$prefix.s${slot.slot}"),
                ),
            )
        }
        if (preview.pulse.isNotEmpty()) {
            val samples =
                preview.pulse.sortedBy { it.slot }.map {
                    HeartRateRecord.Sample(
                        time = day.start.plusSeconds(it.slot * PULSE_SLOT_SECONDS),
                        beatsPerMinute = it.bpm.toLong(),
                    )
                }
            add(
                HeartRateRecord(
                    startTime = day.start,
                    startZoneOffset = offset,
                    endTime = day.end,
                    endZoneOffset = offset,
                    samples = samples,
                    metadata = ringMetadata("$prefix.hr"),
                ),
            )
        }
    }
}

private fun ringMetadata(id: String): Metadata =
    Metadata.autoRecorded(
        device = Device(manufacturer = "COLMI", model = "R02", type = Device.TYPE_RING),
        clientRecordId = id,
        clientRecordVersion = 1,
    )

internal class AndroidRingHistoryStore(
    private val client: () -> HealthConnectClient,
    private val available: () -> Boolean,
    private val cutover: R99Cutover? = null,
) : RingHistoryStore {
    constructor(context: Context, cutover: R99Cutover? = null) : this(
        { HealthConnectClient.getOrCreate(context) },
        { HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE },
        cutover,
    )

    override suspend fun granted(): Boolean =
        available() && client().permissionController.getGrantedPermissions().containsAll(RING_HISTORY_PERMISSIONS)

    override suspend fun overlaps(day: RingDay): Boolean =
        existing(StepsRecord::class, day) { it.startTime to it.endTime } ||
            existing(HeartRateRecord::class, day) { it.startTime to it.endTime }

    override suspend fun conflicts(
        day: RingDay,
        records: List<Record>,
    ): Boolean =
        cutover?.let { !R99CutoverReview(client, it).permits(day, records, false) } ?: overlaps(day)

    private suspend fun <T : Record> existing(
        type: KClass<T>,
        day: RingDay,
        interval: (T) -> Pair<Instant, Instant>,
    ): Boolean {
        val range =
            TimeRangeFilter.between(
                day.start.minus(Duration.ofDays(OVERLAP_LOOKBACK_DAYS)),
                day.end.plus(Duration.ofDays(1)),
            )
        val seen = mutableSetOf<String>()
        var cursor: String? = null
        repeat(OVERLAP_PAGE_LIMIT) {
            val response =
                client().readRecords(
                    ReadRecordsRequest(type, range, pageSize = OVERLAP_PAGE_SIZE, pageToken = cursor),
                )
            check(response.records.size <= OVERLAP_PAGE_SIZE)
            if (response.records.any {
                    val (a, b) = interval(it)
                    day.overlaps(a, b)
                }
            ) {
                return true
            }
            val next = response.pageToken ?: return false
            check(next.isNotBlank() && seen.add(next))
            cursor = next
        }
        error("Incomplete Health Connect overlap review")
    }

    override suspend fun verifyIndependent(
        day: RingDay,
        records: List<Record>,
    ): Boolean {
        cutover?.let { return R99CutoverReview(client, it).permits(day, records, true) }
        val audit = readM8RingAudit(client, day, records)
        return ringMigrationAssessment(audit) == RingMigrationAssessment.EXACT_BRIDGE_RECORDS_PRESENT
    }

    override suspend fun insert(records: List<Record>) {
        val client = client()
        val ids = client.insertRecords(records).recordIdsList
        check(ids.size == records.size && ids.distinct().size == ids.size)
        records.zip(ids).forEach { (expected, id) ->
            val actual = client.readRecord(expected::class, id).record
            check(actual.metadata.clientRecordId == expected.metadata.clientRecordId)
            check(actual.metadata.device?.manufacturer == "COLMI" && actual.metadata.device?.model == "R02")
            check(actual.metadata.device?.type == Device.TYPE_RING)
            check(actual.metadata.recordingMethod == expected.metadata.recordingMethod)
            check(actual.metadata.clientRecordVersion == expected.metadata.clientRecordVersion)
            verifyRingRecordValues(expected, actual)
        }
    }
}

private fun verifyRingRecordValues(
    expected: Record,
    actual: Record,
) {
    when (expected) {
        is StepsRecord -> {
            check(actual is StepsRecord)
            check(actual.startTime == expected.startTime && actual.endTime == expected.endTime)
            check(actual.startZoneOffset == expected.startZoneOffset && actual.endZoneOffset == expected.endZoneOffset)
            check(actual.count == expected.count)
        }
        is HeartRateRecord -> {
            check(actual is HeartRateRecord)
            check(actual.startTime == expected.startTime && actual.endTime == expected.endTime)
            check(actual.startZoneOffset == expected.startZoneOffset && actual.endZoneOffset == expected.endZoneOffset)
            check(actual.samples == expected.samples)
        }
        else -> error("Unexpected ring record type")
    }
}
