package io.github.aimindseye.sablehealthbridge

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

private const val EXPANDED_PAGE_PADDING_DP = 12
private const val EXPANDED_ROW_SPACING_DP = 8

internal enum class BridgeTab(
    val label: String,
    val icon: Int,
) {
    DASHBOARD("Dashboard", R.drawable.ic_r12_home),
    SLEEP("Sleep", R.drawable.ic_r12_sleep),
    HISTORY("History", R.drawable.ic_r12_list),
    SOURCES("Sources", R.drawable.ic_r12_sources),
    SETTINGS("Settings", R.drawable.ic_r12_settings),
}

@Composable
internal fun BridgeHome(
    manual: ScreenState,
    sync: SyncUiState,
    actions: ScreenActions,
    automatic: SyncActions,
    ui: BridgeUiPreferences,
) {
    val expanded = d1ExpandedSquare()
    val padding = if (expanded) EXPANDED_PAGE_PADDING_DP.dp else 8.dp
    var tab by rememberSaveable { mutableStateOf(BridgeTab.DASHBOARD) }
    var setup by rememberSaveable { mutableStateOf(ui.setupPending) }
    val finishSetup = {
        ui.completeSetup()
        setup = false
    }
    BackHandler(enabled = setup || tab != BridgeTab.DASHBOARD) {
        if (setup) finishSetup() else tab = BridgeTab.DASHBOARD
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.safeDrawingPadding()) {
            BridgeHeader(sync, ui.device)
            HorizontalDivider()
            Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = padding, vertical = 2.dp)) {
                key(tab, setup) {
                    if (setup) {
                        BridgeSetup(manual, actions, finishSetup)
                    } else {
                        BridgeTabContent(
                            tab,
                            BridgePresentation(manual, sync, actions, automatic, ui),
                            { tab = it },
                            { setup = true },
                        )
                    }
                }
            }
            HorizontalDivider()
            BridgeNavigation(tab, ui.device) {
                if (setup) finishSetup()
                tab = it
            }
        }
    }
}

internal data class BridgePresentation(
    val manual: ScreenState,
    val sync: SyncUiState,
    val actions: ScreenActions,
    val automatic: SyncActions,
    val ui: BridgeUiPreferences,
)

@Composable
private fun BridgeTabContent(
    tab: BridgeTab,
    model: BridgePresentation,
    navigate: (BridgeTab) -> Unit,
    setup: () -> Unit,
) {
    if (tab == BridgeTab.SLEEP) {
        BridgeScreen(model.manual, model.actions, model.sync.enabled)
    } else {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(if (d1ExpandedSquare()) EXPANDED_ROW_SPACING_DP.dp else 4.dp),
        ) {
            when (tab) {
                BridgeTab.DASHBOARD -> BridgeDashboard(model, { navigate(BridgeTab.SLEEP) })
                BridgeTab.HISTORY -> {
                    Text("Sync history", style = MaterialTheme.typography.titleMedium)
                    SyncHistoryPanel(model.sync.history)
                }
                BridgeTab.SOURCES -> {
                    val context = androidx.compose.ui.platform.LocalContext.current
                    androidx.compose.material3.TextButton(
                        onClick = {
                            context.startActivity(android.content.Intent(context, M4CloudActivity::class.java))
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) { Text("Google Health cloud") }
                    BridgeSources(model.manual, model.actions, model.sync)
                }
                BridgeTab.SETTINGS -> BridgeSettings(model, setup)
                BridgeTab.SLEEP -> Unit
            }
        }
    }
}

@Composable
private fun BridgeHeader(
    sync: SyncUiState,
    device: BridgeDevice,
) {
    val expanded = d1ExpandedSquare()
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = if (expanded) 4.dp else 2.dp)) {
        Text(
            "Sable Health Bridge",
            style =
                if (expanded || device == BridgeDevice.TITAN_2) {
                    MaterialTheme.typography.titleLarge
                } else {
                    MaterialTheme.typography.titleMedium
                },
        )
        Text(
            if (sync.enabled) "Automatic sync on" else "Automatic sync off",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun BridgeNavigation(
    selected: BridgeTab,
    device: BridgeDevice,
    choose: (BridgeTab) -> Unit,
) {
    Row(Modifier.fillMaxWidth()) {
        BridgeTab.entries.forEach { tab ->
            BridgeTabButton(tab, tab == selected, device, Modifier.weight(1f)) { choose(tab) }
        }
    }
}

@Composable
private fun BridgeTabButton(
    tab: BridgeTab,
    active: Boolean,
    device: BridgeDevice,
    modifier: Modifier,
    choose: () -> Unit,
) {
    val expanded = d1ExpandedSquare()
    var focused by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Column(
        modifier
            .heightIn(min = 48.dp)
            .testTag("r12-tab-${tab.name}")
            .onFocusChanged { focused = it.isFocused }
            .border(if (focused) 2.dp else 0.dp, if (focused) colors.primary else colors.background)
            .clickable(role = Role.Tab, onClick = choose)
            .semantics { selected = active },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        val tint = if (active) colors.primary else colors.onSurface
        Icon(painterResource(tab.icon), null, Modifier.size(20.dp), tint = tint)
        Text(
            tab.label,
            style =
                if (expanded || device == BridgeDevice.TITAN_2) {
                    MaterialTheme.typography.labelMedium
                } else {
                    MaterialTheme.typography.labelSmall
                },
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
