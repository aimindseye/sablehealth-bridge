package io.github.aimindseye.sablehealthbridge

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w574dp-h576dp")
class M5HomeTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun normalNavigationKeepsAdvancedToolsOutOfTheMainPath() {
        val ui =
            BridgeUiPreferences(
                compose.activity.getSharedPreferences("m5-ui-test", Context.MODE_PRIVATE),
                existingInstall = true,
            )
        val model =
            BridgePresentation(
                ScreenState(),
                SyncUiState(),
                ScreenActions({}, {}, {}, {}, {}, {}),
                SyncActions({}, {}, {}, {}),
                ui,
            )
        compose.setContent { MaterialTheme { M5Home(model) } }
        compose.onNodeWithText("Google cloud sync off").assertIsDisplayed()
        compose.onNodeWithTag("m5-tab-STATUS").assertIsSelected()
        compose.onNodeWithTag("m5-tab-DEVICES").performClick()
        compose.onNodeWithText("COLMI R02 devices").assertIsDisplayed()
        compose.onNodeWithTag("m5-tab-DEVICES").assertIsSelected()
        compose.onNodeWithTag("m5-tab-SETTINGS").performClick()
        compose.onNodeWithTag("m5-tab-SETTINGS").assertIsSelected()
        compose.onNodeWithText("Advanced diagnostics and settings").performClick()
        compose.onNodeWithText("Return to status").assertIsDisplayed()
        compose.onNodeWithText("Return to status").performClick()
        compose.onNodeWithText("Google cloud sync off").assertIsDisplayed()
        compose.onNodeWithTag("m5-tab-STATUS").performClick()
        compose.onNodeWithText("Google cloud sync off").assertIsDisplayed()
    }

    @Test
    fun requestOutcomeDoesNotClaimSynchronizationCompleted() {
        val calls = mutableListOf<String>()
        val result = m5RequestSync({ calls.add("cloud") }, { calls.add("sleep") })
        check(calls == listOf("cloud", "sleep"))
        check(result == "Sync requested. Check completed status.")
        check(m5RequestSync({ error("fixture") }, { error("must not run") }) == "Sync request failed or incomplete.")
        check(m5RequestSync({}, { error("fixture") }) == "Sync request failed or incomplete.")
    }
}
