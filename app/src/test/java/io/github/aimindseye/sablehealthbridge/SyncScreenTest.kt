package io.github.aimindseye.sablehealthbridge

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h411dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SyncScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()
    private val state = mutableStateOf(SyncUiState())
    private val calls = mutableListOf<String>()

    @Test
    fun explicitConsentAndDisabledStateAndManualRecovery() {
        val prefs = compose.activity.getSharedPreferences("r12-sync-test", Context.MODE_PRIVATE)
        val ui = BridgeUiPreferences(prefs, existingInstall = true)
        compose.setContent {
            BridgeTheme(ui.appearance) {
                BridgeHome(
                    ScreenState(),
                    state.value,
                    ScreenActions({}, {}, {}, {}, {}, { calls.add("about") }),
                    SyncActions(
                        { calls.add("enable") },
                        { calls.add("disable") },
                        { calls.add("now") },
                        { calls.add(it.toString()) },
                    ),
                    ui,
                )
            }
        }
        compose.onNodeWithTag("sync-now").assertIsNotEnabled()
        compose.onNodeWithTag("sync-manual").performClick()
        compose.onNodeWithTag("preview-sleep").assertIsNotEnabled()
        compose.onNodeWithTag("r12-tab-SETTINGS").performClick()
        compose.onNodeWithText("15 min").performScrollTo().performClick()
        compose.onNodeWithTag("sync-toggle").performClick()
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle { check(calls == listOf("15")) }
        compose.onNodeWithTag("sync-toggle").performClick()
        compose.onNodeWithText("Allow automatic sync").performClick()
        compose.runOnIdle {
            val report = SyncReport(SyncStatus.COMPLETE, 2, 1, 0, 123)
            state.value = SyncUiState(true, 15, report, history = listOf(report))
        }
        compose.onNodeWithTag("r12-tab-DASHBOARD").performClick()
        compose.onNodeWithText("Automatic sync on").assertIsDisplayed()
        compose.onNodeWithTag("sync-now").performClick()
        compose.onNodeWithTag("sync-manual").performClick()
        compose.onNodeWithTag("preview-sleep").assertIsEnabled()
        compose.onNodeWithTag("apply-sleep").assertDoesNotExist()
        compose.onNodeWithTag("r12-tab-HISTORY").performClick()
        compose.onNodeWithText("Last run complete · 2 imported · 0 held").assertIsDisplayed()
        compose.onNodeWithTag("r12-tab-SETTINGS").performClick()
        compose.onNodeWithTag("sync-toggle").performScrollTo().performClick()
        compose.onNodeWithText("Privacy & about").performScrollTo().performClick()
        compose.runOnIdle { check(calls == listOf("15", "enable", "now", "disable", "about")) }
    }

    @Test
    fun allStatusLabelsAreExplicitAndDistinct() {
        val labels = SyncStatus.entries.map(::syncStatusLabel)
        check(labels.size == labels.toSet().size)
        check(syncStatusLabel(SyncStatus.WRITE_UNCERTAIN).contains("manual review"))
    }
}
