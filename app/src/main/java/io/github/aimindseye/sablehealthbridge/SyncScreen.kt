package io.github.aimindseye.sablehealthbridge

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.util.Date

@Composable
internal fun SyncScreen(
    state: SyncUiState,
    actions: SyncActions,
) {
    var confirm by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            if (state.enabled) "Automatic sync on" else "Automatic sync off",
            style = MaterialTheme.typography.titleMedium,
        )
        Text(syncStatusLabel(state.notice ?: state.report.status), Modifier.testTag("sync-settings-status"))
        SyncInterval(state, actions.interval)
        Button(
            onClick = { if (state.enabled) actions.disable() else confirm = true },
            enabled = !state.busy,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("sync-toggle"),
        ) { Text(if (state.enabled) "Stop sync" else "Enable sync") }
    }
    if (confirm) {
        SyncConsentDialog(
            onConfirm = {
                confirm = false
                actions.enable()
            },
            onCancel = { confirm = false },
        )
    }
}

@Composable
internal fun SyncCounts(report: SyncReport) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        Text("Imported\n${report.imported}", style = MaterialTheme.typography.bodyMedium)
        Text("Verified\n${report.verified}", style = MaterialTheme.typography.bodyMedium)
        Text("Held\n${report.held}", style = MaterialTheme.typography.bodyMedium)
    }
    Text("Last run: ${syncRunTime(report)}", style = MaterialTheme.typography.labelSmall)
}

private fun syncRunTime(report: SyncReport): String =
    if (report.finishedAt > 0) DateFormat.getDateTimeInstance().format(Date(report.finishedAt)) else "Not yet"

@Composable
internal fun SyncHistoryPanel(history: List<SyncReport>) {
    if (history.isEmpty()) {
        Text("No automatic sync runs yet")
    } else {
        history.forEach { report ->
            Text(syncRunTime(report), style = MaterialTheme.typography.labelMedium)
            Text(
                "${syncStatusLabel(report.status)} · ${report.imported} imported · ${report.held} held",
                style = MaterialTheme.typography.bodySmall,
            )
            Text("${report.verified} verified · ${triggerLabel(report.trigger)}", style = MaterialTheme.typography.labelSmall)
            if (report.held > 0) {
                Text(heldExplanation(report), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

internal fun triggerLabel(trigger: SyncTrigger): String =
    when (trigger) {
        SyncTrigger.UNKNOWN -> "Origin unknown (legacy)"
        SyncTrigger.SCHEDULED -> "Scheduled"
        SyncTrigger.FOREGROUND -> "App opened"
        SyncTrigger.MANUAL -> "Sync now"
        SyncTrigger.ENABLE -> "Enabled sync"
    }

internal fun heldExplanation(report: SyncReport): String =
    if (report.sourceHeld != null && report.policyHeld != null) {
        "${report.sourceHeld} source deferred/conflicting · ${report.policyHeld} import safety held"
    } else {
        "Held reason not recorded; review sleep preview"
    }

@Composable
private fun SyncInterval(
    state: SyncUiState,
    choose: (Int) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        syncIntervals.forEach { minutes ->
            TextButton(
                onClick = { choose(minutes) },
                enabled = !state.enabled && !state.busy,
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text(if (state.minutes == minutes) "$minutes min ✓" else "$minutes min") }
        }
    }
}

@Composable
private fun SyncConsentDialog(
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Enable automatic imports?") },
        text = {
            Text(
                "Allow the Bridge to import new completed Google wearable sleep into Health Connect, " +
                    "including when closed. First 14 days, then 7 days. No automatic updates or deletions. " +
                    "Stop anytime; a write already submitted may finish.",
            )
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Allow automatic sync") } },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
    )
}

internal fun syncStatusLabel(status: SyncStatus): String =
    when (status) {
        SyncStatus.OFF -> "Not scheduled"
        SyncStatus.READY -> "Waiting for sync"
        SyncStatus.RUNNING -> "Sync in progress"
        SyncStatus.COMPLETE -> "Last run complete"
        SyncStatus.PAUSED -> "Paused · enable again"
        SyncStatus.AUTH_REQUIRED -> "Google authorization required"
        SyncStatus.ACCOUNT_CHANGED -> "Bound Google account changed · no import"
        SyncStatus.PERMISSION_REQUIRED -> "Sleep and background read access required"
        SyncStatus.UNAVAILABLE -> "Background Health Connect unavailable"
        SyncStatus.FAILED -> "Sync not confirmed · review"
        SyncStatus.WRITE_UNCERTAIN -> "Write not verified · manual review required"
    }
