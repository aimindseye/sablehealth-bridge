package io.github.aimindseye.sablehealthbridge

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import io.github.aimindseye.sablehealthbridge.core.RingBattery
import io.github.aimindseye.sablehealthbridge.core.RingDay
import io.github.aimindseye.sablehealthbridge.core.RingDayPreview
import io.github.aimindseye.sablehealthbridge.core.RingStepSlot
import kotlinx.coroutines.CancellationException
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
class M8RingControlFailureTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun scheduleFailureRevokesConsent() {
        assertScheduleRollback(IllegalStateException("Fixture scheduling failure"))
    }

    @Test
    fun scheduleCancellationRevokesConsent() {
        assertScheduleRollback(CancellationException("Fixture cancellation"))
    }

    private fun assertScheduleRollback(failure: Exception) {
        val state = M8RingState(compose.activity)
        var stopped = false
        val ports =
            M8RingControlPorts(
                schedule = { _, consent ->
                    check(state.current() == consent)
                    throw failure
                },
                stop = {
                    state.stop()
                    stopped = true
                },
            )
        showControls(ports)
        compose.onNodeWithTag("m8-ring-confirm").performScrollTo().performClick()
        compose
            .onNodeWithText("Enable automatic ring sync")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        compose.waitUntil(timeoutMillis = 5000) { stopped }
        compose.runOnIdle { check(state.current() == null) }
    }

    @Test
    fun failedStopDoesNotClaimConsentRevoked() {
        val state = M8RingState(compose.activity)
        val registration = registration()
        val consent = state.enable(registration, ZoneOffset.UTC, false)
        var attempts = 0
        val ports =
            M8RingControlPorts(
                schedule = { _, _ -> error("Unexpected schedule") },
                stop = {
                    attempts++
                    if (attempts == 1) error("Fixture stop failure")
                    state.stop()
                },
            )
        showControls(ports)
        compose.onNodeWithText("Stop automatic ring sync").performScrollTo().performClick()
        compose.runOnIdle { check(attempts == 1 && state.current() == consent) }
        compose.onNodeWithText("Stop automatic ring sync").performScrollTo().performClick()
        compose.runOnIdle { check(attempts == 2 && state.current() == null) }
    }

    private fun showControls(ports: M8RingControlPorts) {
        val selected = registration()
        val day = RingDay(LocalDate.of(2026, 12, 4), ZoneOffset.UTC)
        val preview = RingDayPreview(day, listOf(RingStepSlot(0, 100, 10)), emptyList())
        val result = RingReadResult(RingBattery(90, false), "Fixture", preview, null, null)
        compose.setContent {
            MaterialTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    M8RingControls(selected, result, false, ports) { error("Unexpected grant") }
                }
            }
        }
    }

    private fun registration() = RegisteredRing("02:00:00:00:00:08", UUID.randomUUID().toString())
}
