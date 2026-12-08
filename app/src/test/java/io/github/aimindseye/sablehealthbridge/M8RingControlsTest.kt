package io.github.aimindseye.sablehealthbridge

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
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
import io.github.aimindseye.sablehealthbridge.core.RingStepSlot
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w574dp-h576dp")
class M8RingControlsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun optInAndStopRequireExplicitActions() {
        val state = M8RingState(compose.activity)
        val selected = mutableStateOf<RegisteredRing?>(null)
        val preview = mutableStateOf<RingReadResult?>(null)
        val busy = mutableStateOf(false)
        var grants = 0
        var schedules = 0
        var stops = 0
        val ports =
            M8RingControlPorts(
                schedule = { _, consent ->
                    check(state.current() == consent)
                    schedules++
                },
                stop = {
                    stops++
                    state.stop()
                },
            )
        compose.setContent {
            MaterialTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    M8RingControls(selected.value, preview.value, busy.value, ports) { grants++ }
                }
            }
        }
        compose.onNodeWithText("Grant background ring access").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Enable automatic ring sync").performScrollTo().assertIsNotEnabled()
        compose.runOnIdle {
            selected.value = RegisteredRing("02:00:00:00:00:08", UUID.randomUUID().toString())
            preview.value = fixture().copy(stepsComplete = false)
        }
        compose
            .onNodeWithText("Grant background ring access")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        compose.onNodeWithTag("m8-ring-confirm").performScrollTo().performClick()
        compose.onNodeWithText("Enable automatic ring sync").performScrollTo().assertIsNotEnabled()
        compose.runOnIdle { preview.value = fixture() }
        compose.onNodeWithText("Enable automatic ring sync").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithTag("m8-ring-confirm").performScrollTo().performClick()
        compose.runOnIdle { busy.value = true }
        compose.onNodeWithText("Enable automatic ring sync").performScrollTo().assertIsNotEnabled()
        compose.runOnIdle { busy.value = false }
        compose
            .onNodeWithText("Enable automatic ring sync")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        compose.waitUntil(timeoutMillis = 5000) { schedules == 1 }
        compose.onNodeWithText("Stop automatic ring sync").performScrollTo().performClick()
        compose.runOnIdle {
            check(state.current() == null)
            check(grants == 1 && schedules == 1 && stops == 1)
        }
    }

    private fun fixture(): RingReadResult {
        val day = RingDay(LocalDate.of(2026, 12, 4), ZoneOffset.UTC)
        val preview = RingDayPreview(day, listOf(RingStepSlot(0, 100, 10)), emptyList())
        return RingReadResult(RingBattery(90, false), "Fixture", preview, null, null)
    }
}
