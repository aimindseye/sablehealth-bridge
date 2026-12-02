package io.github.aimindseye.sablehealthbridge

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

private const val EXPANDED_CARD_PADDING_DP = 12

@Composable
internal fun BridgeDashboard(
    model: BridgePresentation,
    openSleep: () -> Unit,
) {
    val sync = model.sync
    val manual = model.manual
    val expanded = d1ExpandedSquare()
    val padding = if (expanded) EXPANDED_CARD_PADDING_DP.dp else 6.dp
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(padding), verticalArrangement = Arrangement.spacedBy(0.dp)) {
            Text(
                syncStatusLabel(sync.notice ?: sync.report.status),
                Modifier.testTag("sync-status"),
                style = if (expanded) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyLarge,
            )
            SyncCounts(sync.report)
            Text(
                previewConnectionLabel(manual, sync),
                style = MaterialTheme.typography.labelSmall,
            )
            Text(
                if (manual.permissions) "Health Connect sleep access checked" else "Sleep access not confirmed",
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Button(
            onClick = model.automatic.now,
            enabled = sync.enabled && !sync.busy,
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("sync-now"),
        ) { Text("Sync now") }
        Button(
            onClick = openSleep,
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("sync-manual"),
        ) { Text("Preview sleep") }
    }
    val preview = manual.preview
    if (preview != null) {
        Card(Modifier.fillMaxWidth().testTag("r13-dashboard-sleep")) {
            Column(Modifier.padding(if (expanded) padding else 4.dp)) {
                Text(
                    "Selected sleep preview · ${preview.session.asleepMinutes()}m known asleep",
                    style = MaterialTheme.typography.labelMedium,
                )
                Text(sessionRatioLabel(preview.session), style = MaterialTheme.typography.labelSmall)
                SleepStageRows(preview.session)
                Text(previewDecisionLabel(preview, manual.boundReadOnly), style = MaterialTheme.typography.labelSmall)
            }
        }
    } else {
        Text("Open Sleep to preview source records. No import is triggered by preview.")
    }
}

@Composable
internal fun BridgeSources(
    manual: ScreenState,
    actions: ScreenActions,
    sync: SyncUiState,
) {
    Text("Sources", style = MaterialTheme.typography.titleMedium)
    ConnectionCard(manual, actions.authorize, actions.permission, actions.forget)
    Text("Automatic: ${syncStatusLabel(sync.notice ?: sync.report.status)}")
    Text(previewConnectionLabel(manual, sync), style = MaterialTheme.typography.bodySmall)
    Text(manual.message, style = MaterialTheme.typography.bodySmall)
    Text(
        "Manual preview authorization is separate from automatic sync consent. " +
            "Clearing the preview session does not stop sync.",
        style = MaterialTheme.typography.bodySmall,
    )
    if (manual.diagnostics.isBlank()) {
        Text("Preview sleep to obtain a sanitized API report.")
    } else {
        SchemaDiagnostics(manual.diagnostics)
    }
    TextButton(
        onClick = actions.provenance,
        enabled = manual.connected && !manual.busy,
        modifier = Modifier.heightIn(min = 48.dp).testTag("m34a-provenance"),
    ) { Text("Inspect Google provenance") }
    TextButton(onClick = actions.devices, modifier = Modifier.heightIn(min = 48.dp).testTag("m34a-devices")) {
        Text("Devices · COLMI R02 probe")
    }
    TextButton(onClick = actions.ringHistory, modifier = Modifier.heightIn(min = 48.dp)) {
        Text("Registered ring · Native history")
    }
    if (manual.provenanceReport.isNotBlank()) GoogleProvenanceCards(manual.provenanceReport)
    TextButton(onClick = actions.about, modifier = Modifier.heightIn(min = 48.dp)) { Text("Privacy & about") }
}

internal fun previewDecisionLabel(
    preview: Preview,
    readOnly: Boolean,
): String =
    if (readOnly && preview.decision.canWrite) {
        "Connect manually to review a possible change"
    } else {
        actionLabel(preview.decision.action)
    }

internal fun previewConnectionLabel(
    manual: ScreenState,
    sync: SyncUiState,
): String =
    when {
        manual.connected -> "Manual preview authorized"
        manual.boundReadOnly -> "Read-only preview (automatic account)"
        sync.enabled -> "Preview can use existing automatic consent"
        else -> "Manual preview: connect when needed"
    }

@Composable
internal fun BridgeSettings(
    model: BridgePresentation,
    setup: () -> Unit,
) {
    Text("Settings", style = MaterialTheme.typography.titleMedium)
    SyncScreen(model.sync, model.automatic)
    Text("Appearance", style = MaterialTheme.typography.titleSmall)
    Row(Modifier.fillMaxWidth()) {
        BridgeAppearance.entries.forEach { value ->
            TextButton(
                onClick = { model.ui.chooseAppearance(value) },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("appearance-${value.name}"),
            ) { Text(if (model.ui.appearance == value) "${value.label} ✓" else value.label) }
        }
    }
    Text("Device profile", style = MaterialTheme.typography.titleSmall)
    BridgeDevice.entries.chunked(2).forEach { devices ->
        Row(Modifier.fillMaxWidth()) {
            devices.forEach { value ->
                TextButton(
                    onClick = { model.ui.chooseDevice(value) },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("device-${value.name}"),
                ) { Text(if (model.ui.device == value) "${value.label} ✓" else value.label) }
            }
        }
    }
    BackupAction("Backup & restore", action = backupLauncher())
    TextButton(onClick = setup, modifier = Modifier.heightIn(min = 48.dp).testTag("r12-setup")) {
        Text("Setup wizard")
    }
    TextButton(onClick = model.actions.about, modifier = Modifier.heightIn(min = 48.dp)) { Text("Privacy & about") }
    Text("DPAD / trackpad: select controls; Enter activates; Back returns to Dashboard.")
}
