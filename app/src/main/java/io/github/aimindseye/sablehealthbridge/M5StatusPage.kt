package io.github.aimindseye.sablehealthbridge

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId

private const val STATUS_REFRESH_MS = 2000L

@Composable
internal fun M5StatusPage(
    model: BridgePresentation,
    openCloud: () -> Unit,
) {
    val context = LocalContext.current
    val cloud = remember(context) { M4State(context) }
    var status by remember(cloud) { mutableStateOf(m5ReadStatus(cloud)) }
    LaunchedEffect(cloud) {
        while (true) {
            status = m5ReadStatus(cloud)
            delay(STATUS_REFRESH_MS)
        }
    }
    var requestMessage by remember { mutableStateOf("") }
    val cloudReady = status.consent != null && !status.measurements
    val sleepReady = model.sync.enabled && !model.sync.busy
    M5Status(model, status)
    M5Action("Google Health setup", action = openCloud)
    M5Action("Sync now", enabled = cloudReady || sleepReady) {
        requestMessage =
            m5RequestSync(
                requestCloud = {
                    val current = cloud.current()
                    if (current != null && !current.oxygen && !current.energy) {
                        m4Schedule(context, current, true)
                    }
                },
                requestSleep = { if (sleepReady) model.automatic.now() },
            )
    }
    if (requestMessage.isNotBlank()) {
        Text(requestMessage, style = MaterialTheme.typography.labelSmall)
    }
}

internal fun m5RequestSync(
    requestCloud: () -> Unit,
    requestSleep: () -> Unit,
): String =
    if (runCatching {
            requestCloud()
            requestSleep()
        }.isSuccess
    ) {
        "Sync requested. Check completed status."
    } else {
        "Sync request failed or incomplete."
    }

private data class M5BridgeStatus(
    val consent: M4Consent?,
    val report: M4Report,
    val lastSuccess: Long,
) {
    val measurements: Boolean get() = consent?.let { it.oxygen || it.energy } == true
}

private fun m5ReadStatus(cloud: M4State): M5BridgeStatus {
    return M5BridgeStatus(cloud.current(), cloud.report(), cloud.lastSuccess())
}

@Composable
private fun M5Status(
    model: BridgePresentation,
    status: M5BridgeStatus,
) {
    Text("Synchronization", style = MaterialTheme.typography.titleMedium)
    Text(
        when {
            status.measurements -> "Google cloud measurement mode paused"
            status.consent == null -> "Google cloud sync off"
            else -> "Google cloud summary sync enabled"
        },
    )
    Text("Google cloud: ${status.report.status.name}", style = MaterialTheme.typography.bodySmall)
    if (status.measurements) {
        Text("Previous measurement consent is paused. Stop new cloud sync, then enable summaries only.")
    }
    val last = status.lastSuccess
    val lastLabel =
        if (last > 0L) {
            "Last cloud success: ${Instant.ofEpochMilli(last).atZone(ZoneId.systemDefault()).toLocalDateTime()}"
        } else {
            "Cloud sync not yet completed"
        }
    Text(lastLabel)
    Text("Sleep: ${syncStatusLabel(model.sync.notice ?: model.sync.report.status)}")
    Text(if (model.manual.permissions) "Health Connect sleep access checked" else "Sleep access not confirmed")
    Text("View your health data in Sable Health.", style = MaterialTheme.typography.labelSmall)
}
