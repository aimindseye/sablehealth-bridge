package io.github.aimindseye.sablehealthbridge

import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import io.github.aimindseye.sablehealthbridge.core.RingDay
import io.github.aimindseye.sablehealthbridge.core.RingDayPreview
import io.github.aimindseye.sablehealthbridge.core.RingPulseSlot
import io.github.aimindseye.sablehealthbridge.core.RingStepSlot
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class M8RingAuditTest {
    private val day = RingDay(LocalDate.of(2026, 12, 4), ZoneOffset.UTC)
    private val expected =
        ringRecords(
            RingDayPreview(day, listOf(RingStepSlot(0, 100, 20)), listOf(RingPulseSlot(1, 72))),
            "00000000-0000-0000-0000-000000000001",
        )

    @Test
    fun comparisonStatusIsExplicit() {
        check(m8AuditLines(null) == listOf("Health Connect comparison: Unverified"))
        for (status in M8AuditStatus.entries.filter { it != M8AuditStatus.COMPLETE }) {
            val failed = m8AuditLines(unavailableRingAudit(status))
            check(failed == listOf("Health Connect comparison: Unverified", "Audit status: ${status.name}"))
        }
        val lines = m8AuditLines(M8RingAudit(2, 1, 1, 3))
        check(lines.contains("Audit status: COMPLETE"))
        check(lines.contains("Exact unique COLMI records: 1/2"))
        check(lines.contains("Duplicate candidates: 1"))
        check(lines.any { it.contains("not import approval") })
    }

    @Test
    fun boundedWindowAndOriginDiagnosticsAreExplicit() {
        val complete = M8RingAudit(2, 1, 1, 3, window = M8AuditWindow(2, 1, 1, 1, 1, 1))
        val lines = m8AuditLines(complete)
        check("Audit window: selected civil day; not overlap clearance" in lines)
        check("Audit pages: steps 2; pulse 1" in lines)
        check("Overlapping records (selected-day query): 3" in lines)
        check("Bridge-origin visible records: 1" in lines)
        check("Other-origin visible records: 1" in lines)
        check("Unknown-origin visible records: 1" in lines)
        check("Exact Bridge client-identity records: 1" in lines)
        val incomplete = unavailableRingAudit(M8AuditStatus.PAGE_LIMIT_REACHED).copy(window = M8AuditWindow(30, 0))
        val held = m8AuditLines(incomplete)
        check("Audit pages: steps 30; pulse 0" in held)
        check(held.none { it.contains("origin visible records") })
        check("Audit status: PAGE_LIMIT_REACHED" in held)
    }

    @Test
    fun matchesDoNotAuthorizeWritesOrHideDuplicates() {
        check(compareM8RingAudit(expected, emptyList()) == M8RingAudit(2, 0, 0, 0))
        check(compareM8RingAudit(expected, expected) == M8RingAudit(2, 2, 0, 2))
        check(compareM8RingAudit(expected, expected + expected.first()) == M8RingAudit(2, 1, 1, 3))
        val step = expected.first() as StepsRecord
        val changed =
            StepsRecord(
                startTime = step.startTime,
                startZoneOffset = step.startZoneOffset,
                endTime = step.endTime,
                endZoneOffset = step.endZoneOffset,
                count = 101,
                metadata = step.metadata,
            )
        val missing =
            StepsRecord(
                startTime = step.startTime,
                startZoneOffset = step.startZoneOffset,
                endTime = step.endTime,
                endZoneOffset = step.endZoneOffset,
                count = 100,
                metadata = Metadata.manualEntry("r7-synthetic-missing-device", 1, null),
            )
        check(compareM8RingAudit(expected, listOf(changed, missing)) == M8RingAudit(2, 0, 0, 2))
        val wrongDevice =
            StepsRecord(
                startTime = step.startTime,
                startZoneOffset = step.startZoneOffset,
                endTime = step.endTime,
                endZoneOffset = step.endZoneOffset,
                count = 100,
                metadata =
                    Metadata.autoRecorded(
                        device = Device(manufacturer = "Other", model = "R02", type = Device.TYPE_RING),
                    ),
            )
        check(compareM8RingAudit(expected, listOf(wrongDevice)) == M8RingAudit(2, 0, 0, 1))
        val pulse = expected.last() as HeartRateRecord
        val different =
            HeartRateRecord(
                startTime = pulse.startTime,
                startZoneOffset = pulse.startZoneOffset,
                endTime = pulse.endTime,
                endZoneOffset = pulse.endZoneOffset,
                samples = listOf(HeartRateRecord.Sample(day.start.plusSeconds(300), 73)),
                metadata = pulse.metadata,
            )
        check(compareM8RingAudit(expected, listOf(different)) == M8RingAudit(2, 0, 0, 1))
    }
}
