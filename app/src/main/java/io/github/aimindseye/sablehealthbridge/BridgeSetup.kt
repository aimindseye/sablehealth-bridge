package io.github.aimindseye.sablehealthbridge

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

private const val SETUP_LAST_STEP = 2

@Composable
internal fun BridgeSetup(
    manual: ScreenState,
    actions: ScreenActions,
    finish: () -> Unit,
) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    val expanded = d1ExpandedSquare()
    Column(Modifier.fillMaxSize()) {
        Text("Setup · ${step + 1}/3", style = MaterialTheme.typography.titleMedium)
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = if (expanded) Arrangement.Center else Arrangement.Top,
        ) {
            when (step) {
                0 -> {
                    Text("Connect the Google account used by Fitbit Air.")
                    Text("Only sleep read access is requested. Preview is read-only.")
                }
                1 -> SetupConnections(manual, actions, expanded)
                else -> {
                    Text("Preview sleep from the Sleep tab.")
                    Text("Automatic imports are optional. Enable them explicitly in Settings.")
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = { step-- }, enabled = step > 0, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Back")
            }
            TextButton(onClick = finish, modifier = Modifier.heightIn(min = 48.dp)) { Text("Setup later") }
            TextButton(
                onClick = { if (step == SETUP_LAST_STEP) finish() else step++ },
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text(if (step == SETUP_LAST_STEP) "Finish" else "Next") }
        }
    }
}

@Composable
private fun SetupConnections(
    manual: ScreenState,
    actions: ScreenActions,
    expanded: Boolean,
) {
    Column(verticalArrangement = Arrangement.spacedBy(if (expanded) 12.dp else 0.dp)) {
        if (expanded) {
            Text("Review your connections", style = MaterialTheme.typography.titleLarge)
            Text(
                "Use the Google account associated with Fitbit Air. Health Connect access is managed separately.",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        ConnectionCard(manual, actions.authorize, actions.permission, actions.forget)
        if (expanded) {
            Text(
                "Preview is read-only. Automatic imports require separate consent in Settings.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text("Next or Setup later does not enable synchronization.", style = MaterialTheme.typography.bodyMedium)
        }
    }
}
