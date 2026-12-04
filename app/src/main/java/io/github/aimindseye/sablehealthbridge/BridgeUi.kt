package io.github.aimindseye.sablehealthbridge

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import io.github.aimindseye.sablehealthbridge.core.Action

private const val DARK_PRIMARY_ARGB = 0xFF2E9BD6
private const val LIGHT_PRIMARY_ARGB = 0xFF1A6FA0
private const val DARK_BACKGROUND_ARGB = 0xFF111922
private const val DARK_SURFACE_ARGB = 0xFF202E3A
private const val LIGHT_BACKGROUND_ARGB = 0xFFF5F7F9
private const val DARK_PRIMARY_CONTAINER_ARGB = 0xFF184C68
private const val LIGHT_PRIMARY_CONTAINER_ARGB = 0xFFD5EAF7
private const val LIGHT_ON_PRIMARY_CONTAINER_ARGB = 0xFF123F58
private val darkPrimary = Color(DARK_PRIMARY_ARGB)
private val lightPrimary = Color(LIGHT_PRIMARY_ARGB)

@Composable
internal fun BridgeTheme(
    appearance: BridgeAppearance = BridgeAppearance.SYSTEM,
    content: @Composable () -> Unit,
) {
    val dark =
        when (appearance) {
            BridgeAppearance.SYSTEM -> isSystemInDarkTheme()
            BridgeAppearance.DARK -> true
            BridgeAppearance.LIGHT -> false
        }
    val scheme =
        if (dark) {
            darkColorScheme(
                primary = darkPrimary,
                primaryContainer = Color(DARK_PRIMARY_CONTAINER_ARGB),
                onPrimaryContainer = Color.White,
                background = Color(DARK_BACKGROUND_ARGB),
                surface = Color(DARK_SURFACE_ARGB),
            )
        } else {
            lightColorScheme(
                primary = lightPrimary,
                primaryContainer = Color(LIGHT_PRIMARY_CONTAINER_ARGB),
                onPrimaryContainer = Color(LIGHT_ON_PRIMARY_CONTAINER_ARGB),
                background = Color(LIGHT_BACKGROUND_ARGB),
                surface = Color.White,
            )
        }
    val view = LocalView.current
    SideEffect {
        val window = (view.context as? Activity)?.window
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !dark
            controller.isAppearanceLightNavigationBars = !dark
        }
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

internal data class ScreenActions(
    val authorize: () -> Unit,
    val permission: () -> Unit,
    val preview: () -> Unit,
    val apply: () -> Unit,
    val forget: () -> Unit,
    val about: () -> Unit,
    val previous: () -> Unit = {},
    val next: () -> Unit = {},
    val provenance: () -> Unit = {},
    val devices: () -> Unit = {},
    val ringHistory: () -> Unit = {},
)

@Composable
internal fun BridgeScreen(
    state: ScreenState,
    actions: ScreenActions,
    automaticEnabled: Boolean = false,
) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        PreviewActions(state, actions, automaticEnabled)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if ((!state.connected && !state.boundReadOnly) || !state.permissions) {
                ConnectionCard(state, actions.authorize, actions.permission, actions.forget)
            }
            if (state.preview == null || state.busy) {
                Text(
                    state.message,
                    modifier = Modifier.testTag("bridge-status"),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            SessionControls(state, actions)
            if (state.boundReadOnly) {
                Text("Automatic account · read-only preview", style = MaterialTheme.typography.labelSmall)
            }
            state.preview?.let { SleepCard(it, state.boundReadOnly) }
        }
    }
}

@Composable
private fun PreviewActions(
    state: ScreenState,
    actions: ScreenActions,
    automaticEnabled: Boolean,
) {
    val decision = state.preview?.decision
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Button(
            onClick = actions.preview,
            enabled = (state.connected || automaticEnabled) && !state.busy,
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("preview-sleep"),
        ) { Text(if (state.preview == null) "Preview recent sleep" else "Check again") }
        if (state.connected && !state.boundReadOnly && decision?.canWrite == true) {
            Button(
                onClick = actions.apply,
                enabled = !state.busy,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("apply-sleep"),
            ) { Text(actionLabel(decision.action)) }
        }
    }
}

@Composable
internal fun ConnectionCard(
    state: ScreenState,
    authorize: () -> Unit,
    permission: () -> Unit,
    forget: () -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f).padding(top = 8.dp)) {
                    Text("Google Health · manual preview", style = MaterialTheme.typography.titleSmall)
                    Text(
                        if (state.connected) "Authorized" else "Not connected",
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
                TextButton(
                    onClick = if (state.connected) forget else authorize,
                    enabled = !state.busy,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("google-connect"),
                ) {
                    Text(if (state.connected) "Clear session" else "Connect")
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f).padding(top = 8.dp)) {
                    Text("Health Connect", style = MaterialTheme.typography.titleSmall)
                    Text(
                        if (state.permissions) "Sleep access checked" else "Sleep read / write",
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
                TextButton(
                    onClick = permission,
                    enabled = !state.busy,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("health-connect"),
                ) { Text("Permissions") }
            }
        }
    }
}

@Composable
private fun SessionControls(
    state: ScreenState,
    actions: ScreenActions,
) {
    if (state.sessionCount > 1) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(
                onClick = actions.previous,
                enabled = !state.busy,
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text("Previous") }
            Text("${state.sessionIndex + 1} / ${state.sessionCount}", modifier = Modifier.padding(top = 12.dp))
            TextButton(
                onClick = actions.next,
                enabled = !state.busy,
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text("Next") }
        }
    }
    if (state.heldCount > 0) {
        Text("${state.heldCount} session(s) deferred or conflicting", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun SchemaDiagnostics(report: String) {
    var expanded by remember { mutableStateOf(false) }
    if (report.isNotBlank()) {
        TextButton(
            onClick = { expanded = !expanded },
            modifier = Modifier.heightIn(min = 48.dp),
        ) { Text(if (expanded) "Hide diagnostics" else "API diagnostics") }
        if (expanded) {
            Text("Select and copy this sanitized schema report.", style = MaterialTheme.typography.labelSmall)
            SelectionContainer { Text(report, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

internal fun actionLabel(action: Action): String =
    when (action) {
        Action.INSERT -> "Import sleep"
        Action.UPDATE -> "Update Bridge sleep"
        Action.ALREADY_IMPORTED -> "Already imported · no change"
        Action.EXTERNAL_MATCH -> "Matching external sleep · no change"
        Action.REMOVE_OWN_DUPLICATE -> "Remove matching Bridge copy"
        Action.CONFLICT -> "Overlapping or different sleep · no change"
    }

@Composable
internal fun PrivacyScreen(back: () -> Unit) {
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.safeDrawingPadding().padding(12.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Privacy & about", style = MaterialTheme.typography.titleLarge)
            Text(
                "SB-R13 · ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · " +
                    BuildConfig.SOURCE_REVISION,
            )
            Text(
                "Sleep authorization remains separate. " +
                    "Optional Google Health cloud sync requests read-only activity and measurement access. " +
                    "SpO₂ and active calories require explicit Health Connect consent; imports are insert-only. " +
                    "The Bridge stores an opaque import journal, aggregate status and daily steps cache locally. " +
                    "The signed Sable Health app may read that cache. " +
                    "No tokens, raw cloud payloads, analytics or separate backend.",
            )
            Text(
                "Sleep read access detects overlaps. Manual import requires review. Automatic sync is opt-in and " +
                    "inserts only new completed sleep. Other apps' records are never altered.",
            )
            Text(
                "Preview can silently read the bound automatic account without enabling manual writes. " +
                    "Automatic sync retains a salted account binding, opaque import identities, and aggregate status " +
                    "locally. No tokens or raw sleep records are persisted. " +
                    "Stop sync to prevent new automatic writes. " +
                    "An already submitted write may complete. Revoke access in Google account settings.",
            )
            Text(
                "Native ring reads are local. Steps and heart rate import requires separate permission and review. " +
                    "The local ring registration stores a device address and opaque ID, excluded from backup. " +
                    "Ring history is not uploaded. Forget registration to remove the local binding.",
            )
            TextButton(onClick = back, modifier = Modifier.heightIn(min = 48.dp)) { Text("Back") }
        }
    }
}
