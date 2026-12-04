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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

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
internal fun M5Action(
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
