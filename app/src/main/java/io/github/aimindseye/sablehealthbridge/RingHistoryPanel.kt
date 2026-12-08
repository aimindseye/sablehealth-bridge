package io.github.aimindseye.sablehealthbridge

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

private const val MAX_HISTORY_DAYS = 7

@Composable
internal fun RingHistoryPanel(
    registered: Boolean,
    busy: Boolean,
    status: String,
    result: RingReadResult?,
    actions: RingHistoryActions,
) {
    var days by remember { mutableIntStateOf(1) }
    var local by remember { mutableStateOf(true) }
    var forgetting by remember { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text("COLMI R02 · Native history", style = MaterialTheme.typography.titleLarge)
        Text(status, style = MaterialTheme.typography.bodySmall)
        result?.readId?.let { Text("Read completion: $it", style = MaterialTheme.typography.bodySmall) }
        result?.let {
            Text("Repeat assessment: ${it.repeatAssessment.name}", style = MaterialTheme.typography.bodySmall)
        }
        Text(if (registered) "Registered ring" else "Find and register your ring in Devices first")
        Text(
            "Pause Gadgetbridge before reading. No ring settings are changed.",
            style = MaterialTheme.typography.bodySmall,
        )
        RingDaySelector(
            days,
            local,
            busy,
            onDayChanged = {
                days = it
                actions.onSelectionChanged()
            },
            onClockChanged = {
                local = it
                actions.onSelectionChanged()
            },
        )
        TextButton(onClick = actions.onGrant, enabled = registered && !busy) { Text("Grant steps and pulse access") }
        Button(onClick = { actions.onRead(days, local) }, enabled = registered && !busy) { Text("Read selected day") }
        result?.let { RingHistoryReview(it, days, busy, actions.onImport) }
        result?.let { M8ParityPanel(it, days) }
        actions.autoControls()
        TextButton(onClick = { forgetting = true }, enabled = registered && !busy) { Text("Forget registration") }
        TextButton(onClick = actions.onBack) { Text("Back") }
    }
    if (forgetting) {
        AlertDialog(
            onDismissRequest = { forgetting = false },
            title = { Text("Forget ring registration?") },
            text = { Text("Existing Health Connect records are not removed.") },
            confirmButton = {
                TextButton(onClick = {
                    forgetting = false
                    actions.onForget()
                }) { Text("Forget") }
            },
            dismissButton = { TextButton(onClick = { forgetting = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun RingDaySelector(
    days: Int,
    local: Boolean,
    busy: Boolean,
    onDayChanged: (Int) -> Unit,
    onClockChanged: (Boolean) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        TextButton(onClick = { onDayChanged(days - 1) }, enabled = !busy && days > 1) { Text("−") }
        Text("$days day(s) ago", modifier = Modifier.padding(top = 12.dp))
        TextButton(onClick = { onDayChanged(days + 1) }, enabled = !busy && days < MAX_HISTORY_DAYS) { Text("+") }
    }
    Row {
        Checkbox(
            checked = local,
            onCheckedChange = onClockChanged,
            enabled = !busy,
            modifier = Modifier.testTag("ring-clock-local"),
        )
        Text("Ring uses local time (unchecked: UTC)", modifier = Modifier.padding(top = 12.dp))
    }
}

@Composable
private fun RingHistoryReview(
    result: RingReadResult,
    daysAgo: Int,
    busy: Boolean,
    onImport: (Boolean) -> Unit,
) {
    var confirmed by remember(result) { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("${result.battery.percent}% battery · ${if (result.battery.charging) "Charging" else "Not charging"}")
            Text("Firmware: ${result.firmware}", style = MaterialTheme.typography.bodySmall)
            Text("Day: ${result.day.day.date} · ${result.day.day.zone.id}")
            if (result.stepsComplete) {
                Text("Steps: ${result.day.steps.sumOf { it.steps }} · ${result.day.steps.size} slots")
            } else {
                Text("Steps: Unverified")
            }
            Text("Heart rate: ${ringPulseSummary(result)}")
            val sleep = result.sleep?.filter { it.daysAgo == daysAgo }
            Text("Sleep: ${sleep?.size?.toString() ?: "Unverified"} selected-day records (preview only)")
            sleep?.forEach { day ->
                Text("${day.daysAgo}d ago · ${day.phases.sumOf { it.minutes }} stage minutes")
            }
            val oxygen = result.oxygen?.filter { it.daysAgo == daysAgo }
            Text("Oxygen: ${oxygen?.size?.toString() ?: "Unverified"} selected-day ranges (preview only)")
            oxygen?.takeIf { it.isNotEmpty() }?.let { hours ->
                Text("Selected day: ${hours.minOf { it.min }}–${hours.maxOf { it.max }}% stored range")
            }
            Text(
                "Compare the day, clock basis and measurements with Gadgetbridge before importing.",
                style = MaterialTheme.typography.bodySmall,
            )
            Row {
                Checkbox(
                    checked = confirmed,
                    onCheckedChange = { confirmed = it },
                    enabled = !busy,
                    modifier =
                        Modifier
                            .testTag("ring-import-confirmation")
                            .semantics { contentDescription = "Confirm native import reviewed" },
                )
                Text("I verified this day and paused other ring writers", modifier = Modifier.padding(top = 12.dp))
            }
            if (result.importAttempted) {
                Text("Native day already attempted; import disabled")
            }
            Button(
                onClick = { onImport(confirmed) },
                enabled =
                    confirmed &&
                        !busy &&
                        !result.importAttempted &&
                        result.stepsComplete &&
                        result.pulseComplete &&
                        result.day.count() > 0,
            ) { Text("Import closed day") }
        }
    }
}
