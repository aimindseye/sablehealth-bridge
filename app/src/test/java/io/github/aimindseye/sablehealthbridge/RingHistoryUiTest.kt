package io.github.aimindseye.sablehealthbridge

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import io.github.aimindseye.sablehealthbridge.core.RingBattery
import io.github.aimindseye.sablehealthbridge.core.RingDay
import io.github.aimindseye.sablehealthbridge.core.RingDayPreview
import io.github.aimindseye.sablehealthbridge.core.RingOxygenHour
import io.github.aimindseye.sablehealthbridge.core.RingPulseSlot
import io.github.aimindseye.sablehealthbridge.core.RingSleepDay
import io.github.aimindseye.sablehealthbridge.core.RingSleepPhase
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
                        onSelectionChanged = { result.value = null },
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
            val preview = RingDayPreview(day, listOf(RingStepSlot(0, 100, 10)), listOf(RingPulseSlot(0, 72)))
            result.value = RingReadResult(RingBattery(90, false), "Fixture", preview, null, null)
        }
        compose.onNodeWithText("Import closed day").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Steps: 100 · 1 slots").performScrollTo().assertExists()
        compose.onNodeWithText("Heart rate: 1 stored samples · 72–72 bpm").performScrollTo().assertExists()
        confirmImport()
        check(calls.last() == "import:true")
        compose.runOnIdle {
            val prior = requireNotNull(result.value)
            result.value =
                prior.copy(
                    battery = RingBattery(80, true),
                    sleep =
                        listOf(
                            RingSleepDay(1, 100, 130, listOf(RingSleepPhase(2, 30))),
                            RingSleepDay(2, 100, 130, listOf(RingSleepPhase(2, 30))),
                        ),
                    oxygen = listOf(RingOxygenHour(1, 2, 95, 99), RingOxygenHour(2, 2, 80, 90)),
                    stepsComplete = false,
                    pulseComplete = false,
                )
        }
        assertIncompletePreviewCannotImport()
        compose.onNodeWithText("2d ago · 30 stage minutes").assertDoesNotExist()
        compose.onNodeWithText("Selected day: 80–90% stored range").assertDoesNotExist()
        compose.onNodeWithText("+").performScrollTo().performClick()
        compose.onNodeWithText("Import closed day").assertDoesNotExist()
        compose.onNodeWithTag("ring-clock-local").performScrollTo().performClick()
        compose.onNodeWithText("Read selected day").performScrollTo().performClick()
        check(calls.last() == "2:false")
        compose.onNodeWithText("−").performScrollTo().performClick()
        compose.onNodeWithText("Grant steps and pulse access").performScrollTo().performClick()
        check(calls.last() == "grant")
        compose.onNodeWithText("Back").performScrollTo().performClick()
        check(calls.last() == "back")
    }

    private fun confirmImport() {
        compose.onNodeWithTag("ring-import-confirmation").performScrollTo().performClick()
        compose
            .onNodeWithText("Import closed day")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
    }

    private fun assertIncompletePreviewCannotImport() {
        compose.onNodeWithText("Steps: Unverified").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Heart rate: Unverified").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Selected day: 95–99% stored range").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("1d ago · 30 stage minutes").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("ring-import-confirmation").performScrollTo().performClick()
        compose.onNodeWithText("Import closed day").performScrollTo().assertIsNotEnabled()
    }
}
