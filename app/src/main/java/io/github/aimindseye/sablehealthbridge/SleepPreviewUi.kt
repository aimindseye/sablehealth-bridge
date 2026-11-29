package io.github.aimindseye.sablehealthbridge

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.github.aimindseye.sablehealthbridge.core.OverlayInfo
import io.github.aimindseye.sablehealthbridge.core.SleepSession
import io.github.aimindseye.sablehealthbridge.core.SourceSleepInfo
import io.github.aimindseye.sablehealthbridge.core.SourceStageSummary
import io.github.aimindseye.sablehealthbridge.core.StageType
import io.github.aimindseye.sablehealthbridge.core.validSession
import java.text.NumberFormat
import java.time.Duration
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private const val AWAKE_ARGB = 0xFFD38C9D
private const val LIGHT_ARGB = 0xFF54A9DB
private const val DEEP_ARGB = 0xFF7175D2
private const val REM_ARGB = 0xFFB19BD8
private const val OUT_OF_BED_ARGB = 0xFFDBA15B
private const val ASLEEP_ARGB = 0xFF548CB9
private const val UNKNOWN_ARGB = 0xFF8A8A8A
private val stagePalette =
    listOf(
        Color(AWAKE_ARGB),
        Color(LIGHT_ARGB),
        Color(DEEP_ARGB),
        Color(REM_ARGB),
        Color(OUT_OF_BED_ARGB),
        Color(ASLEEP_ARGB),
        Color(UNKNOWN_ARGB),
        Color(AWAKE_ARGB),
    )
private const val MINUTES_PER_HOUR = 60
private const val EXPANDED_SLEEP_PADDING_DP = 12
private const val EXPANDED_STAGE_BAR_DP = 24
private val uncertainSourceTypes = setOf("RESTLESS", "OTHER", "MISSING", "SLEEP_STAGE_TYPE_UNSPECIFIED")

@Composable
internal fun SleepCard(
    preview: Preview,
    readOnly: Boolean = false,
) {
    val sleep = preview.session
    val padding = if (d1ExpandedSquare()) EXPANDED_SLEEP_PADDING_DP.dp else 6.dp
    val format = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withZone(ZoneId.systemDefault())
    Card(Modifier.fillMaxWidth().testTag("sleep-preview")) {
        Column(Modifier.padding(padding), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(sessionLabel(sleep), style = MaterialTheme.typography.labelSmall)
            val hours = sleep.asleepMinutes() / MINUTES_PER_HOUR
            val minutes = sleep.asleepMinutes() % MINUTES_PER_HOUR
            val headline =
                if (sleep.stages.isEmpty()) {
                    "Session only · asleep unavailable"
                } else {
                    "${hours}h ${minutes}m known asleep"
                }
            Text(headline, style = MaterialTheme.typography.headlineSmall)
            Text(
                "${format.format(sleep.start)} – ${format.format(sleep.end)}",
                style = MaterialTheme.typography.bodySmall,
            )
            StageBar(sleep)
            SleepStageRows(sleep)
            Text(
                sessionRatioLabel(sleep),
                style = MaterialTheme.typography.labelSmall,
            )
            SleepDetailsDisclosure(sleep)
            Text(previewDecisionLabel(preview, readOnly), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
internal fun SleepStageRows(sleep: SleepSession) {
    val style = if (d1ExpandedSquare()) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall
    listOf(StageType.AWAKE, StageType.LIGHT, StageType.DEEP, StageType.REM).chunked(2).forEach { stages ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            stages.forEach { stage ->
                Text(
                    "${stage.name.lowercase().replaceFirstChar { it.uppercaseChar() }} · ${sleep.minutes(stage)}m",
                    modifier = Modifier.weight(1f),
                    style = style,
                )
            }
        }
    }
}

@Composable
private fun SleepDetailsDisclosure(sleep: SleepSession) {
    var expanded by remember(sleep.key) { mutableStateOf(false) }
    TextButton(
        onClick = { expanded = !expanded },
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("sleep-details"),
    ) { Text(if (expanded) "Hide source details" else "Source summary & overlays") }
    if (expanded) {
        SourceDetails(sleep)
        sleep.overlayInfo?.let { OverlayDetails(sleep, it) }
    }
}

internal fun sessionRatioLabel(sleep: SleepSession): String {
    val stages = sleep.stages
    val valid = validSession(sleep, sleep.end)
    val complete = stages.firstOrNull()?.start == sleep.start && stages.lastOrNull()?.end == sleep.end
    val contiguous = stages.zipWithNext().all { (a, b) -> a.end == b.start }
    val classified = stages.none { it.type == StageType.UNKNOWN }
    val fullCoverage = complete && contiguous
    if (!valid || !fullCoverage || !classified) {
        return "Session ratio: not available · incomplete stages"
    }
    val asleep =
        stages
            .filter { it.type in ratioAsleepTypes }
            .sumOf { Duration.between(it.start, it.end).toNanos() }
    val total = Duration.between(sleep.start, sleep.end).toNanos()
    val formatter = NumberFormat.getPercentInstance().apply { maximumFractionDigits = 1 }
    return "Session ratio: ${formatter.format(asleep.toDouble() / total)} · estimate"
}

private val ratioAsleepTypes = setOf(StageType.LIGHT, StageType.DEEP, StageType.REM, StageType.ASLEEP)

private fun sessionLabel(sleep: SleepSession): String {
    val source = sleep.sourceInfo
    return when {
        source?.nap == true -> "Nap · Google wearable"
        source?.mainSleep == true -> "Main sleep · Google wearable"
        else -> "Sleep session · Google wearable"
    }
}

@Composable
private fun SourceDetails(sleep: SleepSession) {
    val source = sleep.sourceInfo ?: return
    Text("Source: ${source.type} · ${source.stagesStatus}", style = MaterialTheme.typography.bodySmall)
    if (source.processed == null) {
        Text("Processing status unavailable", style = MaterialTheme.typography.bodySmall)
    }
    ExtraStageDetails(sleep, source)
    Text(
        "Recording: ${source.recordingMethod} · Device: ${source.formFactor}",
        style = MaterialTheme.typography.bodySmall,
    )
    val summary = source.summary
    if (summary != null && sleep.overlayInfo == null) {
        Text(
            "Google summary: ${summary.minutesAsleep ?: "—"}m asleep · ${summary.minutesAwake ?: "—"}m awake",
            style = MaterialTheme.typography.bodySmall,
        )
    }
    if (summary != null) {
        Text(
            "In period: ${summary.minutesInSleepPeriod ?: "—"}m · latency: ${summary.minutesToFallAsleep ?: "—"}m",
            style = MaterialTheme.typography.bodySmall,
        )
        Text("After wake: ${summary.minutesAfterWakeUp ?: "—"}m", style = MaterialTheme.typography.bodySmall)
        SourceStageSummaries(summary.stages)
    }
}

@Composable
private fun SourceStageSummaries(stages: List<SourceStageSummary>) {
    if (stages.isNotEmpty()) {
        Text("Google stage summary", style = MaterialTheme.typography.labelMedium)
        stages.forEach { stage ->
            Text(
                "${stage.type} · ${stage.minutes ?: "—"}m · ${stage.count ?: "—"} intervals",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun ExtraStageDetails(
    sleep: SleepSession,
    source: SourceSleepInfo,
) {
    val extra = listOf(StageType.ASLEEP, StageType.UNKNOWN)
    if (sleep.stages.any { it.type in extra }) {
        Text(
            "Unspecified asleep: ${sleep.minutes(StageType.ASLEEP)}m · Unknown: ${sleep.minutes(StageType.UNKNOWN)}m",
            style = MaterialTheme.typography.bodySmall,
        )
    }
    if (source.sourceStageTypes.any { it in uncertainSourceTypes }) {
        Text("Restless or unfamiliar stages mapped to unknown", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun OverlayDetails(
    sleep: SleepSession,
    info: OverlayInfo,
) {
    Text(
        "Awake overlays: ${info.shortAwakenings} · Out of bed: ${sleep.minutes(StageType.OUT_OF_BED)}m",
        style = MaterialTheme.typography.bodySmall,
    )
    Text(
        "Short awakenings: ${info.shortAwakeningMinutes}m · source layer, not subtracted",
        style = MaterialTheme.typography.bodySmall,
    )
    Text(
        "Primary stages: ${info.primaryAsleepMinutes}m asleep · Import: ${sleep.asleepMinutes()}m",
        style = MaterialTheme.typography.bodySmall,
    )
    if (info.unexpectedAwakeningTypes > 0) {
        Text(
            "Review: ${info.unexpectedAwakeningTypes} awakening type(s) inferred from Google collection",
            style = MaterialTheme.typography.bodySmall,
        )
    }
    val asleep = info.reportedAsleepMinutes
    val awake = info.reportedAwakeMinutes
    if (asleep != null || awake != null) {
        Text(
            "Google summary: ${asleep ?: "—"}m asleep · ${awake ?: "—"}m awake",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun StageBar(session: SleepSession) {
    val height = if (d1ExpandedSquare()) EXPANDED_STAGE_BAR_DP.dp else 12.dp
    Canvas(Modifier.fillMaxWidth().height(height).testTag("d1-stage-bar")) {
        val total = Duration.between(session.start, session.end).toNanos().toDouble()
        session.stages.forEach { stage ->
            val start = (Duration.between(session.start, stage.start).toNanos() / total * size.width).toFloat()
            val width = (Duration.between(stage.start, stage.end).toNanos() / total * size.width).toFloat()
            drawRect(stagePalette[stage.type.ordinal], Offset(start, 0f), Size(width, size.height))
        }
    }
}
