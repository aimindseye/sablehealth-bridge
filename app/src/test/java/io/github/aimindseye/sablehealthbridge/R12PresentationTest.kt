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
import io.github.aimindseye.sablehealthbridge.core.Action
import io.github.aimindseye.sablehealthbridge.core.Decision
import io.github.aimindseye.sablehealthbridge.core.SourceSleepSummary
import io.github.aimindseye.sablehealthbridge.core.SourceStageSummary
import io.github.aimindseye.sablehealthbridge.core.StageType
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h411dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class R12PresentationTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()
    private val manual = mutableStateOf(ScreenState(connected = true, permissions = true))
    private val auto = mutableStateOf(SyncUiState(enabled = true))
    private val calls = mutableListOf<String>()

    private fun mount(existing: Boolean = true): BridgeUiPreferences {
        val store = compose.activity.getSharedPreferences("r12-test", Context.MODE_PRIVATE)
        store.edit().clear().commit()
        val ui = BridgeUiPreferences(store, existing)
        compose.setContent {
            BridgeTheme(ui.appearance) {
                BridgeHome(
                    manual.value,
                    auto.value,
                    ScreenActions(
                        { calls.add("authorize") },
                        { calls.add("permission") },
                        { calls.add("preview") },
                        { calls.add("apply") },
                        { calls.add("forget") },
                        { calls.add("about") },
                        provenance = { calls.add("provenance") },
                        devices = { calls.add("devices") },
                    ),
                    SyncActions({ calls.add("enable") }, { calls.add("disable") }, { calls.add("now") }, {}),
                    ui,
                )
            }
        }
        return ui
    }

    @Test
    fun previewAccessibleDuringEnabledBusyAndDisabledAutoSyncWithoutWrites() {
        mount()
        val states = listOf(SyncUiState(enabled = true), SyncUiState(enabled = true, busy = true), SyncUiState())
        states.forEach { state ->
            compose.runOnIdle { auto.value = state }
            compose.onNodeWithTag("r12-tab-DASHBOARD").performClick()
            compose
                .onNodeWithTag("sync-manual")
                .assertIsDisplayed()
                .assertIsEnabled()
                .performClick()
            compose.onNodeWithTag("preview-sleep").assertIsEnabled().performClick()
            compose.onNodeWithTag("apply-sleep").assertDoesNotExist()
        }
        compose.runOnIdle { check(calls == List(3) { "preview" }) }
        compose.runOnIdle {
            manual.value = manual.value.copy(preview = Preview(testSleep(), Decision(Action.ALREADY_IMPORTED)))
        }
        compose.onNodeWithText("Already imported · no change").assertIsDisplayed()
        compose.onNodeWithTag("apply-sleep").assertDoesNotExist()
        compose.onNodeWithTag("preview-sleep").performClick()
        compose.runOnIdle { check(calls.last() == "preview" && "apply" !in calls) }
    }

    @Test
    fun storedConsentEnablesPreviewWithoutManualWriteAndShowsSourceSummary() {
        mount()
        compose.runOnIdle { manual.value = ScreenState(permissions = true) }
        compose.onNodeWithTag("sync-manual").performClick()
        compose.onNodeWithTag("preview-sleep").assertIsEnabled().performClick()
        compose.runOnIdle {
            val fixture = syncFixture()
            val summary = SourceSleepSummary(60, 0, 60, 1, 0, listOf(SourceStageSummary("LIGHT", 60, 1)))
            val source =
                requireNotNull(fixture.sourceInfo).copy(summary = summary, recordingMethod = "PASSIVELY_MEASURED")
            val session = fixture.copy(sourceInfo = source)
            manual.value =
                ScreenState(
                    permissions = true,
                    preview = Preview(session, Decision(Action.INSERT)),
                    boundReadOnly = true,
                )
        }
        compose.onNodeWithText("Automatic account · read-only preview").assertIsDisplayed()
        compose.onNodeWithTag("apply-sleep").assertDoesNotExist()
        compose.onNodeWithText("Connect manually to review a possible change").assertExists()
        compose.onNodeWithTag("sleep-details").performScrollTo().performClick()
        compose.onNodeWithText("Google stage summary").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("LIGHT · 60m · 1 intervals").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("r12-tab-SOURCES").performClick()
        compose.onNodeWithText("Read-only preview (automatic account)").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("google-connect").performScrollTo().performClick()
        compose.runOnIdle { check(calls == listOf("preview", "authorize")) }
    }

    @Test
    fun wizardNeverEnablesSyncAndCanBeReopened() {
        mount(existing = false)
        compose.onNodeWithText("Setup · 1/3").assertIsDisplayed()
        compose.onNodeWithText("Next").performClick()
        compose.onNodeWithTag("google-connect").assertIsDisplayed()
        compose.onNodeWithText("Review your connections").assertDoesNotExist()
        compose.onNodeWithText("Back").performClick()
        compose.onNodeWithText("Next").performClick()
        compose.onNodeWithText("Next").performClick()
        compose.onNodeWithText("Finish").performClick()
        compose.onNodeWithTag("sync-manual").assertIsDisplayed()
        compose.onNodeWithTag("r12-tab-SETTINGS").performClick()
        compose.onNodeWithTag("r12-setup").performScrollTo().performClick()
        compose.onNodeWithText("Setup later").performClick()
        compose.runOnIdle {
            check(calls.isEmpty())
            val restored = BridgeUiPreferences(compose.activity.getSharedPreferences("r12-test", Context.MODE_PRIVATE))
            check(!restored.setupPending)
            compose.activity.onBackPressedDispatcher.onBackPressed()
        }
        compose.onNodeWithTag("sync-manual").assertIsDisplayed()
    }

    @Test
    fun appearanceAndDevicePersistAndSettingsRespectAutoSyncBusy() {
        val ui = mount()
        compose.onNodeWithTag("r12-tab-SETTINGS").performClick()
        compose.onNodeWithTag("appearance-LIGHT").performScrollTo().performClick()
        compose.onNodeWithTag("appearance-DARK").performScrollTo().performClick()
        compose.onNodeWithTag("device-TITAN_2").performScrollTo().performClick()
        compose.onNodeWithTag("device-S25_ULTRA").performScrollTo().performClick()
        compose.runOnIdle {
            val prefs = compose.activity.getSharedPreferences("r12-test", Context.MODE_PRIVATE)
            val restored = BridgeUiPreferences(prefs)
            check(restored.device == BridgeDevice.S25_ULTRA && restored.appearance == BridgeAppearance.DARK)
            check(ui.device == restored.device)
            auto.value = auto.value.copy(busy = true)
        }
        compose.onNodeWithTag("sync-toggle").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithTag("r12-tab-HISTORY").performClick()
        compose.onNodeWithText("No automatic sync runs yet").assertIsDisplayed()
        compose.onNodeWithTag("r12-tab-SOURCES").performClick()
        compose.onNodeWithText("Preview sleep to obtain a sanitized API report.").assertIsDisplayed()
        compose.runOnIdle { check(calls.isEmpty()) }
    }

    @Test
    fun provenanceAndRingControlsRespectManualConsentAndBusyState() {
        mount()
        compose.onNodeWithTag("r12-tab-SOURCES").performClick()
        compose.onNodeWithText("Preview sleep to obtain a sanitized API report.").assertIsDisplayed()
        compose
            .onNodeWithTag("m34a-provenance")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        compose
            .onNodeWithTag("m34a-devices")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        compose.runOnIdle {
            check(calls == listOf("provenance", "devices"))
            manual.value = manual.value.copy(busy = true)
        }
        compose.onNodeWithTag("m34a-provenance").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithTag("m34a-devices").performScrollTo().assertIsEnabled()
        compose.runOnIdle { manual.value = ScreenState(connected = false, permissions = true) }
        compose.onNodeWithTag("m34a-provenance").performScrollTo().assertIsNotEnabled()
        compose.runOnIdle { check(calls == listOf("provenance", "devices")) }
    }

    @Test
    @Config(qualifiers = "w574dp-h576dp")
    fun expandedSquareShowsLargerPreviewAndPreservesReadOnlyPolicy() {
        mount()
        compose.runOnIdle {
            manual.value =
                ScreenState(
                    permissions = true,
                    preview = Preview(testSleep(), Decision(Action.INSERT)),
                    boundReadOnly = true,
                )
        }
        compose.onNodeWithTag("r13-dashboard-sleep").assertIsDisplayed()
        compose.onNodeWithTag("sync-manual").performClick()
        compose.onNodeWithText("Automatic account · read-only preview").assertIsDisplayed()
        val bar = compose.onNodeWithTag("d1-stage-bar").fetchSemanticsNode().boundsInRoot
        check(bar.height >= 24f * compose.activity.resources.displayMetrics.density - 1f)
        compose.onNodeWithTag("apply-sleep").assertDoesNotExist()
        compose.onNodeWithTag("sleep-details").assertIsDisplayed().performClick()
        compose.onNodeWithTag("r12-tab-HISTORY").performClick()
        compose.onNodeWithText("No automatic sync runs yet").assertIsDisplayed()
        compose.onNodeWithTag("r12-tab-SETTINGS").performClick()
        compose.onNodeWithTag("sync-toggle").assertIsDisplayed()
        compose.runOnIdle { check(calls.isEmpty()) }
    }

    @Test
    @Config(qualifiers = "w574dp-h576dp")
    fun expandedSetupExplainsSeparateConsentWithoutChangingIt() {
        mount(existing = false)
        compose.onNodeWithText("Next").performClick()
        compose.onNodeWithText("Review your connections").assertIsDisplayed()
        compose.onNodeWithTag("google-connect").assertIsDisplayed()
        compose.onNodeWithTag("health-connect").assertIsDisplayed()
        compose
            .onNodeWithText("Preview is read-only. Automatic imports require separate consent in Settings.")
            .assertIsDisplayed()
        compose.onNodeWithText("Next or Setup later does not enable synchronization.").assertIsDisplayed()
        compose.onNodeWithText("Setup later").performClick()
        compose.runOnIdle { check(calls.isEmpty()) }
    }

    @Test
    fun sessionRatioDoesNotInventMissingCoverage() {
        val sleep = testSleep()
        val complete = sleep.copy(stages = listOf(sleep.stages.first().copy(start = sleep.start, end = sleep.end)))
        check(sessionRatioLabel(complete).contains("estimate"))
        check(sessionRatioLabel(sleep.copy(stages = emptyList())).contains("not available"))
        val unknown = complete.copy(stages = complete.stages.map { it.copy(type = StageType.UNKNOWN) })
        check(sessionRatioLabel(unknown).contains("not available"))
        val gap = complete.copy(stages = complete.stages.map { it.copy(start = sleep.start.plusSeconds(1)) })
        check(sessionRatioLabel(gap).contains("not available"))
        val awake = complete.copy(stages = complete.stages.map { it.copy(type = StageType.AWAKE) })
        check(sessionRatioLabel(awake).contains("0%"))
    }
}
