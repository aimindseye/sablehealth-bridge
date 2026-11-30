package io.github.aimindseye.sablehealthbridge

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import io.github.aimindseye.sablehealthbridge.core.Action
import io.github.aimindseye.sablehealthbridge.core.Decision
import io.github.aimindseye.sablehealthbridge.core.OverlayInfo
import io.github.aimindseye.sablehealthbridge.core.SleepSession
import io.github.aimindseye.sablehealthbridge.core.SourceSleepInfo
import io.github.aimindseye.sablehealthbridge.core.SourceSleepSummary
import io.github.aimindseye.sablehealthbridge.core.SourceStageSummary
import io.github.aimindseye.sablehealthbridge.core.Stage
import io.github.aimindseye.sablehealthbridge.core.StageType
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import kotlin.math.abs

/** Synthetic fixtures only. Never instantiates the production Activity or accesses a health provider. */
class R12NativeViewportTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()
    private val calls = mutableListOf<String>()

    @Test
    fun lightS25Ultra() = exercise(BridgeAppearance.LIGHT)

    @Test
    fun darkS25Ultra() = exercise(BridgeAppearance.DARK)

    @Test
    fun lightTitan2() = exercise(BridgeAppearance.LIGHT, true)

    @Test
    fun darkTitan2() = exercise(BridgeAppearance.DARK, true)

    private fun exercise(
        appearance: BridgeAppearance,
        titan: Boolean = false,
    ) {
        val prefs = compose.activity.getSharedPreferences("r12-native", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val ui = BridgeUiPreferences(prefs, existingInstall = true)
        val report =
            SyncReport(
                SyncStatus.COMPLETE,
                2,
                1,
                1,
                1_790_000_000_000L,
                SyncTrigger.SCHEDULED,
                SyncHoldReasons(conflict = 1),
            )
        val history =
            listOf(
                report,
                report.copy(
                    imported = 0,
                    finishedAt = report.finishedAt - 86400000,
                    trigger = SyncTrigger.FOREGROUND,
                ),
                report.copy(
                    imported = 1,
                    finishedAt = report.finishedAt - 172800000,
                    trigger = SyncTrigger.MANUAL,
                ),
            )
        val sync = mutableStateOf(SyncUiState(true, report = report, history = history))
        val loaded =
            ScreenState(
                permissions = true,
                preview = Preview(fixtureSleep(), Decision(Action.ALREADY_IMPORTED)),
                sessionCount = 1,
                diagnostics = "Synthetic sanitized schema",
                boundReadOnly = true,
            )
        val manual = mutableStateOf(loaded)
        compose.setContent {
            BridgeTheme(appearance) {
                BridgeHome(
                    manual.value,
                    sync.value,
                    ScreenActions(
                        {},
                        {},
                        {
                            calls.add("preview")
                            manual.value =
                                if (sync.value.enabled) loaded else loaded.copy(connected = true, boundReadOnly = false)
                        },
                        { calls.add("apply") },
                        {},
                        {},
                    ),
                    SyncActions({}, {}, { calls.add("now") }, {}),
                    ui,
                )
            }
        }
        val failures = mutableListOf<String>()
        val cases =
            linkedMapOf<String, () -> Unit>(
                "dashboard" to { dashboard(appearance) },
                "sleep" to {
                    compose.runOnIdle {
                        sync.value = sync.value.copy(busy = true)
                        manual.value = ScreenState(permissions = true)
                    }
                    sleep(appearance)
                },
                "sleep-source" to { sleepSource(appearance) },
                "sleep-details" to { sleepDetails(appearance, titan) },
                "history" to { history(appearance) },
                "sources" to { sources(appearance) },
                "settings" to { settings(appearance) },
                "setup" to { setup(appearance, titan) },
                "preview-off" to {
                    compose.runOnIdle {
                        sync.value = SyncUiState()
                        manual.value = manual.value.copy(connected = true, boundReadOnly = false)
                    }
                    tab(BridgeTab.DASHBOARD)
                    tag("sync-manual").assertIsEnabled().performClick()
                    tag("preview-sleep").assertIsEnabled().performClick()
                    if (titan) capture(appearance, "preview-off")
                },
            )
        cases.forEach { (name, run) -> runGroup(name, failures, run) }
        check(failures.isEmpty()) { "HOLD_R12_NATIVE: ${failures.joinToString("\n")}" }
        compose.runOnIdle { check(calls == listOf("preview", "preview")) }
    }

    private fun runGroup(
        name: String,
        failures: MutableList<String>,
        run: () -> Unit,
    ) {
        try {
            run()
        } catch (failure: AssertionError) {
            failures.add("$name: ${failure.message}")
        } catch (failure: IllegalStateException) {
            failures.add("$name: ${failure.message}")
        }
    }

    private fun dashboard(appearance: BridgeAppearance) {
        tab(BridgeTab.DASHBOARD)
        capture(appearance, "dashboard")
        BridgeTab.entries.forEach { full(tag("r12-tab-${it.name}")) }
        full(tag("sync-now"))
        full(tag("sync-manual"))
        full(tag("r13-dashboard-sleep"))
    }

    private fun sleep(appearance: BridgeAppearance) {
        tab(BridgeTab.DASHBOARD)
        tag("sync-manual").assertIsEnabled().performClick()
        tag("preview-sleep").assertIsEnabled().performClick()
        capture(appearance, "sleep")
        full(tag("preview-sleep"))
        full(tag("sleep-details"))
        full(tag("d1-stage-bar"))
        full(compose.onNodeWithText("Session ratio: 80% · estimate"))
        full(compose.onNodeWithText("Automatic account · read-only preview"))
        tag("apply-sleep").assertDoesNotExist()
    }

    private fun sleepSource(appearance: BridgeAppearance) {
        tab(BridgeTab.DASHBOARD)
        tab(BridgeTab.SLEEP)
        tag("sleep-details").performScrollTo().performClick()
        compose.onNodeWithText("Google stage summary").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("LIGHT · 20m · 1 intervals").performScrollTo().assertIsDisplayed()
        capture(appearance, "sleep-source")
    }

    private fun sleepDetails(
        appearance: BridgeAppearance,
        titan: Boolean,
    ) {
        tab(BridgeTab.DASHBOARD)
        tab(BridgeTab.SLEEP)
        tag("sleep-details").performScrollTo().performClick()
        compose.onNodeWithText("Google summary: 60m asleep · 15m awake").performScrollTo().assertIsDisplayed()
        if (!titan) capture(appearance, "sleep-details")
    }

    private fun history(appearance: BridgeAppearance) {
        tab(BridgeTab.HISTORY)
        capture(appearance, "history")
        compose.onNodeWithText("Last run complete · 2 imported · 1 held").assertIsDisplayed()
        compose.onNodeWithText("1 verified · Scheduled").assertIsDisplayed()
        compose.onNodeWithText("1 verified · App opened").assertIsDisplayed()
        compose.onNodeWithText("1 verified · Sync now").assertIsDisplayed()
        val reasons = compose.onAllNodesWithText("1 conflict needs review")
        reasons.assertCountEquals(3)
        reasons[0].assertIsDisplayed()
    }

    private fun sources(appearance: BridgeAppearance) {
        tab(BridgeTab.SOURCES)
        full(tag("google-connect"))
        full(tag("health-connect"))
        compose.onNodeWithText("Read-only preview (automatic account)").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("API diagnostics").performScrollTo().performClick()
        compose.onNodeWithText("Synthetic sanitized schema").performScrollTo().assertIsDisplayed()
        capture(appearance, "sources")
    }

    private fun settings(appearance: BridgeAppearance) {
        tab(BridgeTab.SETTINGS)
        capture(appearance, "settings")
        full(tag("sync-toggle"))
    }

    private fun setup(
        appearance: BridgeAppearance,
        titan: Boolean,
    ) {
        tab(BridgeTab.SETTINGS)
        tag("r12-setup").performScrollTo().performClick()
        compose.onNodeWithText("Next").performClick()
        full(tag("google-connect"))
        full(tag("health-connect"))
        if (titan) {
            full(compose.onNodeWithText("Review your connections"))
            full(compose.onNodeWithText("Next or Setup later does not enable synchronization."))
        }
        capture(appearance, "setup")
        compose.onNodeWithText("Setup later").performClick()
    }

    private fun fixtureSleep(): SleepSession {
        val start = Instant.parse("2026-11-20T01:00:00Z")
        val middle = start.plusSeconds(3600)
        val end = middle.plusSeconds(900)
        return SleepSession(
            "synthetic",
            start,
            end,
            ZoneOffset.UTC,
            ZoneOffset.UTC,
            listOf(
                Stage(start, start.plusSeconds(1200), StageType.LIGHT),
                Stage(start.plusSeconds(1200), start.plusSeconds(2400), StageType.DEEP),
                Stage(start.plusSeconds(2400), middle, StageType.REM),
                Stage(middle, end, StageType.AWAKE),
            ),
            overlayInfo = OverlayInfo(1, 0, 60, 60, 15, shortAwakeningMinutes = 15),
            sourceInfo =
                SourceSleepInfo(
                    "STAGES",
                    "SUCCEEDED",
                    true,
                    true,
                    false,
                    false,
                    null,
                    null,
                    SourceSleepSummary(60, 15, 75, 0, 0, listOf(SourceStageSummary("LIGHT", 20, 1))),
                    emptyList(),
                    emptyList(),
                    recordingMethod = "PASSIVELY_MEASURED",
                    formFactor = "FITNESS_BAND",
                ),
        )
    }

    private fun tag(name: String) = compose.onNodeWithTag(name, useUnmergedTree = true)

    private fun tab(tab: BridgeTab) {
        tag("r12-tab-${tab.name}").performClick()
    }

    private fun full(node: SemanticsNodeInteraction) {
        node.assertIsDisplayed()
        val value = node.fetchSemanticsNode()
        check(abs(value.boundsInRoot.height - value.size.height) <= 1f) { "Clipped: ${value.config}" }
        check(abs(value.boundsInRoot.width - value.size.width) <= 1f) { "Clipped: ${value.config}" }
    }

    private fun capture(
        appearance: BridgeAppearance,
        name: String,
    ) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val folder = File(instrumentation.targetContext.filesDir, "m21-native")
        check(folder.isDirectory || folder.mkdirs())
        val base = "${appearance.name.lowercase()}-$name"
        var previous: Bitmap? = null
        try {
            repeat(16) {
                compose.waitForIdle()
                instrumentation.waitForIdleSync()
                SystemClock.sleep(250)
                val image = instrumentation.uiAutomation.takeScreenshot()
                if (image != null) {
                    val old = previous
                    val valid = R12RenderedFrame.valid(image, appearance == BridgeAppearance.LIGHT)
                    if (valid &&
                        old != null &&
                        R12RenderedFrame.valid(old, appearance == BridgeAppearance.LIGHT) &&
                        R12RenderedFrame.sameBody(old, image)
                    ) {
                        try {
                            save(image, File(folder, "$base.png"))
                        } finally {
                            image.recycle()
                        }
                        return
                    }
                    previous?.recycle()
                    previous = image
                }
            }
            previous?.let { save(it, File(folder, "$base-rejected.png")) }
            error("HOLD_RENDERED_FRAME $base")
        } finally {
            previous?.recycle()
        }
    }

    private fun save(
        image: Bitmap,
        file: File,
    ) {
        file.outputStream().use { check(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
    }
}
