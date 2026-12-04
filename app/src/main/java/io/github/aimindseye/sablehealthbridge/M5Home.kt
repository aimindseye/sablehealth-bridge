package io.github.aimindseye.sablehealthbridge

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId

private const val STATUS_REFRESH_MS = 2000L

private enum class M5Page {
    STATUS,
    DEVICES,
    SETTINGS,
}

/** Daily controls only. The original screens remain available as advanced tools. */
@Composable
internal fun M5Home(model: BridgePresentation) {
    var page by rememberSaveable { mutableStateOf(M5Page.STATUS) }
    var advanced by rememberSaveable { mutableStateOf(false) }
    val returnToStatus = {
        advanced = false
        page = M5Page.STATUS
    }
    BackHandler(enabled = advanced || page != M5Page.STATUS, onBack = returnToStatus)
    if (advanced) {
        M5Advanced(model, returnToStatus)
    } else {
        M5CompactHome(model, page, { page = it }, { advanced = true })
    }
}

@Composable
private fun M5Advanced(
    model: BridgePresentation,
    returnToStatus: () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        M5Action("Return to status", action = returnToStatus)
        Column(Modifier.weight(1f)) {
            BridgeHome(model.manual, model.sync, model.actions, model.automatic, model.ui)
        }
    }
}

@Composable
private fun M5CompactHome(
    model: BridgePresentation,
    page: M5Page,
    choose: (M5Page) -> Unit,
    openAdvanced: () -> Unit,
) {
    val context = LocalContext.current
    val openCloud = { context.startActivity(Intent(context, M4CloudActivity::class.java)) }
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(8.dp)) {
        Text("Sable Health Bridge", style = MaterialTheme.typography.titleLarge)
        HorizontalDivider()
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            when (page) {
                M5Page.STATUS -> M5StatusPage(model, openCloud)
                M5Page.DEVICES -> M5Devices(model, openCloud)
                M5Page.SETTINGS -> M5Settings(model, openCloud, openAdvanced)
            }
        }
        HorizontalDivider()
        M5Navigation(choose)
    }
}

@Composable
private fun M5Devices(
    model: BridgePresentation,
    openCloud: () -> Unit,
) {
    M5Action("Google Health setup", action = openCloud)
    M5Action("COLMI R02 devices", action = model.actions.devices)
    M5Action("Registered ring · Native history", action = model.actions.ringHistory)
}

@Composable
private fun M5Settings(
    model: BridgePresentation,
    openCloud: () -> Unit,
    openAdvanced: () -> Unit,
) {
    M5Action("Google Health setup", action = openCloud)
    M5Action("Advanced diagnostics and settings", action = openAdvanced)
    M5Action("Privacy & about", action = model.actions.about)
}

@Composable
private fun M5Navigation(choose: (M5Page) -> Unit) {
    Row(Modifier.fillMaxWidth()) {
        M5Page.entries.forEach { item ->
            TextButton(
                onClick = { choose(item) },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("m5-tab-${item.name}"),
            ) {
                Text(item.name.lowercase().replaceFirstChar(Char::uppercaseChar))
            }
        }
    }
}

@Composable
private fun M5StatusPage(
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

private fun m5ReadStatus(cloud: M4State): M5BridgeStatus =
    M5BridgeStatus(cloud.current(), cloud.report(), cloud.lastSuccess())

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

@Composable
private fun M5Action(
    label: String,
    enabled: Boolean = true,
    action: () -> Unit,
) {
    TextButton(
        onClick = action,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) { Text(label) }
}
