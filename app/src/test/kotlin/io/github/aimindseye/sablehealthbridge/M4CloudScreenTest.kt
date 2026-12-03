package io.github.aimindseye.sablehealthbridge

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import io.github.aimindseye.sablehealthbridge.core.M4Metric
import io.github.aimindseye.sablehealthbridge.core.M4Observation
import io.github.aimindseye.sablehealthbridge.core.M4Summary
import io.github.aimindseye.sablehealthbridge.core.m4Scopes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w574dp-h576dp")
class M4CloudScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun defaultOffExplicitPreviewAndEnableStop() {
        val ports = ScreenPorts()
        val state = M4State(compose.activity)
        val foreground = M4Foreground(state, CoroutineScope(Dispatchers.Unconfined), ports)
        var back = 0
        compose.setContent { MaterialTheme { M4CloudScreen(foreground) { back++ } } }
        compose.onNodeWithText("Google Health cloud").assertIsDisplayed()
        compose.onNodeWithText("Preview seven days").assertIsNotEnabled()
        compose.onNodeWithText("Enable summaries only").assertIsNotEnabled()
        compose.onNodeWithText("Authorize read access").performClick()
        compose.runOnIdle { foreground.accept(ports.generation, m4Scopes, "synthetic-access") }
        compose.onNodeWithText("Preview seven days").assertIsEnabled().performClick()
        compose
            .onNodeWithText("Enable summaries only")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        compose.onNodeWithText("Sync now").performScrollTo().performClick()
        compose.runOnIdle { check(ports.schedules == 2) }
        compose.onNodeWithText("Stop new cloud sync").performScrollTo().performClick()
        compose.runOnIdle { check(state.current() == null && ports.cancels == 1) }
        compose.onNodeWithText("Back").performScrollTo().performClick()
        compose.runOnIdle { check(back == 1) }
    }

    @Test
    fun importButtonsRequirePreviewAndExplicitPermission() {
        val ports = ScreenPorts().apply { energyAvailable = true }
        val state = M4State(compose.activity)
        val foreground = M4Foreground(state, CoroutineScope(Dispatchers.Unconfined), ports)
        compose.setContent { MaterialTheme { M4CloudScreen(foreground) {} } }
        compose.onNodeWithText("Authorize read access").performClick()
        compose.runOnIdle { foreground.accept(ports.generation, m4Scopes, "synthetic-access") }
        compose.onNodeWithText("Preview seven days").performClick()
        compose
            .onNodeWithText("Enable SpO₂ + summaries")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        compose.runOnIdle {
            check(ports.requested == m4OxygenPermissions && state.current() == null)
            foreground.permissionsResult(ports.generation, emptySet())
        }
        compose.onNodeWithText("Authorize read access").performScrollTo().performClick()
        compose.runOnIdle { foreground.accept(ports.generation, m4Scopes, "synthetic-access") }
        compose.onNodeWithText("Preview seven days").performScrollTo().performClick()
        compose
            .onNodeWithText("Enable SpO₂ + active calories + summaries")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        compose.runOnIdle {
            check(ports.requested == m4OxygenPermissions + m4EnergyPermissions && state.current() == null)
            foreground.permissionsResult(ports.generation, ports.requested)
            check(state.current()?.energy == true)
        }
        compose.onNodeWithText("Clear local session").performScrollTo().performClick()
        compose.runOnIdle { check(state.current() == null && ports.cancels == 1) }
    }

    private class ScreenPorts : M4ForegroundPorts {
        var generation = 0L
        var schedules = 0
        var cancels = 0
        var energyAvailable = false
        var requested = emptySet<String>()

        override fun authorize(generation: Long) {
            this.generation = generation
        }

        override suspend fun account(
            token: String,
            salt: String,
        ): String = "a".repeat(64)

        override suspend fun preview(
            token: String,
            binding: String,
            salt: String,
        ): M4Preview {
            val empty = M4Batch(emptyList(), 0, 0, 0)
            val summary = M4Summary(LocalDate.parse("2026-01-01"), "UTC", null, Instant.EPOCH)
            val time = Instant.parse("2026-01-01T05:00:00Z")
            val observation =
                M4Observation(
                    M4Metric.ENERGY,
                    time,
                    time.plusSeconds(60),
                    ZoneOffset.UTC,
                    ZoneOffset.UTC,
                    1.5,
                )
            val energy = if (energyAvailable) M4Batch(listOf(observation), 0, 0, 0) else empty
            return M4Preview(empty, energy, summary, 0 to 0)
        }

        override fun permissions(
            generation: Long,
            requested: Set<String>,
        ) {
            this.requested = requested
        }

        override fun schedule(consent: M4Consent) {
            schedules++
        }

        override fun cancel() {
            cancels++
        }
    }
}
