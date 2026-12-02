package io.github.aimindseye.sablehealthbridge

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import io.github.aimindseye.sablehealthbridge.core.RingBattery
import io.github.aimindseye.sablehealthbridge.core.RingDay
import io.github.aimindseye.sablehealthbridge.core.RingDayPreview
import io.github.aimindseye.sablehealthbridge.core.RingStepSlot
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w574dp-h576dp")
class RingHistoryUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun explicitRegistrationAndImportConfirmation() {
        val registered = mutableStateOf(false)
        val result = mutableStateOf<RingReadResult?>(null)
        val calls = mutableListOf<String>()
        compose.setContent {
            MaterialTheme {
                RingHistoryPanel(
                    registered.value,
                    false,
                    "Ready",
                    result.value,
                    RingHistoryActions(
                        onRead = { days, local -> calls.add("$days:$local") },
                        onGrant = { calls.add("grant") },
                        onImport = { confirmed -> calls.add("import:$confirmed") },
                        onForget = { calls.add("forget") },
                        onBack = { calls.add("back") },
                    ),
                )
            }
        }
        compose.onNodeWithText("Read selected day").assertIsNotEnabled()
        compose.runOnIdle { registered.value = true }
        compose.onNodeWithText("Read selected day").assertIsEnabled().performClick()
        compose.runOnIdle {
            check(calls == listOf("1:true"))
            val day = RingDay(LocalDate.of(2026, 11, 30), ZoneOffset.UTC)
            val preview = RingDayPreview(day, listOf(RingStepSlot(0, 100, 10)), emptyList())
            result.value = RingReadResult(RingBattery(90, false), "Fixture", preview, null, null)
        }
        compose.onNodeWithText("Import closed day").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Steps: 100 · 1 slots").performScrollTo().assertExists()
    }
}
