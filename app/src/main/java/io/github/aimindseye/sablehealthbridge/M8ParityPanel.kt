package io.github.aimindseye.sablehealthbridge

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import io.github.aimindseye.sablehealthbridge.core.assessRingOxygen
import io.github.aimindseye.sablehealthbridge.core.assessRingSleep
import io.github.aimindseye.sablehealthbridge.core.ringSleepCandidate
import io.github.aimindseye.sablehealthbridge.core.ringSleepTimeline

private const val HRV_BUCKETS_PER_LINE = 8

/** Raw protocol evidence only, never forwarded as Health Connect samples. */
@Composable
internal fun M8ParityPanel(
    result: RingReadResult,
    daysAgo: Int,
) {
    var expanded by remember(result, daysAgo) { mutableStateOf(false) }
    TextButton(onClick = { expanded = !expanded }) {
        Text(if (expanded) "Hide parity details" else "Show parity details")
    }
    if (expanded) {
        m8ParityLines(result, daysAgo).forEach { Text(it) }
    }
}

internal fun m8ParityLines(
    result: RingReadResult,
    daysAgo: Int,
): List<String> =
    buildList {
        add("Read-only protocol evidence; not imported measurements")
        addAll(m8ParitySettings(result.parity))
        add("Sleep structure: ${assessRingSleep(result.sleep, daysAgo).name}")
        add("Oxygen structure: ${assessRingOxygen(result.oxygen, daysAgo).name}")
        val candidate = ringSleepCandidate(result.sleep, daysAgo, result.day.day)
        if (candidate != null) {
            add("Candidate asleep: ${candidate.asleepMinutes} min; awake: ${candidate.awakeMinutes} min")
            add("Candidate civil start: ${candidate.start}")
            add("Candidate civil end: ${candidate.end}")
        } else {
            add("Candidate sleep timing: Unverified")
        }
        add("Sleep date anchor unverified; preview only")
        add("Overnight interpretation assumes selected day is the end date")
        addAll(m8AuditLines(result.audit))
        add("Migration assessment: ${ringMigrationAssessment(result.audit).name}")
        add("Selected-day assessment only; broader import guard remains mandatory")
        val timeline = ringSleepTimeline(result.sleep, daysAgo, result.day.day)
        add("Sleep stage timeline: ${if (timeline == null) "Unverified" else "Civil candidate (date unverified)"}")
        timeline.orEmpty().forEach { stage ->
            add("Candidate stage ${stage.type}: ${stage.start} to ${stage.end}")
        }
        val sleep = result.sleep?.filter { it.daysAgo == daysAgo }
        add("Sleep wire offsets (minutes relative to reported midnight):")
        if (sleep.isNullOrEmpty()) add(if (sleep == null) "Unverified" else "No selected-day record")
        sleep.orEmpty().forEach { night ->
            add("Start ${night.startMinute}; end ${night.endMinute}")
            add(night.phases.joinToString(" · ") { "${it.type}:${it.minutes}m" })
        }
        val oxygen = result.oxygen?.filter { it.daysAgo == daysAgo }
        add("Oxygen hourly minimum–maximum ranges:")
        if (oxygen.isNullOrEmpty()) add(if (oxygen == null) "Unverified" else "No selected-day ranges")
        oxygen.orEmpty().sortedBy { it.hour }.forEach { add("Hour ${it.hour}: ${it.min}–${it.max}%") }
    }

private fun m8ParitySettings(parity: M8ParityRead?): List<String> =
    buildList {
        val settings = parity?.settings
        add(
            if (settings == null) {
                "HR logging settings: Unverified"
            } else {
                "HR logging: ${if (settings.enabled) "On" else "Off"}; interval ${settings.minutes} min"
            },
        )
        val hrv = parity?.hrv
        add("HRV proxy: no verified date or RMSSD units")
        if (hrv == null) {
            add("Unverified")
        } else {
            add("Cadence: ${hrv.cadence?.toString() ?: "Unavailable"}; ${hrv.buckets.size} buckets")
            hrv.buckets.chunked(HRV_BUCKETS_PER_LINE).forEach { page ->
                add(page.joinToString(" · ") { "${it.slot}:${it.proxy}" })
            }
        }
    }

internal fun m8AuditLines(audit: M8RingAudit?): List<String> =
    if (audit == null) {
        listOf("Health Connect comparison: Unverified")
    } else if (audit.status != M8AuditStatus.COMPLETE) {
        listOf(
            "Health Connect comparison: Unverified",
            "Audit status: ${audit.status.name}",
        ) + m8AuditWindowLines(audit.window)
    } else {
        listOf(
            "Health Connect comparison: bounded read-only record review",
            "Audit status: COMPLETE",
            "Exact unique COLMI records: ${audit.exactColmi}/${audit.expected}",
            "Duplicate candidates: ${audit.duplicateCandidates}",
            "Overlapping records (selected-day query): ${audit.overlapping}",
            "Record shape comparison only; not import approval or proof of writer identity",
        ) + m8AuditWindowLines(audit.window)
    }

private fun m8AuditWindowLines(window: M8AuditWindow?): List<String> =
    buildList {
        if (window != null) {
            add("Audit window: selected civil day; not overlap clearance")
            add("Audit pages: steps ${window.stepsPages}; pulse ${window.pulsePages}")
            window.bridgeRecords?.let { add("Bridge-origin visible records: $it") }
            window.otherRecords?.let { add("Other-origin visible records: $it") }
            window.unknownRecords?.let { add("Unknown-origin visible records: $it") }
            window.bridgeExpectedRecords?.let { add("Exact Bridge client-identity records: $it") }
            window.reportedColmi?.let { add("Reported COLMI R02 ring records: $it") }
            window.reportedOther?.let { add("Other reported make/model records: $it") }
            window.reportedIncomplete?.let { add("Incomplete device attribution records: $it") }
            if (window.reportedColmi != null) {
                add("Device metadata is not verified wearable identity or write clearance")
            }
        }
    }
